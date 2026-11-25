package com.reelcounter.app.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/** One reel / short that the user scrolled onto. */
@Entity(tableName = "reel_views", indices = [Index("day"), Index("app")])
data class ReelView(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Epoch millis when the reel came on screen. */
    val timestamp: Long,
    /** Local date, yyyy-MM-dd. */
    val day: String,
    /** Local hour of day, 0..23. */
    val hour: Int,
    /** [TrackedApp.name]. */
    val app: String,
)

/** A continuous stretch of time spent inside a short-form feed. */
@Entity(tableName = "watch_sessions", indices = [Index("day")])
data class WatchSession(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val app: String,
    val startTime: Long,
    val endTime: Long,
    /** Local date of [startTime], yyyy-MM-dd. */
    val day: String,
    val reelCount: Int,
)

/**
 * A video already counted today, identified by a one-way hash of its on-screen text
 * (see ReelFingerprint). Rows from earlier days are pruned.
 */
@Entity(tableName = "seen_reels", primaryKeys = ["day", "app", "fingerprint"])
data class SeenReel(
    val day: String,
    val app: String,
    val fingerprint: String,
)

// Query result rows. Column aliases in ReelDao must match these property names.
data class AppCount(val app: String, val count: Int)
data class HourCount(val hour: Int, val count: Int)
data class DayCount(val day: String, val count: Int)
data class DayAppCount(val day: String, val app: String, val count: Int)
data class DayDuration(val day: String, val durationMs: Long)
data class AppDuration(val app: String, val durationMs: Long)
