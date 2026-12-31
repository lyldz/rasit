package com.lyldz.rasit

import com.lyldz.rasit.alerts.BannerDestination
import com.lyldz.rasit.alerts.BannerLevel
import com.lyldz.rasit.alerts.RainProbabilitySource
import com.lyldz.rasit.alerts.RainSignal
import com.lyldz.rasit.alerts.RainSignalSource
import com.lyldz.rasit.alerts.WeatherAlertEvaluator
import com.lyldz.rasit.alerts.WeatherBannerIcon
import com.lyldz.rasit.alerts.WeatherBannerKind
import com.lyldz.rasit.data.model.AirQuality
import com.lyldz.rasit.data.model.CurrentWeather
import com.lyldz.rasit.data.model.DailyPoint
import com.lyldz.rasit.data.model.Forecast
import com.lyldz.rasit.data.model.HourlyPoint
import com.lyldz.rasit.data.model.Minutely15Point
import com.lyldz.rasit.data.model.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

class RainSignalAndBannerTest {

    private val now = 1_800_000_000_000L
    private val baseTime = LocalDateTime.of(2026, 12, 29, 8, 0)
    private val formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")

    private fun iso(minutesFromBase: Long): String =
        baseTime.plusMinutes(minutesFromBase).format(formatter)

    private fun hour(
        time: String,
        temp: Double = 10.0,
        prob: Int? = 0,
        mm: Double? = 0.0,
        code: Int? = 3,
        uv: Double? = 0.5,
        gust: Double? = 5.0
    ) = HourlyPoint(
        time = time,
        temperatureC = temp,
        precipitationProbability = prob,
        precipitationMm = mm,
        weatherCode = code,
        uvIndex = uv,
        humidityPercent = 60,
        windSpeedKmh = 5.0,
        windGustsKmh = gust,
        isDay = true
    )

    private fun minutely(
        time: String,
        mm: Double?,
        prob: Int?,
        code: Int? = null
    ) = Minutely15Point(time, mm, prob, code)

    private fun daily(
        date: String = "2026-12-29",
        tempMin: Double = 5.0,
        tempMax: Double = 15.0,
        uvMax: Double = 1.0,
        code: Int? = 3
    ) = DailyPoint(
        date = date,
        weatherCode = code,
        tempMaxC = tempMax,
        tempMinC = tempMin,
        precipitationSumMm = 0.0,
        precipitationProbabilityMax = 0,
        sunrise = "${date}T08:00",
        sunset = "${date}T17:30",
        uvIndexMax = uvMax,
        windMaxKmh = 10.0,
        windGustsMaxKmh = 15.0
    )

    private fun forecast(
        hours: List<HourlyPoint> = defaultHours(),
        minutely: List<Minutely15Point>? = null,
        currentTime: String = iso(30),
        currentTemp: Double = 10.0,
        currentCode: Int = 3,
        currentPrecip: Double = 0.0,
        daily: List<DailyPoint> = listOf(daily()),
        fetchedAt: Long = now
    ) = Forecast(
        timezone = "Europe/Istanbul",
        utcOffsetSeconds = 10800,
        fetchedAt = fetchedAt,
        latitude = 41.0,
        longitude = 29.0,
        current = CurrentWeather(
            time = currentTime,
            temperatureC = currentTemp,
            apparentTemperatureC = currentTemp - 1.0,
            humidityPercent = 60,
            precipitationMm = currentPrecip,
            weatherCode = currentCode,
            cloudCoverPercent = 40,
            pressureHpa = 1015.0,
            windSpeedKmh = 8.0,
            windGustsKmh = 10.0,
            windDirectionDeg = 180,
            isDay = true,
            dewPointC = currentTemp - 3.0
        ),
        hourly = hours,
        daily = daily,
        minutely15 = minutely
    )

    private fun defaultHours(): List<HourlyPoint> = listOf(
        hour(iso(0)),
        hour(iso(60)),
        hour(iso(120)),
        hour(iso(180))
    )

    private fun airQuality(
        aqi: Int,
        time: String = iso(0),
        alder: Double? = null,
        birch: Double? = null,
        grass: Double? = null,
        mugwort: Double? = null,
        olive: Double? = null,
        ragweed: Double? = null
    ) = AirQuality(
        time = time,
        europeanAqi = aqi,
        pm25 = 10.0,
        pm10 = 20.0,
        ozone = 30.0,
        nitrogenDioxide = 10.0,
        alderPollen = alder,
        birchPollen = birch,
        grassPollen = grass,
        mugwortPollen = mugwort,
        olivePollen = olive,
        ragweedPollen = ragweed
    )

    private val settings = Settings(rainThresholdPercent = 50)

    // ------------------------------------------------------------------ RainSignal 2 saatlik pencere

    @Test
    fun rainWindow_includesStartAndExcludesExactTwoHourEnd() {
        val f = forecast(
            minutely = listOf(
                // Başlangıçtan önce: pencere dışı.
                minutely(iso(15), 5.0, 90, 61),
                // Başlangıç anı dahil.
                minutely(iso(30), 0.2, 70, 61),
                // Son geçerli 15 dakikalık dilim (10:15 < 10:30).
                minutely(iso(135), 0.3, 80, 61),
                // Tam 2 saat sonrası (10:30) hariç.
                minutely(iso(150), 9.0, 100, 65)
            )
        )
        val signal = RainSignal.compute(f, settings, now, "İstanbul")
        assertNotNull(signal)
        signal!!
        assertEquals("İstanbul", signal.cityName)
        assertEquals(RainSignalSource.MINUTELY_15, signal.source)
        assertEquals(15, signal.resolutionMinutes)
        assertEquals(iso(30), signal.windowStartTime)
        assertEquals(iso(150), signal.windowEndTime)
        assertEquals(0.5, signal.totalPrecipitationMm!!, 0.0001)
        assertEquals(80, signal.probabilityPercent)
        assertEquals(RainProbabilitySource.MINUTELY_15, signal.probabilitySource)
        assertEquals(iso(30), signal.startTime)
        assertEquals("yağmur", signal.rainType)
        assertEquals(50, signal.thresholdPercent)
        assertEquals(true, signal.meetsThreshold)
        assertTrue(signal.isRainExpected)
        assertFalse(signal.isStale)
        assertEquals(0L, signal.ageMs)
    }

    @Test
    fun rainWindow_hourlyFallbackIncludesStartAndExcludesExactTwoHourEnd() {
        val f = forecast(
            currentTime = iso(0),
            hours = listOf(
                hour(iso(-60), mm = 5.0, prob = 99, code = 61),
                hour(iso(0), mm = 0.4, prob = 60, code = 61),
                hour(iso(60), mm = 0.6, prob = 80, code = 63),
                hour(iso(120), mm = 9.0, prob = 100, code = 65)
            )
        )
        val signal = RainSignal.compute(f, settings, now, "Ankara")
        assertNotNull(signal)
        signal!!
        assertEquals(RainSignalSource.HOURLY, signal.source)
        assertEquals(60, signal.resolutionMinutes)
        assertTrue(signal.usesHourlyFallback)
        assertEquals(iso(0), signal.windowStartTime)
        assertEquals(iso(120), signal.windowEndTime)
        assertEquals(1.0, signal.totalPrecipitationMm!!, 0.0001)
        assertEquals(80, signal.probabilityPercent)
        assertEquals(RainProbabilitySource.HOURLY, signal.probabilitySource)
        assertEquals(iso(0), signal.startTime)
        assertEquals("yağmur", signal.rainType)
        assertTrue(signal.isRainExpected)
    }

    @Test
    fun rainThreshold_appliesOnlyToValidProbabilityAndMmIsNeverConvertedToPercent() {
        // Tam eşik sınırı: 50 >= 50 ve ölçülebilir yağış -> tetiklenir.
        val boundary = RainSignal.compute(
            forecast(minutely = listOf(minutely(iso(30), 1.0, 50, 61))),
            Settings(rainThresholdPercent = 50),
            now,
            "İstanbul"
        )!!
        assertEquals(50, boundary.probabilityPercent)
        assertEquals(true, boundary.meetsThreshold)
        assertTrue(boundary.isRainExpected)

        // Eşiğin bir altı: yüksek mm bile yüzdeye çevrilip eşiği geçemez.
        val below = forecast(minutely = listOf(minutely(iso(30), 12.0, 49, 63)))
        val belowSignal = RainSignal.compute(
            below,
            Settings(rainThresholdPercent = 50),
            now,
            "İstanbul"
        )!!
        assertEquals(49, belowSignal.probabilityPercent)
        assertEquals(false, belowSignal.meetsThreshold)
        assertFalse(belowSignal.isRainExpected)
        assertEquals(12.0, belowSignal.totalPrecipitationMm!!, 0.0001)
        assertNull(
            WeatherAlertEvaluator.bannerDecision(
                forecast = below,
                airQuality = null,
                settings = Settings(rainThresholdPercent = 50),
                now = now,
                cityName = "İstanbul"
            )
        )

        // Olasılık hiç yoksa yüzde alanı null kalır; mm'den %95 gibi bir değer üretilmez.
        val noProbability = forecast(
            minutely = listOf(minutely(iso(30), 12.0, null, 63)),
            hours = listOf(hour(iso(0), prob = null, mm = 0.0, code = 3))
        )
        val noProbabilitySignal = RainSignal.compute(
            noProbability,
            Settings(rainThresholdPercent = 90),
            now,
            "İstanbul"
        )!!
        assertNull(noProbabilitySignal.probabilityPercent)
        assertNull(noProbabilitySignal.probabilitySource)
        assertNull(noProbabilitySignal.meetsThreshold)
        assertEquals(12.0, noProbabilitySignal.totalPrecipitationMm!!, 0.0001)
        assertTrue(noProbabilitySignal.isRainExpected)
        assertFalse(noProbabilitySignal.usesHourlyFallback)
        val banner = WeatherAlertEvaluator.bannerDecision(
            forecast = noProbability,
            airQuality = null,
            settings = Settings(rainThresholdPercent = 90),
            now = now,
            cityName = "İstanbul"
        )
        assertNotNull(banner)
        assertFalse(banner!!.text.contains("%"))
        assertFalse(banner.accessibilityText.contains("%"))
        assertTrue(banner.accessibilityText.contains("yağış"))
    }

    @Test
    fun rainWindow_usesHourlyProbabilityOnlyWhenMeaningfullyOverlappingAndLabelsHourlySource() {
        val f = forecast(
            currentTime = iso(45), // 08:45, pencere [08:45, 10:45)
            minutely = listOf(
                minutely(iso(45), 0.5, null, null),
                minutely(iso(60), 0.5, null, null)
            ),
            hours = listOf(
                // Yalnız 15 dk örtüşür (< 30 dk): anlamlı değil.
                hour(iso(0), prob = 99, mm = 0.0, code = 3),
                // 60 dk örtüşür.
                hour(iso(60), prob = 40, mm = 0.0, code = 3),
                // 45 dk örtüşür.
                hour(iso(120), prob = 85, mm = 0.0, code = 3),
                // Pencere dışı.
                hour(iso(180), prob = 100, mm = 0.0, code = 3)
            )
        )
        val signal = RainSignal.compute(f, Settings(rainThresholdPercent = 50), now, "İzmir")
        assertNotNull(signal)
        signal!!
        assertEquals(RainSignalSource.MINUTELY_15, signal.source)
        assertEquals(15, signal.resolutionMinutes)
        assertEquals(RainProbabilitySource.HOURLY, signal.probabilitySource)
        assertTrue(signal.usesHourlyFallback)
        assertEquals(85, signal.probabilityPercent)
        assertEquals(1.0, signal.totalPrecipitationMm!!, 0.0001)
        assertEquals(iso(45), signal.startTime)
        assertEquals("yağış", signal.rainType)
        assertEquals(true, signal.meetsThreshold)
        assertTrue(signal.isRainExpected)

        val banner = WeatherAlertEvaluator.bannerDecision(
            forecast = f,
            airQuality = null,
            settings = Settings(rainThresholdPercent = 50),
            now = now,
            cityName = "İzmir"
        )
        assertNotNull(banner)
        assertEquals(WeatherBannerKind.RAIN, banner!!.kind)
        assertTrue(banner.text.contains("yağış"))
        assertTrue(banner.text.contains("saatlik"))
        assertTrue(banner.accessibilityText.contains("saatlik tahmin"))
        assertTrue(banner.accessibilityText.contains("08:45"))
        assertTrue(banner.accessibilityText.contains("%85"))
        assertTrue(banner.accessibilityText.contains("1,0 mm"))
    }

    @Test
    fun rainType_usesCodeWhenKnownAndGeneralRainLabelWhenUnknown() {
        fun typeFor(code: Int?): String = RainSignal.compute(
            forecast(minutely = listOf(minutely(iso(30), 0.5, 70, code))),
            settings,
            now,
            "İstanbul"
        )!!.rainType

        assertEquals("yağış", typeFor(null))
        assertEquals("yağmur", typeFor(61))
        assertEquals("kar", typeFor(71))
        assertEquals("gök gürültülü sağanak", typeFor(95))
    }

    @Test
    fun rainWindow_staleForecastIsMarkedStaleAndDroppedFromBanner() {
        val twoHoursAgo = now - 2L * 60L * 60L * 1000L
        val f = forecast(
            minutely = listOf(minutely(iso(30), 1.0, 80, 61)),
            fetchedAt = twoHoursAgo
        )
        val signal = RainSignal.compute(f, settings, now, "İstanbul")!!
        assertTrue(signal.isStale)
        assertEquals(2L * 60L * 60L * 1000L, signal.ageMs)
        assertNull(
            WeatherAlertEvaluator.bannerDecision(
                forecast = f,
                airQuality = null,
                settings = settings,
                now = now,
                cityName = "İstanbul"
            )
        )
    }

    // ------------------------------------------------------------------ BannerDecision

    @Test
    fun bannerDecision_normalDayAndMissingDataReturnNull() {
        val normal = forecast(
            minutely = listOf(
                minutely(iso(30), 0.0, 0, 3),
                minutely(iso(45), 0.0, 0, 3)
            )
        )
        assertNull(
            WeatherAlertEvaluator.bannerDecision(
                forecast = normal,
                airQuality = airQuality(20),
                settings = settings,
                now = now,
                cityName = "İstanbul"
            )
        )
        // Eski önbellek: minutely_15 yok, saatlik tahmin de sakin.
        assertNull(
            WeatherAlertEvaluator.bannerDecision(
                forecast = forecast(minutely = null),
                airQuality = null,
                settings = settings,
                now = now,
                cityName = "İstanbul"
            )
        )
    }

    @Test
    fun bannerDecision_eachConditionTriggersWithTextAccessibilityAndDestination() {
        // Fırtına
        val stormDecision = WeatherAlertEvaluator.bannerDecision(
            forecast = forecast(currentCode = 95),
            airQuality = airQuality(20),
            settings = settings,
            now = now,
            cityName = "İstanbul"
        )
        assertNotNull(stormDecision)
        stormDecision!!
        assertEquals(WeatherBannerKind.STORM, stormDecision.kind)
        assertEquals(WeatherBannerIcon.STORM, stormDecision.icon)
        assertEquals(BannerLevel.CRITICAL, stormDecision.level)
        assertEquals(BannerDestination.ALERTS, stormDecision.destination)
        assertTrue(stormDecision.text.contains("fırtına"))
        assertTrue(stormDecision.accessibilityText.contains("fırtına"))
        assertTrue(stormDecision.accessibilityText.contains("08:30"))

        // Yakın yağış
        val rainDecision = WeatherAlertEvaluator.bannerDecision(
            forecast = forecast(minutely = listOf(minutely(iso(30), 1.2, 80, 61))),
            airQuality = airQuality(20),
            settings = settings,
            now = now,
            cityName = "İstanbul"
        )
        assertNotNull(rainDecision)
        rainDecision!!
        assertEquals(WeatherBannerKind.RAIN, rainDecision.kind)
        assertEquals(WeatherBannerIcon.RAIN, rainDecision.icon)
        assertEquals(BannerLevel.HIGH, rainDecision.level)
        assertEquals(BannerDestination.RADAR, rainDecision.destination)
        assertTrue(rainDecision.text.contains("yağış"))
        assertTrue(rainDecision.accessibilityText.contains("%80"))
        assertTrue(rainDecision.accessibilityText.contains("1,2 mm"))
        assertTrue(rainDecision.accessibilityText.contains("08:30"))

        // Don/kırağı
        val frostDecision = WeatherAlertEvaluator.bannerDecision(
            forecast = forecast(
                hours = listOf(
                    hour(iso(0)),
                    hour(iso(60), temp = -1.0),
                    hour(iso(120)),
                    hour(iso(180))
                )
            ),
            airQuality = airQuality(20),
            settings = settings,
            now = now,
            cityName = "İstanbul"
        )
        assertNotNull(frostDecision)
        frostDecision!!
        assertEquals(WeatherBannerKind.FROST, frostDecision.kind)
        assertEquals(WeatherBannerIcon.FROST, frostDecision.icon)
        assertEquals(BannerLevel.MODERATE, frostDecision.level)
        assertEquals(BannerDestination.HOURLY_FORECAST, frostDecision.destination)
        assertTrue(frostDecision.text.contains("kırağı"))
        assertTrue(frostDecision.accessibilityText.contains("kırağı"))
        assertTrue(frostDecision.accessibilityText.contains("-1°"))

        // Kötü AQI
        val aqiDecision = WeatherAlertEvaluator.bannerDecision(
            forecast = forecast(),
            airQuality = airQuality(75, time = iso(0)),
            settings = settings,
            now = now,
            cityName = "İstanbul"
        )
        assertNotNull(aqiDecision)
        aqiDecision!!
        assertEquals(WeatherBannerKind.BAD_AQI, aqiDecision.kind)
        assertEquals(WeatherBannerIcon.AIR_QUALITY, aqiDecision.icon)
        assertEquals(BannerLevel.MODERATE, aqiDecision.level)
        assertEquals(BannerDestination.AIR_QUALITY, aqiDecision.destination)
        assertTrue(aqiDecision.text.contains("Hava kalitesi"))
        assertTrue(aqiDecision.accessibilityText.contains("75"))
        assertTrue(aqiDecision.accessibilityText.contains("Kötü"))

        // Yüksek UV
        val uvDecision = WeatherAlertEvaluator.bannerDecision(
            forecast = forecast(
                hours = listOf(
                    hour(iso(0)),
                    hour(iso(60), uv = 7.5),
                    hour(iso(120)),
                    hour(iso(180))
                )
            ),
            airQuality = airQuality(20),
            settings = settings,
            now = now,
            cityName = "İstanbul"
        )
        assertNotNull(uvDecision)
        uvDecision!!
        assertEquals(WeatherBannerKind.HIGH_UV, uvDecision.kind)
        assertEquals(WeatherBannerIcon.UV, uvDecision.icon)
        assertEquals(BannerLevel.MODERATE, uvDecision.level)
        assertEquals(BannerDestination.UV_INDEX, uvDecision.destination)
        assertEquals("Yüksek UV", uvDecision.text)
        assertTrue(uvDecision.accessibilityText.contains("7,5"))
        assertTrue(uvDecision.accessibilityText.contains("Yüksek"))
    }

    @Test
    fun bannerDecision_ordersBySeverityAndStartTimeAndDropsConditionsAsTheyClear() {
        val stormHours = listOf(
            hour(iso(0), temp = 10.0, uv = 0.5, code = 3),
            hour(iso(60), temp = -1.0, uv = 7.5, code = 95),
            hour(iso(120), temp = 10.0, uv = 0.5, code = 3),
            hour(iso(180), temp = 10.0, uv = 0.5, code = 3)
        )
        val allFive = forecast(
            hours = stormHours,
            minutely = listOf(minutely(iso(30), 1.0, 80, 61))
        )
        val decision = WeatherAlertEvaluator.bannerDecision(
            forecast = allFive,
            airQuality = airQuality(85, time = iso(0)),
            settings = settings,
            now = now,
            cityName = "İstanbul"
        )
        assertNotNull(decision)
        decision!!
        assertEquals(
            listOf(
                WeatherBannerKind.STORM,
                WeatherBannerKind.RAIN,
                WeatherBannerKind.FROST,
                WeatherBannerKind.BAD_AQI,
                WeatherBannerKind.HIGH_UV
            ),
            decision.ranked.map { it.kind }
        )
        assertEquals(WeatherBannerKind.STORM, decision.primary.kind)
        // Seviye ve başlangıç zamanı sıralaması tutarlı: seviyeler azalmamalı, aynı seviyede
        // öncelik ve erken başlangıç önde olmalı.
        val severities = decision.ranked.map { it.level.severity }
        assertEquals(severities.sortedDescending(), severities)
        val sameLevel = decision.ranked.filter { it.level == BannerLevel.MODERATE }
        assertEquals(
            sameLevel.map { it.priority }.sortedDescending(),
            sameLevel.map { it.priority }
        )

        // Fırtına kalkınca yağış öne geçer.
        val noStorm = allFive.copy(
            hourly = allFive.hourly.map { if (it.weatherCode == 95) it.copy(weatherCode = 61) else it }
        )
        assertEquals(
            WeatherBannerKind.RAIN,
            WeatherAlertEvaluator.bannerDecision(noStorm, airQuality(85), settings, now, "İstanbul")!!.kind
        )

        // Yağış da kalkınca don/kırağı öne geçer.
        val noRain = noStorm.copy(
            minutely15 = listOf(minutely(iso(30), 0.0, 0, 3))
        )
        assertEquals(
            WeatherBannerKind.FROST,
            WeatherAlertEvaluator.bannerDecision(noRain, airQuality(85), settings, now, "İstanbul")!!.kind
        )

        // Don/kırağı kalkınca kötü AQI öne geçer.
        val noFrost = noRain.copy(
            current = noRain.current.copy(temperatureC = 10.0),
            hourly = noRain.hourly.map { it.copy(temperatureC = 10.0) },
            daily = listOf(daily(tempMin = 10.0))
        )
        assertEquals(
            WeatherBannerKind.BAD_AQI,
            WeatherAlertEvaluator.bannerDecision(noFrost, airQuality(85), settings, now, "İstanbul")!!.kind
        )

        // AQI düzelince yüksek UV öne geçer.
        assertEquals(
            WeatherBannerKind.HIGH_UV,
            WeatherAlertEvaluator.bannerDecision(noFrost, airQuality(20), settings, now, "İstanbul")!!.kind
        )

        // UV de kalkınca normal gün -> null.
        val allClear = noFrost.copy(
            hourly = noFrost.hourly.map { it.copy(uvIndex = 0.5) }
        )
        assertNull(
            WeatherAlertEvaluator.bannerDecision(allClear, airQuality(20), settings, now, "İstanbul")
        )
    }

    @Test
    fun bannerDecision_filtersStaleSignalsAndMissingAirQuality() {
        val staleForecast = forecast(
            hours = listOf(hour(iso(60), code = 95)),
            fetchedAt = now - 2L * 60L * 60L * 1000L
        )
        val signals = WeatherAlertEvaluator.collectSignals(
            forecast = staleForecast,
            airQuality = airQuality(85, time = iso(0)),
            settings = settings,
            now = now,
            cityName = "İstanbul"
        )
        assertTrue(signals.isStale)
        assertTrue(signals.storm!!.isStale)
        assertTrue(signals.airQuality!!.isStale)
        assertNull(
            WeatherAlertEvaluator.bannerDecision(
                signals = signals,
                settings = settings
            )
        )

        // Taze tahmin ama 3 saatten eski AQI sinyali gösterilmez.
        assertNull(
            WeatherAlertEvaluator.bannerDecision(
                forecast = forecast(),
                airQuality = airQuality(85, time = iso(-270)),
                settings = settings,
                now = now,
                cityName = "İstanbul"
            )
        )

        // Eksik AQI null ise yok sayılır.
        assertNull(
            WeatherAlertEvaluator.bannerDecision(
                forecast = forecast(),
                airQuality = null,
                settings = settings,
                now = now,
                cityName = "İstanbul"
            )
        )
    }

    @Test
    fun evaluateAll_returnsNotificationsAndSharedBannerDecision() {
        val f = forecast(
            currentCode = 95,
            hours = listOf(
                hour(iso(0), prob = 80, mm = 2.0, code = 95),
                hour(iso(60), prob = 80, mm = 2.0, code = 95)
            )
        )
        val result = WeatherAlertEvaluator.evaluateAll(
            forecast = f,
            airQuality = airQuality(20),
            settings = Settings(rainThresholdPercent = 50),
            state = com.lyldz.rasit.alerts.AlertState(),
            now = now,
            cityName = "İstanbul"
        )
        assertTrue(result.alerts.any { it.kind == com.lyldz.rasit.alerts.AlertKind.RAIN })
        assertTrue(result.alerts.any { it.kind == com.lyldz.rasit.alerts.AlertKind.SEVERE })
        assertNotNull(result.banner)
        assertEquals(WeatherBannerKind.STORM, result.banner!!.kind)
    }

    // ------------------------------------------------------------------ Polen şeridi (#11 ek kriter)

    @Test
    fun bannerDecision_pollenHighTriggersWhenAqiNormalAndLowPollenDoesNot() {
        // AQI normal (20) ama çimen/huş belirgin eşiğin üstünde → POLLEN şeridi.
        val high = WeatherAlertEvaluator.bannerDecision(
            forecast = forecast(),
            airQuality = airQuality(20, grass = 35.0, birch = 24.0),
            settings = settings,
            now = now,
            cityName = "İstanbul"
        )
        assertNotNull(high)
        high!!
        assertEquals(WeatherBannerKind.POLLEN, high.kind)
        assertEquals(WeatherBannerIcon.AIR_QUALITY, high.icon)
        assertEquals(BannerLevel.MODERATE, high.level)
        assertEquals(15, high.primary.priority)
        assertEquals(BannerDestination.AIR_QUALITY, high.destination)
        assertEquals("Polen yüksek", high.text)
        assertTrue(high.accessibilityText.contains("Polen seviyesi yüksek"))
        assertTrue(high.accessibilityText.contains("Çimen 35"))
        assertTrue(high.accessibilityText.contains("Huş 24"))
        assertTrue(high.accessibilityText.contains("tane/m³"))
        assertTrue(high.accessibilityText.contains("Hassas bireyler dışarıda dikkatli olsun"))
        assertEquals(iso(0), high.startTime)

        // Sinyal katmanı da poleni taşır.
        val signals = WeatherAlertEvaluator.collectSignals(
            forecast = forecast(),
            airQuality = airQuality(20, grass = 35.0),
            settings = settings,
            now = now,
            cityName = "İstanbul"
        )
        assertNotNull(signals.pollen)
        val pollenSignal = signals.pollen!!
        assertEquals(listOf("Çimen"), pollenSignal.readings.map { it.name })
        assertFalse(pollenSignal.isStale)

        // Eşik sınırları: çimen/huş/ambrosya 20'de, diğerleri 10'da tetikler.
        val borderline = WeatherAlertEvaluator.bannerDecision(
            forecast = forecast(),
            airQuality = airQuality(
                20,
                grass = 20.0,
                birch = 20.0,
                ragweed = 20.0,
                alder = 10.0,
                olive = 10.0,
                mugwort = 10.0
            ),
            settings = settings,
            now = now,
            cityName = "İstanbul"
        )
        assertNotNull(borderline)
        assertEquals(WeatherBannerKind.POLLEN, borderline!!.kind)
        assertTrue(borderline.accessibilityText.contains("Ambrosya 20"))
        // Diğer türlerin eşiği 10: tek başına kızılağaç 10 tetikler, 9,9 tetiklemez.
        val alderOnly = WeatherAlertEvaluator.bannerDecision(
            forecast = forecast(),
            airQuality = airQuality(20, alder = 10.0),
            settings = settings,
            now = now,
            cityName = "İstanbul"
        )
        assertNotNull(alderOnly)
        assertEquals(WeatherBannerKind.POLLEN, alderOnly!!.kind)
        assertTrue(alderOnly.accessibilityText.contains("Kızılağaç 10"))
        assertNull(
            WeatherAlertEvaluator.bannerDecision(
                forecast = forecast(),
                airQuality = airQuality(20, alder = 9.9),
                settings = settings,
                now = now,
                cityName = "İstanbul"
            )
        )

        // Düşük polende şerit yok.
        assertNull(
            WeatherAlertEvaluator.bannerDecision(
                forecast = forecast(),
                airQuality = airQuality(
                    20,
                    grass = 19.9,
                    birch = 19.9,
                    ragweed = 19.9,
                    alder = 9.9,
                    olive = 9.9,
                    mugwort = 9.9
                ),
                settings = settings,
                now = now,
                cityName = "İstanbul"
            )
        )
        // Polen verisi yoksa veya değerler NaN/negatifse şerit yok.
        assertNull(
            WeatherAlertEvaluator.bannerDecision(
                forecast = forecast(),
                airQuality = airQuality(20),
                settings = settings,
                now = now,
                cityName = "İstanbul"
            )
        )
        assertNull(
            WeatherAlertEvaluator.bannerDecision(
                forecast = forecast(),
                airQuality = airQuality(20, grass = Double.NaN, birch = -5.0, olive = Double.POSITIVE_INFINITY),
                settings = settings,
                now = now,
                cityName = "İstanbul"
            )
        )
    }

    @Test
    fun bannerDecision_badAqiOutranksPollenAndStaleAirQualityDropsBoth() {
        val both = WeatherAlertEvaluator.bannerDecision(
            forecast = forecast(),
            airQuality = airQuality(85, grass = 40.0),
            settings = settings,
            now = now,
            cityName = "İstanbul"
        )
        assertNotNull(both)
        assertEquals(WeatherBannerKind.BAD_AQI, both!!.primary.kind)
        assertEquals(
            listOf(WeatherBannerKind.BAD_AQI, WeatherBannerKind.POLLEN),
            both.ranked.map { it.kind }
        )

        // Bayat tahminde polen de AQI gibi elenir.
        val staleForecast = forecast(fetchedAt = now - 2L * 60L * 60L * 1000L)
        assertNull(
            WeatherAlertEvaluator.bannerDecision(
                forecast = staleForecast,
                airQuality = airQuality(20, grass = 40.0),
                settings = settings,
                now = now,
                cityName = "İstanbul"
            )
        )
        // Taze tahmin ama 3 saatten eski hava kalitesi verisi: polen sinyali de bayat sayılır.
        assertNull(
            WeatherAlertEvaluator.bannerDecision(
                forecast = forecast(),
                airQuality = airQuality(20, time = iso(-270), grass = 40.0),
                settings = settings,
                now = now,
                cityName = "İstanbul"
            )
        )
    }
}
