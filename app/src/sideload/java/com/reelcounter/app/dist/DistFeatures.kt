package com.reelcounter.app.dist

import android.accessibilityservice.AccessibilityService
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reelcounter.app.R
import com.reelcounter.app.data.AppSettings
import com.reelcounter.app.notify.Notifications
import com.reelcounter.app.service.AppWatcher
import com.reelcounter.app.service.PaymentPauser
import com.reelcounter.app.service.WatcherStatus
import com.reelcounter.app.ui.settings.AutoPauseGroup
import com.reelcounter.app.ui.settings.SettingsViewModel
import com.reelcounter.app.ui.today.RestrictedSettingsCard
import kotlinx.coroutines.CancellationException

/**
 * Sideload build: the adb-only extras (see [DistributionFeatures]). App start and resume must never
 * crash because of them, so failures are logged and swallowed (broad catches on purpose).
 */
@Suppress("TooGenericExceptionCaught")
object DistFeatures : DistributionFeatures {
    private const val TAG = "DistFeatures"

    override suspend fun onAppStart(context: Context) {
        val app = context.applicationContext
        createWatcherChannel(app)
        // Safety: tracking switched off for a payment app is never left off (e.g. after a reboot).
        try {
            PaymentPauser.checkOnStart(app)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Payment pause check failed", e)
        }
        syncWatcher(app)
    }

    override suspend fun syncWatcher(context: Context) {
        try {
            AppWatcher.sync(context)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Watcher sync failed", e)
        }
    }

    @Composable
    override fun watcherReady(): Boolean {
        val watcher by WatcherStatus.state.collectAsStateWithLifecycle()
        return watcher.running && !watcher.needsSetup
    }

    override fun paymentHook(service: AccessibilityService): PaymentAppHook = SideloadPaymentHook(service)

    override fun resumeFromTile(context: Context): Boolean =
        PaymentPauser.isPaused(context) && PaymentPauser.canWriteSecureSettings(context) && PaymentPauser.resume(context)

    @Composable
    override fun PaymentSettingsGroup(settings: AppSettings, vm: SettingsViewModel) {
        AutoPauseGroup(settings, vm)
    }

    @Composable
    override fun RestrictedSettingsHelp() {
        RestrictedSettingsCard()
    }

    private fun createWatcherChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val watcher = NotificationChannel(
            Notifications.CHANNEL_WATCHER,
            context.getString(R.string.watcher_channel),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = context.getString(R.string.watcher_channel_desc)
            setShowBadge(false)
        }
        nm.createNotificationChannel(watcher)
    }
}
