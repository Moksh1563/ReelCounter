package com.reelcounter.app.ui

import androidx.compose.ui.graphics.Color
import com.reelcounter.app.data.Days
import com.reelcounter.app.data.TrackedApp
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** "1h 05m", "12m", "45s", "0m". */
fun formatDuration(ms: Long): String {
    if (ms <= 0L) return "0m"
    val totalSec = ms / 1000L
    val h = totalSec / 3600L
    val m = (totalSec % 3600L) / 60L
    val s = totalSec % 60L
    return when {
        h > 0L -> "${h}h " + String.format(Locale.US, "%02d", m) + "m"
        m > 0L -> "${m}m"
        s > 0L -> "${s}s"
        else -> "0m"
    }
}

/** "Today", "Yesterday", otherwise e.g. "Mon, 24 Nov". */
fun formatDayLabel(dayKey: String): String {
    val date = parseOrNull(dayKey) ?: return dayKey
    val today = LocalDate.now(Days.zone())
    return when (date) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        else -> date.format(DateTimeFormatter.ofPattern("EEE, d MMM", Locale.getDefault()))
    }
}

/** Short weekday, e.g. "Mon". */
fun formatShortDay(dayKey: String): String {
    val date = parseOrNull(dayKey) ?: return dayKey
    return date.format(DateTimeFormatter.ofPattern("EEE", Locale.getDefault()))
}

/** Long date, e.g. "Monday, 24 November". */
fun formatLongDate(dayKey: String): String {
    val date = parseOrNull(dayKey) ?: return dayKey
    return date.format(DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale.getDefault()))
}

/** Localized short time, e.g. "9:41 PM". */
fun formatTime(epochMs: Long): String =
    Instant.ofEpochMilli(epochMs).atZone(Days.zone()).toLocalTime()
        .format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT))

/** Hour of day, e.g. "9 PM". */
fun formatHour(hour: Int): String =
    LocalTime.of(hour.coerceIn(0, 23), 0).format(DateTimeFormatter.ofPattern("h a", Locale.getDefault()))

fun TrackedApp.uiColor(): Color = Color(color)

private fun parseOrNull(dayKey: String): LocalDate? =
    try { Days.parse(dayKey) } catch (e: Exception) { null }
