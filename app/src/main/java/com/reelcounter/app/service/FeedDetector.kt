package com.reelcounter.app.service

import android.graphics.Rect
import android.os.Build
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction
import com.reelcounter.app.data.TrackedApp

enum class FeedState {
    /** The app's short-video feed is on screen. */
    FEED,

    /** A full-size window of the app is on screen and it is not the short-video feed. */
    NOT_FEED,

    /** Could not tell (no window, dialog/popup window, split screen, stale nodes). */
    UNKNOWN,
}

/** Result of one window scan; [windowWidth]/[windowHeight] are the scanned window's size in px. */
data class FeedScan(val state: FeedState, val windowWidth: Int, val windowHeight: Int) {
    companion object {
        val UNKNOWN = FeedScan(FeedState.UNKNOWN, 0, 0)
    }
}

/**
 * Per-app matching rules on plain strings. No Android types, so they are easy to reason about.
 *
 * - Strong ids: a view id that only exists on the short-video feed. One match is enough.
 * - Weak hints: a keyword in a view id or content description that suggests the feed. Needs a
 *   full-screen vertical pager as well. A hint that looks like a tab/button only counts when
 *   that node is selected (the bottom "Reels" tab exists on every main screen).
 * - TikTok is short-form almost everywhere: a full-screen vertical pager alone means feed.
 *
 * View ids are matched by the entry name after ":id/" with contains(), so minor renames match.
 */
object FeedRules {
    private val strongIds: Map<TrackedApp, List<String>> = mapOf(
        TrackedApp.INSTAGRAM to listOf(
            "clips_viewer_view_pager",
            "clips_viewer_container",
            "clips_video_container",
        ),
        TrackedApp.YOUTUBE to listOf(
            "reel_recycler",
            "reel_player_page_container",
            "reel_watch_player",
            "shorts_container",
            "reel_progress_bar",
        ),
    )

    private val weakKeywords: Map<TrackedApp, List<String>> = mapOf(
        TrackedApp.INSTAGRAM to listOf("clips_tab"),
        TrackedApp.FACEBOOK to listOf("reel"),
        TrackedApp.SNAPCHAT to listOf("spotlight"),
    )

    /** "com.instagram.android:id/clips_tab" -> "clips_tab" (lower case). */
    fun idEntry(viewId: String?): String? =
        viewId?.substringAfter(":id/")?.lowercase()?.takeIf { it.isNotEmpty() }

    fun isStrongId(app: TrackedApp, entry: String): Boolean =
        strongIds[app]?.any { entry.contains(it) } == true

    fun isWeakHint(app: TrackedApp, entry: String?, description: String?, selected: Boolean): Boolean {
        val keywords = weakKeywords[app] ?: return false
        val idHit = entry != null && keywords.any { entry.contains(it) }
        val descHit = description != null && keywords.any { description.contains(it) }
        if (!idHit && !descHit) return false
        val tabLike = entry?.contains("tab") == true ||
            entry?.contains("button") == true ||
            description?.contains("tab") == true
        return !tabLike || selected
    }

    fun isPagerClass(className: String?): Boolean {
        val c = className?.lowercase() ?: return false
        return c.contains("pager") || c.contains("recyclerview")
    }

    /** A real ViewPager (one page per screen), as opposed to a RecyclerView list. */
    fun isTrueViewPagerClass(className: String?): Boolean =
        className?.lowercase()?.contains("viewpager") == true

    /** Minimum fraction of the window height a feed pager must cover. */
    fun minPagerHeightFraction(app: TrackedApp): Float =
        if (app == TrackedApp.FACEBOOK) 0.9f else 0.8f // FB home feed is ~85% tall

    fun coversWindow(app: TrackedApp, width: Int, height: Int, windowWidth: Int, windowHeight: Int): Boolean =
        windowWidth > 0 && windowHeight > 0 &&
            width >= windowWidth * 0.8f &&
            height >= windowHeight * minPagerHeightFraction(app)

    fun decide(app: TrackedApp, strong: Boolean, weak: Boolean, fullScreenPager: Boolean): Boolean =
        when (app) {
            TrackedApp.TIKTOK -> strong || fullScreenPager
            else -> strong || (weak && fullScreenPager)
        }
}

/**
 * Decides whether a tracked app's short-video feed is on screen by scanning the active window
 * with a bounded breadth-first search. Results are cached per window for [cacheMs] because a
 * scan costs many binder calls. Must be used from one thread (the service's main thread).
 *
 * Node recycling: on API 33+ recycle() is a no-op, so nothing is recycled there. On older
 * APIs every node this class obtains (children) is recycled exactly once in a finally block;
 * the root passed in by the caller is recycled by [detect] after the scan.
 */
class FeedDetector(private val cacheMs: Long = CACHE_MS) {
    private var cached: FeedScan? = null
    private var cachedApp: TrackedApp? = null
    private var cachedWindowId = Int.MIN_VALUE
    private var cachedAt = 0L

    fun invalidate() {
        cached = null
    }

    /**
     * @param windowId the event's window id, used as cache key (-1 when unknown).
     * @param force skip the cache (window state changes, watchdog checks).
     * @param rootProvider returns the active window root; called only on a cache miss.
     */
    fun detect(
        app: TrackedApp,
        windowId: Int,
        now: Long,
        force: Boolean,
        displayHeight: Int,
        rootProvider: () -> AccessibilityNodeInfo?,
    ): FeedScan {
        val hit = cached
        if (!force && hit != null && cachedApp == app && cachedWindowId == windowId &&
            now - cachedAt in 0L until cacheMs
        ) {
            return hit
        }
        val root = try {
            rootProvider()
        } catch (e: Exception) {
            null
        }
        val scan = if (root == null) {
            FeedScan.UNKNOWN
        } else {
            try {
                scanTree(root, app, displayHeight)
            } catch (e: Exception) {
                FeedScan.UNKNOWN // stale node / binder failure
            } finally {
                root.recycleCompat()
            }
        }
        cached = scan
        cachedApp = app
        cachedWindowId = windowId
        cachedAt = now
        return scan
    }

    private fun scanTree(root: AccessibilityNodeInfo, app: TrackedApp, displayHeight: Int): FeedScan {
        val pkg = root.packageName?.toString()
        if (TrackedApp.fromPackage(pkg) != app) return FeedScan.UNKNOWN

        val rootBounds = Rect()
        root.getBoundsInScreen(rootBounds)
        val w = rootBounds.width()
        val h = rootBounds.height()
        // Small active window = dialog, popup, or split screen: not a reliable answer.
        if (w <= 0 || h <= 0 || (displayHeight > 0 && h < displayHeight * MIN_WINDOW_FRACTION)) {
            return FeedScan.UNKNOWN
        }

        var strong = false
        var weak = false
        var pager = false
        val owned = ArrayList<AccessibilityNodeInfo>()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.addLast(root)
        val bounds = Rect()
        var visited = 0
        try {
            while (queue.isNotEmpty() && visited < MAX_NODES) {
                val node = queue.removeFirst()
                visited++
                // Off-screen (prefetched / adjacent-page) views must not trigger FEED.
                val onScreen = node === root || node.isVisibleToUser

                val entry = FeedRules.idEntry(node.viewIdResourceName)
                if (onScreen && entry != null && FeedRules.isStrongId(app, entry)) {
                    strong = true
                    break
                }
                if (!weak && onScreen) {
                    val desc = node.contentDescription?.toString()?.lowercase()
                    if (FeedRules.isWeakHint(app, entry, desc, node.isSelected)) weak = true
                }
                if (!pager && onScreen && node.isScrollable && FeedRules.isPagerClass(node.className?.toString())) {
                    node.getBoundsInScreen(bounds)
                    if (FeedRules.coversWindow(app, bounds.width(), bounds.height(), w, h) && isVertical(node) &&
                        (app != TrackedApp.TIKTOK || isOnePagePerScreen(node, bounds)) &&
                        (app != TrackedApp.FACEBOOK || firstChildHeight(node) >= h * 0.8f)
                    ) {
                        pager = true
                    }
                }
                if (FeedRules.decide(app, strong, weak, pager)) break
                // Descendants of an off-screen node are off-screen too; saves binder calls.
                if (!onScreen) continue

                val count = node.childCount
                for (i in 0 until count) {
                    if (owned.size >= MAX_NODES) break
                    val child = try {
                        node.getChild(i)
                    } catch (e: Exception) {
                        null
                    } ?: continue
                    owned.add(child)
                    queue.addLast(child)
                }
            }
        } finally {
            for (n in owned) n.recycleCompat()
        }
        // A truncated scan without a match is treated as NOT_FEED: conservative for counting.
        val state = if (FeedRules.decide(app, strong, weak, pager)) FeedState.FEED else FeedState.NOT_FEED
        return FeedScan(state, w, h)
    }

    /** True for a ViewPager class, or when the first child fills >= 90% of the pager's height (one item per screen). */
    private fun isOnePagePerScreen(node: AccessibilityNodeInfo, pagerBounds: Rect): Boolean {
        if (FeedRules.isTrueViewPagerClass(node.className?.toString())) return true
        if (pagerBounds.height() <= 0) return false
        return firstChildHeight(node) >= pagerBounds.height() * 0.9f
    }

    /**
     * Height in px of [node]'s first child, or 0 when there is none. The child is obtained
     * and recycled here exactly once (it is not added to the scan's owned list).
     */
    private fun firstChildHeight(node: AccessibilityNodeInfo): Int {
        if (node.childCount == 0) return 0
        val child = try {
            node.getChild(0)
        } catch (e: Exception) {
            null
        } ?: return 0
        return try {
            val cb = Rect()
            child.getBoundsInScreen(cb)
            cb.height()
        } finally {
            child.recycleCompat()
        }
    }

    companion object {
        const val CACHE_MS = 300L
        const val MAX_NODES = 400
        private const val MIN_WINDOW_FRACTION = 0.7f

        /**
         * True when [node] (a scroll event source with screen [bounds]) is the feed pager:
         * nearly full-window and vertically scrolling. Rejects comment sheets (shorter) and
         * horizontal carousels.
         */
        fun isFeedScroller(node: AccessibilityNodeInfo, bounds: Rect, windowWidth: Int, windowHeight: Int): Boolean {
            if (windowWidth <= 0 || windowHeight <= 0) return false
            if (bounds.height() < windowHeight * 0.75f || bounds.width() < windowWidth * 0.8f) return false
            return isVertical(node)
        }

        /** False only when the node clearly scrolls horizontally. */
        fun isVertical(node: AccessibilityNodeInfo): Boolean {
            val info = node.collectionInfo
            if (info != null && info.columnCount > 1 && info.rowCount <= 1) return false
            val ids = node.actionList.map { it.id }
            var horizontal = AccessibilityAction.ACTION_SCROLL_LEFT.id in ids ||
                AccessibilityAction.ACTION_SCROLL_RIGHT.id in ids
            var vertical = AccessibilityAction.ACTION_SCROLL_UP.id in ids ||
                AccessibilityAction.ACTION_SCROLL_DOWN.id in ids
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                horizontal = horizontal || AccessibilityAction.ACTION_PAGE_LEFT.id in ids ||
                    AccessibilityAction.ACTION_PAGE_RIGHT.id in ids
                vertical = vertical || AccessibilityAction.ACTION_PAGE_UP.id in ids ||
                    AccessibilityAction.ACTION_PAGE_DOWN.id in ids
            }
            return !(horizontal && !vertical)
        }
    }
}

/** Recycles on API < 33 only (no-op and deprecated from 33). Never throws. */
@Suppress("DEPRECATION")
internal fun AccessibilityNodeInfo.recycleCompat() {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        try {
            recycle()
        } catch (e: Exception) {
            // already recycled
        }
    }
}
