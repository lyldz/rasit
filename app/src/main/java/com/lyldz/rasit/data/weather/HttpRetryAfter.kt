package com.lyldz.rasit.data.weather

import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * `Retry-After` başlığının normalize edilmiş yapılandırılmış karşılığı.
 *
 * [retryAfterSeconds] sıfır veya pozitif bekleme süresidir; geçmiş bir HTTP-date
 * için 0 olur. [retryAfterEpochMs] beklemenin biteceği mutlak zamandır. Başlık
 * yoksa, bozuksa veya sayı taşarsa ilgili alanlar null kalır.
 */
data class RetryAfter(
    val retryAfterSeconds: Long?,
    val retryAfterEpochMs: Long?
)

/** HTTP 429 yanıtı; bekleme bilgisini genel ağ hatasına maskelemeden üst katmana taşır. */
class HttpRateLimitException(
    val retryAfterSeconds: Long? = null,
    val retryAfterEpochMs: Long? = null,
    val responseBody: String? = null
) : Exception(
    buildString {
        append("HTTP 429 rate limit")
        if (retryAfterSeconds != null) append(" (Retry-After: ${retryAfterSeconds}s)")
    }
)

/** DNS/bağlantı katmanında sunucuya hiç ulaşılamadığını gösterir (çevrimdışı). */
class HttpOfflineException(cause: Throwable? = null) :
    Exception("İnternet bağlantısı yok veya sunucu adı çözümlenemedi.", cause)

/** Okuma zaman aşımı; genel ağ hatasından ayrı ele alınır (kendi sunucu ısınıyor olabilir). */
class HttpTimeoutException(cause: Throwable? = null) :
    Exception("Sunucu zamanında yanıt vermedi.", cause)

/**
 * TLS el sıkışma / sertifika doğrulama hatası. Sunucu adı çözümlenip TCP bağlantısı
 * kurulsa bile güvenli bağlantı kurulamadığında fırlatılır; genel ağ hatasından ayrı
 * ele alınır (ör. kendi sunucuda Tailscale Serve sertifikası sorunu).
 */
class HttpTlsException(cause: Throwable? = null) :
    Exception("Güvenli bağlantı (TLS) kurulamadı.", cause)

/**
 * `Retry-After` başlığını hem saniye (`"120"`) hem HTTP-date (RFC 7231 / IMF-fixdate,
 * örn. `"Wed, 21 Oct 2015 07:28:00 GMT"`) biçiminde güvenli biçimde ayrıştırır.
 *
 * Negatif, bozuk, boş veya `Long` aralığını taşan değerler null döndürür; geçmiş
 * tarihlerde bekleme 0 olur. Saat [parse] çağrısına parametre olarak verildiği için
 * testlerde deterministiktir.
 */
object RetryAfterParser {
    private const val MILLIS_PER_SECOND = 1_000L
    private val HTTP_DATE_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.RFC_1123_DATE_TIME.withLocale(Locale.ENGLISH)

    fun parse(header: String?, nowEpochMs: Long): RetryAfter? {
        val raw = header?.trim().orEmpty()
        if (raw.isEmpty()) return null
        if (raw.all { it in '0'..'9' }) {
            val seconds = raw.toLongOrNull() ?: return null
            return RetryAfter(
                retryAfterSeconds = seconds,
                retryAfterEpochMs = epochMsFromSeconds(nowEpochMs, seconds)
            )
        }
        val epochMs = parseHttpDate(raw) ?: return null
        return RetryAfter(
            retryAfterSeconds = waitSeconds(nowEpochMs, epochMs),
            retryAfterEpochMs = epochMs
        )
    }

    private fun parseHttpDate(raw: String): Long? = runCatching {
        ZonedDateTime.parse(raw, HTTP_DATE_FORMATTER).toInstant().toEpochMilli()
    }.getOrNull()

    private fun epochMsFromSeconds(nowEpochMs: Long, seconds: Long): Long {
        if (seconds <= 0L) return nowEpochMs
        if (seconds > Long.MAX_VALUE / MILLIS_PER_SECOND) return Long.MAX_VALUE
        val deltaMs = seconds * MILLIS_PER_SECOND
        return if (nowEpochMs > Long.MAX_VALUE - deltaMs) Long.MAX_VALUE else nowEpochMs + deltaMs
    }

    private fun waitSeconds(nowEpochMs: Long, epochMs: Long): Long {
        if (epochMs <= nowEpochMs) return 0L
        val deltaMs = if (nowEpochMs < 0L && epochMs > Long.MAX_VALUE + nowEpochMs) {
            Long.MAX_VALUE
        } else {
            epochMs - nowEpochMs
        }
        return deltaMs / MILLIS_PER_SECOND + if (deltaMs % MILLIS_PER_SECOND == 0L) 0L else 1L
    }
}
