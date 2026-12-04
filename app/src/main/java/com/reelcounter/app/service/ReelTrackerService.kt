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
import android.view.accessibility.AccessibilityWindowInfo
import androidx.core.content.ContextCompat
import com.reelcounter.app.data.AppSettings
import com.reelcounter.app.data.Days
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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.onEach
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

    /** The "capture on connect" check ran for this connection (main thread only). */
    private var connectCaptureDone = false

    /** Size of the last fully scanned window of a tracked app. */
    private var windowWidth = 0
    private var windowHeight = 0

    private var receiverRegistered = false
    private var watchdogScheduled = false

    /** Floating total-count bubble; main thread only. Null outside onServiceConnected..onDestroy. */
    private var overlay: OverlayController? = null

    /** Today's total across all apps; null until Room's first emission. Main thread only. */
    private var todayCount: Int? = null

    /** Time's-up screen and break nudge; main thread only. Null outside onServiceConnected..onDestroy. */
    private var limitGuard: LimitGuard? = null

    /** Today's counts (total and per app) for the limit checks. Main thread only. */
    private var limitState = LimitState.EMPTY

    /** Last feed-detection result written to the diagnostics log, so only changes are logged. */
    private var lastDiagState: String? = null

    /** Wakes the day-key ticker early (screen on, clock/date/timezone changes). */
    private val dayTick = Channel<Unit>(Channel.CONFLATED)

    private val powerManager by lazy { getSystemService(PowerManager::class.java) }
    private val keyguardManager by lazy { getSystemService(KeyguardManager::class.java) }

    private val timerRunnable = Runnable { safely { dispatch(engine.tick(System.currentTimeMillis())) } }
    private val watchdogRunnable = Runnable { safely { onWatchdog() } }
    private val frontCheckRunnable = Runnable { safely { onFrontCheck() } }

    /**
     * Whether Instagram/YouTube was the app in front at the last check (main thread only). Every
     * overlay window may appear only while this is true: UPI / banking apps refuse taps while
     * another app draws over them. Set only by [checkFrontNow], never from events: a tracked app
     * in picture-in-picture still sends events while a payment app is in front.
     */
    private var frontTracked = false
    private var frontCheckedAt = 0L

    /** UPI / payment apps on this phone (package names only); see [onPaymentAppFront]. */
    @Volatile
    private var paymentApps: Set<String> = emptySet()

    /** Reloads [paymentApps] when apps are installed or updated; main thread only. */
    private var packageReceiver: BroadcastReceiver? = null

    /** Screen off ends sessions; screen on / unlock / clock changes re-check the bubble and day. */
    private val screenOffReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_SCREEN_OFF) {
                safely { dispatch(engine.onPassiveEnd(System.currentTimeMillis())) }
            } else {
                dayTick.trySend(Unit)
            }
            safely { refreshOverlay() }
            safely { refreshLimits() }
        }
    }

    // ------------------------------------------------------------------ lifecycle

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun onServiceConnected() {
        super.onServiceConnected()
        serviceScope?.cancel()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        serviceScope = scope
        connectCaptureDone = false
        // Runs now if settings are already loaded (reconnect), else on their first emission below.
        handler.post { safely { captureCurrentScreen() } }
        if (overlay == null) {
            val repository = repo
            overlay = OverlayController(this) { x, y ->
                Persister.submit { repository.settings.setOverlayPosition(x, y) }
            }
        }
        if (limitGuard == null) {
            limitGuard = LimitGuard(
                this,
                requestUpdate = { safely { refreshLimits() } },
                onClose = { safely { if (engine.sessionOpen) dispatch(engine.onPassiveEnd(engine.lastFeedEventTime)) } },
            )
        }
        scope.launch {
            try {
                repo.settings.settings.collect {
                    settings = it
                    settingsLoaded = true
                    DiagnosticsLog.enabled = it.diagnostics
                    handler.post {
                        safely { captureCurrentScreen() }
                        safely { refreshOverlay() }
                        safely { refreshLimits() }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Settings collection failed; keeping defaults", e)
                settingsLoaded = true // keep defaults rather than leaving the service dead
                handler.post {
                    safely { captureCurrentScreen() }
                    safely { refreshOverlay() }
                }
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
                    .flatMapLatest { day ->
                        combine(repo.countForDay(day), repo.perAppForDay(day)) { c, rows -> c to rows }
                    }
                    .collect { (c, rows) ->
                        DiagnosticsLog.updateStatus { it.copy(countedToday = c) }
                        handler.post {
                            safely {
                                todayCount = c
                                limitState = LimitState.fromRows(c, rows)
                                refreshOverlay()
                                refreshLimits()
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
        watchPackageChanges()
        loadPaymentApps(scope)
        PaymentPauser.onServiceRunning(this)
        ServiceStatus.setRunning(true)
        // disableSelf() switches the service off in Accessibility settings (API 24+).
        ServiceStatus.setPauser { handler.post { safely { disableSelf() } } }
        ServiceStatus.setLiveFeed(null)
        DiagnosticsLog.updateStatus { it.copy(serviceRunning = true) }
        DiagnosticsLog.log(DiagnosticsLog.SERVICE, "connected")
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
        safely { limitGuard?.release() }
        ServiceStatus.setRunning(false)
        ServiceStatus.setLiveFeed(null)
        markStopped()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        safely { flush() }
        safely { drainPendingLandings() }
        handler.removeCallbacksAndMessages(null)
        watchdogScheduled = false
        safely { overlay?.hide() }
        overlay = null
        safely { limitGuard?.release() }
        limitGuard = null
        if (receiverRegistered) {
            try {
                unregisterReceiver(screenOffReceiver)
            } catch (e: Exception) {
                Log.w(TAG, "Screen-off receiver unregister failed", e)
            }
            receiverRegistered = false
        }
        packageReceiver?.let { PaymentApps.stopWatchingInstalls(this, it) }
        packageReceiver = null
        serviceScope?.cancel()
        serviceScope = null
        ServiceStatus.setRunning(false)
        ServiceStatus.setLiveFeed(null)
        markStopped()
        super.onDestroy()
    }

    /** A payment app installed or updated while the service runs is picked up without a restart. */
    private fun watchPackageChanges() {
        if (packageReceiver != null) return
        packageReceiver = PaymentApps.watchInstalls(this) { serviceScope?.let { loadPaymentApps(it) } }
    }

    /** Finds the payment apps (package names only) and lets their window changes reach [handleEvent]. */
    private fun loadPaymentApps(scope: CoroutineScope) {
        scope.launch {
            try {
                val found = PaymentApps.find(applicationContext)
                handler.post {
                    paymentApps = found
                    safely { PaymentApps.listenTo(this@ReelTrackerService, found) }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Listing payment apps failed", e)
            }
        }
    }

    private fun markStopped() {
        ServiceStatus.setPauser(null)
        lastDiagState = null
        DiagnosticsLog.updateStatus { it.copy(serviceRunning = false, feedState = "-") }
        DiagnosticsLog.log(DiagnosticsLog.SERVICE, "stopped")
    }

    // ------------------------------------------------------------------ events

    private fun handleEvent(event: AccessibilityEvent) {
        if (!settingsLoaded) return
        val pkg = event.packageName?.toString() ?: return
        if (PaymentPausePolicy.isPaymentApp(pkg, paymentApps)) {
            // Package name only: a payment app's window content is never read.
            if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) onPaymentAppFront(pkg)
            return
        }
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
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                dumpTreeIfDue(app, now)
                evaluateFeed(app, event.windowId, now, force = true)
            }
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> evaluateFeed(app, event.windowId, now, force = false)
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> {
                evaluateFeed(app, event.windowId, now, force = false)
                if (engine.currentFeed == app) handleScroll(app, event, now)
            }
        }
    }

    /**
     * Once per connection, as soon as settings are known: a feed that is already on screen when
     * the service switches on (e.g. by the "Only on in Instagram & YouTube" watcher) sends no
     * window-state event, so read the active window's package and, for an enabled tracked app,
     * scan it like a window-state change. A feed found starts the session and counts its entry
     * reel at once. Payment and other apps: the package name only, nothing else is read.
     */
    private fun captureCurrentScreen() {
        if (connectCaptureDone || !settingsLoaded) return
        connectCaptureDone = true
        if (engine.sessionOpen || !inUse()) return
        val pkg = activePackage()
        val app = TrackedApp.fromPackage(pkg)
        if (app == null || app.name !in settings.enabledApps) {
            DiagnosticsLog.log(DiagnosticsLog.SERVICE, "capture on connect: other app")
            return
        }
        DiagnosticsLog.log(DiagnosticsLog.SERVICE, "capture on connect: ${app.name}")
        evaluateFeed(app, UNKNOWN_WINDOW_ID, System.currentTimeMillis(), force = true)
    }

    /**
     * A payment (UPI) app came to the front: take every window down, end the session, and (if
     * allowed) switch the whole service off until the user leaves it (see [PaymentPauser]).
     */
    private fun onPaymentAppFront(pkg: String) {
        frontTracked = false
        frontCheckedAt = System.currentTimeMillis()
        flush()
        drainPendingLandings()
        overlay?.hide()
        limitGuard?.update(null, limitState, settings, System.currentTimeMillis())
        handler.removeCallbacks(frontCheckRunnable)
        if (AppWatcher.isActive(this)) {
            // "Only on in Instagram & YouTube": off at once, without waiting for the watcher's next check.
            DiagnosticsLog.log(DiagnosticsLog.WATCHER, "payment app in front: DISABLE $pkg")
            disableSelf()
            return
        }
        val pause = PaymentPausePolicy.shouldPause(
            pkg,
            paymentApps,
            autoPause = settings.autoPausePayments,
            canWriteSecure = PaymentPauser.canWriteSecureSettings(this),
        )
        DiagnosticsLog.log(DiagnosticsLog.SERVICE, "payment app in front: $pkg pause=$pause")
        if (pause && !PaymentPauser.pause(this, pkg)) {
            DiagnosticsLog.log(DiagnosticsLog.SERVICE, "auto-pause failed (permission missing)")
        }
    }

    private fun evaluateFeed(app: TrackedApp, windowId: Int, now: Long, force: Boolean) {
        val scan = detector.detect(app, windowId, now, force, displayHeight()) { rootInActiveWindow }
        logFeedState(app, scan, force)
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

    /** Logs the detection result for diagnostics, only when it changes. Structure only, no text. */
    private fun logFeedState(app: TrackedApp, scan: FeedScan, force: Boolean) {
        val diag = "${app.name} ${scan.state} ${scan.windowWidth}x${scan.windowHeight}"
        if (diag == lastDiagState) return
        lastDiagState = diag
        DiagnosticsLog.log(DiagnosticsLog.FEED, diag + if (force) " (forced)" else "")
        DiagnosticsLog.updateStatus { it.copy(frontApp = app.displayName, feedState = scan.state.name) }
    }

    /** At most every few seconds per app while diagnostics is on: a structure-only tree dump. */
    private fun dumpTreeIfDue(app: TrackedApp, now: Long) {
        if (!DiagnosticsLog.shouldDumpTree(app, now)) return
        val root = try {
            rootInActiveWindow
        } catch (e: Exception) {
            null
        } ?: return
        try {
            DiagnosticsLog.log(DiagnosticsLog.TREE, DiagnosticsLog.describeTree(root))
        } finally {
            root.recycleCompat()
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
            if (!FeedDetector.isFeedScroller(source, bounds, windowWidth, windowHeight)) {
                DiagnosticsLog.log(
                    DiagnosticsLog.SCROLL,
                    "${app.name} ignored non-feed scroller ${bounds.width()}x${bounds.height()}",
                )
                return
            }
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
            DiagnosticsLog.log(
                DiagnosticsLog.SCROLL,
                "${app.name} from=${input.fromIndex} to=${input.toIndex} items=${input.itemCount} " +
                    "dy=${input.scrollDeltaY} page=${input.pageHeight}",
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
        val pkg = activePackage()
        val front = TrackedApp.fromPackage(pkg)
        if (pkg == null) {
            dispatch(engine.tick(now)) // unknown: the idle timeout decides
        } else if (front == null || front.name !in settings.enabledApps) {
            // Launcher, this app, or any other non-tracked app is in front.
            dispatch(engine.onPassiveEnd(engine.lastFeedEventTime))
        } else {
            if (front != engine.openSessionApp) dispatch(engine.onPassiveEnd(engine.lastFeedEventTime))
            // A looping reel can emit no events for minutes; a fresh scan keeps the session alive.
            evaluateFeed(front, UNKNOWN_WINDOW_ID, now, force = true)
            dispatch(engine.tick(now))
        }
        scheduleTimers()
    }

    // ------------------------------------------------------------------ actions

    private fun dispatch(actions: List<EngineAction>) {
        for (action in actions) {
            when (action) {
                is EngineAction.ReelLanded -> onLanded(action)
                is EngineAction.EndSession -> {
                    limitGuard?.onSessionEnded()
                    persistSession(action)
                }
            }
        }
        ServiceStatus.setLiveFeed(engine.currentFeed)
        scheduleTimers()
        refreshOverlay()
        refreshLimits()
    }

    // ------------------------------------------------------------------ limits

    /**
     * Shows or hides the time's-up screen for the feed on screen. Never when locked or off, and
     * never unless Instagram/YouTube is really the app in front (see [frontTracked]).
     */
    private fun refreshLimits() {
        val guard = limitGuard ?: return
        if (!settingsLoaded) return
        val now = System.currentTimeMillis()
        val feed = if (inUse()) engine.currentFeed else null
        // Read the front app only when a cover is up or about to appear (a limit is reached).
        val relevant = feed != null && (guard.isShowing || guard.wantsCover(feed, limitState, settings, now))
        val allowed = relevant && overlayAllowed(alreadyShowing = guard.isShowing)
        guard.update(if (allowed) feed else null, limitState, settings, now)
        scheduleFrontPoll()
    }

    private fun inUse(): Boolean = (powerManager?.isInteractive ?: true) && !(keyguardManager?.isKeyguardLocked ?: false)

    /**
     * May a window be (or stay) on screen? A window already showing relies on the last poll
     * ([scheduleFrontPoll] re-checks every [FRONT_CHECK_MS]); a window about to appear checks the
     * front app first, so nothing is ever drawn over a payment app.
     */
    private fun overlayAllowed(alreadyShowing: Boolean): Boolean = if (alreadyShowing) frontTracked else checkFrontNow(force = true)

    /**
     * Reads which app is in front, and every other app window on screen (split screen, floating
     * windows): all must be Instagram/YouTube. Only a recent "no" is reused (for
     * [FRONT_CACHE_MS] unless [force]); a "yes" that could add a window is always read fresh.
     */
    private fun checkFrontNow(force: Boolean): Boolean {
        val now = System.currentTimeMillis()
        if (!force && !frontTracked && now - frontCheckedAt in 0 until FRONT_CACHE_MS) return false
        val pkg = activePackage()
        val enabled = settings.enabledApps
        frontTracked = OverlayGate.isTrackedFront(pkg, enabled) &&
            OverlayGate.allAppWindowsTracked(appWindowPackages(), enabled)
        frontCheckedAt = now
        return frontTracked
    }

    /** Package of every visible app window (not system bars, keyboard or PiP); null if unreadable. */
    private fun appWindowPackages(): List<String?> = try {
        windows
            .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && !it.isInPictureInPictureMode }
            .map { w ->
                val root = w.root
                val p = root?.packageName?.toString()
                root?.recycleCompat()
                p
            }
    } catch (e: Exception) {
        listOf(null) // can't tell: treat as an unknown window, so nothing is drawn
    }

    /** While any window is up, re-check the front app often enough that leaving removes it at once. */
    private fun scheduleFrontPoll() {
        handler.removeCallbacks(frontCheckRunnable)
        if (overlay?.isShowing == true || limitGuard?.isShowing == true) {
            handler.postDelayed(frontCheckRunnable, FRONT_CHECK_MS)
        }
    }

    // ------------------------------------------------------------------ overlay

    /** Shows or hides the bubble from the overlay setting and whether a feed is on screen. */
    private fun refreshOverlay() {
        val ov = overlay ?: return
        val s = settings
        val count = todayCount
        // Never on the lock screen or with the screen off; never before the real count is known;
        // never over another app (checked last, so the front app is only read when needed).
        val want = settingsLoaded && count != null &&
            OverlayGate.bubbleWanted(s.overlayMode, inFeed = engine.currentFeed != null, trackedFront = true, inUse = inUse()) &&
            overlayAllowed(alreadyShowing = ov.isShowing)
        if (want && count != null) {
            ov.update(count, s.dailyLimit) // before show(): the first render never pulses
            ov.show(s.overlayX, s.overlayY)
        } else {
            ov.hide()
        }
        scheduleFrontPoll()
    }

    /**
     * Visibility only: hides the bubble when something else is in front. It never ends the
     * session, so watch-time stats are the same whatever the overlay setting is; the watchdog
     * and idle timeout still decide that.
     */
    private fun onFrontCheck() {
        if (checkFrontNow(force = true)) {
            refreshOverlay()
            refreshLimits()
            return
        }
        // Another app (a UPI / payment app, the launcher, the notification shade, or an unknown
        // window) is in front: take every window down now. Coming back to Instagram/YouTube
        // sends events, and the next refresh shows them again after a fresh front check.
        overlay?.hide()
        limitGuard?.update(null, limitState, settings, System.currentTimeMillis())
        scheduleFrontPoll()
    }

    /** Package of the active window (nothing else is read); null when unknown. */
    private fun activePackage(): String? = try {
        val root = activeRootNoPrefetch()
        val p = root?.packageName?.toString()
        root?.recycleCompat()
        p
    } catch (e: Exception) {
        null
    }

    /** Root of the active window without prefetching its subtree (only the package is needed). */
    private fun activeRootNoPrefetch(): AccessibilityNodeInfo? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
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
        val desc = "${action.app.name} new=${action.newReels} skipped=${action.skipped} revisit=${action.revisit}"
        DiagnosticsLog.log(DiagnosticsLog.LANDING, desc)
        DiagnosticsLog.updateStatus { it.copy(lastLanding = desc) }
        val seq = ++landingSeq
        pendingLandings[seq] = action
        handler.postDelayed({ safely { readLanding(action, seq, retriesLeft = 1) } }, FINGERPRINT_SETTLE_MS)
    }

    private fun readLanding(action: EngineAction.ReelLanded, seq: Long, retriesLeft: Int) {
        if (seq !in pendingLandings) return // already drained by the service stopping
        val current = seq == landingSeq && engine.currentFeed == action.app
        val fingerprint = if (current) readFingerprint(action.app) else null
        // Outcome only; the fingerprint hash itself is never logged.
        val outcome = when {
            !current -> "no page"
            fingerprint != null -> "read"
            else -> "unreadable"
        }
        DiagnosticsLog.log(DiagnosticsLog.FINGERPRINT, "${action.app.name} $outcome retriesLeft=$retriesLeft")
        DiagnosticsLog.updateStatus { it.copy(lastFingerprint = outcome) }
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
        if (fingerprint == null && (action.revisit || action.newReels <= 0)) {
            DiagnosticsLog.log(DiagnosticsLog.COUNT, "${action.app.name} nothing to record (unreadable, no new reels)")
            return
        }
        val ctx = applicationContext
        val repository = repo
        val snapshot = settings
        Persister.submit {
            val recorded = repository.recordLanding(
                action.app,
                action.timestamp,
                fingerprint,
                action.newReels,
                action.skipped,
                action.revisit,
            )
            DiagnosticsLog.log(DiagnosticsLog.COUNT, "${action.app.name} recorded=$recorded fingerprint=${fingerprint != null}")
            if (recorded > 0) {
                val app = action.app
                handler.post {
                    safely {
                        // The break nudge is a window too: only over the feed it is about, never
                        // over an app the user switched to while this reel was being recorded.
                        if (engine.currentFeed == app && inUse() && checkFrontNow(force = true)) {
                            limitGuard?.onReelCounted(app, settings)
                            scheduleFrontPoll()
                        }
                    }
                }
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
        DiagnosticsLog.log(
            DiagnosticsLog.SESSION,
            "${action.app.name} ${(action.end - action.start) / MS_PER_SECOND}s reels=${action.reelCount}",
        )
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
            DiagnosticsLog.log(DiagnosticsLog.ERROR, e.javaClass.simpleName) // class name only, never the message
        }
    }

    private companion object {
        const val TAG = "ReelTrackerService"
        const val WATCHDOG_MS = 15_000L
        const val TIMER_SLACK_MS = 50L
        const val UNKNOWN_WINDOW_ID = -1

        /** While a window is visible, how often the front app is re-checked. */
        const val FRONT_CHECK_MS = 500L

        /** A front-app check is reused for this long (refreshes can come in bursts). */
        const val FRONT_CACHE_MS = 300L

        /** Wait for the pager to finish snapping before reading the landed reel. */
        const val FINGERPRINT_SETTLE_MS = 250L
        const val FINGERPRINT_RETRY_MS = 400L
        const val MS_PER_SECOND = 1_000L
    }
}
