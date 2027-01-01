package com.lyldz.rasit

import com.lyldz.rasit.alerts.LiveWeatherFormat
import com.lyldz.rasit.alerts.LiveWeatherNotification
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

class LiveWeatherProgressTest {

    private val hourFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:00")
    private val minuteFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")
    private val baseHour = LocalDateTime.of(2026, 12, 29, 12, 0)
    private val baseTime = LocalDateTime.of(2026, 12, 29, 12, 30)
    private val offset = ZoneOffset.ofHours(3)
    private val anchorNow = nowAt("2026-12-29T12:30")

    /** Cihaz saati: verilen yerel `current.time` anı (+03:00) epoch ms. */
    private fun nowAt(localIso: String): Long =
        LocalDateTime.parse(localIso).toEpochSecond(offset) * 1000L

    private fun hour(
        index: Int,
        temp: Double = 14.0,
        prob: Int? = 0,
        mm: Double? = 0.0,
        code: Int? = 2
    ): HourlyPoint = HourlyPoint(
        time = baseHour.plusHours(index.toLong()).format(hourFormatter),
        temperatureC = temp,
        precipitationProbability = prob,
        precipitationMm = mm,
        weatherCode = code,
        uvIndex = 1.0,
        humidityPercent = 60,
        windSpeedKmh = 8.0,
        windGustsKmh = 12.0,
        isDay = true
    )

    private fun minutes(
        offsetMinutes: Long,
        mm: Double?,
        prob: Int?,
        code: Int? = null
    ): Minutely15Point = Minutely15Point(
        time = baseTime.plusMinutes(offsetMinutes).format(minuteFormatter),
        precipitationMm = mm,
        precipitationProbability = prob,
        weatherCode = code
    )

    private fun forecast(
        hours: List<HourlyPoint>,
        minutely: List<Minutely15Point>? = null,
        currentTime: String = "2026-12-29T12:30",
        currentTemp: Double = 14.0,
        daily: List<DailyPoint> = listOf(daily())
    ): Forecast = Forecast(
        timezone = "Europe/Istanbul",
        utcOffsetSeconds = 10800,
        fetchedAt = 1_800_000_000_000L,
        latitude = 41.0,
        longitude = 29.0,
        current = CurrentWeather(
            time = currentTime,
            temperatureC = currentTemp,
            apparentTemperatureC = currentTemp - 2.0,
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
        daily = daily,
        minutely15 = minutely
    )

    private fun daily(
        minC: Double? = 8.0,
        maxC: Double? = 18.0
    ) = DailyPoint(
        date = "2026-12-29",
        weatherCode = 2,
        tempMaxC = maxC,
        tempMinC = minC,
        precipitationSumMm = 1.2,
        precipitationProbabilityMax = 70,
        sunrise = "2026-12-29T08:20",
        sunset = "2026-12-29T17:40",
        uvIndexMax = 2.0,
        windMaxKmh = 15.0,
        windGustsMaxKmh = 25.0
    )

    private fun dryHours() = (0 until 12).map { hour(it) }

    private val settings = Settings(rainThresholdPercent = 50)

    // ------------------------------------------------------------------ Yağış geri sayımı

    @Test
    fun rainCountdown_hourlyRainSetsEtaProgressAndImminentChip() {
        // 12:30 → 13:00: 30 dk sonra yağış.
        val imminent = (0 until 12).map { index ->
            if (index == 1) hour(index, prob = 70, mm = 1.2, code = 61) else hour(index)
        }
        val content = LiveWeatherFormat.build(forecast(imminent), "İstanbul", settings, now = anchorNow)
        assertEquals("İstanbul · Parçalı bulutlu · Yağış 13:00", content.title)
        assertEquals("13:00", content.rainClock)
        assertEquals(70, content.rainProbability)
        assertEquals(30L, content.rainEtaMinutes)
        assertEquals(LiveWeatherProgressMode.RAIN_COUNTDOWN, content.progressMode)
        assertEquals(92, content.progress)
        assertEquals("13:00", content.shortCriticalText)
        assertTrue(content.shortCriticalText.length <= 7)
        assertTrue(content.text.contains("Yağış 13:00 · %70"))
        assertFalse(content.text.contains("Yağışa"))

        // 12:30 → 14:00: 90 dk sonra yağış; çip bir saatin üstünde sıcaklığa döner.
        val later = (0 until 12).map { index ->
            if (index == 2) hour(index, prob = 80, mm = 2.0, code = 63) else hour(index)
        }
        val laterContent = LiveWeatherFormat.build(forecast(later), "İstanbul", settings, now = anchorNow)
        assertEquals(90L, laterContent.rainEtaMinutes)
        assertEquals(LiveWeatherProgressMode.RAIN_COUNTDOWN, laterContent.progressMode)
        assertEquals(75, laterContent.progress)
        assertEquals("14°", laterContent.shortCriticalText)
        assertTrue(laterContent.text.contains("Yağış 14:00 · %80"))
        assertFalse(laterContent.text.contains("Yağışa"))
    }

    @Test
    fun rainCountdown_oneHourBoundaryShowsShortHourChip() {
        // 12:00 → 13:00 tam 60 dk.
        val hours = (0 until 12).map { index ->
            if (index == 1) hour(index, prob = 80, mm = 1.0, code = 61) else hour(index)
        }
        val content = LiveWeatherFormat.build(
            forecast(hours, currentTime = "2026-12-29T12:00"),
            "Ankara",
            settings,
            now = nowAt("2026-12-29T12:00")
        )
        assertEquals(60L, content.rainEtaMinutes)
        assertEquals(LiveWeatherProgressMode.RAIN_COUNTDOWN, content.progressMode)
        assertEquals(83, content.progress)
        assertEquals("13:00", content.shortCriticalText)
        assertTrue(content.shortCriticalText.length <= 7)
        assertEquals("Ankara · Parçalı bulutlu · Yağış 13:00", content.title)
        assertFalse(content.text.contains("Yağışa"))
    }

    @Test
    fun rainCountdown_minutely15IsPreferredOverHourlyForecast() {
        val hours = (0 until 12).map { index ->
            if (index == 3) hour(index, prob = 70, mm = 1.2, code = 61) else hour(index)
        }
        val minutely = listOf(
            minutes(0, 0.0, 0, 3),
            minutes(15, 0.4, 80, 61),
            minutes(30, 1.0, 90, 61)
        )
        val f = forecast(hours, minutely = minutely)
        val rain = LiveWeatherFormat.findUpcomingRain(f, settings, now = anchorNow)
        assertNotNull(rain)
        assertTrue(rain!!.fromMinutely15)
        assertEquals("2026-12-29T12:45", rain.startTime)
        assertEquals(15L, rain.minutesUntil)
        assertEquals(90, rain.probability)

        val content = LiveWeatherFormat.build(f, "İstanbul", settings, now = anchorNow)
        assertEquals("İstanbul · Parçalı bulutlu · Yağış 12:45", content.title)
        assertEquals("12:45", content.rainClock)
        assertEquals(90, content.rainProbability)
        assertEquals(15L, content.rainEtaMinutes)
        assertEquals(LiveWeatherProgressMode.RAIN_COUNTDOWN, content.progressMode)
        assertEquals(96, content.progress)
        assertEquals("12:45", content.shortCriticalText)
        assertTrue(content.text.contains("Yağış 12:45 · %90"))
        assertFalse(content.text.contains("Yağışa"))

        // Yağış tam şu an başlıyorsa ilerleyiş 100 ve kısa çip sabit saati ("12:30") gösterir.
        val nowRain = forecast(
            hours,
            minutely = listOf(minutes(0, 0.6, 80, 61))
        )
        val nowContent = LiveWeatherFormat.build(nowRain, "İstanbul", settings, now = anchorNow)
        assertEquals(0L, nowContent.rainEtaMinutes)
        assertEquals(LiveWeatherProgressMode.RAIN_COUNTDOWN, nowContent.progressMode)
        assertEquals(100, nowContent.progress)
        assertEquals("12:30", nowContent.shortCriticalText)
        assertTrue(nowContent.shortCriticalText.length <= 7)
        assertTrue(nowContent.text.contains("Yağış 12:30"))
    }

    @Test
    fun minutely15_dryInvalidOrBelowThresholdFallsBackSafely() {
        val hoursWithHourlyRain = (0 until 12).map { index ->
            if (index == 1) hour(index, prob = 70, mm = 1.2, code = 61) else hour(index)
        }
        // Geçersiz zaman, NaN/negatif mm, aralık dışı olasılık ve kuru noktalar yok sayılır.
        val invalidMinutely = listOf(
            Minutely15Point("gecersiz", 1.0, 90, 61),
            minutes(15, Double.NaN, 150, 3),
            minutes(15, -1.0, 90, null),
            minutes(15, 0.0, 150, 3),
            minutes(15, 0.0, 0, 3),
            minutes(30, 0.0, 0, 3)
        )
        val fallback = LiveWeatherFormat.build(
            forecast(hoursWithHourlyRain, minutely = invalidMinutely),
            "İstanbul",
            settings,
            now = anchorNow
        )
        assertEquals("13:00", fallback.rainClock)
        assertEquals(30L, fallback.rainEtaMinutes)
        assertEquals(LiveWeatherProgressMode.RAIN_COUNTDOWN, fallback.progressMode)
        assertFalse(fallback.title.contains("12:45"))

        // Eşik altındaki 15 dakikalık olasılık yağış sayılmaz; saatlik de kuruysa sıcaklık moduna düşer.
        val belowThreshold = listOf(minutes(15, 1.2, 40, 61))
        val dryContent = LiveWeatherFormat.build(
            forecast(dryHours(), minutely = belowThreshold),
            "İstanbul",
            settings,
            now = anchorNow
        )
        assertEquals("İstanbul · Parçalı bulutlu · Yağış yok", dryContent.title)
        assertNull(dryContent.rainClock)
        assertNull(dryContent.rainEtaMinutes)
        assertEquals(LiveWeatherProgressMode.TEMPERATURE_RANGE, dryContent.progressMode)
        assertEquals(60, dryContent.progress)
        assertEquals("14°", dryContent.shortCriticalText)
        assertFalse(dryContent.text.contains("Yağışa"))

        // Olasılık yoksa mm kanıtı yeterlidir; yüzde uydurulmaz.
        val mmOnly = forecast(
            dryHours(),
            minutely = listOf(minutes(20, 0.5, null, null))
        )
        val mmContent = LiveWeatherFormat.build(mmOnly, "İstanbul", settings, now = anchorNow)
        assertEquals("12:50", mmContent.rainClock)
        assertEquals(20L, mmContent.rainEtaMinutes)
        assertNull(mmContent.rainProbability)
        assertEquals(LiveWeatherProgressMode.RAIN_COUNTDOWN, mmContent.progressMode)
        assertEquals("12:50", mmContent.shortCriticalText)
        assertTrue(mmContent.text.contains("Yağış 12:50"))
        assertFalse(mmContent.text.contains("%"))
        assertFalse(mmContent.text.contains("Yağışa"))
    }

    // ------------------------------------------------------------------ Kısa metin ve güvenlik

    @Test
    fun shortCriticalText_alwaysAtMostSevenCharacters() {
        val extremeTemperatures = listOf(
            Double.NaN,
            Double.POSITIVE_INFINITY,
            Double.NEGATIVE_INFINITY,
            -1e19,
            -40.0,
            -3.4,
            0.0,
            14.0,
            41.7,
            1e19
        )
        for (temp in extremeTemperatures) {
            for (unit in TempUnit.values()) {
                val short = LiveWeatherFormat.shortText(temp, unit)
                assertTrue("$temp $unit -> '$short'", short.isNotEmpty())
                assertTrue("$temp $unit -> '$short'", short.length <= 7)
                assertTrue(short.codePointCount(0, short.length) <= 7)
            }
        }
        assertEquals("—", LiveWeatherFormat.shortText(Double.NaN, TempUnit.CELSIUS))
        assertEquals("—", LiveWeatherFormat.shortText(Double.POSITIVE_INFINITY, TempUnit.CELSIUS))

        val longUnicode = "🌧️🌧️🌧️ Sıcaklık uzun metin"
        val truncated = LiveWeatherFormat.truncateShortText(longUnicode)
        assertTrue(truncated.length <= 7)
        assertTrue(truncated.codePointCount(0, truncated.length) <= 7)
        assertEquals("—", LiveWeatherFormat.truncateShortText("   "))
        assertEquals("", LiveWeatherFormat.truncateShortText("abc", 0))
        assertEquals("abc", LiveWeatherFormat.truncateShortText("abc", 7))

        val countdownCases = mapOf(
            0L to "Şimdi",
            1L to "1 dk",
            20L to "20 dk",
            59L to "59 dk",
            60L to "1 sa",
            119L to "1 sa",
            120L to "2 sa",
            359L to "5 sa",
            360L to "6 sa",
            10_000L to "6 gün"
        )
        for ((minutes, expected) in countdownCases) {
            val text = LiveWeatherFormat.countdownShortText(minutes)
            assertEquals(expected, text)
            assertTrue("$minutes -> '$text'", text.length <= 7)
            assertTrue(text.codePointCount(0, text.length) <= 7)
        }

        // Uç sıcaklıkta bile build çıktısı çökmeden ≤ 7 karakter kalır.
        val noDailyNoRain = forecast(
            dryHours(),
            currentTemp = 1e19,
            daily = emptyList()
        )
        val content = LiveWeatherFormat.build(noDailyNoRain, "İstanbul", settings, now = anchorNow)
        assertTrue(content.shortCriticalText.length <= 7)
        assertTrue(content.shortCriticalText.codePointCount(0, content.shortCriticalText.length) <= 7)
    }

    // ------------------------------------------------------------------ İlerleyiş hesapları

    @Test
    fun progressForRainCountdown_isClampedAndSafe() {
        assertNull(LiveWeatherFormat.progressForRainCountdown(null))
        assertNull(LiveWeatherFormat.progressForRainCountdown(-1L))
        assertEquals(100, LiveWeatherFormat.progressForRainCountdown(0L))
        assertEquals(96, LiveWeatherFormat.progressForRainCountdown(15L))
        assertEquals(92, LiveWeatherFormat.progressForRainCountdown(30L))
        assertEquals(83, LiveWeatherFormat.progressForRainCountdown(60L))
        assertEquals(58, LiveWeatherFormat.progressForRainCountdown(150L))
        assertEquals(0, LiveWeatherFormat.progressForRainCountdown(360L))
        assertEquals(0, LiveWeatherFormat.progressForRainCountdown(1000L))
        assertEquals(0, LiveWeatherFormat.progressForRainCountdown(Long.MAX_VALUE))
        assertNull(LiveWeatherFormat.progressForRainCountdown(Long.MIN_VALUE))
        for (minutes in listOf(0L, 1L, 15L, 60L, 150L, 359L, 360L, 10_000L)) {
            val progress = LiveWeatherFormat.progressForRainCountdown(minutes)!!
            assertTrue(progress in 0..LiveWeatherFormat.PROGRESS_MAX)
        }
        assertEquals(0, LiveWeatherFormat.clampProgress(-5))
        assertEquals(100, LiveWeatherFormat.clampProgress(150))
    }

    @Test
    fun progressForTemperatureRange_handlesNonFiniteAndClamps() {
        assertEquals(60, LiveWeatherFormat.progressForTemperatureRange(14.0, 8.0, 18.0))
        assertEquals(0, LiveWeatherFormat.progressForTemperatureRange(-20.0, -20.0, 40.0))
        assertEquals(100, LiveWeatherFormat.progressForTemperatureRange(100.0, -20.0, 40.0))
        assertEquals(50, LiveWeatherFormat.progressForTemperatureRange(14.0, 14.0, 14.0))
        assertEquals(50, LiveWeatherFormat.progressForTemperatureRange(14.0, 18.0, 8.0))
        assertEquals(50, LiveWeatherFormat.progressForTemperatureRange(Double.NaN, 8.0, 18.0))
        assertEquals(50, LiveWeatherFormat.progressForTemperatureRange(14.0, Double.NaN, 18.0))
        assertEquals(50, LiveWeatherFormat.progressForTemperatureRange(14.0, 8.0, Double.POSITIVE_INFINITY))
        assertEquals(50, LiveWeatherFormat.progressForTemperatureRange(Double.POSITIVE_INFINITY, 8.0, 18.0))
        assertEquals(50, LiveWeatherFormat.progressForTemperatureRange(14.0, null, null))
        // Aşırı büyük değerlerde taşma sonlu aralığa/kenara güvenle kenetlenir.
        val huge = LiveWeatherFormat.progressForTemperatureRange(Double.MAX_VALUE, 0.0, 1.0)
        assertTrue(huge in 0..LiveWeatherFormat.PROGRESS_MAX)
        val negativeHuge = LiveWeatherFormat.progressForTemperatureRange(-Double.MAX_VALUE, 0.0, 1.0)
        assertTrue(negativeHuge in 0..LiveWeatherFormat.PROGRESS_MAX)
        assertEquals(100, LiveWeatherFormat.progressForTemperatureRange(null, null, null, 150))
        assertEquals(0, LiveWeatherFormat.progressForTemperatureRange(null, null, null, -10))
    }

    @Test
    fun build_nonFiniteTemperaturesAndEmptyDataDoNotCrash() {
        // Günlük veri yok, güncel sıcaklık NaN: ilerleyiş 50'ye düşer, kısa metin "—".
        val nanCurrent = forecast(
            dryHours(),
            currentTemp = Double.NaN,
            daily = listOf(daily(minC = Double.NaN, maxC = Double.NaN))
        )
        val nanContent = LiveWeatherFormat.build(nanCurrent, "İstanbul", settings, now = anchorNow)
        assertEquals(LiveWeatherProgressMode.TEMPERATURE_RANGE, nanContent.progressMode)
        assertEquals(50, nanContent.progress)
        assertEquals("—", nanContent.shortCriticalText)
        assertTrue(nanContent.text.contains("Hissedilen —"))
        assertTrue(nanContent.progress in 0..nanContent.progressMax)

        // Tamamen boş saatlik + günlük listesi: çökmeden sıcaklık moduna düşer.
        val empty = forecast(
            emptyList(),
            daily = emptyList()
        )
        val emptyContent = LiveWeatherFormat.build(empty, "İstanbul", settings, now = anchorNow)
        assertEquals("İstanbul · Parçalı bulutlu · Yağış yok", emptyContent.title)
        assertEquals(LiveWeatherProgressMode.TEMPERATURE_RANGE, emptyContent.progressMode)
        assertEquals(50, emptyContent.progress)
        assertEquals("14°", emptyContent.shortCriticalText)

        // Saatlik sıcaklık/prob/mm değerleri NaN/Infinity olsa da çökmez.
        val badHours = (0 until 6).map { index ->
            hour(index, temp = Double.NaN, prob = null, mm = Double.NaN, code = null)
        }
        val badContent = LiveWeatherFormat.build(
            forecast(badHours, daily = listOf(daily(minC = 10.0, maxC = 20.0))),
            "İstanbul",
            settings,
            now = anchorNow
        )
        // Güncel sıcaklık 14° ve günlük aralık 10..20 geçerli olduğundan %40; saatlik NaN'lar çökertmez.
        assertEquals(40, badContent.progress)
        assertEquals(LiveWeatherProgressMode.TEMPERATURE_RANGE, badContent.progressMode)
    }

    // ------------------------------------------------------------------ Bayat veri / cihaz saati (P1-01)

    @Test
    fun staleCache_rainFallbackKeepsTemperatureProgressMode() {
        // Veri 12:30'dan 2 saat eski; 15:00 yağışı için geri sayım yok, çubuk sıcaklık modunda.
        val hours = (0 until 12).map { index ->
            if (index == 3) hour(index, prob = 70, mm = 1.2, code = 61) else hour(index)
        }
        val minutely = listOf(
            minutes(15, 0.5, 80, 61),
            minutes(30, 1.0, 90, 61)
        )
        val now = nowAt("2026-12-29T14:30")
        val content = LiveWeatherFormat.build(
            forecast(hours, minutely = minutely), "İstanbul", settings, now = now
        )
        assertEquals("İstanbul · Parçalı bulutlu · Yağmur bekleniyor", content.title)
        assertEquals(LiveWeatherProgressMode.TEMPERATURE_RANGE, content.progressMode)
        assertEquals(60, content.progress)
        assertEquals("14°", content.shortCriticalText)
        assertNull(content.rainEtaMinutes)
        assertNull(content.rainClock)
        assertNull(content.rainProbability)
        assertTrue(content.text.contains("Yağmur bekleniyor"))
        assertFalse(content.text.contains("Yağışa"))
        assertFalse(content.text.contains("12:45"))
        assertFalse(content.text.contains("%"))
    }

    @Test
    fun freshCache_afterStaleRecoversCountdownMode() {
        val hours = (0 until 12).map { index ->
            if (index == 1) hour(index, prob = 70, mm = 1.2, code = 61) else hour(index)
        }
        val minutely = listOf(
            minutes(0, 0.0, 0, 3),
            minutes(15, 0.4, 80, 61)
        )
        // 12:30 verisi, cihaz saati 12:31 → taze: geri sayım 14 dk, çubuk yağış modunda.
        val now = nowAt("2026-12-29T12:31")
        val content = LiveWeatherFormat.build(
            forecast(hours, minutely = minutely), "İstanbul", settings, now = now
        )
        assertEquals("İstanbul · Parçalı bulutlu · Yağış 12:45", content.title)
        assertEquals(14L, content.rainEtaMinutes)
        assertEquals(LiveWeatherProgressMode.RAIN_COUNTDOWN, content.progressMode)
        assertEquals(96, content.progress)
        assertEquals("12:45", content.shortCriticalText)
        assertFalse(content.text.contains("Yağışa"))
    }

    // ------------------------------------------------------------------ HyperOS 3 / API 36 dalları

    @Test
    fun promotedApiFlags_coverApi36And361PlusBranches() {
        // Build.VERSION_CODES_FULL.BAKLAVA = 3_600_000 (Android 16 / 36.0)
        // Build.VERSION_CODES_FULL.BAKLAVA_1 = 3_600_001 (Android 16 QPR / 17 / 36.1+)
        val api36 = LiveWeatherNotification.promotedApiFlags(3_600_000)
        assertTrue(api36.colorized)
        assertTrue(api36.useLegacyExtra)
        assertFalse(api36.requestPromotedOngoing)

        val api36Qpr = LiveWeatherNotification.promotedApiFlags(3_600_001)
        assertFalse(api36Qpr.colorized)
        assertFalse(api36Qpr.useLegacyExtra)
        assertTrue(api36Qpr.requestPromotedOngoing)

        val api37 = LiveWeatherNotification.promotedApiFlags(3_700_001)
        assertFalse(api37.colorized)
        assertFalse(api37.useLegacyExtra)
        assertTrue(api37.requestPromotedOngoing)

        val before36 = LiveWeatherNotification.promotedApiFlags(3_599_999)
        assertTrue(before36.colorized)
        assertTrue(before36.useLegacyExtra)
        assertFalse(before36.requestPromotedOngoing)

        assertEquals(
            "android.requestPromotedOngoing",
            LiveWeatherNotification.EXTRA_REQUEST_PROMOTED_ONGOING
        )
    }
}
