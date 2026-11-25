package com.reelcounter.app.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ReelDao {
    @Insert
    suspend fun insertView(view: ReelView): Long

    @Insert
    suspend fun insertSession(session: WatchSession): Long

    /** Returns -1 when the video was already seen that day (row exists). */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSeen(seen: SeenReel): Long

    @Query("DELETE FROM seen_reels WHERE day < :today")
    suspend fun pruneSeenBefore(today: String)

    @Query("DELETE FROM seen_reels")
    suspend fun deleteAllSeen()

    // ---- Single day ----
    @Query("SELECT COUNT(*) FROM reel_views WHERE day = :day")
    fun observeCountForDay(day: String): Flow<Int>

    @Query("SELECT COUNT(*) FROM reel_views WHERE day = :day")
    suspend fun countForDay(day: String): Int

    @Query("SELECT app, COUNT(*) AS count FROM reel_views WHERE day = :day GROUP BY app ORDER BY count DESC")
    fun observePerAppForDay(day: String): Flow<List<AppCount>>

    @Query("SELECT hour, COUNT(*) AS count FROM reel_views WHERE day = :day GROUP BY hour ORDER BY hour")
    fun observeHourlyForDay(day: String): Flow<List<HourCount>>

    @Query("SELECT COALESCE(SUM(endTime - startTime), 0) FROM watch_sessions WHERE day = :day")
    fun observeDurationForDay(day: String): Flow<Long>

    @Query("SELECT COALESCE(SUM(endTime - startTime), 0) FROM watch_sessions WHERE day = :day")
    suspend fun durationForDay(day: String): Long

    @Query("SELECT app, SUM(endTime - startTime) AS durationMs FROM watch_sessions WHERE day = :day GROUP BY app ORDER BY durationMs DESC")
    fun observeDurationPerAppForDay(day: String): Flow<List<AppDuration>>

    @Query("SELECT COUNT(*) FROM watch_sessions WHERE day = :day")
    fun observeSessionCountForDay(day: String): Flow<Int>

    @Query("SELECT MIN(timestamp) FROM reel_views WHERE day = :day")
    fun observeFirstViewForDay(day: String): Flow<Long?>

    @Query("SELECT MAX(timestamp) FROM reel_views WHERE day = :day")
    fun observeLastViewForDay(day: String): Flow<Long?>

    @Query("SELECT app, COUNT(*) AS count FROM reel_views WHERE day = :day GROUP BY app ORDER BY count DESC")
    suspend fun perAppForDay(day: String): List<AppCount>

    // ---- Ranges (inclusive; yyyy-MM-dd compares correctly as text) ----
    @Query("SELECT day, COUNT(*) AS count FROM reel_views WHERE day BETWEEN :from AND :to GROUP BY day ORDER BY day")
    fun observeDailyCounts(from: String, to: String): Flow<List<DayCount>>

    @Query("SELECT day, app, COUNT(*) AS count FROM reel_views WHERE day BETWEEN :from AND :to GROUP BY day, app ORDER BY day")
    fun observeDailyPerApp(from: String, to: String): Flow<List<DayAppCount>>

    @Query("SELECT app, COUNT(*) AS count FROM reel_views WHERE day BETWEEN :from AND :to GROUP BY app ORDER BY count DESC")
    fun observePerAppForRange(from: String, to: String): Flow<List<AppCount>>

    @Query("SELECT hour, COUNT(*) AS count FROM reel_views WHERE day BETWEEN :from AND :to GROUP BY hour ORDER BY hour")
    fun observeHourlyForRange(from: String, to: String): Flow<List<HourCount>>

    @Query("SELECT day, SUM(endTime - startTime) AS durationMs FROM watch_sessions WHERE day BETWEEN :from AND :to GROUP BY day ORDER BY day")
    fun observeDailyDurations(from: String, to: String): Flow<List<DayDuration>>

    /** Every day that has at least one view, newest first. */
    @Query("SELECT day, COUNT(*) AS count FROM reel_views GROUP BY day ORDER BY day DESC")
    fun observeAllDays(): Flow<List<DayCount>>

    @Query("SELECT COUNT(*) FROM reel_views")
    fun observeTotalCount(): Flow<Int>

    // ---- Export / maintenance ----
    @Query("SELECT * FROM reel_views ORDER BY timestamp")
    suspend fun getAllViews(): List<ReelView>

    @Query("SELECT * FROM watch_sessions ORDER BY startTime")
    suspend fun getAllSessions(): List<WatchSession>

    @Query("DELETE FROM reel_views")
    suspend fun deleteAllViews()

    @Query("DELETE FROM watch_sessions")
    suspend fun deleteAllSessions()
}
