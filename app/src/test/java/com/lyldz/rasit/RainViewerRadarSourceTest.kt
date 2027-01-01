package com.lyldz.rasit

import com.lyldz.rasit.data.weather.HttpJsonClient
import com.lyldz.rasit.radar.RadarError
import com.lyldz.rasit.radar.RadarException
import com.lyldz.rasit.radar.RainViewerRadarSource
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.URL
import java.net.UnknownHostException
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger

class RainViewerRadarSourceTest {

    private val generated = 1_800_000_000L

    private fun manifest(past: List<Long> = listOf(generated - 600, generated - 300), nowcast: List<Long> = emptyList()): String {
        fun frames(times: List<Long>) = times.joinToString(",") {
            """{"time":$it,"path":"/v2/radar/t$it"}"""
        }
        return """
            {
              "version": "2.0",
              "generated": $generated,
              "host": "https://tilecache.rainviewer.com",
              "radar": {
                "past": [${frames(past)}],
                "nowcast": [${frames(nowcast)}]
              }
            }
        """.trimIndent()
    }

    private fun HttpExchange.respond(
        code: Int,
        body: String = "",
        headers: Map<String, String> = emptyMap()
    ) {
        headers.forEach { (name, value) -> responseHeaders.add(name, value) }
        val bytes = body.toByteArray(Charsets.UTF_8)
        if (bytes.isEmpty()) {
            sendResponseHeaders(code, -1)
        } else {
            sendResponseHeaders(code, bytes.size.toLong())
            responseBody.use { it.write(bytes) }
        }
        close()
    }

    private fun localClient(
        port: Int,
        nowMs: () -> Long = System::currentTimeMillis
    ) = HttpJsonClient(
        initialUrlValidator = { it.host == "127.0.0.1" && it.port == port },
        redirectValidator = { _, target ->
            target.protocol == "http" && target.host == "127.0.0.1" && target.port == port
        },
        nowMs = nowMs
    )

    private fun sourceFor(
        port: Int,
        sleeps: MutableList<Long>,
        nowMs: () -> Long = System::currentTimeMillis,
        maxAttempts: Int = RainViewerRadarSource.DEFAULT_MAX_ATTEMPTS,
        initialBackoffMs: Long = RainViewerRadarSource.DEFAULT_INITIAL_BACKOFF_MS,
        maxBackoffMs: Long = RainViewerRadarSource.DEFAULT_MAX_BACKOFF_MS,
        maxInlineRetryAfterSeconds: Long = RainViewerRadarSource.DEFAULT_MAX_INLINE_RETRY_AFTER_SECONDS
    ) = RainViewerRadarSource(
        endpoint = "http://127.0.0.1:$port/manifest",
        http = localClient(port, nowMs),
        maxAttempts = maxAttempts,
        initialBackoffMs = initialBackoffMs,
        maxBackoffMs = maxBackoffMs,
        maxInlineRetryAfterSeconds = maxInlineRetryAfterSeconds,
        sleep = { sleeps += it }
    )

    @Test
    fun fetchFrames_usesOnlyPastFramesAndKeepsMaxZoomAndUniversalBlueContract() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/manifest") { exchange ->
            exchange.respond(
                code = 200,
                body = manifest(
                    past = listOf(generated - 600, generated - 300),
                    nowcast = listOf(generated + 300, generated + 600)
                )
            )
        }
        server.start()
        try {
            val sleeps = mutableListOf<Long>()
            val source = sourceFor(server.address.port, sleeps)
            val frames = source.fetchFrames()

            assertEquals(listOf(generated - 600, generated - 300), frames.map { it.timeSeconds })
            assertTrue(frames.all { it.maxZoom == 7 })
            assertTrue(frames.all { it.color == 2 })
            assertTrue(frames.all { it.size == 512 })
            assertEquals(7, source.maxZoom)
            assertEquals(7, RainViewerRadarSource.MAX_ZOOM)
            assertEquals(2, RainViewerRadarSource.UNIVERSAL_BLUE)
            assertEquals(512, RainViewerRadarSource.DEFAULT_TILE_SIZE)
            assertEquals(
                "https://tiles.openfreemap.org/styles/liberty",
                RainViewerRadarSource.PUBLIC_STYLE_URL
            )
            assertEquals(
                "https://tiles.openfreemap.org/styles/fiord",
                RainViewerRadarSource.DARK_STYLE_URL
            )
            assertTrue(sleeps.isEmpty())
            assertEquals(
                "https://tilecache.rainviewer.com/v2/radar/t${generated - 300}/512/{z}/{x}/{y}/2/1_1.png",
                source.tileUrlTemplate(frames.last())
            )
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun fetchFrames_longRetryAfterReturnsCooldownInfoWithoutBlockingOrRetrying() = runBlocking {
        val now = 1_700_000_000_000L
        val requests = AtomicInteger(0)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/manifest") { exchange ->
            requests.incrementAndGet()
            exchange.respond(
                code = 429,
                body = """{"error":"rate limited"}""",
                headers = mapOf("Retry-After" to "120")
            )
        }
        server.start()
        try {
            val sleeps = mutableListOf<Long>()
            val source = sourceFor(server.address.port, sleeps, nowMs = { now })
            val startedAt = System.nanoTime()
            try {
                source.fetchFrames()
                fail("Uzun Retry-After hemen hata döndürmeliydi")
            } catch (e: RadarException) {
                assertTrue(e.error is RadarError.RateLimited)
                val error = e.error as RadarError.RateLimited
                assertEquals(120L, error.retryAfterSeconds)
                assertEquals(now + 120_000L, error.retryAfterEpochMs)
                assertEquals(now + 120_000L, error.cooldownUntilEpochMs)
                assertTrue(error.hasRetryAfter)
            }
            val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000
            assertTrue("Uzun Retry-After ${elapsedMs}ms blokladı", elapsedMs < 3_000)
            assertEquals(1, requests.get())
            assertTrue(sleeps.isEmpty())
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun fetchFrames_httpDateRetryAfterCarriesAbsoluteEpochInfo() = runBlocking {
        val now = Instant.parse("2015-10-21T07:26:00Z").toEpochMilli()
        val expectedEpochMs = Instant.parse("2015-10-21T07:28:00Z").toEpochMilli()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/manifest") { exchange ->
            exchange.respond(
                code = 429,
                headers = mapOf("Retry-After" to "Wed, 21 Oct 2015 07:28:00 GMT")
            )
        }
        server.start()
        try {
            val sleeps = mutableListOf<Long>()
            val source = sourceFor(server.address.port, sleeps, nowMs = { now })
            try {
                source.fetchFrames()
                fail("HTTP-date Retry-After cooldown bilgisiyle dönmeliydi")
            } catch (e: RadarException) {
                val error = e.error as RadarError.RateLimited
                assertEquals(120L, error.retryAfterSeconds)
                assertEquals(expectedEpochMs, error.retryAfterEpochMs)
            }
            assertTrue(sleeps.isEmpty())
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun fetchFrames_shortRetryAfterIsRetriedWithinBoundedAttempts() = runBlocking {
        val requests = AtomicInteger(0)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/manifest") { exchange ->
            if (requests.incrementAndGet() == 1) {
                exchange.respond(
                    code = 429,
                    headers = mapOf("Retry-After" to "1")
                )
            } else {
                exchange.respond(code = 200, body = manifest())
            }
        }
        server.start()
        try {
            val sleeps = mutableListOf<Long>()
            val source = sourceFor(server.address.port, sleeps, maxAttempts = 3, maxInlineRetryAfterSeconds = 2)
            val frames = source.fetchFrames()
            assertEquals(2, frames.size)
            assertEquals(2, requests.get())
            assertEquals(listOf(1_000L), sleeps)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun fetchFrames_repeated429StopsAtBoundedAttemptsAndReportsCooldown() = runBlocking {
        val requests = AtomicInteger(0)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/manifest") { exchange ->
            requests.incrementAndGet()
            exchange.respond(code = 429, headers = mapOf("Retry-After" to "1"))
        }
        server.start()
        try {
            val sleeps = mutableListOf<Long>()
            val source = sourceFor(server.address.port, sleeps, maxAttempts = 3, maxInlineRetryAfterSeconds = 2)
            try {
                source.fetchFrames()
                fail("Sınırlı deneme sonunda hata döndürmeliydi")
            } catch (e: RadarException) {
                assertEquals(1L, (e.error as RadarError.RateLimited).retryAfterSeconds)
            }
            assertEquals(3, requests.get())
            assertEquals(listOf(1_000L, 1_000L), sleeps)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun fetchFrames_transientServerErrorUsesBoundedExponentialBackoff() = runBlocking {
        val requests = AtomicInteger(0)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/manifest") { exchange ->
            if (requests.incrementAndGet() <= 2) {
                exchange.respond(code = 503, body = """{"error":"busy"}""")
            } else {
                exchange.respond(code = 200, body = manifest())
            }
        }
        server.start()
        try {
            val sleeps = mutableListOf<Long>()
            val source = sourceFor(
                server.address.port,
                sleeps,
                maxAttempts = 3,
                initialBackoffMs = 100,
                maxBackoffMs = 250
            )
            val frames = source.fetchFrames()
            assertEquals(2, frames.size)
            assertEquals(3, requests.get())
            assertEquals(listOf(100L, 200L), sleeps)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun fetchFrames_exhaustedServerErrorIsReportedAsServerNotEmpty() = runBlocking {
        val requests = AtomicInteger(0)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/manifest") { exchange ->
            requests.incrementAndGet()
            exchange.respond(code = 503, body = """{"error":"busy"}""")
        }
        server.start()
        try {
            val sleeps = mutableListOf<Long>()
            val source = sourceFor(
                server.address.port,
                sleeps,
                maxAttempts = 3,
                initialBackoffMs = 100,
                maxBackoffMs = 250
            )
            try {
                source.fetchFrames()
                fail("HTTP 503 hata döndürmeliydi")
            } catch (e: RadarException) {
                val error = e.error as RadarError.Server
                assertEquals(503, error.statusCode)
            }
            assertEquals(3, requests.get())
            assertEquals(listOf(100L, 200L), sleeps)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun fetchFrames_emptyPastIsReportedAsParseErrorInsteadOfEmptySchedule() = runBlocking {
        val requests = AtomicInteger(0)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/manifest") { exchange ->
            requests.incrementAndGet()
            exchange.respond(code = 200, body = manifest(past = emptyList()))
        }
        server.start()
        try {
            val sleeps = mutableListOf<Long>()
            val source = sourceFor(server.address.port, sleeps)
            try {
                source.fetchFrames()
                fail("Boş past listesi hata olmalıydı")
            } catch (e: RadarException) {
                assertSame(RadarError.Parse, e.error)
            }
            assertEquals(1, requests.get())
            assertTrue(sleeps.isEmpty())
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun fetchFrames_offlineIsDistinguishedAndRetriedBoundedly() = runBlocking {
        val attempts = AtomicInteger(0)
        val client = HttpJsonClient(
            initialUrlValidator = { it.host == "offline.example" },
            redirectValidator = { _, _ -> false },
            openConnection = { url ->
                attempts.incrementAndGet()
                OfflineConnection(url)
            }
        )
        val sleeps = mutableListOf<Long>()
        val source = RainViewerRadarSource(
            endpoint = "https://offline.example/public/weather-maps.json",
            http = client,
            maxAttempts = 3,
            initialBackoffMs = 100,
            maxBackoffMs = 250,
            sleep = { sleeps += it }
        )
        try {
            source.fetchFrames()
            fail("Çevrimdışı durum RadarError.Offline döndürmeliydi")
        } catch (e: RadarException) {
            assertSame(RadarError.Offline, e.error)
        }
        assertEquals(3, attempts.get())
        assertEquals(listOf(100L, 200L), sleeps)
    }

    @Test
    fun fetchFrames_cancellationDuringRetryWaitPropagatesCancellationException() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/manifest") { exchange ->
            exchange.respond(code = 503, body = """{"error":"busy"}""")
        }
        server.start()
        val sleepStarted = CompletableDeferred<Unit>()
        val caught = CompletableDeferred<Throwable?>()
        val source = RainViewerRadarSource(
            endpoint = "http://127.0.0.1:${server.address.port}/manifest",
            http = localClient(server.address.port),
            maxAttempts = 3,
            initialBackoffMs = 1_000,
            sleep = {
                sleepStarted.complete(Unit)
                delay(30_000)
            }
        )
        val job = launch(Dispatchers.Default) {
            try {
                source.fetchFrames()
                caught.complete(null)
            } catch (e: CancellationException) {
                caught.complete(e)
                throw e
            } catch (t: Throwable) {
                caught.complete(t)
            }
        }
        try {
            withTimeout(5_000) { sleepStarted.await() }
            job.cancelAndJoin()
            assertTrue(job.isCancelled)
            assertTrue(caught.await() is CancellationException)
        } finally {
            server.stop(0)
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
}
