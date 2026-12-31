package com.lyldz.rasit.data.weather

import com.lyldz.rasit.BuildConfig
import com.lyldz.rasit.data.model.WeatherError
import com.lyldz.rasit.data.model.WeatherException
import com.lyldz.rasit.util.HttpCancellation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * Hava durumu / geocoding / radar JSON uç noktaları için hafif HTTP istemcisi.
 *
 * Güvenlik sınırları:
 * - İlk adres ve yönlendirmeler yalnız HTTPS kabul eder (varsayılan doğrulayıcı).
 * - Yönlendirmeler elle izlenir (en fazla 4 adım); hedef host ilk host veya bilinen
 *   Open-Meteo / RainViewer hostlarından biri olmalıdır.
 * - Okunan yanıt gövdesi 5 MB ile sınırlıdır; aşılırsa `WeatherError.Parse` döner.
 * - HTTP 429 yanıtı `Retry-After` bilgisiyle birlikte [HttpRateLimitException] olarak
 *   taşınır; DNS çözümlemesi başarısız olduğunda [HttpOfflineException], okuma zaman
 *   aşımında [HttpTimeoutException], TLS el sıkışma/sertifika hatasında
 *   [HttpTlsException] döner. Diğer HTTP hataları `WeatherError.Server` olarak kalır.
 * - İptalde bağlantı çağıran thread'i bloklamadan daemon iş parçacığında kapatılır;
 *   gövde okuması ayrı okuyucu thread'den kanal ile beslendiği için iptal anında
 *   çağıran coroutine beklemeden sonlanır; `CancellationException` yutulmaz.
 *
 * [get] JSON gövdeli GET istekleri içindir. [options] ise `OPTIONS` isteği gönderir
 * (ör. kendi sunucunun erişilebilirlik testi); aynı HTTPS/yönlendirme/iptal kuralları
 * geçerlidir, yanıt gövdesi boş olabilir ve boş gövde hata sayılmaz. Open-Meteo
 * `OPTIONS /v1/forecast` yalnız CORS preflight başlıklarıyla (`Origin` +
 * `Access-Control-Request-Method`) 200 döndürdüğü için bu iki başlık otomatik eklenir.
 */
class HttpJsonClient(
    private val connectTimeoutMs: Int = 20_000,
    private val readTimeoutMs: Int = 30_000,
    private val maxResponseBytes: Long = DEFAULT_MAX_RESPONSE_BYTES,
    private val maxRedirects: Int = DEFAULT_MAX_REDIRECTS,
    private val initialUrlValidator: (URL) -> Boolean = ::isAllowedInitialUrl,
    private val redirectValidator: (URL, URL) -> Boolean = ::isAllowedRedirectUrl,
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val openConnection: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection }
) {

    suspend fun get(url: String): String = execute(url, method = "GET")

    /**
     * `OPTIONS` isteği gönderir ve yanıt gövdesini döndürür (genellikle boş string).
     * 2xx dışı yanıtlar [get] ile aynı biçimde hata olarak fırlatılır; yönlendirmeler
     * aynı güvenlik doğrulayıcılarıyla izlenir.
     */
    suspend fun options(url: String): String = execute(url, method = "OPTIONS")

    private suspend fun execute(url: String, method: String): String = withContext(Dispatchers.IO) {
        val cancelScope = HttpCancellation.CancelScope(currentCoroutineContext()[Job])
        try {
            val initial = URL(url)
            if (!initialUrlValidator(initial)) {
                throw WeatherException(WeatherError.InvalidServer)
            }
            var current = initial
            var redirects = 0
            while (true) {
                currentCoroutineContext().ensureActive()
                val conn = openConnection(current).apply {
                    requestMethod = method
                    connectTimeout = connectTimeoutMs
                    readTimeout = readTimeoutMs
                    instanceFollowRedirects = false
                    if (method == "OPTIONS") {
                        // Open-Meteo OPTIONS'u yalnız CORS preflight isteğine 200 döner;
                        // başlıksız istek 404 olur. Origin sabit ve zararsızdır, veri taşımaz.
                        setRequestProperty("Accept", "*/*")
                        setRequestProperty("Origin", OPTIONS_ORIGIN)
                        setRequestProperty("Access-Control-Request-Method", OPTIONS_REQUEST_METHOD)
                    } else {
                        setRequestProperty("Accept", "application/json")
                    }
                    setRequestProperty("User-Agent", "Rasit/${BuildConfig.VERSION_NAME} (Android)")
                }
                cancelScope.attach(conn)
                currentCoroutineContext().ensureActive()
                val code = conn.responseCode
                if (code in 300..399 && code != 304) {
                    val location = conn.getHeaderField("Location")
                    cancelScope.detachCurrent()
                    HttpCancellation.disconnectAsync(conn)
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
                if (code == 429) {
                    val errorBody = readErrorSnippet(conn)
                    val retryAfter = RetryAfterParser.parse(
                        header = conn.getHeaderField("Retry-After"),
                        nowEpochMs = nowMs()
                    )
                    throw HttpRateLimitException(
                        retryAfterSeconds = retryAfter?.retryAfterSeconds,
                        retryAfterEpochMs = retryAfter?.retryAfterEpochMs,
                        responseBody = errorBody
                    )
                }
                if (code !in 200..299) {
                    val errorBody = readErrorSnippet(conn)
                    throw WeatherException(WeatherError.Server(code, errorBody))
                }
                return@withContext readLimited(conn, maxResponseBytes)
            }
            @Suppress("UNREACHABLE_CODE")
            throw WeatherException(WeatherError.Network)
        } catch (e: WeatherException) {
            throw e
        } catch (e: CancellationException) {
            throw e
        } catch (e: SocketTimeoutException) {
            throw HttpTimeoutException(e)
        } catch (e: UnknownHostException) {
            throw HttpOfflineException(e)
        } catch (e: SSLException) {
            throw HttpTlsException(e)
        } catch (_: IOException) {
            currentCoroutineContext().ensureActive()
            throw WeatherException(WeatherError.Network)
        } finally {
            cancelScope.disposeAndDisconnect()
        }
    }

    private suspend fun readLimited(connection: HttpURLConnection, limit: Long): String {
        val declaredLength = connection.contentLengthLong
        if (declaredLength > limit) {
            throw WeatherException(WeatherError.Parse)
        }
        val output = ByteArrayOutputStream()
        try {
            HttpCancellation.readBody(connection, maxBytes = limit) { buffer, length ->
                output.write(buffer, 0, length)
            }
        } catch (_: HttpCancellation.HttpBodyTooLargeException) {
            throw WeatherException(WeatherError.Parse)
        }
        return output.toString(Charsets.UTF_8.name())
    }

    /** Hata gövdesinin yalnız tanılama için sınırlı bir parçasını okur; başarısız olursa null. */
    private suspend fun readErrorSnippet(
        connection: HttpURLConnection,
        limit: Int = ERROR_BODY_SNIPPET_LIMIT
    ): String? {
        val stream = try {
            connection.errorStream
        } catch (_: IOException) {
            null
        } ?: return null
        return try {
            stream.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(512)
                while (output.size() < limit) {
                    currentCoroutineContext().ensureActive()
                    val read = input.read(buffer, 0, minOf(buffer.size, limit - output.size()))
                    if (read < 0) break
                    output.write(buffer, 0, read)
                }
                output.toString(Charsets.UTF_8.name())
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: IOException) {
            null
        }
    }

    companion object {
        const val DEFAULT_MAX_RESPONSE_BYTES: Long = 5L * 1024 * 1024
        const val DEFAULT_MAX_REDIRECTS: Int = 4
        private const val ERROR_BODY_SNIPPET_LIMIT = 4096

        /** `OPTIONS` probunda gönderilen CORS preflight başlıkları (Open-Meteo 200 için şart). */
        const val OPTIONS_ORIGIN: String = "https://rasit.app"
        const val OPTIONS_REQUEST_METHOD: String = "GET"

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
