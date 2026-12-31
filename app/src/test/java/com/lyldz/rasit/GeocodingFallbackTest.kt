package com.lyldz.rasit

import com.lyldz.rasit.data.geocoding.OpenMeteoGeocodingDataSource
import com.lyldz.rasit.data.model.WeatherError
import com.lyldz.rasit.data.model.WeatherException
import com.lyldz.rasit.data.weather.HttpJsonClient
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Şehir arama fallback'i: kendi sunucu (özel geocoding) → genel Open-Meteo.
 *
 * Gerçek yerel HTTP sunucusuyla 404 / bozuk yanıt / 429 / ağ hatası durumlarında sıradaki
 * uca geçildiği, tümü başarısızsa son hatanın `WeatherException` olarak fırlatıldığı,
 * boş uç listesinin net hata verdiği ve iptalin yutulmadığı doğrulanır.
 */
class GeocodingFallbackTest {

    private class Fixture : AutoCloseable {
        val server: HttpServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port: Int = server.address.port
        val customBase: String = "http://127.0.0.1:$port/custom"
        val publicBase: String = "http://127.0.0.1:$port/public"
        val customUrl: String = "$customBase/v1/search"
        val publicUrl: String = "$publicBase/v1/search"

        @Volatile
        var customResponder: (HttpExchange) -> Unit = { it.respond(404, NOT_FOUND_JSON) }

        @Volatile
        var publicResponder: (HttpExchange) -> Unit = { it.respond(200, LONDON_JSON) }

        private val hits = ConcurrentHashMap<String, AtomicInteger>()

        val customHits: Int get() = hits["custom"]?.get() ?: 0
        val publicHits: Int get() = hits["public"]?.get() ?: 0

        init {
            server.executor = Executors.newCachedThreadPool()
            server.createContext("/custom") { exchange ->
                hits.computeIfAbsent("custom") { AtomicInteger(0) }.incrementAndGet()
                customResponder(exchange)
            }
            server.createContext("/public") { exchange ->
                hits.computeIfAbsent("public") { AtomicInteger(0) }.incrementAndGet()
                publicResponder(exchange)
            }
            server.start()
        }

        fun client(): HttpJsonClient = HttpJsonClient(
            connectTimeoutMs = 2_000,
            readTimeoutMs = 3_000,
            initialUrlValidator = { true },
            redirectValidator = { _, _ -> false }
        )

        fun source(
            endpoints: List<String>,
            http: HttpJsonClient = client()
        ): OpenMeteoGeocodingDataSource =
            OpenMeteoGeocodingDataSource(endpointsProvider = { endpoints }, http = http)

        override fun close() {
            server.stop(0)
            (server.executor as? ExecutorService)?.shutdownNow()
        }
    }

    @Test
    fun custom404_fallsBackToPublicAndReturnsResults() = Fixture().use { f ->
        runBlocking {
            f.customResponder = { it.respond(404, NOT_FOUND_JSON) }
            f.publicResponder = { it.respond(200, LONDON_JSON) }
            val source = f.source(listOf(f.customUrl, f.publicUrl))

            val results = source.search("Londra", 8)

            assertEquals(1, results.size)
            assertEquals("Londra", results[0].name)
            assertEquals("geo:2643743", results[0].id)
            assertEquals(1, f.customHits)
            assertEquals(1, f.publicHits)
        }
    }

    @Test
    fun customMalformedJson_fallsBackToPublic() = Fixture().use { f ->
        runBlocking {
            f.customResponder = { it.respond(200, "bozuk-json") }
            f.publicResponder = { it.respond(200, LONDON_JSON) }
            val results = f.source(listOf(f.customUrl, f.publicUrl)).search("Londra", 8)
            assertEquals("Londra", results.single().name)
            assertEquals(1, f.customHits)
            assertEquals(1, f.publicHits)
        }
    }

    @Test
    fun custom429_fallsBackToPublic() = Fixture().use { f ->
        runBlocking {
            f.customResponder = { exchange ->
                exchange.responseHeaders.add("Retry-After", "5")
                exchange.respond(429, """{"error":true,"reason":"rate limited"}""")
            }
            f.publicResponder = { it.respond(200, LONDON_JSON) }
            val results = f.source(listOf(f.customUrl, f.publicUrl)).search("Londra", 8)
            assertEquals("Londra", results.single().name)
            assertEquals(1, f.customHits)
            assertEquals(1, f.publicHits)
        }
    }

    @Test
    fun customNetworkFailure_fallsBackToPublic() = Fixture().use { f ->
        runBlocking {
            val offlineCalls = AtomicInteger(0)
            val client = HttpJsonClient(
                connectTimeoutMs = 2_000,
                readTimeoutMs = 3_000,
                initialUrlValidator = { true },
                redirectValidator = { _, _ -> false },
                openConnection = { url ->
                    if (url.host == "offline.example") {
                        offlineCalls.incrementAndGet()
                        OfflineConnection(url)
                    } else {
                        url.openConnection() as HttpURLConnection
                    }
                }
            )
            f.publicResponder = { it.respond(200, LONDON_JSON) }
            val source = f.source(
                listOf("https://offline.example/v1/search", f.publicUrl),
                http = client
            )

            val results = source.search("Londra", 8)

            assertEquals("Londra", results.single().name)
            assertEquals(1, offlineCalls.get())
            assertEquals(1, f.publicHits)
        }
    }

    @Test
    fun customTimeout_fallsBackToPublic() = Fixture().use { f ->
        runBlocking {
            val timeoutCalls = AtomicInteger(0)
            val client = HttpJsonClient(
                connectTimeoutMs = 2_000,
                readTimeoutMs = 3_000,
                initialUrlValidator = { true },
                redirectValidator = { _, _ -> false },
                openConnection = { url ->
                    if (url.host == "yavas.example") {
                        timeoutCalls.incrementAndGet()
                        TimeoutConnection(url)
                    } else {
                        url.openConnection() as HttpURLConnection
                    }
                }
            )
            f.publicResponder = { it.respond(200, LONDON_JSON) }
            val source = f.source(
                listOf("https://yavas.example/v1/search", f.publicUrl),
                http = client
            )

            val results = source.search("Londra", 8)

            assertEquals("Londra", results.single().name)
            assertEquals(1, timeoutCalls.get())
            assertEquals(1, f.publicHits)
        }
    }

    @Test
    fun allFail_throwsLastError() = Fixture().use { f ->
        runBlocking {
            f.customResponder = { it.respond(404, NOT_FOUND_JSON) }
            f.publicResponder = { it.respond(500, """{"error":true,"reason":"boom"}""") }
            val source = f.source(listOf(f.customUrl, f.publicUrl))

            try {
                source.search("Londra", 8)
                fail("Tüm uçlar başarısızken WeatherException bekleniyordu")
            } catch (e: WeatherException) {
                val error = e.error as WeatherError.Server
                assertEquals(500, error.code)
            }
            assertEquals(1, f.customHits)
            assertEquals(1, f.publicHits)
        }
    }

    @Test
    fun allFail_rateLimitOnLastEndpointMapsToServer429() = Fixture().use { f ->
        runBlocking {
            f.customResponder = { it.respond(404, NOT_FOUND_JSON) }
            f.publicResponder = { exchange ->
                exchange.responseHeaders.add("Retry-After", "3")
                exchange.respond(429, """{"error":true,"reason":"rate limited"}""")
            }
            val source = f.source(listOf(f.customUrl, f.publicUrl))

            try {
                source.search("Londra", 8)
                fail("Tüm uçlar 429 dönerken WeatherException bekleniyordu")
            } catch (e: WeatherException) {
                val error = e.error as WeatherError.Server
                assertEquals(429, error.code)
            }
            assertEquals(1, f.customHits)
            assertEquals(1, f.publicHits)
        }
    }

    @Test
    fun allFail_offlineLastErrorMapsToNetwork() = Fixture().use { f ->
        runBlocking {
            f.customResponder = { it.respond(404, NOT_FOUND_JSON) }
            val client = HttpJsonClient(
                connectTimeoutMs = 2_000,
                readTimeoutMs = 3_000,
                initialUrlValidator = { true },
                redirectValidator = { _, _ -> false },
                openConnection = { url ->
                    if (url.host == "offline.example") {
                        OfflineConnection(url)
                    } else {
                        url.openConnection() as HttpURLConnection
                    }
                }
            )
            val source = f.source(
                listOf(f.customUrl, "https://offline.example/v1/search"),
                http = client
            )

            try {
                source.search("Londra", 8)
                fail("Son uç çevrimdışıyken WeatherException bekleniyordu")
            } catch (e: WeatherException) {
                assertEquals(WeatherError.Network, e.error)
            }
            assertEquals(1, f.customHits)
        }
    }

    @Test
    fun emptyEndpointList_throwsInvalidServerWithoutNetworkCall() = Fixture().use { f ->
        runBlocking {
            val source = f.source(emptyList())
            assertTrue(source.configuredEndpoints().isEmpty())
            try {
                source.search("Londra", 8)
                fail("Boş uç listesi net hata vermeliydi")
            } catch (e: WeatherException) {
                assertEquals(WeatherError.InvalidServer, e.error)
            }
            assertEquals(0, f.customHits + f.publicHits)
        }
    }

    @Test
    fun blankAndDuplicateEndpoints_areNormalizedAndDeduped() = Fixture().use { f ->
        runBlocking {
            f.customResponder = { it.respond(200, LONDON_JSON) }
            val source = f.source(listOf("  ", "${f.customBase}/", f.customBase, f.customUrl))

            assertEquals(listOf(f.customUrl), source.configuredEndpoints())
            val results = source.search("Londra", 8)

            assertEquals("Londra", results.single().name)
            assertEquals(1, f.customHits)
            assertEquals(0, f.publicHits)
        }
    }

    @Test
    fun shortQuery_returnsEmptyWithoutAnyRequest() = Fixture().use { f ->
        runBlocking {
            val source = f.source(listOf(f.customUrl, f.publicUrl))
            assertTrue(source.search("", 8).isEmpty())
            assertTrue(source.search("a", 8).isEmpty())
            assertTrue(source.search("  a  ", 8).isEmpty())
            assertEquals(0, f.customHits + f.publicHits)
        }
    }

    @Test
    fun onlyPublicEndpoint_usesPublicOnceAndNeverCustom() = Fixture().use { f ->
        runBlocking {
            f.publicResponder = { it.respond(200, LONDON_JSON) }
            val results = f.source(listOf(f.publicUrl)).search("Londra", 8)
            assertEquals("Londra", results.single().name)
            assertEquals(0, f.customHits)
            assertEquals(1, f.publicHits)
        }
    }

    @Test
    fun customValidButEmptyResults_returnsWithoutFallback() = Fixture().use { f ->
        runBlocking {
            f.customResponder = { it.respond(200, "{}") }
            val results = f.source(listOf(f.customUrl, f.publicUrl)).search("Londra", 8)
            assertTrue(results.isEmpty())
            assertEquals(1, f.customHits)
            assertEquals(0, f.publicHits)
        }
    }

    @Test
    fun cancellation_isNotSwallowedAndDoesNotFallBack() = Fixture().use { f ->
        runBlocking {
            val started = CountDownLatch(1)
            val release = CountDownLatch(1)
            val slow = object : HttpURLConnection(URL("https://yavas.example/v1/search")) {
                override fun connect() = Unit
                override fun disconnect() = Unit
                override fun usingProxy(): Boolean = false
                override fun getResponseCode(): Int {
                    started.countDown()
                    release.await(5, TimeUnit.SECONDS)
                    throw IOException("iptal edildi")
                }
            }
            val client = HttpJsonClient(
                connectTimeoutMs = 2_000,
                readTimeoutMs = 3_000,
                initialUrlValidator = { true },
                redirectValidator = { _, _ -> false },
                openConnection = { url ->
                    if (url.host == "yavas.example") {
                        slow
                    } else {
                        url.openConnection() as HttpURLConnection
                    }
                }
            )
            val source = f.source(listOf("https://yavas.example/v1/search", f.publicUrl), http = client)
            val job = launch(Dispatchers.Default) { runCatching { source.search("Londra", 8) } }
            assertTrue(started.await(5, TimeUnit.SECONDS))
            delay(100)
            job.cancel()
            release.countDown()
            withTimeout(3_000) { job.join() }
            assertTrue(job.isCancelled)
            delay(100)
            assertEquals(0, f.publicHits)
        }
    }

    private class OfflineConnection(url: URL) : HttpURLConnection(url) {
        override fun connect() {
            throw UnknownHostException("offline")
        }

        override fun disconnect() = Unit
        override fun usingProxy(): Boolean = false
        override fun getResponseCode(): Int {
            throw UnknownHostException("offline")
        }
    }

    private class TimeoutConnection(url: URL) : HttpURLConnection(url) {
        override fun connect() {
            throw SocketTimeoutException("zaman aşımı")
        }

        override fun disconnect() = Unit
        override fun usingProxy(): Boolean = false
        override fun getResponseCode(): Int {
            throw SocketTimeoutException("zaman aşımı")
        }
    }

    private companion object {
        const val NOT_FOUND_JSON = """{"error":true,"reason":"Not Found"}"""
        const val LONDON_JSON =
            """{"results":[{"id":2643743,"name":"Londra","latitude":51.50853,"longitude":-0.12574,"country":"Birleşik Krallık","admin1":"England"}]}"""
    }
}

private fun HttpExchange.respond(code: Int, body: String) {
    val bytes = body.toByteArray(Charsets.UTF_8)
    responseHeaders.add("Content-Type", "application/json")
    sendResponseHeaders(code, bytes.size.toLong())
    responseBody.use { it.write(bytes) }
}
