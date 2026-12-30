package com.lyldz.rasit.data.weather

import com.lyldz.rasit.data.model.AirQuality
import com.lyldz.rasit.data.model.Forecast
import com.lyldz.rasit.data.model.Settings
import com.lyldz.rasit.data.model.WeatherDataSource
import com.lyldz.rasit.data.model.WeatherError
import com.lyldz.rasit.data.model.WeatherException
import com.lyldz.rasit.util.Coordinates
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Open-Meteo uyumlu sunucuya (varsayılan: api.open-meteo.com, istenirse özel HTTPS sunucu)
 * bağlanan veri kaynağı.
 */
class OpenMeteoWeatherDataSource(
    private val forecastBaseUrl: String,
    private val airQualityBaseUrl: String,
    private val model: String,
    private val http: HttpJsonClient = HttpJsonClient(),
    private val now: () -> Long = System::currentTimeMillis
) : WeatherDataSource {

    constructor(settings: Settings, http: HttpJsonClient = HttpJsonClient()) : this(
        forecastBaseUrl = settings.forecastBaseUrl(),
        airQualityBaseUrl = settings.airQualityBaseUrl(),
        model = settings.model.apiValue,
        http = http
    )

    override suspend fun fetchForecast(latitude: Double, longitude: Double): Forecast =
        withContext(Dispatchers.IO) {
            val body = try {
                http.get(buildForecastUrl(latitude, longitude, includeMinutely15 = true))
            } catch (e: WeatherException) {
                if (isMinutely15Unsupported(e.error)) {
                    // Yalnız sunucu minutely_15 parametresini açıkça reddettiğinde bir kez
                    // saatlik/dakikalık olmayan pencereyle yeniden iste. Ağ/timeout/5xx
                    // hataları mevcut akışa bırakılır.
                    http.get(buildForecastUrl(latitude, longitude, includeMinutely15 = false))
                } else {
                    throw e
                }
            }
            OpenMeteoParser.parseForecast(body, now())
        }

    override suspend fun fetchAirQuality(latitude: Double, longitude: Double): AirQuality =
        withContext(Dispatchers.IO) {
            val body = http.get(buildAirQualityUrl(latitude, longitude))
            OpenMeteoParser.parseAirQuality(body)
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
            // 3 saatlik basınç eğilimi günün ilk saatlerinde de hesaplanabilsin diye
            // önceki 3 saatlik dilim istenir (Open-Meteo standart `past_hours` parametresi).
            append("&past_hours=").append(PAST_HOURS)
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

    companion object {
        /** Basınç eğilimi penceresi (3 saat) kadar geçmiş saat istenir. */
        const val PAST_HOURS = 3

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
