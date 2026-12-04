package com.reelcounter.app.dist

import android.accessibilityservice.AccessibilityService
import android.content.Context
import androidx.compose.runtime.Composable
import com.reelcounter.app.data.AppSettings
import com.reelcounter.app.ui.settings.SettingsViewModel
import kotlinx.coroutines.CoroutineScope

/**
 * What differs between the two builds. `DistFeatures` in src/sideload implements it with the
 * adb-only extras (install.ps1): the "Only on in Instagram & YouTube" watcher and the automatic
 * pause in payment (UPI) apps. `DistFeatures` in src/play implements it with no-ops, so the Google
 * Play build ships none of that code, its permissions or its components.
 */
interface DistributionFeatures {
    /** App process start: safety checks and starting (or stopping) the watcher. Errors are handled inside. */
    suspend fun onAppStart(context: Context)

    /** Brings the watcher in line with the setting and permissions (cheap; on every app resume). */
    suspend fun syncWatcher(context: Context)

    /** True while the watcher keeps the accessibility service off by design outside Instagram / YouTube. */
    @Composable
    fun watcherReady(): Boolean

    /** Payment-app handling for the tracker service; null when this build has none. */
    fun paymentHook(service: AccessibilityService): PaymentAppHook?

    /** Quick Settings tile tapped while off: turns tracking back on directly if this build can. */
    fun resumeFromTile(context: Context): Boolean

    /** The "Payment apps" group in Settings; draws nothing when this build has none. */
    @Composable
    fun PaymentSettingsGroup(settings: AppSettings, vm: SettingsViewModel)

    /** Setup card help for Android 13+ "restricted settings" (sideload installs only); nothing on Play. */
    @Composable
    fun RestrictedSettingsHelp()
}

/** Payment (UPI) apps seen by the tracker service. Main thread only, except [start]'s loading. */
interface PaymentAppHook {
    /** Service connected: find the payment apps and listen to their window changes. */
    fun start(scope: CoroutineScope)

    /** Service destroyed. */
    fun stop()

    /** True for a payment app found by [start] (never Instagram, YouTube or Reel Counter). */
    fun isPaymentApp(pkg: String): Boolean

    /**
     * A payment app came to the front and the tracker has already taken its windows down.
     * Returns true when the service should switch itself off now (disableSelf).
     */
    fun onPaymentAppFront(pkg: String, autoPause: Boolean): Boolean
}
