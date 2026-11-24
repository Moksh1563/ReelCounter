package com.reelcounter.app.service

import com.reelcounter.app.data.TrackedApp
import kotlin.math.abs
import kotlin.math.sign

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
 * - Entering a short-video feed (not-in-feed -> in-feed) starts a session and counts reel #1.
 * - Only NEW reels count: a reel counts when the feed moves past the furthest reel reached
 *   (a high-water mark). Scrolling back up, and scrolling down again over reels already seen,
 *   never counts. An aborted swipe (drag, then snap back) never counts.
 * - Returning to the same app within [resumeWindowMs] of its last session is ambiguous: the app
 *   may have restored the reel that was already counted, or loaded a fresh feed. The entry reel
 *   is then left pending until the first known pager position settles it: back at (or next to)
 *   the old position means restored (no count, keep the old high-water mark); anywhere else
 *   means reloaded (count the entry reel). Feeds that report no indices keep it uncounted and
 *   keep their old high-water mark relative to the restored reel.
 * - A list that is replaced mid-session (pull to refresh: the pager jumps far back AND the list
 *   shrinks) starts a new high-water mark and counts the reel it shows. A jump back within the
 *   same list (scroll to top) does not.
 * - The entry count is debounced by [debounceMs] against the previous count of the same app.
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

    /** Everything about where the feed is; replaced as a whole at every session start/end. */
    private var pos = Position()

    private val lastCountAt = HashMap<TrackedApp, Long>()

    /** How each app's last session ended, to recognise a restored feed on return. */
    private val recent = HashMap<TrackedApp, Recent>()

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
        if (current != null) endSession(out, end = currentEnd())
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
        // The high-water mark already prevents double counting, so scroll counts are not debounced.
        repeat(newReels(input)) { countNow(out, app, now) }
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
        val end = if (!inFeed) currentEnd() else endHint.coerceIn(lastFeedEvent, lastFeedEvent + idleTimeoutMs)
        endSession(out, end)
        return out
    }

    /** Timer callback: finalizes a grace period that ran out, or an idle session. */
    fun tick(now: Long): List<EngineAction> {
        val out = ArrayList<EngineAction>(1)
        if (sessionApp == null) return out
        if (!inFeed) {
            if (leftAt != NONE && now - leftAt >= reentryGraceMs) endSession(out, end = leftAt)
        } else if (now - lastFeedEvent >= idleTimeoutMs) {
            endSession(out, end = lastFeedEvent)
        }
        return out
    }

    /** Milliseconds until [tick] could change something, or null when no session is open. */
    fun msUntilNextTick(now: Long): Long? {
        if (sessionApp == null) return null
        val due = if (!inFeed && leftAt != NONE) leftAt + reentryGraceMs else lastFeedEvent + idleTimeoutMs
        return (due - now).coerceAtLeast(0L)
    }

    // ---------------------------------------------------------------- sessions

    private fun startSession(out: MutableList<EngineAction>, app: TrackedApp, now: Long) {
        sessionApp = app
        inFeed = true
        sessionStart = now
        lastFeedEvent = now
        sessionReels = 0
        leftAt = NONE
        pos = Position()
        val last = recent.remove(app)
        if (last != null && now - last.endedAt in 0L..resumeWindowMs) {
            // Restored or reloaded? Decided by the first known pager position.
            pos.entryPending = true
            pos.resumeFrom = last
            // Offset-only feeds have no absolute position: assume the reel was restored.
            pos.maxPage = last.pagesAhead
        } else {
            tryCount(out, app, now)
        }
    }

    private fun endSession(out: MutableList<EngineAction>, end: Long) {
        val app = sessionApp ?: return
        val endedAt = maxOf(end, sessionStart)
        out += EngineAction.EndSession(app, sessionStart, endedAt, sessionReels)
        // Remember where the feed was, whatever ended the session (app switch, screen off, or
        // leaving the feed inside the app): apps usually restore that position on return.
        val p = pos
        val carried = p.resumeFrom
        val pagesAhead = p.maxPage - p.pagePos
        recent[app] = if (p.entryPending && carried != null && p.maxIndex == NO_INDEX) {
            // A resumed session that never learned its position: keep what the last one knew.
            carried.copy(endedAt = endedAt, pagesAhead = pagesAhead)
        } else {
            Recent(endedAt, p.maxIndex, p.lastIndex, pagesAhead)
        }
        sessionApp = null
        inFeed = false
        leftAt = NONE
        pos = Position()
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

    private fun countNow(out: MutableList<EngineAction>, app: TrackedApp, now: Long) {
        lastCountAt[app] = now
        sessionReels++
        out += EngineAction.CountReel(app, now)
    }

    // ---------------------------------------------------------------- position

    /**
     * Returns how many NEW reels [s] reveals (0 = none).
     *
     * 1. Index based (RecyclerView / ViewPager2 report from/to indices): a page is "settled"
     *    when fromIndex == toIndex. Mid-swipe events (from != to) are ignored so an aborted swipe
     *    never counts. If a feed never reports a settled state (it always peeks the next item),
     *    fall back to tracking fromIndex after [UNSETTLED_LIMIT] unsettled events in a row.
     * 2. Offset based: accumulate scrollDeltaY (API 28+) or the change in scrollY; each time the
     *    accumulated movement crosses half a page the page position moves by one in that
     *    direction.
     */
    private fun newReels(s: ScrollInput): Int =
        if (s.fromIndex >= 0 && s.toIndex >= 0 && s.itemCount != 0) indexNewReels(s) else offsetNewReels(s)

    private fun indexNewReels(s: ScrollInput): Int {
        val p = pos
        p.accumulated = 0
        p.lastScrollY = NO_INDEX
        val settled = s.fromIndex == s.toIndex
        if (settled) {
            p.unsettledEvents = 0
            p.trackFromIndex = false
        } else if (++p.unsettledEvents >= UNSETTLED_LIMIT) {
            p.trackFromIndex = true
        }
        if (!settled && p.maxIndex == NO_INDEX && p.firstFrom == NO_INDEX) {
            p.firstFrom = s.fromIndex
            p.firstTo = s.toIndex
            p.firstDirection = direction(s.scrollDeltaY)
        }
        val position = when {
            settled -> s.fromIndex
            p.trackFromIndex -> s.fromIndex
            else -> return 0
        }
        val listShrank = s.itemCount > 0 && p.lastItemCount > 0 && s.itemCount < p.lastItemCount
        if (s.itemCount > 0) p.lastItemCount = s.itemCount
        val previous = p.lastIndex
        p.lastIndex = position

        if (p.maxIndex == NO_INDEX) return seed(position, s.scrollDeltaY, fromTracking = !settled)
        if (previous != NO_INDEX && previous - position > MAX_INDEX_JUMP && listShrank) {
            // The list was replaced (pull to refresh): the reel shown is new; start over.
            p.maxIndex = position
            return 1
        }
        if (position <= p.maxIndex) return 0
        // Throttled events can skip pages; cap so a list reload doesn't inflate the count.
        val fresh = (position - p.maxIndex).coerceAtMost(MAX_INDEX_JUMP)
        p.maxIndex = position
        return fresh
    }

    /**
     * First known pager position of the session. Works out which reel the session started on
     * (the "entry" reel, already counted unless [Position.entryPending]) and returns the new reels.
     */
    private fun seed(position: Int, deltaY: Int, fromTracking: Boolean): Int {
        val p = pos
        val entry = entryIndex(position, deltaY, fromTracking)
        p.firstFrom = NO_INDEX
        p.firstTo = NO_INDEX
        val gained = (position - entry).coerceIn(0, MAX_INDEX_JUMP)

        if (!p.entryPending) {
            p.maxIndex = maxOf(entry, position)
            return gained
        }
        p.entryPending = false
        val last = p.resumeFrom
        p.resumeFrom = null
        val restored = last == null || last.lastIndex == NO_INDEX ||
            abs(entry - last.lastIndex) <= RESTORE_TOLERANCE
        if (restored) {
            // Same feed as before: keep its high-water mark; only reels past it are new.
            val base = maxOf(entry, last?.maxIndex ?: NO_INDEX)
            p.maxIndex = maxOf(base, position)
            return (position - base).coerceIn(0, MAX_INDEX_JUMP)
        }
        // Reloaded feed: the entry reel is new too.
        p.maxIndex = maxOf(entry, position)
        return 1 + gained
    }

    /** Which reel the session was on before the first known [position]. */
    private fun entryIndex(position: Int, deltaY: Int, fromTracking: Boolean): Int {
        val p = pos
        if (fromTracking) return position // fromIndex is the reel on screen
        if (p.firstFrom != NO_INDEX) {
            return when {
                // The drag's starting direction says which end it began on, even if it snapped back.
                p.firstDirection > 0 -> p.firstFrom
                p.firstDirection < 0 -> p.firstTo
                // Direction unknown: trust only a swipe that clearly finished at the other end.
                position == p.firstTo && direction(deltaY) > 0 -> p.firstFrom
                position == p.firstFrom && direction(deltaY) < 0 -> p.firstTo
                else -> position
            }
        }
        return when (direction(deltaY)) {
            1 -> (position - 1).coerceAtLeast(0) // moved down onto this reel
            -1 -> position + 1 // moved up onto this reel
            else -> position // layout / no movement: still on the entry reel
        }
    }

    private fun offsetNewReels(s: ScrollInput): Int {
        val p = pos
        val delta = when {
            s.scrollDeltaY != ScrollInput.UNDEFINED && s.scrollDeltaY != 0 -> s.scrollDeltaY
            s.scrollY >= 0 && p.lastScrollY >= 0 -> s.scrollY - p.lastScrollY
            else -> 0
        }
        if (s.scrollY >= 0) p.lastScrollY = s.scrollY
        if (delta == 0 || s.pageHeight <= 0) return 0

        p.accumulated += delta
        val threshold = (s.pageHeight * PAGE_FRACTION).toInt().coerceAtLeast(1)
        if (abs(p.accumulated) < threshold) return 0
        val step = if (p.accumulated > 0) 1 else -1
        p.accumulated -= step * s.pageHeight
        // A huge jump (list reset, many pages at once) moves one page; start fresh.
        if (abs(p.accumulated) >= threshold) p.accumulated = 0
        p.pagePos += step
        if (p.pagePos <= p.maxPage) return 0
        p.maxPage = p.pagePos
        return 1
    }

    /** +1 down the feed, -1 up, 0 unknown. -1 is the platform's "undefined" marker, not a move. */
    private fun direction(deltaY: Int): Int =
        if (deltaY == ScrollInput.UNDEFINED) 0 else deltaY.sign

    // ---------------------------------------------------------------- state holders

    /** How a session ended: when, the furthest and last pager positions, offset pages ahead. */
    private data class Recent(
        val endedAt: Long,
        val maxIndex: Int,
        val lastIndex: Int,
        /** Offset feeds: furthest reel reached, in pages below the reel shown at the end. */
        val pagesAhead: Int,
    )

    /** Per-session feed position. Mutable for speed, but only ever reset by replacing it. */
    private class Position {
        /** Current pager position, or [NO_INDEX] until the first settled position is known. */
        var lastIndex = NO_INDEX
        /** Furthest pager position reached; only positions past it count. */
        var maxIndex = NO_INDEX
        var lastItemCount = NO_INDEX
        /** First mid-swipe event seen before the first settled position, and its direction. */
        var firstFrom = NO_INDEX
        var firstTo = NO_INDEX
        var firstDirection = 0
        var unsettledEvents = 0
        var trackFromIndex = false
        var lastScrollY = NO_INDEX
        var accumulated = 0
        /** Offset-only feeds: page position relative to the entry reel, and the furthest reached. */
        var pagePos = 0
        var maxPage = 0
        /** Resumed session whose entry reel is not decided yet; see the class rules. */
        var entryPending = false
        var resumeFrom: Recent? = null
    }

    companion object {
        const val DEBOUNCE_MS = 450L
        const val IDLE_TIMEOUT_MS = 90_000L
        const val REENTRY_GRACE_MS = 2_500L
        const val RESUME_WINDOW_MS = 30L * 60_000L
        /** A resumed feed within this many positions of where it was left counts as restored. */
        const val RESTORE_TOLERANCE = 1
        const val PAGE_FRACTION = 0.5f
        const val UNSETTLED_LIMIT = 8
        const val MAX_INDEX_JUMP = 3

        private const val NONE = -1L
        private const val NO_INDEX = -1
    }
}
