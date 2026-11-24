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
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.TextView
import com.reelcounter.app.R
import kotlin.math.abs

/**
 * Floating pill that shows today's total reel count on top of other apps.
 *
 * Drawn as a TYPE_ACCESSIBILITY_OVERLAY window, so it needs no "Display over other apps"
 * permission: the accessibility service already grants it. It never takes focus, so the app
 * underneath keeps receiving keys and touches outside the pill.
 *
 * Main thread only. [onMoved] receives the new position (px from the top-right corner) after
 * the user drags the pill.
 */
class OverlayController(
    private val service: AccessibilityService,
    private val onMoved: (x: Int, y: Int) -> Unit,
) {
    private val wm = service.getSystemService(WindowManager::class.java)
    private val density = service.resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(service).scaledTouchSlop

    private var view: TextView? = null
    private var count = 0
    private var limit = 0

    val isShowing: Boolean get() = view != null

    /** Shows the pill at the saved position (-1 = default); no-op if already showing. */
    fun show(savedX: Int, savedY: Int) {
        if (view != null) return
        val tv = TextView(service).apply {
            setTextColor(0xFFFFFFFF.toInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = Typeface.DEFAULT_BOLD
            val h = dp(12)
            val v = dp(6)
            setPadding(h, v, h, v)
            elevation = dp(4).toFloat()
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = if (savedX >= 0) savedX else dp(12)
            y = if (savedY >= 0) savedY else dp(96)
        }
        tv.setOnTouchListener(DragListener(lp))
        try {
            wm.addView(tv, lp)
        } catch (e: Exception) {
            // BadTokenException etc. if the service is being torn down.
            Log.w(TAG, "Could not add overlay", e)
            return
        }
        view = tv
        render(tv, pulse = false)
        // A position saved in another orientation can be off-screen now; pull it back once the
        // pill has been measured, and save the corrected spot.
        tv.post {
            if (view !== tv) return@post
            val (sw, sh) = screenSize()
            val cx = lp.x.coerceIn(0, maxOf(0, sw - tv.width))
            val cy = lp.y.coerceIn(0, maxOf(0, sh - tv.height))
            if (cx != lp.x || cy != lp.y) {
                lp.x = cx
                lp.y = cy
                try {
                    wm.updateViewLayout(tv, lp)
                    onMoved(cx, cy)
                } catch (e: Exception) {
                    Log.w(TAG, "Overlay clamp failed", e)
                }
            }
        }
    }

    /** Full display size in px (FLAG_LAYOUT_IN_SCREEN lays out against the whole screen). */
    private fun screenSize(): Pair<Int, Int> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            wm.currentWindowMetrics.bounds.let { it.width() to it.height() }
        } else {
            val p = Point()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealSize(p)
            p.x to p.y
        }

    fun hide() {
        val v = view ?: return
        view = null
        v.animate().cancel()
        try {
            wm.removeViewImmediate(v)
        } catch (e: Exception) {
            Log.w(TAG, "Could not remove overlay", e)
        }
    }

    /** Updates the number shown; pulses when the count goes up while visible. */
    fun update(newCount: Int, newLimit: Int) {
        val grew = newCount > count
        val changed = newCount != count || newLimit != limit
        count = newCount
        limit = newLimit
        if (changed) view?.let { render(it, pulse = grew) }
    }

    private fun render(tv: TextView, pulse: Boolean) {
        val over = limit in 1..count
        tv.text = service.getString(R.string.service_overlay_text, count)
        tv.contentDescription = service.resources.getQuantityString(R.plurals.service_overlay_desc, count, count)
        tv.background = GradientDrawable().apply {
            cornerRadius = dp(100).toFloat()
            setColor(if (over) 0xE6D32F2F.toInt() else 0xCC121212.toInt())
            setStroke(dp(1), 0x40FFFFFF)
        }
        if (pulse) {
            tv.animate().cancel()
            tv.scaleX = 1f
            tv.scaleY = 1f
            tv.animate().scaleX(1.25f).scaleY(1.25f).setDuration(110).withEndAction {
                tv.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
            }.start()
        }
    }

    private inner class DragListener(private val lp: WindowManager.LayoutParams) : View.OnTouchListener {
        private var downRawX = 0f
        private var downRawY = 0f
        private var startX = 0
        private var startY = 0
        private var dragging = false

        override fun onTouch(v: View, e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = e.rawX
                    downRawY = e.rawY
                    startX = lp.x
                    startY = lp.y
                    dragging = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downRawX
                    val dy = e.rawY - downRawY
                    if (!dragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)) dragging = true
                    if (dragging && view === v) {
                        // Gravity END: x grows leftwards. Clamp to the screen so the saved
                        // position is always one the pill can actually sit at.
                        val (sw, sh) = screenSize()
                        lp.x = (startX - dx).toInt().coerceIn(0, maxOf(0, sw - v.width))
                        lp.y = (startY + dy).toInt().coerceIn(0, maxOf(0, sh - v.height))
                        try {
                            wm.updateViewLayout(v, lp)
                        } catch (ex: Exception) {
                            Log.w(TAG, "Overlay move failed", ex)
                        }
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (dragging) onMoved(lp.x, lp.y) else v.performClick()
                    dragging = false
                }
                MotionEvent.ACTION_CANCEL -> dragging = false
            }
            return true
        }
    }

    private fun dp(v: Int): Int = (v * density + 0.5f).toInt()

    private companion object {
        const val TAG = "OverlayController"
    }
}
