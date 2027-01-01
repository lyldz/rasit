package com.lyldz.rasit

import com.lyldz.rasit.data.model.ForecastModel
import com.lyldz.rasit.data.model.SavedCity
import com.lyldz.rasit.data.model.Settings
import com.lyldz.rasit.data.model.WeatherError
import com.lyldz.rasit.data.model.WeatherException
import com.lyldz.rasit.data.weather.HttpJsonClient
import com.lyldz.rasit.data.weather.HttpRateLimitException
import com.lyldz.rasit.data.weather.OpenMeteoWeatherDataSource
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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

class OpenMeteoWeatherDataSourceTest {

    private data class RetryAfterCase(
        val retryAfterHeader: String?,
        val expectedWaitMs: Long
    )

    private val citySummariesJson = """
        [
          {
            "current": {"temperature_2m": 10.0, "weather_code": 3, "is_day": 1},
            "daily": {
              "temperature_2m_max": [20.0],
              "temperature_2m_min": [5.0],
              "precipitation_probability_max": [30]
            }
          },
          {
            "current": {"temperature_2m": 11.0, "weather_code": 61, "is_day": 0},
            "daily": {
              "temperature_2m_max": [21.0],
              "temperature_2m_min": [6.0],
              "precipitation_probability_max": [40]
            }
          }
        ]
    """.trimIndent()

    private fun cityList(): List<SavedCity> = listOf(
        SavedCity("a", "A", "R", latitude = 41.0, longitude = 29.0),
        SavedCity("b", "B", "R", latitude = 39.9334, longitude = 32.8597)
    )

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

    private fun failingSource(
        isCustom: Boolean,
        failure: Exception
    ): Pair<OpenMeteoWeatherDataSource, CopyOnWriteArrayList<Long>> {
        val waits = CopyOnWriteArrayList<Long>()
        val client = HttpJsonClient(openConnection = { throw failure })
        val source = OpenMeteoWeatherDataSource(
            forecastBaseUrl = "https://ornek.example.com",
            airQualityBaseUrl = "https://ornek.example.com",
            model = "best_match",
            http = client,
            now = { 1L },
            isCustomServer = isCustom,
            retryWaiter = { waits += it }
        )
        return source to waits
    }

    @Test
    fun buildCitySummariesUrl_containsModelParamForDefaultEcmwfAndIcon() {
        val cities = cityList()
        val defaultUrl = OpenMeteoWeatherDataSource(Settings()).buildCitySummariesUrl(cities)
        assertTrue(defaultUrl.contains("&models=best_match"))

        val ecmwfUrl = OpenMeteoWeatherDataSource(
            Settings(model = ForecastModel.ECMWF)
        ).buildCitySummariesUrl(cities)
        assertTrue(ecmwfUrl.contains("&models=ecmwf_ifs025"))

        val iconUrl = OpenMeteoWeatherDataSource(
            Settings(model = ForecastModel.ICON)
        ).buildCitySummariesUrl(cities)
        assertTrue(iconUrl.contains("&models=icon_global"))
    }

    @Test
    fun customServer_fetchCitySummaries_timeoutRetriesOnceThenSucceeds() = runBlocking {
        val requests = AtomicInteger(0)
        val waits = CopyOnWriteArrayList<Long>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()
        server.createContext("/v1/forecast") { exchange ->
            if (requests.incrementAndGet() == 1) {
                // İlk istek okuma zaman aşımına uğrayacak kadar yavaş (soğuk sunucu benzetimi).
                Thread.sleep(1_500)
                runCatching { exchange.respond(200, citySummariesJson) }
            } else {
                exchange.respond(200, citySummariesJson)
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
            val result = source.fetchCitySummaries(cityList())
            awaitRequestCount(requests, expected = 2)
            assertEquals(2, requests.get())
            assertEquals(listOf(1_000L), waits)
            assertEquals(2, result.size)
            assertEquals(10.0, result[0]!!.temperatureC!!, 0.001)
        } finally {
            server.stop(0)
            (server.executor as? ExecutorService)?.shutdownNow()
        }
    }

    @Test
    fun customServer_fetchCitySummaries_retriesServer5xxOnce() = runBlocking {
        val requests = CopyOnWriteArrayList<String>()
        val waits = CopyOnWriteArrayList<Long>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1/forecast") { exchange ->
            val query = exchange.requestURI.rawQuery.orEmpty()
            requests += query
            if (requests.size == 1) {
                exchange.respond(503, """{"error":true,"reason":"warming up"}""")
            } else {
                exchange.respond(200, citySummariesJson)
            }
        }
        server.start()
        try {
            val source = sourceFor(server.address.port, isCustomServer = true, retryWaiter = { waits += it })
            val result = source.fetchCitySummaries(cityList())
            assertEquals(2, requests.size)
            assertTrue(requests[0].contains("&models=best_match"))
            assertEquals(listOf(1_000L), waits)
            assertEquals(2, result.size)
            assertEquals(10.0, result[0]!!.temperatureC!!, 0.001)
            assertEquals(11.0, result[1]!!.temperatureC!!, 0.001)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun customServer_fetchCitySummaries_429HonorsRetryAfterUpTo30SecondsAndFallsBackTo1Second() = runBlocking {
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
                    exchange.respond(200, citySummariesJson)
                }
            }
            server.start()
            try {
                val source = sourceFor(server.address.port, isCustomServer = true, retryWaiter = { waits += it })
                val result = source.fetchCitySummaries(cityList())
                assertEquals("Retry-After=${case.retryAfterHeader}", 2, requests.get())
                assertEquals("Retry-After=${case.retryAfterHeader}", listOf(case.expectedWaitMs), waits)
                assertEquals(2, result.size)
                assertEquals(10.0, result[0]!!.temperatureC!!, 0.001)
            } finally {
                server.stop(0)
            }
        }
    }

    @Test
    fun customServer_fetchCitySummaries_429TwiceThrowsRateLimitAfterSingleRetry() = runBlocking {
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
                source.fetchCitySummaries(cityList())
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
    fun publicServer_fetchCitySummaries_doesNotRetryOnTimeoutAndMapsToTimeout() = runBlocking {
        val requests = AtomicInteger(0)
        val waits = CopyOnWriteArrayList<Long>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()
        server.createContext("/v1/forecast") { exchange ->
            requests.incrementAndGet()
            Thread.sleep(1_000)
            runCatching { exchange.respond(200, citySummariesJson) }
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
                source.fetchCitySummaries(cityList())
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
    fun publicServer_fetchCitySummaries_doesNotRetryOnServer5xx() = runBlocking {
        val requests = AtomicInteger(0)
        val waits = CopyOnWriteArrayList<Long>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/v1/forecast") { exchange ->
            requests.incrementAndGet()
            exchange.respond(503, """{"error":true,"reason":"bakım"}""")
        }
        server.start()
        try {
            val source = sourceFor(server.address.port, isCustomServer = false, retryWaiter = { waits += it })
            try {
                source.fetchCitySummaries(cityList())
                fail("HTTP 503 hata olarak dönmeliydi")
            } catch (e: WeatherException) {
                val error = e.error as? WeatherError.Server
                assertNotNull(error)
                assertEquals(503, error!!.code)
            }
            assertEquals("Genel Open-Meteo'da 5xx tekrar edilmez", 1, requests.get())
            assertTrue(waits.isEmpty())
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun customServer_fetchCitySummaries_doesNotRetryOnHttp400() = runBlocking {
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
                source.fetchCitySummaries(cityList())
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
    fun fetchCitySummaries_cancellationIsPropagatedWithoutRetry() = runBlocking {
        val waits = CopyOnWriteArrayList<Long>()
        val cancellation = CancellationException("iptal")
        val client = HttpJsonClient(openConnection = { throw cancellation })
        val source = OpenMeteoWeatherDataSource(
            forecastBaseUrl = "https://ornek.example.com",
            airQualityBaseUrl = "https://ornek.example.com",
            model = "best_match",
            http = client,
            now = { 1L },
            isCustomServer = true,
            retryWaiter = { waits += it }
        )
        try {
            source.fetchCitySummaries(cityList())
            fail("İptal istisnası yutulmamalıydı")
        } catch (e: CancellationException) {
            assertEquals("iptal", e.message)
        }
        assertTrue("İptalde retry yapılmamalı", waits.isEmpty())
    }

    @Test
    fun fetchCitySummaries_mapsUnrecoverableTimeoutAndOfflineErrors() = runBlocking {
        // Zaman aşımı: CUSTOM'da bir kez tekrar eder, yine zaman aşımına uğrarsa Timeout'a eşlenir.
        val (customTimeout, customTimeoutWaits) =
            failingSource(isCustom = true, failure = SocketTimeoutException("timeout"))
        try {
            customTimeout.fetchCitySummaries(cityList())
            fail("CUSTOM zaman aşımı WeatherError.Timeout olmalıydı")
        } catch (e: WeatherException) {
            assertEquals(WeatherError.Timeout, e.error)
        }
        assertEquals(listOf(1_000L), customTimeoutWaits)

        // Zaman aşımı: genel Open-Meteo'da tekrar yok.
        val (publicTimeout, publicTimeoutWaits) =
            failingSource(isCustom = false, failure = SocketTimeoutException("timeout"))
        try {
            publicTimeout.fetchCitySummaries(cityList())
            fail("Genel zaman aşımı WeatherError.Timeout olmalıydı")
        } catch (e: WeatherException) {
            assertEquals(WeatherError.Timeout, e.error)
        }
        assertTrue(publicTimeoutWaits.isEmpty())

        // Çevrimdışı: CUSTOM -> CustomServerUnreachable, genel -> Network; ikisinde de retry yok.
        val (customOffline, customOfflineWaits) =
            failingSource(isCustom = true, failure = UnknownHostException("tailnet.example"))
        try {
            customOffline.fetchCitySummaries(cityList())
            fail("Özel sunucu çevrimdışı hatası bekleniyordu")
        } catch (e: WeatherException) {
            assertEquals(WeatherError.CustomServerUnreachable, e.error)
        }
        assertTrue(customOfflineWaits.isEmpty())

        val (publicOffline, publicOfflineWaits) =
            failingSource(isCustom = false, failure = UnknownHostException("api.open-meteo.com"))
        try {
            publicOffline.fetchCitySummaries(cityList())
            fail("Genel sunucu çevrimdışı hatası bekleniyordu")
        } catch (e: WeatherException) {
            assertEquals(WeatherError.Network, e.error)
        }
        assertTrue(publicOfflineWaits.isEmpty())
    }
}
