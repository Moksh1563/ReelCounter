package com.reelcounter.app.notify

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.reelcounter.app.R
import com.reelcounter.app.data.Days
import com.reelcounter.app.data.ReelRepository
import com.reelcounter.app.data.Streaks
import com.reelcounter.app.data.TrackedApp
import com.reelcounter.app.ui.MainActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Posts the weekly report (Mon..Sun ending on the report Sunday), then schedules next week's run. */
class WeeklyReportWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val settings = ReelRepository.get(ctx).settings.current()
        if (!settings.weeklyReport) return Result.success()

        try {
            postWeeklyReport(ctx)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Still reschedule so one bad week does not stop future reports.
            Log.w(TAG, "Failed to post weekly report", e)
        }

        WeeklyScheduler.rescheduleFromWorker(ctx)
        return Result.success()
    }

    private suspend fun postWeeklyReport(ctx: Context) {
        if (!canPost(ctx)) return
        createChannel(ctx)
        val repo = ReelRepository.get(ctx)
        val today = LocalDate.now(Days.zone())
        // A run delayed past Sunday still reports the week that just ended.
        val end = today.with(TemporalAdjusters.previousOrSame(WeeklyScheduler.REPORT_DAY))
        val from = end.minusDays(6)
        val lastFrom = end.minusDays(13)
        val lastTo = end.minusDays(7)

        val allDays = repo.allDays().first()
        val trackingStart = allDays.minOfOrNull { it.day }
        val week = repo.dailyCounts(Days.keyOf(from), Days.keyOf(end)).first()
            .associate { it.day to it.count }
        val lastTotal = repo.dailyCounts(Days.keyOf(lastFrom), Days.keyOf(lastTo)).first().sumOf { it.count }
        val topApp = repo.perAppForRange(Days.keyOf(from), Days.keyOf(end)).first().maxByOrNull { it.count }
        val limit = repo.settings.current().dailyLimit
        val streak = Streaks.summarize(allDays, limit, Days.today()).current

        val total = week.values.sum()
        val trackedKeys = Days.range(Days.keyOf(from), Days.keyOf(end))
            .filter { trackingStart != null && it >= trackingStart }

        val title: String
        val text: String
        val lines = mutableListOf<String>()
        if (total == 0) {
            title = ctx.getString(R.string.goals_weekly_none_title)
            text = ctx.getString(R.string.goals_weekly_none_text)
            lines += text
        } else {
            title = ctx.getString(R.string.goals_weekly_title, total)
            text = changeLine(ctx, total, lastTotal)
            lines += text
            val avg = total.toDouble() / trackedKeys.size.coerceAtLeast(1)
            lines += ctx.getString(R.string.goals_weekly_average, String.format(Locale.getDefault(), "%.1f", avg))
            topApp?.let { row ->
                val app = TrackedApp.fromName(row.app)
                lines += ctx.getString(
                    R.string.goals_weekly_top_app,
                    app?.displayName ?: row.app,
                    app?.feedName ?: "",
                    row.count,
                ).replace("  ", " ")
            }
            trackedKeys.minByOrNull { week[it] ?: 0 }?.let { key ->
                lines += ctx.getString(R.string.goals_weekly_best_day, dayName(key), week[key] ?: 0)
            }
        }
        val days = ctx.resources.getQuantityString(R.plurals.goals_days, streak, streak)
        lines += ctx.getString(R.string.goals_weekly_streak, days)

        val n = NotificationCompat.Builder(ctx, CHANNEL_WEEKLY)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(lines.joinToString("\n")))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setContentIntent(openAppIntent(ctx))
            .setAutoCancel(true)
            .build()
        post(ctx, n)
    }

    private fun changeLine(ctx: Context, total: Int, lastTotal: Int): String {
        if (lastTotal <= 0) return ctx.getString(R.string.goals_weekly_no_last)
        val pct = ((total - lastTotal) * 100.0 / lastTotal).roundToInt()
        return when {
            pct > 0 -> ctx.getString(R.string.goals_weekly_up, pct, lastTotal)
            pct < 0 -> ctx.getString(R.string.goals_weekly_down, abs(pct), lastTotal)
            else -> ctx.getString(R.string.goals_weekly_same)
        }
    }

    private fun dayName(key: String): String =
        Days.parse(key).format(DateTimeFormatter.ofPattern("EEEE", Locale.getDefault()))

    private fun createChannel(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(
            CHANNEL_WEEKLY,
            ctx.getString(R.string.goals_weekly_channel),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply { description = ctx.getString(R.string.goals_weekly_channel_desc) }
        nm.createNotificationChannel(channel) // No-op when it already exists.
    }

    private fun canPost(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        return NotificationManagerCompat.from(ctx).areNotificationsEnabled()
    }

    @SuppressLint("MissingPermission")
    private fun post(ctx: Context, notification: android.app.Notification) {
        if (!canPost(ctx)) return
        try {
            NotificationManagerCompat.from(ctx).notify(ID_WEEKLY, notification)
        } catch (e: SecurityException) {
            Log.w(TAG, "Notification permission revoked before posting weekly report")
        }
    }

    private fun openAppIntent(ctx: Context): PendingIntent {
        val intent = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(
            ctx,
            REQUEST_OPEN,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    companion object {
        const val CHANNEL_WEEKLY = "weekly"
        private const val ID_WEEKLY = 1104
        private const val REQUEST_OPEN = 4
        private const val TAG = "WeeklyReportWorker"
    }
}
