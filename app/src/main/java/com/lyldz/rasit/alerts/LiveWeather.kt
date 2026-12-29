package com.lyldz.rasit.alerts

import com.lyldz.rasit.data.model.Forecast
import com.lyldz.rasit.data.model.Settings
import com.lyldz.rasit.data.model.TempUnit
import com.lyldz.rasit.data.weather.ForecastSelector
import com.lyldz.rasit.util.TimeFormat
import com.lyldz.rasit.util.Units
import com.lyldz.rasit.util.WeatherCodes
import kotlin.math.roundToInt

/** Canlı hava durumu bildirimi (Android 16+ Canlı Güncellemeler / HyperOS 3 HyperIsland) içeriği. */
data class LiveWeatherContent(
    val title: String,
    val text: String,
    val shortCriticalText: String,
    val progress: Int,
    val progressMax: Int,
    val rainClock: String?,
    val rainProbability: Int?
)

object LiveWeatherFormat {
    const val RAIN_LOOKAHEAD_HOURS = 6
    const val PROGRESS_MAX = 100

    /**
     * Durum çubuğu çipi / HyperIsland hapı için kısa metin: "14°" veya yağış yakınsa "14° · %70".
     */
    fun shortText(temperatureC: Double, tempUnit: TempUnit, rainProbability: Int? = null): String {
        val temp = Units.formatTemp(temperatureC, tempUnit)
        return if (rainProbability != null) "$temp · %$rainProbability" else temp
    }

    fun build(forecast: Forecast, cityName: String, settings: Settings): LiveWeatherContent {
        val current = forecast.current
        val upcoming = ForecastSelector.next24Hours(forecast).take(RAIN_LOOKAHEAD_HOURS)
        val rainHour = upcoming
            .filter { hour ->
                (hour.precipitationMm ?: 0.0) > 0.0 &&
                    (hour.precipitationProbability ?: 0) >= settings.rainThresholdPercent
            }
            .maxByOrNull { it.precipitationProbability ?: 0 }
        val rainClock = rainHour?.let { TimeFormat.formatClock(it.time) }
        val rainProbability = rainHour?.precipitationProbability

        val condition = WeatherCodes.describe(current.weatherCode)
        val title = if (rainClock != null) {
            "$cityName · $condition · Yağış $rainClock"
        } else {
            "$cityName · $condition · Yağış yok"
        }

        val today = ForecastSelector.today(forecast)
        val text = buildString {
            append("Hissedilen ").append(Units.formatTemp(current.apparentTemperatureC, settings.tempUnit))
            if (today?.tempMaxC != null && today.tempMinC != null) {
                append(" · En yüksek ").append(Units.formatTemp(today.tempMaxC, settings.tempUnit))
                append(" / En düşük ").append(Units.formatTemp(today.tempMinC, settings.tempUnit))
            }
            if (rainProbability != null) {
                append(" · Yağış %").append(rainProbability)
            }
        }

        val shortCritical = shortText(current.temperatureC, settings.tempUnit, rainProbability)

        val min = today?.tempMinC ?: current.temperatureC
        val max = today?.tempMaxC ?: current.temperatureC
        val progress = if (max > min) {
            (((current.temperatureC - min) / (max - min)) * 100.0).roundToInt().coerceIn(0, PROGRESS_MAX)
        } else {
            50
        }

        return LiveWeatherContent(
            title = title,
            text = text,
            shortCriticalText = shortCritical,
            progress = progress,
            progressMax = PROGRESS_MAX,
            rainClock = rainClock,
            rainProbability = rainProbability
        )
    }
}
