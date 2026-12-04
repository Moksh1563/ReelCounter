package com.reelcounter.app.notify

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.reelcounter.app.R
import com.reelcounter.app.data.AppSettings
import com.reelcounter.app.data.Days
import com.reelcounter.app.data.ReelRepository
import com.reelcounter.app.data.TrackedApp
import com.reelcounter.app.ui.MainActivity

object Notifications {
    const val CHANNEL_LIMITS = "limits"
    const val CHANNEL_SUMMARY = "summary"
    const val CHANNEL_MILESTONES = "milestones"
    const val CHANNEL_WATCHER = "watcher"

    private const val ID_LIMIT = 1001
    private const val ID_MILESTONE = 1002
    private const val ID_SUMMARY = 1003

    /** Creates all notification channels. Safe to call repeatedly (minSdk 26, so channels always exist). */
    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        val limits = NotificationChannel(
            CHANNEL_LIMITS,
            context.getString(R.string.notify_channel_limits),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply { description = context.getString(R.string.notify_channel_limits_desc) }
        val summary = NotificationChannel(
            CHANNEL_SUMMARY,
            context.getString(R.string.notify_channel_summary),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply { description = context.getString(R.string.notify_channel_summary_desc) }
        val milestones = NotificationChannel(
            CHANNEL_MILESTONES,
            context.getString(R.string.notify_channel_milestones),
            NotificationManager.IMPORTANCE_LOW,
        ).apply { description = context.getString(R.string.notify_channel_milestones_desc) }
        val watcher = NotificationChannel(
            CHANNEL_WATCHER,
            context.getString(R.string.watcher_channel),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = context.getString(R.string.watcher_channel_desc)
            setShowBadge(false)
        }
        nm.createNotificationChannels(listOf(limits, summary, milestones, watcher))
    }

    /**
     * Called by the tracker after every counted reel. Fires the daily-limit alert once per day
     * and a quiet milestone notification every [AppSettings.milestoneEvery] reels.
     */
    suspend fun onReelRecorded(context: Context, countToday: Int, settings: AppSettings) {
        val ctx = context.applicationContext
        if (countToday <= 0 || !canPost(ctx)) return
        val repo = ReelRepository.get(ctx)
        val today = Days.today()

        if (settings.limitAlerts && settings.dailyLimit > 0 && countToday >= settings.dailyLimit) {
            // Query and build first; re-check permission right before claiming today's slot so a
            // missing permission never consumes the once-a-day alert. Settings has no
            // non-mutating reader, so markLimitNotified (atomic test-and-set) stays the gate.
            val watched = repo.dao.durationForDay(today)
            val text = if (watched > 0) {
                ctx.getString(R.string.notify_limit_text, formatWatch(watched))
            } else {
                ctx.getString(R.string.notify_limit_text_no_time, settings.dailyLimit)
            }
            val n = NotificationCompat.Builder(ctx, CHANNEL_LIMITS)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(ctx.getString(R.string.notify_limit_title, countToday))
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_REMINDER)
                .setContentIntent(openAppIntent(ctx))
                .setAutoCancel(true)
                .build()
            if (canPost(ctx) && repo.settings.markLimitNotified(today)) {
                post(ctx, ID_LIMIT, n)
            }
        }

        val every = settings.milestoneEvery
        if (every > 0 && countToday % every == 0) {
            val watched = repo.dao.durationForDay(today)
            val n = NotificationCompat.Builder(ctx, CHANNEL_MILESTONES)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(ctx.getString(R.string.notify_milestone_title, countToday))
                .setContentText(ctx.getString(R.string.notify_milestone_text, formatWatch(watched)))
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setOnlyAlertOnce(true)
                .setSilent(true)
                .setContentIntent(openAppIntent(ctx))
                .setAutoCancel(true)
                .build()
            post(ctx, ID_MILESTONE, n)
        }
    }

    /** Posts today's summary (count, watch time, per-app lines, change vs yesterday). */
    suspend fun postDailySummary(context: Context) {
        val ctx = context.applicationContext
        if (!canPost(ctx)) return
        val repo = ReelRepository.get(ctx)
        // Read the clock once. A run shortly after midnight (summary hour 0-3, or a delayed
        // late-evening run) summarizes the day that just ended instead of the new, empty one.
        val now = java.time.LocalDateTime.now(Days.zone())
        val isPreviousDay = now.hour < 4
        val targetDate = if (isPreviousDay) now.toLocalDate().minusDays(1) else now.toLocalDate()
        val today = Days.keyOf(targetDate) // day being summarized
        val yesterday = Days.keyOf(targetDate.minusDays(1))

        val count = repo.dao.countForDay(today)
        val watched = repo.dao.durationForDay(today)
        val perApp = repo.dao.perAppForDay(today)
        val yCount = repo.dao.countForDay(yesterday)
        val limit = repo.settings.current().dailyLimit

        val diff = count - yCount
        val vsLine = when {
            diff > 0 -> ctx.getString(R.string.notify_summary_vs_more, diff)
            diff < 0 -> ctx.getString(R.string.notify_summary_vs_less, -diff)
            else -> ctx.getString(R.string.notify_summary_vs_same)
        }

        val title: String
        val text: String
        val big: String
        if (count == 0) {
            title = ctx.getString(
                if (isPreviousDay) R.string.notify_summary_prev_none_title else R.string.notify_summary_none_title,
            )
            text = ctx.getString(
                if (isPreviousDay) R.string.notify_summary_prev_none_text else R.string.notify_summary_none_text,
            )
            big = if (yCount > 0) "$text\n$vsLine" else text
        } else {
            title = ctx.getString(R.string.notify_summary_title)
            text = ctx.getString(
                if (isPreviousDay) R.string.notify_summary_prev_text else R.string.notify_summary_text,
                count,
                formatWatch(watched),
            )
            val lines = mutableListOf(text)
            perApp.forEach { row ->
                val app = TrackedApp.fromName(row.app)
                lines += ctx.getString(
                    R.string.notify_summary_app_line,
                    app?.displayName ?: row.app,
                    app?.feedName ?: "",
                    row.count,
                ).replace("  ", " ")
            }
            lines += vsLine
            if (limit > 0 && count > limit) {
                lines += ctx.getString(R.string.notify_summary_over_limit, limit)
            }
            big = lines.joinToString("\n")
        }

        val n = NotificationCompat.Builder(ctx, CHANNEL_SUMMARY)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(big))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setContentIntent(openAppIntent(ctx))
            .setAutoCancel(true)
            .build()
        post(ctx, ID_SUMMARY, n)
    }

    private fun canPost(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    @SuppressLint("MissingPermission")
    private fun post(context: Context, id: Int, notification: Notification): Boolean {
        if (!canPost(context)) return false
        return try {
            NotificationManagerCompat.from(context).notify(id, notification)
            true
        } catch (e: SecurityException) {
            // Permission revoked between the check and the call; nothing to do.
            false
        }
    }

    fun openAppIntent(context: Context): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    /** Small local formatter ("1h 05m", "12m", "45s", "0m"); the UI module owns the shared one. */
    private fun formatWatch(ms: Long): String {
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
