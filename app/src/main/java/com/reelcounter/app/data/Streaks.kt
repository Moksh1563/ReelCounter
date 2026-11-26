package com.reelcounter.app.data

/** Achievements shown on the goals card. Pure data; labels live in the UI layer. */
enum class Badge {
    /** At least one day (completed, or today so far) under the limit. */
    FIRST_DAY_UNDER,

    /** Best streak of 3+ days. */
    STREAK_3,

    /** Best streak of 7+ days. */
    STREAK_7,

    /** Best streak of 30+ days. */
    STREAK_30,

    /** At least one completed day with zero reels since tracking started. */
    ZERO_DAY,

    /** Last 7 days total is at most half of the 7 days before (which had > 0 reels). */
    HALVED,
}

/**
 * Streak state derived from daily counts.
 *
 * @property current consecutive "under" days ending yesterday, plus today if today is under so far.
 * @property best longest run of "under" days over all history (same today rule), always >= [current].
 * @property daysUnderLimitThisWeek "under" days among the last 7 days ending today.
 * @property badges earned badges in [Badge] declaration order.
 * @property lastSevenDays 7 flags, oldest first, ending today: true = under. Days before
 *   tracking started are false.
 */
data class StreakSummary(
    val current: Int,
    val best: Int,
    val daysUnderLimitThisWeek: Int,
    val badges: List<Badge>,
    val lastSevenDays: List<Boolean> = List(WEEK) { false },
) {
    companion object {
        const val WEEK = 7

        /** Summary for a user with no history at all. */
        val EMPTY = StreakSummary(0, 0, 0, emptyList())
    }
}

/**
 * Pure streak / goal calculations.
 *
 * Rules:
 * - Tracking starts at the earliest day present in the input. From then until [today], days
 *   with no row count as 0 reels. Days before the start never count.
 * - A day is "under" when its count is below the limit. With limit <= 0 (no limit set) a day is
 *   "under" only when it has no reels at all.
 * - Today is still in progress: it counts toward streaks only if it is under so far, and it
 *   never breaks a streak (a streak ending yesterday stays current while today is over).
 *   Example: under yesterday and the day before, today over so far -> current = 2.
 */
object Streaks {

    fun summarize(days: List<DayCount>, limit: Int, today: String): StreakSummary {
        val start = days.asSequence().map { it.day }.filter { it <= today }.minOrNull()
            ?: return StreakSummary.EMPTY
        val counts = days.associate { it.day to it.count }
        val keys = Days.range(start, today)
        val under = keys.map { isUnder(counts[it] ?: 0, limit) }

        val todayUnder = under.last()
        val completed = under.dropLast(1)
        val current = completed.takeLastWhile { it }.size + if (todayUnder) 1 else 0
        val best = maxOf(longestRun(under), current)

        val lastSeven = weekFlags(under)
        val badges = badgesFor(
            best = best,
            completedCounts = keys.dropLast(1).map { counts[it] ?: 0 },
            thisWeek = sumRange(counts, today, 0),
            lastWeek = sumRange(counts, today, StreakSummary.WEEK),
        )
        return StreakSummary(
            current = current,
            best = best,
            daysUnderLimitThisWeek = lastSeven.count { it },
            badges = badges,
            lastSevenDays = lastSeven,
        )
    }

    /** True when [count] is under [limit]; limit <= 0 means "no reels" days. */
    fun isUnder(count: Int, limit: Int): Boolean = if (limit > 0) count < limit else count == 0

    private fun longestRun(flags: List<Boolean>): Int {
        var best = 0
        var run = 0
        flags.forEach { u ->
            run = if (u) run + 1 else 0
            if (run > best) best = run
        }
        return best
    }

    /** Last 7 flags ending today, left-padded with false for days before tracking. */
    private fun weekFlags(under: List<Boolean>): List<Boolean> {
        val tail = under.takeLast(StreakSummary.WEEK)
        return List(StreakSummary.WEEK - tail.size) { false } + tail
    }

    /** Sum over the 7 days ending [offsetDays] days before [today]. */
    private fun sumRange(counts: Map<String, Int>, today: String, offsetDays: Int): Int {
        val end = Days.parse(today).minusDays(offsetDays.toLong())
        val from = end.minusDays((StreakSummary.WEEK - 1).toLong())
        return Days.range(Days.keyOf(from), Days.keyOf(end)).sumOf { counts[it] ?: 0 }
    }

    private fun badgesFor(best: Int, completedCounts: List<Int>, thisWeek: Int, lastWeek: Int): List<Badge> =
        buildList {
            if (best >= 1) add(Badge.FIRST_DAY_UNDER)
            if (best >= 3) add(Badge.STREAK_3)
            if (best >= 7) add(Badge.STREAK_7)
            if (best >= 30) add(Badge.STREAK_30)
            if (completedCounts.any { it == 0 }) add(Badge.ZERO_DAY)
            if (lastWeek > 0 && thisWeek * 2 <= lastWeek) add(Badge.HALVED)
        }
}
