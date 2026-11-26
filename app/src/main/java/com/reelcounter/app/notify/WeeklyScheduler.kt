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
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalTime
import java.time.ZonedDateTime
import java.time.temporal.TemporalAdjusters
import java.util.concurrent.TimeUnit

/** Schedules [WeeklyReportWorker] for the next Sunday at 20:00 local time. */
object WeeklyScheduler {
    const val WORK_NAME = "weekly_report"
    private const val TAG = "WeeklyScheduler"

    /** Day and local time the weekly report fires. */
    val REPORT_DAY: DayOfWeek = DayOfWeek.SUNDAY
    val REPORT_TIME: LocalTime = LocalTime.of(20, 0)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Non-blocking entry point: reads settings and (re)schedules or cancels the weekly report.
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
                Log.w(TAG, "Failed to schedule weekly report", e)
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
        if (!settings.weeklyReport) {
            wm.cancelUniqueWork(WORK_NAME)
            return
        }
        val now = ZonedDateTime.now(Days.zone())
        val delayMs = Duration.between(now, nextRunAt(now)).toMillis().coerceAtLeast(0)
        val request = OneTimeWorkRequestBuilder<WeeklyReportWorker>()
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .addTag(WORK_NAME)
            .build()
        wm.enqueueUniqueWork(WORK_NAME, policy, request)
    }

    /**
     * Next [REPORT_DAY] at [REPORT_TIME] at least one minute after [now]. Built from the local
     * date and zone, so it stays at 20:00 wall-clock across DST changes (ZonedDateTime shifts a
     * time that falls in a gap forward).
     */
    internal fun nextRunAt(now: ZonedDateTime): ZonedDateTime {
        val date = now.toLocalDate()
        val candidate = date.with(TemporalAdjusters.nextOrSame(REPORT_DAY))
            .atTime(REPORT_TIME).atZone(now.zone)
        if (candidate.isAfter(now.plusMinutes(1))) return candidate
        return date.with(TemporalAdjusters.next(REPORT_DAY)).atTime(REPORT_TIME).atZone(now.zone)
    }
}
