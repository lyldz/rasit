package com.lyldz.rasit

import com.lyldz.rasit.util.TimeFormat
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

class TimeFormatTest {

    private fun epochSeconds(isoInstant: String): Long = Instant.parse(isoInstant).epochSecond

    private fun epochMillis(isoInstant: String): Long = Instant.parse(isoInstant).toEpochMilli()

    @Test
    fun formatRadarClock_formatsInRequestedTimeZone() {
        val epoch = epochSeconds("2026-12-29T22:30:45Z")

        assertEquals("22:30", TimeFormat.formatRadarClock(epoch, ZoneId.of("UTC")))
        assertEquals("01:30", TimeFormat.formatRadarClock(epoch, ZoneId.of("Europe/Istanbul")))
        assertEquals("17:30", TimeFormat.formatRadarClock(epoch, ZoneId.of("America/New_York")))
        assertEquals("04:15", TimeFormat.formatRadarClock(epoch, ZoneId.of("Asia/Kathmandu")))
    }

    @Test
    fun formatRadarClock_respectsDaylightSavingTransitions() {
        val newYork = ZoneId.of("America/New_York")
        // 2026-03-08 02:00 EST → 03:00 EDT
        assertEquals("01:59", TimeFormat.formatRadarClock(epochSeconds("2026-03-08T06:59:59Z"), newYork))
        assertEquals("03:00", TimeFormat.formatRadarClock(epochSeconds("2026-03-08T07:00:00Z"), newYork))
        // 2026-11-01 02:00 EDT → 01:00 EST
        assertEquals("01:30", TimeFormat.formatRadarClock(epochSeconds("2026-11-01T05:30:00Z"), newYork))
        assertEquals("01:30", TimeFormat.formatRadarClock(epochSeconds("2026-11-01T06:30:00Z"), newYork))

        val istanbul = ZoneId.of("Europe/Istanbul")
        assertEquals("01:30", TimeFormat.formatRadarClock(epochSeconds("2026-07-01T22:30:00Z"), istanbul))
        assertEquals("18:30", TimeFormat.formatRadarClock(epochSeconds("2026-07-01T22:30:00Z"), newYork))
    }

    @Test
    fun formatRadarDateTime_formatsDayMonthAndClockAcrossZoneAndCalendarBoundaries() {
        val newYearEve = epochSeconds("2026-12-31T22:30:00Z")
        assertEquals("31 Ara 22:30", TimeFormat.formatRadarDateTime(newYearEve, ZoneId.of("UTC")))
        assertEquals("1 Oca 01:30", TimeFormat.formatRadarDateTime(newYearEve, ZoneId.of("Europe/Istanbul")))
        assertEquals("31 Ara 17:30", TimeFormat.formatRadarDateTime(newYearEve, ZoneId.of("America/New_York")))

        assertEquals(
            "29 Şub 12:00",
            TimeFormat.formatRadarDateTime(epochSeconds("2024-02-29T12:00:00Z"), ZoneId.of("UTC"))
        )
        assertEquals(
            "31 Ara 23:59",
            TimeFormat.formatRadarDateTime(-1L, ZoneId.of("UTC"))
        )
        assertEquals(
            "1 Oca 00:00",
            TimeFormat.formatRadarDateTime(0L, ZoneId.of("UTC"))
        )
        assertEquals(
            "1 Oca 02:00",
            TimeFormat.formatRadarDateTime(0L, ZoneId.of("Europe/Istanbul"))
        )
    }

    @Test
    fun weekdayName_coversAllWeekdaysAndInvalidDates() {
        assertEquals("Pazartesi", TimeFormat.weekdayName("2026-12-28"))
        assertEquals("Salı", TimeFormat.weekdayName("2026-12-29"))
        assertEquals("Çarşamba", TimeFormat.weekdayName("2026-12-30"))
        assertEquals("Perşembe", TimeFormat.weekdayName("2026-12-31"))
        assertEquals("Cuma", TimeFormat.weekdayName("2027-01-01"))
        assertEquals("Cumartesi", TimeFormat.weekdayName("2027-01-02"))
        assertEquals("Pazar", TimeFormat.weekdayName("2027-01-03"))
        assertEquals("Perşembe", TimeFormat.weekdayName("2024-02-29"))

        assertEquals("—", TimeFormat.weekdayName(null))
        assertEquals("—", TimeFormat.weekdayName(""))
        assertEquals("—", TimeFormat.weekdayName("bozuk"))
        assertEquals("—", TimeFormat.weekdayName("2026-02-30"))
        assertEquals("—", TimeFormat.weekdayName("2026-12-29T08:30"))
        assertEquals("—", TimeFormat.weekdayName("2026-12-29 "))
    }

    @Test
    fun dayOfMonth_formatsSingleAndDoubleDigitsAndRejectsInvalidDates() {
        assertEquals("1", TimeFormat.dayOfMonth("2027-01-01"))
        assertEquals("9", TimeFormat.dayOfMonth("2026-12-09"))
        assertEquals("29", TimeFormat.dayOfMonth("2026-12-29"))
        assertEquals("31", TimeFormat.dayOfMonth("2026-12-31"))
        assertEquals("29", TimeFormat.dayOfMonth("2024-02-29"))

        assertEquals("", TimeFormat.dayOfMonth(null))
        assertEquals("", TimeFormat.dayOfMonth(""))
        assertEquals("", TimeFormat.dayOfMonth("bozuk"))
        assertEquals("", TimeFormat.dayOfMonth("2026-02-30"))
        assertEquals("", TimeFormat.dayOfMonth("2025-01-00"))
        assertEquals("", TimeFormat.dayOfMonth("2026-12-29T08:30"))
        assertEquals("", TimeFormat.dayOfMonth("2026-12-29 "))
    }

    @Test
    fun formatClock_validatesMinimumLengthAndAcceptsSeconds() {
        assertEquals("—", TimeFormat.formatClock(""))
        assertEquals("—", TimeFormat.formatClock("2026-12-29T08:2"))
        assertEquals("08:28", TimeFormat.formatClock("2026-12-29T08:28"))
        assertEquals("08:28", TimeFormat.formatClock("2026-12-29T08:28:59"))
        assertEquals("23:59", TimeFormat.formatClock("2026-12-29T23:59:59.999"))
    }

    @Test
    fun formatShortDate_coversAllMonthsLeapDayAndInvalidInputs() {
        val expectedMonths = listOf(
            "Oca", "Şub", "Mar", "Nis", "May", "Haz",
            "Tem", "Ağu", "Eyl", "Eki", "Kas", "Ara"
        )
        expectedMonths.forEachIndexed { index, month ->
            val monthNumber = (index + 1).toString().padStart(2, '0')
            assertEquals("15 $month", TimeFormat.formatShortDate("2026-$monthNumber-15"))
        }

        assertEquals("29 Şub", TimeFormat.formatShortDate("2024-02-29"))
        assertEquals("—", TimeFormat.formatShortDate(null))
        assertEquals("—", TimeFormat.formatShortDate(""))
        assertEquals("—", TimeFormat.formatShortDate("2026-12-2"))
        assertEquals("—", TimeFormat.formatShortDate("2026-12-29T08:00"))
    }

    @Test
    fun dayLabel_usesBugunAndYarinWithoutParsingAndFallsBackForOtherInvalidRows() {
        assertEquals("Bugün", TimeFormat.dayLabel(0, null))
        assertEquals("Bugün", TimeFormat.dayLabel(0, "bozuk"))
        assertEquals("Yarın", TimeFormat.dayLabel(1, null))
        assertEquals("Yarın", TimeFormat.dayLabel(1, "bozuk"))
        assertEquals("—", TimeFormat.dayLabel(2, null))
        assertEquals("—", TimeFormat.dayLabel(2, "2026-02-30"))
        assertEquals("Pazar", TimeFormat.dayLabel(7, "2027-01-03"))
    }

    @Test
    fun formatLocalClock_handlesOffsetBoundariesAndDayRollover() {
        val utcMidnight = epochMillis("2026-12-29T00:00:00Z")
        assertEquals("18:00", TimeFormat.formatLocalClock(utcMidnight, ZoneOffset.MAX.totalSeconds))
        assertEquals("06:00", TimeFormat.formatLocalClock(utcMidnight, ZoneOffset.MIN.totalSeconds))
        // Sınır dışı ofsetler ±18:00'a kırpılır.
        assertEquals("18:00", TimeFormat.formatLocalClock(utcMidnight, 64_801))
        assertEquals("06:00", TimeFormat.formatLocalClock(utcMidnight, -64_801))
        assertEquals("00:00", TimeFormat.formatLocalClock(utcMidnight, 0))

        assertEquals(
            "01:30",
            TimeFormat.formatLocalClock(epochMillis("2026-12-31T22:30:00Z"), 10800)
        )
        assertEquals(
            "23:59",
            TimeFormat.formatLocalClock(epochMillis("2026-12-29T23:59:59Z"), 0)
        )
    }
}
