package com.reelcounter.app.service

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Build
import android.util.Log

/** Reads which apps came to the front from usage events. Only package names and times. */
object FrontApp {
    private const val TAG = "FrontApp"

    /**
     * (time, package) of every activity-resumed event in [from]..[to], oldest first; null without
     * usage access or when reading fails (callers treat that as "front app unknown").
     */
    fun resumedEvents(ctx: Context, from: Long, to: Long): List<Pair<Long, String>>? = events(ctx, from, to)
        ?.filter { it.type == FrontEvent.Type.RESUMED }
        ?.map { it.time to it.pkg }

    /**
     * Every activity resumed or paused/stopped (moved to the background before Android 10) in
     * [from]..[to], oldest first; null without usage access or when reading fails.
     */
    fun events(ctx: Context, from: Long, to: Long): List<FrontEvent>? {
        val events = query(ctx, from, to) ?: return null
        val out = ArrayList<FrontEvent>()
        val event = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            val pkg = event.packageName
            val type = typeOf(event.eventType)
            if (pkg != null && type != null) out += FrontEvent(event.timeStamp, type, pkg, event.className)
        }
        return out
    }

    private fun typeOf(eventType: Int): FrontEvent.Type? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        when (eventType) {
            UsageEvents.Event.ACTIVITY_RESUMED -> FrontEvent.Type.RESUMED
            UsageEvents.Event.ACTIVITY_PAUSED, UsageEvents.Event.ACTIVITY_STOPPED -> FrontEvent.Type.GONE
            else -> null
        }
    } else {
        @Suppress("DEPRECATION")
        when (eventType) {
            UsageEvents.Event.MOVE_TO_FOREGROUND -> FrontEvent.Type.RESUMED
            UsageEvents.Event.MOVE_TO_BACKGROUND -> FrontEvent.Type.GONE
            else -> null
        }
    }

    private fun query(ctx: Context, from: Long, to: Long): UsageEvents? {
        if (!PaymentPauser.hasUsageAccess(ctx)) return null
        val usm = ctx.getSystemService(UsageStatsManager::class.java) ?: return null
        return try {
            usm.queryEvents(from, to)
        } catch (e: SecurityException) {
            Log.w(TAG, "No usage access", e)
            null
        } catch (e: IllegalStateException) {
            Log.w(TAG, "Usage events unavailable", e)
            null
        }
    }
}
