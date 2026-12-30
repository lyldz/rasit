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
