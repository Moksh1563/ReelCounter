package com.reelcounter.app.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Day-key helpers. All day keys are local dates formatted yyyy-MM-dd. */
object Days {
    private val KEY: DateTimeFormatter = DateTimeFormatter.ISO_LOCAL_DATE

    fun zone(): ZoneId = ZoneId.systemDefault()

    fun keyOf(epochMs: Long): String =
        Instant.ofEpochMilli(epochMs).atZone(zone()).toLocalDate().format(KEY)

    fun hourOf(epochMs: Long): Int = Instant.ofEpochMilli(epochMs).atZone(zone()).hour

    fun keyOf(date: LocalDate): String = date.format(KEY)

    fun parse(key: String): LocalDate = LocalDate.parse(key, KEY)

    fun today(): String = keyOf(LocalDate.now(zone()))

    /** Inclusive key range covering the last [n] days ending today. */
    fun lastNDays(n: Int): Pair<String, String> {
        val end = LocalDate.now(zone())
        return keyOf(end.minusDays((n - 1).toLong())) to keyOf(end)
    }

    /** Every key from [from] to [to] inclusive, oldest first. */
    fun range(from: String, to: String): List<String> {
        val out = mutableListOf<String>()
        var d = parse(from)
        val end = parse(to)
        while (!d.isAfter(end)) {
            out += keyOf(d)
            d = d.plusDays(1)
        }
        return out
    }

    /** Epoch millis at the start of the local day after [epochMs]. */
    fun startOfNextDay(epochMs: Long): Long =
        Instant.ofEpochMilli(epochMs).atZone(zone()).toLocalDate().plusDays(1)
            .atStartOfDay(zone()).toInstant().toEpochMilli()
}
