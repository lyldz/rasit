package com.lyldz.rasit

import com.lyldz.rasit.alerts.AlertKind
import com.lyldz.rasit.alerts.AlertRecord
import com.lyldz.rasit.alerts.AlertState
import com.lyldz.rasit.alerts.WeatherAlertEvaluator
import com.lyldz.rasit.data.model.CurrentWeather
import com.lyldz.rasit.data.model.Forecast
import com.lyldz.rasit.data.model.HourlyPoint
import com.lyldz.rasit.data.model.Minutely15Point
import com.lyldz.rasit.data.model.Settings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

class WeatherAlertEvaluatorTest {

    private val now = 1_800_000_000_000L

    private val hourFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:00")
    private val minuteFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")
    private val baseHour = LocalDateTime.of(2026, 12, 29, 8, 0)
    private val currentLocal = LocalDateTime.of(2026, 12, 29, 8, 30)

    private fun hour(
        index: Int,
        prob: Int? = 0,
        mm: Double = 0.0,
        code: Int? = 3,
        gust: Double? = 5.0
    ): HourlyPoint {
        val time = baseHour.plusHours(index.toLong())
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

    private fun minute(
        offsetMinutes: Long,
        mm: Double?,
        prob: Int?,
        code: Int? = null
    ): Minutely15Point = Minutely15Point(
        time = currentLocal.plusMinutes(offsetMinutes).format(minuteFormatter),
        precipitationMm = mm,
        precipitationProbability = prob,
        weatherCode = code
    )

    private fun forecast(
        hours: List<HourlyPoint>,
        minutely: List<Minutely15Point>? = null,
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
        daily = emptyList(),
        minutely15 = minutely
    )

    private fun hourlyRainForecast(prob: Int = 70, mm: Double = 1.5, code: Int = 61): Forecast =
        forecast((0 until 12).map { i -> if (i == 1) hour(i, prob = prob, mm = mm, code = code) else hour(i) })

    // ------------------------------------------------------------------ Yağış uyarısı (RainSignal)

    @Test
    fun rainAboveThreshold_triggersRainAlertFromHourlyFallback() {
        val alerts = WeatherAlertEvaluator.evaluate(
            forecast = hourlyRainForecast(prob = 70, mm = 1.5),
            settings = Settings(rainThresholdPercent = 50),
            state = AlertState(),
            now = now,
            cityName = "İstanbul"
        )
        assertEquals(1, alerts.size)
        val alert = alerts.first()
        assertEquals(AlertKind.RAIN, alert.kind)
        assertEquals("Yağış uyarısı: İstanbul", alert.title)
        assertEquals("rain:İstanbul:2026-12-29T09", alert.signature)
        assertEquals("İstanbul", alert.cityKey)
        // Saatlik fallback açıkça belirtilir; başlangıç + en yoğun saat + gerçek olasılık.
        assertTrue(alert.body.contains("Saatlik tahmine göre"))
        assertTrue(alert.body.contains("önümüzdeki 2 saatte"))
        assertTrue(alert.body.contains("yağmur bekleniyor"))
        assertTrue(alert.body.contains("başlangıç 09:00"))
        assertTrue(alert.body.contains("En yoğun saat 09:00: 1,5 mm"))
        assertTrue(alert.body.contains("Olasılık %70"))
        // Eski uydurma "yağış olasılığı %X" ve "0,0 mm" kalıpları yok.
        assertFalse(alert.body.contains("yağış olasılığı"))
        assertFalse(alert.body.contains("0,0 mm"))
        assertFalse(alert.body.contains("Lütfen"))
        assertFalse(alert.title.contains("Lütfen"))
    }

    @Test
    fun rainBelowThresholdOrZeroMm_doesNotTrigger() {
        val below = (0 until 12).map { i -> if (i == 1) hour(i, prob = 40, mm = 2.0, code = 63) else hour(i) }
        assertTrue(
            WeatherAlertEvaluator.evaluate(
                forecast(below), Settings(rainThresholdPercent = 50), AlertState(), now, "Ankara"
            ).none { it.kind == AlertKind.RAIN }
        )
        val dry = (0 until 12).map { i -> if (i == 1) hour(i, prob = 85, mm = 0.0, code = 3) else hour(i) }
        assertTrue(
            WeatherAlertEvaluator.evaluate(
                forecast(dry), Settings(rainThresholdPercent = 50), AlertState(), now, "Ankara"
            ).none { it.kind == AlertKind.RAIN }
        )
        val edge = (0 until 12).map { i -> if (i == 1) hour(i, prob = 90, mm = 0.5, code = 61) else hour(i) }
        val alerts = WeatherAlertEvaluator.evaluate(
            forecast(edge), Settings(rainThresholdPercent = 90), AlertState(), now, "Ankara"
        )
        assertEquals(1, alerts.size)
        assertEquals(AlertKind.RAIN, alerts.first().kind)
        assertEquals("rain:Ankara:2026-12-29T09", alerts.first().signature)
    }

    @Test
    fun rainOutsideTwoHourWindow_doesNotTrigger() {
        // Saatlik fallback 2 saatlik pencereyi kapsar: 10:00 (i=2) ve 15:00 (i=7) dışarıda.
        val hours = (0 until 12).map { i -> if (i == 2) hour(i, prob = 95, mm = 5.0, code = 63) else hour(i) }
        val alerts = WeatherAlertEvaluator.evaluate(
            forecast(hours), Settings(rainThresholdPercent = 50), AlertState(), now, "İzmir"
        )
        assertTrue(alerts.none { it.kind == AlertKind.RAIN })

        val later = (0 until 12).map { i -> if (i == 7) hour(i, prob = 95, mm = 5.0, code = 63) else hour(i) }
        assertTrue(
            WeatherAlertEvaluator.evaluate(
                forecast(later), Settings(rainThresholdPercent = 50), AlertState(), now, "İzmir"
            ).none { it.kind == AlertKind.RAIN }
        )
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
    fun rainCooldownAndSignaturePreventSpamPerCity() {
        val f = hourlyRainForecast()
        val settings = Settings(rainThresholdPercent = 50)

        // Eski sürüm tek-kayıt durumu (şehir bilgisi yok) geriye uyumlu çalışır.
        val legacyCooling = WeatherAlertEvaluator.evaluate(
            forecast = f,
            settings = settings,
            state = AlertState(lastRainAt = now - 60 * 60 * 1000L, lastRainSignature = "rain:other"),
            now = now,
            cityName = "İstanbul"
        )
        assertTrue(legacyCooling.none { it.kind == AlertKind.RAIN })

        val legacySameEvent = WeatherAlertEvaluator.evaluate(
            forecast = f,
            settings = settings,
            state = AlertState(lastRainAt = now - 4 * 60 * 60 * 1000L, lastRainSignature = "rain:2026-12-29T09"),
            now = now,
            cityName = "İstanbul"
        )
        assertTrue("Eski biçim aynı olay imzası susturulmalı", legacySameEvent.none { it.kind == AlertKind.RAIN })

        val legacyFreshEvent = WeatherAlertEvaluator.evaluate(
            forecast = f,
            settings = settings,
            state = AlertState(lastRainAt = now - 4 * 60 * 60 * 1000L, lastRainSignature = "rain:2026-12-29T07"),
            now = now,
            cityName = "İstanbul"
        )
        assertEquals(1, legacyFreshEvent.count { it.kind == AlertKind.RAIN })

        // Şehir bazlı durum: İstanbul uyarısı Ankara'yı susturmaz, aynı şehirde spam korunur.
        val first = WeatherAlertEvaluator.evaluate(f, settings, AlertState(), now, "İstanbul")
        val advanced = WeatherAlertEvaluator.advanceState(AlertState(), first, now)
        assertEquals(now, advanced.lastRainAt)
        assertEquals("rain:İstanbul:2026-12-29T09", advanced.lastRainSignature)
        assertEquals("rain:İstanbul:2026-12-29T09", advanced.rainByCity["İstanbul"]?.signature)
        assertEquals(now, advanced.rainByCity["İstanbul"]?.at)
        assertTrue(
            "Aynı şehirde aynı olay tekrar bildirilmez",
            WeatherAlertEvaluator.evaluate(f, settings, advanced, now + 1000L, "İstanbul").isEmpty()
        )
        val ankara = WeatherAlertEvaluator.evaluate(f, settings, advanced, now + 1000L, "Ankara")
        assertEquals("Aynı olay farklı şehirde ayrı bildirim üretir", 1, ankara.count { it.kind == AlertKind.RAIN })
        assertEquals("rain:Ankara:2026-12-29T09", ankara.first().signature)
        assertEquals("Ankara", ankara.first().cityKey)

        val both = WeatherAlertEvaluator.advanceState(advanced, ankara, now + 1000L)
        assertEquals(2, both.rainByCity.size)
        assertTrue(WeatherAlertEvaluator.evaluate(f, settings, both, now + 2000L, "İstanbul").isEmpty())
        assertTrue(WeatherAlertEvaluator.evaluate(f, settings, both, now + 2000L, "Ankara").isEmpty())

        // Şehir bazlı cooldown: farklı olay ama son bildirimden 1 saat geçmiş → susar.
        val coolingState = AlertState(
            lastRainAt = now - 60 * 60 * 1000L,
            lastRainSignature = "rain:İstanbul:2026-12-29T07",
            rainByCity = mapOf(
                "İstanbul" to AlertRecord(at = now - 60 * 60 * 1000L, signature = "rain:İstanbul:2026-12-29T07")
            )
        )
        assertTrue(
            WeatherAlertEvaluator.evaluate(f, settings, coolingState, now, "İstanbul").none { it.kind == AlertKind.RAIN }
        )
        // Aynı şehirde farklı olay, 3 saatten sonra → yeniden bildirim.
        val oldDifferentEvent = AlertState(
            rainByCity = mapOf(
                "İstanbul" to AlertRecord(at = now - 4 * 60 * 60 * 1000L, signature = "rain:İstanbul:2026-12-29T07")
            )
        )
        assertEquals(
            1,
            WeatherAlertEvaluator.evaluate(f, settings, oldDifferentEvent, now, "İstanbul")
                .count { it.kind == AlertKind.RAIN }
        )
        // Aynı olay cooldown geçse bile aynı imza olduğu için susturulur.
        val oldSameEvent = AlertState(
            rainByCity = mapOf(
                "İstanbul" to AlertRecord(at = now - 4 * 60 * 60 * 1000L, signature = "rain:İstanbul:2026-12-29T09")
            )
        )
        assertTrue(
            WeatherAlertEvaluator.evaluate(f, settings, oldSameEvent, now, "İstanbul").none { it.kind == AlertKind.RAIN }
        )

        // Kayıtlı şehir id'si varsa imza/anahtar id ile kararlıdır.
        val idFirst = WeatherAlertEvaluator.evaluate(f, settings, AlertState(), now, "İstanbul", cityId = "tr:34")
        assertEquals("rain:tr:34:2026-12-29T09", idFirst.first().signature)
        val idAdvanced = WeatherAlertEvaluator.advanceState(AlertState(), idFirst, now)
        assertTrue(
            WeatherAlertEvaluator.evaluate(f, settings, idAdvanced, now + 1000L, "İstanbul", cityId = "tr:34").isEmpty()
        )
        assertEquals(
            1,
            WeatherAlertEvaluator.evaluate(f, settings, idAdvanced, now + 1000L, "Ankara", cityId = "tr:06")
                .count { it.kind == AlertKind.RAIN }
        )
    }

    @Test
    fun rainFallbackForNullProbability_neverFabricatesPercentOrZeroMm() {
        // Olasılık alanı yokken mm/kod yalnız "yağış bekleniyor" kararı verir; yüzde üretilmez.
        val mmHours = (0 until 12).map { i ->
            if (i == 1) hour(i, prob = null, mm = 1.0, code = 61) else hour(i, prob = null)
        }
        val mmAlerts = WeatherAlertEvaluator.evaluate(
            forecast(mmHours), Settings(rainThresholdPercent = 50), AlertState(), now, "İstanbul"
        )
        assertEquals(1, mmAlerts.count { it.kind == AlertKind.RAIN })
        val mmAlert = mmAlerts.first { it.kind == AlertKind.RAIN }
        assertEquals("rain:İstanbul:2026-12-29T09", mmAlert.signature)
        assertTrue(mmAlert.body.contains("Saatlik tahmine göre"))
        assertTrue(mmAlert.body.contains("1,0 mm"))
        assertFalse(mmAlert.body.contains("%"))
        assertFalse(mmAlert.body.contains("0,0 mm"))

        val codeHours = (0 until 12).map { i ->
            if (i == 1) hour(i, prob = null, mm = 0.0, code = 61) else hour(i, prob = null)
        }
        val codeAlerts = WeatherAlertEvaluator.evaluate(
            forecast(codeHours), Settings(rainThresholdPercent = 50), AlertState(), now, "İstanbul"
        )
        assertEquals(1, codeAlerts.count { it.kind == AlertKind.RAIN })
        val codeBody = codeAlerts.first { it.kind == AlertKind.RAIN }.body
        assertFalse("Olasılık yoksa % yazılmaz", codeBody.contains("%"))
        assertFalse("0 mm'de mm eki görünmez", codeBody.contains("mm"))
        assertTrue(codeBody.contains("yağmur bekleniyor"))

        // 0,04 mm gibi yuvarlanınca "0,0 mm" olacak miktar hiç gösterilmez; olasılık gerçekse yazılır.
        val tinyHours = (0 until 12).map { i ->
            if (i == 1) hour(i, prob = 80, mm = 0.04, code = 61) else hour(i)
        }
        val tinyAlert = WeatherAlertEvaluator.evaluate(
            forecast(tinyHours), Settings(rainThresholdPercent = 50), AlertState(), now, "İstanbul"
        ).first { it.kind == AlertKind.RAIN }
        assertFalse(tinyAlert.body.contains("0,0 mm"))
        assertFalse(tinyAlert.body.contains("mm"))
        assertTrue(tinyAlert.body.contains("Olasılık %80"))

        val dryHours = (0 until 12).map { i ->
            if (i == 1) hour(i, prob = null, mm = 0.0, code = 3) else hour(i, prob = null)
        }
        assertTrue(
            WeatherAlertEvaluator.evaluate(
                forecast(dryHours), Settings(rainThresholdPercent = 50), AlertState(), now, "İstanbul"
            ).none { it.kind == AlertKind.RAIN }
        )

        // Gerçek olasılık yoksa eşik uygulanmaz; yağış kanıtı (mm) varsa yine bildirilir, yüzde yazılmaz.
        val highThreshold = WeatherAlertEvaluator.evaluate(
            forecast(mmHours),
            Settings(rainThresholdPercent = 80),
            AlertState(),
            now,
            "İstanbul"
        )
        val highAlert = highThreshold.first { it.kind == AlertKind.RAIN }
        assertFalse(highAlert.body.contains("%"))
        assertTrue(highAlert.body.contains("1,0 mm"))
    }

    @Test
    fun rainAlert_usesMinutely15BeforeHourlyAndShowsWindowSummary() {
        // Saatlik tahminde 10:00'da 6 mm yağış var; minutely_15 penceresi eteği belirler.
        val hours = (0 until 12).map { i -> if (i == 2) hour(i, prob = 95, mm = 6.0, code = 63) else hour(i) }
        val minutely = listOf(
            minute(0, 0.0, 0, 3),
            minute(15, 0.4, 70, 61),
            minute(30, 1.2, 90, 61),
            minute(45, 0.2, 60, 61)
        )
        val alerts = WeatherAlertEvaluator.evaluate(
            forecast(hours, minutely = minutely),
            Settings(rainThresholdPercent = 50),
            AlertState(),
            now,
            "İstanbul"
        )
        val rain = alerts.first { it.kind == AlertKind.RAIN }
        assertEquals("rain:İstanbul:2026-12-29T08", rain.signature)
        assertTrue(
            "Beklenmeyen gövde: ${rain.body}",
            rain.body.contains("Önümüzdeki 2 saatte yağmur bekleniyor (08:45 civarı başlıyor)")
        )
        assertTrue(rain.body.contains("En yoğun 15 dakika 09:00: 1,2 mm"))
        assertTrue(rain.body.contains("Olasılık %90"))
        assertFalse(rain.body.contains("Saatlik tahmine göre"))
        assertFalse(rain.body.contains("6,0 mm"))
        assertFalse(rain.body.contains("0,0 mm"))

        // minutely_15 verisi varken kuru ise saatlik yağışa düşülmez (ortak sinyal minutely'i esas alır).
        val dryMinutely = listOf(minute(15, 0.0, 0, 3), minute(30, 0.0, 0, 3))
        val hourlyWet = (0 until 12).map { i -> if (i == 1) hour(i, prob = 80, mm = 2.0, code = 61) else hour(i) }
        assertTrue(
            WeatherAlertEvaluator.evaluate(
                forecast(hourlyWet, minutely = dryMinutely),
                Settings(rainThresholdPercent = 50),
                AlertState(),
                now,
                "İstanbul"
            ).none { it.kind == AlertKind.RAIN }
        )

        // minutely_15 miktarı var ama yüzdesi yok: anlamlı örtüşen saatlik olasılık kullanılır ve kaynağı belirtilir.
        val minutelyNoProb = listOf(minute(0, 0.5, null, null), minute(15, 0.5, null, null))
        val overlapHours = (0 until 12).map { i ->
            when (i) {
                0 -> hour(i, prob = 40, mm = 0.0, code = 3)
                1 -> hour(i, prob = 70, mm = 0.0, code = 3)
                else -> hour(i)
            }
        }
        val overlapAlerts = WeatherAlertEvaluator.evaluate(
            forecast(overlapHours, minutely = minutelyNoProb),
            Settings(rainThresholdPercent = 50),
            AlertState(),
            now,
            "İstanbul"
        )
        val overlapRain = overlapAlerts.first { it.kind == AlertKind.RAIN }
        assertTrue(overlapRain.body.contains("08:30 civarı başlıyor"))
        assertTrue(overlapRain.body.contains("Olasılık %70 (saatlik tahmin)"))
        assertTrue(overlapRain.body.contains("En yoğun 15 dakika 08:30: 0,5 mm"))
    }

    // ------------------------------------------------------------------ Şiddetli hava

    @Test
    fun severeWeather_thunderstormHeavyRainAndGust() {
        val stormHours = (0 until 12).map { i -> if (i == 3) hour(i, code = 95) else hour(i) }
        val stormAlerts = WeatherAlertEvaluator.evaluate(forecast(stormHours), Settings(), AlertState(), now, "İstanbul")
        assertEquals(1, stormAlerts.count { it.kind == AlertKind.SEVERE })
        val storm = stormAlerts.first { it.kind == AlertKind.SEVERE }
        assertTrue(storm.body.contains("fırtına"))
        assertTrue(storm.body.contains("En yoğun an 11:00 civarı"))
        assertEquals("severe:İstanbul:2026-12-29T11", storm.signature)
        assertFalse(storm.body.contains("Lütfen"))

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
        assertTrue(
            rainAlerts.first { it.kind == AlertKind.SEVERE }.body.contains("Kuvvetli yağış") ||
                rainAlerts.first { it.kind == AlertKind.SEVERE }.body.contains("kuvvetli yağış")
        )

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
    fun severeCooldownAndStateAdvancePerCity() {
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

        val sameLegacy = WeatherAlertEvaluator.evaluate(
            f,
            settings,
            AlertState(lastSevereAt = now - 7 * 60 * 60 * 1000L, lastSevereSignature = "severe:2026-12-29T10"),
            now,
            "İstanbul"
        )
        assertTrue(sameLegacy.none { it.kind == AlertKind.SEVERE })

        val alerts = WeatherAlertEvaluator.evaluate(f, settings, AlertState(), now, "İstanbul")
        val advanced = WeatherAlertEvaluator.advanceState(AlertState(), alerts, now)
        assertEquals(now, advanced.lastSevereAt)
        assertEquals("severe:İstanbul:2026-12-29T10", advanced.lastSevereSignature)
        assertEquals(now, advanced.severeByCity["İstanbul"]?.at)
        assertTrue(WeatherAlertEvaluator.evaluate(f, settings, advanced, now + 2000L, "İstanbul").isEmpty())
        assertNull(advanced.lastRainSignature)
        assertTrue(advanced.rainByCity.isEmpty())

        // Şiddetli hava cooldown'u da şehir bazlıdır: Ankara aynı olay için ayrı bildirim alır.
        val ankara = WeatherAlertEvaluator.evaluate(f, settings, advanced, now + 2000L, "Ankara")
        assertEquals(1, ankara.count { it.kind == AlertKind.SEVERE })
        assertEquals("severe:Ankara:2026-12-29T10", ankara.first().signature)
        val both = WeatherAlertEvaluator.advanceState(advanced, ankara, now + 2000L)
        assertEquals(2, both.severeByCity.size)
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

        // 66 (hafif donan yağmur) da donan yağmur olarak şiddetli uyarı üretir (P2-10).
        val lightFreezingRain = bodyFor((0 until 12).map { i -> if (i == 1) hour(i, code = 66, mm = 0.0) else hour(i) })
        assertTrue(lightFreezingRain.contains("donan yağmur"))
        assertFalse(lightFreezingRain.contains("fırtına"))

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

        // Eşik altı/0 mm'de "0,0 mm" görünmez.
        val tinyHeavy = WeatherAlertEvaluator.evaluate(
            forecast((0 until 12).map { hour(it) }, currentCode = 65, currentPrecip = 0.04),
            Settings(),
            AlertState(),
            now,
            "İstanbul"
        ).first { it.kind == AlertKind.SEVERE }
        assertTrue(tinyHeavy.body.contains("kuvvetli yağış"))
        assertFalse(tinyHeavy.body.contains("0,0 mm"))
        assertFalse(tinyHeavy.body.contains("mm)"))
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
        assertEquals("severe:İstanbul:2026-12-29T13", severe.signature)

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
        assertEquals("severe:İstanbul:2026-12-29T12", heavy.signature)
    }
}
