package com.reelcounter.app.service

import com.reelcounter.app.data.AppCount
import com.reelcounter.app.data.AppSettings
import com.reelcounter.app.data.TrackedApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LimitPolicyTest {

    private val ig = TrackedApp.INSTAGRAM
    private val yt = TrackedApp.YOUTUBE
    private val now = 1_000_000L

    private fun settings(
        daily: Int = 100,
        appLimits: Map<TrackedApp, Int> = emptyMap(),
        enforce: Boolean = true,
    ) = AppSettings(
        dailyLimit = daily,
        appLimits = appLimits.mapKeys { it.key.name },
        enforceLimits = enforce,
    )

    private fun state(total: Int, vararg perApp: Pair<TrackedApp, Int>) = LimitState(total, perApp.toMap())

    private fun reason(app: TrackedApp, s: AppSettings, st: LimitState, snoozedUntil: Long = 0L) =
        LimitPolicy.blockReason(app, st, s, snoozedUntil, now)

    // ---- limits -------------------------------------------------------------------

    @Test
    fun `under every limit nothing is blocked`() {
        assertNull(reason(ig, settings(daily = 100, appLimits = mapOf(ig to 30)), state(99, ig to 29)))
    }

    @Test
    fun `total limit reached blocks any feed`() {
        assertEquals(BlockReason.Total(100, 100), reason(yt, settings(daily = 100), state(100, ig to 100)))
        assertEquals(BlockReason.Total(100, 104), reason(ig, settings(daily = 100), state(104, ig to 104)))
    }

    @Test
    fun `daily limit of zero means no total limit`() {
        assertNull(reason(ig, settings(daily = 0), state(5_000, ig to 5_000)))
    }

    @Test
    fun `per-app limit blocks only that app`() {
        val s = settings(daily = 0, appLimits = mapOf(ig to 30))
        val st = state(40, ig to 32, yt to 8)
        assertEquals(BlockReason.App(ig, 30, 32), reason(ig, s, st))
        assertNull(reason(yt, s, st))
    }

    @Test
    fun `per-app reason wins when both limits are reached`() {
        val s = settings(daily = 50, appLimits = mapOf(ig to 30))
        assertEquals(BlockReason.App(ig, 30, 30), reason(ig, s, state(60, ig to 30, yt to 30)))
        // YouTube has no own limit: the overall limit still applies to it.
        assertEquals(BlockReason.Total(50, 60), reason(yt, s, state(60, ig to 30, yt to 30)))
    }

    @Test
    fun `app with no counted reels is not blocked by its own limit`() {
        assertNull(reason(yt, settings(daily = 0, appLimits = mapOf(yt to 10)), state(20, ig to 20)))
    }

    @Test
    fun `snooze lets the feed play until it runs out`() {
        val s = settings(daily = 10)
        val st = state(12, ig to 12)
        assertNull(reason(ig, s, st, snoozedUntil = now + 1))
        assertEquals(BlockReason.Total(10, 12), reason(ig, s, st, snoozedUntil = now))
        assertEquals(BlockReason.Total(10, 12), reason(ig, s, st, snoozedUntil = now - 60_000))
    }

    @Test
    fun `enforcement off never blocks`() {
        val s = settings(daily = 10, appLimits = mapOf(ig to 5), enforce = false)
        assertNull(reason(ig, s, state(50, ig to 50)))
    }

    @Test
    fun `fromRows maps app names and ignores unknown ones`() {
        val st = LimitState.fromRows(9, listOf(AppCount("INSTAGRAM", 4), AppCount("NOPE", 3), AppCount("YOUTUBE", 2)))
        assertEquals(LimitState(9, mapOf(ig to 4, yt to 2)), st)
        assertEquals(LimitState(0, emptyMap()), LimitState.EMPTY)
    }

    // ---- break counter ------------------------------------------------------------

    @Test
    fun `break nudge fires when the streak reaches breakEvery then resets`() {
        val b = BreakCounter()
        val fired = (1..7).map { b.onCounted(ig, 3) }
        assertEquals(listOf(false, false, true, false, false, true, false), fired)
        assertEquals(1, b.current)
    }

    @Test
    fun `session end resets the streak`() {
        val b = BreakCounter()
        b.onCounted(ig, 3)
        b.onCounted(ig, 3)
        b.onSessionEnded()
        assertFalse(b.onCounted(ig, 3))
        assertFalse(b.onCounted(ig, 3))
        assertTrue(b.onCounted(ig, 3))
    }

    @Test
    fun `switching apps starts a new streak`() {
        val b = BreakCounter()
        b.onCounted(ig, 3)
        b.onCounted(ig, 3)
        assertFalse(b.onCounted(yt, 3))
        assertEquals(1, b.current)
    }

    @Test
    fun `break reminder off never fires and keeps no streak`() {
        val b = BreakCounter()
        repeat(100) { assertFalse(b.onCounted(ig, 0)) }
        assertEquals(0, b.current)
    }
}
