package com.reelcounter.app.service

import com.reelcounter.app.data.OverlayMode
import com.reelcounter.app.data.TrackedApp
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayGateTest {

    private val both = TrackedApp.entries.map { it.name }.toSet()

    // ---- which app is in front ----------------------------------------------------

    @Test
    fun `instagram and youtube in front allow overlays`() {
        assertTrue(OverlayGate.isTrackedFront("com.instagram.android", both))
        assertTrue(OverlayGate.isTrackedFront("com.google.android.youtube", both))
    }

    @Test
    fun `upi and other apps in front never allow overlays`() {
        listOf(
            // Google Pay
            "com.google.android.apps.nbu.paisa.user",
            "com.phonepe.app",
            "net.one97.paytm",
            // BHIM
            "in.org.npci.upiapp",
            "com.sbi.upi",
            "com.whatsapp",
            "com.google.android.apps.nexuslauncher",
        ).forEach { assertFalse(it, OverlayGate.isTrackedFront(it, both)) }
    }

    @Test
    fun `unknown front app or system ui never allows overlays`() {
        assertFalse(OverlayGate.isTrackedFront(null, both))
        assertFalse(OverlayGate.isTrackedFront("com.android.systemui", both))
        assertFalse(OverlayGate.isTrackedFront("com.reelcounter.app", both))
    }

    @Test
    fun `a tracked app that is switched off does not allow overlays`() {
        assertFalse(OverlayGate.isTrackedFront("com.instagram.android", setOf(TrackedApp.YOUTUBE.name)))
    }

    // ---- split screen / floating windows --------------------------------------------

    @Test
    fun `split screen with a upi app in the other half blocks overlays`() {
        assertFalse(OverlayGate.allAppWindowsTracked(listOf("com.instagram.android", "com.phonepe.app"), both))
    }

    @Test
    fun `instagram and youtube side by side allow overlays`() {
        assertTrue(OverlayGate.allAppWindowsTracked(listOf("com.instagram.android", "com.google.android.youtube"), both))
    }

    @Test
    fun `an app window whose package can't be read blocks overlays`() {
        assertFalse(OverlayGate.allAppWindowsTracked(listOf("com.instagram.android", null), both))
    }

    @Test
    fun `no readable app windows blocks overlays`() {
        assertFalse(OverlayGate.allAppWindowsTracked(emptyList(), both))
    }

    // ---- bubble ---------------------------------------------------------------------

    @Test
    fun `bubble in feed mode shows only while the feed is on screen over a tracked app`() {
        assertTrue(OverlayGate.bubbleWanted(OverlayMode.IN_FEED, inFeed = true, trackedFront = true, inUse = true))
        assertFalse(OverlayGate.bubbleWanted(OverlayMode.IN_FEED, inFeed = false, trackedFront = true, inUse = true))
    }

    @Test
    fun `bubble never shows over another app, whatever the mode or feed state`() {
        for (mode in listOf(OverlayMode.IN_FEED, OverlayMode.ALWAYS)) {
            assertFalse(OverlayGate.bubbleWanted(mode, inFeed = true, trackedFront = false, inUse = true))
        }
    }

    @Test
    fun `always mode means anywhere inside instagram or youtube`() {
        assertTrue(OverlayGate.bubbleWanted(OverlayMode.ALWAYS, inFeed = false, trackedFront = true, inUse = true))
    }

    @Test
    fun `bubble is off when disabled or when the phone is locked or the screen is off`() {
        assertFalse(OverlayGate.bubbleWanted(OverlayMode.OFF, inFeed = true, trackedFront = true, inUse = true))
        assertFalse(OverlayGate.bubbleWanted(OverlayMode.ALWAYS, inFeed = true, trackedFront = true, inUse = false))
    }
}
