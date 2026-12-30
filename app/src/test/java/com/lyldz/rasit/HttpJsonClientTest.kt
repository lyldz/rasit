package com.lyldz.rasit

import com.lyldz.rasit.data.model.WeatherError
import com.lyldz.rasit.data.model.WeatherException
import com.lyldz.rasit.data.weather.HttpJsonClient
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException
import java.net.InetSocketAddress
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class HttpJsonClientTest {

    @Test
    fun defaultPolicies_requireHttpsAndTrustedRedirectHosts() {
        val openMeteo = URL("https://api.open-meteo.com/v1/forecast?latitude=41")
        val custom = URL("https://weather.example.com:8445/v1/forecast")
        val rainViewer = URL("https://api.rainviewer.com/public/weather-maps.json")
        assertTrue(HttpJsonClient.isAllowedInitialUrl(openMeteo))
        assertTrue(HttpJsonClient.isAllowedInitialUrl(custom))
        assertTrue(HttpJsonClient.isAllowedInitialUrl(rainViewer))
        assertFalse(HttpJsonClient.isAllowedInitialUrl(URL("http://api.open-meteo.com/v1/forecast")))
        assertFalse(HttpJsonClient.isAllowedInitialUrl(URL("https://user:pass@api.open-meteo.com/v1/forecast")))

        assertTrue(
            HttpJsonClient.isAllowedRedirectUrl(
                openMeteo,
                URL("https://air-quality-api.open-meteo.com/v1/air-quality")
            )
        )
        assertTrue(
            HttpJsonClient.isAllowedRedirectUrl(
                custom,
                URL("https://weather.example.com:8445/v1/forecast")
            )
        )
        assertFalse(
            HttpJsonClient.isAllowedRedirectUrl(
                custom,
                URL("https://other.example.com/v1/forecast")
            )
        )
        assertFalse(
            HttpJsonClient.isAllowedRedirectUrl(
                openMeteo,
                URL("http://api.open-meteo.com/v1/forecast")
            )
        )
        assertFalse(
            HttpJsonClient.isAllowedRedirectUrl(
                openMeteo,
                URL("https://api.open-meteo.com:8443/v1/forecast")
            )
        )
        assertFalse(
            HttpJsonClient.isAllowedRedirectUrl(
                openMeteo,
                URL("https://user@api.open-meteo.com/v1/forecast")
            )
        )
    }

    @Test
    fun get_followsRelativeAndAbsoluteRedirectsAndReturnsBody() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        server.createContext("/start") { exchange ->
            exchange.responseHeaders.add("Location", "/middle")
            exchange.sendResponseHeaders(302, -1)
            exchange.close()
        }
        server.createContext("/middle") { exchange ->
            exchange.responseHeaders.add("Location", "http://127.0.0.1:$port/final")
            exchange.sendResponseHeaders(301, -1)
            exchange.close()
        }
        server.createContext("/final") { exchange ->
            val bytes = """{"ok":true}""".toByteArray(Charsets.UTF_8)
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val client = HttpJsonClient(
                initialUrlValidator = { it.host == "127.0.0.1" && it.port == port },
                redirectValidator = { _, target ->
                    target.protocol == "http" && target.host == "127.0.0.1" && target.port == port
                }
            )
            assertEquals("""{"ok":true}""", client.get("http://127.0.0.1:$port/start"))
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun get_rejectsUntrustedRedirectAndTooManyRedirects() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        server.createContext("/bad") { exchange ->
            exchange.responseHeaders.add("Location", "http://127.0.0.1:$port/final")
            exchange.sendResponseHeaders(302, -1)
            exchange.close()
        }
        server.createContext("/loop") { exchange ->
            exchange.responseHeaders.add("Location", "/loop")
            exchange.sendResponseHeaders(302, -1)
            exchange.close()
        }
        server.start()
        try {
            val rejecting = HttpJsonClient(
                initialUrlValidator = { it.host == "127.0.0.1" && it.port == port },
                redirectValidator = { _, _ -> false }
            )
            try {
                rejecting.get("http://127.0.0.1:$port/bad")
                fail("Güvenilmeyen yönlendirme reddedilmeliydi")
            } catch (e: WeatherException) {
                assertEquals(WeatherError.Network, e.error)
            }

            val looping = HttpJsonClient(
                maxRedirects = 2,
                initialUrlValidator = { it.host == "127.0.0.1" && it.port == port },
                redirectValidator = { _, target ->
                    target.protocol == "http" && target.host == "127.0.0.1" && target.port == port
                }
            )
            try {
                looping.get("http://127.0.0.1:$port/loop")
                fail("Çok fazla yönlendirme reddedilmeliydi")
            } catch (e: WeatherException) {
                assertEquals(WeatherError.Network, e.error)
            }
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun get_rejectsInsecureInitialUrlByDefault() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.start()
        try {
            val url = "http://127.0.0.1:${server.address.port}/anything"
            try {
                HttpJsonClient().get(url)
                fail("HTTP başlangıç adresi reddedilmeliydi")
            } catch (e: WeatherException) {
                assertEquals(WeatherError.InvalidServer, e.error)
            }
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun get_enforcesResponseSizeLimitForDeclaredAndStreamedResponses() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        val big = ByteArray(64) { 'a'.code.toByte() }
        server.createContext("/declared") { exchange ->
            exchange.sendResponseHeaders(200, big.size.toLong())
            exchange.responseBody.use { it.write(big) }
        }
        server.createContext("/streamed") { exchange ->
            exchange.sendResponseHeaders(200, 0)
            try {
                exchange.responseBody.use { it.write(big) }
            } catch (_: IOException) {
                // İstemci sınırı aşınca bağlantıyı kapatabilir.
            }
        }
        server.createContext("/small") { exchange ->
            val bytes = "small".toByteArray(Charsets.UTF_8)
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            fun client() = HttpJsonClient(
                maxResponseBytes = 16,
                initialUrlValidator = { it.host == "127.0.0.1" && it.port == port },
                redirectValidator = { _, target ->
                    target.protocol == "http" && target.host == "127.0.0.1" && target.port == port
                }
            )
            for (path in listOf("/declared", "/streamed")) {
                try {
                    client().get("http://127.0.0.1:$port$path")
                    fail("$path boyut sınırını aşmalıydı")
                } catch (e: WeatherException) {
                    assertEquals(WeatherError.Parse, e.error)
                }
            }
            assertEquals("small", client().get("http://127.0.0.1:$port/small"))
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun get_cancellationDisconnectsStreamingResponseAndRethrows() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()
        val requestSeen = CompletableDeferred<Unit>()
        server.createContext("/slow") { exchange ->
            requestSeen.complete(Unit)
            exchange.sendResponseHeaders(200, 0)
            try {
                exchange.responseBody.use { out ->
                    val chunk = ByteArray(1024)
                    while (true) {
                        out.write(chunk)
                        out.flush()
                        Thread.sleep(10)
                    }
                }
            } catch (_: IOException) {
                // İstemci iptal edince bağlantı kapanır.
            }
        }
        server.start()
        try {
            val port = server.address.port
            val client = HttpJsonClient(
                readTimeoutMs = 2_000,
                maxResponseBytes = 10_000_000,
                initialUrlValidator = { it.host == "127.0.0.1" && it.port == port },
                redirectValidator = { _, target ->
                    target.protocol == "http" && target.host == "127.0.0.1" && target.port == port
                }
            )
            val job = launch(Dispatchers.Default) {
                client.get("http://127.0.0.1:$port/slow")
            }
            withTimeout(5_000) { requestSeen.await() }
            delay(100)
            job.cancelAndJoin()
            assertTrue(job.isCancelled)
        } finally {
            server.stop(0)
            (server.executor as? ExecutorService)?.shutdownNow()
        }
    }

    @Test
    fun get_cancellationWhileWaitingForResponseCodeDisconnectsConnection() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()
        val requestSeen = CountDownLatch(1)
        val release = CountDownLatch(1)
        server.createContext("/hang") { exchange ->
            requestSeen.countDown()
            try {
                release.await(15, TimeUnit.SECONDS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
            exchange.close()
        }
        server.start()
        try {
            val port = server.address.port
            val client = HttpJsonClient(
                connectTimeoutMs = 5_000,
                readTimeoutMs = 20_000,
                initialUrlValidator = { it.host == "127.0.0.1" && it.port == port },
                redirectValidator = { _, target ->
                    target.protocol == "http" && target.host == "127.0.0.1" && target.port == port
                }
            )
            val job = launch(Dispatchers.Default) {
                runCatching { client.get("http://127.0.0.1:$port/hang") }
            }
            assertTrue(requestSeen.await(5, TimeUnit.SECONDS))
            withTimeout(3_000) { job.cancelAndJoin() }
            assertTrue(job.isCancelled)
        } finally {
            release.countDown()
            server.stop(0)
            (server.executor as? ExecutorService)?.shutdownNow()
        }
    }

    @Test
    fun get_cancellationWhileBodyStalledReturnsPromptlyAndCleansUp() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()
        val requestSeen = CountDownLatch(1)
        val bodyStarted = CountDownLatch(1)
        val release = CountDownLatch(1)
        server.createContext("/stall") { exchange ->
            requestSeen.countDown()
            try {
                exchange.sendResponseHeaders(200, 1000)
                exchange.responseBody.use { out ->
                    out.write(42)
                    out.flush()
                    bodyStarted.countDown()
                    release.await(10, TimeUnit.SECONDS)
                }
            } catch (_: IOException) {
                // İstemci bağlantıyı kesince gövde yazımı sonlanır.
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
        server.start()
        try {
            val port = server.address.port
            val client = HttpJsonClient(
                readTimeoutMs = 5_000,
                initialUrlValidator = { it.host == "127.0.0.1" && it.port == port },
                redirectValidator = { _, target ->
                    target.protocol == "http" && target.host == "127.0.0.1" && target.port == port
                }
            )
            val job = launch(Dispatchers.Default) {
                runCatching { client.get("http://127.0.0.1:$port/stall") }
            }
            assertTrue(requestSeen.await(5, TimeUnit.SECONDS))
            assertTrue(bodyStarted.await(5, TimeUnit.SECONDS))
            delay(150)
            val start = System.nanoTime()
            job.cancel()
            val cancelMs = (System.nanoTime() - start) / 1_000_000
            assertTrue("cancel() çağıran thread'i ${cancelMs}ms blokladı", cancelMs < 1_000)
            withTimeout(3_000) { job.join() }
            assertTrue(job.isCancelled)
        } finally {
            release.countDown()
            server.stop(0)
            (server.executor as? ExecutorService)?.shutdownNow()
        }
    }
}
