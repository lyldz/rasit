package com.lyldz.rasit

import com.lyldz.rasit.data.model.WeatherError
import com.lyldz.rasit.data.model.WeatherException
import com.lyldz.rasit.data.weather.HttpJsonClient
import com.lyldz.rasit.data.weather.OpenMeteoWeatherDataSource
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList

class Minutely15DataSourceTest {

    private val forecastJson = """
        {
          "latitude": 41.0,
          "longitude": 29.0,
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
            "temperature_2m_max": [10.0],
            "temperature_2m_min": [5.0]
          }
        }
    """.trimIndent()

    private fun HttpExchange.respond(code: Int, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        responseHeaders.add("Content-Type", "application/json; charset=utf-8")
        sendResponseHeaders(code, bytes.size.toLong())
        responseBody.use { it.write(bytes) }
    }

    private fun sourceFor(port: Int): OpenMeteoWeatherDataSource {
        val client = HttpJsonClient(
            initialUrlValidator = { it.host == "127.0.0.1" && it.port == port },
            redirectValidator = { _, target ->
                target.protocol == "http" && target.host == "127.0.0.1" && target.port == port
            }
        )
        return OpenMeteoWeatherDataSource(
            forecastBaseUrl = "http://127.0.0.1:$port",
            airQualityBaseUrl = "http://127.0.0.1:$port",
            model = "best_match",
            http = client,
            now = { 4321L }
        )
    }

    @Test
    fun fetchForecast_retriesOnceWithoutMinutely15WhenServerRejectsParameter() = runBlocking {
        val requests = CopyOnWriteArrayList<String>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1/forecast") { exchange ->
            val query = exchange.requestURI.rawQuery.orEmpty()
            requests.add(query)
            if (query.contains("minutely_15=")) {
                exchange.respond(
                    400,
                    """{"error":true,"reason":"minutely_15 is not supported by this model"}"""
                )
            } else {
                exchange.respond(200, forecastJson)
            }
        }
        server.start()
        try {
            val source = sourceFor(server.address.port)
            val forecast = source.fetchForecast(41.0, 29.0)
            assertEquals(2, requests.size)
            assertTrue(requests[0].contains("minutely_15=precipitation,precipitation_probability,weather_code"))
            assertFalse(requests[1].contains("minutely_15"))
            assertFalse(requests[1].contains("minutely15"))
            assertEquals("Europe/Istanbul", forecast.timezone)
            assertEquals(2, forecast.hourly.size)
            assertNull(forecast.minutely15)
            assertEquals(4321L, forecast.fetchedAt)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun fetchForecast_doesNotRetryOnServer5xxEvenIfBodyMentionsMinutely15() = runBlocking {
        val requests = CopyOnWriteArrayList<String>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1/forecast") { exchange ->
            requests.add(exchange.requestURI.rawQuery.orEmpty())
            exchange.respond(503, """{"error":true,"reason":"minutely_15 backend overloaded"}""")
        }
        server.start()
        try {
            val source = sourceFor(server.address.port)
            try {
                source.fetchForecast(41.0, 29.0)
                fail("HTTP 503 hata olarak dönmeliydi")
            } catch (e: WeatherException) {
                val error = e.error as? WeatherError.Server
                assertNotNull(error)
                assertEquals(503, error!!.code)
            }
            assertEquals(1, requests.size)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun fetchForecast_doesNotRetryOnUnrelatedHttp400() = runBlocking {
        val requests = CopyOnWriteArrayList<String>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1/forecast") { exchange ->
            requests.add(exchange.requestURI.rawQuery.orEmpty())
            exchange.respond(400, """{"error":true,"reason":"invalid models parameter"}""")
        }
        server.start()
        try {
            val source = sourceFor(server.address.port)
            try {
                source.fetchForecast(41.0, 29.0)
                fail("İlgisiz HTTP 400 hata olarak dönmeliydi")
            } catch (e: WeatherException) {
                val error = e.error as? WeatherError.Server
                assertNotNull(error)
                assertEquals(400, error!!.code)
                assertNotNull(error.responseBody)
            }
            assertEquals(1, requests.size)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun fetchForecast_retriesOnlyOnceIfFallbackRequestAlsoFails() = runBlocking {
        val requests = CopyOnWriteArrayList<String>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1/forecast") { exchange ->
            requests.add(exchange.requestURI.rawQuery.orEmpty())
            exchange.respond(400, """{"error":true,"reason":"minutely_15 rejected again"}""")
        }
        server.start()
        try {
            val source = sourceFor(server.address.port)
            try {
                source.fetchForecast(41.0, 29.0)
                fail("Fallback de başarısız olunca hata dönmeliydi")
            } catch (e: WeatherException) {
                assertTrue(e.error is WeatherError.Server)
            }
            assertEquals(2, requests.size)
            assertTrue(requests[0].contains("minutely_15="))
            assertFalse(requests[1].contains("minutely_15"))
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun fetchForecast_doesNotRetryOnOrdinaryNetworkError() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        server.start()
        server.stop(0)
        val source = sourceFor(port)
        try {
            source.fetchForecast(41.0, 29.0)
            fail("Kapalı porta istek ağ hatası vermeliydi")
        } catch (e: WeatherException) {
            assertEquals(WeatherError.Network, e.error)
        }
    }
}
