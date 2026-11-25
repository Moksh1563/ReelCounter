package com.reelcounter.app.data

import android.content.Context
import androidx.room.withTransaction
import com.reelcounter.app.service.LandingPolicy
import kotlinx.coroutines.flow.Flow

/** Single entry point for reading and writing reel data. Obtain via [ReelRepository.get]. */
class ReelRepository private constructor(context: Context) {
    private val db = AppDatabase.get(context)
    val dao: ReelDao = db.reelDao()
    val settings = SettingsRepository(context.applicationContext)

    suspend fun recordReel(app: TrackedApp, timestamp: Long = System.currentTimeMillis()): Long =
        dao.insertView(
            ReelView(
                timestamp = timestamp,
                day = Days.keyOf(timestamp),
                hour = Days.hourOf(timestamp),
                app = app.name,
            )
        )

    /**
     * Records the reels for one landing and returns how many were recorded (see LandingPolicy).
     * A fingerprint is marked seen even on a [revisit], so a later visit is recognised too.
     * Seen-check and insert happen in one transaction, so two landings can't both count it.
     */
    suspend fun recordLanding(
        app: TrackedApp,
        timestamp: Long,
        fingerprint: String?,
        fallbackNewReels: Int,
        skipped: Int,
        revisit: Boolean,
    ): Int = db.withTransaction {
        val day = Days.keyOf(timestamp)
        val alreadySeen = fingerprint != null &&
            dao.insertSeen(SeenReel(day = day, app = app.name, fingerprint = fingerprint)) == -1L
        val n = LandingPolicy.reelsToRecord(fingerprint, alreadySeen, fallbackNewReels, revisit, skipped)
        repeat(n) { recordReel(app, timestamp) }
        n
    }

    /** Deletes fingerprints from days before [today]; they only dedupe within a day. */
    suspend fun pruneSeen(today: String) = dao.pruneSeenBefore(today)

    /**
     * Stores a watch session. Sessions that cross midnight are split so each
     * day's watch time adds up correctly. Sessions shorter than 1s are dropped.
     * All rows of one session are written in a single transaction.
     */
    suspend fun recordSession(app: TrackedApp, start: Long, end: Long, reelCount: Int) {
        if (end - start < 1_000) return
        db.withTransaction {
            var s = start
            var first = true
            while (s < end) {
                val e = minOf(end, Days.startOfNextDay(s))
                dao.insertSession(
                    WatchSession(
                        app = app.name,
                        startTime = s,
                        endTime = e,
                        day = Days.keyOf(s),
                        reelCount = if (first) reelCount else 0,
                    )
                )
                first = false
                s = e
            }
        }
    }

    fun countForDay(day: String): Flow<Int> = dao.observeCountForDay(day)
    fun perAppForDay(day: String): Flow<List<AppCount>> = dao.observePerAppForDay(day)
    fun hourlyForDay(day: String): Flow<List<HourCount>> = dao.observeHourlyForDay(day)
    fun durationForDay(day: String): Flow<Long> = dao.observeDurationForDay(day)
    fun durationPerAppForDay(day: String): Flow<List<AppDuration>> = dao.observeDurationPerAppForDay(day)
    fun sessionCountForDay(day: String): Flow<Int> = dao.observeSessionCountForDay(day)
    fun firstViewForDay(day: String): Flow<Long?> = dao.observeFirstViewForDay(day)
    fun lastViewForDay(day: String): Flow<Long?> = dao.observeLastViewForDay(day)
    fun dailyCounts(from: String, to: String): Flow<List<DayCount>> = dao.observeDailyCounts(from, to)
    fun dailyPerApp(from: String, to: String): Flow<List<DayAppCount>> = dao.observeDailyPerApp(from, to)
    fun perAppForRange(from: String, to: String): Flow<List<AppCount>> = dao.observePerAppForRange(from, to)
    fun hourlyForRange(from: String, to: String): Flow<List<HourCount>> = dao.observeHourlyForRange(from, to)
    fun dailyDurations(from: String, to: String): Flow<List<DayDuration>> = dao.observeDailyDurations(from, to)
    fun allDays(): Flow<List<DayCount>> = dao.observeAllDays()
    fun totalCount(): Flow<Int> = dao.observeTotalCount()

    suspend fun clearAll() {
        db.withTransaction {
            dao.deleteAllViews()
            dao.deleteAllSessions()
            dao.deleteAllSeen()
        }
    }

    companion object {
        @Volatile private var instance: ReelRepository? = null

        fun get(context: Context): ReelRepository =
            instance ?: synchronized(this) {
                instance ?: ReelRepository(context.applicationContext).also { instance = it }
            }
    }
}
