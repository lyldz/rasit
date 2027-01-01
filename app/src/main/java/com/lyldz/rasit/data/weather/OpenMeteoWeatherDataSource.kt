package com.lyldz.rasit.data.weather

import com.lyldz.rasit.data.model.AirQuality
import com.lyldz.rasit.data.model.CitySummary
import com.lyldz.rasit.data.model.CitySummaryDataSource
import com.lyldz.rasit.data.model.Forecast
import com.lyldz.rasit.data.model.SavedCity
import com.lyldz.rasit.data.model.ServerPreset
import com.lyldz.rasit.data.model.Settings
import com.lyldz.rasit.data.model.WeatherDataSource
import com.lyldz.rasit.data.model.WeatherError
import com.lyldz.rasit.data.model.WeatherException
import com.lyldz.rasit.util.Coordinates
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Open-Meteo uyumlu sunucuya (varsayılan: api.open-meteo.com, istenirse özel HTTPS sunucu)
 * bağlanan veri kaynağı.
 *
 * [http] verilmezse [HttpJsonClient] özel sunucu (CUSTOM) için uzun okuma zaman aşımı
 * profiliyle (10 sn bağlanma / 120 sn okuma; soğuk başlatma 1–2 dk sürebilir), genel
 * Open-Meteo için varsayılan profille (20/30 sn) kurulur ([Settings.forecastConnectTimeoutMs]
 * ve [Settings.forecastReadTimeoutMs] ile aynı değerler). `Settings` alan ikincil kurucu
 * profili doğrudan `Settings`'ten okur.
 *
 * Yalnız kendi sunucuda (CUSTOM) tahmin ve şehir özeti istekleri; zaman aşımı, HTTP 5xx
 * veya HTTP 429 (`Retry-After` ≤ 30 sn ise o kadar, değilse 1 sn; bekleme en fazla 30 sn)
 * durumunda bir kez tekrarlanır. Genel Open-Meteo'da otomatik tekrar yoktur.
 */
class OpenMeteoWeatherDataSource(
    forecastBaseUrl: String,
    airQualityBaseUrl: String,
    model: String,
    http: HttpJsonClient? = null,
    private val now: () -> Long = System::currentTimeMillis,
    private val isCustomServer: Boolean = false,
    private val retryDelayMs: Long = DEFAULT_RETRY_DELAY_MS,
    private val retryWaiter: suspend (Long) -> Unit = { delay(it) }
) : WeatherDataSource, CitySummaryDataSource {

    private val forecastBaseUrl: String = forecastBaseUrl
    private val airQualityBaseUrl: String = airQualityBaseUrl
    private val model: String = model

    private val http: HttpJsonClient = http ?: HttpJsonClient(
        connectTimeoutMs = if (isCustomServer) CUSTOM_CONNECT_TIMEOUT_MS else DEFAULT_CONNECT_TIMEOUT_MS,
        readTimeoutMs = if (isCustomServer) CUSTOM_READ_TIMEOUT_MS else DEFAULT_READ_TIMEOUT_MS
    )

    constructor(settings: Settings, http: HttpJsonClient? = null) : this(
        forecastBaseUrl = settings.forecastBaseUrl(),
        airQualityBaseUrl = settings.airQualityBaseUrl(),
        model = settings.model.apiValue,
        http = http ?: HttpJsonClient(
            connectTimeoutMs = settings.forecastConnectTimeoutMs(),
            readTimeoutMs = settings.forecastReadTimeoutMs()
        ),
        isCustomServer = settings.serverPreset == ServerPreset.CUSTOM
    )

    override suspend fun fetchForecast(latitude: Double, longitude: Double): Forecast =
        withContext(Dispatchers.IO) {
            val body = fetchForecastBodyWithRetry(latitude, longitude)
            OpenMeteoParser.parseForecast(body, now())
        }

    override suspend fun fetchAirQuality(latitude: Double, longitude: Double): AirQuality =
        withContext(Dispatchers.IO) {
            try {
                val body = http.get(buildAirQualityUrl(latitude, longitude))
                OpenMeteoParser.parseAirQuality(body)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                throw mapTransportError(e)
            }
        }

    /**
     * Şehirler ekranı için çoklu koordinatlı tek istek(ler)le hafif özet çeker.
     * [cities] en fazla [CitySummaryDataSource.MAX_BATCH_SIZE] parçalara bölünür; yanıt
     * sırası istenen şehir sırasıyla eşlenir. Boş liste ağ isteği yapmaz.
     */
    override suspend fun fetchCitySummaries(cities: List<SavedCity>): List<CitySummary?> =
        withContext(Dispatchers.IO) {
            if (cities.isEmpty()) return@withContext emptyList()
            val result = ArrayList<CitySummary?>(cities.size)
            for (chunk in cities.chunked(CitySummaryDataSource.MAX_BATCH_SIZE)) {
                val body = fetchWithRetry { http.get(buildCitySummariesUrl(chunk)) }
                result += OpenMeteoParser.parseCitySummaries(body, now(), chunk.size)
            }
            result
        }

    /**
     * Tahmin isteğini `minutely_15` reddi (400) için bir kez parametresiz tekrarla;
     * CUSTOM sunucuda zaman aşımı / 5xx / 429 için tüm isteği bir kez daha dene.
     */
    private suspend fun fetchForecastBodyWithRetry(latitude: Double, longitude: Double): String {
        return fetchWithRetry { fetchForecastBody(latitude, longitude) }
    }

    /**
     * Yalnız kendi sunucuda zaman aşımı, HTTP 5xx veya HTTP 429 hatalarında tek seferlik
     * yeniden dener; iptali korur ve taşıma hatalarını [mapTransportError] ile eşler.
     */
    private suspend fun <T> fetchWithRetry(block: suspend () -> T): T {
        return try {
            try {
                block()
            } catch (e: Exception) {
                if (isCustomServer && isRetryable(e)) {
                    retryWaiter(waitBeforeRetryMs(e))
                    block()
                } else {
                    throw e
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            throw mapTransportError(e)
        }
    }

    private suspend fun fetchForecastBody(latitude: Double, longitude: Double): String = try {
        http.get(buildForecastUrl(latitude, longitude, includeMinutely15 = true))
    } catch (e: WeatherException) {
        if (isMinutely15Unsupported(e.error)) {
            // Yalnız sunucu minutely_15 parametresini açıkça reddettiğinde bir kez
            // saatlik/dakikalık olmayan pencereyle yeniden iste. Ağ/timeout/5xx
            // hataları retry/hata eşleme akışına bırakılır.
            http.get(buildForecastUrl(latitude, longitude, includeMinutely15 = false))
        } else {
            throw e
        }
    }

    private fun isRetryable(e: Exception): Boolean = when (e) {
        is HttpTimeoutException, is HttpRateLimitException -> true
        is WeatherException -> (e.error as? WeatherError.Server)?.code?.let { it in 500..599 } ?: false
        else -> false
    }

    /**
     * Tekrar öncesi bekleme: 429'da `Retry-After` 0..30 sn ise o kadar; başlık yoksa,
     * aralık dışıysa veya diğer hatalarda [retryDelayMs] (varsayılan 1 sn). Üst sınır 30 sn.
     */
    private fun waitBeforeRetryMs(e: Exception): Long {
        val fallback = retryDelayMs.coerceIn(0L, MAX_RETRY_WAIT_MS)
        if (e !is HttpRateLimitException) return fallback
        val seconds = e.retryAfterSeconds ?: return fallback
        return if (seconds in 0L..MAX_RETRY_AFTER_SECONDS) {
            (seconds * 1_000L).coerceAtMost(MAX_RETRY_WAIT_MS)
        } else {
            fallback
        }
    }

    /** Taşıma katmanı hatalarını kullanıcıya anlamlı [WeatherError] türlerine eşler. */
    private fun mapTransportError(e: Exception): Exception = when (e) {
        is HttpTimeoutException -> WeatherException(WeatherError.Timeout)
        is HttpOfflineException -> WeatherException(
            if (isCustomServer) WeatherError.CustomServerUnreachable else WeatherError.Network
        )
        else -> e
    }

    fun buildForecastUrl(
        latitude: Double,
        longitude: Double,
        includeMinutely15: Boolean = true
    ): String {
        require(Coordinates.isValid(latitude, longitude)) { "Geçersiz koordinat" }
        val lat = String.format(Locale.ROOT, "%.4f", latitude)
        val lon = String.format(Locale.ROOT, "%.4f", longitude)
        return buildString {
            append(forecastBaseUrl.trimEnd('/'))
            append("/v1/forecast?latitude=").append(lat)
            append("&longitude=").append(lon)
            append("&current=").append(CURRENT_FIELDS)
            append("&hourly=").append(HOURLY_FIELDS)
            append("&daily=").append(DAILY_FIELDS)
            if (includeMinutely15) append("&minutely_15=").append(MINUTELY_15_FIELDS)
            append("&timezone=auto")
            append("&forecast_days=10")
            // Dünün saatlik verisi + 3 saatlik basınç eğilimi ve "Düne göre" farkı için
            // `past_days=1` istenir (daily 11 gün: dün + 10; hourly 264 saat). `past_hours`
            // kendi sunucuda 217 günlük zaman ekseni/397 KB üretiyordu (P0) — kullanılmaz.
            append("&past_days=").append(PAST_DAYS)
            append("&wind_speed_unit=kmh")
            append("&models=").append(model)
        }
    }

    private fun isMinutely15Unsupported(error: WeatherError): Boolean {
        if (error !is WeatherError.Server || error.code != 400) return false
        val body = error.responseBody ?: return false
        return body.contains("minutely_15", ignoreCase = true)
    }

    fun buildAirQualityUrl(latitude: Double, longitude: Double): String {
        require(Coordinates.isValid(latitude, longitude)) { "Geçersiz koordinat" }
        val lat = String.format(Locale.ROOT, "%.4f", latitude)
        val lon = String.format(Locale.ROOT, "%.4f", longitude)
        return buildString {
            append(airQualityBaseUrl.trimEnd('/'))
            append("/v1/air-quality?latitude=").append(lat)
            append("&longitude=").append(lon)
            append("&current=").append(AIR_QUALITY_FIELDS)
            append("&timezone=auto")
            append("&forecast_days=1")
        }
    }

    /**
     * Şehirler listesi özeti için çoklu koordinat URL'i üretir. Boş liste → "" (istek yok).
     * Koordinatlar `%.4f`, `Locale.ROOT` ile biçimlenir; sıra istenen şehir sırasıyla aynıdır.
     */
    fun buildCitySummariesUrl(cities: List<SavedCity>): String {
        if (cities.isEmpty()) return ""
        val latitudes = cities.joinToString(",") { city ->
            require(Coordinates.isValid(city.latitude, city.longitude)) { "Geçersiz koordinat" }
            String.format(Locale.ROOT, "%.4f", city.latitude)
        }
        val longitudes = cities.joinToString(",") { city ->
            String.format(Locale.ROOT, "%.4f", city.longitude)
        }
        return buildString {
            append(forecastBaseUrl.trimEnd('/'))
            append("/v1/forecast?latitude=").append(latitudes)
            append("&longitude=").append(longitudes)
            append("&current=").append(CITY_SUMMARY_CURRENT_FIELDS)
            append("&daily=").append(CITY_SUMMARY_DAILY_FIELDS)
            append("&timezone=auto")
            append("&forecast_days=1")
            append("&wind_speed_unit=kmh")
            append("&models=").append(model)
        }
    }

    companion object {
        /** Dünün tamamı istenir: daily 11 gün (dün + 10), hourly 264 saat. */
        const val PAST_DAYS = 1

        /** CUSTOM sunucu zaman aşımı profili (`Settings.forecast*TimeoutMs` ile aynı). */
        const val CUSTOM_CONNECT_TIMEOUT_MS = 10_000
        const val CUSTOM_READ_TIMEOUT_MS = 120_000
        const val DEFAULT_CONNECT_TIMEOUT_MS = 20_000
        const val DEFAULT_READ_TIMEOUT_MS = 30_000

        /** CUSTOM otomatik tekrar beklemesi: varsayılan 1 sn, `Retry-After` üst sınırı 30 sn. */
        const val DEFAULT_RETRY_DELAY_MS = 1_000L
        const val MAX_RETRY_AFTER_SECONDS = 30L
        const val MAX_RETRY_WAIT_MS = 30_000L

        const val CITY_SUMMARY_CURRENT_FIELDS = "temperature_2m,weather_code,is_day"
        const val CITY_SUMMARY_DAILY_FIELDS =
            "temperature_2m_max,temperature_2m_min,precipitation_probability_max"

        const val CURRENT_FIELDS =
            "temperature_2m,relative_humidity_2m,apparent_temperature,precipitation," +
                "weather_code,cloud_cover,pressure_msl,wind_speed_10m,wind_gusts_10m," +
                "wind_direction_10m,is_day,dew_point_2m"

        const val HOURLY_FIELDS =
            "temperature_2m,apparent_temperature,precipitation_probability,precipitation,weather_code," +
                "uv_index,relative_humidity_2m,wind_speed_10m,wind_gusts_10m,is_day," +
                "pressure_msl"

        const val DAILY_FIELDS =
            "weather_code,temperature_2m_max,temperature_2m_min,precipitation_sum," +
                "precipitation_probability_max,sunrise,sunset,uv_index_max," +
                "wind_speed_10m_max,wind_gusts_10m_max"

        const val MINUTELY_15_FIELDS =
            "precipitation,precipitation_probability,weather_code"

        const val AIR_QUALITY_FIELDS =
            "european_aqi,pm2_5,pm10,ozone,nitrogen_dioxide,alder_pollen,birch_pollen," +
                "grass_pollen,mugwort_pollen,olive_pollen,ragweed_pollen"
    }
}
