package com.lyldz.rasit

import com.lyldz.rasit.alerts.AlertKind
import com.lyldz.rasit.alerts.AlertState
import com.lyldz.rasit.alerts.WeatherAlertEvaluator
import com.lyldz.rasit.data.model.CurrentWeather
import com.lyldz.rasit.data.model.Forecast
import com.lyldz.rasit.data.model.HourlyPoint
import com.lyldz.rasit.data.model.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

class WeatherAlertEvaluatorTest {

    private val now = 1_800_000_000_000L

    private val hourFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:00")

    private fun hour(
        index: Int,
        prob: Int? = 0,
        mm: Double = 0.0,
        code: Int? = 3,
        gust: Double? = 5.0
    ): HourlyPoint {
        val time = LocalDateTime.of(2026, 12, 29, 8, 0).plusHours(index.toLong())
        return HourlyPoint(
            time = time.format(hourFormatter),
            temperatureC = 8.0,
            precipitationProbability = prob,
            precipitationMm = mm,
            weatherCode = code,
            uvIndex = 0.5,
            humidityPercent = 70,
            windSpeedKmh = 10.0,
            windGustsKmh = gust,
            isDay = true
        )
    }

    private fun forecast(
        hours: List<HourlyPoint>,
        currentCode: Int = 3,
        currentGust: Double = 10.0,
        currentPrecip: Double = 0.0
    ): Forecast = Forecast(
        timezone = "Europe/Istanbul",
        utcOffsetSeconds = 10800,
        fetchedAt = now,
        latitude = 41.0,
        longitude = 29.0,
        current = CurrentWeather(
            time = "2026-12-29T08:30",
            temperatureC = 8.0,
            apparentTemperatureC = 7.0,
            humidityPercent = 70,
            precipitationMm = currentPrecip,
            weatherCode = currentCode,
            cloudCoverPercent = 60,
            pressureHpa = 1015.0,
            windSpeedKmh = 12.0,
            windGustsKmh = currentGust,
            windDirectionDeg = 200,
            isDay = true,
            dewPointC = 4.0
        ),
        hourly = hours,
        daily = emptyList()
    )

    @Test
    fun rainAboveThreshold_triggersRainAlert() {
        val hours = (0 until 12).map { i ->
            if (i == 2) hour(i, prob = 70, mm = 1.5, code = 61) else hour(i)
        }
        val alerts = WeatherAlertEvaluator.evaluate(
            forecast = forecast(hours),
            settings = Settings(rainThresholdPercent = 50),
            state = AlertState(),
            now = now,
            cityName = "İstanbul"
        )
        assertEquals(1, alerts.size)
        val alert = alerts.first()
        assertEquals(AlertKind.RAIN, alert.kind)
        assertEquals("Yağış uyarısı: İstanbul", alert.title)
        assertTrue(alert.body.contains("%70"))
        assertTrue(alert.body.contains("1,5 mm"))
        assertEquals("rain:2026-12-29T10", alert.signature)
    }

    @Test
    fun rainBelowThresholdOrZeroMm_doesNotTrigger() {
        val below = (0 until 12).map { i -> if (i == 1) hour(i, prob = 40, mm = 2.0, code = 63) else hour(i) }
        assertTrue(
            WeatherAlertEvaluator.evaluate(forecast(below), Settings(rainThresholdPercent = 50), AlertState(), now, "Ankara").isEmpty()
        )
        val dry = (0 until 12).map { i -> if (i == 1) hour(i, prob = 85, mm = 0.0, code = 3) else hour(i) }
        assertTrue(
            WeatherAlertEvaluator.evaluate(forecast(dry), Settings(rainThresholdPercent = 50), AlertState(), now, "Ankara").isEmpty()
        )
        val edge = (0 until 12).map { i -> if (i == 5) hour(i, prob = 90, mm = 0.5, code = 61) else hour(i) }
        val alerts = WeatherAlertEvaluator.evaluate(forecast(edge), Settings(rainThresholdPercent = 90), AlertState(), now, "Ankara")
        assertEquals(1, alerts.size)
        assertEquals(AlertKind.RAIN, alerts.first().kind)
    }

    @Test
    fun rainOutsideSixHourWindow_doesNotTrigger() {
        val hours = (0 until 12).map { i -> if (i == 7) hour(i, prob = 95, mm = 5.0, code = 63) else hour(i) }
        val alerts = WeatherAlertEvaluator.evaluate(forecast(hours), Settings(rainThresholdPercent = 50), AlertState(), now, "İzmir")
        assertTrue(alerts.none { it.kind == AlertKind.RAIN })
    }

    @Test
    fun notificationsDisabled_producesNoAlerts() {
        val hours = (0 until 12).map { i ->
            if (i == 1) hour(i, prob = 90, mm = 3.0, code = 95, gust = 70.0) else hour(i)
        }
        val alerts = WeatherAlertEvaluator.evaluate(
            forecast = forecast(hours, currentCode = 95, currentGust = 70.0),
            settings = Settings(notificationsEnabled = false),
            state = AlertState(),
            now = now,
            cityName = "İstanbul"
        )
        assertTrue(alerts.isEmpty())
    }

    @Test
    fun rainCooldownAndSignaturePreventSpam() {
        val hours = (0 until 12).map { i -> if (i == 2) hour(i, prob = 70, mm = 1.5, code = 61) else hour(i) }
        val f = forecast(hours)
        val settings = Settings(rainThresholdPercent = 50)

        val coolingDown = WeatherAlertEvaluator.evaluate(
            forecast = f,
            settings = settings,
            state = AlertState(lastRainAt = now - 60 * 60 * 1000L, lastRainSignature = "rain:other"),
            now = now,
            cityName = "İstanbul"
        )
        assertTrue(coolingDown.none { it.kind == AlertKind.RAIN })

        val sameSignature = WeatherAlertEvaluator.evaluate(
            forecast = f,
            settings = settings,
            state = AlertState(lastRainAt = now - 4 * 60 * 60 * 1000L, lastRainSignature = "rain:2026-12-29T10"),
            now = now,
            cityName = "İstanbul"
        )
        assertTrue(sameSignature.none { it.kind == AlertKind.RAIN })

        val freshEvent = WeatherAlertEvaluator.evaluate(
            forecast = f,
            settings = settings,
            state = AlertState(lastRainAt = now - 4 * 60 * 60 * 1000L, lastRainSignature = "rain:2026-12-29T07"),
            now = now,
            cityName = "İstanbul"
        )
        assertEquals(1, freshEvent.count { it.kind == AlertKind.RAIN })

        val alerts = WeatherAlertEvaluator.evaluate(f, settings, AlertState(), now, "İstanbul")
        val advanced = WeatherAlertEvaluator.advanceState(AlertState(), alerts, now)
        assertEquals(now, advanced.lastRainAt)
        assertEquals("rain:2026-12-29T10", advanced.lastRainSignature)
        val repeated = WeatherAlertEvaluator.evaluate(f, settings, advanced, now + 1000L, "İstanbul")
        assertTrue(repeated.isEmpty())
    }

    @Test
    fun rainFallbackForNullProbability_usesMmAndWeatherCode() {
        val mmHours = (0 until 12).map { i ->
            if (i == 1) hour(i, prob = null, mm = 1.0, code = 61) else hour(i)
        }
        val mmAlerts = WeatherAlertEvaluator.evaluate(forecast(mmHours), Settings(rainThresholdPercent = 50), AlertState(), now, "İstanbul")
        assertEquals(1, mmAlerts.count { it.kind == AlertKind.RAIN })
        val mmAlert = mmAlerts.first { it.kind == AlertKind.RAIN }
        assertEquals("rain:2026-12-29T09", mmAlert.signature)
        assertTrue(mmAlert.body.contains("%65"))
        assertTrue(mmAlert.body.contains("1,0 mm"))

        val codeHours = (0 until 12).map { i ->
            if (i == 2) hour(i, prob = null, mm = 0.0, code = 61) else hour(i)
        }
        val codeAlerts = WeatherAlertEvaluator.evaluate(forecast(codeHours), Settings(rainThresholdPercent = 50), AlertState(), now, "İstanbul")
        assertEquals(1, codeAlerts.count { it.kind == AlertKind.RAIN })
        val codeBody = codeAlerts.first { it.kind == AlertKind.RAIN }.body
        assertTrue(codeBody.contains("%50"))
        assertFalse(codeBody.contains("0,0 mm"))

        val dryHours = (0 until 12).map { i ->
            if (i == 2) hour(i, prob = null, mm = 0.0, code = 3) else hour(i)
        }
        assertTrue(
            WeatherAlertEvaluator.evaluate(forecast(dryHours), Settings(rainThresholdPercent = 50), AlertState(), now, "İstanbul")
                .none { it.kind == AlertKind.RAIN }
        )

        val highThreshold = WeatherAlertEvaluator.evaluate(
            forecast(mmHours),
            Settings(rainThresholdPercent = 80),
            AlertState(),
            now,
            "İstanbul"
        )
        assertTrue(highThreshold.none { it.kind == AlertKind.RAIN })
    }

    @Test
    fun rainAlert_usesSameHourForProbabilityAndMmAndTransparentFallbackAtHighThreshold() {
        val mixedHours = (0 until 12).map { i ->
            when (i) {
                2 -> hour(i, prob = 70, mm = 0.1, code = 61)
                4 -> hour(i, prob = 20, mm = 12.0, code = 63)
                else -> hour(i)
            }
        }
        val mixedAlerts = WeatherAlertEvaluator.evaluate(
            forecast(mixedHours),
            Settings(rainThresholdPercent = 50),
            AlertState(),
            now,
            "İstanbul"
        )
        val rainAlert = mixedAlerts.first { it.kind == AlertKind.RAIN }
        assertTrue(rainAlert.body.contains("%70"))
        assertTrue(rainAlert.body.contains("0,1 mm"))
        assertFalse(rainAlert.body.contains("12,0 mm"))

        val heavyFallback = (0 until 12).map { i ->
            if (i == 1) hour(i, prob = null, mm = 12.0, code = 63) else hour(i)
        }
        val heavyRain = WeatherAlertEvaluator.evaluate(
            forecast(heavyFallback),
            Settings(rainThresholdPercent = 90),
            AlertState(),
            now,
            "İstanbul"
        ).first { it.kind == AlertKind.RAIN }
        assertTrue(heavyRain.body.contains("%95"))
        assertTrue(heavyRain.body.contains("12,0 mm"))
        assertFalse(heavyRain.body.contains("0,0 mm"))

        val strongCodeFallback = (0 until 12).map { i ->
            if (i == 1) hour(i, prob = null, mm = 0.0, code = 65) else hour(i)
        }
        val strongCodeAlerts = WeatherAlertEvaluator.evaluate(
            forecast(strongCodeFallback),
            Settings(rainThresholdPercent = 90),
            AlertState(),
            now,
            "İstanbul"
        )
        val strongCodeRain = strongCodeAlerts.first { it.kind == AlertKind.RAIN }
        assertTrue(strongCodeRain.body.contains("%90"))
        assertFalse(strongCodeRain.body.contains("0,0 mm"))

        val lightCodeFallback = (0 until 12).map { i ->
            if (i == 1) hour(i, prob = null, mm = 0.0, code = 61) else hour(i)
        }
        assertTrue(
            WeatherAlertEvaluator.evaluate(
                forecast(lightCodeFallback),
                Settings(rainThresholdPercent = 90),
                AlertState(),
                now,
                "İstanbul"
            ).none { it.kind == AlertKind.RAIN }
        )
    }

    @Test
    fun severeWeather_thunderstormHeavyRainAndGust() {
        val stormHours = (0 until 12).map { i -> if (i == 3) hour(i, code = 95) else hour(i) }
        val stormAlerts = WeatherAlertEvaluator.evaluate(forecast(stormHours), Settings(), AlertState(), now, "İstanbul")
        assertEquals(1, stormAlerts.count { it.kind == AlertKind.SEVERE })
        assertTrue(stormAlerts.first { it.kind == AlertKind.SEVERE }.body.contains("fırtına"))

        val disabled = WeatherAlertEvaluator.evaluate(
            forecast(stormHours),
            Settings(severeWeatherEnabled = false),
            AlertState(),
            now,
            "İstanbul"
        )
        assertTrue(disabled.none { it.kind == AlertKind.SEVERE })

        val heavyRain = (0 until 12).map { i -> if (i == 4) hour(i, mm = 12.0, code = 63) else hour(i) }
        val rainAlerts = WeatherAlertEvaluator.evaluate(forecast(heavyRain), Settings(), AlertState(), now, "İstanbul")
        assertEquals(1, rainAlerts.count { it.kind == AlertKind.SEVERE })
        assertTrue(rainAlerts.first { it.kind == AlertKind.SEVERE }.body.contains("Kuvvetli yağış") || rainAlerts.first { it.kind == AlertKind.SEVERE }.body.contains("kuvvetli yağış"))

        val gusty = (0 until 12).map { i -> if (i == 5) hour(i, gust = 60.0) else hour(i) }
        val gustAlerts = WeatherAlertEvaluator.evaluate(forecast(gusty), Settings(), AlertState(), now, "İstanbul")
        assertEquals(1, gustAlerts.count { it.kind == AlertKind.SEVERE })

        val currentGust = WeatherAlertEvaluator.evaluate(
            forecast((0 until 12).map { hour(it) }, currentGust = 58.0),
            Settings(),
            AlertState(),
            now,
            "İstanbul"
        )
        assertEquals(1, currentGust.count { it.kind == AlertKind.SEVERE })

        val calm = (0 until 12).map { hour(it, mm = 1.0, code = 3, gust = 30.0) }
        assertTrue(WeatherAlertEvaluator.evaluate(forecast(calm), Settings(), AlertState(), now, "İstanbul").isEmpty())
    }

    @Test
    fun severeOutsideTwelveHourWindow_doesNotTrigger() {
        val hours = (0 until 24).map { i -> if (i == 13) hour(i, code = 95) else hour(i) }
        val alerts = WeatherAlertEvaluator.evaluate(forecast(hours), Settings(), AlertState(), now, "İstanbul")
        assertTrue(alerts.none { it.kind == AlertKind.SEVERE })
    }

    @Test
    fun severeCooldownAndStateAdvance() {
        val hours = (0 until 12).map { i -> if (i == 2) hour(i, code = 95) else hour(i) }
        val f = forecast(hours)
        val settings = Settings()

        val cooling = WeatherAlertEvaluator.evaluate(
            f,
            settings,
            AlertState(lastSevereAt = now - 60 * 60 * 1000L, lastSevereSignature = "severe:other"),
            now,
            "İstanbul"
        )
        assertTrue(cooling.none { it.kind == AlertKind.SEVERE })

        val same = WeatherAlertEvaluator.evaluate(
            f,
            settings,
            AlertState(lastSevereAt = now - 7 * 60 * 60 * 1000L, lastSevereSignature = "severe:2026-12-29T10"),
            now,
            "İstanbul"
        )
        assertTrue(same.none { it.kind == AlertKind.SEVERE })

        val alerts = WeatherAlertEvaluator.evaluate(f, settings, AlertState(), now, "İstanbul")
        val advanced = WeatherAlertEvaluator.advanceState(AlertState(), alerts, now)
        assertEquals(now, advanced.lastSevereAt)
        assertTrue(advanced.lastSevereSignature!!.startsWith("severe:"))
        assertTrue(WeatherAlertEvaluator.evaluate(f, settings, advanced, now + 2000L, "İstanbul").isEmpty())
        assertFalse(advanced.lastRainSignature != null)
    }

    @Test
    fun severeWeather_usesEventSpecificMessagesAndCurrentHeavyPrecip() {
        fun bodyFor(hours: List<HourlyPoint>): String =
            WeatherAlertEvaluator.evaluate(forecast(hours), Settings(), AlertState(), now, "İstanbul")
                .first { it.kind == AlertKind.SEVERE }
                .body

        val heavyRain = bodyFor((0 until 12).map { i -> if (i == 1) hour(i, code = 65, mm = 0.0) else hour(i) })
        assertTrue(heavyRain.contains("kuvvetli yağış"))
        assertFalse(heavyRain.contains("fırtına"))

        val freezingRain = bodyFor((0 until 12).map { i -> if (i == 1) hour(i, code = 67, mm = 0.0) else hour(i) })
        assertTrue(freezingRain.contains("donan yağmur"))
        assertFalse(freezingRain.contains("fırtına"))

        val snow = bodyFor((0 until 12).map { i -> if (i == 1) hour(i, code = 75, mm = 0.0) else hour(i) })
        assertTrue(snow.contains("yoğun kar"))
        assertFalse(snow.contains("fırtına"))

        val snowShower = bodyFor((0 until 12).map { i -> if (i == 1) hour(i, code = 86, mm = 0.0) else hour(i) })
        assertTrue(snowShower.contains("yoğun kar"))
        assertFalse(snowShower.contains("fırtına"))

        val heavyRainShower = bodyFor((0 until 12).map { i -> if (i == 1) hour(i, code = 82, mm = 0.0) else hour(i) })
        assertTrue(heavyRainShower.contains("kuvvetli yağış"))
        assertFalse(heavyRainShower.contains("fırtına"))

        val currentHeavy = WeatherAlertEvaluator.evaluate(
            forecast((0 until 12).map { hour(it) }, currentCode = 3, currentPrecip = 12.0),
            Settings(),
            AlertState(),
            now,
            "İstanbul"
        ).first { it.kind == AlertKind.SEVERE }
        assertTrue(currentHeavy.body.contains("kuvvetli yağış"))
        assertTrue(currentHeavy.body.contains("12,0 mm"))
        assertFalse(currentHeavy.body.contains("fırtına"))
    }

    @Test
    fun severeWeather_picksWorstHourByImportanceNotJustFirst() {
        val hours = (0 until 12).map { i ->
            when (i) {
                1 -> hour(i, gust = 60.0, code = 3)
                5 -> hour(i, code = 95, gust = 10.0)
                else -> hour(i)
            }
        }
        val alerts = WeatherAlertEvaluator.evaluate(
            forecast(hours),
            Settings(),
            AlertState(),
            now,
            "İstanbul"
        )
        val severe = alerts.first { it.kind == AlertKind.SEVERE }
        assertTrue(severe.body.contains("fırtına"))
        assertFalse(severe.body.contains("rüzgâr hamlesi"))
        assertEquals("severe:2026-12-29T13", severe.signature)

        val heavyVsWind = (0 until 12).map { i ->
            when (i) {
                1 -> hour(i, gust = 80.0, code = 3)
                4 -> hour(i, mm = 12.0, code = 63)
                else -> hour(i)
            }
        }
        val heavyAlerts = WeatherAlertEvaluator.evaluate(
            forecast(heavyVsWind),
            Settings(),
            AlertState(),
            now,
            "İstanbul"
        )
        val heavy = heavyAlerts.first { it.kind == AlertKind.SEVERE }
        assertTrue(heavy.body.contains("kuvvetli yağış"))
        assertEquals("severe:2026-12-29T12", heavy.signature)
    }
}
