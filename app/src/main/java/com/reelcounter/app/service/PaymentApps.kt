package com.reelcounter.app.service

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import com.reelcounter.app.data.TrackedApp

/**
 * Finds the payment (UPI) apps on this phone: every app that can open a "upi://pay" link. Only
 * package names; nothing else about them is read. Cached for [CACHE_TTL_MS].
 */
object PaymentApps {
    private const val TAG = "PaymentApps"
    private const val CACHE_TTL_MS = 10 * 60_000L
    private val UPI_PAY: Uri = Uri.parse("upi://pay")

    private val cache = ExpiringValue<Set<String>>(CACHE_TTL_MS)

    fun find(context: Context): Set<String> = cache.get(System.currentTimeMillis()) { query(context) }

    /** Forgets the cached list, so the next [find] asks the system again. */
    fun invalidate() = cache.invalidate()

    /**
     * Calls [onChange] whenever an app is installed, updated, removed or enabled/disabled, so a
     * payment app that arrives while the service runs is picked up. Returns null if registering
     * failed; pass the result to [stopWatchingInstalls].
     */
    fun watchInstalls(context: Context, onChange: () -> Unit): BroadcastReceiver? {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                invalidate()
                onChange()
            }
        }
        // Own filter: a data scheme on the screen receiver's filter would stop screen broadcasts matching.
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        }
        return try {
            ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            receiver
        } catch (e: SecurityException) {
            Log.w(TAG, "Package receiver registration failed", e)
            null
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Package receiver registration failed", e)
            null
        }
    }

    fun stopWatchingInstalls(context: Context, receiver: BroadcastReceiver) {
        try {
            context.unregisterReceiver(receiver)
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Package receiver unregister failed", e)
        }
    }

    private fun query(context: Context): Set<String> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_VIEW, UPI_PAY)
        val resolved: List<ResolveInfo> = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(intent, 0)
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "Can't list UPI apps", e)
            emptyList()
        }
        val own = context.packageName
        return resolved
            .mapNotNull { it.activityInfo?.packageName }
            .filter { it != own && TrackedApp.fromPackage(it) == null }
            .toSet()
    }

    /**
     * Lets payment-app window changes reach [service] (Instagram and YouTube stay in the list).
     * Every other field of its configuration is kept as it is.
     */
    fun listenTo(service: AccessibilityService, paymentApps: Set<String>) {
        val info = service.serviceInfo ?: return
        info.packageNames = (TrackedApp.allPackages + paymentApps).toTypedArray()
        service.serviceInfo = info
    }
}
