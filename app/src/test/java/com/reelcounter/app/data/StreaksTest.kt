package com.reelcounter.app.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StreaksTest {

    private val today = "2026-11-26"

    private fun d(day: String, count: Int) = DayCount(day, count)

    @Test
    fun `no history gives empty summary`() {
        assertEquals(StreakSummary.EMPTY, Streaks.summarize(emptyList(), 10, today))
    }

    @Test
    fun `current counts back from yesterday and includes today when under so far`() {
        val days = listOf(
            d("2026-11-20", 5), d("2026-11-21", 5), d("2026-11-22", 5),
            d("2026-11-23", 20), d("2026-11-24", 3), d("2026-11-25", 3), d(today, 2),
        )
        val s = Streaks.summarize(days, 10, today)
        assertEquals(3, s.current)
        assertEquals(3, s.best)
        assertEquals(6, s.daysUnderLimitThisWeek)
        assertEquals(listOf(true, true, true, false, true, true, true), s.lastSevenDays)
    }

    @Test
    fun `today over the limit does not break the streak but does not count`() {
        val days = listOf(d("2026-11-23", 20), d("2026-11-24", 3), d("2026-11-25", 3), d(today, 12))
        val s = Streaks.summarize(days, 10, today)
        assertEquals(2, s.current)
        assertEquals(2, s.best)
    }

    @Test
    fun `a day at exactly the limit is not under`() {
        val s = Streaks.summarize(listOf(d("2026-11-25", 10), d(today, 10)), 10, today)
        assertEquals(0, s.current)
        assertEquals(0, s.best)
        assertTrue(s.badges.isEmpty())
    }

    @Test
    fun `missing days count as zero reels`() {
        val days = listOf(d("2026-11-20", 15), d(today, 15))
        val s = Streaks.summarize(days, 10, today)
        assertEquals(5, s.current) // 21..25 are gaps, today is over
        assertEquals(5, s.best)
        assertTrue(Badge.ZERO_DAY in s.badges)
        assertTrue(Badge.STREAK_3 in s.badges)
        assertFalse(Badge.STREAK_7 in s.badges)
    }

    @Test
    fun `limit zero means only no-reel days count`() {
        val days = listOf(d("2026-11-22", 4), d("2026-11-25", 1))
        // 22:4, 23:0, 24:0, 25:1, today:0 (no row yet)
        val s = Streaks.summarize(days, 0, today)
        assertEquals(1, s.current)
        assertEquals(2, s.best)
        assertEquals(3, s.daysUnderLimitThisWeek)
    }

    @Test
    fun `best streak spans all history`() {
        val days = (1..10).map { d("2026-11-%02d".format(it), 1) } + d("2026-11-11", 50) + d(today, 50)
        val s = Streaks.summarize(days, 10, today)
        // 12..25 are gaps (under), today is over.
        assertEquals(14, s.current)
        assertEquals(14, s.best)
        assertTrue(Badge.STREAK_7 in s.badges)
        assertFalse(Badge.STREAK_30 in s.badges)
    }

    @Test
    fun `thirty day streak earns every streak badge`() {
        val days = listOf(d("2026-10-01", 1), d(today, 1))
        val s = Streaks.summarize(days, 10, today)
        assertTrue(s.best >= 30)
        assertTrue(s.badges.containsAll(listOf(Badge.FIRST_DAY_UNDER, Badge.STREAK_3, Badge.STREAK_7, Badge.STREAK_30)))
    }

    @Test
    fun `halved badge compares the last 7 days with the 7 before`() {
        val lastWeek = listOf(d("2026-11-13", 50), d("2026-11-16", 50)) // 100
        val halved = Streaks.summarize(lastWeek + d("2026-11-21", 50), 10, today)
        assertTrue(Badge.HALVED in halved.badges)
        val notHalved = Streaks.summarize(lastWeek + d("2026-11-21", 51), 10, today)
        assertFalse(Badge.HALVED in notHalved.badges)
    }

    @Test
    fun `no halved badge without last week data`() {
        val s = Streaks.summarize(listOf(d("2026-11-24", 1)), 10, today)
        assertFalse(Badge.HALVED in s.badges)
    }

    @Test
    fun `zero day badge needs a completed day`() {
        // Only today exists and it has no reels yet: in progress, not a zero day.
        val s = Streaks.summarize(listOf(d(today, 0)), 0, today)
        assertFalse(Badge.ZERO_DAY in s.badges)
        assertEquals(1, s.current)
        assertEquals(listOf(Badge.FIRST_DAY_UNDER), s.badges)
    }

    @Test
    fun `week dots before tracking started are not under`() {
        val s = Streaks.summarize(listOf(d("2026-11-25", 1)), 10, today)
        assertEquals(listOf(false, false, false, false, false, true, true), s.lastSevenDays)
        assertEquals(2, s.daysUnderLimitThisWeek)
    }

    @Test
    fun `rows after today are ignored`() {
        val s = Streaks.summarize(listOf(d("2026-11-25", 1), d("2026-11-30", 99)), 10, today)
        assertEquals(2, s.current)
    }
}
