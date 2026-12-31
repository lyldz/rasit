package com.lyldz.rasit.radar

import com.lyldz.rasit.data.model.WeatherError

/**
 * Radar manifest yenileme hatalarının üst katmana taşınan sınıflandırılmış hali.
 *
 * Çevrimdışı ([Offline]), HTTP 429 ([RateLimited]), diğer ağ hataları ([Network]),
 * sunucu hataları ([Server]) ve ayrıştırma hataları ([Parse]) birbirinden ayrıdır.
 * Paylaşılan [WeatherError] modeli değiştirilmeden radar katmanında bu ayrım korunur.
 */
sealed class RadarError(val message: String) {
    data object Offline : RadarError(
        "İnternet bağlantısı yok. Son geçerli radar görüntüsü gösteriliyor."
    )

    data class RateLimited(
        val retryAfterSeconds: Long? = null,
        val retryAfterEpochMs: Long? = null
    ) : RadarError(
        if (retryAfterSeconds != null && retryAfterSeconds > 0L) {
            "Radar servisi şu an istek sınırında. Yaklaşık $retryAfterSeconds saniye sonra tekrar deneyin."
        } else {
            "Radar servisi şu an istek sınırında. Lütfen biraz sonra tekrar deneyin."
        }
    ) {
        /**
         * Uzun `Retry-After` beklemesini coroutine'i bloklamadan üst katmana taşıyan
         * cooldown sınırı. Başlıkta mutlak zaman yoksa null'dır.
         */
        val cooldownUntilEpochMs: Long?
            get() = retryAfterEpochMs?.takeIf { it > 0L }

        val hasRetryAfter: Boolean
            get() = retryAfterSeconds != null || retryAfterEpochMs != null
    }

    data object Network : RadarError(
        "Radar sunucusuna ulaşılamadı. İnternet bağlantınızı kontrol edip tekrar deneyin."
    )

    data class Server(
        val statusCode: Int,
        val responseBody: String? = null
    ) : RadarError("Radar sunucusu yanıt vermedi (HTTP $statusCode).")

    data object Parse : RadarError(
        "Radar verisi okunamadı. Sunucu beklenmeyen bir yanıt döndürdü."
    )

    data object InvalidServer : RadarError(
        "Radar sunucu adresi geçersiz."
    )

    companion object {
        fun fromWeatherError(error: WeatherError): RadarError = when (error) {
            WeatherError.Network -> Network
            is WeatherError.Server -> Server(error.code, error.responseBody)
            WeatherError.Parse -> Parse
            WeatherError.InvalidServer -> InvalidServer
            WeatherError.MapInit, WeatherError.MapLoad, WeatherError.Location -> Network
            WeatherError.Timeout, WeatherError.CustomServerUnreachable -> Network
        }
    }
}

/** Radar veri kaynağından fırlatılan yapılandırılmış radar hatası. */
class RadarException(val error: RadarError) : Exception(error.message)

/** Radar hatasının mevcut ekran sözleşmesindeki ([WeatherError]) karşılığı. */
fun RadarError.toWeatherError(): WeatherError = when (this) {
    RadarError.Offline, RadarError.Network -> WeatherError.Network
    is RadarError.RateLimited -> WeatherError.Server(429)
    is RadarError.Server -> WeatherError.Server(statusCode, responseBody)
    RadarError.Parse -> WeatherError.Parse
    RadarError.InvalidServer -> WeatherError.InvalidServer
}

/** Radar ekranında gösterilecek eyleme dönük hata sunumu. */
data class RadarErrorUi(
    val title: String,
    val message: String,
    val actionLabel: String = "Tekrar dene"
)

/**
 * `RadarError` türünü kullanıcıya net başlık, eyleme dönük mesaj ve "Tekrar dene"
 * eylemiyle eşler. `RateLimited` için mümkünse kalan bekleme süresi hesaplanır;
 * hangi hata türünde olursa olsun "yağış yok" (Empty) izlenimi üretilmez.
 */
fun RadarError.toUi(nowEpochMs: Long = System.currentTimeMillis()): RadarErrorUi = when (this) {
    RadarError.Offline -> RadarErrorUi(
        title = "İnternet bağlantısı yok",
        message = "İnternet bağlantınızı kontrol edip tekrar deneyin."
    )
    is RadarError.RateLimited -> RadarErrorUi(
        title = "Radar servisi istek sınırında",
        message = "Radar servisi şu an istek sınırında. ${rateLimitWaitMessage(nowEpochMs)}"
    )
    RadarError.Network -> RadarErrorUi(
        title = "Radar sunucusuna ulaşılamadı",
        message = "İnternet bağlantınızı kontrol edip tekrar deneyin."
    )
    is RadarError.Server -> RadarErrorUi(
        title = "Radar sunucusu yanıt vermedi",
        message = "Sunucu geçici olarak yanıt vermiyor (HTTP $statusCode). Biraz sonra tekrar deneyin."
    )
    RadarError.Parse -> RadarErrorUi(
        title = "Radar verisi okunamadı",
        message = "Sunucu beklenmeyen bir yanıt döndürdü. Tekrar deneyin."
    )
    RadarError.InvalidServer -> RadarErrorUi(
        title = "Radar sunucu adresi geçersiz",
        message = "Radar kaynağı geçerli bir adres döndürmedi. Tekrar deneyin."
    )
}

/**
 * `RateLimited` hatasında kullanıcıya gösterilecek bekleme cümlesi.
 * `cooldownUntilEpochMs` varsa cihaz saatine göre kalan süre, yoksa `retryAfterSeconds`
 * kullanılır; süre dolmuşsa "biraz sonra" ifadesine düşülür.
 */
fun RadarError.RateLimited.retryWaitSeconds(nowEpochMs: Long): Long? {
    val cooldown = cooldownUntilEpochMs
    if (cooldown != null) {
        if (cooldown <= nowEpochMs) return null
        val diff = runCatching { Math.subtractExact(cooldown, nowEpochMs) }.getOrDefault(Long.MAX_VALUE)
        return diff / MILLIS_PER_SECOND + if (diff % MILLIS_PER_SECOND > 0L) 1L else 0L
    }
    return retryAfterSeconds?.takeIf { it > 0L }
}

private fun RadarError.RateLimited.rateLimitWaitMessage(nowEpochMs: Long): String {
    val waitSeconds = retryWaitSeconds(nowEpochMs)
    if (waitSeconds == null || waitSeconds <= 0L) {
        return "Lütfen biraz sonra tekrar deneyin."
    }
    if (waitSeconds < SECONDS_PER_MINUTE) {
        return "$waitSeconds saniye sonra tekrar deneyin."
    }
    val minutes = (waitSeconds - 1L) / SECONDS_PER_MINUTE + 1L
    return "Yaklaşık $minutes dk sonra tekrar deneyin."
}

private const val MILLIS_PER_SECOND = 1_000L
private const val SECONDS_PER_MINUTE = 60L
