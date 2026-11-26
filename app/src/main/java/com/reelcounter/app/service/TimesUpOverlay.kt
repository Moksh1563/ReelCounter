package com.reelcounter.app.service

import android.accessibilityservice.AccessibilityService
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import com.reelcounter.app.R
import com.reelcounter.app.data.TrackedApp

/**
 * The "time's up" screen and the smaller break nudge, drawn over a feed.
 *
 * Both are TYPE_ACCESSIBILITY_OVERLAY windows (no "Display over other apps" permission needed).
 * [Kind.TIMES_UP] fills the screen and swallows every touch, so the feed underneath cannot be
 * scrolled; [Kind.NUDGE] is a card at the bottom that only takes touches on itself. Only one is
 * up at a time: showing one replaces the other.
 *
 * "Close <App>" sends the user home, hides the window and calls [onClose]. The snooze button calls [onSnooze] with
 * the minutes it offered, then hides. Built from plain Views: no Compose in service windows.
 *
 * Main thread only.
 */
class TimesUpOverlay(
    private val service: AccessibilityService,
    private val onSnooze: (minutes: Int) -> Unit,
    private val onClose: () -> Unit,
) {
    /** Which variant is on screen. */
    enum class Kind { TIMES_UP, NUDGE }

    private val wm = service.getSystemService(WindowManager::class.java)
    private val density = service.resources.displayMetrics.density

    private var view: View? = null
    private var shownKind: Kind? = null

    /** What the current window shows, so repeated calls with the same content are no-ops. */
    private var shownContent: Any? = null

    /** True while either variant is on screen. */
    val isShowing: Boolean get() = view != null

    /** The variant on screen, or null. */
    val kind: Kind? get() = shownKind

    /**
     * Shows (or refreshes) the full-screen time's-up cover for [app]'s feed. A call with the same
     * [reason], [app] and [snoozeMinutes] as the one on screen does nothing.
     */
    fun showTimesUp(reason: BlockReason, app: TrackedApp, snoozeMinutes: Int) {
        val content = Triple(reason, app, snoozeMinutes)
        if (shownKind == Kind.TIMES_UP && shownContent == content) return
        val res = service.resources
        val message = messageFor(reason)
        val root = LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(SCRIM)
            val pad = dp(32)
            setPadding(pad, pad, pad, pad)
            // Swallow every touch that misses a button, so the feed underneath never scrolls.
            isClickable = true
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        root.addView(text(service.getString(R.string.limits_times_up_title), 34f, bold = true))
        root.addView(
            text(message, 17f, bold = false, color = TEXT_MUTED),
            column(top = dp(16)),
        )
        root.addView(
            primaryButton(service.getString(R.string.limits_close_app, app.displayName)) { goHome() },
            column(top = dp(40), width = dp(280)),
        )
        val minutes = snoozeMinutes.coerceAtLeast(1)
        root.addView(
            textButton(res.getQuantityString(R.plurals.limits_snooze, minutes, minutes)) {
                hide()
                onSnooze(minutes)
            },
            column(top = dp(12), width = dp(280)),
        )
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        replaceWith(root, lp, Kind.TIMES_UP, content)
        root.post { root.announceForAccessibility("${service.getString(R.string.limits_times_up_title)}. $message") }
    }

    /**
     * Shows the break nudge for [app] after [streak] reels in a row. Does nothing while the
     * time's-up cover is up (it already says more). Hides itself after a while if ignored.
     */
    fun showNudge(app: TrackedApp, streak: Int) {
        if (shownKind == Kind.TIMES_UP) return
        val content = app to streak
        if (shownKind == Kind.NUDGE && shownContent == content) return
        val res = service.resources
        val card = LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            val pad = dp(20)
            setPadding(pad, pad, pad, dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(20).toFloat()
                setColor(CARD)
                setStroke(dp(1), 0x33FFFFFF)
            }
            elevation = dp(8).toFloat()
            isClickable = true
        }
        card.addView(text(service.getString(R.string.limits_nudge_title), 18f, bold = true, center = false))
        card.addView(
            text(res.getQuantityString(R.plurals.limits_nudge_text, streak, streak), 15f, bold = false, color = TEXT_MUTED, center = false),
            column(top = dp(6)),
        )
        val actions = LinearLayout(service).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
        }
        actions.addView(textButton(service.getString(R.string.limits_keep_watching)) { hide() })
        actions.addView(
            primaryButton(service.getString(R.string.limits_close_app, app.displayName)) { goHome() },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { marginStart = dp(8) },
        )
        card.addView(actions, column(top = dp(12)))

        val margin = dp(16)
        val lp = WindowManager.LayoutParams(
            minOf(screenWidth() - 2 * margin, dp(NUDGE_MAX_WIDTH_DP)),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = dp(NUDGE_BOTTOM_DP)
        }
        if (!replaceWith(card, lp, Kind.NUDGE, content)) return
        card.post { card.announceForAccessibility(res.getQuantityString(R.plurals.limits_nudge_text, streak, streak)) }
        card.postDelayed({ if (view === card) hide() }, NUDGE_TIMEOUT_MS)
    }

    /** Removes whichever variant is up; no-op when nothing is showing. */
    fun hide() {
        val v = view ?: return
        view = null
        shownKind = null
        shownContent = null
        try {
            wm.removeViewImmediate(v)
        } catch (e: Exception) {
            Log.w(TAG, "Could not remove limit overlay", e)
        }
    }

    // ------------------------------------------------------------------ internals

    private fun messageFor(reason: BlockReason): String {
        val res = service.resources
        return when (reason) {
            is BlockReason.App -> res.getQuantityString(
                R.plurals.limits_times_up_app,
                reason.count,
                reason.count,
                reason.app.displayName,
                reason.limit,
            )
            is BlockReason.Total -> res.getQuantityString(
                R.plurals.limits_times_up_total,
                reason.count,
                reason.count,
                reason.limit,
            )
        }
    }

    private fun goHome() {
        try {
            service.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
        } catch (e: Exception) {
            Log.w(TAG, "Going home failed", e)
        }
        hide()
        onClose()
    }

    /** Swaps the current window for [v]; returns false (and shows nothing) if adding fails. */
    private fun replaceWith(v: View, lp: WindowManager.LayoutParams, kind: Kind, content: Any): Boolean {
        hide()
        try {
            wm.addView(v, lp)
        } catch (e: Exception) {
            // BadTokenException etc. if the service is being torn down.
            Log.w(TAG, "Could not add limit overlay", e)
            return false
        }
        view = v
        shownKind = kind
        shownContent = content
        return true
    }

    private fun text(s: String, sizeSp: Float, bold: Boolean, color: Int = TEXT, center: Boolean = true) = TextView(service).apply {
        text = s
        setTextColor(color)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        if (bold) typeface = Typeface.DEFAULT_BOLD
        gravity = if (center) Gravity.CENTER_HORIZONTAL else Gravity.START
    }

    private fun primaryButton(label: String, onClick: () -> Unit) = Button(service).apply {
        text = label
        isAllCaps = false
        setTextColor(0xFF101010.toInt())
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        typeface = Typeface.DEFAULT_BOLD
        stateListAnimator = null
        minHeight = dp(48)
        val h = dp(20)
        setPadding(h, dp(10), h, dp(10))
        background = GradientDrawable().apply {
            cornerRadius = dp(100).toFloat()
            setColor(0xFFFFFFFF.toInt())
        }
        setOnClickListener { onClick() }
    }

    private fun textButton(label: String, onClick: () -> Unit) = Button(service).apply {
        text = label
        isAllCaps = false
        setTextColor(TEXT)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        stateListAnimator = null
        minHeight = dp(48)
        val h = dp(16)
        setPadding(h, dp(10), h, dp(10))
        background = GradientDrawable().apply {
            cornerRadius = dp(100).toFloat()
            setColor(0x00000000)
            setStroke(dp(1), 0x55FFFFFF)
        }
        setOnClickListener { onClick() }
    }

    private fun column(top: Int, width: Int = ViewGroup.LayoutParams.MATCH_PARENT) =
        LinearLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = top
            gravity = Gravity.CENTER_HORIZONTAL
        }

    private fun screenWidth(): Int = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        wm.currentWindowMetrics.bounds.width()
    } else {
        val p = Point()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealSize(p)
        p.x
    }

    private fun dp(v: Int): Int = (v * density + 0.5f).toInt()

    private companion object {
        const val TAG = "TimesUpOverlay"
        const val SCRIM = 0xF0101010.toInt()
        const val CARD = 0xF2202020.toInt()
        const val TEXT = 0xFFFFFFFF.toInt()
        const val TEXT_MUTED = 0xCCFFFFFF.toInt()
        const val NUDGE_MAX_WIDTH_DP = 420
        const val NUDGE_BOTTOM_DP = 32
        const val NUDGE_TIMEOUT_MS = 20_000L
    }
}
