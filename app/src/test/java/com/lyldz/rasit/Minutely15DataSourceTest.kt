package com.lyldz.rasit

import com.lyldz.rasit.data.model.WeatherError
import com.lyldz.rasit.data.model.WeatherException
import com.lyldz.rasit.data.weather.HttpJsonClient
import com.lyldz.rasit.data.weather.HttpRateLimitException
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
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

class Minutely15DataSourceTest {

    private data class RetryAfterCase(
        val retryAfterHeader: String?,
        val expectedWaitMs: Long
    )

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

    private fun HttpExchange.respondWithRetryAfter(code: Int, body: String, retryAfter: String?) {
        retryAfter?.let { responseHeaders.add("Retry-After", it) }
        respond(code, body)
    }

    /** Sunucu işleyicisi isteği gerçekten görsün diye sayacın artmasını bekler (zaman aşımı testleri). */
    private fun awaitRequestCount(requests: AtomicInteger, expected: Int, timeoutMs: Long = 3_000L) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (requests.get() < expected && System.currentTimeMillis() < deadline) {
            Thread.sleep(10)
        }
    }

    private fun sourceFor(
        port: Int,
        isCustomServer: Boolean = false,
        connectTimeoutMs: Int = 20_000,
        readTimeoutMs: Int = 30_000,
        retryDelayMs: Long = 1_000L,
        retryWaiter: suspend (Long) -> Unit = {}
    ): OpenMeteoWeatherDataSource {
        val client = HttpJsonClient(
            connectTimeoutMs = connectTimeoutMs,
            readTimeoutMs = readTimeoutMs,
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
            now = { 4321L },
            isCustomServer = isCustomServer,
            retryDelayMs = retryDelayMs,
            retryWaiter = retryWaiter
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
            assertTrue(requests[0].contains("past_days=1"))
            assertFalse(requests[0].contains("past_hours"))
            assertFalse(requests[1].contains("minutely_15"))
            assertFalse(requests[1].contains("minutely15"))
            assertTrue(requests[1].contains("past_days=1"))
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

    // ---------------------------------------------------------------- Kendi sunucu dayanıklılığı (P0)

    @Test
    fun customServer_timeoutRetriesOnceThenSucceeds() = runBlocking {
        val requests = AtomicInteger(0)
        val waits = CopyOnWriteArrayList<Long>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()
        server.createContext("/v1/forecast") { exchange ->
            if (requests.incrementAndGet() == 1) {
                // İlk istek okuma zaman aşımına uğrayacak kadar yavaş (soğuk sunucu benzetimi).
                Thread.sleep(1_500)
                runCatching { exchange.respond(200, forecastJson) }
            } else {
                exchange.respond(200, forecastJson)
            }
        }
        server.start()
        try {
            val source = sourceFor(
                port = server.address.port,
                isCustomServer = true,
                readTimeoutMs = 500,
                retryWaiter = { waits += it }
            )
            val forecast = source.fetchForecast(41.0, 29.0)
            awaitRequestCount(requests, expected = 2)
            assertEquals(2, requests.get())
            assertEquals(listOf(1_000L), waits)
            assertEquals(7.0, forecast.current.temperatureC, 0.001)
        } finally {
            server.stop(0)
            (server.executor as? ExecutorService)?.shutdownNow()
        }
    }

    @Test
    fun customServer_retriesServer5xxOnce() = runBlocking {
        val requests = AtomicInteger(0)
        val waits = CopyOnWriteArrayList<Long>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1/forecast") { exchange ->
            if (requests.incrementAndGet() == 1) {
                exchange.respond(503, """{"error":true,"reason":"warming up"}""")
            } else {
                exchange.respond(200, forecastJson)
            }
        }
        server.start()
        try {
            val source = sourceFor(server.address.port, isCustomServer = true, retryWaiter = { waits += it })
            val forecast = source.fetchForecast(41.0, 29.0)
            assertEquals(2, requests.get())
            assertEquals(listOf(1_000L), waits)
            assertEquals(7.0, forecast.current.temperatureC, 0.001)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun customServer_429HonorsRetryAfterUpTo30SecondsAndFallsBackTo1Second() = runBlocking {
        val cases = listOf(
            RetryAfterCase(retryAfterHeader = "5", expectedWaitMs = 5_000L),
            RetryAfterCase(retryAfterHeader = "30", expectedWaitMs = 30_000L),
            RetryAfterCase(retryAfterHeader = "120", expectedWaitMs = 1_000L),
            RetryAfterCase(retryAfterHeader = null, expectedWaitMs = 1_000L)
        )
        for (case in cases) {
            val requests = AtomicInteger(0)
            val waits = CopyOnWriteArrayList<Long>()
            val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
            server.createContext("/v1/forecast") { exchange ->
                if (requests.incrementAndGet() == 1) {
                    exchange.respondWithRetryAfter(
                        code = 429,
                        body = """{"error":true,"reason":"rate limit"}""",
                        retryAfter = case.retryAfterHeader
                    )
                } else {
                    exchange.respond(200, forecastJson)
                }
            }
            server.start()
            try {
                val source = sourceFor(server.address.port, isCustomServer = true, retryWaiter = { waits += it })
                val forecast = source.fetchForecast(41.0, 29.0)
                assertEquals("Retry-After=${case.retryAfterHeader}", 2, requests.get())
                assertEquals("Retry-After=${case.retryAfterHeader}", listOf(case.expectedWaitMs), waits)
                assertEquals(7.0, forecast.current.temperatureC, 0.001)
            } finally {
                server.stop(0)
            }
        }
    }

    @Test
    fun customServer_429TwiceThrowsRateLimitAfterSingleRetry() = runBlocking {
        val requests = AtomicInteger(0)
        val waits = CopyOnWriteArrayList<Long>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1/forecast") { exchange ->
            requests.incrementAndGet()
            exchange.respondWithRetryAfter(
                code = 429,
                body = """{"error":true,"reason":"rate limit"}""",
                retryAfter = "2"
            )
        }
        server.start()
        try {
            val source = sourceFor(server.address.port, isCustomServer = true, retryWaiter = { waits += it })
            try {
                source.fetchForecast(41.0, 29.0)
                fail("İki 429 sonrası HttpRateLimitException bekleniyordu")
            } catch (e: HttpRateLimitException) {
                assertEquals(2L, e.retryAfterSeconds)
            }
            assertEquals(2, requests.get())
            assertEquals(listOf(2_000L), waits)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun customServer_doesNotRetryOnUnrelatedHttp400() = runBlocking {
        val requests = AtomicInteger(0)
        val waits = CopyOnWriteArrayList<Long>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1/forecast") { exchange ->
            requests.incrementAndGet()
            exchange.respond(400, """{"error":true,"reason":"invalid models parameter"}""")
        }
        server.start()
        try {
            val source = sourceFor(server.address.port, isCustomServer = true, retryWaiter = { waits += it })
            try {
                source.fetchForecast(41.0, 29.0)
                fail("HTTP 400 hata olarak dönmeliydi")
            } catch (e: WeatherException) {
                val error = e.error as? WeatherError.Server
                assertNotNull(error)
                assertEquals(400, error!!.code)
            }
            assertEquals("400 CUSTOM'da tekrar edilmez", 1, requests.get())
            assertTrue(waits.isEmpty())
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun publicServer_doesNotRetryOnTimeoutAndMapsToTimeout() = runBlocking {
        val requests = AtomicInteger(0)
        val waits = CopyOnWriteArrayList<Long>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()
        server.createContext("/v1/forecast") { exchange ->
            requests.incrementAndGet()
            Thread.sleep(1_000)
            runCatching { exchange.respond(200, forecastJson) }
        }
        server.start()
        try {
            val source = sourceFor(
                port = server.address.port,
                isCustomServer = false,
                readTimeoutMs = 150,
                retryWaiter = { waits += it }
            )
            try {
                source.fetchForecast(41.0, 29.0)
                fail("Zaman aşımı WeatherError.Timeout olmalıydı")
            } catch (e: WeatherException) {
                assertEquals(WeatherError.Timeout, e.error)
            }
            awaitRequestCount(requests, expected = 1)
            assertEquals("Genel Open-Meteo'da retry yok", 1, requests.get())
            assertTrue(waits.isEmpty())
        } finally {
            server.stop(0)
            (server.executor as? ExecutorService)?.shutdownNow()
        }
    }

    @Test
    fun offlineError_mapsToCustomServerUnreachableOnlyForCustomServer() = runBlocking {
        fun offlineSource(isCustom: Boolean): OpenMeteoWeatherDataSource {
            val client = HttpJsonClient(openConnection = { throw UnknownHostException("tailnet.example") })
            return OpenMeteoWeatherDataSource(
                forecastBaseUrl = "https://ornek.example.com",
                airQualityBaseUrl = "https://ornek.example.com",
                model = "best_match",
                http = client,
                now = { 1L },
                isCustomServer = isCustom,
                retryWaiter = {}
            )
        }

        try {
            offlineSource(isCustom = true).fetchForecast(41.0, 29.0)
            fail("Özel sunucu çevrimdışı hatası bekleniyordu")
        } catch (e: WeatherException) {
            assertEquals(WeatherError.CustomServerUnreachable, e.error)
        }
        try {
            offlineSource(isCustom = true).fetchAirQuality(41.0, 29.0)
            fail("Özel sunucu AQ çevrimdışı hatası bekleniyordu")
        } catch (e: WeatherException) {
            assertEquals(WeatherError.CustomServerUnreachable, e.error)
        }
        try {
            offlineSource(isCustom = false).fetchForecast(41.0, 29.0)
            fail("Genel sunucu çevrimdışı hatası bekleniyordu")
        } catch (e: WeatherException) {
            assertEquals(WeatherError.Network, e.error)
        }
    }

    @Test
    fun fetchAirQuality_timeoutMapsToTimeout() = runBlocking {
        val client = HttpJsonClient(openConnection = { throw SocketTimeoutException("timeout") })
        val source = OpenMeteoWeatherDataSource(
            forecastBaseUrl = "https://ornek.example.com",
            airQualityBaseUrl = "https://ornek.example.com",
            model = "best_match",
            http = client,
            now = { 1L },
            isCustomServer = true,
            retryWaiter = {}
        )
        try {
            source.fetchAirQuality(41.0, 29.0)
            fail("AQ zaman aşımı WeatherError.Timeout olmalıydı")
        } catch (e: WeatherException) {
            assertEquals(WeatherError.Timeout, e.error)
        }
    }

    @Test
    fun fetchCitySummaries_chunksAt25AndKeepsRequestOrder() = runBlocking {
        val requests = CopyOnWriteArrayList<String>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1/forecast") { exchange ->
            val query = exchange.requestURI.rawQuery.orEmpty()
            requests += query
            val count = query.substringAfter("latitude=").substringBefore("&").split(",").size
            val items = (0 until count).joinToString(",") { index ->
                """{"current":{"temperature_2m":${10 + index},"weather_code":3,"is_day":1},""" +
                    """"daily":{"temperature_2m_max":[20.0],"temperature_2m_min":[5.0],""" +
                    """"precipitation_probability_max":[30]}}"""
            }
            exchange.respond(200, "[$items]")
        }
        server.start()
        try {
            val source = sourceFor(server.address.port)
            val cities = (0 until 26).map { index ->
                testCity("c$index", "C$index", latitude = 41.0 + index * 0.01, longitude = 29.0)
            }
            val result = source.fetchCitySummaries(cities)
            assertEquals(2, requests.size)
            assertEquals(25, requests[0].substringAfter("latitude=").substringBefore("&").split(",").size)
            assertEquals(1, requests[1].substringAfter("latitude=").substringBefore("&").split(",").size)
            assertTrue(requests[0].contains("current=temperature_2m,weather_code,is_day"))
            assertFalse(requests[0].contains("past_days"))
            assertEquals(26, result.size)
            // İlk parça sırayla 10..34; ikinci parça tek şehir 10.
            assertEquals(10.0, result[0]!!.temperatureC!!, 0.0)
            assertEquals(34.0, result[24]!!.temperatureC!!, 0.0)
            assertEquals(10.0, result[25]!!.temperatureC!!, 0.0)
            assertEquals(30, result[25]!!.precipitationProbabilityMax)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun fetchCitySummaries_emptyListMakesNoRequest() = runBlocking {
        val source = sourceFor(port = 1)
        assertTrue(source.fetchCitySummaries(emptyList()).isEmpty())
    }
}
