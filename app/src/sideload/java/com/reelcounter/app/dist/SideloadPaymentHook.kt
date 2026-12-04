package com.reelcounter.app.dist

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.reelcounter.app.service.AppWatcher
import com.reelcounter.app.service.DiagnosticsLog
import com.reelcounter.app.service.PaymentApps
import com.reelcounter.app.service.PaymentPausePolicy
import com.reelcounter.app.service.PaymentPauser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Finds the payment (UPI) apps (package names only), lets their window changes reach the tracker,
 * and switches the service off while one is open (see [PaymentPauser] and [AppWatcher]).
 */
internal class SideloadPaymentHook(private val service: AccessibilityService) : PaymentAppHook {
    private val handler = Handler(Looper.getMainLooper())

    @Volatile
    private var paymentApps: Set<String> = emptySet()

    /** Reloads [paymentApps] when apps are installed or updated; main thread only. */
    private var packageReceiver: BroadcastReceiver? = null
    private var scope: CoroutineScope? = null

    override fun start(scope: CoroutineScope) {
        this.scope = scope
        // A payment app installed or updated while the service runs is picked up without a restart.
        if (packageReceiver == null) {
            packageReceiver = PaymentApps.watchInstalls(service) { this.scope?.let { load(it) } }
        }
        load(scope)
        PaymentPauser.onServiceRunning(service)
    }

    override fun stop() {
        packageReceiver?.let { PaymentApps.stopWatchingInstalls(service, it) }
        packageReceiver = null
        scope = null
    }

    override fun isPaymentApp(pkg: String): Boolean = PaymentPausePolicy.isPaymentApp(pkg, paymentApps)

    override fun onPaymentAppFront(pkg: String, autoPause: Boolean): Boolean {
        if (AppWatcher.isActive(service)) {
            // "Only on in Instagram & YouTube": off at once, without waiting for the watcher's next check.
            DiagnosticsLog.log(DiagnosticsLog.WATCHER, "payment app in front: DISABLE $pkg")
            return true
        }
        val pause = PaymentPausePolicy.shouldPause(
            pkg,
            paymentApps,
            autoPause = autoPause,
            canWriteSecure = PaymentPauser.canWriteSecureSettings(service),
        )
        DiagnosticsLog.log(DiagnosticsLog.SERVICE, "payment app in front: $pkg pause=$pause")
        if (pause && !PaymentPauser.pause(service, pkg)) {
            DiagnosticsLog.log(DiagnosticsLog.SERVICE, "auto-pause failed (permission missing)")
        }
        return false
    }

    /** Finds the payment apps and lets their window changes reach the tracker. Never crashes the service. */
    @Suppress("TooGenericExceptionCaught")
    private fun load(scope: CoroutineScope) {
        scope.launch {
            try {
                val found = PaymentApps.find(service.applicationContext)
                handler.post {
                    paymentApps = found
                    try {
                        PaymentApps.listenTo(service, found)
                    } catch (e: RuntimeException) {
                        Log.w(TAG, "Listening to payment apps failed", e)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Listing payment apps failed", e)
            }
        }
    }

    private companion object {
        const val TAG = "PaymentHook"
    }
}
