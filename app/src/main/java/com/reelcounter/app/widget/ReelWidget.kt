package com.reelcounter.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.Log
import android.view.View
import android.widget.RemoteViews
import com.reelcounter.app.R
import com.reelcounter.app.data.Days
import com.reelcounter.app.data.ReelRepository
import com.reelcounter.app.ui.MainActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Home-screen widget showing today's reel count, watch time and progress toward the daily limit.
 *
 * Midnight reset: manifest receivers cannot reliably get ACTION_DATE_CHANGED, so the widget relies on
 * updatePeriodMillis (30 min) plus refreshes triggered whenever the tracker service records a reel.
 */
object ReelWidget {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val pending = AtomicBoolean(false)
    private const val DEBOUNCE_MS = 500L
    private const val TAG = "ReelWidget"

    /** Safe to call from any thread, as often as needed; bursts are coalesced into one update. */
    fun refresh(context: Context) {
        val app = context.applicationContext
        if (!pending.compareAndSet(false, true)) return
        scope.launch {
            try {
                delay(DEBOUNCE_MS)
            } finally {
                // Reset before reading so refreshes arriving mid-update are not lost, and always
                // reset (even on cancellation) so a failure can never block future refreshes.
                pending.set(false)
            }
            try {
                updateAll(app)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Widget refresh failed", e)
            }
        }
    }

    /** Reads today's numbers and pushes them to every widget instance. */
    internal suspend fun updateAll(context: Context, ids: IntArray? = null) {
        val manager = AppWidgetManager.getInstance(context)
        val widgetIds = ids ?: manager.getAppWidgetIds(ComponentName(context, ReelWidgetProvider::class.java))
        if (widgetIds.isEmpty()) return

        val repo = ReelRepository.get(context)
        val today = Days.today()
        val count = repo.dao.countForDay(today)
        val durationMs = repo.dao.durationForDay(today)
        val limit = repo.settings.current().dailyLimit

        val views = buildViews(context, count, durationMs, limit)
        for (id in widgetIds) manager.updateAppWidget(id, views)
    }

    private fun buildViews(context: Context, count: Int, durationMs: Long, limit: Int): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget_reel)
        views.setTextViewText(R.id.widget_count, count.toString())
        views.setTextViewText(R.id.widget_label, context.getString(R.string.widget_reels_today))

        val watched = formatDuration(durationMs)
        val detail = if (limit > 0) {
            context.getString(R.string.widget_watched_limit, watched, limit)
        } else {
            context.getString(R.string.widget_watched, watched)
        }
        views.setTextViewText(R.id.widget_detail, detail)

        if (limit > 0) {
            views.setViewVisibility(R.id.widget_progress, View.VISIBLE)
            views.setProgressBar(R.id.widget_progress, limit, count.coerceAtMost(limit), false)
        } else {
            views.setViewVisibility(R.id.widget_progress, View.GONE)
        }

        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pi = PendingIntent.getActivity(
            context, 0, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        views.setOnClickPendingIntent(R.id.widget_root, pi)
        return views
    }

    /** "1h 05m", "12m", "45s", "0m" — same format as the app UI. */
    private fun formatDuration(ms: Long): String {
        val totalSec = (ms / 1000).coerceAtLeast(0)
        val h = totalSec / 3600
        val m = (totalSec % 3600) / 60
        val s = totalSec % 60
        return when {
            h > 0 -> "${h}h ${m.toString().padStart(2, '0')}m"
            m > 0 -> "${m}m"
            s > 0 -> "${s}s"
            else -> "0m"
        }
    }
}
