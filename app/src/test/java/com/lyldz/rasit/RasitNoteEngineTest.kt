package com.lyldz.rasit

import com.lyldz.rasit.data.model.CurrentWeather
import com.lyldz.rasit.data.model.DailyPoint
import com.lyldz.rasit.data.model.Forecast
import com.lyldz.rasit.data.model.HourlyPoint
import com.lyldz.rasit.data.model.Minutely15Point
import com.lyldz.rasit.data.model.Settings
import com.lyldz.rasit.data.model.TempUnit
import com.lyldz.rasit.data.model.WindUnit
import com.lyldz.rasit.ui.RasitNoteEngine
import com.lyldz.rasit.ui.RasitNoteKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

class RasitNoteEngineTest {

    private val now = 1_800_000_000_000L
    private val baseTime = LocalDateTime.of(2026, 12, 29, 8, 0)
    private val formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")

    private fun iso(minutesFromBase: Long): String =
        baseTime.plusMinutes(minutesFromBase).format(formatter)

    private fun hour(
        time: String = iso(0),
        temp: Double? = 10.0,
        humidity: Int? = 60,
        gust: Double? = 10.0,
        prob: Int? = 0,
        mm: Double? = 0.0,
        code: Int? = 3
    ) = HourlyPoint(
        time = time,
        temperatureC = temp,
        precipitationProbability = prob,
        precipitationMm = mm,
        weatherCode = code,
        uvIndex = 0.5,
        humidityPercent = humidity,
        windSpeedKmh = 5.0,
        windGustsKmh = gust,
        isDay = true
    )

    private fun current(
        time: String = iso(30),
        temp: Double = 10.0,
        apparent: Double = 9.0,
        humidity: Int? = 60,
        dewPoint: Double? = 5.0,
        gust: Double? = 10.0,
        precip: Double = 0.0,
        code: Int = 3,
        isDay: Boolean = true
    ) = CurrentWeather(
        time = time,
        temperatureC = temp,
        apparentTemperatureC = apparent,
        humidityPercent = humidity,
        precipitationMm = precip,
        weatherCode = code,
        cloudCoverPercent = 40,
        pressureHpa = 1015.0,
        windSpeedKmh = 5.0,
        windGustsKmh = gust,
        windDirectionDeg = 180,
        isDay = isDay,
        dewPointC = dewPoint
    )

    private fun day(
        date: String = "2026-12-29",
        min: Double? = 8.0,
        max: Double? = 12.0,
        sunrise: String? = "${date}T08:00",
        sunset: String? = "${date}T17:30"
    ) = DailyPoint(
        date = date,
        weatherCode = 3,
        tempMaxC = max,
        tempMinC = min,
        precipitationSumMm = 0.0,
        precipitationProbabilityMax = 0,
        sunrise = sunrise,
        sunset = sunset,
        uvIndexMax = 1.0,
        windMaxKmh = 10.0,
        windGustsMaxKmh = 15.0
    )

    private fun forecast(
        current: CurrentWeather = current(),
        hours: List<HourlyPoint> = listOf(
            hour(iso(0)),
            hour(iso(60)),
            hour(iso(120)),
            hour(iso(180))
        ),
        daily: List<DailyPoint> = listOf(day()),
        minutely: List<Minutely15Point>? = null,
        fetchedAt: Long = now
    ) = Forecast(
        timezone = "Europe/Istanbul",
        utcOffsetSeconds = 10800,
        fetchedAt = fetchedAt,
        latitude = 41.0,
        longitude = 29.0,
        current = current,
        hourly = hours,
        daily = daily,
        minutely15 = minutely
    )

    // ------------------------------------------------------------------ Don / kırağı

    @Test
    fun frost_hardFreezeFromCurrent_triggersWithLowestAndApparent() {
        val f = forecast(
            current = current(temp = -1.0, apparent = -4.0, humidity = 70, dewPoint = -3.0)
        )
        val note = RasitNoteEngine.evaluate(f, Settings(), now)
        assertNotNull(note)
        note!!
        assertEquals(RasitNoteKind.FROST, note.kind)
        assertTrue(note.text.contains("Don/kırağı"))
        assertTrue(note.text.contains("-1°"))
        assertTrue(note.text.contains("hissedilen"))
        assertTrue(note.text.contains("-4°"))
    }

    @Test
    fun frost_marginalTemperatureRequiresApparentMoistureOrDewPoint() {
        val apparent = forecast(
            current = current(temp = 1.5, apparent = -0.5, humidity = 50, dewPoint = -5.0)
        )
        assertEquals(RasitNoteKind.FROST, RasitNoteEngine.evaluate(apparent, Settings(), now)!!.kind)

        val humid = forecast(
            current = current(temp = 2.0, apparent = 5.0, humidity = 80, dewPoint = 2.0)
        )
        assertEquals(RasitNoteKind.FROST, RasitNoteEngine.evaluate(humid, Settings(), now)!!.kind)

        val dew = forecast(
            current = current(temp = 2.0, apparent = 5.0, humidity = 60, dewPoint = 0.0)
        )
        assertEquals(RasitNoteKind.FROST, RasitNoteEngine.evaluate(dew, Settings(), now)!!.kind)

        val warm = forecast(
            current = current(temp = 2.1, apparent = -5.0, humidity = 95, dewPoint = -5.0)
        )
        assertNull(RasitNoteEngine.evaluate(warm, Settings(), now))
    }

    @Test
    fun frost_coldHourlyMorningWithHighHumidityTriggers() {
        val f = forecast(
            hours = listOf(
                hour(iso(60), temp = 1.0, humidity = 85),
                hour(iso(120), temp = 10.0, humidity = 60),
                hour(iso(180), temp = 10.0, humidity = 60)
            )
        )
        val note = RasitNoteEngine.evaluate(f, Settings(), now)
        assertNotNull(note)
        assertEquals(RasitNoteKind.FROST, note!!.kind)
        assertTrue(note.text.contains("1°"))
    }

    @Test
    fun frost_fahrenheitSettingIsRespected() {
        val f = forecast(current = current(temp = -1.0, apparent = -4.0, humidity = 70, dewPoint = -3.0))
        val note = RasitNoteEngine.evaluate(f, Settings(tempUnit = TempUnit.FAHRENHEIT), now)!!
        assertTrue(note.text.contains("30°"))
        assertTrue(note.text.contains("25°"))
    }

    @Test
    fun frost_derivesDewPointFromHumidityWhenExplicitDewPointMissing() {
        // 1 °C ve %70 nemde çiy noktası 0 °C altındadır; açık çiy noktası olmasa da don riski tetiklenir.
        val derived = forecast(
            current = current(temp = 1.0, apparent = 5.0, humidity = 70, dewPoint = null)
        )
        val note = RasitNoteEngine.evaluate(derived, Settings(), now)
        assertNotNull(note)
        assertEquals(RasitNoteKind.FROST, note!!.kind)
        assertTrue(note.text.contains("1°"))

        // Geçersiz nemde çiy noktası türetilemez ve diğer ölçütler sağlanmadığı için not üretilmez.
        val invalidHumidity = forecast(
            current = current(temp = 1.0, apparent = 5.0, humidity = 101, dewPoint = null)
        )
        assertNull(RasitNoteEngine.evaluate(invalidHumidity, Settings(), now))
    }

    @Test
    fun frost_dailyMinimumBoundaryTriggersAtZeroAndBelowOnly() {
        val zero = forecast(daily = listOf(day(min = 0.0, max = 12.0)))
        val zeroNote = RasitNoteEngine.evaluate(zero, Settings(), now)
        assertNotNull(zeroNote)
        assertEquals(RasitNoteKind.FROST, zeroNote!!.kind)
        assertTrue(zeroNote.text.contains("0°"))

        assertNull(
            RasitNoteEngine.evaluate(
                forecast(daily = listOf(day(min = 0.1, max = 12.0))),
                Settings(),
                now
            )
        )
        assertEquals(
            RasitNoteKind.FROST,
            RasitNoteEngine.evaluate(
                forecast(daily = listOf(day(min = -0.1, max = 12.0))),
                Settings(),
                now
            )!!.kind
        )
    }

    @Test
    fun nightConditions_doNotSuppressFrostWindOrRainTriggers() {
        val f = forecast(
            current = current(
                temp = -1.0,
                apparent = -4.0,
                humidity = 90,
                dewPoint = -2.0,
                gust = 60.0,
                isDay = false
            ),
            minutely = listOf(Minutely15Point(iso(45), 1.0, 90, 61))
        )
        val notes = RasitNoteEngine.evaluateAll(f, Settings(rainThresholdPercent = 50), now)
        assertEquals(
            listOf(RasitNoteKind.FROST, RasitNoteKind.WIND_GUST, RasitNoteKind.RAIN),
            notes.map { it.kind }
        )
    }

    // ------------------------------------------------------------------ Sıcaklık farkı

    @Test
    fun tempSwing_thresholdBoundaryUnitConversionAndInvalidRange() {
        val swing = forecast(daily = listOf(day(min = 2.0, max = 16.0)))
        val note = RasitNoteEngine.evaluate(swing, Settings(), now)
        assertNotNull(note)
        note!!
        assertEquals(RasitNoteKind.TEMP_SWING, note.kind)
        assertTrue(note.text.contains("fark"))
        assertTrue(note.text.contains("14°"))

        val fahrenheit = RasitNoteEngine.evaluate(
            swing,
            Settings(tempUnit = TempUnit.FAHRENHEIT),
            now
        )!!
        assertTrue(fahrenheit.text.contains("25°"))

        assertEquals(
            RasitNoteKind.TEMP_SWING,
            RasitNoteEngine.evaluate(forecast(daily = listOf(day(min = 4.0, max = 16.0))), Settings(), now)!!.kind
        )
        assertNull(RasitNoteEngine.evaluate(forecast(daily = listOf(day(min = 4.1, max = 16.0))), Settings(), now))
        assertNull(RasitNoteEngine.evaluate(forecast(daily = listOf(day(min = 20.0, max = 10.0))), Settings(), now))
        assertNull(RasitNoteEngine.evaluate(forecast(daily = listOf(day(min = null, max = 16.0))), Settings(), now))
        assertNull(RasitNoteEngine.evaluate(forecast(daily = listOf(day(min = Double.NaN, max = 16.0))), Settings(), now))
    }

    // ------------------------------------------------------------------ Rüzgâr hamlesi

    @Test
    fun windGust_thresholdBoundaryLookaheadAndUnits() {
        val below = forecast(
            current = current(gust = 54.9),
            hours = listOf(hour(iso(60), gust = 54.9))
        )
        assertNull(RasitNoteEngine.evaluate(below, Settings(), now))

        val threshold = forecast(
            current = current(gust = 10.0),
            hours = listOf(
                hour(iso(0), gust = 10.0),
                hour(iso(120), gust = 55.0),
                hour(iso(180), gust = 10.0)
            )
        )
        val note = RasitNoteEngine.evaluate(threshold, Settings(), now)
        assertNotNull(note)
        note!!
        assertEquals(RasitNoteKind.WIND_GUST, note.kind)
        assertTrue(note.text.contains("rüzgâr"))
        assertTrue(note.text.contains("55 km/sa"))
        assertTrue(note.text.contains("10:00"))

        val ms = RasitNoteEngine.evaluate(threshold, Settings(windUnit = WindUnit.MS), now)!!
        assertTrue(ms.text.contains("m/s"))

        val outside = forecast(
            current = current(gust = 10.0),
            hours = (0..13).map { index ->
                hour(iso(index * 60L), gust = if (index == 13) 80.0 else 10.0)
            }
        )
        assertNull(RasitNoteEngine.evaluate(outside, Settings(), now))
    }

    @Test
    fun windGust_currentAtThresholdAndTwelveHourLookaheadBoundary() {
        val currentAtThreshold = forecast(
            current = current(gust = 55.0),
            hours = listOf(hour(iso(60), gust = 10.0))
        )
        val currentNote = RasitNoteEngine.evaluate(currentAtThreshold, Settings(), now)
        assertNotNull(currentNote)
        assertEquals(RasitNoteKind.WIND_GUST, currentNote!!.kind)
        assertTrue(currentNote.text.contains("55 km/sa"))
        assertTrue(currentNote.text.contains("08:30"))

        // 12 saatlik pencere 08:00..19:00 arasındaki ilk 12 saatlik noktayı kapsar.
        val withinWindow = forecast(
            current = current(gust = null),
            hours = (0..12).map { index ->
                hour(iso(index * 60L), gust = if (index == 11) 55.0 else 10.0)
            }
        )
        val withinNote = RasitNoteEngine.evaluate(withinWindow, Settings(), now)
        assertNotNull(withinNote)
        assertEquals(RasitNoteKind.WIND_GUST, withinNote!!.kind)
        assertTrue(withinNote.text.contains("19:00"))

        val outsideWindow = forecast(
            current = current(gust = null),
            hours = (0..12).map { index ->
                hour(iso(index * 60L), gust = if (index == 12) 80.0 else 10.0)
            }
        )
        assertNull(RasitNoteEngine.evaluate(outsideWindow, Settings(), now))

        val invalidGusts = forecast(
            current = current(gust = Double.NaN),
            hours = listOf(
                hour(iso(0), gust = -60.0),
                hour(iso(60), gust = Double.POSITIVE_INFINITY)
            )
        )
        assertNull(RasitNoteEngine.evaluate(invalidGusts, Settings(), now))
    }

    // ------------------------------------------------------------------ Yağış

    @Test
    fun rain_upcomingFromMinutely15AndHourlyFallback() {
        val minutely = forecast(
            minutely = listOf(Minutely15Point(iso(45), 1.2, 80, 61))
        )
        val note = RasitNoteEngine.evaluate(minutely, Settings(rainThresholdPercent = 50), now)
        assertNotNull(note)
        note!!
        assertEquals(RasitNoteKind.RAIN, note.kind)
        assertTrue(note.text.contains("Yaklaşan yağış"))
        assertTrue(note.text.contains("08:45"))
        assertTrue(note.text.contains("%80"))
        assertTrue(note.text.contains("1,2 mm"))

        val hourly = forecast(
            hours = listOf(
                hour(iso(60), prob = 70, mm = 0.6, code = 61),
                hour(iso(120))
            ),
            minutely = null
        )
        val hourlyNote = RasitNoteEngine.evaluate(hourly, Settings(rainThresholdPercent = 50), now)!!
        assertEquals(RasitNoteKind.RAIN, hourlyNote.kind)
        assertTrue(hourlyNote.text.contains("09:00"))
        assertTrue(hourlyNote.text.contains("%70"))
        assertTrue(hourlyNote.text.contains("0,6 mm"))

        val belowThreshold = forecast(
            minutely = listOf(Minutely15Point(iso(45), 5.0, 40, 61))
        )
        assertNull(RasitNoteEngine.evaluate(belowThreshold, Settings(rainThresholdPercent = 50), now))
    }

    @Test
    fun rain_exactThresholdEvidenceWithoutProbabilityAndEmptyMinutelyFallback() {
        val atThreshold = forecast(
            minutely = listOf(Minutely15Point(iso(45), 0.2, 50, 61))
        )
        val atThresholdNote = RasitNoteEngine.evaluate(atThreshold, Settings(rainThresholdPercent = 50), now)
        assertNotNull(atThresholdNote)
        assertEquals(RasitNoteKind.RAIN, atThresholdNote!!.kind)
        assertTrue(atThresholdNote.text.contains("%50"))

        val justBelow = forecast(
            minutely = listOf(Minutely15Point(iso(45), 0.2, 49, 61))
        )
        assertNull(RasitNoteEngine.evaluate(justBelow, Settings(rainThresholdPercent = 50), now))

        // Olasılık yokken ölçülebilir yağış miktarı veya yağış kodu kanıt sayılır.
        val amountOnly = forecast(
            hours = listOf(hour(iso(60), prob = null)),
            minutely = listOf(Minutely15Point(iso(45), 0.5, null, null))
        )
        val amountNote = RasitNoteEngine.evaluate(amountOnly, Settings(), now)!!
        assertEquals(RasitNoteKind.RAIN, amountNote.kind)
        assertTrue(amountNote.text.contains("08:45"))
        assertTrue(amountNote.text.contains("0,5 mm"))
        assertFalse(amountNote.text.contains("%"))

        val codeOnly = forecast(
            hours = listOf(hour(iso(60), prob = null)),
            minutely = listOf(Minutely15Point(iso(45), 0.0, null, 61))
        )
        val codeNote = RasitNoteEngine.evaluate(codeOnly, Settings(), now)!!
        assertEquals(RasitNoteKind.RAIN, codeNote.kind)
        assertTrue(codeNote.text.contains("Yaklaşan yağış"))

        // Boş minutely listesi saatlik yedeğe düşer.
        val emptyMinutely = forecast(
            hours = listOf(hour(iso(60), prob = 70, mm = 0.6, code = 61)),
            minutely = emptyList()
        )
        val fallbackNote = RasitNoteEngine.evaluate(emptyMinutely, Settings(), now)!!
        assertEquals(RasitNoteKind.RAIN, fallbackNote.kind)
        assertTrue(fallbackNote.text.contains("%70"))
    }

    // ------------------------------------------------------------------ Öncelik ve gizleme

    @Test
    fun priorityOrdering_frostThenWindThenRainThenTempSwing() {
        val rainPoint = Minutely15Point(iso(45), 1.0, 90, 61)
        val all = forecast(
            current = current(
                temp = -1.0,
                apparent = -3.0,
                humidity = 90,
                dewPoint = -2.0,
                gust = 70.0
            ),
            hours = listOf(
                hour(iso(60), temp = -1.0, humidity = 90, gust = 70.0),
                hour(iso(120), temp = 10.0, humidity = 60, gust = 10.0)
            ),
            daily = listOf(day(min = -2.0, max = 16.0)),
            minutely = listOf(rainPoint)
        )
        val settings = Settings(rainThresholdPercent = 50)
        val allNotes = RasitNoteEngine.evaluateAll(all, settings, now)
        assertEquals(
            listOf(
                RasitNoteKind.FROST,
                RasitNoteKind.WIND_GUST,
                RasitNoteKind.RAIN,
                RasitNoteKind.TEMP_SWING
            ),
            allNotes.map { it.kind }
        )
        assertEquals(RasitNoteKind.FROST, RasitNoteEngine.evaluate(all, settings, now)!!.kind)

        val noFrost = all.copy(
            current = all.current.copy(
                temperatureC = 8.0,
                apparentTemperatureC = 7.0,
                dewPointC = 4.0,
                humidityPercent = 60
            ),
            hourly = all.hourly.map { it.copy(temperatureC = 8.0, humidityPercent = 60) },
            daily = listOf(day(min = 4.0, max = 16.0))
        )
        assertEquals(RasitNoteKind.WIND_GUST, RasitNoteEngine.evaluate(noFrost, settings, now)!!.kind)

        val noWind = noFrost.copy(
            current = noFrost.current.copy(windGustsKmh = 10.0),
            hourly = noFrost.hourly.map { it.copy(windGustsKmh = 10.0) }
        )
        assertEquals(RasitNoteKind.RAIN, RasitNoteEngine.evaluate(noWind, settings, now)!!.kind)

        val noRain = noWind.copy(
            minutely15 = listOf(Minutely15Point(iso(45), 0.0, 0, 3))
        )
        assertEquals(RasitNoteKind.TEMP_SWING, RasitNoteEngine.evaluate(noRain, settings, now)!!.kind)

        val noSwing = noRain.copy(daily = listOf(day(min = 6.0, max = 16.0)))
        assertNull(RasitNoteEngine.evaluate(noSwing, settings, now))
    }

    @Test
    fun noTriggerOrInvalidData_returnsNullWithoutCrashing() {
        assertNull(RasitNoteEngine.evaluate(forecast(), Settings(), now))

        val empty = Forecast(
            timezone = "",
            utcOffsetSeconds = 0,
            fetchedAt = now,
            latitude = Double.NaN,
            longitude = Double.POSITIVE_INFINITY,
            current = current(
                time = "",
                temp = Double.NaN,
                apparent = Double.NEGATIVE_INFINITY,
                humidity = null,
                dewPoint = null,
                gust = Double.POSITIVE_INFINITY
            ),
            hourly = emptyList(),
            daily = emptyList(),
            minutely15 = null
        )
        assertNull(RasitNoteEngine.evaluate(empty, Settings(), now))
        assertTrue(RasitNoteEngine.evaluateAll(empty, Settings(), now).isEmpty())
    }

    @Test
    fun tempSwing_equalMinAndMaxDoesNotTrigger() {
        assertNull(
            RasitNoteEngine.evaluate(
                forecast(daily = listOf(day(min = 10.0, max = 10.0))),
                Settings(),
                now
            )
        )
    }
}
