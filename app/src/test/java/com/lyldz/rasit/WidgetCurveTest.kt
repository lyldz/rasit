package com.lyldz.rasit

import com.lyldz.rasit.data.model.CurrentWeather
import com.lyldz.rasit.data.model.DailyPoint
import com.lyldz.rasit.data.model.Forecast
import com.lyldz.rasit.data.model.HourlyPoint
import com.lyldz.rasit.data.model.TempUnit
import com.lyldz.rasit.widget.GlanceWidgetUpdater
import com.lyldz.rasit.widget.WidgetCurveMath
import com.lyldz.rasit.widget.WidgetDataLoader
import com.lyldz.rasit.widget.WidgetHour
import com.lyldz.rasit.widget.WidgetPaletteSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

class WidgetCurveTest {

    private fun hourly(
        time: String,
        temperatureC: Double? = 12.0,
        probability: Int? = 0,
        mm: Double? = 0.0,
        code: Int? = 3
    ) = HourlyPoint(
        time = time,
        temperatureC = temperatureC,
        precipitationProbability = probability,
        precipitationMm = mm,
        weatherCode = code,
        uvIndex = 0.5,
        humidityPercent = 60,
        windSpeedKmh = 5.0,
        windGustsKmh = 10.0,
        isDay = true
    )

    private fun forecast(
        hours: List<HourlyPoint>,
        currentTime: String = "2026-12-29T12:30"
    ) = Forecast(
        timezone = "Europe/Istanbul",
        utcOffsetSeconds = 10800,
        fetchedAt = 1_800_000_000_000L,
        latitude = 41.0,
        longitude = 29.0,
        current = CurrentWeather(
            time = currentTime,
            temperatureC = 14.0,
            apparentTemperatureC = 13.0,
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
        daily = listOf(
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
    )

    private fun hour(time: String, temp: Double? = 12.0, prob: Int? = 0, mm: Double? = 0.0) =
        WidgetHour(time = time, temperatureC = temp, precipitationProbability = prob, precipitationMm = mm)

    // ------------------------------------------------------------------ 6 saatlik veri seçimi

    @Test
    fun selectHours_picksCurrentPlusFiveFutureHoursAndPreservesMediumSelection() {
        val times = (8..20).map { "2026-12-29T${it.toString().padStart(2, '0')}:00" }
        val hours = times.mapIndexed { index, time ->
            hourly(
                time = time,
                temperatureC = 10.0 + index,
                probability = index * 7,
                mm = index * 0.1
            )
        }
        val forecast = forecast(hours)

        val curve = WidgetDataLoader.selectHours(
            forecast,
            skip = WidgetDataLoader.CURVE_WIDGET_SKIP,
            count = WidgetDataLoader.CURVE_WIDGET_HOURS
        )
        assertEquals(6, curve.size)
        assertEquals(
            listOf("12:00", "13:00", "14:00", "15:00", "16:00", "17:00"),
            curve.map { it.time.substring(11, 16) }
        )
        assertEquals(14.0, curve.first().temperatureC!!, 0.0001)
        assertEquals(28, curve.first().precipitationProbability)
        assertEquals(0.4, curve.first().precipitationMm!!, 0.0001)
        assertEquals(19.0, curve.last().temperatureC!!, 0.0001)
        assertEquals(63, curve.last().precipitationProbability)
        assertEquals(0.9, curve.last().precipitationMm!!, 0.0001)

        // Mevcut orta widget seçimi (mevcut saatten sonraki 4 saat) aynen korunur.
        val medium = WidgetDataLoader.selectHours(
            forecast,
            skip = WidgetDataLoader.MEDIUM_WIDGET_SKIP,
            count = WidgetDataLoader.MEDIUM_WIDGET_HOURS
        )
        assertEquals(
            listOf("13:00", "14:00", "15:00", "16:00"),
            medium.map { it.time.substring(11, 16) }
        )
        assertEquals(15.0, medium.first().temperatureC!!, 0.0001)
    }

    @Test
    fun selectHours_emptyPastAndInvalidValuesAreSafe() {
        val pastOnly = forecast(
            listOf(
                hourly("2026-12-29T08:00", temperatureC = 8.0),
                hourly("2026-12-29T09:00", temperatureC = 9.0)
            )
        )
        assertTrue(
            WidgetDataLoader.selectHours(pastOnly, skip = 0, count = 6).isEmpty()
        )

        val empty = forecast(emptyList())
        assertTrue(WidgetDataLoader.selectHours(empty, skip = 0, count = 6).isEmpty())
        assertTrue(WidgetDataLoader.selectHours(empty, skip = 0, count = 0).isEmpty())

        val invalid = forecast(
            listOf(
                hourly(
                    "2026-12-29T12:00",
                    temperatureC = Double.NaN,
                    probability = 150,
                    mm = Double.POSITIVE_INFINITY
                ),
                hourly(
                    "2026-12-29T13:00",
                    temperatureC = Double.NEGATIVE_INFINITY,
                    probability = -1,
                    mm = -0.5
                ),
                hourly(
                    "2026-12-29T14:00",
                    temperatureC = 16.0,
                    probability = 25,
                    mm = 0.0
                )
            )
        )
        val selected = WidgetDataLoader.selectHours(invalid, skip = 0, count = 6)
        assertEquals(3, selected.size)
        assertNull(selected[0].temperatureC)
        assertNull(selected[0].precipitationProbability)
        assertNull(selected[0].precipitationMm)
        assertNull(selected[1].temperatureC)
        assertNull(selected[1].precipitationProbability)
        assertNull(selected[1].precipitationMm)
        assertEquals(16.0, selected[2].temperatureC!!, 0.0001)
        assertEquals(25, selected[2].precipitationProbability)
        assertEquals(0.0, selected[2].precipitationMm!!, 0.0001)
    }

    // ------------------------------------------------------------------ Eğri geometrisi

    @Test
    fun buildModel_normalizesSixHourCurveIntoFractions() {
        val times = (12..17).map { "2026-12-29T$it:00" }
        val hours = times.zip(listOf(10.0, 12.0, 14.0, 16.0, 14.0, 12.0)) { time, temp ->
            hour(time, temp)
        }
        val model = WidgetCurveMath.buildModel(hours)

        assertTrue(model.hasTemperatureCurve)
        assertEquals(6, model.points.size)
        assertEquals(10.0, model.minTempC!!, 0.0001)
        assertEquals(16.0, model.maxTempC!!, 0.0001)
        val expectedX = listOf(0f, 0.2f, 0.4f, 0.6f, 0.8f, 1f)
        val expectedY = listOf(0f, 1f / 3f, 2f / 3f, 1f, 2f / 3f, 1f / 3f)
        for (index in model.points.indices) {
            val point = model.points[index]
            assertEquals(index, point.slot)
            assertEquals(expectedX[index], point.xFraction, 0.0001f)
            assertEquals(expectedY[index], point.temperatureFraction, 0.0001f)
            assertTrue(point.xFraction in 0f..1f)
            assertTrue(point.temperatureFraction in 0f..1f)
        }
        assertEquals(1, WidgetCurveMath.contiguousRuns(model.points).size)
        assertEquals(6, WidgetCurveMath.contiguousRuns(model.points).first().size)
    }

    @Test
    fun buildModel_constantTemperatureAndMissingPointsAreHandled() {
        val constant = (0 until 6).map { hour("2026-12-29T${12 + it}:00", 12.0) }
        val constantModel = WidgetCurveMath.buildModel(constant)
        assertTrue(constantModel.hasTemperatureCurve)
        assertTrue(constantModel.points.all { it.temperatureFraction == 0.5f })
        assertEquals(12.0, constantModel.minTempC!!, 0.0001)
        assertEquals(12.0, constantModel.maxTempC!!, 0.0001)

        // Eksik/geçersiz sıcaklıklar atlanır; x oranı 6 saatlik dilime göre korunur.
        val gapHours = listOf(
            hour("2026-12-29T12:00", 12.0),
            hour("2026-12-29T13:00", null),
            hour("2026-12-29T14:00", 14.0),
            hour("2026-12-29T15:00", 15.0),
            hour("2026-12-29T16:00", Double.NaN),
            hour("2026-12-29T17:00", 17.0)
        )
        val gapModel = WidgetCurveMath.buildModel(gapHours)
        assertTrue(gapModel.hasTemperatureCurve)
        assertEquals(listOf(0, 2, 3, 5), gapModel.points.map { it.slot })
        assertEquals(0f, gapModel.points[0].xFraction, 0.0001f)
        assertEquals(0.4f, gapModel.points[1].xFraction, 0.0001f)
        assertEquals(0.6f, gapModel.points[2].xFraction, 0.0001f)
        assertEquals(1f, gapModel.points[3].xFraction, 0.0001f)
        assertEquals(12.0, gapModel.minTempC!!, 0.0001)
        assertEquals(17.0, gapModel.maxTempC!!, 0.0001)
        val runs = WidgetCurveMath.contiguousRuns(gapModel.points)
        assertEquals(listOf(1, 2, 1), runs.map { it.size })
    }

    @Test
    fun buildModel_emptyInsufficientOrIsolatedPointsHaveNoDrawableCurve() {
        assertFalse(WidgetCurveMath.buildModel(emptyList()).hasTemperatureCurve)

        val single = WidgetCurveMath.buildModel(
            listOf(hour("2026-12-29T12:00", 12.0), hour("2026-12-29T13:00", null))
        )
        assertFalse(single.hasTemperatureCurve)
        assertNull(single.minTempC)
        assertNull(single.maxTempC)

        // İki geçerli nokta var ama ardışık değil; çizgi parçası oluşmaz.
        val isolated = WidgetCurveMath.buildModel(
            listOf(
                hour("2026-12-29T12:00", 12.0),
                hour("2026-12-29T13:00", null),
                hour("2026-12-29T14:00", 14.0)
            )
        )
        assertFalse(isolated.hasTemperatureCurve)
        assertNull(isolated.minTempC)
        assertNull(isolated.maxTempC)

        val allInvalid = WidgetCurveMath.buildModel(
            listOf(
                hour("2026-12-29T12:00", Double.NaN),
                hour("2026-12-29T13:00", Double.POSITIVE_INFINITY),
                hour("2026-12-29T14:00", null)
            )
        )
        assertFalse(allInvalid.hasTemperatureCurve)
        assertTrue(allInvalid.points.isEmpty())
    }

    // ------------------------------------------------------------------ Yağış özeti ve çubuklar

    @Test
    fun rainSummary_calculatesProbabilityTotalMmAndText() {
        val rainy = WidgetCurveMath.rainSummary(
            listOf(
                hour("t1", prob = 0, mm = 0.2),
                hour("t2", prob = 10, mm = 1.5),
                hour("t3", prob = 20, mm = Double.NaN),
                hour("t4", prob = 150, mm = -1.0),
                hour("t5", prob = -5, mm = Double.POSITIVE_INFINITY),
                hour("t6", prob = null, mm = null)
            )
        )
        assertEquals(20, rainy.maxProbability)
        assertEquals(1.7, rainy.totalPrecipitationMm!!, 0.0001)
        assertTrue(rainy.hasRain)
        assertTrue(rainy.hasData)
        assertEquals("Yağış %20 · 1,7 mm", WidgetCurveMath.rainSummaryText(rainy))

        val dry = WidgetCurveMath.rainSummary(
            listOf(
                hour("t1", prob = 0, mm = 0.0),
                hour("t2", prob = 0, mm = 0.0)
            )
        )
        assertEquals(0, dry.maxProbability)
        assertEquals(0.0, dry.totalPrecipitationMm!!, 0.0001)
        assertFalse(dry.hasRain)
        assertTrue(dry.hasData)
        assertEquals("Yağış yok · %0 · 0,0 mm", WidgetCurveMath.rainSummaryText(dry))

        val empty = WidgetCurveMath.rainSummary(
            listOf(hour("t1", prob = null, mm = null))
        )
        assertNull(empty.maxProbability)
        assertNull(empty.totalPrecipitationMm)
        assertFalse(empty.hasRain)
        assertFalse(empty.hasData)
        assertEquals("Yağış verisi yok", WidgetCurveMath.rainSummaryText(empty))

        // Düşük olasılık ve sıfır mm: yağış yok kabul edilir, yüzde bilgisi korunur.
        val trace = WidgetCurveMath.rainSummary(
            listOf(hour("t1", prob = 5, mm = 0.0))
        )
        assertFalse(trace.hasRain)
        assertEquals("Yağış yok · %5 · 0,0 mm", WidgetCurveMath.rainSummaryText(trace))

        // Yalnız olasılık veya yalnız mm varsa da özet güvenli biçimde üretilir.
        val probabilityOnly = WidgetCurveMath.rainSummary(
            listOf(hour("t1", prob = 70, mm = null))
        )
        assertTrue(probabilityOnly.hasRain)
        assertEquals("Yağış %70", WidgetCurveMath.rainSummaryText(probabilityOnly))

        val mmOnly = WidgetCurveMath.rainSummary(
            listOf(hour("t1", prob = null, mm = 2.34))
        )
        assertTrue(mmOnly.hasRain)
        assertEquals("Yağış 2,3 mm", WidgetCurveMath.rainSummaryText(mmOnly))

        // Toplam taşması çökmez; sonlu olmayan toplam "veri yok" gibi ele alınır.
        val overflow = WidgetCurveMath.rainSummary(
            listOf(
                hour("t1", prob = null, mm = Double.MAX_VALUE),
                hour("t2", prob = null, mm = Double.MAX_VALUE)
            )
        )
        assertNull(overflow.totalPrecipitationMm)
        assertEquals("Yağış verisi yok", WidgetCurveMath.rainSummaryText(overflow))
    }

    @Test
    fun rainBars_preferProbabilityAndFallBackToMmNormalization() {
        val byProbability = WidgetCurveMath.rainBarFractions(
            listOf(
                hour("t1", prob = 0, mm = 5.0),
                hour("t2", prob = 20, mm = 0.0),
                hour("t3", prob = 50, mm = 0.0),
                hour("t4", prob = null, mm = 0.0),
                hour("t5", prob = 100, mm = 0.0),
                hour("t6", prob = 120, mm = 0.0)
            )
        )
        assertEquals(0f, byProbability[0]!!, 0.0001f)
        assertEquals(0.2f, byProbability[1]!!, 0.0001f)
        assertEquals(0.5f, byProbability[2]!!, 0.0001f)
        assertNull(byProbability[3])
        assertEquals(1f, byProbability[4]!!, 0.0001f)
        assertNull(byProbability[5])

        val byMm = WidgetCurveMath.rainBarFractions(
            listOf(
                hour("t1", prob = null, mm = 0.0),
                hour("t2", prob = null, mm = 1.0),
                hour("t3", prob = null, mm = 4.0),
                hour("t4", prob = null, mm = Double.NaN),
                hour("t5", prob = null, mm = -1.0),
                hour("t6", prob = null, mm = null)
            )
        )
        assertEquals(0f, byMm[0]!!, 0.0001f)
        assertEquals(0.25f, byMm[1]!!, 0.0001f)
        assertEquals(1f, byMm[2]!!, 0.0001f)
        assertNull(byMm[3])
        assertNull(byMm[4])
        assertNull(byMm[5])

        val noBars = WidgetCurveMath.rainBarFractions(
            listOf(
                hour("t1", prob = null, mm = 0.0),
                hour("t2", prob = null, mm = Double.POSITIVE_INFINITY)
            )
        )
        assertTrue(noBars.all { it == null })
        assertTrue(WidgetCurveMath.rainBarFractions(emptyList()).isEmpty())
    }

    @Test
    fun hourLabels_andCurveDescriptionAreReadable() {
        assertEquals("Şimdi", WidgetCurveMath.formatHourLabel(0, "2026-12-29T12:00"))
        assertEquals("13:00", WidgetCurveMath.formatHourLabel(1, "2026-12-29T13:00"))
        assertEquals("—", WidgetCurveMath.formatHourLabel(1, "gecersiz"))
        assertEquals("—", WidgetCurveMath.formatHourLabel(0, null))

        val hours = listOf(
            hour("2026-12-29T12:00", 12.0, prob = 60, mm = 1.2),
            hour("2026-12-29T13:00", 14.0, prob = 20, mm = 0.0),
            hour("2026-12-29T14:00", 16.0, prob = 0, mm = 0.0),
            hour("2026-12-29T15:00", 17.0, prob = 0, mm = 0.0),
            hour("2026-12-29T16:00", 15.0, prob = 0, mm = 0.0),
            hour("2026-12-29T17:00", 13.0, prob = 0, mm = 0.0)
        )
        val model = WidgetCurveMath.buildModel(hours)
        val description = WidgetCurveMath.curveDescription(model, TempUnit.CELSIUS)
        assertTrue(description.contains("12° ile 17° arası"))
        assertTrue(description.contains("Şimdi 12°"))
        assertTrue(description.contains("13:00 14°"))
        assertTrue(description.contains("Yağış %60 · 1,2 mm"))

        val fahrenheit = WidgetCurveMath.curveDescription(model, TempUnit.FAHRENHEIT)
        assertTrue(fahrenheit.contains("54°"))
    }

    // ------------------------------------------------------------------ Kayıt / palet / güncelleyici

    @Test
    fun widgetUpdater_targetsAllThreeGlanceWidgets() {
        val names = GlanceWidgetUpdater.widgetsForUpdate().map { it::class.simpleName }
        assertEquals(
            listOf("RasitSmallWidget", "RasitMediumWidget", "RasitCurveWidget"),
            names
        )
    }

    @Test
    fun paletteSpec_matchesArduazAndStoneLightAndPureOledDarkWithContrast() {
        assertEquals(0xFFF5F4EF.toInt(), WidgetPaletteSpec.LIGHT_BACKGROUND)
        assertEquals(0xFFECEAE2.toInt(), WidgetPaletteSpec.LIGHT_SURFACE)
        assertEquals(0xFF285875.toInt(), WidgetPaletteSpec.LIGHT_ACCENT)
        assertEquals(0xFF9A4D0D.toInt(), WidgetPaletteSpec.LIGHT_WARN)
        assertEquals(0xFF000000.toInt(), WidgetPaletteSpec.DARK_BACKGROUND)
        assertEquals(0xFF101214.toInt(), WidgetPaletteSpec.DARK_SURFACE)
        assertEquals(0xFF6BA4C8.toInt(), WidgetPaletteSpec.DARK_ACCENT)
        assertEquals(0xFFE59B4C.toInt(), WidgetPaletteSpec.DARK_WARN)

        fun assertContrast(name: String, foreground: Int, background: Int) {
            val ratio = contrast(foreground, background)
            assertTrue("$name kontrastı düşük: $ratio", ratio >= 4.5)
        }
        // Açık tema
        assertContrast("açık eğri/zemin", WidgetPaletteSpec.LIGHT_ACCENT, WidgetPaletteSpec.LIGHT_BACKGROUND)
        assertContrast("açık eğri/yüzey", WidgetPaletteSpec.LIGHT_ACCENT, WidgetPaletteSpec.LIGHT_SURFACE)
        assertContrast("açık yağış çubuğu/yüzey", WidgetPaletteSpec.LIGHT_WARN, WidgetPaletteSpec.LIGHT_SURFACE)
        assertContrast("açık metin/zemin", WidgetPaletteSpec.LIGHT_TEXT, WidgetPaletteSpec.LIGHT_BACKGROUND)
        // Saf OLED koyu tema
        assertContrast("koyu eğri/zemin", WidgetPaletteSpec.DARK_ACCENT, WidgetPaletteSpec.DARK_BACKGROUND)
        assertContrast("koyu eğri/yüzey", WidgetPaletteSpec.DARK_ACCENT, WidgetPaletteSpec.DARK_SURFACE)
        assertContrast("koyu yağış çubuğu/yüzey", WidgetPaletteSpec.DARK_WARN, WidgetPaletteSpec.DARK_SURFACE)
        assertContrast("koyu metin/zemin", WidgetPaletteSpec.DARK_TEXT, WidgetPaletteSpec.DARK_BACKGROUND)
    }

    private fun channelLuminance(channel: Int): Double {
        val c = channel / 255.0
        return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }

    private fun luminance(color: Int): Double {
        val r = channelLuminance((color shr 16) and 0xFF)
        val g = channelLuminance((color shr 8) and 0xFF)
        val b = channelLuminance(color and 0xFF)
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    private fun contrast(a: Int, b: Int): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }
}
