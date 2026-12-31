package com.lyldz.rasit

import com.lyldz.rasit.data.weather.DefaultServerProbe
import com.lyldz.rasit.data.weather.HttpJsonClient
import com.lyldz.rasit.data.weather.ServerProbeMessages
import com.lyldz.rasit.data.weather.ServerProbeResult
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLHandshakeException

class ServerProbeTest {

    private fun localHttpClient(port: Int): HttpJsonClient = HttpJsonClient(
        connectTimeoutMs = 2_000,
        readTimeoutMs = 3_000,
        initialUrlValidator = { it.host == "127.0.0.1" && it.port == port },
        redirectValidator = { _, _ -> false }
    )

    private fun fakeHttpClient(connection: HttpURLConnection): HttpJsonClient = HttpJsonClient(
        initialUrlValidator = { true },
        redirectValidator = { _, _ -> false },
        openConnection = { connection }
    )

    private fun probeWith(
        client: HttpJsonClient,
        nowMs: () -> Long = { 0L },
        validateUrl: (String) -> String? = { null }
    ): DefaultServerProbe = DefaultServerProbe(http = client, nowMs = nowMs, validateUrl = validateUrl)

    @Test
    fun reachableMessage_formatsLatency() {
        assertEquals("Erişilebilir", ServerProbeMessages.reachable(null))
        assertEquals("Erişilebilir · 165 ms", ServerProbeMessages.reachable(165L))
        assertEquals("Sunucu HTTP 404 döndürdü.", ServerProbeMessages.httpStatus(404))
    }

    @Test
    fun probe_successMeasuresLatencyAndSendsCorsPreflightOptions() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        val requests = CopyOnWriteArrayList<Triple<String, String?, String?>>()
        server.createContext("/v1/forecast") { exchange ->
            val origin = exchange.requestHeaders.getFirst("Origin")
            val requestMethod = exchange.requestHeaders.getFirst("Access-Control-Request-Method")
            if (exchange.requestMethod == "OPTIONS" && origin != null && requestMethod != null) {
                requests += Triple(exchange.requestMethod, origin, requestMethod)
                exchange.sendResponseHeaders(200, -1)
            } else {
                // Open-Meteo: CORS preflight başlıkları olmayan OPTIONS 404 döner.
                exchange.sendResponseHeaders(404, -1)
            }
            exchange.close()
        }
        server.start()
        try {
            val times = ArrayDeque(listOf(1_000L, 1_165L))
            val probe = DefaultServerProbe(
                http = localHttpClient(port),
                nowMs = { times.removeFirst() },
                validateUrl = { null }
            )
            val result = probe.probe("http://127.0.0.1:$port/")
            assertEquals(ServerProbeResult(true, 165L, "Erişilebilir · 165 ms"), result)
            assertTrue(result.ok)
            assertEquals(
                listOf(
                    Triple("OPTIONS", HttpJsonClient.OPTIONS_ORIGIN, HttpJsonClient.OPTIONS_REQUEST_METHOD)
                ),
                requests
            )
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun probe_non2xxResponses_reportHttpCode() = runBlocking {
        for (code in listOf(404, 500, 503)) {
            val probe = probeWith(fakeHttpClient(StatusConnection(code = code)))
            val result = probe.probe("https://ornek.tailnet.ts.net:8445")
            assertFalse(result.ok)
            assertNull(result.latencyMs)
            assertEquals("Sunucu HTTP $code döndürdü.", result.message)
        }
    }

    @Test
    fun probe_rateLimit_reportsHttp429() = runBlocking {
        val probe = probeWith(fakeHttpClient(StatusConnection(code = 429)))
        val result = probe.probe("https://ornek.tailnet.ts.net:8445")
        assertEquals(ServerProbeResult(false, null, "Sunucu HTTP 429 döndürdü."), result)
    }

    @Test
    fun probe_dnsFailure_suggestsTailscale() = runBlocking {
        val probe = probeWith(
            fakeHttpClient(StatusConnection(code = 0, failure = { throw UnknownHostException("çözümlenemedi") }))
        )
        val result = probe.probe("https://ornek.tailnet.ts.net:8445")
        assertEquals(ServerProbeResult(false, null, "Adres çözümlenemedi. Tailscale bağlı mı?"), result)
    }

    @Test
    fun probe_timeout_mentionsColdStartAndRetry() = runBlocking {
        val probe = probeWith(
            fakeHttpClient(StatusConnection(code = 0, failure = { throw SocketTimeoutException("zaman aşımı") }))
        )
        val result = probe.probe("https://ornek.tailnet.ts.net:8445")
        assertEquals(ServerProbeResult(false, null, ServerProbeMessages.TIMEOUT), result)
        assertTrue(result.message.contains("soğuk başlatma"))
        assertTrue(result.message.contains("1–2 dk"))
        assertTrue(result.message.contains("tekrar deneyin"))
    }

    @Test
    fun probe_tlsFailure_reportsTls() = runBlocking {
        val probe = probeWith(
            fakeHttpClient(StatusConnection(code = 0, failure = { throw SSLHandshakeException("handshake") }))
        )
        val result = probe.probe("https://ornek.tailnet.ts.net:8445")
        assertEquals(ServerProbeResult(false, null, "Güvenli bağlantı (TLS) kurulamadı."), result)
    }

    @Test
    fun probe_invalidUrls_returnValidationMessagesWithoutNetworkCall() = runBlocking {
        val networkCalls = CopyOnWriteArrayList<String>()
        val client = HttpJsonClient(
            initialUrlValidator = { true },
            redirectValidator = { _, _ -> false },
            openConnection = { url ->
                networkCalls += url.toString()
                throw AssertionError("geçersiz adreste ağ çağrısı yapılmamalıydı")
            }
        )
        val probe = DefaultServerProbe(http = client)
        assertEquals(ServerProbeResult(false, null, "Sunucu adresi girin."), probe.probe("   "))
        assertEquals(
            ServerProbeResult(false, null, "Adres https:// ile başlamalıdır."),
            probe.probe("http://ornek.tailnet.ts.net:8445")
        )
        assertEquals(ServerProbeResult(false, null, "Geçerli bir adres girin."), probe.probe("bozuk adres"))
        assertEquals(
            ServerProbeResult(false, null, "Adres kullanıcı bilgisi, sorgu veya parça içeremez."),
            probe.probe("https://kullanici:parola@ornek.tailnet.ts.net:8445")
        )
        assertEquals(
            ServerProbeResult(false, null, "Geçerli bir port girin."),
            probe.probe("https://ornek.tailnet.ts.net:99999")
        )
        assertTrue(networkCalls.isEmpty())
    }

    @Test
    fun probe_latencyNeverNegativeIfClockGoesBackwards() = runBlocking {
        val connection = object : HttpURLConnection(URL("https://ornek.tailnet.ts.net:8445/v1/forecast")) {
            override fun connect() = Unit
            override fun disconnect() = Unit
            override fun usingProxy(): Boolean = false
            override fun getResponseCode(): Int = 200
            override fun getInputStream(): InputStream = ByteArrayInputStream(ByteArray(0))
            override fun getHeaderField(name: String?): String? = null
        }
        val times = ArrayDeque(listOf(5_000L, 4_000L))
        val probe = probeWith(fakeHttpClient(connection), nowMs = { times.removeFirst() })
        val result = probe.probe("https://ornek.tailnet.ts.net:8445")
        assertEquals(ServerProbeResult(true, 0L, "Erişilebilir · 0 ms"), result)
    }

    @Test
    fun probe_cancellationIsRethrownNotReportedAsFailure() = runBlocking {
        val requestStarted = CountDownLatch(1)
        val release = CountDownLatch(1)
        val connection = object : HttpURLConnection(URL("https://yavas.example/v1/forecast")) {
            override fun connect() = Unit
            override fun disconnect() = Unit
            override fun usingProxy(): Boolean = false
            override fun getResponseCode(): Int {
                requestStarted.countDown()
                release.await(5, TimeUnit.SECONDS)
                throw IOException("iptal edildi")
            }
        }
        val probe = probeWith(fakeHttpClient(connection))
        val job = launch(Dispatchers.Default) {
            runCatching { probe.probe("https://yavas.example") }
        }
        assertTrue(requestStarted.await(5, TimeUnit.SECONDS))
        delay(100)
        job.cancel()
        release.countDown()
        withTimeout(3_000) { job.join() }
        assertTrue(job.isCancelled)
    }

    /**
     * Sahte bağlantı: [failure] verilmişse `getResponseCode()` (ve `connect()`) onu fırlatır;
     * aksi hâlde [code] döner. Hata gövdesi/başlığı yoktur.
     */
    private class StatusConnection(
        url: URL = URL("https://ornek.tailnet.ts.net:8445/v1/forecast"),
        private val code: Int,
        private val failure: (() -> Nothing)? = null
    ) : HttpURLConnection(url) {
        override fun connect() {
            failure?.invoke()
        }

        override fun disconnect() = Unit
        override fun usingProxy(): Boolean = false

        override fun getResponseCode(): Int {
            failure?.invoke()
            return code
        }

        override fun getErrorStream(): InputStream? = null
        override fun getHeaderField(name: String?): String? = null
    }
}
