package com.lyldz.rasit

import com.lyldz.rasit.alerts.LiveWeatherFormat
import com.lyldz.rasit.alerts.LiveWeatherProgressMode
import com.lyldz.rasit.data.model.CurrentWeather
import com.lyldz.rasit.data.model.DailyPoint
import com.lyldz.rasit.data.model.Forecast
import com.lyldz.rasit.data.model.HourlyPoint
import com.lyldz.rasit.data.model.Minutely15Point
import com.lyldz.rasit.data.model.Settings
import com.lyldz.rasit.data.model.TempUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

class LiveWeatherFormatTest {

    private val hourFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:00")
    private val minuteFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")
    private val offset = ZoneOffset.ofHours(3)
    private val anchorLocal = LocalDateTime.of(2026, 12, 29, 12, 30)
    private val anchorNow = nowAt(anchorLocal)

    private fun nowAt(local: LocalDateTime): Long = local.toEpochSecond(offset) * 1000L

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

    private fun minute(offsetMinutes: Long, mm: Double?, prob: Int?, code: Int? = null): Minutely15Point =
        Minutely15Point(
            time = anchorLocal.plusMinutes(offsetMinutes).format(minuteFormatter),
            precipitationMm = mm,
            precipitationProbability = prob,
            weatherCode = code
        )

    private fun forecast(
        hours: List<HourlyPoint>,
        minutely: List<Minutely15Point>? = null,
        currentTime: String = "2026-12-29T12:30",
        currentWeatherCode: Int = 2,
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
            time = currentTime,
            temperatureC = 14.0,
            apparentTemperatureC = 12.0,
            humidityPercent = 60,
            precipitationMm = 0.0,
            weatherCode = currentWeatherCode,
            cloudCoverPercent = 40,
            pressureHpa = 1015.0,
            windSpeedKmh = 8.0,
            windGustsKmh = 12.0,
            windDirectionDeg = 180,
            isDay = true,
            dewPointC = 6.0
        ),
        hourly = hours,
        daily = daily,
        minutely15 = minutely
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
            settings = Settings(rainThresholdPercent = 50),
            now = anchorNow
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
        assertFalse(content.text.contains("Yağışa"))
    }

    @Test
    fun build_withoutRain_showsDryTitleAndTemperatureOnlyChip() {
        val hours = (0 until 12).map { hour(it) }
        val content = LiveWeatherFormat.build(
            forecast = forecast(hours),
            cityName = "İstanbul",
            settings = Settings(rainThresholdPercent = 50),
            now = anchorNow
        )
        assertEquals("İstanbul · Parçalı bulutlu · Yağış yok", content.title)
        assertEquals("14°", content.shortCriticalText)
        assertNull(content.rainClock)
        assertNull(content.rainProbability)
        assertFalse(content.text.contains("Yağış "))
    }

    @Test
    fun build_rainWithinSixtyMinutes_usesFixedClockInsteadOfCountdownWording() {
        // 12:30'dan 35 dk sonra (13:05) yağış: kısa çip ve gövde sabit saati gösterir,
        // donmaya açık "Yağışa 35 dk" ifadesi hiçbir yerde geçmez.
        val minutely = listOf(minute(35, 0.8, 85, 61))
        val content = LiveWeatherFormat.build(
            forecast = forecast((0 until 12).map { hour(it) }, minutely = minutely),
            cityName = "İstanbul",
            settings = Settings(rainThresholdPercent = 50),
            now = anchorNow
        )
        assertEquals("İstanbul · Parçalı bulutlu · Yağış 13:05", content.title)
        assertEquals("13:05", content.rainClock)
        assertEquals(35L, content.rainEtaMinutes)
        assertEquals("13:05", content.shortCriticalText)
        assertTrue(content.shortCriticalText.length <= 7)
        assertEquals(LiveWeatherProgressMode.RAIN_COUNTDOWN, content.progressMode)
        assertTrue(content.text.contains("Yağış 13:05 · %85"))
        assertFalse(content.text.contains("Yağışa"))
        assertFalse(content.text.contains("35 dk"))
    }

    @Test
    fun build_pastMinutelyOrHourlyStartTimes_areNotReturnedAsUpcomingRain() {
        // Saatlik yağış 12:00'de (12:00–13:00 aralığı, cihaz saati 12:30): geçmiş başlangıç
        // saati gösterilmez ama yağış hâlâ sürdüğü için "Yağış yok" da denmez.
        val pastHour = (0 until 12).map { i ->
            if (i == 0) hour(i, prob = 90, mm = 2.0, code = 61) else hour(i)
        }
        val hourlyContent = LiveWeatherFormat.build(
            forecast = forecast(pastHour),
            cityName = "İstanbul",
            settings = Settings(rainThresholdPercent = 50),
            now = anchorNow
        )
        assertEquals("İstanbul · Parçalı bulutlu · Yağış sürüyor", hourlyContent.title)
        assertNull(hourlyContent.rainClock)
        assertNull(hourlyContent.rainEtaMinutes)
        assertNull(hourlyContent.rainProbability)
        assertEquals("14°", hourlyContent.shortCriticalText)
        assertEquals(LiveWeatherProgressMode.TEMPERATURE_RANGE, hourlyContent.progressMode)
        assertTrue(hourlyContent.text.contains("Yağış sürüyor"))
        assertFalse(hourlyContent.text.contains("Yağış 12:00"))
        assertFalse(hourlyContent.text.contains("12:00"))
        assertFalse(hourlyContent.text.contains("Yağışa"))
        assertFalse(hourlyContent.text.contains("%"))

        // 15 dakikalık yağış noktası 12:15'te (cihaz saati 12:30): geçmiş saat gizlenir.
        val pastMinutely = listOf(minute(-15, 1.2, 95, 61))
        val minutelyContent = LiveWeatherFormat.build(
            forecast = forecast((0 until 12).map { hour(it) }, minutely = pastMinutely),
            cityName = "İstanbul",
            settings = Settings(rainThresholdPercent = 50),
            now = anchorNow
        )
        assertEquals("İstanbul · Parçalı bulutlu · Yağış yok", minutelyContent.title)
        assertNull(minutelyContent.rainClock)
        assertNull(minutelyContent.rainEtaMinutes)
        assertNull(minutelyContent.rainProbability)
        assertFalse(minutelyContent.text.contains("12:15"))
        assertFalse(minutelyContent.text.contains("Yağışa"))
    }

    @Test
    fun build_freshOngoingRain_keepsRainEvidenceWithoutPastClockOrDryLabel() {
        // 12:00 saatlik yağışı (12:00–13:00) 12:30'da sürüyor; sonraki saatler kuru.
        val hours = (0 until 12).map { i ->
            if (i == 0) hour(i, prob = 90, mm = 2.0, code = 61) else hour(i)
        }
        val content = LiveWeatherFormat.build(
            forecast = forecast(hours, currentWeatherCode = 61),
            cityName = "İstanbul",
            settings = Settings(rainThresholdPercent = 50),
            now = anchorNow
        )
        assertEquals("İstanbul · Hafif yağmurlu · Yağış sürüyor", content.title)
        assertFalse(content.title.contains("Yağış yok"))
        assertFalse(content.title.contains("12:00"))
        assertTrue(content.text.contains("Yağış sürüyor"))
        assertFalse(content.text.contains("Yağış yok"))
        assertFalse(content.text.contains("Yağış 12:00"))
        assertFalse(content.text.contains("Yağışa"))
        assertNull(content.rainClock)
        assertNull(content.rainEtaMinutes)
        assertNull(content.rainProbability)
        assertEquals("14°", content.shortCriticalText)
        assertEquals(LiveWeatherProgressMode.TEMPERATURE_RANGE, content.progressMode)
    }

    @Test
    fun build_freshCurrentRainCodeWithDryHours_showsOngoingRain() {
        val content = LiveWeatherFormat.build(
            forecast = forecast((0 until 12).map { hour(it) }, currentWeatherCode = 61),
            cityName = "İstanbul",
            settings = Settings(rainThresholdPercent = 50),
            now = anchorNow
        )
        assertEquals("İstanbul · Hafif yağmurlu · Yağış sürüyor", content.title)
        assertFalse(content.title.contains("Yağış yok"))
        assertTrue(content.text.contains("Yağış sürüyor"))
        assertFalse(content.text.contains("Yağış 12:00"))
        assertFalse(content.text.contains("Yağışa"))
        assertNull(content.rainClock)
        assertNull(content.rainEtaMinutes)
        assertNull(content.rainProbability)
        assertEquals("14°", content.shortCriticalText)
    }

    @Test
    fun build_consecutiveRainyHourlyIntervals_prioritizesOngoingRainOverCountdown() {
        // 12:00 ve 13:00 saatlerinin ikisi de yağışlı; 12:30'da yağış hâlâ sürüyor,
        // bu yüzden 13:00 devam noktası geri sayım olarak gösterilmemeli.
        val hours = (0 until 12).map { i ->
            when (i) {
                0 -> hour(i, prob = 90, mm = 2.0, code = 61)
                1 -> hour(i, prob = 85, mm = 1.5, code = 61)
                else -> hour(i)
            }
        }
        val content = LiveWeatherFormat.build(
            forecast = forecast(hours),
            cityName = "İstanbul",
            settings = Settings(rainThresholdPercent = 50),
            now = anchorNow
        )
        assertEquals("İstanbul · Parçalı bulutlu · Yağış sürüyor", content.title)
        assertFalse(content.title.contains("Yağış 13:00"))
        assertTrue(content.text.contains("Yağış sürüyor"))
        assertFalse(content.text.contains("Yağış 13:00"))
        assertFalse(content.text.contains("Yağışa"))
        assertNull(content.rainClock)
        assertNull(content.rainEtaMinutes)
        assertNull(content.rainProbability)
        assertEquals("14°", content.shortCriticalText)
        assertEquals(LiveWeatherProgressMode.TEMPERATURE_RANGE, content.progressMode)
    }

    @Test
    fun build_staleCurrentRainCodeAfterRainEnded_doesNotReportOngoingRain() {
        // Mevcut gözlem 12:30 (kod 61) olsa da cihaz saati 13:15: 13:00 aralığı kuru,
        // yani yağış bitmiş; bayat mevcut kod "Yağış sürüyor" üretmemeli.
        val content = LiveWeatherFormat.build(
            forecast = forecast((0 until 12).map { hour(it) }, currentWeatherCode = 61),
            cityName = "İstanbul",
            settings = Settings(rainThresholdPercent = 50),
            now = nowAt(LocalDateTime.of(2026, 12, 29, 13, 15))
        )
        assertEquals("İstanbul · Hafif yağmurlu · Yağış yok", content.title)
        assertFalse(content.title.contains("Yağış sürüyor"))
        assertFalse(content.text.contains("Yağış sürüyor"))
        assertNull(content.rainClock)
        assertNull(content.rainEtaMinutes)
        assertNull(content.rainProbability)
        assertEquals(LiveWeatherProgressMode.TEMPERATURE_RANGE, content.progressMode)
    }

    @Test
    fun build_freshEndedMinutelyPointWithDryCurrent_showsNoRain() {
        // 12:15 noktası 12:15–12:30 aralığıdır ve cihaz saati 12:30'da bitmiştir.
        val content = LiveWeatherFormat.build(
            forecast = forecast(
                hours = (0 until 12).map { hour(it) },
                minutely = listOf(minute(-15, 1.2, 95, 61))
            ),
            cityName = "İstanbul",
            settings = Settings(rainThresholdPercent = 50),
            now = anchorNow
        )
        assertEquals("İstanbul · Parçalı bulutlu · Yağış yok", content.title)
        assertNull(content.rainClock)
        assertNull(content.rainEtaMinutes)
        assertNull(content.rainProbability)
        assertEquals("14°", content.shortCriticalText)
    }

    @Test
    fun build_staleOverlappingHour_isNotTreatedAsOngoingRain() {
        // Veri 12:30'dan, cihaz saati 15:30 (bayat): 15:00 yağışı süren yağış sayılmaz.
        val hours = (0 until 12).map { i ->
            if (i == 3) hour(i, prob = 90, mm = 2.0, code = 61) else hour(i)
        }
        val content = LiveWeatherFormat.build(
            forecast = forecast(hours),
            cityName = "İstanbul",
            settings = Settings(rainThresholdPercent = 50),
            now = nowAt(LocalDateTime.of(2026, 12, 29, 15, 30))
        )
        assertEquals("İstanbul · Parçalı bulutlu · Yağış yok", content.title)
        assertFalse(content.title.contains("sürüyor"))
        assertNull(content.rainClock)
        assertNull(content.rainEtaMinutes)
        assertNull(content.rainProbability)
    }

    @Test
    fun build_respectsThresholdDryHourAndSixHourWindow() {
        val belowThreshold = (0 until 12).map { i -> if (i == 1) hour(i, prob = 49, mm = 2.0, code = 61) else hour(i) }
        assertNull(
            LiveWeatherFormat.build(
                forecast(belowThreshold), "İstanbul", Settings(rainThresholdPercent = 50), now = anchorNow
            ).rainClock
        )

        val zeroMm = (0 until 12).map { i -> if (i == 1) hour(i, prob = 90, mm = 0.0, code = 61) else hour(i) }
        assertNull(
            LiveWeatherFormat.build(
                forecast(zeroMm), "İstanbul", Settings(rainThresholdPercent = 50), now = anchorNow
            ).rainClock
        )

        // 18:00 tam 6 saatlik pencerenin dışında (pencere [12:00, 18:00)); geri sayım gösterilmez.
        val later = (0 until 12).map { i -> if (i == 6) hour(i, prob = 90, mm = 2.0, code = 61) else hour(i) }
        assertNull(
            LiveWeatherFormat.build(
                forecast(later), "İstanbul", Settings(rainThresholdPercent = 50), now = anchorNow
            ).rainClock
        )

        val highThreshold = (0 until 12).map { i -> if (i == 2) hour(i, prob = 70, mm = 1.2, code = 61) else hour(i) }
        assertNull(
            LiveWeatherFormat.build(
                forecast(highThreshold), "İstanbul", Settings(rainThresholdPercent = 80), now = anchorNow
            ).rainClock
        )
        assertEquals(
            "14:00",
            LiveWeatherFormat.build(
                forecast(highThreshold), "İstanbul", Settings(rainThresholdPercent = 70), now = anchorNow
            ).rainClock
        )
    }

    @Test
    fun build_progressIsBoundedAndFallsBackWhenRangeMissing() {
        val hours = (0 until 6).map { hour(it) }
        val noDaily = forecast(hours, daily = emptyList())
        val content = LiveWeatherFormat.build(noDaily, "İstanbul", Settings(), now = anchorNow)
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
        assertEquals(50, LiveWeatherFormat.build(narrow, "İstanbul", Settings(), now = anchorNow).progress)
    }

    @Test
    fun build_nullProbability_usesMmAndWeatherCodeForSelectionButNeverFabricatesPercent() {
        // Olasılık alanı yokken mm/kod yalnız saat seçimi için kullanılır; "olasılık" yazılmaz.
        val mmFallback = (0 until 6).map { i ->
            if (i == 2) hour(i, prob = null, mm = 0.8, code = 3) else hour(i)
        }
        val mmContent = LiveWeatherFormat.build(
            forecast(mmFallback), "İstanbul", Settings(rainThresholdPercent = 50), now = anchorNow
        )
        assertEquals("İstanbul · Parçalı bulutlu · Yağış 14:00", mmContent.title)
        assertEquals("14:00", mmContent.rainClock)
        assertNull(mmContent.rainProbability)
        assertFalse(mmContent.text.contains("%"))
        assertTrue(mmContent.text.contains("Yağış 14:00"))
        assertEquals(90L, mmContent.rainEtaMinutes)

        val codeFallback = (0 until 6).map { i ->
            if (i == 1) hour(i, prob = null, mm = 0.0, code = 61) else hour(i)
        }
        val codeContent = LiveWeatherFormat.build(
            forecast(codeFallback), "İstanbul", Settings(rainThresholdPercent = 50), now = anchorNow
        )
        assertEquals("İstanbul · Parçalı bulutlu · Yağış 13:00", codeContent.title)
        assertNull(codeContent.rainProbability)
        assertFalse(codeContent.text.contains("%"))
        assertEquals("13:00", codeContent.shortCriticalText)
        assertFalse(codeContent.text.contains("Yağışa"))

        val dryFallback = (0 until 6).map { i ->
            if (i == 1) hour(i, prob = null, mm = 0.0, code = 3) else hour(i)
        }
        val dryContent = LiveWeatherFormat.build(
            forecast(dryFallback), "İstanbul", Settings(rainThresholdPercent = 50), now = anchorNow
        )
        assertNull(dryContent.rainClock)
        assertEquals("İstanbul · Parçalı bulutlu · Yağış yok", dryContent.title)

        val highThreshold = LiveWeatherFormat.build(
            forecast(mmFallback), "İstanbul", Settings(rainThresholdPercent = 80), now = anchorNow
        )
        assertNull(highThreshold.rainClock)
    }

    @Test
    fun build_usesSelectedTemperatureUnit() {
        val hours = (0 until 6).map { i -> if (i == 1) hour(i, prob = 80, mm = 1.0, code = 61) else hour(i) }
        val content = LiveWeatherFormat.build(
            forecast = forecast(hours),
            cityName = "Ankara",
            settings = Settings(tempUnit = TempUnit.FAHRENHEIT, rainThresholdPercent = 50),
            now = anchorNow
        )
        assertEquals("Ankara · Parçalı bulutlu · Yağış 13:00", content.title)
        assertEquals("13:00", content.shortCriticalText)
        assertTrue(content.shortCriticalText.length <= 7)
        assertTrue(content.text.contains("Hissedilen 54°"))
        assertTrue(content.text.contains("Yağış 13:00 · %80"))
        assertFalse(content.text.contains("Yağışa"))
    }

    // ------------------------------------------------------------------ Cihaz saati (P1-01)

    @Test
    fun build_countsDownFromDeviceClockNotStaleAnchor() {
        // Veri zamanı 12:30; cihaz saati 12:45. 13:00 yağışı 30 dk değil 15 dk uzakta olmalı.
        val hours = (0 until 12).map { i -> if (i == 1) hour(i, prob = 70, mm = 1.2, code = 61) else hour(i) }
        val now = nowAt(LocalDateTime.of(2026, 12, 29, 12, 45))
        val content = LiveWeatherFormat.build(forecast(hours), "İstanbul", Settings(rainThresholdPercent = 50), now)
        assertEquals("İstanbul · Parçalı bulutlu · Yağış 13:00", content.title)
        assertEquals(15L, content.rainEtaMinutes)
        assertEquals(LiveWeatherProgressMode.RAIN_COUNTDOWN, content.progressMode)
        assertEquals(96, content.progress)
        assertEquals("13:00", content.shortCriticalText)
        assertTrue(content.text.contains("Yağış 13:00 · %70"))
        assertFalse(content.text.contains("Yağışa"))

        // 12:30 noktası 12:30–12:45 aralığıdır ve cihaz saati 12:40'ta hâlâ sürüyor:
        // geri sayım değil "Yağış sürüyor" gösterilir, geçmiş saat/ilerleyiş yoktur.
        val minutely = listOf(
            minute(0, 0.8, 90, 61),
            minute(15, 0.4, 80, 61)
        )
        val minutelyNow = nowAt(LocalDateTime.of(2026, 12, 29, 12, 40))
        val minutelyContent = LiveWeatherFormat.build(
            forecast(hours, minutely = minutely), "İstanbul", Settings(rainThresholdPercent = 50), minutelyNow
        )
        assertEquals("İstanbul · Parçalı bulutlu · Yağış sürüyor", minutelyContent.title)
        assertFalse(minutelyContent.title.contains("Yağış 12:45"))
        assertNull(minutelyContent.rainClock)
        assertNull(minutelyContent.rainEtaMinutes)
        assertNull(minutelyContent.rainProbability)
        assertEquals("14°", minutelyContent.shortCriticalText)
        assertEquals(LiveWeatherProgressMode.TEMPERATURE_RANGE, minutelyContent.progressMode)
        assertTrue(minutelyContent.text.contains("Yağış sürüyor"))
        assertFalse(minutelyContent.text.contains("Yağışa"))

        // Geçmiş nokta (12:15, 90%) sayılmaz: 12:40'ta ilk fırsat 12:45 (5 dk, %80).
        val pastMinutely = listOf(
            minute(-15, 1.2, 90, 61),
            minute(15, 0.4, 80, 61)
        )
        val pastContent = LiveWeatherFormat.build(
            forecast(hours, minutely = pastMinutely), "İstanbul", Settings(rainThresholdPercent = 50), minutelyNow
        )
        assertEquals("İstanbul · Parçalı bulutlu · Yağış 12:45", pastContent.title)
        assertEquals(5L, pastContent.rainEtaMinutes)
        assertEquals("12:45", pastContent.shortCriticalText)
        assertEquals(80, pastContent.rainProbability)
        assertTrue(pastContent.text.contains("Yağış 12:45 · %80"))
        assertFalse(pastContent.text.contains("Yağışa"))
    }

    @Test
    fun build_freshAnchorWithFractionalNow_keepsCurrentPointAsNow() {
        // Cihaz saati 12:30:40; 12:30 noktası "şimdi" sayılır (dakika hassasiyeti).
        val minutely = listOf(minute(0, 0.6, 80, 61))
        val hours = (0 until 12).map { hour(it) }
        val now = anchorNow + 40_000L
        val content = LiveWeatherFormat.build(
            forecast(hours, minutely = minutely), "İstanbul", Settings(rainThresholdPercent = 50), now
        )
        assertEquals("İstanbul · Parçalı bulutlu · Yağış 12:30", content.title)
        assertEquals(0L, content.rainEtaMinutes)
        assertEquals(100, content.progress)
        assertEquals("12:30", content.shortCriticalText)
        assertFalse(content.text.contains("Yağışa"))
        assertEquals(LiveWeatherProgressMode.RAIN_COUNTDOWN, content.progressMode)
    }

    @Test
    fun build_staleCacheHidesCountdownAndShowsPendingRainOnly() {
        // Veri 12:30'dan, cihaz saati 14:30 (2 saat bayat): 15:00 yağışı için geri sayım/saat yok.
        val hours = (0 until 12).map { i -> if (i == 3) hour(i, prob = 70, mm = 1.2, code = 61) else hour(i) }
        val minutely = listOf(minute(15, 1.2, 90, 61), minute(30, 0.8, 85, 61))
        val now = nowAt(LocalDateTime.of(2026, 12, 29, 14, 30))
        val content = LiveWeatherFormat.build(
            forecast(hours, minutely = minutely), "İstanbul", Settings(rainThresholdPercent = 50), now
        )
        assertEquals("İstanbul · Parçalı bulutlu · Yağmur bekleniyor", content.title)
        assertNull(content.rainClock)
        assertNull(content.rainProbability)
        assertNull("Bayat veride geri sayım gösterilmez", content.rainEtaMinutes)
        assertEquals("14°", content.shortCriticalText)
        assertEquals(LiveWeatherProgressMode.TEMPERATURE_RANGE, content.progressMode)
        assertEquals(60, content.progress)
        assertTrue(content.text.contains("Yağmur bekleniyor"))
        assertFalse(content.text.contains("Yağışa"))
        assertFalse(content.text.contains("15:00"))
        assertFalse(content.text.contains("%70"))
        assertFalse(content.text.contains("%90"))
    }

    @Test
    fun build_staleCacheWithOnlyPastRain_doesNotShowPastCountdown() {
        // Yağış 13:00'teydi; cihaz saati 15:30. Geçmiş saat/geri sayım asla görünmez.
        val hours = (0 until 12).map { i -> if (i == 1) hour(i, prob = 90, mm = 2.0, code = 61) else hour(i) }
        val now = nowAt(LocalDateTime.of(2026, 12, 29, 15, 30))
        val content = LiveWeatherFormat.build(forecast(hours), "İstanbul", Settings(rainThresholdPercent = 50), now)
        assertNull(content.rainClock)
        assertNull(content.rainEtaMinutes)
        assertNull(content.rainProbability)
        assertEquals("İstanbul · Parçalı bulutlu · Yağış yok", content.title)
        assertEquals(LiveWeatherProgressMode.TEMPERATURE_RANGE, content.progressMode)
        assertFalse(content.text.contains("Yağışa"))
        assertFalse(content.text.contains("13:00"))
    }

    @Test
    fun build_staleCacheWithSnowPending_usesKarWording() {
        val hours = (0 until 12).map { i -> if (i == 3) hour(i, prob = 80, mm = 2.0, code = 71) else hour(i) }
        val now = nowAt(LocalDateTime.of(2026, 12, 29, 14, 30))
        val content = LiveWeatherFormat.build(forecast(hours), "İstanbul", Settings(rainThresholdPercent = 50), now)
        assertEquals("İstanbul · Parçalı bulutlu · Kar bekleniyor", content.title)
        assertTrue(content.text.contains("Kar bekleniyor"))
        assertNull(content.rainClock)
        assertEquals(LiveWeatherProgressMode.TEMPERATURE_RANGE, content.progressMode)
    }

    @Test
    fun build_deviceClockBehindServer_hidesFutureDatedCountdown() {
        // Cihaz saati sunucudan 2 saat geride: geri sayım güvenilmez, gösterilmez.
        val hours = (0 until 12).map { i -> if (i == 3) hour(i, prob = 70, mm = 1.2, code = 61) else hour(i) }
        val now = nowAt(LocalDateTime.of(2026, 12, 29, 10, 30))
        val content = LiveWeatherFormat.build(forecast(hours), "İstanbul", Settings(rainThresholdPercent = 50), now)
        assertEquals("İstanbul · Parçalı bulutlu · Yağmur bekleniyor", content.title)
        assertNull(content.rainClock)
        assertNull(content.rainEtaMinutes)
        assertEquals("14°", content.shortCriticalText)
        assertEquals(LiveWeatherProgressMode.TEMPERATURE_RANGE, content.progressMode)
        assertFalse(content.text.contains("Yağışa"))
    }

    @Test
    fun build_veryOldCacheWithoutFutureData_doesNotClaimDry() {
        // 24 saatten eski önbellekte gelecek saatlik veri yok: "Yağış yok" denmez, sade başlık.
        val hours = (0 until 12).map { hour(it) }
        val now = nowAt(LocalDateTime.of(2026, 12, 30, 12, 30))
        val content = LiveWeatherFormat.build(forecast(hours), "İstanbul", Settings(rainThresholdPercent = 50), now)
        assertEquals("İstanbul · Parçalı bulutlu", content.title)
        assertNull(content.rainClock)
        assertNull(content.rainEtaMinutes)
        assertEquals(LiveWeatherProgressMode.TEMPERATURE_RANGE, content.progressMode)
        assertFalse(content.text.contains("Yağmur"))
        assertFalse(content.text.contains("Yağış"))
    }

    @Test
    fun countdownSafe_usesNinetyMinuteSkewBoundaryForBothDirections() {
        val hours = (0 until 12).map { i -> if (i == 3) hour(i, prob = 70, mm = 1.2, code = 61) else hour(i) }
        val f = forecast(hours)
        assertTrue(LiveWeatherFormat.isCountdownSafe(f, anchorNow))
        assertTrue(LiveWeatherFormat.isCountdownSafe(f, anchorNow + 89 * 60_000L))
        assertFalse(LiveWeatherFormat.isCountdownSafe(f, anchorNow + 91 * 60_000L))
        assertTrue(LiveWeatherFormat.isCountdownSafe(f, anchorNow - 89 * 60_000L))
        assertFalse(LiveWeatherFormat.isCountdownSafe(f, anchorNow - 91 * 60_000L))

        // 89 dk ileri: güvenli, 15:00 yağışına 61 dk (14:00 → 15:00) kalır.
        val safe = LiveWeatherFormat.findUpcomingRain(f, Settings(rainThresholdPercent = 50), anchorNow + 89 * 60_000L)
        assertNotNull(safe)
        assertTrue(safe!!.countdownSafe)
        assertEquals(61L, safe.minutesUntil)

        // 91 dk ileri: güvenli değil; bilgi yine bulunur ama geri sayım gizlenir.
        val unsafe = LiveWeatherFormat.findUpcomingRain(f, Settings(rainThresholdPercent = 50), anchorNow + 91 * 60_000L)
        assertNotNull(unsafe)
        assertFalse(unsafe!!.countdownSafe)
        val content = LiveWeatherFormat.build(
            f, "İstanbul", Settings(rainThresholdPercent = 50), anchorNow + 91 * 60_000L
        )
        assertEquals("İstanbul · Parçalı bulutlu · Yağmur bekleniyor", content.title)
        assertNull(content.rainEtaMinutes)
        assertEquals(LiveWeatherProgressMode.TEMPERATURE_RANGE, content.progressMode)
    }

    @Test
    fun build_extremeDeviceClockValuesDoNotCrashOrFakeCountdown() {
        val hours = (0 until 12).map { i -> if (i == 3) hour(i, prob = 70, mm = 1.2, code = 61) else hour(i) }
        for (now in listOf(Long.MIN_VALUE, Long.MAX_VALUE, 0L, -1L)) {
            val content = LiveWeatherFormat.build(
                forecast(hours), "İstanbul", Settings(rainThresholdPercent = 50), now
            )
            assertNull("now=$now", content.rainClock)
            assertNull("now=$now", content.rainEtaMinutes)
            assertEquals(LiveWeatherProgressMode.TEMPERATURE_RANGE, content.progressMode)
            assertTrue(content.progress in 0..content.progressMax)
            assertTrue(content.shortCriticalText.length <= 7)
        }
    }
}
