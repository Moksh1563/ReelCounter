package com.reelcounter.app.service

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.text.TextUtils
import com.reelcounter.app.data.TrackedApp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Process-wide view of the tracking service's state, for the UI. */
object ServiceStatus {
    private val _running = MutableStateFlow(false)

    /** True between onServiceConnected and onUnbind/onDestroy of [ReelTrackerService]. */
    val running: StateFlow<Boolean> = _running.asStateFlow()

    private val _liveFeed = MutableStateFlow<TrackedApp?>(null)

    /** App whose short-video feed is on screen right now, else null. */
    val liveFeed: StateFlow<TrackedApp?> = _liveFeed.asStateFlow()

    internal fun setRunning(running: Boolean) {
        _running.value = running
    }

    internal fun setLiveFeed(app: TrackedApp?) {
        _liveFeed.value = app
    }

    /** True when the user has enabled [ReelTrackerService] in Accessibility settings. */
    fun isEnabled(context: Context): Boolean {
        val expected = ComponentName(context, ReelTrackerService::class.java)
        val flat = try {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        } catch (e: Exception) {
            null
        } ?: return false
        val splitter = TextUtils.SimpleStringSplitter(':')
        splitter.setString(flat)
        while (splitter.hasNext()) {
            val component = ComponentName.unflattenFromString(splitter.next())
            if (component != null && component == expected) return true
        }
        return false
    }

    /** Intent that opens the system Accessibility settings screen. */
    fun accessibilitySettingsIntent(): Intent =
        Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}
