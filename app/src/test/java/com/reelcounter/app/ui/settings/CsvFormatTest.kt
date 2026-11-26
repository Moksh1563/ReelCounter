package com.reelcounter.app.ui.settings

import com.reelcounter.app.data.TrackedApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

class CsvFormatTest {

    private val utc: ZoneId = ZoneOffset.UTC

    private fun ms(text: String, zone: ZoneId = utc): Long =
        LocalDateTime.parse(text.replace(' ', 'T')).atZone(zone).toInstant().toEpochMilli()

    private fun parse(vararg rows: String, zone: ZoneId = utc): ParseResult = CsvFormat.parse(sequenceOf(CsvFormat.HEADER, *rows), zone)

    @Test
    fun `round-trips reel and session rows in the exporter's format`() {
        // Arrange: lines exactly as CsvExporter.row() writes them
        val result = parse(
            "reel,Instagram,Reels,2026-11-20,14,2026-11-20 14:05:09,,,1",
            "reel,YouTube,Shorts,2026-11-20,14,2026-11-20 14:06:00,,,1",
            "session,YouTube,Shorts,2026-11-20,13,2026-11-20 13:59:00,2026-11-20 14:10:30,690,4",
        )

        // Assert
        assertEquals(
            listOf(
                ParsedView(TrackedApp.INSTAGRAM, ms("2026-11-20 14:05:09")),
                ParsedView(TrackedApp.YOUTUBE, ms("2026-11-20 14:06:00")),
            ),
            result.views,
        )
        assertEquals(
            listOf(ParsedSession(TrackedApp.YOUTUBE, ms("2026-11-20 13:59:00"), ms("2026-11-20 14:10:30"))),
            result.sessions,
        )
        assertEquals(0, result.badLines)
    }

    @Test
    fun `uses the given zone for local times`() {
        val zone = ZoneId.of("Asia/Kolkata")
        val result = parse("reel,Instagram,Reels,2026-11-20,9,2026-11-20 09:00:00,,,1", zone = zone)
        assertEquals(ms("2026-11-20 09:00:00", zone), result.views.single().timestamp)
        assertEquals(ms("2026-11-20 03:30:00"), result.views.single().timestamp)
    }

    @Test
    fun `quoted fields keep commas and doubled quotes`() {
        assertEquals(listOf("a,b", "say \"hi\"", ""), CsvFormat.splitLine("\"a,b\",\"say \"\"hi\"\"\","))
        val result = parse("\"reel\",\"Instagram\",\"Reels, Watch\",2026-11-20,8,\"2026-11-20 08:00:01\",,,1")
        assertEquals(listOf(ParsedView(TrackedApp.INSTAGRAM, ms("2026-11-20 08:00:01"))), result.views)
    }

    @Test
    fun `rows for apps that are no longer tracked are skipped, the rest still import`() {
        val result = parse(
            "reel,TikTok,For You,2026-11-20,9,2026-11-20 09:00:00,,,1",
            "reel,Facebook,Reels,2026-11-20,9,2026-11-20 09:01:00,,,1",
            "session,Snapchat,Spotlight,2026-11-20,9,2026-11-20 09:02:00,2026-11-20 09:05:00,180,2",
            "reel,Instagram,Reels,2026-11-20,9,2026-11-20 09:03:00,,,1",
        )
        assertEquals(listOf(ParsedView(TrackedApp.INSTAGRAM, ms("2026-11-20 09:03:00"))), result.views)
        assertEquals(emptyList<ParsedSession>(), result.sessions)
        assertEquals(3, result.badLines)
    }

    @Test
    fun `only Instagram and YouTube are tracked`() {
        assertEquals(listOf(TrackedApp.INSTAGRAM, TrackedApp.YOUTUBE), TrackedApp.entries.toList())
    }

    @Test
    fun `malformed quoting is rejected`() {
        assertNull(CsvFormat.splitLine("\"unterminated,x"))
        assertNull(CsvFormat.splitLine("\"closed\"junk,x"))
    }

    @Test
    fun `app column matches display name or enum name ignoring case`() {
        assertEquals(TrackedApp.YOUTUBE, CsvFormat.appOf("youtube"))
        assertEquals(TrackedApp.INSTAGRAM, CsvFormat.appOf("INSTAGRAM"))
        assertNull(CsvFormat.appOf("TikTok"))
        assertEquals(TrackedApp.INSTAGRAM, CsvFormat.appOf(" Instagram "))
        assertNull(CsvFormat.appOf("Vine"))
    }

    @Test
    fun `unknown apps and bad rows are counted, good rows kept`() {
        val result = parse(
            "reel,Vine,Loops,2026-11-20,1,2026-11-20 01:00:00,,,1",
            "reel,Instagram,Reels,2026-11-20,1,2026-11-20 25:00:00,,,1",
            "reel,Instagram,Reels,2026-11-20,1,yesterday,,,1",
            "session,YouTube,Shorts,2026-11-20,1,2026-11-20 01:00:00,not a time,10,0",
            "session,YouTube,Shorts,2026-11-20,1,2026-11-20 01:00:00,2026-11-20 01:00:00,0,0",
            "video,YouTube,Shorts,2026-11-20,1,2026-11-20 01:00:00,,,1",
            "reel,Instagram,Reels",
            "",
            "reel,Instagram,Reels,2026-11-20,2,2026-11-20 02:00:00,,,1",
        )
        assertEquals(7, result.badLines)
        assertEquals(listOf(ParsedView(TrackedApp.INSTAGRAM, ms("2026-11-20 02:00:00"))), result.views)
        assertTrue(result.sessions.isEmpty())
    }

    @Test
    fun `repeated identical reel rows are all kept`() {
        val line = "reel,Instagram,Reels,2026-11-20,2,2026-11-20 02:00:00,,,1"
        assertEquals(2, parse(line, line).views.size)
    }

    @Test
    fun `header with BOM and CRLF line endings is accepted`() {
        val result = CsvFormat.parse(
            sequenceOf("\uFEFF" + CsvFormat.HEADER + "\r", "reel,YouTube,Shorts,2026-11-20,2,2026-11-20 02:00:00,,,1\r"),
            utc,
        )
        assertEquals(1, result.views.size)
        assertEquals(0, result.badLines)
    }

    @Test
    fun `file without the expected header is rejected`() {
        assertThrowsIllegalArgument { CsvFormat.parse(sequenceOf("date,count", "2026-11-20,5"), utc) }
        assertThrowsIllegalArgument { CsvFormat.parse(emptySequence(), utc) }
        assertThrowsIllegalArgument { CsvFormat.parse(sequenceOf("", "  "), utc) }
    }

    private fun assertThrowsIllegalArgument(block: () -> Unit) {
        try {
            block()
            fail("Expected IllegalArgumentException")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message.orEmpty().contains("Reel Counter export"))
        }
    }

    @Test
    fun `offset time in the second fall-back occurrence round-trips exactly`() {
        // Arrange: 01:30 EST, the second 01:30 of the night
        val zone = ZoneId.of("America/New_York")
        val instant = Instant.parse("2026-11-01T06:30:00Z")
        val cell = instant.atZone(zone).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ssXXX"))

        // Act
        val result = parse("reel,Instagram,Reels,2026-11-01,1,$cell,,,1", zone = zone)

        // Assert
        assertEquals("2026-11-01 01:30:00-05:00", cell)
        assertEquals(instant.toEpochMilli(), result.views.single().timestamp)
    }

    @Test
    fun `legacy time without offset in the fall-back hour resolves to the earlier offset`() {
        // Arrange
        val zone = ZoneId.of("America/New_York")

        // Act
        val result = parse("reel,Instagram,Reels,2026-11-01,1,2026-11-01 01:30:00,,,1", zone = zone)

        // Assert
        assertEquals(Instant.parse("2026-11-01T05:30:00Z").toEpochMilli(), result.views.single().timestamp)
    }

    @Test
    fun `utc offset written as Z parses`() {
        // Act
        val result = parse("reel,Instagram,Reels,2026-11-20,14,2026-11-20 14:05:09Z,,,1")

        // Assert
        assertEquals(ms("2026-11-20 14:05:09"), result.views.single().timestamp)
    }
}
