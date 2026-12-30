package com.lyldz.rasit

import com.lyldz.rasit.data.cache.CacheFreshness
import com.lyldz.rasit.data.cache.WeatherCacheCodec
import com.lyldz.rasit.data.local.CityCodec
import com.lyldz.rasit.data.model.AirQuality
import com.lyldz.rasit.data.model.CachedWeather
import com.lyldz.rasit.data.model.CurrentWeather
import com.lyldz.rasit.data.model.DailyPoint
import com.lyldz.rasit.data.model.Forecast
import com.lyldz.rasit.data.model.HourlyPoint
import com.lyldz.rasit.data.model.Minutely15Point
import com.lyldz.rasit.data.model.SavedCity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CacheTest {

    private fun sampleForecast(fetchedAt: Long): Forecast = Forecast(
        timezone = "Europe/Istanbul",
        utcOffsetSeconds = 10800,
        fetchedAt = fetchedAt,
        latitude = 41.0082,
        longitude = 28.9784,
        current = CurrentWeather(
            time = "2026-12-29T08:30",
            temperatureC = 7.0,
            apparentTemperatureC = 4.5,
            humidityPercent = 86,
            precipitationMm = 0.2,
            weatherCode = 61,
            cloudCoverPercent = 98,
            pressureHpa = 1017.3,
            windSpeedKmh = 8.2,
            windGustsKmh = 16.2,
            windDirectionDeg = 247,
            isDay = true,
            dewPointC = 4.8
        ),
        hourly = listOf(
            HourlyPoint(
                time = "2026-12-29T08:00",
                temperatureC = 6.5,
                precipitationProbability = 45,
                precipitationMm = 0.1,
                weatherCode = 61,
                uvIndex = 0.4,
                humidityPercent = 86,
                windSpeedKmh = 8.2,
                windGustsKmh = 16.2,
                isDay = true,
                pressureHpa = 1016.4,
                apparentTemperatureC = 5.8
            )
        ),
        daily = listOf(
            DailyPoint(
                date = "2026-12-29",
                weatherCode = 61,
                tempMaxC = 10.0,
                tempMinC = 5.1,
                precipitationSumMm = 0.6,
                precipitationProbabilityMax = 95,
                sunrise = "2026-12-29T08:28",
                sunset = "2026-12-29T17:43",
                uvIndexMax = 2.2,
                windMaxKmh = 13.8,
                windGustsMaxKmh = 26.3
            )
        )
    )

    private fun sampleAir(): AirQuality = AirQuality(
        time = "2026-12-29T08:00",
        europeanAqi = 46,
        pm25 = 20.6,
        pm10 = 28.5,
        ozone = 23.0,
        nitrogenDioxide = 34.7,
        alderPollen = 0.0,
        birchPollen = 2.5,
        grassPollen = null,
        mugwortPollen = 0.0,
        olivePollen = 0.0,
        ragweedPollen = 0.0
    )

    @Test
    fun cacheFreshness_boundariesAndAge() {
        val now = 1_000_000_000L
        val maxAge = CacheFreshness.OPEN_REFRESH_MS
        assertTrue(CacheFreshness.isFresh(now - 1000L, now))
        assertTrue(CacheFreshness.isFresh(now - maxAge, now))
        assertFalse(CacheFreshness.isFresh(now - maxAge - 1L, now))
        assertFalse(CacheFreshness.isFresh(null, now))
        assertTrue(CacheFreshness.needsRefresh(null, now))
        assertTrue(CacheFreshness.needsRefresh(now - maxAge - 1L, now))
        assertFalse(CacheFreshness.needsRefresh(now - 5 * 60 * 1000L, now))

        assertEquals(5000L, CacheFreshness.ageMs(now - 5000L, now))
        assertEquals(0L, CacheFreshness.ageMs(now + 5000L, now))

        assertFalse(CacheFreshness.isStale(now - CacheFreshness.STALE_MS, now))
        assertTrue(CacheFreshness.isStale(now - CacheFreshness.STALE_MS - 1L, now))
        assertTrue(CacheFreshness.isStale(null, now))
    }

    @Test
    fun cacheCodec_roundTripsForecastAndAirQuality() {
        val cached = CachedWeather(
            forecast = sampleForecast(555L),
            airQuality = sampleAir(),
            fetchedAt = 555L,
            airQualityFailed = false
        )
        val encoded = WeatherCacheCodec.encode(cached)
        val decoded = WeatherCacheCodec.decode(encoded)
        assertNotNull(decoded)
        assertEquals(cached, decoded)
        assertEquals(2.5, decoded!!.airQuality!!.birchPollen!!, 0.001)
        assertNull(decoded.airQuality.grassPollen)
        assertTrue(decoded.airQuality.pollenValues.any { it.first == "Huş" })
    }

    @Test
    fun cacheCodec_handlesMissingAirQualityAndCorruption() {
        val cached = CachedWeather(
            forecast = sampleForecast(777L),
            airQuality = null,
            fetchedAt = 777L,
            airQualityFailed = true
        )
        val decoded = WeatherCacheCodec.decode(WeatherCacheCodec.encode(cached))
        assertNotNull(decoded)
        assertNull(decoded!!.airQuality)
        assertTrue(decoded.airQualityFailed)
        assertEquals(777L, decoded.fetchedAt)
        assertEquals(cached.forecast.current.temperatureC, decoded.forecast.current.temperatureC, 0.001)
        assertEquals(1, decoded.forecast.hourly.size)
        assertEquals(1016.4, decoded.forecast.hourly[0].pressureHpa!!, 0.001)
        assertEquals(5.8, decoded.forecast.hourly[0].apparentTemperatureC!!, 0.001)
        assertEquals(1, decoded.forecast.daily.size)

        assertNull(WeatherCacheCodec.decode(null))
        assertNull(WeatherCacheCodec.decode(""))
        assertNull(WeatherCacheCodec.decode("bozuk json"))
        assertNull(WeatherCacheCodec.decode("""{"fetchedAt":1}"""))
    }

    @Test
    fun cacheCodec_handlesLegacyMissingPressureAndSanitizesInvalidPressure() {
        // Eski önbellek: saatlik satırlarda pressureHpa anahtarı yok -> null ("veri yok"),
        // saat satırı ve diğer alanlar korunur.
        val oldRaw = """
            {"v":1,"fetchedAt":100,"forecast":{
              "timezone":"Europe/Istanbul","utcOffsetSeconds":10800,"fetchedAt":100,
              "latitude":41.0,"longitude":29.0,
              "current":{"time":"2026-12-29T08:30","temperatureC":7,"apparentTemperatureC":6,
                "precipitationMm":0,"weatherCode":3,"windSpeedKmh":0,"isDay":true},
              "hourly":[
                {"time":"2026-12-29T05:00","temperatureC":6.0,"precipitationProbability":40,
                 "precipitationMm":0.1,"weatherCode":61,"isDay":true},
                {"time":"2026-12-29T08:00","temperatureC":7.0,"precipitationProbability":50,
                 "precipitationMm":0.2,"weatherCode":61,"isDay":true}
              ],
              "daily":[]}}
        """.trimIndent()
        val oldDecoded = WeatherCacheCodec.decode(oldRaw)
        assertNotNull(oldDecoded)
        val oldHourly = oldDecoded!!.forecast.hourly
        assertEquals(2, oldHourly.size)
        assertEquals("2026-12-29T05:00", oldHourly[0].time)
        assertEquals("2026-12-29T08:00", oldHourly[1].time)
        assertNull(oldHourly[0].pressureHpa)
        assertNull(oldHourly[1].pressureHpa)
        assertEquals(7.0, oldHourly[1].temperatureC!!, 0.001)

        // Bozuk/eksik/sonlu olmayan basınç değerleri null'a indirgenir; saat satırı korunur.
        val corruptRaw = """
            {"v":1,"fetchedAt":100,"forecast":{
              "timezone":"Europe/Istanbul","utcOffsetSeconds":10800,"fetchedAt":100,
              "latitude":41.0,"longitude":29.0,
              "current":{"time":"2026-12-29T08:30","temperatureC":7,"apparentTemperatureC":6,
                "precipitationMm":0,"weatherCode":3,"windSpeedKmh":0,"isDay":true,
                "pressureHpa":1e999},
              "hourly":[
                {"time":"2026-12-29T05:00","temperatureC":6.0,"pressureHpa":1014.5,"isDay":true},
                {"time":"2026-12-29T06:00","temperatureC":6.5,"pressureHpa":null,"isDay":true},
                {"time":"2026-12-29T07:00","temperatureC":6.8,"pressureHpa":1e999,"isDay":true},
                {"time":"2026-12-29T08:00","temperatureC":7.0,"pressureHpa":"1015.0","isDay":true}
              ],
              "daily":[]}}
        """.trimIndent()
        val corruptDecoded = WeatherCacheCodec.decode(corruptRaw)
        assertNotNull(corruptDecoded)
        val corruptForecast = corruptDecoded!!.forecast
        assertNull(corruptForecast.current.pressureHpa)
        assertEquals(4, corruptForecast.hourly.size)
        assertEquals(1014.5, corruptForecast.hourly[0].pressureHpa!!, 0.001)
        assertNull(corruptForecast.hourly[1].pressureHpa)
        assertNull(corruptForecast.hourly[2].pressureHpa)
        assertNull(corruptForecast.hourly[3].pressureHpa)
        assertEquals(6.8, corruptForecast.hourly[2].temperatureC!!, 0.001)
        assertEquals(7.0, corruptForecast.hourly[3].temperatureC!!, 0.001)

        // Sonlu olmayan basınç değeri kodlanamaz (diğer alanlarla aynı sözleşme).
        val nonFiniteHourly = sampleForecast(1L).copy(
            hourly = listOf(
                HourlyPoint(
                    time = "2026-12-29T08:00",
                    temperatureC = 6.5,
                    precipitationProbability = 45,
                    precipitationMm = 0.1,
                    weatherCode = 61,
                    uvIndex = 0.4,
                    humidityPercent = 86,
                    windSpeedKmh = 8.2,
                    windGustsKmh = 16.2,
                    isDay = true,
                    pressureHpa = Double.NaN
                )
            )
        )
        val nonFinite = CachedWeather(
            forecast = nonFiniteHourly,
            airQuality = null,
            fetchedAt = 1L
        )
        try {
            WeatherCacheCodec.encode(nonFinite)
            org.junit.Assert.fail("Sonlu olmayan saatlik basınç değeri kodlanmamalıydı")
        } catch (_: IllegalArgumentException) {
            // beklenen
        }
    }

    @Test
    fun cacheCodec_distinguishesOldCacheMissingMinutely15FromZeroRainAndRoundTrips() {
        // Eski önbellek: forecast içinde minutely_15 anahtarı hiç yok -> "veri yok" (null).
        val oldRaw = """
            {"v":1,"fetchedAt":100,"forecast":{
              "timezone":"Europe/Istanbul","utcOffsetSeconds":10800,"fetchedAt":100,
              "latitude":41.0,"longitude":29.0,
              "current":{"time":"2026-12-29T08:30","temperatureC":7,"apparentTemperatureC":6,
                "precipitationMm":0,"weatherCode":3,"windSpeedKmh":0,"isDay":true},
              "hourly":[],"daily":[]}}
        """.trimIndent()
        val oldDecoded = WeatherCacheCodec.decode(oldRaw)
        assertNotNull(oldDecoded)
        assertNull(oldDecoded!!.forecast.minutely15)

        // Sıfır yağışlı gerçek minutely_15 listesi null'dan ayrı tutulur ve round-trip eder.
        val zeroRainPoints = listOf(
            Minutely15Point("2026-12-29T08:30", 0.0, 0, 3),
            Minutely15Point("2026-12-29T08:45", 0.0, 0, 3),
            Minutely15Point("2026-12-29T09:00", null, 70, null)
        )
        val zeroRain = CachedWeather(
            forecast = sampleForecast(999L).copy(minutely15 = zeroRainPoints),
            airQuality = null,
            fetchedAt = 999L
        )
        val encoded = WeatherCacheCodec.encode(zeroRain)
        assertTrue(encoded.contains("minutely_15"))
        val decoded = WeatherCacheCodec.decode(encoded)
        assertNotNull(decoded)
        assertEquals(zeroRain, decoded)
        assertEquals(zeroRainPoints, decoded!!.forecast.minutely15)
        assertNotNull(decoded.forecast.minutely15)
        assertTrue(decoded.forecast.minutely15!!.all { it.precipitationMm == 0.0 || it.precipitationMm == null })

        // minutely_15 null ise anahtar yazılmaz; decode tekrar null döner.
        val withoutMinutely = CachedWeather(
            forecast = sampleForecast(1000L),
            airQuality = null,
            fetchedAt = 1000L
        )
        val encodedWithout = WeatherCacheCodec.encode(withoutMinutely)
        assertFalse(encodedWithout.contains("minutely_15"))
        assertNull(WeatherCacheCodec.decode(encodedWithout)!!.forecast.minutely15)
    }

    @Test
    fun cacheCodec_sanitizesCorruptMinutely15WithoutBreakingHourlyOrDaily() {
        val raw = """
            {"v":1,"fetchedAt":100,"forecast":{
              "timezone":"Europe/Istanbul","utcOffsetSeconds":10800,"fetchedAt":100,
              "latitude":41.0,"longitude":29.0,
              "current":{"time":"2026-12-29T08:30","temperatureC":7,"apparentTemperatureC":6,
                "precipitationMm":0,"weatherCode":3,"windSpeedKmh":0,"isDay":true},
              "hourly":[{"time":"2026-12-29T08:00","temperatureC":6.5,
                "precipitationProbability":40,"precipitationMm":0.1,"weatherCode":61,"isDay":true}],
              "daily":[{"date":"2026-12-29","weatherCode":61,"tempMaxC":10.0,"tempMinC":5.0}],
              "minutely_15":[
                {"time":"bozuk","precipitationMm":1.0},
                {"time":"2026-12-29T08:30","precipitationMm":-1.0,
                 "precipitationProbability":150,"weatherCode":999},
                {"time":"2026-12-29T08:45","precipitationMm":0.0,
                 "precipitationProbability":0,"weatherCode":3},
                "gecersiz"
              ]}}
        """.trimIndent()
        val decoded = WeatherCacheCodec.decode(raw)
        assertNotNull(decoded)
        val forecast = decoded!!.forecast
        assertEquals(1, forecast.hourly.size)
        assertEquals(61, forecast.hourly[0].weatherCode)
        assertEquals(1, forecast.daily.size)
        assertEquals(61, forecast.daily[0].weatherCode)
        assertEquals(
            listOf(Minutely15Point("2026-12-29T08:45", 0.0, 0, 3)),
            forecast.minutely15
        )

        val nonFinite = CachedWeather(
            forecast = sampleForecast(1L).copy(
                minutely15 = listOf(Minutely15Point("2026-12-29T08:30", Double.NaN, 0, 3))
            ),
            airQuality = null,
            fetchedAt = 1L
        )
        try {
            WeatherCacheCodec.encode(nonFinite)
            org.junit.Assert.fail("Sonlu olmayan minutely_15 değeri kodlanmamalıydı")
        } catch (_: IllegalArgumentException) {
            // beklenen
        }
    }

    @Test
    fun cacheCodec_handlesLegacyMissingApparentAndSanitizesInvalidHourlyApparent() {
        // Eski önbellek: saatlik satırlarda apparentTemperatureC yok -> null ("veri yok").
        // Güncel hissedilen değer (6) saatlik satırlara taşınmaz; diğer alanlar korunur.
        val oldRaw = """
            {"v":1,"fetchedAt":100,"forecast":{
              "timezone":"Europe/Istanbul","utcOffsetSeconds":10800,"fetchedAt":100,
              "latitude":41.0,"longitude":29.0,
              "current":{"time":"2026-12-29T08:30","temperatureC":7,"apparentTemperatureC":6,
                "precipitationMm":0,"weatherCode":3,"windSpeedKmh":0,"isDay":true},
              "hourly":[
                {"time":"2026-12-29T05:00","temperatureC":6.0,"precipitationProbability":40,
                 "precipitationMm":0.1,"weatherCode":61,"isDay":true,"pressureHpa":1014.5},
                {"time":"2026-12-29T08:00","temperatureC":7.0,"precipitationProbability":50,
                 "precipitationMm":0.2,"weatherCode":61,"isDay":true}
              ],
              "daily":[]}}
        """.trimIndent()
        val oldDecoded = WeatherCacheCodec.decode(oldRaw)
        assertNotNull(oldDecoded)
        val oldForecast = oldDecoded!!.forecast
        assertEquals(2, oldForecast.hourly.size)
        assertEquals("2026-12-29T05:00", oldForecast.hourly[0].time)
        assertEquals("2026-12-29T08:00", oldForecast.hourly[1].time)
        assertNull(oldForecast.hourly[0].apparentTemperatureC)
        assertNull(oldForecast.hourly[1].apparentTemperatureC)
        assertEquals(1014.5, oldForecast.hourly[0].pressureHpa!!, 0.001)
        assertEquals(7.0, oldForecast.hourly[1].temperatureC!!, 0.001)
        assertEquals(6.0, oldForecast.current.apparentTemperatureC, 0.001)

        // null, 1e999, yanlış tip ve eksik anahtar satırı düşürmez veya indeksi kaydırmaz.
        val corruptRaw = """
            {"v":1,"fetchedAt":100,"forecast":{
              "timezone":"Europe/Istanbul","utcOffsetSeconds":10800,"fetchedAt":100,
              "latitude":41.0,"longitude":29.0,
              "current":{"time":"2026-12-29T08:30","temperatureC":7,"apparentTemperatureC":6,
                "precipitationMm":0,"weatherCode":3,"windSpeedKmh":0,"isDay":true},
              "hourly":[
                {"time":"2026-12-29T05:00","temperatureC":6.0,"apparentTemperatureC":3.5,"isDay":true},
                {"time":"2026-12-29T06:00","temperatureC":6.5,"apparentTemperatureC":null,"isDay":true},
                {"time":"2026-12-29T07:00","temperatureC":6.8,"apparentTemperatureC":1e999,"isDay":true},
                {"time":"2026-12-29T08:00","temperatureC":7.0,"apparentTemperatureC":"4.0","isDay":true},
                {"time":"2026-12-29T09:00","temperatureC":7.5,"isDay":true}
              ],
              "daily":[]}}
        """.trimIndent()
        val corruptDecoded = WeatherCacheCodec.decode(corruptRaw)
        assertNotNull(corruptDecoded)
        val corruptHourly = corruptDecoded!!.forecast.hourly
        assertEquals(5, corruptHourly.size)
        assertEquals(
            listOf(
                "2026-12-29T05:00", "2026-12-29T06:00", "2026-12-29T07:00",
                "2026-12-29T08:00", "2026-12-29T09:00"
            ),
            corruptHourly.map { it.time }
        )
        assertEquals(3.5, corruptHourly[0].apparentTemperatureC!!, 0.001)
        assertNull(corruptHourly[1].apparentTemperatureC)
        assertNull(corruptHourly[2].apparentTemperatureC)
        assertNull(corruptHourly[3].apparentTemperatureC)
        assertNull(corruptHourly[4].apparentTemperatureC)
        assertEquals(listOf(6.0, 6.5, 6.8, 7.0, 7.5), corruptHourly.map { it.temperatureC })
        assertEquals(6.0, corruptDecoded.forecast.current.apparentTemperatureC, 0.001)

        // Null hissedilen değer round-trip'te korunur ve diğer saatlik alanları bozmaz.
        val nullableForecast = sampleForecast(222L).copy(
            hourly = listOf(
                HourlyPoint(
                    time = "2026-12-29T08:00",
                    temperatureC = 6.5,
                    precipitationProbability = 45,
                    precipitationMm = 0.1,
                    weatherCode = 61,
                    uvIndex = 0.4,
                    humidityPercent = 86,
                    windSpeedKmh = 8.2,
                    windGustsKmh = 16.2,
                    isDay = true,
                    pressureHpa = 1016.4,
                    apparentTemperatureC = null
                )
            )
        )
        val decodedNullable = WeatherCacheCodec.decode(
            WeatherCacheCodec.encode(CachedWeather(nullableForecast, null, 222L))
        )
        assertNotNull(decodedNullable)
        assertNull(decodedNullable!!.forecast.hourly[0].apparentTemperatureC)
        assertEquals(1016.4, decodedNullable.forecast.hourly[0].pressureHpa!!, 0.001)
        assertEquals(6.5, decodedNullable.forecast.hourly[0].temperatureC!!, 0.001)

        // Sonlu olmayan hissedilen değer kodlanamaz (diğer alanlarla aynı sözleşme).
        val nonFinite = CachedWeather(
            forecast = sampleForecast(1L).copy(
                hourly = sampleForecast(1L).hourly.map {
                    it.copy(apparentTemperatureC = Double.POSITIVE_INFINITY)
                }
            ),
            airQuality = null,
            fetchedAt = 1L
        )
        try {
            WeatherCacheCodec.encode(nonFinite)
            org.junit.Assert.fail("Sonlu olmayan saatlik hissedilen sıcaklık kodlanmamalıydı")
        } catch (_: IllegalArgumentException) {
            // beklenen
        }
    }

    @Test
    fun cityCodec_roundTripsSavedCities() {
        val cities = listOf(
            SavedCity("gps", "Mevcut Konum", "İstanbul, Türkiye", "Türkiye", 41.0, 29.0, isGps = true),
            SavedCity("tr:6", "Ankara", "Türkiye", "Türkiye", 39.93, 32.85),
            SavedCity("geo:323786", "Londra", "England, Birleşik Krallık", "Birleşik Krallık", 51.5, -0.12)
        )
        val decoded = CityCodec.decode(CityCodec.encode(cities))
        assertEquals(cities, decoded)
        assertTrue(CityCodec.decode(null).isEmpty())
        assertTrue(CityCodec.decode("bozuk").isEmpty())
    }
}
