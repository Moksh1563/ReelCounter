package com.reelcounter.app.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class ReelWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        // Keep the receiver alive while the database is read, then finish.
        val result = goAsync()
        val app = context.applicationContext
        scope.launch {
            try {
                // Bounded well under the ~10s goAsync broadcast limit.
                withTimeoutOrNull(UPDATE_TIMEOUT_MS) { ReelWidget.updateAll(app, appWidgetIds) }
                    ?: Log.w(TAG, "Widget update timed out")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Widget stays on its previous content; the next refresh will retry.
                Log.w(TAG, "Widget update failed", e)
            } finally {
                result.finish()
            }
        }
    }

    private companion object {
        const val TAG = "ReelWidgetProvider"
        const val UPDATE_TIMEOUT_MS = 8_000L
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
