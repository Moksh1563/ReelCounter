package com.reelcounter.app.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(
    name = "settings",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

data class AppSettings(
    /** Daily reel limit; 0 means no limit. */
    val dailyLimit: Int = 100,
    /** [TrackedApp.name] values that should be counted. */
    val enabledApps: Set<String> = TrackedApp.entries.map { it.name }.toSet(),
    /** Notify once per day when [dailyLimit] is reached. */
    val limitAlerts: Boolean = true,
    /** Post an end-of-day summary notification. */
    val dailySummary: Boolean = true,
    /** Local hour (0..23) for the daily summary notification. */
    val summaryHour: Int = 21,
    /** Post a quiet milestone notification every N reels; 0 disables. */
    val milestoneEvery: Int = 0,
    /** Floating counter over other apps: one of [OverlayMode]. */
    val overlayMode: Int = OverlayMode.IN_FEED,
    /** Saved bubble position in px from the top-right corner; -1 means default. */
    val overlayX: Int = -1,
    val overlayY: Int = -1,
)

object OverlayMode {
    const val OFF = 0
    /** Only while a Reels / Shorts feed is on screen. */
    const val IN_FEED = 1
    /** All the time while the tracker is running. */
    const val ALWAYS = 2
}

class SettingsRepository(private val context: Context) {
    private object K {
        val DAILY_LIMIT = intPreferencesKey("daily_limit")
        val ENABLED_APPS = stringSetPreferencesKey("enabled_apps")
        val LIMIT_ALERTS = booleanPreferencesKey("limit_alerts")
        val DAILY_SUMMARY = booleanPreferencesKey("daily_summary")
        val SUMMARY_HOUR = intPreferencesKey("summary_hour")
        val MILESTONE_EVERY = intPreferencesKey("milestone_every")
        val LAST_LIMIT_DAY = stringPreferencesKey("last_limit_notified_day")
        val OVERLAY_MODE = intPreferencesKey("overlay_mode")
        val OVERLAY_X = intPreferencesKey("overlay_x")
        val OVERLAY_Y = intPreferencesKey("overlay_y")
    }

    val settings: Flow<AppSettings> = context.dataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { p ->
        val d = AppSettings()
        AppSettings(
            dailyLimit = p[K.DAILY_LIMIT] ?: d.dailyLimit,
            enabledApps = p[K.ENABLED_APPS] ?: d.enabledApps,
            limitAlerts = p[K.LIMIT_ALERTS] ?: d.limitAlerts,
            dailySummary = p[K.DAILY_SUMMARY] ?: d.dailySummary,
            summaryHour = p[K.SUMMARY_HOUR] ?: d.summaryHour,
            milestoneEvery = p[K.MILESTONE_EVERY] ?: d.milestoneEvery,
            overlayMode = p[K.OVERLAY_MODE] ?: d.overlayMode,
            overlayX = p[K.OVERLAY_X] ?: d.overlayX,
            overlayY = p[K.OVERLAY_Y] ?: d.overlayY,
        )
    }

    suspend fun setOverlayMode(v: Int) {
        context.dataStore.edit { it[K.OVERLAY_MODE] = v.coerceIn(OverlayMode.OFF, OverlayMode.ALWAYS) }
    }

    suspend fun setOverlayPosition(x: Int, y: Int) {
        context.dataStore.edit {
            it[K.OVERLAY_X] = x
            it[K.OVERLAY_Y] = y
        }
    }

    suspend fun current(): AppSettings = settings.first()

    suspend fun setDailyLimit(v: Int) {
        context.dataStore.edit { it[K.DAILY_LIMIT] = v.coerceAtLeast(0) }
    }

    suspend fun setAppEnabled(app: TrackedApp, enabled: Boolean) {
        context.dataStore.edit { p ->
            val cur = p[K.ENABLED_APPS] ?: AppSettings().enabledApps
            p[K.ENABLED_APPS] = if (enabled) cur + app.name else cur - app.name
        }
    }

    suspend fun setLimitAlerts(v: Boolean) {
        context.dataStore.edit { it[K.LIMIT_ALERTS] = v }
    }

    suspend fun setDailySummary(v: Boolean) {
        context.dataStore.edit { it[K.DAILY_SUMMARY] = v }
    }

    suspend fun setSummaryHour(v: Int) {
        context.dataStore.edit { it[K.SUMMARY_HOUR] = v.coerceIn(0, 23) }
    }

    suspend fun setMilestoneEvery(v: Int) {
        context.dataStore.edit { it[K.MILESTONE_EVERY] = v.coerceAtLeast(0) }
    }

    /** Returns true only the first time it is called for [day]; the limit alert fires once a day. */
    suspend fun markLimitNotified(day: String): Boolean {
        var first = false
        context.dataStore.edit { p ->
            if (p[K.LAST_LIMIT_DAY] != day) {
                p[K.LAST_LIMIT_DAY] = day
                first = true
            }
        }
        return first
    }
}
