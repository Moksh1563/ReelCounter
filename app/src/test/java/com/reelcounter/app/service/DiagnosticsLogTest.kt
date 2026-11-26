package com.reelcounter.app.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset

class DiagnosticsLogTest {
    private val utc = ZoneOffset.UTC
    private val t0 = LocalDateTime.of(2026, 11, 26, 10, 15, 30, 123_000_000).toInstant(utc).toEpochMilli()

    @Test
    fun appendBounded_keepsEverythingBelowCapacity() {
        val result = DiagnosticsFormat.appendBounded(listOf(1, 2), 3, max = 5)
        assertEquals(listOf(1, 2, 3), result)
    }

    @Test
    fun appendBounded_dropsOldestAtCapacity() {
        var list = emptyList<Int>()
        for (i in 1..7) list = DiagnosticsFormat.appendBounded(list, i, max = 5)
        assertEquals(listOf(3, 4, 5, 6, 7), list)
    }

    @Test
    fun appendBounded_doesNotMutateInput() {
        val original = listOf(1, 2, 3)
        DiagnosticsFormat.appendBounded(original, 4, max = 3)
        assertEquals(listOf(1, 2, 3), original)
    }

    @Test
    fun appendBounded_capacityOneKeepsNewest() {
        assertEquals(listOf(9), DiagnosticsFormat.appendBounded(listOf(1, 2), 9, max = 1))
    }

    @Test
    fun formatLine_hasTimestampCategoryAndMessage() {
        val line = DiagnosticsFormat.formatLine(DiagnosticsLog.Entry(t0, "FEED", "INSTAGRAM FEED"), utc)
        assertEquals("2026-11-26 10:15:30.123 [FEED] INSTAGRAM FEED", line)
    }

    @Test
    fun formatLine_indentsContinuationLines() {
        val line = DiagnosticsFormat.formatLine(DiagnosticsLog.Entry(t0, "TREE", "a\r\nb\nc"), utc)
        assertEquals("2026-11-26 10:15:30.123 [TREE] a\n    b\n    c", line)
    }

    @Test
    fun shortTime_isTimeOfDayWithMillis() {
        assertEquals("10:15:30.123", DiagnosticsFormat.shortTime(t0, utc))
    }

    @Test
    fun newestHalf_startsAtLineBoundary() {
        val text = "line1\nline2\nline3\nline4\n"
        val half = DiagnosticsFormat.newestHalf(text)
        // Midpoint (12) falls inside "line3", so the cut is at the next line boundary.
        assertEquals("line4\n", half)
        assertTrue(half.length <= text.length / 2 + 1)
    }

    @Test
    fun newestHalf_singleLineBecomesEmpty() {
        assertEquals("", DiagnosticsFormat.newestHalf("no newline here"))
    }

    @Test
    fun nodeLine_dumpsStructureOnly() {
        val line = DiagnosticsFormat.nodeLine(
            depth = 2,
            className = "androidx.viewpager.widget.ViewPager",
            viewId = "com.instagram.android:id/clips_viewer_view_pager",
            left = 0,
            top = 100,
            right = 1080,
            bottom = 2300,
            scrollable = true,
            visible = true,
            selected = false,
            childCount = 3,
        )
        assertEquals("    ViewPager #clips_viewer_view_pager [0,100][1080,2300] scroll vis c=3", line)
    }

    @Test
    fun nodeLine_handlesMissingClassAndId() {
        val line = DiagnosticsFormat.nodeLine(0, null, null, 0, 0, 10, 10, false, false, true, 0)
        assertEquals("? [0,0][10,10] sel c=0", line)
    }

    @Test
    fun throttle_allowsOncePerIntervalPerKey() {
        val throttle = TreeDumpThrottle(10_000L)
        assertTrue(throttle.tryAcquire("INSTAGRAM", 1_000L))
        assertFalse(throttle.tryAcquire("INSTAGRAM", 5_000L))
        assertTrue(throttle.tryAcquire("YOUTUBE", 5_000L))
        assertTrue(throttle.tryAcquire("INSTAGRAM", 11_000L))
    }

    @Test
    fun throttle_resetAllowsImmediately() {
        val throttle = TreeDumpThrottle(10_000L)
        assertTrue(throttle.tryAcquire("YOUTUBE", 0L))
        throttle.reset()
        assertTrue(throttle.tryAcquire("YOUTUBE", 1L))
    }
}
