package com.lyldz.rasit.alerts

import com.lyldz.rasit.data.model.Forecast
import com.lyldz.rasit.data.model.Settings
import com.lyldz.rasit.data.weather.ForecastSelector
import com.lyldz.rasit.util.Units
import com.lyldz.rasit.util.WeatherCodes

enum class AlertKind { RAIN, SEVERE }

data class WeatherAlert(
    val kind: AlertKind,
    val title: String,
    val body: String,
    val signature: String
)

data class AlertState(
    val lastRainAt: Long = 0L,
    val lastRainSignature: String? = null,
    val lastSevereAt: Long = 0L,
    val lastSevereSignature: String? = null
)

/**
 * Yağmur olasılığı ve şiddetli hava eşiklerini değerlendirir.
 * Aynı olay ve bekleme süresi içinde tekrar bildirim üretmez (spam koruması).
 */
object WeatherAlertEvaluator {
    const val RAIN_COOLDOWN_MS: Long = 3L * 60L * 60L * 1000L
    const val SEVERE_COOLDOWN_MS: Long = 6L * 60L * 60L * 1000L
    const val RAIN_LOOKAHEAD_HOURS: Int = 6
    const val SEVERE_LOOKAHEAD_HOURS: Int = 12
    const val HEAVY_PRECIP_MM: Double = 10.0
    const val HIGH_GUST_KMH: Double = 55.0

    fun evaluate(
        forecast: Forecast,
        settings: Settings,
        state: AlertState,
        now: Long,
        cityName: String
    ): List<WeatherAlert> {
        if (!settings.notificationsEnabled) return emptyList()
        val upcoming = ForecastSelector.next24Hours(forecast)
        val alerts = ArrayList<WeatherAlert>(2)

        val rainWindow = upcoming.take(RAIN_LOOKAHEAD_HOURS)
        val rainPeak = rainWindow
            .filter { (it.precipitationMm ?: 0.0) > 0.0 }
            .maxByOrNull { it.precipitationProbability ?: 0 }
        val peakProbability = rainPeak?.precipitationProbability ?: 0
        if (rainPeak != null && peakProbability >= settings.rainThresholdPercent) {
            val maxPrecip = rainWindow.maxOfOrNull { it.precipitationMm ?: 0.0 } ?: 0.0
            val signature = "rain:${rainPeak.time.take(13)}"
            val cooldownPassed = now - state.lastRainAt >= RAIN_COOLDOWN_MS
            if (signature != state.lastRainSignature && cooldownPassed) {
                alerts.add(
                    WeatherAlert(
                        kind = AlertKind.RAIN,
                        title = "Yağış uyarısı: $cityName",
                        body = "Önümüzdeki $RAIN_LOOKAHEAD_HOURS saatte yağış olasılığı %$peakProbability, " +
                            "beklenen yağış ${Units.formatPrecip(maxPrecip)}.",
                        signature = signature
                    )
                )
            }
        }

        if (settings.severeWeatherEnabled) {
            val severeWindow = upcoming.take(SEVERE_LOOKAHEAD_HOURS)
            val severeHour = severeWindow.firstOrNull { hour ->
                WeatherCodes.isSevere(hour.weatherCode) ||
                    (hour.precipitationMm ?: 0.0) >= HEAVY_PRECIP_MM ||
                    (hour.windGustsKmh ?: 0.0) >= HIGH_GUST_KMH
            }
            val currentSevere = WeatherCodes.isSevere(forecast.current.weatherCode) ||
                (forecast.current.windGustsKmh ?: 0.0) >= HIGH_GUST_KMH
            if (severeHour != null || currentSevere) {
                val signature = "severe:${(severeHour?.time ?: forecast.current.time).take(13)}"
                val cooldownPassed = now - state.lastSevereAt >= SEVERE_COOLDOWN_MS
                if (signature != state.lastSevereSignature && cooldownPassed) {
                    val detail = when {
                        WeatherCodes.isSevere(severeHour?.weatherCode) ||
                            WeatherCodes.isSevere(forecast.current.weatherCode) ->
                            "gök gürültülü fırtına bekleniyor."
                        (severeHour?.precipitationMm ?: 0.0) >= HEAVY_PRECIP_MM ->
                            "kuvvetli yağış bekleniyor (${Units.formatPrecip(severeHour?.precipitationMm)})."
                        else -> "kuvvetli rüzgâr hamlesi bekleniyor."
                    }
                    alerts.add(
                        WeatherAlert(
                            kind = AlertKind.SEVERE,
                            title = "Şiddetli hava uyarısı: $cityName",
                            body = "$cityName için önümüzdeki $SEVERE_LOOKAHEAD_HOURS saatte $detail",
                            signature = signature
                        )
                    )
                }
            }
        }
        return alerts
    }

    fun advanceState(state: AlertState, alerts: List<WeatherAlert>, now: Long): AlertState {
        var next = state
        for (alert in alerts) {
            next = when (alert.kind) {
                AlertKind.RAIN -> next.copy(lastRainAt = now, lastRainSignature = alert.signature)
                AlertKind.SEVERE -> next.copy(lastSevereAt = now, lastSevereSignature = alert.signature)
            }
        }
        return next
    }
}
