package com.reelcounter.app.dist

import android.accessibilityservice.AccessibilityService
import android.app.NotificationManager
import android.content.Context
import androidx.compose.runtime.Composable
import com.reelcounter.app.data.AppSettings
import com.reelcounter.app.notify.Notifications
import com.reelcounter.app.ui.settings.SettingsViewModel

/**
 * Google Play build: none of the adb-only extras (see [DistributionFeatures]). The accessibility
 * service stays on until the user turns it off; the Quick Settings tile pauses it by hand.
 */
object DistFeatures : DistributionFeatures {
    override suspend fun onAppStart(context: Context) {
        // A sideload build's watcher channel has no use here.
        context.getSystemService(NotificationManager::class.java)?.deleteNotificationChannel(Notifications.CHANNEL_WATCHER)
    }

    override suspend fun syncWatcher(context: Context) = Unit

    @Composable
    override fun watcherReady(): Boolean = false

    override fun paymentHook(service: AccessibilityService): PaymentAppHook? = null

    override fun resumeFromTile(context: Context): Boolean = false

    @Composable
    override fun PaymentSettingsGroup(settings: AppSettings, vm: SettingsViewModel) = Unit

    /** Play installs are never blocked by "restricted settings". */
    @Composable
    override fun RestrictedSettingsHelp() = Unit
}
