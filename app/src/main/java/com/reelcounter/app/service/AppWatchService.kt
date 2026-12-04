package com.reelcounter.app.service

import android.app.KeyguardManager
import android.app.Notification
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.reelcounter.app.R
import com.reelcounter.app.data.ReelRepository
import com.reelcounter.app.data.TrackedApp
import com.reelcounter.app.notify.Notifications
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * "Only on in Instagram & YouTube": keeps Reel Counter's accessibility service switched off except
 * while Instagram or YouTube is the app in front, so payment apps never see it on. A foreground
 * service (not accessibility): while the screen is on it reads which app is in front from usage
 * events (package names only) and switches the service with [AccessibilityToggle]. Checks are fast
 * for a few seconds after the front app changes or the screen wakes, at the v1.7 rate while the
 * service is on, and slower otherwise (see [WatcherPolicy.nextPollDelay]).
 * Screen off or locked, front app unknown, or any error: off. All work runs on one thread.
 */
class AppWatchService : Service() {
    private val thread = HandlerThread("app-watcher")
    private lateinit var handler: Handler
    private var scope: CoroutineScope? = null
    private var receiverRegistered = false

    /** Packages of the tracked apps whose counting is on; empty (so: off) until settings load. */
    @Volatile private var trackedPackages: Set<String> = emptySet()

    // Touched only on [thread].
    /** Activities resumed now ("package/class" to package); empty means unknown, so off. */
    private var resumed: Map<String, String> = emptyMap()
    private var lastQueryTime = 0L

    /** Front packages at the last read, and when they last changed / the screen last woke (elapsed realtime; -1: never). */
    private var frontPackages: Set<String> = emptySet()
    private var lastFrontChangeAt = NEVER
    private var wokeAt = NEVER

    /** What the last check asked for; decides the poll rate. */
    private var lastDesired = AccessState.OFF

    /** Written on [thread] and by [onDestroy] on the main thread. */
    @Volatile private var polling = false

    private val tick = Runnable { pollOnce() }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> onScreenOff()
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> startPolling()
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        thread.start()
        handler = Handler(thread.looper)
        registerScreenReceiver()
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO).also { watchSettings(it) }
        // Also after a restart by the system: from now on the watcher owns the service's state.
        AppWatcher.markActive(this, true)
        WatcherStatus.update { it.copy(running = true) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Every startForegroundService needs its own startForeground, so always call it.
        // Refused: onForegroundRefused already stops the service, so do not start polling.
        if (showNotification(needsSetup = false)) handler.post { startPolling() }
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        polling = false
        if (receiverRegistered) {
            try {
                unregisterReceiver(screenReceiver)
            } catch (e: IllegalArgumentException) {
                Log.w(TAG, "Screen receiver unregister failed", e)
            }
            receiverRegistered = false
        }
        scope?.cancel()
        scope = null
        // Stopped while the mode still owns the state (not by the user turning it off): leave it off.
        val stillActive = AppWatcher.isActive(this)
        handler.post {
            polling = false
            // Runs after any in-flight tick on [thread], so its ENABLE cannot land after this OFF.
            if (stillActive) switchOffIfAllowed()
        }
        thread.quitSafely() // delivers the post above, drops later delayed ticks
        WatcherStatus.update { it.copy(running = false) }
        super.onDestroy()
    }

    private fun registerScreenReceiver() {
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        try {
            ContextCompat.registerReceiver(this, screenReceiver, filter, null, handler, ContextCompat.RECEIVER_NOT_EXPORTED)
            receiverRegistered = true
        } catch (e: IllegalArgumentException) {
            // Polling still sees screen off / locked through PowerManager and KeyguardManager.
            Log.w(TAG, "Screen receiver registration failed", e)
        }
    }

    private fun watchSettings(scope: CoroutineScope) {
        scope.launch {
            try {
                ReelRepository.get(applicationContext).settings.settings
                    .map { s -> TrackedApp.entries.filter { it.name in s.enabledApps }.flatMap { it.packages }.toSet() }
                    .distinctUntilChanged()
                    .collect { packages ->
                        trackedPackages = packages
                        handler.post { if (polling) applyFront() }
                    }
            } catch (e: IOException) {
                Log.w(TAG, "Settings unreadable; staying off", e)
                trackedPackages = emptySet()
                handler.post { if (polling) applyFront() }
            }
        }
    }

    // ------------------------------------------------------------------ polling (on [thread])

    private fun startPolling() {
        // Start, screen on or unlock: poll fast for a while (also when already polling).
        wokeAt = SystemClock.elapsedRealtime()
        if (polling) {
            handler.removeCallbacks(tick)
            handler.post(tick)
            return
        }
        polling = true
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    private fun onScreenOff() {
        polling = false
        handler.removeCallbacks(tick)
        resumed = emptyMap()
        frontPackages = emptySet()
        lastQueryTime = 0L
        lastDesired = AccessState.OFF
        applyState(AccessState.OFF)
    }

    private fun pollOnce() {
        if (!polling) return
        if (!PaymentPauser.canWriteSecureSettings(this) || !PaymentPauser.hasUsageAccess(this)) {
            onSetupMissing()
            return
        }
        if (!isScreenOn()) {
            onScreenOff()
            return
        }
        if (isLocked()) {
            // Off until unlocked; USER_PRESENT starts polling again.
            onScreenOff()
            return
        }
        readFront()
        applyFront()
        val serviceOn = lastDesired == AccessState.ON
        handler.postDelayed(tick, WatcherPolicy.nextPollDelay(SystemClock.elapsedRealtime(), lastFrontChangeAt, wokeAt, serviceOn))
    }

    /**
     * Updates [resumed] from new usage events; a failed read makes it unknown (empty), and the next
     * read rebuilds it from [INITIAL_LOOKBACK_MS].
     */
    private fun readFront() {
        val now = System.currentTimeMillis()
        val from = if (lastQueryTime <= 0L || lastQueryTime > now) now - INITIAL_LOOKBACK_MS else lastQueryTime - OVERLAP_MS
        val events = FrontApp.events(this, from, now)
        if (events == null) {
            resumed = emptyMap()
            lastQueryTime = 0L
        } else {
            resumed = WatcherPolicy.resumedSet(events, resumed)
            lastQueryTime = now
        }
        val pkgs = resumed.values.toSet()
        if (pkgs != frontPackages) {
            frontPackages = pkgs
            lastFrontChangeAt = SystemClock.elapsedRealtime()
        }
    }

    private fun applyFront() {
        val desired = WatcherPolicy.desired(resumed, trackedPackages, isScreenOn(), unlocked = !isLocked())
        lastDesired = desired
        applyState(desired)
    }

    /**
     * The apps on screen for the log: only Instagram, YouTube and payment apps are named, any other
     * app is "other", so the log is no record of which apps the user opens; "-" when unknown.
     */
    private fun frontLabel(): String {
        val pkgs = resumed.values.toSortedSet()
        if (pkgs.isEmpty()) return "-"
        val payment = PaymentApps.find(this)
        return pkgs.map { pkg -> pkg.takeIf { TrackedApp.fromPackage(it) != null || it in payment } ?: "other" }
            .distinct()
            .joinToString("+")
    }

    private fun isScreenOn(): Boolean = getSystemService(PowerManager::class.java)?.isInteractive ?: false

    private fun isLocked(): Boolean = getSystemService(KeyguardManager::class.java)?.isKeyguardLocked ?: true

    private fun switchOffIfAllowed() {
        if (PaymentPauser.canWriteSecureSettings(this) && ServiceStatus.isEnabled(this)) {
            AccessibilityToggle.setEnabled(this, on = false)
        }
    }

    private fun applyState(desired: AccessState) {
        // A stop has begun (see onDestroy): never switch on any more.
        if (!polling && desired == AccessState.ON) return
        val action = WatcherPolicy.nextAction(desired, ServiceStatus.isEnabled(this)) ?: return
        val ok = AccessibilityToggle.setEnabled(this, on = action == WatcherPolicy.Action.ENABLE)
        val label = "$action ${frontLabel()}"
        DiagnosticsLog.log(DiagnosticsLog.WATCHER, if (ok) label else "$label failed")
        if (ok) {
            WatcherStatus.update { it.copy(lastAction = label) }
        } else {
            onSetupMissing()
        }
    }

    /** A permission is gone: switch off if still possible, stop polling, and say so. */
    private fun onSetupMissing() {
        polling = false
        handler.removeCallbacks(tick)
        switchOffIfAllowed()
        WatcherStatus.update { it.copy(needsSetup = true) }
        showNotification(needsSetup = true)
    }

    // ------------------------------------------------------------------ notification

    /** Starts (or updates) the foreground notification; false when the system refused it. */
    private fun showNotification(needsSetup: Boolean): Boolean {
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        return try {
            ServiceCompat.startForeground(this, NOTIFICATION_ID, buildNotification(needsSetup), type)
            true
        } catch (e: IllegalStateException) {
            onForegroundRefused(e)
            false
        } catch (e: SecurityException) {
            onForegroundRefused(e)
            false
        }
    }

    /** Cannot run (e.g. restarted in the background): never leave the service on, then stop. */
    private fun onForegroundRefused(e: Exception) {
        Log.w(TAG, "Could not start in the foreground", e)
        switchOffIfAllowed()
        stopSelf()
    }

    private fun buildNotification(needsSetup: Boolean): Notification = NotificationCompat.Builder(this, Notifications.CHANNEL_WATCHER)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle(getString(R.string.watcher_notify_title))
        .setContentText(getString(if (needsSetup) R.string.watcher_notify_setup else R.string.watcher_notify_text))
        .setPriority(NotificationCompat.PRIORITY_LOW)
        .setCategory(NotificationCompat.CATEGORY_SERVICE)
        .setOngoing(true)
        .setSilent(true)
        .setShowWhen(false)
        .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        .setContentIntent(Notifications.openAppIntent(this))
        .build()

    private companion object {
        const val TAG = "AppWatchService"
        const val NOTIFICATION_ID = 1101

        const val NEVER = -1L

        /** First read after a start or screen-on looks this far back for the last app opened. */
        const val INITIAL_LOOKBACK_MS = 10 * 60_000L

        /** Each read overlaps the previous one, so an event recorded late is not missed. */
        const val OVERLAP_MS = 2_000L
    }
}
