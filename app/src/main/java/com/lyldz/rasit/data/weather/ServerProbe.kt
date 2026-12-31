package com.lyldz.rasit.data.weather

import com.lyldz.rasit.data.model.Settings
import com.lyldz.rasit.data.model.WeatherError
import com.lyldz.rasit.data.model.WeatherException
import kotlinx.coroutines.CancellationException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * Kendi sunucu bağlantı testinin sonucu.
 *
 * [ok] `true` ise [latencyMs] ölçülen gidiş-dönüş süresidir (ms) ve [message] kullanıcıya
 * gösterilebilir "Erişilebilir · 165 ms" metnidir. `false` ise [message] hatanın net
 * Türkçe açıklamasıdır; [latencyMs] `null` kalır.
 */
data class ServerProbeResult(
    val ok: Boolean,
    val latencyMs: Long?,
    val message: String
)

/** Sunucu erişim testi sınırı; üretimde [DefaultServerProbe], testlerde sahte uygulama. */
interface ServerProbe {
    /** [baseUrl] (ör. `https://makine.tailnet.ts.net:8445`) erişilebilir mi? */
    suspend fun probe(baseUrl: String): ServerProbeResult
}

/** Bağlantı testinin kullanıcıya dönük metinleri (tek kaynak; UI ve testler aynı sabitleri kullanır). */
object ServerProbeMessages {
    const val BLANK_URL = "Sunucu adresi girin."
    const val DNS = "Adres çözümlenemedi. Tailscale bağlı mı?"
    const val TIMEOUT =
        "Sunucu zamanında yanıt vermedi (soğuk başlatma 1–2 dk sürebilir; tekrar deneyin)."
    const val TLS = "Güvenli bağlantı (TLS) kurulamadı."
    const val GENERIC = "Sunucuya ulaşılamadı. Bağlantınızı kontrol edip tekrar deneyin."
    const val INVALID_URL = "Sunucu adresi geçerli görünmüyor. Adresi kontrol edin."
    const val PARSE = "Sunucudan gelen yanıt okunamadı."

    /** Başarı satırı: "Erişilebilir · 165 ms" (gecikme yoksa yalnız "Erişilebilir"). */
    fun reachable(latencyMs: Long?): String =
        if (latencyMs == null) "Erişilebilir" else "Erişilebilir · $latencyMs ms"

    /** HTTP hata satırı: "Sunucu HTTP 404 döndürdü." */
    fun httpStatus(code: Int): String = "Sunucu HTTP $code döndürdü."
}

/**
 * `OPTIONS <base>/v1/forecast` isteğiyle sunucu erişimini ölçer.
 *
 * Open-Meteo'da `OPTIONS /v1/forecast` hesaplama/önbellek maliyeti olmadan 200 döner
 * (~0,15 sn Tailnet); bu yüzden bağlantı testi hızlıdır ve sunucuyu ısıtmaz. DNS/Tailscale,
 * zaman aşımı, TLS ve HTTP kodu ayrı hata mesajlarına eşlenir. İptal
 * ([CancellationException]) dışında hiçbir istisna dışarı sızmaz.
 *
 * @param http testte enjekte edilebilecek istemci; `null` ise kısa zaman aşımlı
 *   ([CONNECT_TIMEOUT_MS] / [READ_TIMEOUT_MS]) yeni bir [HttpJsonClient] kurulur.
 * @param validateUrl adres doğrulaması; üretimde [Settings.validateHttpsUrl] kullanılır.
 */
class DefaultServerProbe(
    private val http: HttpJsonClient? = null,
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val validateUrl: (String) -> String? = { raw ->
        Settings.validateHttpsUrl(raw, ServerProbeMessages.BLANK_URL)
    }
) : ServerProbe {

    override suspend fun probe(baseUrl: String): ServerProbeResult {
        val raw = baseUrl.trim()
        validateUrl(raw)?.let { return ServerProbeResult(ok = false, latencyMs = null, message = it) }
        val base = Settings.normalizeCustomServerUrl(raw)
        val url = "$base/v1/forecast"
        val client = http ?: HttpJsonClient(
            connectTimeoutMs = CONNECT_TIMEOUT_MS,
            readTimeoutMs = READ_TIMEOUT_MS
        )
        return try {
            val startedAt = nowMs()
            client.options(url)
            val elapsedMs = (nowMs() - startedAt).coerceAtLeast(0L)
            ServerProbeResult(
                ok = true,
                latencyMs = elapsedMs,
                message = ServerProbeMessages.reachable(elapsedMs)
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: HttpOfflineException) {
            failure(ServerProbeMessages.DNS)
        } catch (_: UnknownHostException) {
            failure(ServerProbeMessages.DNS)
        } catch (_: HttpTimeoutException) {
            failure(ServerProbeMessages.TIMEOUT)
        } catch (_: SocketTimeoutException) {
            failure(ServerProbeMessages.TIMEOUT)
        } catch (_: HttpTlsException) {
            failure(ServerProbeMessages.TLS)
        } catch (_: SSLException) {
            failure(ServerProbeMessages.TLS)
        } catch (_: HttpRateLimitException) {
            failure(ServerProbeMessages.httpStatus(429))
        } catch (e: WeatherException) {
            failure(messageFor(e.error))
        } catch (_: Exception) {
            failure(ServerProbeMessages.GENERIC)
        }
    }

    private fun failure(message: String): ServerProbeResult =
        ServerProbeResult(ok = false, latencyMs = null, message = message)

    private fun messageFor(error: WeatherError): String = when (error) {
        is WeatherError.Server -> ServerProbeMessages.httpStatus(error.code)
        WeatherError.Timeout -> ServerProbeMessages.TIMEOUT
        WeatherError.CustomServerUnreachable -> ServerProbeMessages.DNS
        WeatherError.InvalidServer -> ServerProbeMessages.INVALID_URL
        WeatherError.Parse -> ServerProbeMessages.PARSE
        WeatherError.Network -> ServerProbeMessages.GENERIC
        else -> ServerProbeMessages.GENERIC
    }

    companion object {
        /** DNS/Tailscale kapalı veya sunucu kapalıyken testin takılmaması için kısa bağlantı sınırı. */
        const val CONNECT_TIMEOUT_MS = 5_000

        /** `OPTIONS` sıcak sunucuda ~0,15 sn; soğuk/yanıtsız sunucuda testi bekletmemek için 10 sn. */
        const val READ_TIMEOUT_MS = 10_000
    }
}
