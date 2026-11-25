package com.reelcounter.app.service

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.content.ContextCompat
import com.reelcounter.app.data.AppSettings
import com.reelcounter.app.data.Days
import com.reelcounter.app.data.OverlayMode
import com.reelcounter.app.data.ReelRepository
import com.reelcounter.app.data.TrackedApp
import com.reelcounter.app.notify.Notifications
import com.reelcounter.app.widget.ReelWidget
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Counts short videos in the tracked apps.
 *
 * Threading: all accessibility callbacks, the screen-off receiver and the Handler timers run on
 * the main thread, so [engine] and [detector] are only touched from there. Database work goes
 * through [Persister] on Dispatchers.IO.
 *
 * Scopes: [serviceScope] (created in onServiceConnected, cancelled in onDestroy) only collects
 * settings. Writes go to [Persister], a process-lifetime queue that is never cancelled, so the
 * session flushed in onUnbind/onDestroy is still written after the service scope is cancelled
 * (no runBlocking on the main thread). Writes run one at a time in submission order, so the
 * count read after inserting a reel already includes it.
 */
class ReelTrackerService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private val engine = ReelCounterEngine()
    private val detector = FeedDetector()
    private val fingerprinter = FeedFingerprinter()

    /** Increments on every landing; a delayed fingerprint retry only runs if it is still current. */
    private var landingSeq = 0L

    /** Landings whose delayed fingerprint read hasn't run yet (main thread only). */
    private val pendingLandings = LinkedHashMap<Long, EngineAction.ReelLanded>()
    private val repo: ReelRepository by lazy { ReelRepository.get(applicationContext) }

    private var serviceScope: CoroutineScope? = null

    @Volatile
    private var settings = AppSettings()

    /** False until DataStore emits (or fails); events are ignored meanwhile so defaults never count. */
    @Volatile
    private var settingsLoaded = false

    /** Size of the last fully scanned window of a tracked app. */
    private var windowWidth = 0
    private var windowHeight = 0

    private var receiverRegistered = false
    private var watchdogScheduled = false

    /** Floating total-count bubble; main thread only. Null outside onServiceConnected..onDestroy. */
    private var overlay: OverlayController? = null

    /** Today's total across all apps; null until Room's first emission. Main thread only. */
    private var todayCount: Int? = null

    /** Wakes the day-key ticker early (screen on, clock/date/timezone changes). */
    private val dayTick = Channel<Unit>(Channel.CONFLATED)

    private val powerManager by lazy { getSystemService(PowerManager::class.java) }
    private val keyguardManager by lazy { getSystemService(KeyguardManager::class.java) }

    private val timerRunnable = Runnable { safely { dispatch(engine.tick(System.currentTimeMillis())) } }
    private val watchdogRunnable = Runnable { safely { onWatchdog() } }
    private val frontCheckRunnable = Runnable { safely { onFrontCheck() } }

    /** Screen off ends sessions; screen on / unlock / clock changes re-check the bubble and day. */
    private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) {
                safely { dispatch(engine.onPassiveEnd(System.currentTimeMillis())) }
            } else {
                dayTick.trySend(Unit)
            }
            safely { refreshOverlay() }
        }
    }

    // ------------------------------------------------------------------ lifecycle

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun onServiceConnected() {
        super.onServiceConnected()
        serviceScope?.cancel()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        serviceScope = scope
        if (overlay == null) {
            val repository = repo
            overlay = OverlayController(this) { x, y ->
                Persister.submit { repository.settings.setOverlayPosition(x, y) }
            }
        }
        scope.launch {
            try {
                repo.settings.settings.collect {
                    settings = it
                    settingsLoaded = true
                    handler.post { safely { refreshOverlay() } }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Settings collection failed; keeping defaults", e)
                settingsLoaded = true // keep defaults rather than leaving the service dead
                handler.post { safely { refreshOverlay() } }
            }
        }
        // Today's total across every app for the bubble. The day key is re-derived at least every
        // minute (and right after midnight, screen-on or clock changes) so it resets at midnight.
        scope.launch {
            try {
                flow {
                    while (true) {
                        emit(Days.today())
                        val now = System.currentTimeMillis()
                        val wait = (Days.startOfNextDay(now) - now).coerceIn(1_000L, 60_000L) + 50L
                        withTimeoutOrNull(wait) { dayTick.receive() }
                    }
                }
                    .distinctUntilChanged()
                    // Each new day (and at service start): drop yesterday's video fingerprints.
                    .onEach { day ->
                        try {
                            repo.pruneSeen(day)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Log.w(TAG, "Pruning seen fingerprints failed", e)
                        }
                    }
                    .flatMapLatest { day -> repo.countForDay(day) }
                    .collect { c ->
                        handler.post {
                            safely {
                                todayCount = c
                                refreshOverlay()
                            }
                        }
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Today count observation failed", e)
            }
        }
        if (!receiverRegistered) {
            try {
                ContextCompat.registerReceiver(
                    this,
                    screenOffReceiver,
                    IntentFilter().apply {
                        addAction(Intent.ACTION_SCREEN_OFF)
                        addAction(Intent.ACTION_SCREEN_ON)
                        addAction(Intent.ACTION_USER_PRESENT)
                        addAction(Intent.ACTION_DATE_CHANGED)
                        addAction(Intent.ACTION_TIME_CHANGED)
                        addAction(Intent.ACTION_TIMEZONE_CHANGED)
                    },
                    ContextCompat.RECEIVER_NOT_EXPORTED,
                )
                receiverRegistered = true
            } catch (e: Exception) {
                // idle timeout + watchdog still end sessions
                Log.w(TAG, "Screen-off receiver registration failed", e)
            }
        }
        ServiceStatus.setRunning(true)
        ServiceStatus.setLiveFeed(null)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        safely { handleEvent(event) }
    }

    override fun onInterrupt() {
        safely { flush() }
    }

    override fun onUnbind(intent: Intent?): Boolean {
        safely { flush() }
        safely { drainPendingLandings() }
        handler.removeCallbacks(frontCheckRunnable)
        safely { overlay?.hide() }
        ServiceStatus.setRunning(false)
        ServiceStatus.setLiveFeed(null)
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        safely { flush() }
        safely { drainPendingLandings() }
        handler.removeCallbacksAndMessages(null)
        watchdogScheduled = false
        safely { overlay?.hide() }
        overlay = null
        if (receiverRegistered) {
            try {
                unregisterReceiver(screenOffReceiver)
            } catch (e: Exception) {
                Log.w(TAG, "Screen-off receiver unregister failed", e)
            }
            receiverRegistered = false
        }
        serviceScope?.cancel()
        serviceScope = null
        ServiceStatus.setRunning(false)
        ServiceStatus.setLiveFeed(null)
        super.onDestroy()
    }

    // ------------------------------------------------------------------ events

    private fun handleEvent(event: AccessibilityEvent) {
        if (!settingsLoaded) return
        val pkg = event.packageName?.toString() ?: return
        val app = TrackedApp.fromPackage(pkg) ?: return
        val now = System.currentTimeMillis()

        if (app.name !in settings.enabledApps) {
            if (engine.openSessionApp == app) dispatch(engine.onPassiveEnd(engine.lastFeedEventTime))
            return
        }

        val type = event.eventType
        // Another tracked app came to the front while a session was open elsewhere.
        val open = engine.openSessionApp
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && open != null && open != app) {
            dispatch(engine.onPassiveEnd(engine.lastFeedEventTime))
        }

        when (type) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> evaluateFeed(app, event.windowId, now, force = true)
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> evaluateFeed(app, event.windowId, now, force = false)
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> {
                evaluateFeed(app, event.windowId, now, force = false)
                if (engine.currentFeed == app) handleScroll(app, event, now)
            }
        }
    }

    private fun evaluateFeed(app: TrackedApp, windowId: Int, now: Long, force: Boolean) {
        val scan = detector.detect(app, windowId, now, force, displayHeight()) { rootInActiveWindow }
        when (scan.state) {
            FeedState.FEED -> {
                windowWidth = scan.windowWidth
                windowHeight = scan.windowHeight
                dispatch(engine.onFeedVisible(app, now))
            }
            FeedState.NOT_FEED -> {
                windowWidth = scan.windowWidth
                windowHeight = scan.windowHeight
                dispatch(engine.onFeedHidden(app, now))
            }
            FeedState.UNKNOWN -> Unit
        }
    }

    private fun handleScroll(app: TrackedApp, event: AccessibilityEvent, now: Long) {
        val source = try {
            event.source
        } catch (e: Exception) {
            null
        } ?: return
        try {
            val bounds = Rect()
            source.getBoundsInScreen(bounds)
            if (!FeedDetector.isFeedScroller(source, bounds, windowWidth, windowHeight)) return
            val deltaY = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                event.scrollDeltaY
            } else {
                ScrollInput.UNDEFINED
            }
            val input = ScrollInput(
                fromIndex = event.fromIndex,
                toIndex = event.toIndex,
                itemCount = event.itemCount,
                scrollY = event.scrollY,
                scrollDeltaY = deltaY,
                pageHeight = bounds.height(),
            )
            dispatch(engine.onScroll(app, now, input))
        } finally {
            source.recycleCompat()
        }
    }

    /**
     * Runs every [WATCHDOG_MS] while a session is open. The packageNames filter means leaving to
     * the launcher or a non-tracked app produces no event, so look at the active window directly.
     */
    private fun onWatchdog() {
        watchdogScheduled = false
        if (!engine.sessionOpen) return
        val now = System.currentTimeMillis()
        val root = try {
            rootInActiveWindow
        } catch (e: Exception) {
            null
        }
        val pkg = try {
            root?.packageName?.toString()
        } catch (e: Exception) {
            null
        }
        root?.recycleCompat()
        val front = TrackedApp.fromPackage(pkg)
        if (pkg == null) {
            dispatch(engine.tick(now)) // unknown: the idle timeout decides
        } else if (front == null || front.name !in settings.enabledApps) {
            // Launcher, this app, or any other non-tracked app is in front.
            dispatch(engine.onPassiveEnd(engine.lastFeedEventTime))
        } else {
            if (front != engine.openSessionApp) dispatch(engine.onPassiveEnd(engine.lastFeedEventTime))
            // A looping reel can emit no events for minutes; a fresh scan keeps the session alive.
            evaluateFeed(front, WATCHDOG_WINDOW_ID, now, force = true)
            dispatch(engine.tick(now))
        }
        scheduleTimers()
    }

    // ------------------------------------------------------------------ actions

    private fun dispatch(actions: List<EngineAction>) {
        for (action in actions) {
            when (action) {
                is EngineAction.ReelLanded -> onLanded(action)
                is EngineAction.EndSession -> persistSession(action)
            }
        }
        ServiceStatus.setLiveFeed(engine.currentFeed)
        scheduleTimers()
        refreshOverlay()
    }

    // ------------------------------------------------------------------ overlay

    /** Shows or hides the bubble from the overlay setting and whether a feed is on screen. */
    private fun refreshOverlay() {
        val ov = overlay ?: return
        val s = settings
        val count = todayCount
        // Never on the lock screen or with the screen off; never before the real count is known.
        val inUse = (powerManager?.isInteractive ?: true) && !(keyguardManager?.isKeyguardLocked ?: false)
        val want = settingsLoaded && count != null && inUse && when (s.overlayMode) {
            OverlayMode.ALWAYS -> true
            OverlayMode.IN_FEED -> engine.currentFeed != null
            else -> false
        }
        if (want && count != null) {
            ov.update(count, s.dailyLimit) // before show(): the first render never pulses
            ov.show(s.overlayX, s.overlayY)
        } else {
            ov.hide()
        }
        // Leaving to the launcher or a non-tracked app sends no event (packageNames filter), so
        // while the in-feed bubble is up, poll the front app cheaply to hide it promptly.
        handler.removeCallbacks(frontCheckRunnable)
        if (want && s.overlayMode == OverlayMode.IN_FEED) {
            handler.postDelayed(frontCheckRunnable, FRONT_CHECK_MS)
        }
    }

    /**
     * Visibility only: hides the bubble when something else is in front. It never ends the
     * session, so watch-time stats are the same whatever the overlay setting is; the watchdog
     * and idle timeout still decide that.
     */
    private fun onFrontCheck() {
        val pkg = try {
            val root = activeRootNoPrefetch()
            val p = root?.packageName?.toString()
            root?.recycleCompat()
            p
        } catch (e: Exception) {
            null
        }
        val front = TrackedApp.fromPackage(pkg)
        // null = unknown, System UI = notification shade / dialogs over the feed: keep showing.
        val elsewhere = pkg != null && pkg != SYSTEM_UI_PACKAGE &&
            (front == null || front.name !in settings.enabledApps)
        if (elsewhere) {
            overlay?.hide()
            // Keep polling so the bubble returns if the user comes straight back to the feed.
            if (engine.currentFeed != null && settings.overlayMode == OverlayMode.IN_FEED) {
                handler.removeCallbacks(frontCheckRunnable)
                handler.postDelayed(frontCheckRunnable, FRONT_CHECK_MS)
            }
        } else {
            refreshOverlay()
        }
    }

    /** Root of the active window without prefetching its subtree (only the package is needed). */
    private fun activeRootNoPrefetch(): AccessibilityNodeInfo? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getRootInActiveWindow(AccessibilityNodeInfo.FLAG_PREFETCH_ANCESTORS)
        } else {
            rootInActiveWindow
        }

    private fun scheduleTimers() {
        handler.removeCallbacks(timerRunnable)
        val delay = engine.msUntilNextTick(System.currentTimeMillis())
        if (delay != null) handler.postDelayed(timerRunnable, delay + TIMER_SLACK_MS)
        if (engine.sessionOpen) {
            if (!watchdogScheduled) {
                watchdogScheduled = handler.postDelayed(watchdogRunnable, WATCHDOG_MS)
            }
        } else if (watchdogScheduled) {
            handler.removeCallbacks(watchdogRunnable)
            watchdogScheduled = false
        }
    }

    /**
     * A reel came to rest. Identify it by its on-screen text so a revisited video counts once
     * per day. The page is read only once it has settled (the landing event can arrive while
     * the pager is still finishing its snap, and overlay text can lag a frame), and once more a
     * little later if unreadable. A read is skipped when the user has already moved on to
     * another reel or left the feed; the position-based answer is used then.
     */
    private fun onLanded(action: EngineAction.ReelLanded) {
        val seq = ++landingSeq
        pendingLandings[seq] = action
        handler.postDelayed({ safely { readLanding(action, seq, retriesLeft = 1) } }, FINGERPRINT_SETTLE_MS)
    }

    private fun readLanding(action: EngineAction.ReelLanded, seq: Long, retriesLeft: Int) {
        if (seq !in pendingLandings) return // already drained by the service stopping
        val current = seq == landingSeq && engine.currentFeed == action.app
        val fingerprint = if (current) readFingerprint(action.app) else null
        if (fingerprint == null && current && retriesLeft > 0) {
            handler.postDelayed(
                { safely { readLanding(action, seq, retriesLeft - 1) } },
                FINGERPRINT_RETRY_MS,
            )
            return
        }
        pendingLandings.remove(seq)
        persistLanding(action, fingerprint)
    }

    /** The service is stopping: landings still waiting for their read are counted by position. */
    private fun drainPendingLandings() {
        val pending = pendingLandings.values.toList()
        pendingLandings.clear()
        pending.forEach { persistLanding(it, fingerprint = null) }
    }

    private fun readFingerprint(app: TrackedApp): String? {
        val root = try {
            rootInActiveWindow
        } catch (e: Exception) {
            null
        } ?: return null
        return try {
            fingerprinter.read(app, root)
        } catch (e: Exception) {
            null // stale nodes
        } finally {
            root.recycleCompat()
        }
    }

    private fun persistLanding(action: EngineAction.ReelLanded, fingerprint: String?) {
        // Unreadable and nothing new by position: nothing to record or mark.
        if (fingerprint == null && (action.revisit || action.newReels <= 0)) return
        val ctx = applicationContext
        val repository = repo
        val snapshot = settings
        Persister.submit {
            val recorded = repository.recordLanding(
                action.app, action.timestamp, fingerprint, action.newReels, action.skipped, action.revisit,
            )
            if (recorded > 0) {
                val countToday = repository.dao.countForDay(Days.today())
                try {
                    Notifications.onReelRecorded(ctx, countToday, snapshot)
                } finally {
                    ReelWidget.refresh(ctx)
                }
            }
        }
    }

    private fun persistSession(action: EngineAction.EndSession) {
        val ctx = applicationContext
        val repository = repo
        Persister.submit {
            repository.recordSession(action.app, action.start, action.end, action.reelCount)
            ReelWidget.refresh(ctx)
        }
    }

    /** Ends any open session (passive: the app restores the same video when reopened). */
    private fun flush() {
        if (engine.sessionOpen) dispatch(engine.onPassiveEnd(engine.lastFeedEventTime))
    }

    private fun displayHeight(): Int = try {
        resources.displayMetrics.heightPixels
    } catch (e: Exception) {
        0
    }

    /** Accessibility nodes go stale at any time; never let that crash the service. */
    private inline fun safely(block: () -> Unit) {
        try {
            block()
        } catch (e: Exception) {
            Log.w(TAG, "Swallowed exception in service callback", e)
        }
    }

    /** Process-lifetime, strictly ordered queue for database writes. Never cancelled. */
    private object Persister {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val queue = Channel<suspend () -> Unit>(Channel.UNLIMITED)

        init {
            scope.launch {
                for (job in queue) {
                    try {
                        job()
                    } catch (e: CancellationException) {
                        // The scope is never cancelled; only stop if it really was.
                        if (!isActive) throw e
                        Log.w(TAG, "Persist job cancelled", e)
                    } catch (e: Exception) {
                        // A failed write must not stop the queue.
                        Log.w(TAG, "Persist job failed", e)
                    }
                }
            }
        }

        fun submit(job: suspend () -> Unit) {
            queue.trySend(job)
        }
    }

    private companion object {
        const val TAG = "ReelTrackerService"
        const val WATCHDOG_MS = 15_000L
        const val TIMER_SLACK_MS = 50L
        const val WATCHDOG_WINDOW_ID = -1
        const val FRONT_CHECK_MS = 1_500L
        /** Wait for the pager to finish snapping before reading the landed reel. */
        const val FINGERPRINT_SETTLE_MS = 250L
        const val FINGERPRINT_RETRY_MS = 400L
        const val SYSTEM_UI_PACKAGE = "com.android.systemui"
    }
}
