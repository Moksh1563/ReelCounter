package com.reelcounter.app.notify

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.reelcounter.app.data.ReelRepository
import kotlinx.coroutines.CancellationException

/** Posts the daily summary, then schedules the next day's run. */
class DailySummaryWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val settings = ReelRepository.get(ctx).settings.current()
        if (!settings.dailySummary) return Result.success()

        try {
            Notifications.postDailySummary(ctx)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Still reschedule so one bad day does not stop future summaries.
        }

        SummaryScheduler.rescheduleFromWorker(ctx)
        return Result.success()
    }
}
