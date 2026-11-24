package com.reelcounter.app.notify

import android.content.Context
import android.util.Log
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.reelcounter.app.data.Days
import com.reelcounter.app.data.ReelRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

/** Schedules [DailySummaryWorker] for the next occurrence of the configured summary hour. */
object SummaryScheduler {
    const val WORK_NAME = "daily_summary"
    private const val TAG = "SummaryScheduler"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Non-blocking entry point: reads settings and (re)schedules or cancels the summary work.
     * Settings changes use REPLACE; app start uses KEEP so it never disturbs a pending run.
     */
    fun reschedule(context: Context, policy: ExistingWorkPolicy = ExistingWorkPolicy.REPLACE) {
        val app = context.applicationContext
        scope.launch {
            try {
                schedule(app, policy)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Never crash the app because scheduling failed; next app start retries.
                Log.w(TAG, "Failed to schedule daily summary", e)
            }
        }
    }

    /**
     * Called from the worker itself. APPEND_OR_REPLACE chains the next run after the
     * currently-running one instead of cancelling it (which REPLACE would do).
     */
    internal suspend fun rescheduleFromWorker(context: Context) {
        schedule(context.applicationContext, ExistingWorkPolicy.APPEND_OR_REPLACE)
    }

    private suspend fun schedule(context: Context, policy: ExistingWorkPolicy) {
        val settings = ReelRepository.get(context).settings.current()
        val wm = WorkManager.getInstance(context)
        if (!settings.dailySummary) {
            wm.cancelUniqueWork(WORK_NAME)
            return
        }
        val delayMs = delayUntilNext(settings.summaryHour)
        val request = OneTimeWorkRequestBuilder<DailySummaryWorker>()
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .addTag(WORK_NAME)
            .build()
        wm.enqueueUniqueWork(WORK_NAME, policy, request)
    }

    /** Millis from now until the next local [hour]:00 at least one minute in the future. */
    private fun delayUntilNext(hour: Int): Long {
        val zone = Days.zone()
        val now = ZonedDateTime.now(zone)
        var next = now.toLocalDate().atTime(hour.coerceIn(0, 23), 0).atZone(zone)
        if (!next.isAfter(now.plusMinutes(1))) {
            next = now.toLocalDate().plusDays(1).atTime(hour.coerceIn(0, 23), 0).atZone(zone)
        }
        return Duration.between(now, next).toMillis().coerceAtLeast(0)
    }
}
