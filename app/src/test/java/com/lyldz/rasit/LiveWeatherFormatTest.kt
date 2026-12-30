package com.lyldz.rasit

import com.lyldz.rasit.alerts.LiveWeatherFormat
import com.lyldz.rasit.alerts.LiveWeatherProgressMode
import com.lyldz.rasit.data.model.CurrentWeather
import com.lyldz.rasit.data.model.DailyPoint
import com.lyldz.rasit.data.model.Forecast
import com.lyldz.rasit.data.model.HourlyPoint
import com.lyldz.rasit.data.model.Settings
import com.lyldz.rasit.data.model.TempUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

class LiveWeatherFormatTest {

    private val hourFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:00")

    private fun hour(
        index: Int,
        prob: Int? = 0,
        mm: Double = 0.0,
        code: Int? = 2
    ): HourlyPoint {
        val time = LocalDateTime.of(2026, 12, 29, 12, 0).plusHours(index.toLong())
        return HourlyPoint(
            time = time.format(hourFormatter),
            temperatureC = 14.0,
            precipitationProbability = prob,
            precipitationMm = mm,
            weatherCode = code,
            uvIndex = 1.0,
            humidityPercent = 60,
            windSpeedKmh = 8.0,
            windGustsKmh = 12.0,
            isDay = true
        )
    }

    private fun forecast(
        hours: List<HourlyPoint>,
        daily: List<DailyPoint> = listOf(
            DailyPoint(
                date = "2026-12-29",
                weatherCode = 2,
                tempMaxC = 18.0,
                tempMinC = 8.0,
                precipitationSumMm = 1.2,
                precipitationProbabilityMax = 70,
                sunrise = "2026-12-29T08:20",
                sunset = "2026-12-29T17:40",
                uvIndexMax = 2.0,
                windMaxKmh = 15.0,
                windGustsMaxKmh = 25.0
            )
        )
    ): Forecast = Forecast(
        timezone = "Europe/Istanbul",
        utcOffsetSeconds = 10800,
        fetchedAt = 1_800_000_000_000L,
        latitude = 41.0,
        longitude = 29.0,
        current = CurrentWeather(
            time = "2026-12-29T12:30",
            temperatureC = 14.0,
            apparentTemperatureC = 12.0,
            humidityPercent = 60,
            precipitationMm = 0.0,
            weatherCode = 2,
            cloudCoverPercent = 40,
            pressureHpa = 1015.0,
            windSpeedKmh = 8.0,
            windGustsKmh = 12.0,
            windDirectionDeg = 180,
            isDay = true,
            dewPointC = 6.0
        ),
        hourly = hours,
        daily = daily
    )

    @Test
    fun shortText_isAtMostSevenCharactersAndTemperatureOnly() {
        assertEquals("14°", LiveWeatherFormat.shortText(14.0, TempUnit.CELSIUS))
        assertEquals("57°", LiveWeatherFormat.shortText(14.0, TempUnit.FAHRENHEIT))
        assertEquals("-3°", LiveWeatherFormat.shortText(-3.4, TempUnit.CELSIUS))
        for (temp in listOf(-30.0, -3.4, 0.0, 14.0, 41.7)) {
            for (unit in TempUnit.values()) {
                assertTrue(LiveWeatherFormat.shortText(temp, unit).length <= 7)
            }
        }
    }

    @Test
    fun build_withImminentRain_includesCityConditionAndRainTime() {
        val hours = (0 until 12).map { i ->
            if (i == 3) hour(i, prob = 70, mm = 1.2, code = 61) else hour(i)
        }
        val content = LiveWeatherFormat.build(
            forecast = forecast(hours),
            cityName = "İstanbul",
            settings = Settings(rainThresholdPercent = 50)
        )
        assertEquals("İstanbul · Parçalı bulutlu · Yağış 15:00", content.title)
        assertEquals("14°", content.shortCriticalText)
        assertTrue(content.shortCriticalText.length <= 7)
        assertEquals("15:00", content.rainClock)
        assertEquals(70, content.rainProbability)
        assertEquals(100, content.progressMax)
        assertEquals(LiveWeatherProgressMode.RAIN_COUNTDOWN, content.progressMode)
        assertEquals(150L, content.rainEtaMinutes)
        assertEquals(58, content.progress)
        assertTrue(content.text.contains("Hissedilen 12°"))
        assertTrue(content.text.contains("En yüksek 18°"))
        assertTrue(content.text.contains("En düşük 8°"))
        assertTrue(content.text.contains("Yağış 15:00 · %70"))
        assertTrue(content.text.contains("Yağışa 2 sa 30 dk"))
    }

    @Test
    fun build_withoutRain_showsDryTitleAndTemperatureOnlyChip() {
        val hours = (0 until 12).map { hour(it) }
        val content = LiveWeatherFormat.build(
            forecast = forecast(hours),
            cityName = "İstanbul",
            settings = Settings(rainThresholdPercent = 50)
        )
        assertEquals("İstanbul · Parçalı bulutlu · Yağış yok", content.title)
        assertEquals("14°", content.shortCriticalText)
        assertNull(content.rainClock)
        assertNull(content.rainProbability)
        assertFalse(content.text.contains("Yağış "))
    }

    @Test
    fun build_respectsThresholdDryHourAndSixHourWindow() {
        val belowThreshold = (0 until 12).map { i -> if (i == 1) hour(i, prob = 49, mm = 2.0, code = 61) else hour(i) }
        assertNull(
            LiveWeatherFormat.build(forecast(belowThreshold), "İstanbul", Settings(rainThresholdPercent = 50)).rainClock
        )

        val zeroMm = (0 until 12).map { i -> if (i == 1) hour(i, prob = 90, mm = 0.0, code = 61) else hour(i) }
        assertNull(
            LiveWeatherFormat.build(forecast(zeroMm), "İstanbul", Settings(rainThresholdPercent = 50)).rainClock
        )

        val later = (0 until 12).map { i -> if (i == 6) hour(i, prob = 90, mm = 2.0, code = 61) else hour(i) }
        assertNull(
            LiveWeatherFormat.build(forecast(later), "İstanbul", Settings(rainThresholdPercent = 50)).rainClock
        )

        val highThreshold = (0 until 12).map { i -> if (i == 2) hour(i, prob = 70, mm = 1.2, code = 61) else hour(i) }
        assertNull(
            LiveWeatherFormat.build(forecast(highThreshold), "İstanbul", Settings(rainThresholdPercent = 80)).rainClock
        )
        assertEquals(
            "14:00",
            LiveWeatherFormat.build(forecast(highThreshold), "İstanbul", Settings(rainThresholdPercent = 70)).rainClock
        )
    }

    @Test
    fun build_progressIsBoundedAndFallsBackWhenRangeMissing() {
        val hours = (0 until 6).map { hour(it) }
        val noDaily = forecast(hours, daily = emptyList())
        val content = LiveWeatherFormat.build(noDaily, "İstanbul", Settings())
        assertEquals(50, content.progress)
        assertEquals("İstanbul · Parçalı bulutlu · Yağış yok", content.title)
        assertFalse(content.text.contains("En yüksek"))

        val narrow = forecast(
            hours,
            daily = listOf(
                DailyPoint(
                    date = "2026-12-29",
                    weatherCode = 2,
                    tempMaxC = 14.0,
                    tempMinC = 14.0,
                    precipitationSumMm = 0.0,
                    precipitationProbabilityMax = 0,
                    sunrise = null,
                    sunset = null,
                    uvIndexMax = null,
                    windMaxKmh = null,
                    windGustsMaxKmh = null
                )
            )
        )
        assertEquals(50, LiveWeatherFormat.build(narrow, "İstanbul", Settings()).progress)
    }

    @Test
    fun build_nullProbability_usesMmAndWeatherCodeFallback() {
        val mmFallback = (0 until 6).map { i ->
            if (i == 2) hour(i, prob = null, mm = 0.8, code = 3) else hour(i)
        }
        val mmContent = LiveWeatherFormat.build(forecast(mmFallback), "İstanbul", Settings(rainThresholdPercent = 50))
        assertEquals("İstanbul · Parçalı bulutlu · Yağış 14:00", mmContent.title)
        assertEquals("14°", mmContent.shortCriticalText)
        assertEquals(65, mmContent.rainProbability)
        assertTrue(mmContent.text.contains("Yağış 14:00 · %65"))

        val codeFallback = (0 until 6).map { i ->
            if (i == 1) hour(i, prob = null, mm = 0.0, code = 61) else hour(i)
        }
        val codeContent = LiveWeatherFormat.build(forecast(codeFallback), "İstanbul", Settings(rainThresholdPercent = 50))
        assertEquals("İstanbul · Parçalı bulutlu · Yağış 13:00", codeContent.title)
        assertEquals(50, codeContent.rainProbability)

        val dryFallback = (0 until 6).map { i ->
            if (i == 1) hour(i, prob = null, mm = 0.0, code = 3) else hour(i)
        }
        val dryContent = LiveWeatherFormat.build(forecast(dryFallback), "İstanbul", Settings(rainThresholdPercent = 50))
        assertNull(dryContent.rainClock)
        assertEquals("İstanbul · Parçalı bulutlu · Yağış yok", dryContent.title)

        val highThreshold = LiveWeatherFormat.build(forecast(mmFallback), "İstanbul", Settings(rainThresholdPercent = 80))
        assertNull(highThreshold.rainClock)
    }

    @Test
    fun build_usesSelectedTemperatureUnit() {
        val hours = (0 until 6).map { i -> if (i == 1) hour(i, prob = 80, mm = 1.0, code = 61) else hour(i) }
        val content = LiveWeatherFormat.build(
            forecast = forecast(hours),
            cityName = "Ankara",
            settings = Settings(tempUnit = TempUnit.FAHRENHEIT, rainThresholdPercent = 50)
        )
        assertEquals("Ankara · Parçalı bulutlu · Yağış 13:00", content.title)
        assertEquals("30 dk", content.shortCriticalText)
        assertTrue(content.shortCriticalText.length <= 7)
        assertTrue(content.text.contains("Hissedilen 54°"))
        assertTrue(content.text.contains("Yağış 13:00 · %80"))
        assertTrue(content.text.contains("Yağışa 30 dk"))
    }
}
