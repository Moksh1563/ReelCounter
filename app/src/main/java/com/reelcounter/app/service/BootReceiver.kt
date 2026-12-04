package com.reelcounter.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** After a reboot: starts the "Only on in Instagram & YouTube" watcher if it is on and set up. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                AppWatcher.sync(context.applicationContext)
            } catch (e: IllegalStateException) {
                Log.w(TAG, "Starting the watcher after boot failed", e)
            } catch (e: SecurityException) {
                Log.w(TAG, "Starting the watcher after boot failed", e)
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        const val TAG = "BootReceiver"
    }
}
