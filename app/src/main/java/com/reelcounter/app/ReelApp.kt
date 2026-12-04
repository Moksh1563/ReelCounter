package com.reelcounter.app

import android.app.Application
import android.util.Log
import androidx.work.ExistingWorkPolicy
import com.reelcounter.app.data.ReelRepository
import com.reelcounter.app.dist.DistFeatures
import com.reelcounter.app.notify.Notifications
import com.reelcounter.app.notify.SummaryScheduler
import com.reelcounter.app.notify.WeeklyScheduler
import com.reelcounter.app.service.DiagnosticsLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class ReelApp : Application() {
    /** Process-lifetime scope; only follows the diagnostics setting. */
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        DiagnosticsLog.init(this)
        Notifications.createChannels(this)
        SummaryScheduler.reschedule(this, ExistingWorkPolicy.KEEP)
        WeeklyScheduler.reschedule(this, ExistingWorkPolicy.KEEP)
        // Sideload build: payment-pause safety check and the "Only on in Instagram & YouTube" watcher.
        appScope.launch { DistFeatures.onAppStart(this@ReelApp) }
        appScope.launch {
            try {
                ReelRepository.get(this@ReelApp).settings.settings
                    .map { it.diagnostics }
                    .distinctUntilChanged()
                    .collect { DiagnosticsLog.enabled = it }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Diagnostics setting collection failed", e)
            }
        }
    }

    private companion object {
        const val TAG = "ReelApp"
    }
}
