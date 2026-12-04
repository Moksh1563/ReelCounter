package com.reelcounter.app.service

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import com.reelcounter.app.data.ReelRepository
import java.io.IOException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** What the "Only on in Instagram & YouTube" watcher is doing, for Settings and Today. */
data class WatcherState(
    /** [AppWatchService] is running. */
    val running: Boolean = false,
    /** Last switch it made, e.g. "ENABLE com.instagram.android"; null before the first. */
    val lastAction: String? = null,
    /** The mode is on but a permission is missing, so nothing is switched. */
    val needsSetup: Boolean = false,
)

object WatcherStatus {
    private val _state = MutableStateFlow(WatcherState())
    val state: StateFlow<WatcherState> = _state.asStateFlow()

    internal fun update(transform: (WatcherState) -> WatcherState) = _state.update(transform)
}

/**
 * Starts or stops [AppWatchService] to match the "Only on in Instagram & YouTube" setting and the
 * two adb-only permissions it needs (WRITE_SECURE_SETTINGS and usage access).
 */
object AppWatcher {
    private const val TAG = "AppWatcher"
    private const val PREFS = "app_watcher"
    private const val KEY_ACTIVE = "active"

    /**
     * True while the watcher owns the accessibility service's on/off state (mode on, set up and
     * started). Kept on disk so other components (and a fresh process) see it at once.
     */
    fun isActive(ctx: Context): Boolean = prefs(ctx).getBoolean(KEY_ACTIVE, false)

    /**
     * Brings the watcher in line with the setting and permissions. When the user turns the mode
     * off, the accessibility service is switched back on (the behaviour before this mode).
     */
    suspend fun sync(context: Context) {
        val app = context.applicationContext
        val mode = try {
            ReelRepository.get(app).settings.current().onlyInTrackedApps
        } catch (e: IOException) {
            Log.w(TAG, "Settings unreadable; leaving the watcher as it is", e)
            return
        }
        val canWrite = PaymentPauser.canWriteSecureSettings(app)
        val usage = PaymentPauser.hasUsageAccess(app)
        WatcherStatus.update { it.copy(needsSetup = mode && !(canWrite && usage)) }
        val wasActive = isActive(app)
        if (mode && canWrite && usage) {
            // A failed start while it is already running (e.g. from the background) changes nothing.
            if (start(app) || WatcherStatus.state.value.running) markActive(app, true)
            return
        }
        markActive(app, false)
        app.stopService(Intent(app, AppWatchService::class.java))
        // Turned off by the user: back to the behaviour before this mode (service on everywhere).
        val turnedOff = wasActive && !mode
        if (turnedOff && canWrite && AccessibilityToggle.setEnabled(app, on = true)) {
            DiagnosticsLog.log(DiagnosticsLog.WATCHER, "mode off: ENABLE")
        }
    }

    private fun start(app: Context): Boolean = try {
        ContextCompat.startForegroundService(app, Intent(app, AppWatchService::class.java))
        true
    } catch (e: IllegalStateException) {
        // Android 12+: not allowed to start a foreground service from the background right now.
        Log.w(TAG, "Could not start the watcher now", e)
        false
    } catch (e: SecurityException) {
        Log.w(TAG, "Could not start the watcher", e)
        false
    }

    /** Set by [sync] and by [AppWatchService] when it starts (also after a restart by the system). */
    internal fun markActive(ctx: Context, active: Boolean) {
        prefs(ctx).edit(commit = true) { putBoolean(KEY_ACTIVE, active) }
    }

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
