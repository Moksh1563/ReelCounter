package com.reelcounter.app

import android.app.Application
import android.util.Log
import androidx.work.ExistingWorkPolicy
import com.reelcounter.app.data.ReelRepository
import com.reelcounter.app.notify.Notifications
import com.reelcounter.app.notify.SummaryScheduler
import com.reelcounter.app.notify.WeeklyScheduler
import com.reelcounter.app.service.AppWatcher
import com.reelcounter.app.service.DiagnosticsLog
import com.reelcounter.app.service.PaymentPauser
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
        // Safety: tracking switched off for a payment app is never left off (e.g. after a reboot).
        appScope.launch {
            try {
                PaymentPauser.checkOnStart(this@ReelApp)
            } catch (e: Exception) {
                Log.w(TAG, "Payment pause check failed", e)
            }
        }
        // "Only on in Instagram & YouTube": start (or stop) the watcher to match the setting.
        appScope.launch {
            try {
                AppWatcher.sync(this@ReelApp)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Watcher sync failed", e)
            }
        }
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
