package com.lyldz.rasit.data.weather

import com.lyldz.rasit.BuildConfig
import com.lyldz.rasit.data.model.WeatherError
import com.lyldz.rasit.data.model.WeatherException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.InternalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.UnknownHostException
import java.util.concurrent.atomic.AtomicReference

/**
 * Hava durumu / geocoding / radar JSON uç noktaları için hafif HTTP istemcisi.
 *
 * Güvenlik sınırları:
 * - İlk adres ve yönlendirmeler yalnız HTTPS kabul eder (varsayılan doğrulayıcı).
 * - Yönlendirmeler elle izlenir (en fazla 4 adım); hedef host ilk host veya bilinen
 *   Open-Meteo / RainViewer hostlarından biri olmalıdır.
 * - Okunan yanıt gövdesi 5 MB ile sınırlıdır; aşılırsa `WeatherError.Parse` döner.
 * - İptalde bloklayan okuma bağlantıyı kapatarak kesilir; `CancellationException` yutulmaz.
 */
class HttpJsonClient(
    private val connectTimeoutMs: Int = 20_000,
    private val readTimeoutMs: Int = 30_000,
    private val maxResponseBytes: Long = DEFAULT_MAX_RESPONSE_BYTES,
    private val maxRedirects: Int = DEFAULT_MAX_REDIRECTS,
    private val initialUrlValidator: (URL) -> Boolean = ::isAllowedInitialUrl,
    private val redirectValidator: (URL, URL) -> Boolean = ::isAllowedRedirectUrl
) {

    @OptIn(InternalCoroutinesApi::class)
    suspend fun get(url: String): String = withContext(Dispatchers.IO) {
        val connection = AtomicReference<HttpURLConnection?>(null)
        val disconnectOnCancel = currentCoroutineContext()[Job]?.invokeOnCompletion(
            onCancelling = true,
            invokeImmediately = true
        ) {
            runCatching { connection.get()?.disconnect() }
        }
        try {
            val initial = URL(url)
            if (!initialUrlValidator(initial)) {
                throw WeatherException(WeatherError.InvalidServer)
            }
            var current = initial
            var redirects = 0
            while (true) {
                currentCoroutineContext().ensureActive()
                val conn = (current.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = connectTimeoutMs
                    readTimeout = readTimeoutMs
                    instanceFollowRedirects = false
                    setRequestProperty("Accept", "application/json")
                    setRequestProperty("User-Agent", "Rasit/${BuildConfig.VERSION_NAME} (Android)")
                }
                connection.set(conn)
                currentCoroutineContext().ensureActive()
                val code = conn.responseCode
                if (code in 300..399 && code != 304) {
                    val location = conn.getHeaderField("Location")
                    conn.disconnect()
                    connection.set(null)
                    if (redirects >= maxRedirects || location.isNullOrBlank()) {
                        throw WeatherException(WeatherError.Network)
                    }
                    val next = URL(current, location)
                    if (!redirectValidator(initial, next)) {
                        throw WeatherException(WeatherError.Network)
                    }
                    current = next
                    redirects++
                    continue
                }
                if (code !in 200..299) {
                    throw WeatherException(WeatherError.Server(code))
                }
                return@withContext readLimited(conn, maxResponseBytes)
            }
            @Suppress("UNREACHABLE_CODE")
            throw WeatherException(WeatherError.Network)
        } catch (e: WeatherException) {
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (_: UnknownHostException) {
            throw WeatherException(WeatherError.Network)
        } catch (_: IOException) {
            currentCoroutineContext().ensureActive()
            throw WeatherException(WeatherError.Network)
        } finally {
            disconnectOnCancel?.dispose()
            connection.getAndSet(null)?.disconnect()
        }
    }

    private suspend fun readLimited(connection: HttpURLConnection, limit: Long): String {
        val declaredLength = connection.contentLengthLong
        if (declaredLength > limit) {
            throw WeatherException(WeatherError.Parse)
        }
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        connection.inputStream.use { input ->
            while (true) {
                currentCoroutineContext().ensureActive()
                val read = input.read(buffer)
                if (read < 0) break
                if (output.size().toLong() + read > limit) {
                    throw WeatherException(WeatherError.Parse)
                }
                output.write(buffer, 0, read)
            }
        }
        return output.toString(Charsets.UTF_8.name())
    }

    companion object {
        const val DEFAULT_MAX_RESPONSE_BYTES: Long = 5L * 1024 * 1024
        const val DEFAULT_MAX_REDIRECTS: Int = 4

        private val KNOWN_API_HOSTS = setOf(
            "api.open-meteo.com",
            "air-quality-api.open-meteo.com",
            "geocoding-api.open-meteo.com",
            "api.rainviewer.com",
            "tilecache.rainviewer.com",
        )

        fun isAllowedInitialUrl(url: URL): Boolean =
            url.protocol.equals("https", ignoreCase = true) &&
                url.userInfo == null &&
                !url.host.isNullOrBlank()

        fun isAllowedRedirectUrl(initial: URL, target: URL): Boolean {
            if (!target.protocol.equals("https", ignoreCase = true) || target.userInfo != null) return false
            val targetHost = target.host?.lowercase() ?: return false
            val initialHost = initial.host?.lowercase() ?: return false
            if (targetHost != initialHost && targetHost !in KNOWN_API_HOSTS) return false
            return if (targetHost == initialHost) {
                target.port == -1 || target.port == 443 || target.port == initial.port
            } else {
                target.port == -1 || target.port == 443
            }
        }
    }
}
