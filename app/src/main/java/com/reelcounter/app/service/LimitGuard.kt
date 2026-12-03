package com.reelcounter.app.service

import android.accessibilityservice.AccessibilityService
import android.os.Handler
import android.os.Looper
import com.reelcounter.app.data.AppSettings
import com.reelcounter.app.data.Days
import com.reelcounter.app.data.TrackedApp

/**
 * Decides when to cover a feed with the time's-up screen and when to suggest a break.
 *
 * Owns the [TimesUpOverlay], a [BreakCounter] and the snooze state. A snooze ("N more minutes")
 * lasts until `now + snoozeMinutes` and never carries over into the next day.
 *
 * When a snooze runs out nothing else may happen on screen (the user just watches), so the guard
 * calls [requestUpdate] at that moment; the service should answer with a fresh [update] call.
 * [onClose] runs after the user taps "Close <App>" (the user has been sent home), so the service
 * can end the watch session at once instead of waiting for its idle watchdog.
 *
 * Main thread only.
 */
class LimitGuard(
    service: AccessibilityService,
    private val requestUpdate: () -> Unit = {},
    private val onClose: () -> Unit = {},
) {
    private val handler = Handler(Looper.getMainLooper())
    private val overlay = TimesUpOverlay(service, onSnooze = ::onSnooze, onClose = onClose)
    private val breaks = BreakCounter()

    private var snoozedUntil = 0L

    /** Day key the snooze was granted on; a snooze from another day is ignored. */
    private var snoozeDay: String? = null

    private val snoozeEndRunnable = Runnable { requestUpdate() }

    /** True while the time's-up screen or the break nudge is on screen. */
    val isShowing: Boolean get() = overlay.isShowing

    /** True while the full-screen time's-up cover is up. */
    val isBlocking: Boolean get() = overlay.kind == TimesUpOverlay.Kind.TIMES_UP

    /**
     * Shows, refreshes or hides the time's-up screen. Call after every engine dispatch and
     * whenever today's counts or the settings change. [currentFeed] is the feed on screen (null
     * when none); the cover is only ever shown over a feed.
     */
    fun update(currentFeed: TrackedApp?, state: LimitState, settings: AppSettings, now: Long) {
        expireSnoozeIfNewDay(now)
        val reason = currentFeed?.let { LimitPolicy.blockReason(it, state, settings, snoozedUntil, now) }
        if (currentFeed == null || reason == null) {
            // Leaving the feed also clears a nudge: it is about the sitting that just ended.
            if (currentFeed == null || isBlocking) overlay.hide()
            return
        }
        overlay.showTimesUp(reason, currentFeed, settings.snoozeMinutes)
    }

    /**
     * A reel in [app] was newly counted. Shows the break nudge each time the streak reaches
     * [AppSettings.breakEvery] (unless the time's-up screen is already up).
     */
    fun onReelCounted(app: TrackedApp, settings: AppSettings) {
        val every = settings.breakEvery
        if (breaks.onCounted(app, every) && !isBlocking) overlay.showNudge(app, every)
    }

    /** The watch session ended: the next reel starts a new streak. */
    fun onSessionEnded() {
        breaks.onSessionEnded()
    }

    /** Hides everything and stops timers. Call from onUnbind/onDestroy. */
    fun release() {
        handler.removeCallbacks(snoozeEndRunnable)
        overlay.hide()
    }

    private fun onSnooze(minutes: Int) {
        val now = System.currentTimeMillis()
        snoozedUntil = now + minutes * MINUTE_MS
        snoozeDay = Days.keyOf(now)
        handler.removeCallbacks(snoozeEndRunnable)
        handler.postDelayed(snoozeEndRunnable, minutes * MINUTE_MS + SNOOZE_SLACK_MS)
    }

    /** True when [app] has reached a limit and isn't snoozed: a cover would appear in its feed. */
    fun wantsCover(app: TrackedApp, state: LimitState, settings: AppSettings, now: Long): Boolean {
        expireSnoozeIfNewDay(now)
        return LimitPolicy.blockReason(app, state, settings, snoozedUntil, now) != null
    }

    private fun expireSnoozeIfNewDay(now: Long) {
        val day = snoozeDay ?: return
        if (Days.keyOf(now) != day) {
            snoozedUntil = 0L
            snoozeDay = null
            handler.removeCallbacks(snoozeEndRunnable)
        }
    }

    private companion object {
        const val MINUTE_MS = 60_000L

        /** Re-check just after the snooze ends, so `now < snoozedUntil` is already false. */
        const val SNOOZE_SLACK_MS = 250L
    }
}
