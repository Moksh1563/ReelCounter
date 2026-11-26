package com.reelcounter.app.ui.settings

import com.reelcounter.app.data.TrackedApp
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

/** One reel view read back from an export. [timestamp] is epoch millis (second precision). */
data class ParsedView(val app: TrackedApp, val timestamp: Long)

/** One watch session read back from an export. Times are epoch millis (second precision). */
data class ParsedSession(val app: TrackedApp, val start: Long, val end: Long)

/** Everything [CsvFormat.parse] understood, plus how many data lines it had to skip. */
data class ParseResult(
    val views: List<ParsedView>,
    val sessions: List<ParsedSession>,
    val badLines: Int,
)

/**
 * Pure parser for the CSV written by [CsvExporter] (no Android dependencies, unit tested).
 *
 * Columns: type,app,feed,day,hour,start,end,duration_seconds,reel_count. Only type, app,
 * start and end are read back; day/hour are re-derived from the timestamp on insert, and
 * duration/reel_count are derived values. Times are "yyyy-MM-dd HH:mm:ssXXX" (local time
 * with its UTC offset, e.g. "2026-11-01 01:30:00-05:00") and parse to the exact instant.
 * Legacy files without an offset ("yyyy-MM-dd HH:mm:ss") are read as local time in the zone
 * passed to [parse]; for those, a time in a DST fall-back overlap hour resolves to the earlier
 * offset, so rows recorded in the second occurrence shift one hour early (and a re-import
 * will not dedupe against them), as will every row if the zone differs from the exporter's.
 */
object CsvFormat {
    /** The exact header line [CsvExporter] writes. */
    const val HEADER = "type,app,feed,day,hour,start,end,duration_seconds,reel_count"

    /** Sessions shorter than this are dropped by ReelRepository.recordSession, so they count as bad. */
    const val MIN_SESSION_MS = 1_000L

    private const val TYPE_REEL = "reel"
    private const val TYPE_SESSION = "session"
    private const val COLUMNS = 9
    private const val COL_TYPE = 0
    private const val COL_APP = 1
    private const val COL_START = 5
    private const val COL_END = 6
    private const val BOM = '\uFEFF'

    private val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    private val TIME_OFFSET: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ssXXX")

    /**
     * Parses an export. The first non-blank line must be [HEADER]; blank lines are ignored.
     * Rows with an unknown type, unknown app, wrong column count, malformed quoting or
     * unparseable times are counted in [ParseResult.badLines] and skipped.
     *
     * @throws IllegalArgumentException if the file is empty or does not start with [HEADER].
     */
    fun parse(lines: Sequence<String>, zone: ZoneId): ParseResult {
        val views = mutableListOf<ParsedView>()
        val sessions = mutableListOf<ParsedSession>()
        var bad = 0
        var headerSeen = false
        for (raw in lines) {
            if (raw.isBlank()) continue
            if (!headerSeen) {
                require(raw.trimStart(BOM).trim() == HEADER) {
                    "Not a Reel Counter export: expected header \"$HEADER\""
                }
                headerSeen = true
                continue
            }
            when (val row = parseRow(raw.trimEnd('\r'), zone)) {
                is ParsedView -> views += row
                is ParsedSession -> sessions += row
                else -> bad++
            }
        }
        require(headerSeen) { "Not a Reel Counter export: the file is empty" }
        return ParseResult(views.toList(), sessions.toList(), bad)
    }

    /** Returns a [ParsedView], a [ParsedSession], or null for a bad row. */
    private fun parseRow(line: String, zone: ZoneId): Any? {
        val cells = splitLine(line) ?: return null
        if (cells.size != COLUMNS) return null
        val app = appOf(cells[COL_APP]) ?: return null
        val start = timeOf(cells[COL_START], zone) ?: return null
        return when (cells[COL_TYPE].trim().lowercase()) {
            TYPE_REEL -> ParsedView(app, start)
            TYPE_SESSION -> {
                val end = timeOf(cells[COL_END], zone) ?: return null
                if (end - start < MIN_SESSION_MS) null else ParsedSession(app, start, end)
            }
            else -> null
        }
    }

    /** Maps the app column back by [TrackedApp.displayName] or [TrackedApp.name], ignoring case. */
    internal fun appOf(cell: String): TrackedApp? {
        val key = cell.trim()
        return TrackedApp.entries.firstOrNull {
            it.displayName.equals(key, ignoreCase = true) || it.name.equals(key, ignoreCase = true)
        }
    }

    private fun timeOf(cell: String, zone: ZoneId): Long? {
        val t = cell.trim()
        return try {
            OffsetDateTime.parse(t, TIME_OFFSET).toInstant().toEpochMilli()
        } catch (e: DateTimeParseException) {
            try {
                LocalDateTime.parse(t, TIME).atZone(zone).toInstant().toEpochMilli()
            } catch (e2: DateTimeParseException) {
                null
            }
        }
    }

    /**
     * Splits one CSV line, the exact inverse of CsvExporter.escape: a field wrapped in quotes
     * may contain commas and doubled quotes (""). Returns null on malformed quoting
     * (unterminated quote, or text between a closing quote and the next comma).
     */
    internal fun splitLine(line: String): List<String>? {
        val cells = mutableListOf<String>()
        val cell = StringBuilder()
        var i = 0
        var quoted = false
        var afterClosingQuote = false
        while (i < line.length) {
            val c = line[i]
            when {
                quoted && c == '"' && i + 1 < line.length && line[i + 1] == '"' -> {
                    cell.append('"')
                    i++
                }
                quoted && c == '"' -> {
                    quoted = false
                    afterClosingQuote = true
                }
                quoted -> cell.append(c)
                c == ',' -> {
                    cells += cell.toString()
                    cell.setLength(0)
                    afterClosingQuote = false
                }
                afterClosingQuote -> return null
                c == '"' && cell.isEmpty() -> quoted = true
                else -> cell.append(c)
            }
            i++
        }
        if (quoted) return null
        cells += cell.toString()
        return cells.toList()
    }
}
