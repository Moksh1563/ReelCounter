package com.reelcounter.app.service

import com.reelcounter.app.data.AppCount
import com.reelcounter.app.data.AppSettings
import com.reelcounter.app.data.TrackedApp

/**
 * Today's reel counts, as far as limits care: the total across every app and each app's share.
 * Immutable snapshot; build a new one whenever the counts change.
 */
data class LimitState(
    val totalToday: Int,
    val perAppToday: Map<TrackedApp, Int>,
) {
    companion object {
        /** No reels yet (or counts not loaded). Never blocks. */
        val EMPTY = LimitState(0, emptyMap())

        /**
         * Builds a state from the repository's per-app rows ([AppCount.app] is a
         * [TrackedApp.name]). Rows for unknown app names are ignored; [total] is taken as given
         * so it matches the number the bubble shows.
         */
        fun fromRows(total: Int, rows: List<AppCount>): LimitState = LimitState(
            totalToday = total,
            perAppToday = rows
                .mapNotNull { row -> TrackedApp.fromName(row.app)?.let { it to row.count } }
                .toMap(),
        )
    }
}

/** Why the feed should be covered by the time's-up screen. */
sealed interface BlockReason {
    val limit: Int
    val count: Int

    /** The overall daily limit ([AppSettings.dailyLimit]) is reached. */
    data class Total(override val limit: Int, override val count: Int) : BlockReason

    /** [app]'s own daily limit ([AppSettings.limitFor]) is reached. */
    data class App(val app: TrackedApp, override val limit: Int, override val count: Int) : BlockReason
}

/** Pure rules for when to block a feed. No Android dependencies, so it is unit-tested on the JVM. */
object LimitPolicy {

    /**
     * Returns why [app]'s feed should be blocked right now, or null to let it play.
     *
     * Null when limits are not enforced, while a snooze is running (`now < snoozedUntil`), or
     * while both the per-app and overall limits are unreached. When both are reached the per-app
     * reason wins: it names the app and is the more specific message.
     */
    fun blockReason(
        app: TrackedApp,
        state: LimitState,
        settings: AppSettings,
        snoozedUntil: Long,
        now: Long,
    ): BlockReason? {
        if (!settings.enforceLimits) return null
        if (now < snoozedUntil) return null
        val appLimit = settings.limitFor(app)
        val appCount = state.perAppToday[app] ?: 0
        if (appLimit > 0 && appCount >= appLimit) return BlockReason.App(app, appLimit, appCount)
        val total = settings.dailyLimit
        if (total > 0 && state.totalToday >= total) return BlockReason.Total(total, state.totalToday)
        return null
    }
}

/**
 * Counts reels watched in a row in one sitting and says when to suggest a break.
 *
 * The streak resets when a session ends ([onSessionEnded]), when the app changes, and right after
 * it reaches the break threshold, so the nudge repeats every `breakEvery` reels of a long binge.
 * Not thread-safe: call from one thread (the service's main thread).
 */
class BreakCounter {
    private var streak = 0
    private var lastApp: TrackedApp? = null

    /** Reels counted in the current streak. */
    val current: Int get() = streak

    /**
     * Records one newly counted reel in [app]. Returns true when the streak reaches
     * [breakEvery] (the streak then starts over); always false when [breakEvery] <= 0.
     */
    fun onCounted(app: TrackedApp, breakEvery: Int): Boolean {
        if (breakEvery <= 0) {
            reset()
            return false
        }
        if (app != lastApp) {
            streak = 0
            lastApp = app
        }
        streak++
        if (streak >= breakEvery) {
            streak = 0
            return true
        }
        return false
    }

    /** The user left the feed: the next reel starts a new streak. */
    fun onSessionEnded() = reset()

    private fun reset() {
        streak = 0
        lastApp = null
    }
}
