package com.lyldz.rasit.data.model

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

sealed class WeatherError(val message: String) {
    data object Network : WeatherError(
        "Sunucuya ulaşılamadı. İnternet bağlantınızı ve sunucu adresini kontrol edin."
    )

    /**
     * HTTP hata yanıtı. [responseBody] yalnız hata nedenini sınıflandırmak için tutulan
     * sınırlı bir tanılama parçasıdır; kullanıcıya gösterilmez.
     */
    data class Server(val code: Int, val responseBody: String? = null) : WeatherError(
        "Hava durumu sunucusu yanıt vermedi (HTTP $code)."
    )

    data object Parse : WeatherError(
        "Sunucudan gelen veri okunamadı."
    )

    data object InvalidServer : WeatherError(
        "Sunucu adresi geçersiz. Ayarlar'dan kontrol edin."
    )

    data object MapInit : WeatherError(
        "Harita başlatılamadı. Tekrar deneyin; sorun sürerse uygulamayı yeniden başlatın."
    )

    data object MapLoad : WeatherError(
        "Harita yüklenemedi. İnternet bağlantınızı kontrol edip tekrar deneyin."
    )

    data object Location : WeatherError(
        "Konum alınamadı. Şehri listeden seçebilirsiniz."
    )
}

class WeatherException(val error: WeatherError) : Exception(error.message)

data class Forecast(
    val timezone: String,
    val utcOffsetSeconds: Int,
    val fetchedAt: Long,
    val latitude: Double,
    val longitude: Double,
    val current: CurrentWeather,
    val hourly: List<HourlyPoint>,
    val daily: List<DailyPoint>,
    /**
     * Open-Meteo `minutely_15` bloğu.
     *
     * `null`: bölüm yanıtta yok, model desteklemiyor veya eski önbellek ("veri yok").
     * Boş olmayan liste: bloktan ayrıştırılmış geçerli 15 dakikalık noktalar. Yağışın
     * gerçekten 0 mm olduğu durum noktaların 0 değerleriyle temsil edilir; bu, veri
     * yokluğundan farklıdır.
     */
    val minutely15: List<Minutely15Point>? = null
)

/**
 * Open-Meteo `minutely_15` bloğundaki tek bir 15 dakikalık nokta.
 *
 * Zaman damgası projedeki diğer tahmin noktalarıyla aynı biçimde yerel ISO tarih-saattir
 * (`yyyy-MM-dd'T'HH:mm`). Geçersiz zaman damgası, sonlu olmayan/negatif miktar,
 * `0..100` dışı olasılık veya `0..99` dışı hava kodu [sanitized] tarafından güvenle temizlenir.
 */
data class Minutely15Point(
    val time: String,
    val precipitationMm: Double?,
    val precipitationProbability: Int?,
    val weatherCode: Int? = null
) {
    /** Geçersiz alanları null'a indirger; tamamen boş kalan noktayı düşürür. */
    fun sanitized(): Minutely15Point? {
        if (!isValidMinutelyTime(time)) return null
        val cleanMm = precipitationMm?.takeIf { it.isFinite() && it >= 0.0 }
        val cleanProbability = precipitationProbability?.takeIf { it in PROBABILITY_RANGE }
        val cleanCode = weatherCode?.takeIf { it in WEATHER_CODE_RANGE }
        if (cleanMm == null && cleanProbability == null && cleanCode == null) return null
        return Minutely15Point(
            time = time.trim(),
            precipitationMm = cleanMm,
            precipitationProbability = cleanProbability,
            weatherCode = cleanCode
        )
    }

    companion object {
        private val PROBABILITY_RANGE = 0..100
        private val WEATHER_CODE_RANGE = 0..99

        /** Geçerli, takvim tutarlı yerel ISO tarih-saat mi? */
        fun isValidMinutelyTime(time: String): Boolean {
            if (time.isBlank()) return false
            return runCatching {
                LocalDateTime.parse(time.trim(), DateTimeFormatter.ISO_LOCAL_DATE_TIME)
            }.isSuccess
        }
    }
}

data class CurrentWeather(
    val time: String,
    val temperatureC: Double,
    val apparentTemperatureC: Double,
    val humidityPercent: Int?,
    val precipitationMm: Double,
    val weatherCode: Int,
    val cloudCoverPercent: Int?,
    val pressureHpa: Double?,
    val windSpeedKmh: Double,
    val windGustsKmh: Double?,
    val windDirectionDeg: Int?,
    val isDay: Boolean,
    val dewPointC: Double?
)

data class HourlyPoint(
    val time: String,
    val temperatureC: Double?,
    val precipitationProbability: Int?,
    val precipitationMm: Double?,
    val weatherCode: Int?,
    val uvIndex: Double?,
    val humidityPercent: Int?,
    val windSpeedKmh: Double?,
    val windGustsKmh: Double?,
    val isDay: Boolean,
    /**
     * Deniz seviyesine indirgenmiş saatlik basınç (hPa). Eski önbelleklerde veya
     * model bu alanı sağlamadığında `null` ("veri yok") olur; diğer saatlik
     * alanların indeksini kaydırmamak için saat satırı yine korunur.
     */
    val pressureHpa: Double? = null,
    /**
     * Saatlik hissedilen sıcaklık (°C). Eski önbelleklerde, model bu alanı
     * sağlamadığında veya değer geçersizse `null` ("veri yok") olur. Asla
     * [CurrentWeather.apparentTemperatureC] değerinden türetilmez.
     */
    val apparentTemperatureC: Double? = null
)

data class DailyPoint(
    val date: String,
    val weatherCode: Int?,
    val tempMaxC: Double?,
    val tempMinC: Double?,
    val precipitationSumMm: Double?,
    val precipitationProbabilityMax: Int?,
    val sunrise: String?,
    val sunset: String?,
    val uvIndexMax: Double?,
    val windMaxKmh: Double?,
    val windGustsMaxKmh: Double?
)

data class AirQuality(
    val time: String,
    val europeanAqi: Int?,
    val pm25: Double?,
    val pm10: Double?,
    val ozone: Double?,
    val nitrogenDioxide: Double?,
    val alderPollen: Double?,
    val birchPollen: Double?,
    val grassPollen: Double?,
    val mugwortPollen: Double?,
    val olivePollen: Double?,
    val ragweedPollen: Double?
) {
    val hasPollenData: Boolean
        get() = listOf(
            alderPollen, birchPollen, grassPollen, mugwortPollen, olivePollen, ragweedPollen
        ).any { it != null }

    val pollenValues: List<Pair<String, Double>>
        get() = listOf(
            "Kızılağaç" to alderPollen,
            "Huş" to birchPollen,
            "Çimen" to grassPollen,
            "Pelin" to mugwortPollen,
            "Zeytin" to olivePollen,
            "Ambrosya" to ragweedPollen
        ).mapNotNull { (name, value) -> value?.let { name to it } }
}

data class CachedWeather(
    val forecast: Forecast,
    val airQuality: AirQuality?,
    val fetchedAt: Long,
    val airQualityFailed: Boolean = false
)

/** Hava durumu veri kaynağı sözleşmesi. İleride MET Norway veya başka bir kaynak eklenebilir. */
interface WeatherDataSource {
    suspend fun fetchForecast(latitude: Double, longitude: Double): Forecast
    suspend fun fetchAirQuality(latitude: Double, longitude: Double): AirQuality
}

/** Yabancı / ek şehir araması için ayrı coğrafi kodlama sözleşmesi. */
interface GeocodingDataSource {
    suspend fun search(query: String, count: Int = 8): List<SavedCity>
}

data class SavedCity(
    val id: String,
    val name: String,
    val region: String,
    val country: String = "Türkiye",
    val latitude: Double,
    val longitude: Double,
    val isGps: Boolean = false
) {
    val displayRegion: String
        get() = when {
            isGps && region.isNotBlank() -> "Yakın: $region"
            region.isBlank() -> country
            else -> region
        }
}

interface RadarTileSource {
    val maxZoom: Int
    val colorSchemeName: String
    val attribution: String
    suspend fun fetchFrames(): List<RadarFrame>
    fun tileUrlTemplate(frame: RadarFrame): String
}

data class RadarFrame(
    val timeSeconds: Long,
    val path: String,
    val host: String,
    val size: Int = 256,
    val color: Int = 2,
    val options: String = "1_1",
    val maxZoom: Int = 7
) {
    val tileUrlTemplate: String
        get() = "$host$path/$size/{z}/{x}/{y}/$color/$options.png"
}
