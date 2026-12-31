package com.lyldz.rasit

import com.lyldz.rasit.alerts.BannerDecision
import com.lyldz.rasit.alerts.BannerDestination
import com.lyldz.rasit.alerts.BannerLevel
import com.lyldz.rasit.alerts.WeatherAlertEvaluator
import com.lyldz.rasit.alerts.WeatherBannerIcon
import com.lyldz.rasit.alerts.WeatherBannerKind
import com.lyldz.rasit.alerts.WeatherBannerSignal
import com.lyldz.rasit.data.model.AirQuality
import com.lyldz.rasit.data.model.CurrentWeather
import com.lyldz.rasit.data.model.DailyPoint
import com.lyldz.rasit.data.model.Forecast
import com.lyldz.rasit.data.model.HourlyPoint
import com.lyldz.rasit.data.model.Minutely15Point
import com.lyldz.rasit.data.model.SavedCity
import com.lyldz.rasit.data.model.ServerPreset
import com.lyldz.rasit.data.model.Settings
import com.lyldz.rasit.data.model.TempUnit
import com.lyldz.rasit.ui.RasitNote
import com.lyldz.rasit.ui.RasitNoteEngine
import com.lyldz.rasit.ui.RasitNoteKind
import com.lyldz.rasit.ui.components.BannerAction
import com.lyldz.rasit.ui.components.POLLEN_HIGH_THRESHOLD
import com.lyldz.rasit.ui.components.PollenSheetState
import com.lyldz.rasit.ui.components.alertSheetActionFor
import com.lyldz.rasit.ui.components.alertSheetActionLabel
import com.lyldz.rasit.ui.components.aqiCardDescription
import com.lyldz.rasit.ui.components.aqiCardMetaLine
import com.lyldz.rasit.ui.components.aqiColorFor
import com.lyldz.rasit.ui.components.aqiEmptyText
import com.lyldz.rasit.ui.components.aqiHealthComment
import com.lyldz.rasit.ui.components.aqiSheetSubtitle
import com.lyldz.rasit.ui.components.bannerActionFor
import com.lyldz.rasit.ui.components.bannerClickLabel
import com.lyldz.rasit.ui.components.bannerDisplayText
import com.lyldz.rasit.ui.components.bannerIconFor
import com.lyldz.rasit.ui.components.bannerUsesWarnTone
import com.lyldz.rasit.ui.components.formatPollenRow
import com.lyldz.rasit.ui.components.pollenCardValue
import com.lyldz.rasit.ui.components.pollenRowDescription
import com.lyldz.rasit.ui.components.pollenSheetRows
import com.lyldz.rasit.ui.components.pollenSheetState
import com.lyldz.rasit.ui.components.pollutantDescription
import com.lyldz.rasit.ui.components.pollutantRows
import com.lyldz.rasit.ui.components.visibleNotesAfterBanner
import com.lyldz.rasit.ui.screens.anchoredHours
import com.lyldz.rasit.ui.screens.cityRowDescription
import com.lyldz.rasit.ui.screens.headerDescription
import com.lyldz.rasit.ui.screens.headerSubtitle
import com.lyldz.rasit.ui.screens.headerTitle
import com.lyldz.rasit.ui.screens.heroDescription
import com.lyldz.rasit.ui.screens.homeLoadingMessage
import com.lyldz.rasit.ui.screens.liveHourIso
import com.lyldz.rasit.ui.screens.locationLabel
import com.lyldz.rasit.ui.screens.pagerIndicatorDescription
import com.lyldz.rasit.ui.screens.yesterdayComparisonText
import com.lyldz.rasit.ui.theme.DarkPalette
import com.lyldz.rasit.ui.theme.LightPalette
import com.lyldz.rasit.util.Units
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

/**
 * Ana ekranın saf karar/metin katmanı testleri: dinamik şerit (#9) hedef eşlemesi ve
 * dedupe kuralı, hero "Düne göre" hesabı, canlı saat hizalama, konum/pager/başlık
 * metinleri ve AQI/polen kart + sheet veri durumları (#11).
 *
 * Render/görsel doğrulama `HomeScreenshotTest`, `HomeAccessibilityTest` ve
 * `HomePagerScreenshotTest` golden'larındadır; bu dosya Compose'a bağlı olmayan
 * kararları hızlı ve deterministik biçimde pinler.
 */
class HomeBannerAqiTest {

    // ------------------------------------------------------------ banner metin/hedef

    @Test
    fun bannerDisplayText_appendsClockOnlyWhenStartTimeIsValid() {
        val rain = signal(
            kind = WeatherBannerKind.RAIN,
            text = "Yakında yağış",
            destination = BannerDestination.RADAR,
            startTime = "2026-12-29T12:45"
        )
        assertEquals("Yakında yağış · 12:45", bannerDisplayText(rain))

        val rainNoTime = rain.copy(startTime = null)
        assertEquals("Yakında yağış", bannerDisplayText(rainNoTime))

        val rainBadTime = rain.copy(startTime = "12:45")
        assertEquals("Yakında yağış", bannerDisplayText(rainBadTime))

        val storm = signal(
            kind = WeatherBannerKind.STORM,
            text = "Yakında fırtına",
            destination = BannerDestination.ALERTS,
            startTime = "2026-12-29T13:00"
        )
        assertEquals("Yakında fırtına · 13:00", bannerDisplayText(storm))
    }

    @Test
    fun bannerActionFor_mapsEveryDestinationToHomeAction() {
        assertEquals(BannerAction.OPEN_RADAR, bannerActionFor(BannerDestination.RADAR))
        assertEquals(BannerAction.OPEN_AQI_SHEET, bannerActionFor(BannerDestination.AIR_QUALITY))
        assertEquals(BannerAction.OPEN_UV_DETAIL, bannerActionFor(BannerDestination.UV_INDEX))
        assertEquals(BannerAction.OPEN_ALERTS_SHEET, bannerActionFor(BannerDestination.ALERTS))
        assertEquals(BannerAction.OPEN_ALERTS_SHEET, bannerActionFor(BannerDestination.HOURLY_FORECAST))
    }

    @Test
    fun alertSheetActionFor_stormOpensRadar_andFrostDismisses() {
        assertEquals(BannerAction.OPEN_RADAR, alertSheetActionFor(BannerDestination.ALERTS))
        assertEquals(BannerAction.OPEN_RADAR, alertSheetActionFor(BannerDestination.RADAR))
        assertEquals(BannerAction.OPEN_AQI_SHEET, alertSheetActionFor(BannerDestination.AIR_QUALITY))
        assertEquals(BannerAction.OPEN_UV_DETAIL, alertSheetActionFor(BannerDestination.UV_INDEX))
        assertEquals(BannerAction.DISMISS, alertSheetActionFor(BannerDestination.HOURLY_FORECAST))

        assertEquals("Radar'da gör", alertSheetActionLabel(BannerDestination.ALERTS))
        assertEquals("Radar'da gör", alertSheetActionLabel(BannerDestination.RADAR))
        assertEquals("Hava kalitesi", alertSheetActionLabel(BannerDestination.AIR_QUALITY))
        assertEquals("UV detayı", alertSheetActionLabel(BannerDestination.UV_INDEX))
        assertEquals("Saatlik tahmin", alertSheetActionLabel(BannerDestination.HOURLY_FORECAST))
    }

    @Test
    fun bannerClickLabels_areActionableTurkish() {
        assertEquals("Radarı aç", bannerClickLabel(BannerDestination.RADAR))
        assertEquals("Hava kalitesi detayını aç", bannerClickLabel(BannerDestination.AIR_QUALITY))
        assertEquals("UV detayını aç", bannerClickLabel(BannerDestination.UV_INDEX))
        assertEquals("Uyarıları aç", bannerClickLabel(BannerDestination.ALERTS))
        assertEquals("Uyarıları aç", bannerClickLabel(BannerDestination.HOURLY_FORECAST))
    }

    @Test
    fun bannerIconAndTone_coverEveryKindSafely() {
        assertEquals(WeatherBannerIcon.STORM, bannerIconFor(WeatherBannerKind.STORM))
        assertEquals(WeatherBannerIcon.RAIN, bannerIconFor(WeatherBannerKind.RAIN))
        assertEquals(WeatherBannerIcon.FROST, bannerIconFor(WeatherBannerKind.FROST))
        assertEquals(WeatherBannerIcon.UV, bannerIconFor(WeatherBannerKind.HIGH_UV))
        assertEquals(WeatherBannerIcon.AIR_QUALITY, bannerIconFor(WeatherBannerKind.BAD_AQI))
        // İleride eklenecek türler (ör. POLLEN) else dalıyla hava kalitesi ikonunu kullanır.
        WeatherBannerKind.values().forEach { kind ->
            assertNotNull(kind.name, bannerIconFor(kind))
            if (kind != WeatherBannerKind.STORM && kind != WeatherBannerKind.RAIN &&
                kind != WeatherBannerKind.FROST && kind != WeatherBannerKind.HIGH_UV
            ) {
                assertEquals(kind.name, WeatherBannerIcon.AIR_QUALITY, bannerIconFor(kind))
            }
        }
        assertFalse(bannerUsesWarnTone(WeatherBannerKind.RAIN))
        assertFalse(bannerUsesWarnTone(WeatherBannerKind.HIGH_UV))
        assertTrue(bannerUsesWarnTone(WeatherBannerKind.STORM))
        assertTrue(bannerUsesWarnTone(WeatherBannerKind.FROST))
        assertTrue(bannerUsesWarnTone(WeatherBannerKind.BAD_AQI))
        WeatherBannerKind.values()
            .filter { it != WeatherBannerKind.RAIN && it != WeatherBannerKind.HIGH_UV }
            .forEach { kind -> assertTrue(kind.name, bannerUsesWarnTone(kind)) }
    }

    // ------------------------------------------------------------ banner kararı (motor)

    @Test
    fun bannerDecision_rainMinutely15_givesRainBannerWithStartTime() {
        val forecast = baseForecast()
        val decision = WeatherAlertEvaluator.bannerDecision(
            forecast = forecast,
            airQuality = null,
            settings = Settings(),
            now = NOW_MS,
            cityName = "İstanbul"
        )
        assertNotNull(decision)
        assertEquals(WeatherBannerKind.RAIN, decision!!.kind)
        assertEquals("Yakında yağış", decision.text)
        assertEquals(BannerDestination.RADAR, decision.destination)
        assertEquals("2026-12-29T12:45", decision.startTime)
        assertEquals("Yakında yağış · 12:45", bannerDisplayText(decision.primary))
        assertEquals(BannerAction.OPEN_RADAR, bannerActionFor(decision.destination))
        assertFalse(bannerUsesWarnTone(decision.kind))
        assertTrue(decision.accessibilityText.startsWith("Önümüzdeki 2 saat içinde"))
    }

    @Test
    fun bannerDecision_staleForecast_hidesBannerEntirely() {
        val staleNow = FETCHED_AT + 61L * 60L * 1000L
        val decision = WeatherAlertEvaluator.bannerDecision(
            forecast = baseForecast(),
            airQuality = null,
            settings = Settings(),
            now = staleNow,
            cityName = "İstanbul"
        )
        assertNull("Bayat önbellekte şerit gösterilmez", decision)
    }

    @Test
    fun bannerDecision_noSignal_returnsNull() {
        val calm = baseForecast(
            currentWeatherCode = 2,
            currentTempC = 20.0,
            currentWindGustKmh = 10.0,
            minutely = null,
            hourly = calmHourly(),
            daily = baseDaily()
        )
        val decision = WeatherAlertEvaluator.bannerDecision(
            forecast = calm,
            airQuality = null,
            settings = Settings(),
            now = NOW_MS,
            cityName = "İstanbul"
        )
        assertNull("Sinyal yoksa şerit yok", decision)
    }

    @Test
    fun bannerDecision_storm_goesToAlertsSheet() {
        val forecast = baseForecast(
            currentWeatherCode = 95,
            minutely = null,
            hourly = calmHourly()
        )
        val decision = WeatherAlertEvaluator.bannerDecision(
            forecast = forecast,
            airQuality = null,
            settings = Settings(),
            now = NOW_MS,
            cityName = "İstanbul"
        )
        assertNotNull(decision)
        assertEquals(WeatherBannerKind.STORM, decision!!.kind)
        assertEquals("Yakında fırtına", decision.text)
        assertEquals(BannerDestination.ALERTS, decision.destination)
        assertEquals(BannerAction.OPEN_ALERTS_SHEET, bannerActionFor(decision.destination))
        assertEquals("Yakında fırtına · 12:30", bannerDisplayText(decision.primary))
        assertTrue(bannerUsesWarnTone(decision.kind))
    }

    @Test
    fun bannerDecision_frost_goesToHourlyForecast_andAlertsSheet() {
        val forecast = baseForecast(
            currentWeatherCode = 2,
            currentTempC = -2.0,
            temperatureOffset = -2.0,
            minutely = null,
            hourly = calmHourly(temperatureC = -2.0),
            daily = baseDaily(tempMax = 3.0, tempMin = -4.0)
        )
        val decision = WeatherAlertEvaluator.bannerDecision(
            forecast = forecast,
            airQuality = null,
            settings = Settings(),
            now = NOW_MS,
            cityName = "İstanbul"
        )
        assertNotNull(decision)
        assertEquals(WeatherBannerKind.FROST, decision!!.kind)
        assertEquals("Don/kırağı riski", decision.text)
        assertEquals(BannerDestination.HOURLY_FORECAST, decision.destination)
        assertEquals(BannerAction.OPEN_ALERTS_SHEET, bannerActionFor(decision.destination))
        assertTrue(bannerUsesWarnTone(decision.kind))
        // Uyarılar sheet'inde don satırı saatlik tahmini kapatır (zaten ekranda).
        assertEquals(BannerAction.DISMISS, alertSheetActionFor(decision.destination))
    }

    @Test
    fun bannerDecision_badAqi_goesToAqiSheet() {
        val air = sampleAir(aqi = 68, time = "2026-12-29T12:00")
        val forecast = baseForecast(
            currentWeatherCode = 2,
            currentTempC = 20.0,
            currentWindGustKmh = 10.0,
            minutely = null,
            hourly = calmHourly(),
            daily = baseDaily()
        )
        val decision = WeatherAlertEvaluator.bannerDecision(
            forecast = forecast,
            airQuality = air,
            settings = Settings(),
            now = NOW_MS,
            cityName = "İstanbul"
        )
        assertNotNull(decision)
        assertEquals(WeatherBannerKind.BAD_AQI, decision!!.kind)
        assertEquals("Hava kalitesi: Kötü", decision.text)
        assertEquals(BannerDestination.AIR_QUALITY, decision.destination)
        assertEquals(BannerAction.OPEN_AQI_SHEET, bannerActionFor(decision.destination))
        assertEquals("Hava kalitesi: Kötü · 12:00", bannerDisplayText(decision.primary))
        assertTrue(bannerUsesWarnTone(decision.kind))
    }

    @Test
    fun bannerDecision_highUv_goesToUvDetail() {
        val forecast = baseForecast(
            currentWeatherCode = 2,
            currentTempC = 24.0,
            currentWindGustKmh = 10.0,
            minutely = null,
            hourly = calmHourly(uvIndex = 7.4),
            daily = baseDaily(uvIndexMax = 7.4)
        )
        val decision = WeatherAlertEvaluator.bannerDecision(
            forecast = forecast,
            airQuality = null,
            settings = Settings(),
            now = NOW_MS,
            cityName = "İstanbul"
        )
        assertNotNull(decision)
        assertEquals(WeatherBannerKind.HIGH_UV, decision!!.kind)
        assertEquals("Yüksek UV", decision.text)
        assertEquals(BannerDestination.UV_INDEX, decision.destination)
        assertEquals(BannerAction.OPEN_UV_DETAIL, bannerActionFor(decision.destination))
        assertFalse(bannerUsesWarnTone(decision.kind))
        assertTrue(bannerDisplayText(decision.primary).startsWith("Yüksek UV · "))
    }

    @Test
    fun bannerDecision_ignoresNotificationPreferences() {
        val settings = Settings(notificationsEnabled = false, severeWeatherEnabled = false)
        val decision = WeatherAlertEvaluator.bannerDecision(
            forecast = baseForecast(),
            airQuality = null,
            settings = settings,
            now = NOW_MS,
            cityName = "İstanbul"
        )
        assertNotNull("Bildirim tercihleri şeridi gizlemez", decision)
        assertEquals(WeatherBannerKind.RAIN, decision!!.kind)
    }

    // ------------------------------------------------------------ dedupe

    private val rainNote = RasitNote(RasitNoteKind.RAIN, "Yaklaşan yağış · 12:45 · %75 · 0,8 mm")
    private val frostNote = RasitNote(RasitNoteKind.FROST, "Don/kırağı riski · en düşük -2°")
    private val windNote = RasitNote(RasitNoteKind.WIND_GUST, "Sert rüzgâr hamlesi · 62 km/sa (15:00)")
    private val swingNote = RasitNote(RasitNoteKind.TEMP_SWING, "Gün içi sıcaklık farkı 12° · katmanlı giyinin")

    private fun decisionOf(kind: WeatherBannerKind): BannerDecision {
        val sig = signal(
            kind = kind,
            text = "Şerit",
            destination = when (kind) {
                WeatherBannerKind.RAIN -> BannerDestination.RADAR
                WeatherBannerKind.STORM -> BannerDestination.ALERTS
                WeatherBannerKind.FROST -> BannerDestination.HOURLY_FORECAST
                WeatherBannerKind.BAD_AQI -> BannerDestination.AIR_QUALITY
                WeatherBannerKind.HIGH_UV -> BannerDestination.UV_INDEX
                else -> BannerDestination.RADAR
            }
        )
        return BannerDecision(primary = sig, ranked = listOf(sig))
    }

    @Test
    fun dedupe_rainBanner_hidesRainNote_keepsWindAndSwing() {
        val notes = listOf(rainNote, windNote, swingNote)
        val visible = visibleNotesAfterBanner(notes, decisionOf(WeatherBannerKind.RAIN))
        assertEquals(listOf(windNote, swingNote), visible)
        assertEquals(windNote, visible.firstOrNull())
    }

    @Test
    fun dedupe_stormBanner_hidesRainNote() {
        val notes = listOf(rainNote, windNote)
        val visible = visibleNotesAfterBanner(notes, decisionOf(WeatherBannerKind.STORM))
        assertEquals(listOf(windNote), visible)
    }

    @Test
    fun dedupe_frostBanner_hidesFrostNote_keepsWindAndSwing() {
        val notes = listOf(frostNote, windNote, swingNote)
        val visible = visibleNotesAfterBanner(notes, decisionOf(WeatherBannerKind.FROST))
        assertEquals(listOf(windNote, swingNote), visible)
    }

    @Test
    fun dedupe_aqiAndUvBanners_keepAllNotes() {
        val notes = listOf(frostNote, windNote, rainNote, swingNote)
        assertEquals(notes, visibleNotesAfterBanner(notes, decisionOf(WeatherBannerKind.BAD_AQI)))
        assertEquals(notes, visibleNotesAfterBanner(notes, decisionOf(WeatherBannerKind.HIGH_UV)))
    }

    @Test
    fun dedupe_noBanner_keepsNotesAsBefore() {
        val notes = listOf(rainNote, windNote, swingNote)
        assertEquals(notes, visibleNotesAfterBanner(notes, null))
        assertEquals(emptyList<RasitNote>(), visibleNotesAfterBanner(emptyList(), null))
        assertEquals(emptyList<RasitNote>(), visibleNotesAfterBanner(emptyList(), decisionOf(WeatherBannerKind.RAIN)))
    }

    @Test
    fun dedupe_integrationWithNoteEngine_rainBannerLeavesOnlyWindGust() {
        // Yağmur + 62 km/sa hamle: motor WIND_GUST + RAIN notu üretir; banner RAIN'dir.
        val forecast = baseForecast(currentWindGustKmh = 62.0, hourly = windyHourly())
        val decision = WeatherAlertEvaluator.bannerDecision(
            forecast = forecast,
            airQuality = null,
            settings = Settings(),
            now = NOW_MS,
            cityName = "İstanbul"
        )
        assertNotNull(decision)
        assertEquals(WeatherBannerKind.RAIN, decision!!.kind)
        val notes = RasitNoteEngine.evaluateAll(forecast, Settings(), NOW_MS)
        assertTrue(notes.any { it.kind == RasitNoteKind.RAIN })
        assertTrue(notes.any { it.kind == RasitNoteKind.WIND_GUST })
        val visible = visibleNotesAfterBanner(notes, decision)
        assertFalse("Banner RAIN iken RAIN notu gizlenir", visible.any { it.kind == RasitNoteKind.RAIN })
        assertEquals(RasitNoteKind.WIND_GUST, visible.first().kind)
    }

    @Test
    fun dedupe_integrationWithNoteEngine_rainOnlySuppressesNoteCompletely() {
        val forecast = baseForecast()
        val decision = WeatherAlertEvaluator.bannerDecision(
            forecast = forecast,
            airQuality = null,
            settings = Settings(),
            now = NOW_MS,
            cityName = "İstanbul"
        )
        assertNotNull(decision)
        val notes = RasitNoteEngine.evaluateAll(forecast, Settings(), NOW_MS)
        assertTrue(notes.any { it.kind == RasitNoteKind.RAIN })
        val visible = visibleNotesAfterBanner(notes, decision)
        assertFalse(visible.any { it.kind == RasitNoteKind.RAIN })
        // Isı farkı 4,7° eşiğin altında; geriye not kalmadığında UI not satırı çizmez.
        assertTrue(visible.none { it.kind == RasitNoteKind.RAIN })
    }

    // ------------------------------------------------------------ "Düne göre"

    private fun forecastWithDaily(
        currentTime: String = "2026-12-29T12:30",
        daily: List<DailyPoint>
    ): Forecast = baseForecast().copy(
        current = baseForecast().current.copy(time = currentTime),
        daily = daily
    )

    private fun day(date: String, maxC: Double?, minC: Double? = 5.0): DailyPoint = DailyPoint(
        date = date,
        weatherCode = 2,
        tempMaxC = maxC,
        tempMinC = minC,
        precipitationSumMm = 0.0,
        precipitationProbabilityMax = 0,
        sunrise = "${date}T08:28",
        sunset = "${date}T17:43",
        uvIndexMax = 2.0,
        windMaxKmh = 10.0,
        windGustsMaxKmh = 20.0
    )

    @Test
    fun yesterdayComparison_warmer_cooler_same() {
        val warmer = forecastWithDaily(
            daily = listOf(day("2026-12-28", 7.6), day("2026-12-29", 9.8), day("2026-12-30", 10.0))
        )
        assertEquals("Düne göre 2° daha sıcak", yesterdayComparisonText(warmer, Settings()))

        val cooler = forecastWithDaily(
            daily = listOf(day("2026-12-28", 12.0), day("2026-12-29", 9.8))
        )
        assertEquals("Düne göre 2° daha serin", yesterdayComparisonText(cooler, Settings()))

        val same = forecastWithDaily(
            daily = listOf(day("2026-12-28", 9.2), day("2026-12-29", 9.8))
        )
        assertEquals("Dünle aynı", yesterdayComparisonText(same, Settings()))

        val exactlyOne = forecastWithDaily(
            daily = listOf(day("2026-12-28", 8.8), day("2026-12-29", 9.8))
        )
        assertEquals("Düne göre 1° daha sıcak", yesterdayComparisonText(exactlyOne, Settings()))

        val minusOne = forecastWithDaily(
            daily = listOf(day("2026-12-28", 10.8), day("2026-12-29", 9.8))
        )
        assertEquals("Düne göre 1° daha serin", yesterdayComparisonText(minusOne, Settings()))
    }

    @Test
    fun yesterdayComparison_missingDataOrOldCache_isHidden() {
        // Eski önbellek: yalnız bugün ve sonrası var → dün yok → gizli.
        val noYesterday = forecastWithDaily(
            daily = listOf(day("2026-12-29", 9.8), day("2026-12-30", 10.0))
        )
        assertNull(yesterdayComparisonText(noYesterday, Settings()))

        // Dün var ama bugün yok → gizli.
        val noToday = forecastWithDaily(daily = listOf(day("2026-12-28", 7.6), day("2026-12-30", 10.0)))
        assertNull(yesterdayComparisonText(noToday, Settings()))

        // Eksik/geçersiz sıcaklık → gizli.
        val nullMax = forecastWithDaily(daily = listOf(day("2026-12-28", null), day("2026-12-29", 9.8)))
        assertNull(yesterdayComparisonText(nullMax, Settings()))
        val nullToday = forecastWithDaily(daily = listOf(day("2026-12-28", 7.6), day("2026-12-29", null)))
        assertNull(yesterdayComparisonText(nullToday, Settings()))

        // Boş/geçersiz current.time → gizli.
        val badTime = forecastWithDaily(currentTime = "", daily = listOf(day("2026-12-28", 7.6)))
        assertNull(yesterdayComparisonText(badTime, Settings()))
    }

    @Test
    fun yesterdayComparison_fahrenheitUsesDeltaConversion() {
        val daily = listOf(day("2026-12-28", 7.6), day("2026-12-29", 9.8))
        val forecast = forecastWithDaily(daily = daily)
        val fahrenheit = Settings(tempUnit = TempUnit.FAHRENHEIT)
        // 2,2 °C fark = 3,96 °F → 4°.
        assertEquals("Düne göre 4° daha sıcak", yesterdayComparisonText(forecast, fahrenheit))

        val cooler = forecastWithDaily(daily = listOf(day("2026-12-28", 12.0), day("2026-12-29", 9.8)))
        assertEquals("Düne göre 4° daha serin", yesterdayComparisonText(cooler, fahrenheit))

        // 0,6 °C < 1 °C eşiği → Fahrenheit'te de "Dünle aynı".
        val same = forecastWithDaily(daily = listOf(day("2026-12-28", 9.2), day("2026-12-29", 9.8)))
        assertEquals("Dünle aynı", yesterdayComparisonText(same, fahrenheit))
    }

    @Test
    fun heroDescription_joinsAtomsAndStaleLabel() {
        val description = heroDescription(
            temperature = "7°",
            status = "Hafif yağmur",
            apparent = "Hissedilen 5°",
            high = "En yüksek 10°",
            low = "En düşük 5°",
            yesterday = "Düne göre 2° daha sıcak",
            staleLabel = null
        )
        assertEquals(
            "7°, Hafif yağmur. Hissedilen 5°. En yüksek 10°. En düşük 5°. Düne göre 2° daha sıcak.",
            description
        )
        val stale = heroDescription(
            temperature = "7°",
            status = "Parçalı bulutlu",
            apparent = "Hissedilen 5°",
            high = null,
            low = null,
            yesterday = null,
            staleLabel = "Önbellek · 12:20"
        )
        assertEquals(
            "7°, Parçalı bulutlu. Hissedilen 5°. Önbellek · 12:20.",
            stale
        )
    }

    // ------------------------------------------------------------ canlı saat hizalama

    @Test
    fun liveHourIso_usesForecastOffset() {
        assertEquals("2026-12-29T12:00", liveHourIso(baseForecast(), NOW_MS))
        val utc = baseForecast().copy(utcOffsetSeconds = 0)
        assertEquals("2026-12-29T09:00", liveHourIso(utc, NOW_MS))
        assertNull(liveHourIso(baseForecast(), 0L))
        assertNull(liveHourIso(baseForecast(), -5L))
    }

    @Test
    fun anchoredHours_freshKeepsAll_staleDropsPastHours() {
        val forecast = baseForecast()
        val fresh = anchoredHours(forecast, NOW_MS) // 12:30 → canlı saat 12:00
        assertEquals(24, fresh.size)
        assertEquals("2026-12-29T12:00", fresh.first().time)

        // 14:10 yerel (11:10Z): 12:00 ve 13:00 geçmişte kaldı → ilk hücre 14:00.
        val at1410 = Instant.parse("2026-12-29T11:10:00Z").toEpochMilli()
        val stale = anchoredHours(forecast, at1410)
        assertEquals(22, stale.size)
        assertEquals("2026-12-29T14:00", stale.first().time)

        // 13:05 yerel → yalnız 12:00 düşer; "Şimdi" 13:00 olur.
        val at1305 = Instant.parse("2026-12-29T10:05:00Z").toEpochMilli()
        val slight = anchoredHours(forecast, at1305)
        assertEquals(23, slight.size)
        assertEquals("2026-12-29T13:00", slight.first().time)

        // Canlı saat ilk saatten önceyse (saat kayması) liste değişmez.
        val before = Instant.parse("2026-12-29T07:30:00Z").toEpochMilli() // 10:30 yerel
        assertEquals(24, anchoredHours(forecast, before).size)

        // now yoksa liste olduğu gibi kalır.
        assertEquals(24, anchoredHours(forecast, 0L).size)
    }

    @Test
    fun anchoredHours_emptyHourly_returnsEmpty() {
        val forecast = baseForecast().copy(hourly = emptyList())
        assertTrue(anchoredHours(forecast, NOW_MS).isEmpty())
    }

    // ------------------------------------------------------------ konum / pager / yükleme

    private val istanbul = SavedCity(
        id = "tr:34",
        name = "İstanbul",
        region = "İstanbul, Türkiye",
        country = "Türkiye",
        latitude = 41.0138,
        longitude = 28.9497
    )
    private val ilgin = SavedCity(
        id = "tr:42",
        name = "Ilgın",
        region = "Konya",
        country = "Türkiye",
        latitude = 38.279,
        longitude = 31.916
    )
    private val gpsCity = SavedCity(
        id = "gps",
        name = "Mevcut Konum",
        region = "Ilgın, Konya, Türkiye",
        country = "Türkiye",
        latitude = 38.28,
        longitude = 31.91,
        isGps = true
    )
    private val berlin = SavedCity(
        id = "de:berlin",
        name = "Berlin",
        region = "Berlin, Almanya",
        country = "Almanya",
        latitude = 52.52,
        longitude = 13.405
    )

    @Test
    fun headerTexts_useDisplayRegionWithoutTurkeySuffixForGps() {
        assertEquals("İstanbul", headerTitle(istanbul))
        assertEquals("İstanbul, Türkiye", headerSubtitle(istanbul))
        assertEquals("Konum: İstanbul, Türkiye. Şehir değiştirmek için dokunun", headerDescription(istanbul))

        // GPS: "Yakın:" ve ", Türkiye" yok; başlık "Mevcut Konum", alt satır "Ilgın, Konya".
        assertEquals("Mevcut Konum", headerTitle(gpsCity))
        assertEquals("Ilgın, Konya", headerSubtitle(gpsCity))
        assertEquals(
            "Konum: Mevcut konum, Ilgın, Konya. Şehir değiştirmek için dokunun",
            headerDescription(gpsCity)
        )
        assertEquals("Mevcut konum, Ilgın, Konya", locationLabel(gpsCity))

        // TR ilçe: başlık "Ilgın", alt satır "Konya".
        assertEquals("Ilgın", headerTitle(ilgin))
        assertEquals("Konya", headerSubtitle(ilgin))
        assertEquals("Ilgın, Konya", locationLabel(ilgin))

        // Yurt dışı: "Berlin", alt satır "Berlin, Almanya" (başlıkla aynı değil).
        assertEquals("Berlin", headerTitle(berlin))
        assertEquals("Berlin, Almanya", headerSubtitle(berlin))
        assertEquals("Berlin, Almanya", locationLabel(berlin))

        // Şehir yoksa başlık "Rasıt", alt satır yok.
        assertEquals("Rasıt", headerTitle(null))
        assertNull(headerSubtitle(null))
        assertEquals("Konum seçilmedi. Şehir seçmek için dokunun", headerDescription(null))
    }

    @Test
    fun citySwitcherRowDescriptions_matchHeaderFormat() {
        assertEquals("İstanbul, Türkiye. Seçili.", cityRowDescription(istanbul, selected = true))
        assertEquals("Ilgın, Konya.", cityRowDescription(ilgin, selected = false))
        assertEquals("Mevcut konum, Ilgın, Konya. Seçili.", cityRowDescription(gpsCity, selected = true))
        assertEquals("Berlin, Almanya.", cityRowDescription(berlin, selected = false))
    }

    @Test
    fun pagerIndicatorDescription_formatsCityCountAndName() {
        assertEquals("Şehir 3 / 12: İstanbul", pagerIndicatorDescription(2, 12, "İstanbul"))
        assertEquals("Şehir 1 / 2", pagerIndicatorDescription(0, 2, ""))
        assertEquals("Şehir 1 / 1: Ankara", pagerIndicatorDescription(-3, 1, "Ankara"))
        assertEquals("Şehir 2 / 2: Ankara", pagerIndicatorDescription(9, 2, "Ankara"))
    }

    @Test
    fun loadingMessage_isWarmForCustomServer() {
        assertEquals("Tahmin hazırlanıyor…", homeLoadingMessage(Settings()))
        val custom = Settings(serverPreset = ServerPreset.CUSTOM, customServerUrl = "https://ornek.ts.net")
        val message = homeLoadingMessage(custom)
        assertTrue(message.startsWith("Sunucu ısınıyor…"))
        assertTrue(message.contains("1–2 dakika"))
    }

    // ------------------------------------------------------------ AQI / polen

    private fun sampleAir(
        aqi: Int? = 46,
        time: String = "2026-12-29T12:00",
        pm25: Double? = 20.6,
        pm10: Double? = 28.5,
        ozone: Double? = 23.0,
        no2: Double? = 34.7,
        alder: Double? = 0.0,
        birch: Double? = 2.5,
        grass: Double? = null,
        mugwort: Double? = 0.0,
        olive: Double? = 0.0,
        ragweed: Double? = 0.0
    ): AirQuality = AirQuality(
        time = time,
        europeanAqi = aqi,
        pm25 = pm25,
        pm10 = pm10,
        ozone = ozone,
        nitrogenDioxide = no2,
        alderPollen = alder,
        birchPollen = birch,
        grassPollen = grass,
        mugwortPollen = mugwort,
        olivePollen = olive,
        ragweedPollen = ragweed
    )

    @Test
    fun aqiColorAndCategory_stayWithinApprovedBands() {
        assertEquals(LightPalette.accent, aqiColorFor(LightPalette, 20))
        assertEquals(LightPalette.accent, aqiColorFor(LightPalette, 40))
        assertEquals(LightPalette.text, aqiColorFor(LightPalette, 41))
        assertEquals(LightPalette.text, aqiColorFor(LightPalette, 60))
        assertEquals(LightPalette.warn, aqiColorFor(LightPalette, 61))
        assertEquals(LightPalette.warn, aqiColorFor(LightPalette, 150))
        assertEquals(LightPalette.muted, aqiColorFor(LightPalette, null))

        assertEquals(DarkPalette.accent, aqiColorFor(DarkPalette, 40))
        assertEquals(DarkPalette.text, aqiColorFor(DarkPalette, 60))
        assertEquals(DarkPalette.warn, aqiColorFor(DarkPalette, 61))

        assertEquals("İyi", Units.aqiCategory(15))
        assertEquals("Makul", Units.aqiCategory(40))
        assertEquals("Orta", Units.aqiCategory(46))
        assertEquals("Kötü", Units.aqiCategory(68))
        assertEquals("Çok kötü", Units.aqiCategory(90))
        assertEquals("Aşırı kötü", Units.aqiCategory(130))
        assertEquals("Veri yok", Units.aqiCategory(null))
    }

    @Test
    fun aqiHealthComment_coversEveryBandAndHighPollen() {
        assertEquals("Hava temiz; dışarıda rahatça vakit geçirebilirsiniz.", aqiHealthComment(30))
        assertEquals("Hava orta; hassas gruplar dışarıda uzun süre kalmamalı.", aqiHealthComment(46))
        assertEquals("Hava kirli; dışarıda uzun süre kalmayın.", aqiHealthComment(68))
        assertEquals("Hava çok kirli; mümkünse kısa süre dışarıda kalın.", aqiHealthComment(90))
        assertEquals("Hava aşırı kirli; mümkünse dışarı çıkmayın.", aqiHealthComment(130))
        assertEquals("Hava kalitesi verisi yok.", aqiHealthComment(null))

        // Polen yüksekse ek uyarı; eşik altında ek yok.
        assertFalse(aqiHealthComment(46, POLLEN_HIGH_THRESHOLD - 0.1).contains("Polen"))
        assertTrue(aqiHealthComment(46, POLLEN_HIGH_THRESHOLD).contains("Polen yüksek"))
        assertTrue(aqiHealthComment(46, 40.0).endsWith("maskeyi unutmayın."))
    }

    @Test
    fun pollenCardValue_avoidsFalseZeroAndPicksDominant() {
        // Tek anlamlı tür: 2,5 → "Huş 2,5 tane/m³"; 0,0 değerler baskın türü ezmez.
        assertEquals("Huş 2,5 tane/m³", pollenCardValue(sampleAir()))
        // 0,4 "0 tane/m³" olmamalı; tek ondalık korunur.
        assertEquals("Çimen 0,4 tane/m³", pollenCardValue(sampleAir(birch = 0.0, grass = 0.4)))
        // Büyük değer 0 ondalık.
        assertEquals("Çimen 12 tane/m³", pollenCardValue(sampleAir(birch = 0.0, grass = 12.4)))
        // Tümü null → veri yok.
        val noData = sampleAir(alder = null, birch = null, grass = null, mugwort = null, olive = null, ragweed = null)
        assertEquals("Polen verisi yok", pollenCardValue(noData))
        // Tümü 0 / 0,05 altı → ölçüm düşük.
        assertEquals("Ölçüm düşük", pollenCardValue(sampleAir(birch = 0.0, grass = 0.0)))
        assertEquals("Ölçüm düşük", pollenCardValue(sampleAir(birch = 0.04, grass = 0.0)))
        // 0,1 altı kartta da "Ölçüm düşük": detay sayfasıyla aynı eşik (0,08 önceden
        // kartta "Huş 0,1 tane/m³", sheet'te "Ölçüm düşük" diyordu).
        assertEquals("Ölçüm düşük", pollenCardValue(sampleAir(birch = 0.08, grass = 0.0)))
    }

    @Test
    fun pollenSheetStateAndRows_followDataAvailability() {
        val noData = sampleAir(alder = null, birch = null, grass = null, mugwort = null, olive = null, ragweed = null)
        assertEquals(PollenSheetState.NO_DATA, pollenSheetState(noData))
        assertTrue(pollenSheetRows(noData).isEmpty())

        val low = sampleAir(alder = 0.0, birch = 0.0, grass = 0.04)
        assertEquals(PollenSheetState.LOW, pollenSheetState(low))
        assertTrue(pollenSheetRows(low).isEmpty())

        val values = sampleAir(alder = 1.0, birch = 2.5, grass = 12.4, mugwort = 0.0)
        assertEquals(PollenSheetState.VALUES, pollenSheetState(values))
        val rows = pollenSheetRows(values)
        assertEquals(
            listOf("Kızılağaç", "Huş", "Çimen", "Pelin", "Zeytin", "Ambrosya"),
            rows.map { it.name }
        )
        assertEquals(listOf(1.0, 2.5, 12.4, 0.0, 0.0, 0.0), rows.map { it.value })
        assertEquals(listOf(false, false, true, false, false, false), rows.map { it.isDominant })
        assertEquals("Çimen: 12 tane/m³, en yüksek", pollenRowDescription(rows[2]))
        assertEquals("Pelin: 0,1'den az tane/m³", pollenRowDescription(rows[3]))
    }

    @Test
    fun formatPollen_neverRoundsSmallMeasurementsToZero() {
        // Units.formatPollen: 0,4 artık "0 tane/m³" değil; tam sıfır sözleşmesi korunur.
        assertEquals("0,4 tane/m³", Units.formatPollen(0.4))
        assertEquals("2,5 tane/m³", Units.formatPollen(2.5))
        assertEquals("12 tane/m³", Units.formatPollen(12.4))
        assertEquals("0 tane/m³", Units.formatPollen(0.0))
        assertEquals("0 tane/m³", Units.formatPollen(-0.0))
        assertEquals("—", Units.formatPollen(null))
        assertEquals("—", Units.formatPollen(Double.NaN))
        assertEquals("—", Units.formatPollen(Double.POSITIVE_INFINITY))

        // Sheet satırı: 0,1 altı "<0,1 tane/m³"; 0,4 tek ondalık; 12 tam.
        assertEquals("<0,1 tane/m³", formatPollenRow(0.0))
        assertEquals("<0,1 tane/m³", formatPollenRow(0.09))
        assertEquals("0,4 tane/m³", formatPollenRow(0.4))
        assertEquals("12 tane/m³", formatPollenRow(12.4))
        assertEquals("—", formatPollenRow(Double.NaN))
    }

    @Test
    fun aqiCardAndSheetTexts_exposeTimeAndEmptyStates() {
        val air = sampleAir()
        assertEquals("Hava kalitesi verisi · 12:00 itibarıyla", aqiCardMetaLine(air))
        assertEquals("Hava kalitesi verisi", aqiCardMetaLine(air.copy(time = "")))
        assertEquals("Avrupa Hava Kalitesi İndeksi · 12:00 itibarıyla", aqiSheetSubtitle(air))
        assertEquals("Avrupa Hava Kalitesi İndeksi", aqiSheetSubtitle(air.copy(time = "")))
        assertEquals("Hava kalitesi · veri yok", aqiEmptyText(airQualityFailed = false))
        assertEquals("Hava kalitesi · alınamadı", aqiEmptyText(airQualityFailed = true))

        val description = aqiCardDescription(air)
        assertTrue(description.contains("Avrupa AQI 46"))
        assertTrue(description.contains("Orta"))
        assertTrue(description.contains("Polen: Huş 2,5 tane/m³"))
        assertTrue(description.contains("Veri zamanı 12:00"))
        assertTrue(description.contains("Detay için dokunun"))

        val noAqi = air.copy(europeanAqi = null)
        val noAqiDescription = aqiCardDescription(noAqi)
        assertTrue(noAqiDescription.contains("Avrupa AQI —"))
        assertTrue(noAqiDescription.contains("Veri yok"))
    }

    @Test
    fun pollutantRowsAndSpokenTexts_useMicrogramsAndDashForMissing() {
        val air = sampleAir()
        val rows = pollutantRows(air)
        assertEquals(listOf("PM2.5", "PM10", "O₃", "NO₂"), rows.map { it.first })
        assertEquals(
            listOf("20,6 µg/m³", "28,5 µg/m³", "23,0 µg/m³", "34,7 µg/m³"),
            rows.map { it.second }
        )
        assertEquals("PM2.5: 20,6 mikrogram metreküp", pollutantDescription("PM2.5", air.pm25))
        assertEquals("PM10: veri yok", pollutantDescription("PM10", null))
        assertEquals("O₃: veri yok", pollutantDescription("O₃", Double.NaN))

        val missing = air.copy(pm25 = null, pm10 = null, ozone = null, nitrogenDioxide = null)
        assertEquals(listOf("—", "—", "—", "—"), pollutantRows(missing).map { it.second })
    }

    // ------------------------------------------------------------ fixture'lar

    private fun signal(
        kind: WeatherBannerKind,
        text: String,
        destination: BannerDestination,
        startTime: String? = null,
        icon: WeatherBannerIcon = bannerIconFor(kind)
    ): WeatherBannerSignal = WeatherBannerSignal(
        kind = kind,
        icon = icon,
        level = BannerLevel.MODERATE,
        priority = 10,
        text = text,
        accessibilityText = "$text. Erişilebilir açıklama.",
        destination = destination,
        startTime = startTime
    )

    private fun baseForecast(
        currentTime: String = "2026-12-29T12:30",
        currentWeatherCode: Int = 61,
        currentTempC: Double = 7.4,
        currentWindGustKmh: Double = 16.2,
        temperatureOffset: Double = 0.0,
        minutely: List<Minutely15Point>? = defaultMinutely(),
        hourly: List<HourlyPoint> = baseHourly(),
        daily: List<DailyPoint> = baseDaily()
    ): Forecast {
        val current = CurrentWeather(
            time = currentTime,
            temperatureC = currentTempC,
            apparentTemperatureC = currentTempC - 2.2,
            humidityPercent = 86,
            precipitationMm = 0.4,
            weatherCode = currentWeatherCode,
            cloudCoverPercent = 98,
            pressureHpa = 1017.3,
            windSpeedKmh = 8.2,
            windGustsKmh = currentWindGustKmh,
            windDirectionDeg = 247,
            isDay = true,
            dewPointC = currentTempC - 2.6
        )
        return Forecast(
            timezone = "Europe/Istanbul",
            utcOffsetSeconds = 10_800,
            fetchedAt = FETCHED_AT,
            latitude = 41.0138,
            longitude = 28.9497,
            current = current,
            hourly = hourly.map { it.copy(temperatureC = it.temperatureC?.plus(temperatureOffset)) },
            daily = daily,
            minutely15 = minutely
        )
    }

    private fun baseHourly(
        temperatureC: Double = 7.4,
        uvIndex: Double = 0.4,
        weatherCode: Int = 61,
        gustKmh: Double = 16.2
    ): List<HourlyPoint> {
        val start = LocalDate.of(2026, 12, 29).atTime(12, 0)
        return (0 until 24).map { index ->
            val time = start.plusHours(index.toLong())
            HourlyPoint(
                time = "${time.toLocalDate()}T${time.hour.toString().padStart(2, '0')}:00",
                temperatureC = temperatureC + (index % 4) * 0.4,
                precipitationProbability = if (weatherCode == 61) maxOf(70 - index * 2, 10) else 0,
                precipitationMm = if (weatherCode == 61) if (index < 6) 0.3 else 0.0 else 0.0,
                weatherCode = weatherCode,
                uvIndex = uvIndex,
                humidityPercent = 86 - (index % 5),
                windSpeedKmh = 8.2,
                windGustsKmh = gustKmh,
                isDay = time.hour in 8..17,
                pressureHpa = 1017.3,
                apparentTemperatureC = temperatureC - 2.0
            )
        }
    }

    private fun calmHourly(
        temperatureC: Double = 20.0,
        uvIndex: Double = 0.4,
        gustKmh: Double = 10.0
    ): List<HourlyPoint> {
        val start = LocalDate.of(2026, 12, 29).atTime(12, 0)
        return (0 until 24).map { index ->
            val time = start.plusHours(index.toLong())
            HourlyPoint(
                time = "${time.toLocalDate()}T${time.hour.toString().padStart(2, '0')}:00",
                temperatureC = temperatureC,
                precipitationProbability = 0,
                precipitationMm = 0.0,
                weatherCode = 2,
                uvIndex = uvIndex,
                humidityPercent = 55,
                windSpeedKmh = 5.0,
                windGustsKmh = gustKmh,
                isDay = time.hour in 8..17,
                pressureHpa = 1015.0,
                apparentTemperatureC = temperatureC - 1.0
            )
        }
    }

    private fun windyHourly(): List<HourlyPoint> = baseHourly().mapIndexed { index, hour ->
        if (index in 2..6) hour.copy(windGustsKmh = 62.0) else hour
    }

    private fun baseDaily(
        tempMax: Double = 9.8,
        tempMin: Double = 5.1,
        uvIndexMax: Double = 2.2
    ): List<DailyPoint> {
        val start = LocalDate.of(2026, 12, 28)
        val maxTemps = listOf(7.6, tempMax, 10.4, 11.2, 10.6, 9.4, 8.8, 9.6, 11.0, 12.1, 11.4)
        val minTemps = listOf(3.9, tempMin, 4.8, 5.6, 5.2, 4.4, 3.9, 4.2, 5.0, 5.8, 5.4)
        return (0 until 11).map { index ->
            val date = start.plusDays(index.toLong())
            DailyPoint(
                date = date.toString(),
                weatherCode = if (index == 0) 3 else 61,
                tempMaxC = maxTemps[index],
                tempMinC = minTemps[index],
                precipitationSumMm = 0.6,
                precipitationProbabilityMax = 30,
                sunrise = "${date}T08:28",
                sunset = "${date}T17:43",
                uvIndexMax = uvIndexMax,
                windMaxKmh = 13.8,
                windGustsMaxKmh = 26.3
            )
        }
    }

    private fun defaultMinutely(): List<Minutely15Point> = listOf(
        Minutely15Point("2026-12-29T12:45", 0.8, 75, 61),
        Minutely15Point("2026-12-29T13:00", 0.6, 65, 61),
        Minutely15Point("2026-12-29T13:15", 0.2, 45, 61),
        Minutely15Point("2026-12-29T13:30", 0.0, 20, 3)
    )

    private companion object {
        val NOW_MS: Long = Instant.parse("2026-12-29T09:30:00Z").toEpochMilli()
        val FETCHED_AT: Long = Instant.parse("2026-12-29T09:20:00Z").toEpochMilli()
    }
}
