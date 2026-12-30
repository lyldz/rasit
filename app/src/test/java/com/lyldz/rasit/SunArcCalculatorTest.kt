package com.lyldz.rasit

import com.lyldz.rasit.data.model.CurrentWeather
import com.lyldz.rasit.data.model.DailyPoint
import com.lyldz.rasit.data.model.Forecast
import com.lyldz.rasit.util.SunArcCalculator
import com.lyldz.rasit.util.SunPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset

class SunArcCalculatorTest {

    private fun day(
        date: String,
        sunrise: String? = "${date}T08:00",
        sunset: String? = "${date}T17:30"
    ) = DailyPoint(
        date = date,
        weatherCode = 3,
        tempMaxC = 12.0,
        tempMinC = 4.0,
        precipitationSumMm = 0.0,
        precipitationProbabilityMax = 0,
        sunrise = sunrise,
        sunset = sunset,
        uvIndexMax = 1.0,
        windMaxKmh = 10.0,
        windGustsMaxKmh = 15.0
    )

    private fun epochMillis(local: LocalDateTime, offsetSeconds: Int): Long =
        local.toEpochSecond(ZoneOffset.ofTotalSeconds(offsetSeconds)) * 1000L

    private fun forecast(
        offsetSeconds: Int = 10800,
        days: List<DailyPoint>
    ) = Forecast(
        timezone = "Europe/Istanbul",
        utcOffsetSeconds = offsetSeconds,
        fetchedAt = 1_800_000_000_000L,
        latitude = 41.0,
        longitude = 29.0,
        current = CurrentWeather(
            time = "2026-12-29T08:30",
            temperatureC = 10.0,
            apparentTemperatureC = 9.0,
            humidityPercent = 60,
            precipitationMm = 0.0,
            weatherCode = 3,
            cloudCoverPercent = 40,
            pressureHpa = 1015.0,
            windSpeedKmh = 5.0,
            windGustsKmh = 10.0,
            windDirectionDeg = 180,
            isDay = true,
            dewPointC = 5.0
        ),
        hourly = emptyList(),
        daily = days
    )

    private val twoDays = listOf(
        day("2026-12-29", sunrise = "2026-12-29T08:00", sunset = "2026-12-29T17:30"),
        day("2026-12-30", sunrise = "2026-12-30T08:10", sunset = "2026-12-30T17:31")
    )

    @Test
    fun beforeSunrise_showsDaylightAndRemainingToSunrise() {
        val offset = 10800
        val now = LocalDateTime.of(2026, 12, 29, 6, 15)
        val state = SunArcCalculator.compute(
            epochMillis(now, offset),
            offset,
            listOf(day("2026-12-29"))
        )
        assertNotNull(state)
        state!!
        assertEquals(SunPhase.BEFORE_SUNRISE, state.phase)
        assertFalse(state.isDay)
        assertEquals("08:00", state.sunriseClock)
        assertEquals("17:30", state.sunsetClock)
        assertEquals(570L, state.daylightMinutes)
        assertEquals(105L, state.remainingMinutes)
        assertEquals(0f, state.progress, 0f)
    }

    @Test
    fun midday_showsProgressAndRemainingToSunset() {
        val offset = 10800
        val now = LocalDateTime.of(2026, 12, 29, 12, 30)
        val state = SunArcCalculator.compute(
            epochMillis(now, offset),
            offset,
            listOf(day("2026-12-29"))
        )!!
        assertEquals(SunPhase.DAY, state.phase)
        assertTrue(state.isDay)
        assertEquals(570L, state.daylightMinutes)
        assertEquals(300L, state.remainingMinutes)
        assertEquals(270f / 570f, state.progress, 0.0005f)
        assertTrue(state.progress in 0f..1f)
    }

    @Test
    fun sunlightBoundaries_atSunriseAndSunsetNeverNegative() {
        val offset = 10800
        val sunriseState = SunArcCalculator.compute(
            epochMillis(LocalDateTime.of(2026, 12, 29, 8, 0), offset),
            offset,
            twoDays
        )!!
        assertEquals(SunPhase.DAY, sunriseState.phase)
        assertEquals(0f, sunriseState.progress, 0f)
        assertEquals(570L, sunriseState.remainingMinutes)

        val sunsetState = SunArcCalculator.compute(
            epochMillis(LocalDateTime.of(2026, 12, 29, 17, 30), offset),
            offset,
            twoDays
        )!!
        assertEquals(SunPhase.AFTER_SUNSET, sunsetState.phase)
        assertFalse(sunsetState.isDay)
        assertEquals(1f, sunsetState.progress, 0f)
        // 17:30 → yarın 08:10 = 14 sa 40 dk
        assertEquals(880L, sunsetState.remainingMinutes)
        assertTrue(sunsetState.remainingMinutes >= 0L)
    }

    @Test
    fun afterSunset_usesNextDaySunrise() {
        val offset = 10800
        val now = LocalDateTime.of(2026, 12, 29, 20, 0)
        val state = SunArcCalculator.compute(epochMillis(now, offset), offset, twoDays)!!
        assertEquals(SunPhase.AFTER_SUNSET, state.phase)
        assertFalse(state.isDay)
        assertEquals(1f, state.progress, 0f)
        assertEquals(570L, state.daylightMinutes)
        // 20:00 → yarın 08:10 = 12 sa 10 dk
        assertEquals(730L, state.remainingMinutes)
        assertTrue(state.remainingMinutes >= 0L)
    }

    @Test
    fun midnightBoundary_remainingNeverNegativeAndUsesNewDay() {
        val offset = 10800
        val late = SunArcCalculator.compute(
            epochMillis(LocalDateTime.of(2026, 12, 29, 23, 59), offset),
            offset,
            twoDays
        )!!
        assertEquals(SunPhase.AFTER_SUNSET, late.phase)
        // 23:59 → yarın 08:10 = 8 sa 11 dk
        assertEquals(491L, late.remainingMinutes)
        assertTrue(late.remainingMinutes >= 0L)

        val exactMidnight = SunArcCalculator.compute(
            epochMillis(LocalDateTime.of(2026, 12, 30, 0, 0), offset),
            offset,
            twoDays
        )!!
        assertEquals(SunPhase.BEFORE_SUNRISE, exactMidnight.phase)
        assertEquals("08:10", exactMidnight.sunriseClock)
        assertEquals(490L, exactMidnight.remainingMinutes)

        val justAfterMidnight = SunArcCalculator.compute(
            epochMillis(LocalDateTime.of(2026, 12, 30, 0, 1), offset),
            offset,
            twoDays
        )!!
        assertEquals(SunPhase.BEFORE_SUNRISE, justAfterMidnight.phase)
        assertEquals(489L, justAfterMidnight.remainingMinutes)
        assertTrue(justAfterMidnight.remainingMinutes >= 0L)
    }

    @Test
    fun differentUtcOffsets_changeLocalDateAndPhaseForSameInstant() {
        val epochMillis = LocalDateTime.of(2026, 12, 29, 22, 30)
            .toEpochSecond(ZoneOffset.UTC) * 1000L

        // +03:00 → 30 Ara 01:30 (gün doğumu öncesi).
        val istanbul = SunArcCalculator.compute(epochMillis, 3 * 3600, twoDays)!!
        assertEquals(SunPhase.BEFORE_SUNRISE, istanbul.phase)
        assertEquals("08:10", istanbul.sunriseClock)
        assertEquals(400L, istanbul.remainingMinutes)

        // -05:00 → 29 Ara 17:30 (tam gün batımı, ertesi gün doğumu kullanılır).
        val newYork = SunArcCalculator.compute(epochMillis, -5 * 3600, twoDays)!!
        assertEquals(SunPhase.AFTER_SUNSET, newYork.phase)
        assertEquals("17:30", newYork.sunsetClock)
        assertEquals(880L, newYork.remainingMinutes)

        // UTC → 29 Ara 22:30 (gün batımı sonrası).
        val utc = SunArcCalculator.compute(epochMillis, 0, twoDays)!!
        assertEquals(SunPhase.AFTER_SUNSET, utc.phase)
        assertEquals(580L, utc.remainingMinutes)
    }

    @Test
    fun forecastOverload_usesForecastOffsetAndDaily() {
        val f = forecast(offsetSeconds = 10800, days = twoDays)
        val instant = LocalDateTime.of(2026, 12, 29, 22, 30)
            .toEpochSecond(ZoneOffset.UTC) * 1000L
        val state = SunArcCalculator.compute(f, instant)!!
        assertEquals(SunPhase.BEFORE_SUNRISE, state.phase)
        assertEquals("08:10", state.sunriseClock)
        assertEquals(400L, state.remainingMinutes)
    }

    @Test
    fun allTimesAcrossDays_withValidData_neverProduceNegativeDurations() {
        val days = listOf(
            day("2026-12-29", sunrise = "2026-12-29T08:00", sunset = "2026-12-29T17:30"),
            day("2026-12-30", sunrise = "2026-12-30T08:10", sunset = "2026-12-30T17:31"),
            day("2026-12-31", sunrise = "2026-12-31T08:11", sunset = "2026-12-31T17:32")
        )
        val offsets = listOf(-18000, 0, 10800, 19800)
        for (offset in offsets) {
            for (minute in 0 until 24 * 60 step 7) {
                val local = LocalDateTime.of(2026, 12, 29, 0, 0).plusMinutes(minute.toLong())
                val state = SunArcCalculator.compute(epochMillis(local, offset), offset, days)
                assertNotNull(state)
                state!!
                assertTrue(state.remainingMinutes >= 0L)
                assertTrue(state.daylightMinutes > 0L)
                assertTrue(state.progress in 0f..1f)
            }
        }
    }

    @Test
    fun missingOrBrokenData_returnsNullGracefully() {
        val offset = 10800
        val morning = epochMillis(LocalDateTime.of(2026, 12, 29, 12, 0), offset)
        val evening = epochMillis(LocalDateTime.of(2026, 12, 29, 20, 0), offset)

        assertNull(SunArcCalculator.compute(morning, offset, emptyList()))
        assertNull(SunArcCalculator.compute(morning, offset, listOf(day("2026-12-28"))))
        assertNull(SunArcCalculator.compute(morning, offset, listOf(day("2026-12-29", sunrise = null))))
        assertNull(SunArcCalculator.compute(morning, offset, listOf(day("2026-12-29", sunrise = ""))))
        assertNull(SunArcCalculator.compute(morning, offset, listOf(day("2026-12-29", sunrise = "bozuk"))))
        assertNull(SunArcCalculator.compute(morning, offset, listOf(day("2026-12-29", sunrise = "2026-12-29"))))
        assertNull(
            SunArcCalculator.compute(
                morning,
                offset,
                listOf(day("2026-12-29", sunrise = "2026-12-28T08:00"))
            )
        )
        assertNull(SunArcCalculator.compute(morning, offset, listOf(day("2026-12-29", sunset = null))))
        assertNull(SunArcCalculator.compute(morning, offset, listOf(day("2026-12-29", sunset = "bozuk"))))
        assertNull(
            SunArcCalculator.compute(
                morning,
                offset,
                listOf(day("2026-12-29", sunrise = "2026-12-29T08:00", sunset = "2026-12-29T08:00"))
            )
        )
        assertNull(
            SunArcCalculator.compute(
                morning,
                offset,
                listOf(day("2026-12-29", sunrise = "2026-12-29T17:30", sunset = "2026-12-29T08:00"))
            )
        )
        // Gün batımı sonrası ertesi günün doğumu yok/bozuk.
        assertNull(SunArcCalculator.compute(evening, offset, listOf(day("2026-12-29"))))
        assertNull(
            SunArcCalculator.compute(
                evening,
                offset,
                listOf(day("2026-12-29"), day("2026-12-30", sunrise = null))
            )
        )
        assertNull(
            SunArcCalculator.compute(
                evening,
                offset,
                listOf(day("2026-12-29"), day("2026-12-30", sunrise = "bozuk"))
            )
        )
        assertNull(
            SunArcCalculator.compute(
                evening,
                offset,
                listOf(day("2026-12-29"), day("2026-12-30", sunrise = "2026-12-31T08:00"))
            )
        )
        // Geçersiz ofset ve uç epoch değerleri çökmez.
        assertNull(SunArcCalculator.compute(morning, 70_000, twoDays))
        assertNull(SunArcCalculator.compute(morning, -70_000, twoDays))
        assertNull(SunArcCalculator.compute(Long.MAX_VALUE, offset, twoDays))
        assertNull(SunArcCalculator.compute(Long.MIN_VALUE, offset, twoDays))
    }

    @Test
    fun formatDuration_formatsTurkishHoursAndMinutes() {
        assertEquals("9 sa 32 dk", SunArcCalculator.formatDuration(572))
        assertEquals("1 sa", SunArcCalculator.formatDuration(60))
        assertEquals("45 dk", SunArcCalculator.formatDuration(45))
        assertEquals("0 dk", SunArcCalculator.formatDuration(0))
        assertEquals("0 dk", SunArcCalculator.formatDuration(-15))
    }

    @Test
    fun exampleDaylightDuration_matchesRequestedFormat() {
        val state = SunArcCalculator.compute(
            epochMillis(LocalDateTime.of(2026, 12, 29, 12, 0), 10800),
            10800,
            listOf(day("2026-12-29", sunrise = "2026-12-29T08:00", sunset = "2026-12-29T17:32"))
        )!!
        assertEquals(572L, state.daylightMinutes)
        assertEquals("9 sa 32 dk", SunArcCalculator.formatDuration(state.daylightMinutes))
    }

    @Test
    fun offsetBoundaries_acceptPlusMinus18HoursAndRejectBeyond() {
        val local = LocalDateTime.of(2026, 12, 29, 12, 0)
        for (offset in listOf(18 * 3600, -18 * 3600)) {
            val state = SunArcCalculator.compute(
                epochMillis(local, offset),
                offset,
                listOf(day("2026-12-29"))
            )
            assertNotNull(state)
            state!!
            assertEquals(SunPhase.DAY, state.phase)
            assertEquals("08:00", state.sunriseClock)
            assertEquals("17:30", state.sunsetClock)
        }
        assertNull(
            SunArcCalculator.compute(
                epochMillis(local, 0),
                18 * 3600 + 1,
                listOf(day("2026-12-29"))
            )
        )
        assertNull(
            SunArcCalculator.compute(
                epochMillis(local, 0),
                -18 * 3600 - 1,
                listOf(day("2026-12-29"))
            )
        )
    }

    @Test
    fun localDateTimeOverload_coversNightDayAndAfterSunset() {
        val beforeSunrise = SunArcCalculator.compute(
            LocalDateTime.of(2026, 12, 29, 7, 0),
            twoDays
        )!!
        assertEquals(SunPhase.BEFORE_SUNRISE, beforeSunrise.phase)
        assertEquals(60L, beforeSunrise.remainingMinutes)
        assertEquals(0f, beforeSunrise.progress, 0f)

        val midday = SunArcCalculator.compute(
            LocalDateTime.of(2026, 12, 29, 12, 45),
            twoDays
        )!!
        assertEquals(SunPhase.DAY, midday.phase)
        assertEquals(285L, midday.remainingMinutes)
        assertEquals(0.5f, midday.progress, 0.0005f)

        val afterSunset = SunArcCalculator.compute(
            LocalDateTime.of(2026, 12, 29, 21, 0),
            twoDays
        )!!
        assertEquals(SunPhase.AFTER_SUNSET, afterSunset.phase)
        assertEquals(670L, afterSunset.remainingMinutes)
        assertEquals(1f, afterSunset.progress, 0f)

        assertNull(SunArcCalculator.compute(LocalDateTime.of(2026, 12, 29, 12, 0), emptyList()))
    }

    @Test
    fun sunriseAndSunsetWithSeconds_truncateToMinutesAndRejectZeroMinuteDaylight() {
        val withSeconds = listOf(
            day(
                "2026-12-29",
                sunrise = "2026-12-29T08:00:30",
                sunset = "2026-12-29T17:30:45"
            )
        )
        val before = SunArcCalculator.compute(
            LocalDateTime.of(2026, 12, 29, 7, 59, 30),
            withSeconds
        )!!
        assertEquals(SunPhase.BEFORE_SUNRISE, before.phase)
        assertEquals(1L, before.remainingMinutes)
        assertEquals("08:00", before.sunriseClock)
        assertEquals("17:30", before.sunsetClock)
        assertEquals(570L, before.daylightMinutes)

        val atSunrise = SunArcCalculator.compute(
            LocalDateTime.of(2026, 12, 29, 8, 0, 30),
            withSeconds
        )!!
        assertEquals(SunPhase.DAY, atSunrise.phase)
        assertEquals(0f, atSunrise.progress, 0f)
        assertEquals(570L, atSunrise.remainingMinutes)

        val justBeforeSunset = SunArcCalculator.compute(
            LocalDateTime.of(2026, 12, 29, 17, 29, 59),
            listOf(day("2026-12-29", sunrise = "2026-12-29T08:00", sunset = "2026-12-29T17:30"))
        )!!
        assertEquals(SunPhase.DAY, justBeforeSunset.phase)
        assertEquals(0L, justBeforeSunset.remainingMinutes)
        assertTrue(justBeforeSunset.progress in 0f..1f)

        val subMinuteDaylight = listOf(
            day("2026-12-29", sunrise = "2026-12-29T08:00:00", sunset = "2026-12-29T08:00:45")
        )
        assertNull(
            SunArcCalculator.compute(
                LocalDateTime.of(2026, 12, 29, 8, 0, 20),
                subMinuteDaylight
            )
        )
        assertNull(
            SunArcCalculator.compute(
                LocalDateTime.of(2026, 12, 29, 12, 0),
                listOf(day("2026-12-29", sunrise = "2026-12-29T08:00", sunset = "2026-12-29T08:00"))
            )
        )
    }

    @Test
    fun beforeSunriseNearSunrise_remainingMinutesRoundsDownToZero() {
        val state = SunArcCalculator.compute(
            LocalDateTime.of(2026, 12, 29, 7, 59, 30),
            listOf(day("2026-12-29", sunrise = "2026-12-29T08:00", sunset = "2026-12-29T17:30"))
        )!!
        assertEquals(SunPhase.BEFORE_SUNRISE, state.phase)
        assertEquals(0L, state.remainingMinutes)
        assertEquals(0f, state.progress, 0f)
    }
}
