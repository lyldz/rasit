package com.lyldz.rasit

import com.lyldz.rasit.data.model.DailyPoint
import com.lyldz.rasit.data.model.HourlyPoint
import com.lyldz.rasit.data.model.TempUnit
import com.lyldz.rasit.util.PressureDirection
import com.lyldz.rasit.util.WeatherInsights
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MetricInsightsTest {

    private fun hourly(
        time: String,
        temp: Double? = 10.0,
        pressure: Double? = null,
        humidity: Int? = 60,
        wind: Double? = 5.0,
        uv: Double? = null,
        precip: Double? = 0.0
    ) = HourlyPoint(
        time = time,
        temperatureC = temp,
        precipitationProbability = 0,
        precipitationMm = precip,
        weatherCode = 3,
        uvIndex = uv,
        humidityPercent = humidity,
        windSpeedKmh = wind,
        windGustsKmh = wind?.plus(5.0),
        isDay = true,
        pressureHpa = pressure
    )

    private fun daily(
        date: String = "2026-12-29",
        sunrise: String? = "2026-12-29T08:28",
        sunset: String? = "2026-12-29T17:43",
        min: Double? = 5.1,
        max: Double? = 10.0,
        precip: Double? = 0.6
    ) = DailyPoint(
        date = date,
        weatherCode = 61,
        tempMaxC = max,
        tempMinC = min,
        precipitationSumMm = precip,
        precipitationProbabilityMax = 95,
        sunrise = sunrise,
        sunset = sunset,
        uvIndexMax = 2.2,
        windMaxKmh = 13.8,
        windGustsMaxKmh = 26.3
    )

    // ---- 3 saatlik basınç eğilimi ----

    @Test
    fun pressureTrend_usesLatestPastHourAndExactThreeHoursBeforeByTimestamp() {
        val hours = listOf(
            hourly("2026-12-29T08:00", pressure = 1014.0),
            hourly("2026-12-29T05:00", pressure = 1013.0)
        )
        val rising = WeatherInsights.pressureTrend(hours, "2026-12-29T08:30")
        assertNotNull(rising)
        assertEquals(1.0, rising!!.deltaHpa, 0.0001)
        assertEquals(PressureDirection.RISING, rising.direction)
        assertEquals("↑", rising.direction.arrow)
        assertEquals("Yükseliyor", rising.direction.label)

        // Gelecekteki saat yok sayılır; en güncel geçmiş saat 08:00 olarak kalır.
        val withFuture = hours + hourly("2026-12-29T09:00", pressure = 1050.0)
        val futureIgnored = WeatherInsights.pressureTrend(withFuture, "2026-12-29T08:30")
        assertNotNull(futureIgnored)
        assertEquals(1.0, futureIgnored!!.deltaHpa, 0.0001)
    }

    @Test
    fun pressureTrend_thresholdsAtPlusMinusOneHpaAndSteadyBetween() {
        fun trend(earlier: Double, latest: Double): PressureDirection? =
            WeatherInsights.pressureTrend(
                listOf(
                    hourly("2026-12-29T05:00", pressure = earlier),
                    hourly("2026-12-29T08:00", pressure = latest)
                ),
                "2026-12-29T08:30"
            )?.direction

        assertEquals(PressureDirection.RISING, trend(1013.0, 1014.0))
        assertEquals(PressureDirection.RISING, trend(1013.0, 1014.1))
        assertEquals(PressureDirection.FALLING, trend(1014.0, 1013.0))
        assertEquals(PressureDirection.FALLING, trend(1014.0, 1012.9))
        assertEquals(PressureDirection.STEADY, trend(1013.0, 1013.99))
        assertEquals(PressureDirection.STEADY, trend(1014.0, 1013.01))
        assertEquals(PressureDirection.STEADY, trend(1013.0, 1013.0))
    }

    @Test
    fun pressureTrend_returnsNullWhenLatestPointIsStaleBeyond90Minutes() {
        val hours = listOf(
            hourly("2026-12-29T05:00", pressure = 1013.0),
            hourly("2026-12-29T08:00", pressure = 1014.0)
        )
        // Tam 90 dakika kabul; 91 dakika bayat sayılır.
        assertNotNull(WeatherInsights.pressureTrend(hours, "2026-12-29T09:30"))
        assertNull(WeatherInsights.pressureTrend(hours, "2026-12-29T09:31"))
        assertNull(WeatherInsights.pressureTrend(hours, "2026-12-29T10:00"))
    }

    @Test
    fun pressureTrend_returnsNullWhenWindowMissingOrValuesInvalid() {
        // 05:00 yok: aradaki saatler olsa bile tam 3 saat öncesi eşleşmez.
        assertNull(
            WeatherInsights.pressureTrend(
                listOf(
                    hourly("2026-12-29T04:00", pressure = 1013.0),
                    hourly("2026-12-29T06:00", pressure = 1013.5),
                    hourly("2026-12-29T08:00", pressure = 1014.0)
                ),
                "2026-12-29T08:30"
            )
        )
        // Eksik basınç alanı veya sonlu olmayan değer "veri yok" sayılır.
        assertNull(
            WeatherInsights.pressureTrend(
                listOf(
                    hourly("2026-12-29T05:00", pressure = null),
                    hourly("2026-12-29T08:00", pressure = 1014.0)
                ),
                "2026-12-29T08:30"
            )
        )
        assertNull(
            WeatherInsights.pressureTrend(
                listOf(
                    hourly("2026-12-29T05:00", pressure = 1013.0),
                    hourly("2026-12-29T08:00", pressure = Double.NaN)
                ),
                "2026-12-29T08:30"
            )
        )
        assertNull(
            WeatherInsights.pressureTrend(
                listOf(
                    hourly("2026-12-29T05:00", pressure = Double.POSITIVE_INFINITY),
                    hourly("2026-12-29T08:00", pressure = 1014.0)
                ),
                "2026-12-29T08:30"
            )
        )
        // Geçersiz "şimdi" veya boş liste.
        assertNull(WeatherInsights.pressureTrend(hourlyList(), "bozuk"))
        assertNull(WeatherInsights.pressureTrend(emptyList(), "2026-12-29T08:30"))
    }

    private fun hourlyList() = listOf(
        hourly("2026-12-29T05:00", pressure = 1013.0),
        hourly("2026-12-29T08:00", pressure = 1014.0)
    )

    @Test
    fun pressureLevelAndContextLabels_distinguishSteadyFromInsufficientData() {
        assertNull(WeatherInsights.pressureLevelLabel(null))
        assertNull(WeatherInsights.pressureLevelLabel(Double.NaN))
        assertNull(WeatherInsights.pressureLevelLabel(Double.POSITIVE_INFINITY))
        assertEquals("Yüksek", WeatherInsights.pressureLevelLabel(1017.3))
        assertEquals("Yüksek", WeatherInsights.pressureLevelLabel(1015.0))
        assertEquals("Normal", WeatherInsights.pressureLevelLabel(1014.9))
        assertEquals("Düşük", WeatherInsights.pressureLevelLabel(1000.0))
        assertEquals("Düşük", WeatherInsights.pressureLevelLabel(999.9))

        val steady = WeatherInsights.pressureTrend(
            listOf(
                hourly("2026-12-29T05:00", pressure = 1017.0),
                hourly("2026-12-29T08:00", pressure = 1017.4)
            ),
            "2026-12-29T08:30"
        )
        assertEquals("Yüksek · Sabit →", WeatherInsights.pressureContextLabel(1017.3, steady))
        assertEquals("Yüksek · Eğilim yok", WeatherInsights.pressureContextLabel(1017.3, null))
        assertEquals("Sabit →", WeatherInsights.pressureContextLabel(null, steady))
        assertEquals("Veri yok", WeatherInsights.pressureContextLabel(null, null))
        assertEquals("Sabit →", WeatherInsights.pressureContextLabel(Double.NaN, steady))
    }

    // ---- 8 yönlü rüzgâr ----

    @Test
    fun windCompass_mapsEightSectorsWithConsistentArrowAndTurkishCode() {
        val expected = mapOf(
            0 to "↑ K",
            45 to "↗ KD",
            90 to "→ D",
            135 to "↘ GD",
            180 to "↓ G",
            225 to "↙ GB",
            270 to "← B",
            315 to "↖ KB"
        )
        expected.forEach { (deg, label) ->
            val compass = WeatherInsights.windCompass(deg)
            assertNotNull("Yön $deg için sonuç bekleniyordu", compass)
            assertEquals(label, compass!!.label)
            assertEquals(WeatherInsights.windDirectionLabel(deg), compass.label)
        }
        // Meteorolojik "kuzeyden gelen" semantiği: 0° kuzey (K), 90° doğu (D).
        assertEquals("Kuzey", WeatherInsights.windCompass(0)!!.name)
        assertEquals("↑", WeatherInsights.windCompass(0)!!.arrow)
        assertEquals("K", WeatherInsights.windCompass(0)!!.code)
        assertEquals("Doğu", WeatherInsights.windCompass(90)!!.name)
        assertEquals("→", WeatherInsights.windCompass(90)!!.arrow)
        assertEquals("D", WeatherInsights.windCompass(90)!!.code)
        // Örnekteki "↗ KD" 45° kuzeydoğu yönündedir.
        assertEquals("↗ KD", WeatherInsights.windCompass(45)!!.label)
    }

    @Test
    fun windCompass_roundsBoundariesWrapsAndHandlesMissingDirection() {
        assertNull(WeatherInsights.windCompass(null))
        assertEquals("", WeatherInsights.windDirectionLabel(null))
        assertEquals("↑ K", WeatherInsights.windCompass(22)!!.label)
        assertEquals("↗ KD", WeatherInsights.windCompass(23)!!.label)
        assertEquals("↑ K", WeatherInsights.windCompass(360)!!.label)
        assertEquals("↖ KB", WeatherInsights.windCompass(337)!!.label)
        assertEquals("↑ K", WeatherInsights.windCompass(338)!!.label)
        assertEquals("← B", WeatherInsights.windCompass(-90)!!.label)
        assertEquals("↖ KB", WeatherInsights.windCompass(-45)!!.label)
        assertEquals("↙ GB", WeatherInsights.windCompass(247)!!.label)
        assertEquals("← B", WeatherInsights.windCompass(248)!!.label)
    }

    // ---- Nem ve çiy noktası ----

    @Test
    fun dewPointComfortLabel_usesSpreadAndFrostRisk() {
        assertEquals("Kuru", WeatherInsights.dewPointComfortLabel(20.0, 2.0))
        assertEquals("Rahat", WeatherInsights.dewPointComfortLabel(20.0, 10.0))
        assertEquals("Nemli", WeatherInsights.dewPointComfortLabel(20.0, 18.0))
        assertEquals("Kırağı riski", WeatherInsights.dewPointComfortLabel(1.5, -1.0))
        assertEquals("Kırağı riski", WeatherInsights.dewPointComfortLabel(0.0, 0.0))
        // Sıcak ama çok kuru havada çiy noktası 0 altı olsa bile kırağı riski denmez.
        assertEquals("Kuru", WeatherInsights.dewPointComfortLabel(25.0, -1.0))
        // Eksik veya sonlu olmayan değerlerde boş/güvenli fallback.
        assertEquals("", WeatherInsights.dewPointComfortLabel(null, 4.0))
        assertEquals("", WeatherInsights.dewPointComfortLabel(7.0, null))
        assertEquals("", WeatherInsights.dewPointComfortLabel(Double.NaN, 4.0))
        assertEquals("", WeatherInsights.dewPointComfortLabel(7.0, Double.POSITIVE_INFINITY))
    }

    @Test
    fun humidityContextLabel_prefersDewPointSpreadAndFallsBackToHumidity() {
        assertEquals("Nemli", WeatherInsights.humidityContextLabel(86, 7.0, 4.8))
        assertEquals("Rahat", WeatherInsights.humidityContextLabel(86, 20.0, 10.0))
        assertEquals("Kırağı riski", WeatherInsights.humidityContextLabel(80, 1.0, -2.0))
        // Sıcaklık/çiy yoksa bağıl nemden güvenli fallback.
        assertEquals("Kuru", WeatherInsights.humidityContextLabel(20, null, null))
        assertEquals("Rahat", WeatherInsights.humidityContextLabel(50, null, null))
        assertEquals("Nemli", WeatherInsights.humidityContextLabel(80, null, null))
        assertEquals("", WeatherInsights.humidityContextLabel(null, null, null))
        assertEquals("", WeatherInsights.humidityContextLabel(150, null, null))
        // Sıcaklık/çiy geçersizse yüzde fallback'e düşer.
        assertEquals("Nemli", WeatherInsights.humidityContextLabel(80, Double.NaN, 4.8))
    }

    @Test
    fun dewPointFromHumidity_derivesFiniteValueAndRejectsInvalidInput() {
        val dew = WeatherInsights.dewPointFromHumidity(20.0, 50)
        assertNotNull(dew)
        assertEquals(9.26, dew!!, 0.05)
        assertEquals(20.0, WeatherInsights.dewPointFromHumidity(20.0, 100)!!, 0.01)
        assertEquals(0.0, WeatherInsights.dewPointFromHumidity(0.0, 100)!!, 0.01)
        assertNull(WeatherInsights.dewPointFromHumidity(null, 50))
        assertNull(WeatherInsights.dewPointFromHumidity(Double.NaN, 50))
        assertNull(WeatherInsights.dewPointFromHumidity(20.0, null))
        assertNull(WeatherInsights.dewPointFromHumidity(20.0, 0))
        assertNull(WeatherInsights.dewPointFromHumidity(20.0, 101))
        // Magnus paydası sıfır veya negatif olduğunda bölme yapılmadan veri yok döner.
        assertNull(WeatherInsights.dewPointFromHumidity(-243.12, 50))
        assertNull(WeatherInsights.dewPointFromHumidity(-243.13, 50))
        assertNull(WeatherInsights.dewPointFromHumidity(-300.0, 80))
        val veryCold = WeatherInsights.dewPointFromHumidity(-100.0, 50)
        assertNotNull(veryCold)
        assertTrue(veryCold!!.isFinite() && veryCold < 0.0)
    }

    // ---- Yerel gün dilimleme (DailyRow) ----

    @Test
    fun localDayTimeline_slicesNormalDayInCityTimezone() {
        val hours = (0 until 24).map { h ->
            hourly("2026-12-29T${h.toString().padStart(2, '0')}:00", temp = 5.0 + h * 0.2)
        }
        val extra = listOf(
            hourly("2026-12-28T23:00", temp = 4.0),
            hourly("2026-12-30T00:00", temp = 5.0)
        )
        val timeline = WeatherInsights.localDayTimeline(
            hourly = hours + extra,
            date = "2026-12-29",
            timezone = "Europe/Istanbul",
            utcOffsetSeconds = 10800
        )
        assertNotNull(timeline)
        assertEquals(24, timeline!!.dayLengthHours)
        assertTrue(timeline.hasHourlyData)
        assertEquals(24, timeline.points.size)
        assertEquals("2026-12-29T00:00", timeline.points.first().hour.time)
        assertEquals("2026-12-29T23:00", timeline.points.last().hour.time)
        assertEquals(0f, timeline.points.first().fraction, 0.0001f)
        assertEquals(23f / 24f, timeline.points.last().fraction, 0.0001f)
    }

    @Test
    fun localDayTimeline_handlesDstSpringForwardAs23Hours() {
        val springTimes = buildList {
            add("2026-03-29T00:00")
            add("2026-03-29T01:00")
            for (h in 3..23) add("2026-03-29T${h.toString().padStart(2, '0')}:00")
        }
        val timeline = WeatherInsights.localDayTimeline(
            hourly = springTimes.map { hourly(it) },
            date = "2026-03-29",
            timezone = "Europe/Berlin",
            utcOffsetSeconds = 3600
        )
        assertNotNull(timeline)
        assertEquals(23, timeline!!.dayLengthHours)
        assertEquals(23, timeline.points.size)
        assertEquals(
            springTimes,
            timeline.points.map { it.hour.time }
        )
        // Berlin'de 02:00 yok: 01:00 CET (+1) → 03:00 CEST (+2) arası gerçekte 1 saattir.
        val t01 = timeline.points.first { it.hour.time.endsWith("T01:00") }
        val t03 = timeline.points.first { it.hour.time.endsWith("T03:00") }
        assertEquals(1f / 23f, t01.fraction, 0.0001f)
        assertEquals(2f / 23f, t03.fraction, 0.0001f)
        assertEquals(60L * 60L * 1000L, t03.instantMillis - t01.instantMillis)
    }

    @Test
    fun localDayTimeline_handlesDstFallBackAs25HoursWithDuplicateLocalTime() {
        val fallTimes = buildList {
            add("2026-10-25T00:00")
            add("2026-10-25T01:00")
            add("2026-10-25T02:00")
            add("2026-10-25T02:00")
            for (h in 3..23) add("2026-10-25T${h.toString().padStart(2, '0')}:00")
        }
        val timeline = WeatherInsights.localDayTimeline(
            hourly = fallTimes.map { hourly(it) },
            date = "2026-10-25",
            timezone = "Europe/Berlin",
            utcOffsetSeconds = 7200
        )
        assertNotNull(timeline)
        assertEquals(25, timeline!!.dayLengthHours)
        assertEquals(25, timeline.points.size)
        val twoAm = timeline.points.filter { it.hour.time.endsWith("T02:00") }
        assertEquals(2, twoAm.size)
        assertEquals(2f / 25f, twoAm[0].fraction, 0.0001f)
        assertEquals(3f / 25f, twoAm[1].fraction, 0.0001f)
        assertEquals(60L * 60L * 1000L, twoAm[1].instantMillis - twoAm[0].instantMillis)
        val threeAm = timeline.points.first { it.hour.time.endsWith("T03:00") }
        assertEquals(4f / 25f, threeAm.fraction, 0.0001f)
    }

    @Test
    fun localDayTimeline_keepsPartialDataGapsVisible() {
        val timeline = WeatherInsights.localDayTimeline(
            hourly = listOf(
                hourly("2026-12-29T06:00"),
                hourly("2026-12-29T09:00"),
                hourly("2026-12-29T12:00")
            ),
            date = "2026-12-29",
            timezone = "Europe/Istanbul",
            utcOffsetSeconds = 10800
        )
        assertNotNull(timeline)
        assertEquals(24, timeline!!.dayLengthHours)
        assertEquals(3, timeline.points.size)
        assertEquals(0.25f, timeline.points[0].fraction, 0.0001f)
        assertEquals(0.375f, timeline.points[1].fraction, 0.0001f)
        assertEquals(0.5f, timeline.points[2].fraction, 0.0001f)
        // 06:00 → 09:00 arası 3 saat: grafik bu aralıkta çizgiyi keser, boşluk görünür kalır.
        assertTrue(
            timeline.points[1].instantMillis - timeline.points[0].instantMillis >
                WeatherInsights.GAP_THRESHOLD_MILLIS
        )
    }

    @Test
    fun localDayTimeline_fallsBackWhenNoHourlyDataAndRejectsInvalidDate() {
        val empty = WeatherInsights.localDayTimeline(
            hourly = listOf(hourly("2026-12-28T12:00")),
            date = "2026-12-29",
            timezone = "Europe/Istanbul",
            utcOffsetSeconds = 10800
        )
        assertNotNull(empty)
        assertFalse(empty!!.hasHourlyData)
        assertTrue(empty.points.isEmpty())

        assertNull(
            WeatherInsights.localDayTimeline(
                hourly = emptyList(),
                date = "bozuk-tarih",
                timezone = "Europe/Istanbul",
                utcOffsetSeconds = 10800
            )
        )
        // Tanınmayan saat dilimi UTC ofsetine düşer ve tam günü dilimler.
        val hours = (0 until 24).map { h ->
            hourly("2026-12-29T${h.toString().padStart(2, '0')}:00")
        }
        val fallbackZone = WeatherInsights.localDayTimeline(
            hourly = hours,
            date = "2026-12-29",
            timezone = "Gecersiz/Bolge",
            utcOffsetSeconds = 10800
        )
        assertNotNull(fallbackZone)
        assertEquals(24, fallbackZone!!.dayLengthHours)
        assertEquals(24, fallbackZone.points.size)
    }

    @Test
    fun dayLengthLabel_andDailyFallbackSummary_provideTurkishFallbackText() {
        val day = daily()
        assertEquals("Gündüz 9 sa 15 dk", WeatherInsights.dayLengthLabel(day))
        assertEquals(555, WeatherInsights.dayLengthMinutes(day))
        assertEquals("", WeatherInsights.dayLengthLabel(day.copy(sunrise = null)))
        assertEquals("", WeatherInsights.dayLengthLabel(day.copy(sunset = "2026-12-29T08:00")))
        assertEquals("", WeatherInsights.dayLengthLabel(null))

        val summary = WeatherInsights.dailyFallbackSummary(day, TempUnit.CELSIUS)
        assertEquals("En düşük 5° · En yüksek 10°", summary.tempRange)
        assertEquals("Günlük yağış 0,6 mm", summary.precipitation)
        val noPrecip = WeatherInsights.dailyFallbackSummary(day.copy(precipitationSumMm = null), TempUnit.CELSIUS)
        assertNull(noPrecip.precipitation)
        val nonFinite = WeatherInsights.dailyFallbackSummary(
            day.copy(precipitationSumMm = Double.NaN, tempMinC = null),
            TempUnit.CELSIUS
        )
        assertEquals("En düşük — · En yüksek 10°", nonFinite.tempRange)
        assertNull(nonFinite.precipitation)
        val fahrenheit = WeatherInsights.dailyFallbackSummary(day, TempUnit.FAHRENHEIT)
        assertEquals("En düşük 41° · En yüksek 50°", fahrenheit.tempRange)
    }
}
