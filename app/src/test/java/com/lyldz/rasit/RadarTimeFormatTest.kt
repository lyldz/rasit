package com.lyldz.rasit

import com.lyldz.rasit.util.TimeFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RadarTimeFormatTest {

    private val nowMs = 1_800_000_000_000L
    private val nowSec = nowMs / 1_000L

    private fun at(offsetSeconds: Long): String =
        TimeFormat.formatRadarRelative(nowSec + offsetSeconds, nowMs)

    @Test
    fun relativeLabel_returnsSimdiWithinOneMinute() {
        assertEquals("Şimdi", at(0))
        assertEquals("Şimdi", at(-1))
        assertEquals("Şimdi", at(1))
        assertEquals("Şimdi", at(-30))
        assertEquals("Şimdi", at(30))
        assertEquals("Şimdi", at(-59))
        assertEquals("Şimdi", at(59))
    }

    @Test
    fun relativeLabel_formatsPastAndFutureMinutesHoursDays() {
        assertEquals("-1 dk", at(-60))
        assertEquals("-40 dk", at(-40 * 60))
        assertEquals("-59 dk", at(-59 * 60))
        assertEquals("-1 sa", at(-60 * 60))
        assertEquals("-2 sa", at(-2 * 60 * 60))
        assertEquals("-1 gün", at(-24 * 60 * 60))
        assertEquals("-2 gün", at(-2 * 24 * 60 * 60))

        assertEquals("+1 dk", at(60))
        assertEquals("+5 dk", at(5 * 60))
        assertEquals("+1 sa", at(60 * 60))
        assertEquals("+2 gün", at(2 * 24 * 60 * 60))
    }

    @Test
    fun relativeLabel_updatesCorrectlyAsFramesAdvance() {
        val frameTimes = listOf(nowSec - 120, nowSec - 60, nowSec)
        val labels = frameTimes.map { TimeFormat.formatRadarRelative(it, nowMs) }
        assertEquals(listOf("-2 dk", "-1 dk", "Şimdi"), labels)
        assertTrue(labels.all { it != "—" })
    }

    @Test
    fun relativeLabel_handlesFractionalMinuteBoundarySafely() {
        // Cihaz saati milisaniye içeriyorken kare tam dakika sınırında olabilir.
        val halfSecondAhead = TimeFormat.formatRadarRelative(nowSec + 1, nowMs + 500)
        assertEquals("Şimdi", halfSecondAhead)
        val sixtySecondsAhead = TimeFormat.formatRadarRelative(nowSec + 61, nowMs + 500)
        assertEquals("+1 dk", sixtySecondsAhead)
        val fortyMinutesAgoWithMillis = TimeFormat.formatRadarRelative(nowSec - 40 * 60, nowMs + 250)
        assertEquals("-40 dk", fortyMinutesAgoWithMillis)
    }

    @Test
    fun relativeLabel_handlesInvalidAndExtremeEpochValues() {
        assertEquals("—", TimeFormat.formatRadarRelative(0L, nowMs))
        assertEquals("—", TimeFormat.formatRadarRelative(-1L, nowMs))
        assertEquals("—", TimeFormat.formatRadarRelative(Long.MIN_VALUE, nowMs))
        assertEquals("—", TimeFormat.formatRadarRelative(Long.MAX_VALUE, nowMs))
        assertEquals("—", TimeFormat.formatRadarRelative(nowSec, 0L))
        assertEquals("—", TimeFormat.formatRadarRelative(nowSec, -1L))
    }

    @Test
    fun absoluteRadarDateTime_stillFormatsClockForFrame() {
        val absolute = TimeFormat.formatRadarDateTime(nowSec)
        assertNotEquals("—", absolute)
        assertTrue(absolute.contains(":"))
        assertEquals("—", TimeFormat.formatRadarDateTime(Long.MAX_VALUE))
    }
}
