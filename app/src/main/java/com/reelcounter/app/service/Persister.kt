package com.reelcounter.app.service

import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Process-lifetime, strictly ordered queue for [ReelTrackerService]'s database writes. Never
 * cancelled, so a session flushed while the service stops is still written.
 */
internal object Persister {
    private const val TAG = "ReelTrackerService"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val queue = Channel<suspend () -> Unit>(Channel.UNLIMITED)

    init {
        scope.launch {
            for (job in queue) run(job)
        }
    }

    @Suppress("TooGenericExceptionCaught") // any failed write must not stop the queue
    private suspend fun run(job: suspend () -> Unit) {
        try {
            job()
        } catch (e: CancellationException) {
            // The scope is never cancelled; only stop if it really was.
            if (!scope.isActive) throw e
            Log.w(TAG, "Persist job cancelled", e)
        } catch (e: Exception) {
            Log.w(TAG, "Persist job failed", e)
        }
    }

    fun submit(job: suspend () -> Unit) {
        queue.trySend(job)
    }
}
