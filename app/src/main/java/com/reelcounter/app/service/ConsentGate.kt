package com.reelcounter.app.service

/**
 * Whether the accessibility service may read screens, save anything or draw windows. Pure logic.
 *
 * Play build: only after the user agreed to the in-app disclosure. The service can be switched on
 * straight from Settings > Accessibility (or come back on after a reinstall or restore) without the
 * app ever being opened, and it must stay idle until then.
 * Sideload build: no gate. Users updating from 1.8 never saw the dialog, so gating it would
 * silently stop their tracking.
 */
object ConsentGate {
    fun mayRun(playBuild: Boolean, consented: Boolean): Boolean = !playBuild || consented

    /** Play build only: the service is on but the user hasn't agreed yet, so ask them. */
    fun shouldAsk(playBuild: Boolean, consented: Boolean): Boolean = !mayRun(playBuild, consented)
}
