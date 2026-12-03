package com.reelcounter.app.service

import com.reelcounter.app.data.OverlayMode
import com.reelcounter.app.data.TrackedApp

/**
 * Decides whether any Reel Counter window (counter bubble, time's-up cover, break nudge) may be
 * on screen. Pure logic, no Android types.
 *
 * The rule that matters: an overlay is only ever shown while Instagram or YouTube itself is the
 * app in front. Payment (UPI) and banking apps refuse taps while another app draws over them, so
 * a window left over Google Pay, PhonePe, Paytm or a bank app would break payments. An unknown
 * front app (no readable window) counts as "not tracked": not showing is always the safe answer.
 */
object OverlayGate {

    /** True only when [frontPackage] is a tracked app that the user has switched on. */
    fun isTrackedFront(frontPackage: String?, enabledApps: Set<String>): Boolean {
        val app = TrackedApp.fromPackage(frontPackage) ?: return false
        return app.name in enabledApps
    }

    /**
     * Split screen and floating windows: every visible app window must be a tracked, enabled app.
     * A UPI app sharing the screen with Instagram must never get a window drawn over it. No
     * windows, or one whose package can't be read, means "not allowed".
     */
    fun allAppWindowsTracked(appWindowPackages: List<String?>, enabledApps: Set<String>): Boolean =
        appWindowPackages.isNotEmpty() && appWindowPackages.all { isTrackedFront(it, enabledApps) }

    /**
     * Whether the counter bubble should be visible.
     * - [OverlayMode.IN_FEED]: while a Reels / Shorts feed is on screen.
     * - [OverlayMode.ALWAYS]: anywhere inside Instagram or YouTube.
     * Never over another app ([trackedFront] false), and never with the screen off or locked.
     */
    fun bubbleWanted(mode: Int, inFeed: Boolean, trackedFront: Boolean, inUse: Boolean): Boolean {
        if (!inUse || !trackedFront) return false
        return when (mode) {
            OverlayMode.IN_FEED -> inFeed
            OverlayMode.ALWAYS -> true
            else -> false
        }
    }
}
