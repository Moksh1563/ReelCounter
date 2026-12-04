package com.reelcounter.app.service

import com.reelcounter.app.service.FrontEvent.Type.GONE
import com.reelcounter.app.service.FrontEvent.Type.RESUMED
import com.reelcounter.app.service.WatcherPolicy.FAST_POLL_MS
import com.reelcounter.app.service.WatcherPolicy.FAST_WINDOW_MS
import com.reelcounter.app.service.WatcherPolicy.IDLE_POLL_MS
import com.reelcounter.app.service.WatcherPolicy.IN_APP_POLL_MS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WatcherPolicyTest {

    private val instagram = "com.instagram.android"
    private val youtube = "com.google.android.youtube"
    private val gpay = "com.google.android.apps.nbu.paisa.user"
    private val launcher = "com.google.android.apps.nexuslauncher"
    private val tracked = setOf(instagram, youtube)

    /** A resumed set holding exactly the given packages (one activity each). */
    private fun front(vararg pkgs: String): Map<String, String> = pkgs.associateBy { "$it/Main" }

    private fun desired(resumed: Map<String, String>, enabled: Set<String> = tracked, screenOn: Boolean = true, unlocked: Boolean = true) =
        WatcherPolicy.desired(resumed, enabled, screenOn, unlocked)

    private fun ev(time: Long, type: FrontEvent.Type, pkg: String, cls: String? = "Main") = FrontEvent(time, type, pkg, cls)

    // ---- desired -------------------------------------------------------------------

    @Test
    fun `on while instagram or youtube is in front, screen on and unlocked`() {
        assertEquals(AccessState.ON, desired(front(instagram)))
        assertEquals(AccessState.ON, desired(front(youtube)))
    }

    @Test
    fun `off for a payment app, the launcher or reel counter itself`() {
        assertEquals(AccessState.OFF, desired(front(gpay)))
        assertEquals(AccessState.OFF, desired(front(launcher)))
        assertEquals(AccessState.OFF, desired(front("com.reelcounter.app")))
    }

    @Test
    fun `off when the front app is unknown`() {
        assertEquals(AccessState.OFF, desired(emptyMap()))
    }

    @Test
    fun `off with the screen off or locked even in instagram`() {
        assertEquals(AccessState.OFF, desired(front(instagram), screenOn = false))
        assertEquals(AccessState.OFF, desired(front(instagram), unlocked = false))
        assertEquals(AccessState.OFF, desired(front(instagram), screenOn = false, unlocked = false))
    }

    @Test
    fun `off in a tracked app whose counting is switched off`() {
        assertEquals(AccessState.OFF, desired(front(youtube), enabled = setOf(instagram)))
        assertEquals(AccessState.OFF, desired(front(instagram), enabled = emptySet()))
    }

    @Test
    fun `off in split screen with a payment app beside instagram`() {
        assertEquals(AccessState.OFF, desired(front(instagram, gpay)))
    }

    @Test
    fun `on in split screen with instagram beside youtube`() {
        assertEquals(AccessState.ON, desired(front(instagram, youtube)))
    }

    // ---- nextAction ------------------------------------------------------------------

    @Test
    fun `enables only when off and wanted on`() {
        assertEquals(WatcherPolicy.Action.ENABLE, WatcherPolicy.nextAction(AccessState.ON, currentlyEnabled = false))
        assertNull(WatcherPolicy.nextAction(AccessState.ON, currentlyEnabled = true))
    }

    @Test
    fun `disables only when on and wanted off`() {
        assertEquals(WatcherPolicy.Action.DISABLE, WatcherPolicy.nextAction(AccessState.OFF, currentlyEnabled = true))
        assertNull(WatcherPolicy.nextAction(AccessState.OFF, currentlyEnabled = false))
    }

    // ---- resumedSet ------------------------------------------------------------------

    @Test
    fun `instagram then google pay resumed without pauses is off`() {
        val set = WatcherPolicy.resumedSet(listOf(ev(100, RESUMED, instagram), ev(200, RESUMED, gpay)), emptyMap())
        assertEquals(AccessState.OFF, desired(set))
    }

    @Test
    fun `google pay then instagram resumed without pauses is off`() {
        val set = WatcherPolicy.resumedSet(listOf(ev(100, RESUMED, gpay), ev(200, RESUMED, instagram)), emptyMap())
        assertEquals(AccessState.OFF, desired(set))
    }

    @Test
    fun `instagram resumed, paused and resumed again is on`() {
        val events = listOf(ev(100, RESUMED, instagram), ev(200, GONE, instagram), ev(300, RESUMED, instagram))
        assertEquals(AccessState.ON, desired(WatcherPolicy.resumedSet(events, emptyMap())))
    }

    @Test
    fun `switching from google pay to instagram is on once google pay pauses`() {
        val events = listOf(ev(100, RESUMED, gpay), ev(200, GONE, gpay), ev(210, RESUMED, instagram))
        assertEquals(front(instagram), WatcherPolicy.resumedSet(events, emptyMap()))
    }

    @Test
    fun `events are applied oldest first whatever their order in the list`() {
        val events = listOf(ev(300, RESUMED, instagram), ev(200, GONE, instagram), ev(100, RESUMED, instagram))
        assertEquals(front(instagram), WatcherPolicy.resumedSet(events, emptyMap()))
    }

    @Test
    fun `no events keep the previous set`() {
        assertEquals(front(instagram), WatcherPolicy.resumedSet(emptyList(), front(instagram)))
    }

    @Test
    fun `a pause removes the entry from the previous set`() {
        assertEquals(emptyMap<String, String>(), WatcherPolicy.resumedSet(listOf(ev(5, GONE, instagram)), front(instagram)))
    }

    @Test
    fun `activities of one app are tracked separately`() {
        val events = listOf(ev(1, RESUMED, instagram, "A"), ev(2, RESUMED, instagram, "B"), ev(3, GONE, instagram, "A"))
        assertEquals(mapOf("$instagram/B" to instagram), WatcherPolicy.resumedSet(events, emptyMap()))
    }

    @Test
    fun `a replayed overlap window gives the same set`() {
        val events = listOf(ev(100, RESUMED, gpay), ev(200, GONE, gpay), ev(210, RESUMED, instagram))
        val once = WatcherPolicy.resumedSet(events, emptyMap())
        assertEquals(once, WatcherPolicy.resumedSet(events.drop(1), once))
    }

    // ---- latestForeground ------------------------------------------------------------

    @Test
    fun `keeps the previous app when there are no new events`() {
        assertEquals(instagram, WatcherPolicy.latestForeground(emptyList(), instagram))
        assertNull(WatcherPolicy.latestForeground(emptyList(), null))
    }

    @Test
    fun `the newest event wins`() {
        val events = listOf(100L to instagram, 300L to gpay, 200L to youtube)
        assertEquals(gpay, WatcherPolicy.latestForeground(events, instagram))
    }

    @Test
    fun `a single new event replaces the previous app`() {
        assertEquals(launcher, WatcherPolicy.latestForeground(listOf(5L to launcher), instagram))
    }

    @Test
    fun `on equal times the later event in the list wins`() {
        val events = listOf(100L to instagram, 100L to gpay)
        assertEquals(gpay, WatcherPolicy.latestForeground(events, null))
    }

    // ---- nextPollDelay ---------------------------------------------------------------

    private val never = -1L

    private fun delay(now: Long, lastFrontChangeAt: Long, wokeAt: Long, serviceOn: Boolean) =
        WatcherPolicy.nextPollDelay(now, lastFrontChangeAt, wokeAt, serviceOn)

    @Test
    fun `polls fast right after the front app changed`() {
        assertEquals(FAST_POLL_MS, delay(10_000, lastFrontChangeAt = 9_000, wokeAt = never, serviceOn = false))
        assertEquals(FAST_POLL_MS, delay(10_000, lastFrontChangeAt = 9_000, wokeAt = never, serviceOn = true))
    }

    @Test
    fun `polls fast right after the screen came on or was unlocked`() {
        assertEquals(FAST_POLL_MS, delay(10_000, lastFrontChangeAt = never, wokeAt = 10_000, serviceOn = false))
    }

    @Test
    fun `the fast window ends after FAST_WINDOW_MS`() {
        val t = 10_000L
        val justInside = t + FAST_WINDOW_MS - 1
        val atEnd = t + FAST_WINDOW_MS
        assertEquals(FAST_POLL_MS, delay(justInside, t, never, serviceOn = false))
        assertEquals(IDLE_POLL_MS, delay(atEnd, t, never, serviceOn = false))
    }

    @Test
    fun `the later of a front change and a wake decides the fast window`() {
        assertEquals(FAST_POLL_MS, delay(20_000, lastFrontChangeAt = 1_000, wokeAt = 19_000, serviceOn = false))
        assertEquals(FAST_POLL_MS, delay(20_000, lastFrontChangeAt = 19_000, wokeAt = 1_000, serviceOn = false))
    }

    @Test
    fun `in-app rate while the tracked app is in front and nothing changed lately`() {
        assertEquals(IN_APP_POLL_MS, delay(60_000, lastFrontChangeAt = 1_000, wokeAt = 500, serviceOn = true))
    }

    @Test
    fun `idle rate in any other app once nothing changed lately`() {
        assertEquals(IDLE_POLL_MS, delay(60_000, lastFrontChangeAt = 1_000, wokeAt = 500, serviceOn = false))
        assertEquals(IDLE_POLL_MS, delay(60_000, lastFrontChangeAt = never, wokeAt = never, serviceOn = false))
    }

    @Test
    fun `a time after now does not open a fast window`() {
        assertEquals(IDLE_POLL_MS, delay(1_000, lastFrontChangeAt = 5_000, wokeAt = never, serviceOn = false))
    }

    @Test
    fun `leaving a tracked app is never noticed later than in v1_7`() {
        // While the service is on, the next check decides how soon it goes off again.
        val v17PollMs = 750L
        assertTrue(IN_APP_POLL_MS <= v17PollMs)
        assertTrue(FAST_POLL_MS <= v17PollMs)
    }
}
