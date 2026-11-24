package com.reelcounter.app.service

import com.reelcounter.app.data.TrackedApp
import kotlin.math.abs

/** Something the service must persist as a result of feeding the engine an input. */
sealed interface EngineAction {
    /** One more short video was shown. */
    data class CountReel(val app: TrackedApp, val timestamp: Long) : EngineAction

    /** A watch session finished. [end] is the last moment the feed was known to be on screen. */
    data class EndSession(
        val app: TrackedApp,
        val start: Long,
        val end: Long,
        val reelCount: Int,
    ) : EngineAction
}

/**
 * Plain values copied out of a TYPE_VIEW_SCROLLED event. Use [UNDEFINED] (-1, the
 * same value the platform uses) for anything the event does not carry.
 */
data class ScrollInput(
    val fromIndex: Int = UNDEFINED,
    val toIndex: Int = UNDEFINED,
    val itemCount: Int = UNDEFINED,
    val scrollY: Int = UNDEFINED,
    val scrollDeltaY: Int = UNDEFINED,
    /** Height in px of the scrolling feed container (one "page"). */
    val pageHeight: Int = 0,
) {
    companion object {
        const val UNDEFINED = -1
    }
}

/**
 * Pure decision logic for counting reels and watch sessions. No Android types, no clocks:
 * every call receives the current wall-clock time, so the behaviour is deterministic.
 * Not thread-safe; the service only touches it from the main thread.
 *
 * Rules:
 * - Entering a short-video feed (not-in-feed -> in-feed) starts a session and counts reel #1,
 *   unless the same app's session ended *passively* (app switch, screen off, idle) within
 *   [resumeWindowMs]: apps restore the same video then, and it was already counted.
 * - Every page change inside the feed counts one reel. Changes are counted in BOTH directions
 *   (scrolling back up to an already-seen reel counts again); this keeps the logic simple and
 *   matches "videos scrolled through".
 * - Two counts for the same app closer than [debounceMs] collapse into one (session entry and
 *   offset-based scrolling only; settled index changes are unambiguous and always count).
 * - Briefly losing the feed (bottom sheet, detection miss) for <= [reentryGraceMs] does not end
 *   the session. A longer in-app absence ends it at the moment the feed disappeared.
 * - With no feed activity for [idleTimeoutMs] the session ends at the last feed event time.
 */
class ReelCounterEngine(
    private val debounceMs: Long = DEBOUNCE_MS,
    private val idleTimeoutMs: Long = IDLE_TIMEOUT_MS,
    private val reentryGraceMs: Long = REENTRY_GRACE_MS,
    private val resumeWindowMs: Long = RESUME_WINDOW_MS,
) {
    private var sessionApp: TrackedApp? = null
    private var inFeed = false
    private var sessionStart = 0L
    private var lastFeedEvent = 0L
    private var sessionReels = 0
    private var leftAt = NONE

    // Page tracking (reset per session).
    private var lastIndex = NO_INDEX
    private var movedBeforeSeed = false
    private var lastMoveFromIndex = false
    private var unsettledIndexEvents = 0
    private var trackFromIndex = false
    private var lastScrollY = NO_INDEX
    private var accumulated = 0

    private val lastCountAt = HashMap<TrackedApp, Long>()
    private val passiveEndAt = HashMap<TrackedApp, Long>()

    /** App whose feed is on screen right now, else null. */
    val currentFeed: TrackedApp? get() = if (inFeed) sessionApp else null

    /** App with an open session (in feed, or briefly away within the grace period). */
    val openSessionApp: TrackedApp? get() = sessionApp

    val sessionOpen: Boolean get() = sessionApp != null

    val lastFeedEventTime: Long get() = lastFeedEvent

    /** The feed of [app] is on screen at [now]. */
    fun onFeedVisible(app: TrackedApp, now: Long): List<EngineAction> {
        val out = ArrayList<EngineAction>(2)
        val current = sessionApp
        if (current == app) {
            if (inFeed) {
                touch(now)
                return out
            }
            if (leftAt != NONE && now - leftAt <= reentryGraceMs) {
                // Brief blip: resume the same session, no new reel.
                inFeed = true
                leftAt = NONE
                touch(now)
                return out
            }
        }
        if (current != null) {
            // Still in another app's feed => that app was switched away from (passive).
            // Already left the feed in-app => explicit end at the leave time.
            endSession(out, passive = inFeed, end = currentEnd())
        }
        startSession(out, app, now)
        return out
    }

    /** The foreground window of [app] was scanned and its short-video feed is NOT on screen. */
    fun onFeedHidden(app: TrackedApp, now: Long): List<EngineAction> {
        if (sessionApp == app && inFeed) {
            inFeed = false
            leftAt = now
        }
        return emptyList()
    }

    /** A scroll happened inside the feed container of [app]. */
    fun onScroll(app: TrackedApp, now: Long, input: ScrollInput): List<EngineAction> {
        val out = ArrayList<EngineAction>(1)
        if (!inFeed || sessionApp != app) return out
        touch(now)
        val pages = pagesMoved(input)
        if (pages > 0) {
            // A settled index change is unambiguous, so it bypasses the debounce.
            if (lastMoveFromIndex) repeat(pages) { countNow(out, app, now) }
            else tryCount(out, app, now)
        }
        return out
    }

    /**
     * The user left the tracked app (another package in front, screen off, service stopping).
     * [endHint] is the best known end time; it is clamped to
     * [lastFeedEventTime, lastFeedEventTime + idleTimeout].
     */
    fun onPassiveEnd(endHint: Long): List<EngineAction> {
        val out = ArrayList<EngineAction>(1)
        if (sessionApp == null) return out
        if (!inFeed) {
            endSession(out, passive = false, end = currentEnd())
        } else {
            val end = endHint.coerceIn(lastFeedEvent, lastFeedEvent + idleTimeoutMs)
            endSession(out, passive = true, end = end)
        }
        return out
    }

    /** Timer callback: finalizes a grace period that ran out, or an idle session. */
    fun tick(now: Long): List<EngineAction> {
        val out = ArrayList<EngineAction>(1)
        if (sessionApp == null) return out
        if (!inFeed) {
            if (leftAt != NONE && now - leftAt >= reentryGraceMs) {
                endSession(out, passive = false, end = leftAt)
            }
        } else if (now - lastFeedEvent >= idleTimeoutMs) {
            endSession(out, passive = true, end = lastFeedEvent)
        }
        return out
    }

    /** Milliseconds until [tick] could change something, or null when no session is open. */
    fun msUntilNextTick(now: Long): Long? {
        if (sessionApp == null) return null
        val due = if (!inFeed && leftAt != NONE) leftAt + reentryGraceMs else lastFeedEvent + idleTimeoutMs
        return (due - now).coerceAtLeast(0L)
    }

    // ---------------------------------------------------------------- internals

    private fun startSession(out: MutableList<EngineAction>, app: TrackedApp, now: Long) {
        sessionApp = app
        inFeed = true
        sessionStart = now
        lastFeedEvent = now
        sessionReels = 0
        leftAt = NONE
        resetPosition()
        val pausedAt = passiveEndAt.remove(app)
        val resumed = pausedAt != null && now - pausedAt in 0L..resumeWindowMs
        if (!resumed) tryCount(out, app, now)
    }

    private fun endSession(out: MutableList<EngineAction>, passive: Boolean, end: Long) {
        val app = sessionApp ?: return
        out += EngineAction.EndSession(app, sessionStart, maxOf(end, sessionStart), sessionReels)
        if (passive) passiveEndAt[app] = end else passiveEndAt.remove(app)
        sessionApp = null
        inFeed = false
        leftAt = NONE
        resetPosition()
    }

    private fun currentEnd(): Long = if (leftAt != NONE) leftAt else lastFeedEvent

    private fun touch(now: Long) {
        if (now > lastFeedEvent) lastFeedEvent = now
    }

    private fun tryCount(out: MutableList<EngineAction>, app: TrackedApp, now: Long) {
        val last = lastCountAt[app]
        if (last != null && now - last in 0L until debounceMs) return
        countNow(out, app, now)
    }

    /** Counts without debounce; still records [lastCountAt] so the debounced paths stay consistent. */
    private fun countNow(out: MutableList<EngineAction>, app: TrackedApp, now: Long) {
        lastCountAt[app] = now
        sessionReels++
        out += EngineAction.CountReel(app, now)
    }

    private fun resetPosition() {
        lastIndex = NO_INDEX
        movedBeforeSeed = false
        unsettledIndexEvents = 0
        trackFromIndex = false
        lastScrollY = NO_INDEX
        accumulated = 0
    }

    /**
     * Returns how many pages [s] shows the feed moved (0 = no change). Sets [lastMoveFromIndex]
     * to say which mode produced the answer. Index mode returns |delta| capped at [MAX_INDEX_JUMP].
     *
     * 1. Index based (RecyclerView / ViewPager2 report from/to indices): a page is "settled"
     *    when fromIndex == toIndex; count when the settled position differs from the last one.
     *    Mid-swipe events (from != to) are ignored so an aborted swipe never counts. If a feed
     *    never reports a settled state (it always peeks the next item), fall back to tracking
     *    fromIndex after [UNSETTLED_LIMIT] unsettled events in a row.
     * 2. Offset based: accumulate scrollDeltaY (API 28+) or the change in scrollY; count each
     *    time the accumulated movement crosses half a page, then subtract a full page so a
     *    single swipe split across many events counts once. An aborted swipe that crosses 50%
     *    and snaps back can count twice; the debounce absorbs most of those.
     */
    private fun pagesMoved(s: ScrollInput): Int {
        if (s.fromIndex >= 0 && s.toIndex >= 0 && s.itemCount != 0) {
            accumulated = 0
            lastScrollY = NO_INDEX
            val settled = s.fromIndex == s.toIndex
            if (settled) {
                unsettledIndexEvents = 0
            } else if (++unsettledIndexEvents >= UNSETTLED_LIMIT) {
                trackFromIndex = true
            }
            lastMoveFromIndex = true
            if (!settled && lastIndex == NO_INDEX) movedBeforeSeed = true
            val position = when {
                settled -> s.fromIndex
                trackFromIndex -> s.fromIndex
                else -> return 0
            }
            val previous = lastIndex
            lastIndex = position
            if (previous == NO_INDEX) {
                // First known position of the session. Count it only if the feed was already
                // moving before we learned where it was (the first swipe of the session).
                val moved = movedBeforeSeed
                movedBeforeSeed = false
                return if (moved) 1 else 0
            }
            if (position == previous) return 0
            // Throttled events can skip intermediate pages; cap so a list reload doesn't inflate.
            return abs(position - previous).coerceAtMost(MAX_INDEX_JUMP)
        }

        lastMoveFromIndex = false

        val delta = when {
            s.scrollDeltaY != ScrollInput.UNDEFINED && s.scrollDeltaY != 0 -> s.scrollDeltaY
            s.scrollY >= 0 && lastScrollY >= 0 -> s.scrollY - lastScrollY
            else -> 0
        }
        if (s.scrollY >= 0) lastScrollY = s.scrollY
        if (delta == 0 || s.pageHeight <= 0) return 0

        accumulated += delta
        val threshold = (s.pageHeight * PAGE_FRACTION).toInt().coerceAtLeast(1)
        if (abs(accumulated) < threshold) return 0
        accumulated -= if (accumulated > 0) s.pageHeight else -s.pageHeight
        // A huge jump (list reset, many pages at once) counts once; start fresh.
        if (abs(accumulated) >= threshold) accumulated = 0
        return 1
    }

    companion object {
        const val DEBOUNCE_MS = 450L
        const val IDLE_TIMEOUT_MS = 90_000L
        const val REENTRY_GRACE_MS = 2_500L
        const val RESUME_WINDOW_MS = 30L * 60_000L
        const val PAGE_FRACTION = 0.5f
        const val UNSETTLED_LIMIT = 8
        const val MAX_INDEX_JUMP = 3

        private const val NONE = -1L
        private const val NO_INDEX = -1
    }
}
