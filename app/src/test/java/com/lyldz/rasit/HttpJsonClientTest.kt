package com.lyldz.rasit

import com.lyldz.rasit.data.model.WeatherError
import com.lyldz.rasit.data.model.WeatherException
import com.lyldz.rasit.data.weather.HttpOfflineException
import com.lyldz.rasit.data.weather.HttpRateLimitException
import com.lyldz.rasit.data.weather.HttpJsonClient
import com.lyldz.rasit.data.weather.HttpTimeoutException
import com.lyldz.rasit.data.weather.HttpTlsException
import com.lyldz.rasit.data.weather.RetryAfter
import com.lyldz.rasit.data.weather.RetryAfterParser
import com.lyldz.rasit.util.HttpCancellation
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.net.URL
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLHandshakeException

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

    @Test
    fun retryAfterParser_handlesSecondsHttpDatePastMalformedAndOverflow() {
        val now = Instant.parse("2015-10-21T07:26:00Z").toEpochMilli()

        assertEquals(RetryAfter(120L, now + 120_000L), RetryAfterParser.parse("120", now))
        assertEquals(RetryAfter(0L, now), RetryAfterParser.parse("0", now))
        assertEquals(RetryAfter(120L, now + 120_000L), RetryAfterParser.parse(" 120 ", now))

        val futureDate = Instant.parse("2015-10-21T07:28:00Z").toEpochMilli()
        assertEquals(
            RetryAfter(120L, futureDate),
            RetryAfterParser.parse("Wed, 21 Oct 2015 07:28:00 GMT", now)
        )

        val past = Instant.parse("2015-10-21T07:20:00Z").toEpochMilli()
        assertEquals(RetryAfter(0L, past), RetryAfterParser.parse("Wed, 21 Oct 2015 07:20:00 GMT", now))

        // Negatif, bozuk, boş ve Long taşması güvenle yok sayılır.
        assertEquals(null, RetryAfterParser.parse("-10", now))
        assertEquals(null, RetryAfterParser.parse("+10", now))
        assertEquals(null, RetryAfterParser.parse("12.5", now))
        assertEquals(null, RetryAfterParser.parse("not-a-date", now))
        assertEquals(null, RetryAfterParser.parse("Wed, 21 Oct 2015 07:28:00", now))
        assertEquals(null, RetryAfterParser.parse("", now))
        assertEquals(null, RetryAfterParser.parse("   ", now))
        assertEquals(null, RetryAfterParser.parse(null, now))
        assertEquals(null, RetryAfterParser.parse("9223372036854775808", now))

        // Long sınırındaki aşırı değer taşmadan doyurulur.
        val huge = RetryAfterParser.parse("9223372036854775807", now)
        assertEquals(Long.MAX_VALUE, huge?.retryAfterSeconds)
        assertEquals(Long.MAX_VALUE, huge?.retryAfterEpochMs)
    }

    @Test
    fun get_http429_exposesStructuredRetryAfterSecondsAndBody() = runBlocking {
        val now = 1_700_000_000_000L
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/limited") { exchange ->
            exchange.responseHeaders.add("Retry-After", "120")
            val bytes = "slow down".toByteArray(Charsets.UTF_8)
            exchange.sendResponseHeaders(429, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val port = server.address.port
            val client = localClient(port, nowMs = { now })
            try {
                client.get("http://127.0.0.1:$port/limited")
                fail("HTTP 429 HttpRateLimitException döndürmeliydi")
            } catch (e: HttpRateLimitException) {
                assertEquals(120L, e.retryAfterSeconds)
                assertEquals(now + 120_000L, e.retryAfterEpochMs)
                assertEquals("slow down", e.responseBody)
            }
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun get_http429_exposesHttpDateRetryAfter() = runBlocking {
        val now = Instant.parse("2015-10-21T07:26:00Z").toEpochMilli()
        val expectedEpochMs = Instant.parse("2015-10-21T07:28:00Z").toEpochMilli()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/limited") { exchange ->
            exchange.responseHeaders.add("Retry-After", "Wed, 21 Oct 2015 07:28:00 GMT")
            exchange.sendResponseHeaders(429, -1)
            exchange.close()
        }
        server.start()
        try {
            val port = server.address.port
            val client = localClient(port, nowMs = { now })
            try {
                client.get("http://127.0.0.1:$port/limited")
                fail("HTTP 429 HttpRateLimitException döndürmeliydi")
            } catch (e: HttpRateLimitException) {
                assertEquals(120L, e.retryAfterSeconds)
                assertEquals(expectedEpochMs, e.retryAfterEpochMs)
            }
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun get_http429_withoutRetryAfterStillCarriesNoWaitInfo() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/limited") { exchange ->
            exchange.sendResponseHeaders(429, -1)
            exchange.close()
        }
        server.start()
        try {
            val port = server.address.port
            val client = localClient(port)
            try {
                client.get("http://127.0.0.1:$port/limited")
                fail("HTTP 429 HttpRateLimitException döndürmeliydi")
            } catch (e: HttpRateLimitException) {
                assertEquals(null, e.retryAfterSeconds)
                assertEquals(null, e.retryAfterEpochMs)
            }
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun get_unknownHost_isDistinguishedAsOfflineException() = runBlocking {
        val client = HttpJsonClient(
            initialUrlValidator = { true },
            redirectValidator = { _, _ -> false },
            openConnection = { url -> OfflineConnection(url) }
        )
        try {
            client.get("https://offline.example/weather-maps.json")
            fail("Çevrimdışı durum HttpOfflineException döndürmeliydi")
        } catch (e: HttpOfflineException) {
            assertTrue(e.message.orEmpty().contains("bağlantı", ignoreCase = true))
        }
    }

    @Test
    fun get_socketTimeoutOnResponseCode_isDistinguishedAsTimeoutException() = runBlocking {
        val client = HttpJsonClient(
            initialUrlValidator = { true },
            redirectValidator = { _, _ -> false },
            openConnection = { url ->
                StubConnection(url, codeFailure = { throw SocketTimeoutException("okuma zaman aşımı") })
            }
        )
        try {
            client.get("https://yavas.example/v1/forecast")
            fail("SocketTimeoutException HttpTimeoutException'a dönmeliydi")
        } catch (e: HttpTimeoutException) {
            assertTrue(e.message.orEmpty().contains("zamanında"))
        }
    }

    @Test
    fun get_socketTimeoutWhileReadingBody_isDistinguishedAsTimeoutException() = runBlocking {
        val client = HttpJsonClient(
            initialUrlValidator = { true },
            redirectValidator = { _, _ -> false },
            openConnection = { url ->
                StubConnection(url, bodyFailure = { throw SocketTimeoutException("gövde zaman aşımı") })
            }
        )
        try {
            client.get("https://yavas.example/v1/forecast")
            fail("Gövde okuma zaman aşımı HttpTimeoutException'a dönmeliydi")
        } catch (e: HttpTimeoutException) {
            assertTrue(e.message.orEmpty().contains("zamanında"))
        }
    }

    @Test
    fun get_sslHandshakeFailure_isDistinguishedAsTlsException() = runBlocking {
        val client = HttpJsonClient(
            initialUrlValidator = { true },
            redirectValidator = { _, _ -> false },
            openConnection = { url ->
                StubConnection(url, codeFailure = { throw SSLHandshakeException("sertifika doğrulanamadı") })
            }
        )
        try {
            client.get("https://bozuk-tls.example/v1/forecast")
            fail("TLS hatası HttpTlsException'a dönmeliydi")
        } catch (e: HttpTlsException) {
            assertTrue(e.message.orEmpty().contains("TLS"))
        }
    }

    @Test
    fun options_setsCorsPreflightHeadersAndUsesOptionsMethod() = runBlocking {
        val conn = RecordingConnection(URL("https://ornek.tailnet.ts.net:8445/v1/forecast"))
        val client = HttpJsonClient(
            initialUrlValidator = { true },
            redirectValidator = { _, _ -> false },
            openConnection = { conn }
        )
        assertEquals("", client.options("https://ornek.tailnet.ts.net:8445/v1/forecast"))

        // Open-Meteo OPTIONS'u yalnız CORS preflight başlıklarıyla 200 döner; başlıksız 404.
        assertEquals("OPTIONS", conn.requestMethod)
        assertEquals(HttpJsonClient.OPTIONS_ORIGIN, conn.requestHeaders["Origin"])
        assertEquals(
            HttpJsonClient.OPTIONS_REQUEST_METHOD,
            conn.requestHeaders["Access-Control-Request-Method"]
        )
        assertEquals("*/*", conn.requestHeaders["Accept"])
        assertTrue(conn.requestHeaders["User-Agent"].orEmpty().startsWith("Rasit/"))
    }

    @Test
    fun options_acceptsEmptyBodyFromLocalServer() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        val methods = CopyOnWriteArrayList<String>()
        server.createContext("/v1/forecast") { exchange ->
            methods += exchange.requestMethod
            exchange.sendResponseHeaders(200, -1)
            exchange.close()
        }
        server.start()
        try {
            assertEquals("", localClient(port).options("http://127.0.0.1:$port/v1/forecast"))
            assertEquals(listOf("OPTIONS"), methods)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun options_sendsCorsHeadersOverRealJdkConnectionWhenTestJvmAllowsIt() = runBlocking {
        // JDK HttpURLConnection, Origin / Access-Control-Request-Method başlıklarını
        // varsayılan olarak sessizce düşürür (Android'de düşmez). Test JVM'inde
        // `sun.net.http.allowRestrictedHeaders=true` açıksa gerçek uçtan uca doğrulanır;
        // kapalıysa bu test atlanır (başlıklar ayrı testte fake bağlantıyla doğrulanır).
        Assume.assumeTrue(
            "Test JVM'i restricted header filtresini açmadı",
            System.getProperty("sun.net.http.allowRestrictedHeaders") == "true"
        )
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        val seen = CopyOnWriteArrayList<Triple<String, String?, String?>>()
        server.createContext("/v1/forecast") { exchange ->
            val origin = exchange.requestHeaders.getFirst("Origin")
            val requestMethod = exchange.requestHeaders.getFirst("Access-Control-Request-Method")
            if (exchange.requestMethod == "OPTIONS" && origin != null && requestMethod != null) {
                seen += Triple(exchange.requestMethod, origin, requestMethod)
                exchange.sendResponseHeaders(200, -1)
            } else {
                // Open-Meteo davranışı: CORS preflight başlıkları olmayan OPTIONS 404 döner.
                val bytes = """{"error":true,"reason":"Not Found"}""".toByteArray(Charsets.UTF_8)
                exchange.responseHeaders.add("Content-Type", "application/json")
                exchange.sendResponseHeaders(404, bytes.size.toLong())
                exchange.responseBody.use { it.write(bytes) }
            }
            exchange.close()
        }
        server.start()
        try {
            val client = localClient(port)
            assertEquals("", client.options("http://127.0.0.1:$port/v1/forecast"))
            assertEquals(
                listOf(
                    Triple("OPTIONS", HttpJsonClient.OPTIONS_ORIGIN, HttpJsonClient.OPTIONS_REQUEST_METHOD)
                ),
                seen
            )
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun options_usesOptionsMethodAndMapsNon2xxToServerError() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        val methods = CopyOnWriteArrayList<String>()
        server.createContext("/v1/forecast") { exchange ->
            methods += exchange.requestMethod
            if (exchange.requestMethod == "OPTIONS") {
                exchange.sendResponseHeaders(404, -1)
            } else {
                exchange.sendResponseHeaders(200, -1)
            }
            exchange.close()
        }
        server.start()
        try {
            val client = localClient(port)
            try {
                client.options("http://127.0.0.1:$port/v1/forecast")
                fail("OPTIONS 404 WeatherException(Server(404)) döndürmeliydi")
            } catch (e: WeatherException) {
                val serverError = e.error as WeatherError.Server
                assertEquals(404, serverError.code)
            }
            assertEquals(listOf("OPTIONS"), methods)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun options_followsTrustedRedirectAndRejectsUntrustedRedirect() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        server.createContext("/start") { exchange ->
            exchange.responseHeaders.add("Location", "/final")
            exchange.sendResponseHeaders(302, -1)
            exchange.close()
        }
        server.createContext("/final") { exchange ->
            exchange.sendResponseHeaders(200, -1)
            exchange.close()
        }
        server.start()
        try {
            val client = localClient(port)
            assertEquals("", client.options("http://127.0.0.1:$port/start"))

            val rejecting = HttpJsonClient(
                initialUrlValidator = { it.host == "127.0.0.1" && it.port == port },
                redirectValidator = { _, _ -> false }
            )
            try {
                rejecting.options("http://127.0.0.1:$port/start")
                fail("Güvenilmeyen yönlendirme reddedilmeliydi")
            } catch (e: WeatherException) {
                assertEquals(WeatherError.Network, e.error)
            }
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun cancelScope_disconnectsExactlyOnceOnCancellationOrNormalDispose() = runBlocking {
        // 1) İptal önce: handler bağlantıyı kapatır; disposeAndDisconnect ikinci kez kapatmaz.
        val cancelledJob = Job()
        val cancelScope = HttpCancellation.CancelScope(cancelledJob)
        val cancelConn = StubConnection(URL("https://ornek.tailnet.ts.net:8445/v1/forecast"))
        cancelScope.attach(cancelConn)
        cancelledJob.cancel()
        withTimeout(3_000) { while (cancelConn.disconnects.get() == 0) delay(10) }
        cancelScope.disposeAndDisconnect()
        delay(150)
        assertEquals(1, cancelConn.disconnects.get())

        // 2) Normal çıkış önce: dispose kapatır; sonraki iptal handler'ı devre dışı olduğu için ikinci kez kapatmaz.
        val normalJob = Job()
        val normalScope = HttpCancellation.CancelScope(normalJob)
        val normalConn = StubConnection(URL("https://ornek.tailnet.ts.net:8445/v1/forecast"))
        normalScope.attach(normalConn)
        normalScope.disposeAndDisconnect()
        withTimeout(3_000) { while (normalConn.disconnects.get() == 0) delay(10) }
        normalJob.cancel()
        delay(150)
        assertEquals(1, normalConn.disconnects.get())

        // 3) disposeAndDisconnect idempotent: ikinci çağrı yeni disconnect üretmez.
        normalScope.disposeAndDisconnect()
        delay(100)
        assertEquals(1, normalConn.disconnects.get())
    }

    @Test
    fun get_cancellationWhileWaitingForResponseCodeDisconnectsExactlyOnce() = runBlocking {
        val requestStarted = CountDownLatch(1)
        val release = CountDownLatch(1)
        val disconnects = AtomicInteger(0)
        val conn = object : HttpURLConnection(URL("https://yavas.example/v1/forecast")) {
            override fun connect() = Unit
            override fun disconnect() {
                disconnects.incrementAndGet()
            }

            override fun usingProxy(): Boolean = false
            override fun getResponseCode(): Int {
                requestStarted.countDown()
                release.await(5, TimeUnit.SECONDS)
                throw IOException("istek iptal edildi")
            }
        }
        val client = HttpJsonClient(
            initialUrlValidator = { true },
            redirectValidator = { _, _ -> false },
            openConnection = { conn }
        )
        val job = launch(Dispatchers.Default) {
            runCatching { client.get("https://yavas.example/v1/forecast") }
        }
        assertTrue(requestStarted.await(5, TimeUnit.SECONDS))
        delay(100)
        job.cancel()
        release.countDown()
        withTimeout(3_000) { job.join() }
        assertTrue(job.isCancelled)
        withTimeout(3_000) { while (disconnects.get() == 0) delay(10) }
        delay(200)
        assertEquals(1, disconnects.get())
    }

    @Test
    fun readBody_readerPoolIsBoundedAndRejectsOverflowFast() = runBlocking {
        val started = AtomicInteger(0)
        val release = CountDownLatch(1)
        val threadNames = ConcurrentHashMap.newKeySet<String>()
        fun blockingConnection(): HttpURLConnection =
            object : HttpURLConnection(URL("https://ornek.tailnet.ts.net:8445/v1/forecast")) {
                override fun connect() = Unit
                override fun disconnect() = Unit
                override fun usingProxy(): Boolean = false
                override fun getResponseCode(): Int = 200
                override fun getInputStream(): InputStream = object : InputStream() {
                    override fun read(): Int {
                        threadNames += Thread.currentThread().name
                        started.incrementAndGet()
                        release.await(10, TimeUnit.SECONDS)
                        return -1
                    }
                }
            }
        val maxThreads = HttpCancellation.IO_POOL_MAX_THREADS
        val overflow = 4
        val results = (1..maxThreads + overflow).map {
            async(Dispatchers.Default) {
                runCatching {
                    withTimeout(10_000) { HttpCancellation.readBodyText(blockingConnection()) }
                }
            }
        }
        try {
            withTimeout(5_000) {
                while (started.get() < maxThreads) delay(10)
            }
            // Havuz dolunca fazla görevler sıraya alınmadan hızlı hata ile reddedilir.
            withTimeout(5_000) {
                while (results.count { it.isCompleted } < overflow) delay(10)
            }
            assertEquals(maxThreads, started.get())
            assertEquals(maxThreads, threadNames.size)
            assertTrue(threadNames.all { it.startsWith("rasit-http-io") })
            val rejected = results.filter { it.isCompleted }.map { it.await() }
            assertEquals(overflow, rejected.size)
            rejected.forEach { assertTrue(it.exceptionOrNull() is IOException) }
        } finally {
            release.countDown()
        }
        val all = results.awaitAll()
        assertEquals(maxThreads, all.count { it.isSuccess })
        assertEquals(overflow, all.count { it.isFailure })
        assertEquals(maxThreads, started.get())
    }

    @Test
    fun disconnectAsync_neverBlocksCallerAndIsIndependentFromReaderPool() = runBlocking {
        val blockDisconnect = CountDownLatch(1)
        val disconnectStarted = CountDownLatch(HttpCancellation.DISCONNECT_POOL_MAX_THREADS)
        fun stalledConnection(): HttpURLConnection =
            object : HttpURLConnection(URL("https://ornek.tailnet.ts.net:8445/v1/forecast")) {
                override fun connect() = Unit
                override fun disconnect() {
                    disconnectStarted.countDown()
                    blockDisconnect.await(10, TimeUnit.SECONDS)
                }

                override fun usingProxy(): Boolean = false
            }
        val startedAt = System.nanoTime()
        repeat(HttpCancellation.DISCONNECT_POOL_MAX_THREADS) {
            HttpCancellation.disconnectAsync(stalledConnection())
        }
        val callMs = (System.nanoTime() - startedAt) / 1_000_000
        assertTrue("disconnectAsync çağıran thread'i ${callMs}ms blokladı", callMs < 1_000)
        try {
            assertTrue(disconnectStarted.await(5, TimeUnit.SECONDS))
            // Temizlik havuzu tıkalıyken okuyucu havuzu bağımsız çalışmaya devam eder.
            val fastConnection = StubConnection(
                URL("https://ornek.tailnet.ts.net:8445/v1/forecast"),
                body = "ok".toByteArray(Charsets.UTF_8)
            )
            val body = withTimeout(3_000) { HttpCancellation.readBodyText(fastConnection) }
            assertEquals("ok", body)
        } finally {
            blockDisconnect.countDown()
        }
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

    private class OfflineConnection(url: URL) : HttpURLConnection(url) {
        override fun connect() {
            throw java.net.UnknownHostException("offline")
        }

        override fun disconnect() = Unit

        override fun usingProxy(): Boolean = false

        override fun getResponseCode(): Int {
            throw java.net.UnknownHostException("offline")
        }
    }

    /**
     * Gövde/başlık davranışı testten yönetilen sahte bağlantı. [disconnects] her
     * `disconnect()` çağrısını sayar (D2 tekilleştirme testi için).
     */
    private class StubConnection(
        url: URL,
        private val code: Int = 200,
        private val codeFailure: (() -> Nothing)? = null,
        private val bodyFailure: (() -> Nothing)? = null,
        private val body: ByteArray = ByteArray(0)
    ) : HttpURLConnection(url) {
        val disconnects = AtomicInteger(0)

        override fun connect() = Unit

        override fun disconnect() {
            disconnects.incrementAndGet()
        }

        override fun usingProxy(): Boolean = false

        override fun getResponseCode(): Int {
            codeFailure?.invoke()
            return code
        }

        override fun getInputStream(): InputStream {
            bodyFailure?.invoke()
            return ByteArrayInputStream(body)
        }

        override fun getErrorStream(): InputStream? = null

        override fun getHeaderField(name: String?): String? = null
    }

    /**
     * İstek metodu ve `setRequestProperty` ile verilen başlıkları kaydeden sahte bağlantı.
     * JDK'nın restricted-header filtresi test JVM'inde kapalı olsa bile gönderilmek istenen
     * başlıkları doğrulamayı sağlar (OPTIONS CORS preflight başlıkları).
     */
    private class RecordingConnection(
        url: URL,
        private val code: Int = 200,
        private val body: ByteArray = ByteArray(0)
    ) : HttpURLConnection(url) {
        val requestHeaders = LinkedHashMap<String, String>()

        override fun setRequestProperty(key: String?, value: String?) {
            if (key != null) requestHeaders[key] = value.orEmpty()
            super.setRequestProperty(key, value)
        }

        override fun connect() = Unit
        override fun disconnect() = Unit
        override fun usingProxy(): Boolean = false
        override fun getResponseCode(): Int = code
        override fun getInputStream(): InputStream = ByteArrayInputStream(body)
        override fun getErrorStream(): InputStream? = null
        override fun getHeaderField(name: String?): String? = null
    }
}
