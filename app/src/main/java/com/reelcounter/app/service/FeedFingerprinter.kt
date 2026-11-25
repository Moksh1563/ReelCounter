package com.reelcounter.app.service

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.reelcounter.app.data.TrackedApp

/**
 * Reads the on-screen text of the reel that is currently showing and turns it into a
 * [ReelFingerprint]. The text never leaves this class; only the hash does.
 *
 * It looks for the feed pager, then the page that fills it (the current reel, at rest), and
 * reads the text and content descriptions of the visible views on that page. It never falls
 * back to the whole window: screen chrome (tab bar, titles) is the same for every reel and
 * would make different reels look identical. No page at rest, or too little text, gives null,
 * and the caller then counts by position instead.
 *
 * Node recycling follows [FeedDetector]: every child obtained here is recycled once; the root
 * belongs to the caller.
 */
class FeedFingerprinter {

    fun read(app: TrackedApp, root: AccessibilityNodeInfo): String? {
        if (TrackedApp.fromPackage(root.packageName?.toString()) != app) return null
        val window = Rect()
        root.getBoundsInScreen(window)
        if (window.width() <= 0 || window.height() <= 0) return null
        val owned = ArrayList<AccessibilityNodeInfo>()
        try {
            val page = currentPage(root, window, owned) ?: return null
            return ReelFingerprint.of(app, visibleTexts(page, owned))
        } finally {
            for (n in owned) n.recycleCompat()
        }
    }

    /** The feed pager's child that fills most of the screen, or null when no pager is found. */
    private fun currentPage(
        root: AccessibilityNodeInfo,
        window: Rect,
        owned: MutableList<AccessibilityNodeInfo>,
    ): AccessibilityNodeInfo? {
        val pager = findPager(root, window, owned) ?: return null
        val pagerBounds = Rect()
        pager.getBoundsInScreen(pagerBounds)
        var best: AccessibilityNodeInfo? = null
        var bestHeight = 0
        val b = Rect()
        for (i in 0 until pager.childCount) {
            val child = childOrNull(pager, i) ?: continue
            owned.add(child)
            if (!child.isVisibleToUser) continue
            child.getBoundsInScreen(b)
            if (!b.intersect(window)) continue
            if (b.height() > bestHeight) {
                best = child
                bestHeight = b.height()
            }
        }
        return best?.takeIf { bestHeight >= pagerBounds.height() * MIN_PAGE_FRACTION }
    }

    private fun findPager(
        root: AccessibilityNodeInfo,
        window: Rect,
        owned: MutableList<AccessibilityNodeInfo>,
    ): AccessibilityNodeInfo? {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.addLast(root)
        val b = Rect()
        var visited = 0
        while (queue.isNotEmpty() && visited < MAX_SEARCH_NODES) {
            val node = queue.removeFirst()
            visited++
            if (node !== root && !node.isVisibleToUser) continue
            if (node.isScrollable) {
                node.getBoundsInScreen(b)
                if (FeedDetector.isFeedScroller(node, b, window.width(), window.height())) return node
            }
            for (i in 0 until node.childCount) {
                val child = childOrNull(node, i) ?: continue
                owned.add(child)
                queue.addLast(child)
            }
        }
        return null
    }

    /** Text and content descriptions of [start] and its visible descendants, bounded. */
    private fun visibleTexts(start: AccessibilityNodeInfo, owned: MutableList<AccessibilityNodeInfo>): List<String> {
        val out = ArrayList<String>()
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.addLast(start)
        var visited = 0
        while (queue.isNotEmpty() && visited < MAX_TEXT_NODES) {
            val node = queue.removeFirst()
            visited++
            if (node !== start && !node.isVisibleToUser) continue
            node.text?.toString()?.takeIf { it.isNotBlank() }?.let(out::add)
            node.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let(out::add)
            for (i in 0 until node.childCount) {
                val child = childOrNull(node, i) ?: continue
                owned.add(child)
                queue.addLast(child)
            }
        }
        return out
    }

    private fun childOrNull(node: AccessibilityNodeInfo, i: Int): AccessibilityNodeInfo? =
        try {
            node.getChild(i)
        } catch (e: Exception) {
            null
        }

    private companion object {
        const val MAX_SEARCH_NODES = 400
        const val MAX_TEXT_NODES = 300
        /** The current page must fill this much of the pager, i.e. the pager is at rest, not mid-swipe. */
        const val MIN_PAGE_FRACTION = 0.9f
    }
}
