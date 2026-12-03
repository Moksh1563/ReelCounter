package com.reelcounter.app.service

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Build
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.WorkerParameters

/**
 * While Reel Counter is switched off for a payment app: checks every
 * [PaymentPauser.RESUME_POLL_MS] which app is in front and switches tracking back on once the
 * payment app is left (see [PaymentPausePolicy.resumeDecision]). Only package names are read.
 */
class ResumeWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        if (!PaymentPauser.isPaused(ctx)) return Result.success()
        val now = System.currentTimeMillis()
        val pausedAt = PaymentPauser.pausedAt(ctx)
        // Turned back on some other way (the user, the tile): just end the pause.
        val decision = if (ServiceStatus.isEnabled(ctx)) {
            ResumeDecision.RESUME
        } else {
            val front = frontPackage(ctx, since = pausedAt - LOOKBACK_MS, now = now)
            PaymentPausePolicy.resumeDecision(front, PaymentApps.find(ctx), pausedAt, now)
        }
        DiagnosticsLog.log(DiagnosticsLog.SERVICE, "payment pause check: $decision")
        when (decision) {
            // A failed resume means the permission is gone: nothing more this worker can do.
            ResumeDecision.RESUME -> if (!PaymentPauser.resume(ctx, cancelWork = false)) Log.w(TAG, "Could not switch tracking back on")
            // Runs after this one finishes.
            ResumeDecision.WAIT -> PaymentPauser.scheduleCheck(ctx, ExistingWorkPolicy.APPEND_OR_REPLACE)
        }
        return Result.success()
    }

    /**
     * Package of the most recently resumed activity since [since], or null without usage access
     * or without events. Looking back to before the pause means the payment app's own resume is
     * found even if nothing happened since, so "still in the payment app" is not "unknown".
     */
    private fun frontPackage(ctx: Context, since: Long, now: Long): String? {
        if (!PaymentPauser.hasUsageAccess(ctx)) return null
        val usm = ctx.getSystemService(UsageStatsManager::class.java) ?: return null
        val events = try {
            usm.queryEvents(since.coerceAtMost(now - LOOKBACK_MS), now)
        } catch (e: SecurityException) {
            Log.w(TAG, "No usage access", e)
            return null
        } ?: return null
        val resumed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            UsageEvents.Event.ACTIVITY_RESUMED
        } else {
            @Suppress("DEPRECATION")
            UsageEvents.Event.MOVE_TO_FOREGROUND
        }
        var latest: String? = null
        val event = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            if (event.eventType == resumed) latest = event.packageName
        }
        return latest
    }

    private companion object {
        const val TAG = "ResumeWorker"
        const val LOOKBACK_MS = 60_000L
    }
}
