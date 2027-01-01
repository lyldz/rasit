package com.lyldz.rasit

import com.lyldz.rasit.data.model.ForecastModel
import com.lyldz.rasit.data.model.SavedCity
import com.lyldz.rasit.data.model.ServerPreset
import com.lyldz.rasit.data.model.Settings
import com.lyldz.rasit.data.model.WeatherError
import com.lyldz.rasit.data.model.WeatherException
import com.lyldz.rasit.data.weather.ForecastSelector
import com.lyldz.rasit.data.weather.OpenMeteoParser
import com.lyldz.rasit.data.weather.OpenMeteoWeatherDataSource
import com.lyldz.rasit.data.weather.RainViewerParser
import com.lyldz.rasit.util.PressureDirection
import com.lyldz.rasit.util.WeatherInsights
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

class OpenMeteoParserTest {

    private val forecastJson = """
        {
          "latitude": 41.02444,
          "longitude": 28.940546,
          "timezone": "Europe/Istanbul",
          "utc_offset_seconds": 10800,
          "current": {
            "time": "2026-12-29T08:30",
            "temperature_2m": 7.0,
            "relative_humidity_2m": 86,
            "apparent_temperature": 4.5,
            "precipitation": 0.2,
            "weather_code": 61,
            "cloud_cover": 98,
            "pressure_msl": 1017.3,
            "wind_speed_10m": 8.2,
            "wind_gusts_10m": 16.2,
            "wind_direction_10m": 247,
            "is_day": 1,
            "dew_point_2m": 4.8
          },
          "hourly": {
            "time": ["2026-12-29T07:00", "2026-12-29T08:00", "2026-12-29T09:00", "2026-12-29T10:00", "2026-12-29T11:00"],
            "temperature_2m": [5.0, 6.5, 7.2, 8.1, 9.0],
            "apparent_temperature": [2.0, 4.5, 5.8, 6.9, 8.0],
            "precipitation_probability": [10, 45, 75, 80, 30],
            "precipitation": [0.0, 0.1, 1.2, 2.4, 0.4],
            "weather_code": [3, 61, 63, 65, 80],
            "uv_index": [0.0, 0.4, 1.1, 1.8, 2.2],
            "relative_humidity_2m": [88, 86, 84, 80, 76],
            "wind_speed_10m": [4.1, 8.2, 12.3, 15.0, 13.2],
            "wind_gusts_10m": [8.0, 16.2, 22.0, 28.4, 24.0],
            "is_day": [0, 1, 1, 1, 1],
            "pressure_msl": [1015.2, 1015.8, 1016.4, 1017.0, 1017.4]
          },
          "daily": {
            "time": ["2026-12-29", "2026-12-30"],
            "weather_code": [61, 2],
            "temperature_2m_max": [10.0, 10.3],
            "temperature_2m_min": [5.1, 5.8],
            "precipitation_sum": [0.6, 0.0],
            "precipitation_probability_max": [95, 3],
            "sunrise": ["2026-12-29T08:28", "2026-12-30T08:28"],
            "sunset": ["2026-12-29T17:43", "2026-12-30T17:44"],
            "uv_index_max": [2.2, 2.3],
            "wind_speed_10m_max": [13.8, 14.3],
            "wind_gusts_10m_max": [26.3, 27.0]
          }
        }
    """.trimIndent()

    private val airJson = """
        {
          "latitude": 41.0,
          "longitude": 29.0,
          "timezone": "Europe/Istanbul",
          "current": {
            "time": "2026-12-29T08:00",
            "european_aqi": 46,
            "pm2_5": 20.6,
            "pm10": 28.5,
            "ozone": 23.0,
            "nitrogen_dioxide": 34.7,
            "alder_pollen": 0.0,
            "birch_pollen": 2.5,
            "grass_pollen": null,
            "mugwort_pollen": 0.0,
            "olive_pollen": 0.0,
            "ragweed_pollen": 0.0
          }
        }
    """.trimIndent()

    @Test
    fun parseForecast_readsCurrentHourlyAndDaily() {
        val forecast = OpenMeteoParser.parseForecast(forecastJson, fetchedAt = 1234L)
        assertEquals("Europe/Istanbul", forecast.timezone)
        assertEquals(10800, forecast.utcOffsetSeconds)
        assertEquals(1234L, forecast.fetchedAt)
        assertEquals(41.02444, forecast.latitude, 0.0001)
        assertEquals("2026-12-29T08:30", forecast.current.time)
        assertEquals(7.0, forecast.current.temperatureC, 0.001)
        assertEquals(4.5, forecast.current.apparentTemperatureC, 0.001)
        assertEquals(86, forecast.current.humidityPercent)
        assertEquals(0.2, forecast.current.precipitationMm, 0.001)
        assertEquals(61, forecast.current.weatherCode)
        assertEquals(1017.3, forecast.current.pressureHpa!!, 0.001)
        assertEquals(8.2, forecast.current.windSpeedKmh, 0.001)
        assertEquals(16.2, forecast.current.windGustsKmh!!, 0.001)
        assertEquals(247, forecast.current.windDirectionDeg)
        assertTrue(forecast.current.isDay)
        assertEquals(4.8, forecast.current.dewPointC!!, 0.001)

        assertEquals(5, forecast.hourly.size)
        val third = forecast.hourly[2]
        assertEquals("2026-12-29T09:00", third.time)
        assertEquals(75, third.precipitationProbability)
        assertEquals(1.2, third.precipitationMm!!, 0.001)
        assertEquals(63, third.weatherCode)
        assertEquals(1.1, third.uvIndex!!, 0.001)
        assertEquals(22.0, third.windGustsKmh!!, 0.001)
        assertEquals(1016.4, third.pressureHpa!!, 0.001)
        assertEquals(5.8, third.apparentTemperatureC!!, 0.001)
        assertEquals(1015.2, forecast.hourly[0].pressureHpa!!, 0.001)
        assertEquals(2.0, forecast.hourly[0].apparentTemperatureC!!, 0.001)
        // Güncel hissedilen (4.5) saatlik satırlara taşınmaz; saatlik kendi değerini taşır.
        assertEquals(4.5, forecast.current.apparentTemperatureC, 0.001)
        assertTrue(third.isDay)
        assertFalse(forecast.hourly[0].isDay)

        assertEquals(2, forecast.daily.size)
        val today = forecast.daily[0]
        assertEquals("2026-12-29", today.date)
        assertEquals(10.0, today.tempMaxC!!, 0.001)
        assertEquals(5.1, today.tempMinC!!, 0.001)
        assertEquals(0.6, today.precipitationSumMm!!, 0.001)
        assertEquals(95, today.precipitationProbabilityMax)
        assertEquals("2026-12-29T08:28", today.sunrise)
        assertEquals("2026-12-29T17:43", today.sunset)
        assertEquals(2.2, today.uvIndexMax!!, 0.001)
        assertEquals(26.3, today.windGustsMaxKmh!!, 0.001)
    }

    @Test
    fun parseForecast_handlesMissingOptionalFields() {
        val json = """
            {
              "timezone": "Europe/Istanbul",
              "utc_offset_seconds": 10800,
              "current": {
                "time": "2026-12-29T08:30",
                "temperature_2m": 3.5
              },
              "hourly": {
                "time": ["2026-12-29T08:00", "2026-12-29T09:00"],
                "temperature_2m": [3.5, null],
                "weather_code": [0, null],
                "is_day": [1, null]
              },
              "daily": {
                "time": ["2026-12-29"],
                "temperature_2m_max": [6.0],
                "temperature_2m_min": [1.0]
              }
            }
        """.trimIndent()
        val forecast = OpenMeteoParser.parseForecast(json, 10L)
        assertEquals(3.5, forecast.current.temperatureC, 0.001)
        assertNull(forecast.current.humidityPercent)
        assertNull(forecast.current.pressureHpa)
        assertNull(forecast.current.windGustsKmh)
        assertTrue(forecast.current.isDay)
        // İkinci saatin sıcaklık ve hava kodu da null olduğu için kısmi kuyruk satırı sayılmaz.
        assertEquals(1, forecast.hourly.size)
        assertEquals(3.5, forecast.hourly[0].temperatureC!!, 0.001)
        assertNull(forecast.hourly[0].pressureHpa)
        assertNull(forecast.hourly[0].apparentTemperatureC)
        assertEquals(1, forecast.daily.size)
        assertNull(forecast.daily[0].weatherCode)
        assertNull(forecast.daily[0].sunrise)
        assertNull(forecast.minutely15)
    }

    @Test
    fun parseForecast_keepsHourlyIndicesWhenPressureHasNullsOrInvalidValues() {
        val json = """
            {
              "timezone": "Europe/Istanbul",
              "utc_offset_seconds": 10800,
              "current": {
                "time": "2026-12-29T11:30",
                "temperature_2m": 9.0,
                "weather_code": 3
              },
              "hourly": {
                "time": [
                  "2026-12-29T08:00", "2026-12-29T09:00",
                  "2026-12-29T10:00", "2026-12-29T11:00"
                ],
                "temperature_2m": [6.0, 7.0, 8.0, 9.0],
                "weather_code": [3, 61, 3, 2],
                "pressure_msl": [1013.0, null, 1e999, "1016.0"]
              },
              "daily": {
                "time": ["2026-12-29"],
                "temperature_2m_max": [10.0],
                "temperature_2m_min": [5.0]
              }
            }
        """.trimIndent()
        val forecast = OpenMeteoParser.parseForecast(json, 10L)
        assertEquals(4, forecast.hourly.size)
        assertEquals(
            listOf("2026-12-29T08:00", "2026-12-29T09:00", "2026-12-29T10:00", "2026-12-29T11:00"),
            forecast.hourly.map { it.time }
        )
        // null, non-finite ve yanlış tipteki değerler satırı düşürmez veya indeksi kaydırmaz.
        assertEquals(1013.0, forecast.hourly[0].pressureHpa!!, 0.001)
        assertNull(forecast.hourly[1].pressureHpa)
        assertNull(forecast.hourly[2].pressureHpa)
        assertNull(forecast.hourly[3].pressureHpa)
        assertEquals(8.0, forecast.hourly[2].temperatureC!!, 0.001)
        assertEquals(9.0, forecast.hourly[3].temperatureC!!, 0.001)

        // pressure_msl dizisi times dizisinden kısaysa eksik indeksler "veri yok" olur.
        val shortArrayJson = """
            {
              "timezone": "Europe/Istanbul",
              "current": {"time": "2026-12-29T10:30", "temperature_2m": 8.0, "weather_code": 3},
              "hourly": {
                "time": ["2026-12-29T08:00", "2026-12-29T09:00", "2026-12-29T10:00"],
                "temperature_2m": [6.0, 7.0, 8.0],
                "weather_code": [3, 3, 2],
                "pressure_msl": [1011.0, 1012.0]
              },
              "daily": {
                "time": ["2026-12-29"],
                "temperature_2m_max": [10.0],
                "temperature_2m_min": [5.0]
              }
            }
        """.trimIndent()
        val shortForecast = OpenMeteoParser.parseForecast(shortArrayJson, 11L)
        assertEquals(3, shortForecast.hourly.size)
        assertEquals(1011.0, shortForecast.hourly[0].pressureHpa!!, 0.001)
        assertEquals(1012.0, shortForecast.hourly[1].pressureHpa!!, 0.001)
        assertNull(shortForecast.hourly[2].pressureHpa)
        assertEquals(8.0, shortForecast.hourly[2].temperatureC!!, 0.001)
    }

    @Test
    fun parseForecast_keepsHourlyIndicesWhenApparentTemperatureMissingShortNullOrInvalid() {
        val corruptJson = """
            {
              "timezone": "Europe/Istanbul",
              "utc_offset_seconds": 10800,
              "current": {
                "time": "2026-12-29T11:30",
                "temperature_2m": 9.0,
                "apparent_temperature": 4.5,
                "weather_code": 3
              },
              "hourly": {
                "time": [
                  "2026-12-29T08:00", "2026-12-29T09:00",
                  "2026-12-29T10:00", "2026-12-29T11:00"
                ],
                "temperature_2m": [6.0, 7.0, 8.0, 9.0],
                "weather_code": [3, 61, 3, 2],
                "apparent_temperature": [3.0, null, 1e999, "5.0"]
              },
              "daily": {
                "time": ["2026-12-29"],
                "temperature_2m_max": [10.0],
                "temperature_2m_min": [5.0]
              }
            }
        """.trimIndent()
        val forecast = OpenMeteoParser.parseForecast(corruptJson, 10L)
        assertEquals(4, forecast.hourly.size)
        assertEquals(
            listOf("2026-12-29T08:00", "2026-12-29T09:00", "2026-12-29T10:00", "2026-12-29T11:00"),
            forecast.hourly.map { it.time }
        )
        // null, non-finite, yanlış tip ve eksik değerler satırı düşürmez veya indeksi kaydırmaz.
        assertEquals(3.0, forecast.hourly[0].apparentTemperatureC!!, 0.001)
        assertNull(forecast.hourly[1].apparentTemperatureC)
        assertNull(forecast.hourly[2].apparentTemperatureC)
        assertNull(forecast.hourly[3].apparentTemperatureC)
        // Güncel hissedilen sıcaklık eksik saatlere asla kopyalanmaz.
        assertEquals(4.5, forecast.current.apparentTemperatureC, 0.001)
        assertEquals(listOf(6.0, 7.0, 8.0, 9.0), forecast.hourly.map { it.temperatureC })

        // Saatlik dizi kısaysa kalan indeksler "veri yok" olur; satırlar korunur.
        val shortArrayJson = """
            {
              "timezone": "Europe/Istanbul",
              "current": {"time": "2026-12-29T10:30", "temperature_2m": 8.0, "weather_code": 3},
              "hourly": {
                "time": ["2026-12-29T08:00", "2026-12-29T09:00", "2026-12-29T10:00"],
                "temperature_2m": [6.0, 7.0, 8.0],
                "weather_code": [3, 3, 2],
                "apparent_temperature": [3.1, 3.2]
              },
              "daily": {
                "time": ["2026-12-29"],
                "temperature_2m_max": [10.0],
                "temperature_2m_min": [5.0]
              }
            }
        """.trimIndent()
        val shortForecast = OpenMeteoParser.parseForecast(shortArrayJson, 11L)
        assertEquals(3, shortForecast.hourly.size)
        assertEquals(3.1, shortForecast.hourly[0].apparentTemperatureC!!, 0.001)
        assertEquals(3.2, shortForecast.hourly[1].apparentTemperatureC!!, 0.001)
        assertNull(shortForecast.hourly[2].apparentTemperatureC)
        assertEquals(8.0, shortForecast.hourly[2].temperatureC!!, 0.001)

        // Alan hiç yoksa veya yanlış tipteyse tüm saatlerde null kalır.
        val missingOrWrongType = """
            {
              "timezone": "Europe/Istanbul",
              "utc_offset_seconds": 10800,
              "current": {"time": "2026-12-29T09:30", "temperature_2m": 7.0, "weather_code": 3},
              "hourly": {
                "time": ["2026-12-29T08:00", "2026-12-29T09:00"],
                "temperature_2m": [6.0, 7.0],
                "weather_code": [3, 3]
              },
              "daily": {
                "time": ["2026-12-29"],
                "temperature_2m_max": [10.0],
                "temperature_2m_min": [5.0]
              }
            }
        """.trimIndent()
        val missingForecast = OpenMeteoParser.parseForecast(missingOrWrongType, 12L)
        assertEquals(2, missingForecast.hourly.size)
        assertTrue(missingForecast.hourly.all { it.apparentTemperatureC == null })

        val wrongTypeForecast = OpenMeteoParser.parseForecast(
            missingOrWrongType.replace(
                "\"weather_code\": [3, 3]",
                "\"weather_code\": [3, 3],\n                \"apparent_temperature\": \"bozuk\""
            ),
            13L
        )
        assertEquals(2, wrongTypeForecast.hourly.size)
        assertTrue(wrongTypeForecast.hourly.all { it.apparentTemperatureC == null })
        assertEquals(6.0, wrongTypeForecast.hourly[0].temperatureC!!, 0.001)
    }

    @Test
    fun parseForecast_readsMinutely15AndDistinguishesMissingSection() {
        val json = """
            {
              "timezone": "Europe/Istanbul",
              "utc_offset_seconds": 10800,
              "current": {
                "time": "2026-12-29T08:30",
                "temperature_2m": 7.0,
                "weather_code": 61
              },
              "hourly": {
                "time": ["2026-12-29T08:00"],
                "temperature_2m": [7.0],
                "weather_code": [61]
              },
              "daily": {
                "time": ["2026-12-29"],
                "temperature_2m_max": [10.0],
                "temperature_2m_min": [5.0]
              },
              "minutely_15": {
                "time": ["2026-12-29T08:30", "2026-12-29T08:45", "2026-12-29T09:00"],
                "precipitation": [0.0, 0.4, null],
                "precipitation_probability": [10, 70, 50],
                "weather_code": [3, 61, 80]
              }
            }
        """.trimIndent()
        val forecast = OpenMeteoParser.parseForecast(json, 10L)
        val minutely = forecast.minutely15
        assertNotNull(minutely)
        assertEquals(3, minutely!!.size)
        assertEquals("2026-12-29T08:30", minutely[0].time)
        assertEquals(0.0, minutely[0].precipitationMm!!, 0.001)
        assertEquals(10, minutely[0].precipitationProbability)
        assertEquals(3, minutely[0].weatherCode)
        assertEquals(0.4, minutely[1].precipitationMm!!, 0.001)
        assertEquals(70, minutely[1].precipitationProbability)
        assertEquals(61, minutely[1].weatherCode)
        assertNull(minutely[2].precipitationMm)
        assertEquals(50, minutely[2].precipitationProbability)
        assertEquals(80, minutely[2].weatherCode)

        // minutely_15 yoksa "veri yok" (null) olarak kalmalı, sıfır yağış listesiyle karışmamalı.
        assertNull(OpenMeteoParser.parseForecast(forecastJson, 0L).minutely15)
    }

    @Test
    fun parseForecast_malformedMinutely15DoesNotBreakHourlyOrDaily() {
        val json = """
            {
              "timezone": "Europe/Istanbul",
              "utc_offset_seconds": 10800,
              "current": {
                "time": "2026-12-29T08:30",
                "temperature_2m": 7.0,
                "weather_code": 61
              },
              "hourly": {
                "time": ["2026-12-29T08:00", "2026-12-29T09:00"],
                "temperature_2m": [7.0, 8.0],
                "precipitation_probability": [40, 60],
                "precipitation": [0.1, 0.3],
                "weather_code": [61, 63]
              },
              "daily": {
                "time": ["2026-12-29"],
                "weather_code": [61],
                "temperature_2m_max": [10.0],
                "temperature_2m_min": [5.0]
              },
              "minutely_15": {
                "time": [
                  "2026-12-29T08:00", "bozuk", "2026-02-30T08:00",
                  "2026-12-29T08:45", "2026-12-29T09:00", "2026-12-29T09:15"
                ],
                "precipitation": [-1.0, 2.0, 3.0, 0.5, 1e999],
                "precipitation_probability": [150, 70, 70, 70, 75],
                "weather_code": [999, 61, 61, null, 80]
              }
            }
        """.trimIndent()
        val forecast = OpenMeteoParser.parseForecast(json, 11L)
        // Saatlik ve günlük tahmin bozulmamalı.
        assertEquals(2, forecast.hourly.size)
        assertEquals(61, forecast.hourly[0].weatherCode)
        assertEquals(63, forecast.hourly[1].weatherCode)
        assertEquals(1, forecast.daily.size)
        assertEquals(10.0, forecast.daily[0].tempMaxC!!, 0.001)

        // Geçersiz zaman damgası ve aralık dışı değerler temizlenir; kalan geçerli noktalar korunur.
        val minutely = forecast.minutely15
        assertNotNull(minutely)
        assertEquals(2, minutely!!.size)
        assertEquals("2026-12-29T08:45", minutely[0].time)
        assertEquals(0.5, minutely[0].precipitationMm!!, 0.001)
        assertEquals(70, minutely[0].precipitationProbability)
        assertNull(minutely[0].weatherCode)
        assertEquals("2026-12-29T09:00", minutely[1].time)
        assertNull(minutely[1].precipitationMm)
        assertEquals(75, minutely[1].precipitationProbability)
        assertEquals(80, minutely[1].weatherCode)

        // Yanlış tipteki minutely_15 bloğu da tahmini bozmamalı.
        val wrongType = """
            {
              "timezone": "Europe/Istanbul",
              "current": {"time": "2026-12-29T08:30", "temperature_2m": 7.0, "weather_code": 61},
              "hourly": {
                "time": ["2026-12-29T08:00", "2026-12-29T09:00"],
                "temperature_2m": [7.0, 8.0],
                "weather_code": [61, 63]
              },
              "daily": {
                "time": ["2026-12-29"],
                "temperature_2m_max": [10.0],
                "temperature_2m_min": [5.0]
              },
              "minutely_15": []
            }
        """.trimIndent()
        val wrongTypeForecast = OpenMeteoParser.parseForecast(wrongType, 12L)
        assertNull(wrongTypeForecast.minutely15)
        assertEquals(2, wrongTypeForecast.hourly.size)
        assertEquals(1, wrongTypeForecast.daily.size)
    }

    @Test
    fun parseForecast_filtersIconStyleTrailingPartialDaysAndHours() {
        val json = """
            {
              "timezone": "Europe/Istanbul",
              "utc_offset_seconds": 10800,
              "current": {
                "time": "2027-01-04T12:00",
                "temperature_2m": 10.0,
                "weather_code": 3
              },
              "hourly": {
                "time": [
                  "2027-01-04T10:00", "2027-01-04T11:00", "2027-01-04T12:00",
                  "2027-01-04T13:00", "2027-01-04T14:00"
                ],
                "temperature_2m": [9.0, 9.5, null, null, null],
                "precipitation_probability": [10, 20, 30, 25, null],
                "precipitation": [0.0, 0.2, null, null, null],
                "weather_code": [3, 61, null, null, null],
                "is_day": [1, 1, 1, 1, 1]
              },
              "daily": {
                "time": ["2027-01-03", "2027-01-04", "2027-01-05", "2027-01-06"],
                "weather_code": [3, 2, null, null],
                "temperature_2m_max": [12.0, 10.0, null, null],
                "temperature_2m_min": [5.0, 4.0, null, null],
                "precipitation_sum": [0.0, 1.0, null, null],
                "precipitation_probability_max": [10, 40, 30, null],
                "sunrise": [
                  "2027-01-03T08:20", "2027-01-04T08:20",
                  "2027-01-05T08:20", "2027-01-06T08:20"
                ],
                "sunset": [
                  "2027-01-03T17:50", "2027-01-04T17:50",
                  "2027-01-05T17:51", "2027-01-06T17:51"
                ]
              }
            }
        """.trimIndent()
        val forecast = OpenMeteoParser.parseForecast(json, 99L)
        assertEquals(2, forecast.hourly.size)
        assertEquals(
            listOf("2027-01-04T10:00", "2027-01-04T11:00"),
            forecast.hourly.map { it.time }
        )
        assertEquals(2, forecast.daily.size)
        assertEquals(
            listOf("2027-01-03", "2027-01-04"),
            forecast.daily.map { it.date }
        )
    }

    @Test
    fun parseForecast_invalidOrErrorJson_throwsTypedErrors() {
        try {
            OpenMeteoParser.parseForecast("not json", 0L)
            fail("Parse hatası bekleniyordu")
        } catch (e: WeatherException) {
            assertEquals(WeatherError.Parse, e.error)
        }
        try {
            OpenMeteoParser.parseForecast("""{"error":true,"reason":"bad"}""", 0L)
            fail("Sunucu hatası bekleniyordu")
        } catch (e: WeatherException) {
            assertTrue(e.error is WeatherError.Server)
        }
        try {
            OpenMeteoParser.parseForecast("""{"timezone":"Europe/Istanbul"}""", 0L)
            fail("Parse hatası bekleniyordu")
        } catch (e: WeatherException) {
            assertEquals(WeatherError.Parse, e.error)
        }
    }

    @Test
    fun parseAirQuality_readsAqiPollutantsAndPollen() {
        val air = OpenMeteoParser.parseAirQuality(airJson)
        assertEquals("2026-12-29T08:00", air.time)
        assertEquals(46, air.europeanAqi)
        assertEquals(20.6, air.pm25!!, 0.001)
        assertEquals(28.5, air.pm10!!, 0.001)
        assertEquals(23.0, air.ozone!!, 0.001)
        assertEquals(34.7, air.nitrogenDioxide!!, 0.001)
        assertEquals(0.0, air.alderPollen!!, 0.001)
        assertEquals(2.5, air.birchPollen!!, 0.001)
        assertNull(air.grassPollen)
        assertTrue(air.hasPollenData)
        assertTrue(air.pollenValues.any { it.first == "Huş" && it.second == 2.5 })
        assertFalse(air.pollenValues.any { it.first == "Çimen" })
    }

    @Test
    fun parseAirQuality_invalid_throwsParse() {
        try {
            OpenMeteoParser.parseAirQuality("[]")
            fail("Parse hatası bekleniyordu")
        } catch (e: WeatherException) {
            assertEquals(WeatherError.Parse, e.error)
        }
    }

    @Test
    fun next24Hours_startsAtCurrentHourAndLimitsTo24() {
        val forecast = OpenMeteoParser.parseForecast(forecastJson, 0L)
        val selected = ForecastSelector.next24Hours(forecast)
        assertEquals("2026-12-29T08:00", selected.first().time)
        assertEquals(4, selected.size)
        assertEquals("2026-12-29T08:00", ForecastSelector.currentHour(forecast)?.time)
        assertEquals("2026-12-29", ForecastSelector.today(forecast)?.date)

        val manyHours = (0 until 40).map { i ->
            val day = 29 + (8 + i) / 24
            val hour = (8 + i) % 24
            "2026-12-${day.toString().padStart(2, '0')}T${hour.toString().padStart(2, '0')}:00"
        }
        val longForecast = forecast.copy(
            hourly = manyHours.map { time ->
                com.lyldz.rasit.data.model.HourlyPoint(
                    time = time,
                    temperatureC = 5.0,
                    precipitationProbability = 0,
                    precipitationMm = 0.0,
                    weatherCode = 0,
                    uvIndex = 0.0,
                    humidityPercent = 50,
                    windSpeedKmh = 1.0,
                    windGustsKmh = 2.0,
                    isDay = true
                )
            }
        )
        val next = ForecastSelector.next24Hours(longForecast)
        assertEquals(24, next.size)
        assertEquals("2026-12-29T08:00", next.first().time)
        assertEquals("2026-12-30T07:00", next.last().time)
    }

    @Test
    fun dataSource_buildsUrlsForDefaultOpenMeteoAndCustomModel() {
        val defaults = Settings()
        val defaultSource = OpenMeteoWeatherDataSource(defaults)
        val forecastUrl = defaultSource.buildForecastUrl(41.0082, 28.9784)
        assertTrue(forecastUrl.startsWith("https://api.open-meteo.com/v1/forecast?"))
        assertTrue(forecastUrl.contains("latitude=41.0082"))
        assertTrue(forecastUrl.contains("longitude=28.9784"))
        assertTrue(forecastUrl.contains("models=best_match"))
        assertTrue(forecastUrl.contains("current=temperature_2m"))
        assertTrue(forecastUrl.contains("hourly=temperature_2m"))
        assertTrue(forecastUrl.contains("apparent_temperature"))
        assertTrue(forecastUrl.contains("pressure_msl"))
        assertTrue(forecastUrl.contains("daily=weather_code"))
        assertTrue(forecastUrl.contains("minutely_15=precipitation,precipitation_probability,weather_code"))
        assertTrue(forecastUrl.contains("forecast_days=10"))
        assertTrue(forecastUrl.contains("past_days=1"))
        assertFalse("past_hours kendi sunucuda 217 günlük eksen üretiyordu (P0)", forecastUrl.contains("past_hours"))
        assertEquals(1, OpenMeteoWeatherDataSource.PAST_DAYS)
        assertTrue(OpenMeteoWeatherDataSource.HOURLY_FIELDS.contains("pressure_msl"))
        assertTrue(OpenMeteoWeatherDataSource.HOURLY_FIELDS.contains("apparent_temperature"))
        val noMinutelyUrl = defaultSource.buildForecastUrl(41.0082, 28.9784, includeMinutely15 = false)
        assertFalse(noMinutelyUrl.contains("minutely_15"))
        assertFalse(noMinutelyUrl.contains("minutely15"))
        assertTrue(noMinutelyUrl.contains("past_days=1"))
        assertFalse(noMinutelyUrl.contains("past_hours"))
        assertTrue(noMinutelyUrl.contains("pressure_msl"))
        val airUrl = defaultSource.buildAirQualityUrl(41.0082, 28.9784)
        assertTrue(airUrl.startsWith("https://air-quality-api.open-meteo.com/v1/air-quality?"))
        assertTrue(airUrl.contains("european_aqi"))
        assertTrue(airUrl.contains("ragweed_pollen"))

        val publicEcmwf = Settings(
            serverPreset = ServerPreset.OPEN_METEO,
            model = ForecastModel.ECMWF
        )
        val publicSource = OpenMeteoWeatherDataSource(publicEcmwf)
        assertTrue(publicSource.buildForecastUrl(1.0, 2.0).startsWith("https://api.open-meteo.com/v1/forecast?"))
        assertTrue(publicSource.buildForecastUrl(1.0, 2.0).contains("models=ecmwf_ifs025"))
        assertTrue(publicSource.buildAirQualityUrl(1.0, 2.0).startsWith("https://air-quality-api.open-meteo.com/v1/air-quality?"))
        assertNotNull(OpenMeteoWeatherDataSource.CURRENT_FIELDS)
    }

    @Test
    fun rainViewerParser_keepsLastTwoHoursAndBuildsUniversalBlueTiles() {
        val generated = 1798522822L
        val json = """
            {
              "version": "2.0",
              "generated": $generated,
              "host": "https://tilecache.rainviewer.com",
              "radar": {
                "past": [
                  {"time": ${generated - 3 * 3600}, "path": "/v2/radar/old"},
                  {"time": ${generated - 2 * 3600}, "path": "/v2/radar/first"},
                  {"time": ${generated - 3600}, "path": "/v2/radar/mid"},
                  {"time": ${generated - 60}, "path": "/v2/radar/last"}
                ],
                "nowcast": []
              }
            }
        """.trimIndent()
        val frames = RainViewerParser.parse(json)
        assertEquals(3, frames.size)
        assertEquals(listOf("/v2/radar/first", "/v2/radar/mid", "/v2/radar/last"), frames.map { it.path })
        assertTrue(frames.all { it.color == 2 })
        assertTrue(frames.all { it.maxZoom == 7 })
        assertEquals("Universal Blue", com.lyldz.rasit.radar.RainViewerRadarSource().colorSchemeName)
        val url = frames.last().tileUrlTemplate
        assertEquals(
            "https://tilecache.rainviewer.com/v2/radar/last/256/{z}/{x}/{y}/2/1_1.png",
            url
        )

        val wrapped = RainViewerParser.parse(json, maxZoom = 12, colorScheme = 2)
        assertTrue(wrapped.all { it.maxZoom == 7 })

        try {
            RainViewerParser.parse("bozuk")
            fail("Parse hatası bekleniyordu")
        } catch (e: WeatherException) {
            assertEquals(WeatherError.Parse, e.error)
        }
    }

    @Test
    fun rainViewerParser_rejectsUntrustedHostAndUnsafePaths() {
        val generated = 1798522822L
        val badHost = """
            {"generated":$generated,"host":"https://evil.example","radar":{"past":[
              {"time":${generated - 60},"path":"/v2/radar/abc"}
            ]}}
        """.trimIndent()
        try {
            RainViewerParser.parse(badHost)
            fail("Güvenilmeyen host Parse hatası vermeliydi")
        } catch (e: WeatherException) {
            assertEquals(WeatherError.Parse, e.error)
        }

        val httpHost = """
            {"generated":$generated,"host":"http://tilecache.rainviewer.com","radar":{"past":[
              {"time":${generated - 60},"path":"/v2/radar/abc"}
            ]}}
        """.trimIndent()
        try {
            RainViewerParser.parse(httpHost)
            fail("HTTP host Parse hatası vermeliydi")
        } catch (e: WeatherException) {
            assertEquals(WeatherError.Parse, e.error)
        }

        val paths = """
            {"generated":$generated,"host":"https://tilecache.rainviewer.com","radar":{"past":[
              {"time":${generated - 300},"path":"/v2/radar/good"},
              {"time":${generated - 240},"path":"/v2/radar/../../evil"},
              {"time":${generated - 180},"path":"/v2/radar/bad?x=1"},
              {"time":${generated - 120},"path":"/other/path"},
              {"time":${generated - 60},"path":"/v2/radar/also_good"}
            ]}}
        """.trimIndent()
        val safeFrames = RainViewerParser.parse(paths)
        assertEquals(listOf("/v2/radar/good", "/v2/radar/also_good"), safeFrames.map { it.path })
        assertTrue(safeFrames.all { it.host == "https://tilecache.rainviewer.com" })
    }

    @Test
    fun parseForecast_pastDaysOne_parsesElevenDaysAndTrimsMinutelyTo48Hours() {
        val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")
        // past_days=1 ile hourly 264 saat (dün 00:00 → +10. gün 23:00), daily 11 gün (dün + 10).
        val hourStart = LocalDateTime.of(2026, 12, 28, 0, 0)
        val hourTimes = (0 until 264).map { hourStart.plusHours(it.toLong()).format(fmt) }
        val temps = (0 until 264).map { 5.0 + (it % 10) * 0.1 }
        val pressures = (0 until 264).map { 1000.0 + it * 0.5 }
        val dayStart = java.time.LocalDate.of(2026, 12, 28)
        val dates = (0 until 11).map { dayStart.plusDays(it.toLong()).toString() }
        // minutely_15: dün 00:00'dan itibaren 430 nokta (96 dün + 34 bugün geçmiş + 300 gelecek).
        val minuteStart = LocalDateTime.of(2026, 12, 28, 0, 0)
        val minuteTimes = (0 until 430).map { minuteStart.plusMinutes(it * 15L).format(fmt) }
        val json = """
            {
              "timezone": "Europe/Istanbul",
              "utc_offset_seconds": 10800,
              "current": {"time": "2026-12-29T08:30", "temperature_2m": 7.0, "weather_code": 61},
              "hourly": {
                "time": [${hourTimes.joinToString(",") { "\"$it\"" }}],
                "temperature_2m": [${temps.joinToString(",")}],
                "pressure_msl": [${pressures.joinToString(",")}],
                "weather_code": [${List(264) { "61" }.joinToString(",")}]
              },
              "daily": {
                "time": [${dates.joinToString(",") { "\"$it\"" }}],
                "temperature_2m_max": [${List(11) { "10.0" }.joinToString(",")}],
                "temperature_2m_min": [${List(11) { "5.0" }.joinToString(",")}],
                "weather_code": [${List(11) { "61" }.joinToString(",")}]
              },
              "minutely_15": {
                "time": [${minuteTimes.joinToString(",") { "\"$it\"" }}],
                "precipitation": [${List(430) { "0.2" }.joinToString(",")}],
                "precipitation_probability": [${List(430) { "60" }.joinToString(",")}],
                "weather_code": [${List(430) { "61" }.joinToString(",")}]
              }
            }
        """.trimIndent()
        val forecast = OpenMeteoParser.parseForecast(json, 10L)

        // daily 11 gün: dün + 10; bugün ve sonrası 10 gün; dün ayrı yardımcıyla.
        assertEquals(11, forecast.daily.size)
        assertEquals("2026-12-28", forecast.daily.first().date)
        assertEquals("2027-01-07", forecast.daily.last().date)
        assertEquals("2026-12-29", ForecastSelector.today(forecast)?.date)
        assertEquals("2026-12-28", ForecastSelector.yesterday(forecast)?.date)
        val upcoming = ForecastSelector.upcomingDays(forecast)
        assertEquals(10, upcoming.size)
        assertEquals("2026-12-29", upcoming.first().date)
        assertEquals("2027-01-07", upcoming.last().date)
        assertTrue(upcoming.none { it.date < "2026-12-29" })

        // hourly 264 saat; mevcut saatten itibaren 24 saat gelecek saatlerden seçilir.
        assertEquals(264, forecast.hourly.size)
        assertEquals("2026-12-28T00:00", forecast.hourly.first().time)
        assertEquals("2027-01-07T23:00", forecast.hourly.last().time)
        val next24 = ForecastSelector.next24Hours(forecast)
        assertEquals(24, next24.size)
        assertEquals("2026-12-29T08:00", next24.first().time)
        assertEquals("2026-12-30T07:00", next24.last().time)

        // minutely_15: geçmiş noktalar atılır, en fazla ilk 48 saat (192 nokta) saklanır.
        val minutely = requireNotNull(forecast.minutely15)
        assertEquals(192, minutely.size)
        assertEquals("2026-12-29T08:30", minutely.first().time)
        assertEquals("2026-12-31T08:15", minutely.last().time)
        assertTrue(minutely.all { it.time >= "2026-12-29T08:30" })
        assertTrue(minutely.all { it.precipitationProbability == 60 })

        // 3 saatlik basınç eğilimi: günün ilk saatlerinde (01:30) 3 saat öncesi düne düşer;
        // past_days=1 ile dünün saatleri mevcut olduğundan eğilim hesaplanabilir.
        val morningTrend = WeatherInsights.pressureTrend(forecast.hourly, forecast.current.time)
        assertNotNull(morningTrend)
        assertEquals(1.5, morningTrend!!.deltaHpa, 0.001)
        assertEquals(PressureDirection.RISING, morningTrend.direction)
        val earlyForecast = forecast.copy(current = forecast.current.copy(time = "2026-12-29T01:30"))
        val earlyTrend = WeatherInsights.pressureTrend(earlyForecast.hourly, earlyForecast.current.time)
        assertNotNull(earlyTrend)
        assertEquals(1.5, earlyTrend!!.deltaHpa, 0.001)
        assertEquals(PressureDirection.RISING, earlyTrend.direction)
    }

    @Test
    fun forecastSelector_upcomingDaysAndYesterdayHandleLegacyCacheAndBlankCurrentTime() {
        val forecast = OpenMeteoParser.parseForecast(forecastJson, 0L)
        // forecastJson günlükleri yalnız bugün + yarın: dün yok → null (eski önbellek).
        assertNull(ForecastSelector.yesterday(forecast))
        assertEquals(listOf("2026-12-29", "2026-12-30"), ForecastSelector.upcomingDays(forecast).map { it.date })
        assertEquals(1, ForecastSelector.upcomingDays(forecast, limit = 1).size)
        assertTrue(ForecastSelector.upcomingDays(forecast, limit = 0).isEmpty())

        val blankCurrent = forecast.copy(current = forecast.current.copy(time = ""))
        assertEquals(2, ForecastSelector.upcomingDays(blankCurrent).size)
        assertNull(ForecastSelector.yesterday(blankCurrent))
    }

    @Test
    fun parseCitySummaries_mapsArrayByIndexAndSanitizesInvalidFields() {
        val json = """
            [
              {"current":{"time":"2026-12-29T08:30","temperature_2m":7.4,"weather_code":61,"is_day":1},
               "daily":{"time":["2026-12-29"],"temperature_2m_max":[10.2],
                        "temperature_2m_min":[5.1],"precipitation_probability_max":[70]}},
              {"current":{"temperature_2m":"8.0","weather_code":999,"is_day":0},
               "daily":{"temperature_2m_max":[1e999],"temperature_2m_min":[1e999],
                        "precipitation_probability_max":[150]}},
              {"daily":{"temperature_2m_max":[12.0],"temperature_2m_min":[4.0]}},
              "gecersiz"
            ]
        """.trimIndent()
        val result = OpenMeteoParser.parseCitySummaries(json, fetchedAt = 1234L, expectedCount = 5)
        assertEquals(5, result.size)
        val first = requireNotNull(result[0])
        assertEquals(7.4, first.temperatureC!!, 0.001)
        assertEquals(61, first.weatherCode)
        assertTrue(first.isDay)
        assertEquals(10.2, first.tempMaxC!!, 0.001)
        assertEquals(5.1, first.tempMinC!!, 0.001)
        assertEquals(70, first.precipitationProbabilityMax)
        assertEquals(1234L, first.fetchedAt)

        // Geçersiz alanlar null'a indirgenir; öğe yine sırayla döner.
        val second = requireNotNull(result[1])
        assertNull(second.temperatureC)
        assertNull(second.weatherCode)
        assertFalse(second.isDay)
        assertNull(second.tempMaxC)
        assertNull(second.tempMinC)
        assertNull(second.precipitationProbabilityMax)
        assertEquals(1234L, second.fetchedAt)

        // current yoksa sıcaklık/kod null, isDay varsayılan true; daily alanları korunur.
        val third = requireNotNull(result[2])
        assertNull(third.temperatureC)
        assertNull(third.weatherCode)
        assertTrue(third.isDay)
        assertEquals(12.0, third.tempMaxC!!, 0.001)
        assertEquals(4.0, third.tempMinC!!, 0.001)

        // Nesne olmayan öğe ve eksik öğe → null.
        assertNull(result[3])
        assertNull(result[4])

        // Dizi istenenden kısa: eksik öğeler null.
        assertEquals(listOf<Any?>(null, null), OpenMeteoParser.parseCitySummaries("[]", 1L, 2))
        // expectedCount 0 → boş.
        assertTrue(OpenMeteoParser.parseCitySummaries("[]", 1L, 0).isEmpty())
    }

    @Test
    fun parseCitySummaries_acceptsSingleObjectForSingleCityAndMapsErrors() {
        val single = """
            {"current":{"temperature_2m":6.5,"weather_code":3,"is_day":0},
             "daily":{"temperature_2m_max":[9.0],"temperature_2m_min":[2.0],
                      "precipitation_probability_max":[40]}}
        """.trimIndent()
        val one = OpenMeteoParser.parseCitySummaries(single, 50L, 1).single()
        assertNotNull(one)
        assertEquals(6.5, one!!.temperatureC!!, 0.001)
        assertEquals(3, one.weatherCode)
        assertFalse(one.isDay)
        assertEquals(9.0, one.tempMaxC!!, 0.001)
        assertEquals(2.0, one.tempMinC!!, 0.001)
        assertEquals(40, one.precipitationProbabilityMax)
        assertEquals(50L, one.fetchedAt)

        // Birden fazla şehir beklenirken tekil nesne sıra eşlemesi için güvenli değil → Parse.
        try {
            OpenMeteoParser.parseCitySummaries(single, 50L, 2)
            fail("Tekil nesne çoklu şehir için Parse vermeliydi")
        } catch (e: WeatherException) {
            assertEquals(WeatherError.Parse, e.error)
        }

        // error:true → Server(400) (hem kök nesne hem dizi öğesi).
        for (body in listOf("""{"error":true,"reason":"bad"}""", """[{"error":true}]""")) {
            try {
                OpenMeteoParser.parseCitySummaries(body, 50L, 1)
                fail("error:true Server(400) vermeliydi: $body")
            } catch (e: WeatherException) {
                val error = e.error as? WeatherError.Server
                assertNotNull(error)
                assertEquals(400, error!!.code)
            }
        }

        // Bozuk JSON / beklenmeyen kök → Parse.
        for (bad in listOf("bozuk", "5", "null", "{")) {
            try {
                OpenMeteoParser.parseCitySummaries(bad, 50L, 1)
                fail("Bozuk JSON Parse vermeliydi: $bad")
            } catch (e: WeatherException) {
                assertEquals(WeatherError.Parse, e.error)
            }
        }
    }

    @Test
    fun dataSource_buildsCitySummariesUrlWithCommaSeparatedCoordinates() {
        val source = OpenMeteoWeatherDataSource(Settings())
        assertEquals("", source.buildCitySummariesUrl(emptyList()))
        val cities = listOf(
            SavedCity("a", "A", "R", latitude = 41.00824, longitude = 28.9784),
            SavedCity("b", "B", "R", latitude = 39.9334, longitude = -0.1278)
        )
        val url = source.buildCitySummariesUrl(cities)
        assertTrue(url.startsWith("https://api.open-meteo.com/v1/forecast?"))
        assertTrue(url.contains("latitude=41.0082,39.9334"))
        assertTrue(url.contains("longitude=28.9784,-0.1278"))
        assertTrue(url.contains("current=temperature_2m,weather_code,is_day"))
        assertTrue(url.contains("daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max"))
        assertTrue(url.contains("timezone=auto"))
        assertTrue(url.contains("forecast_days=1"))
        assertTrue(url.contains("wind_speed_unit=kmh"))
        assertTrue(url.contains("&models=best_match"))
        // Özet isteği ağır geçmiş/minutely parametreleri taşımaz.
        assertFalse(url.contains("past_days"))
        assertFalse(url.contains("past_hours"))
        assertFalse(url.contains("minutely_15"))
        assertFalse(url.contains("hourly="))

        val ecmwfSource = OpenMeteoWeatherDataSource(Settings(model = ForecastModel.ECMWF))
        assertTrue(ecmwfSource.buildCitySummariesUrl(cities).contains("&models=ecmwf_ifs025"))
        val iconSource = OpenMeteoWeatherDataSource(Settings(model = ForecastModel.ICON))
        assertTrue(iconSource.buildCitySummariesUrl(cities).contains("&models=icon_global"))
    }
}
