package com.lyldz.rasit.alerts

import com.lyldz.rasit.data.cache.CacheFreshness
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

    private enum class SevereKind(val priority: Int) {
        THUNDERSTORM(5),
        FREEZING_RAIN(4),
        HEAVY_SNOW(4),
        HEAVY_RAIN(4),
        WIND(2)
    }

    private data class SevereCandidate(
        val kind: SevereKind,
        val time: String,
        val precipitationMm: Double,
        val windGustsKmh: Double
    )

    private val SEVERE_COMPARATOR = compareBy<SevereCandidate> { it.kind.priority }
        .thenBy { it.precipitationMm }
        .thenBy { it.windGustsKmh }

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
            .filter { RainSignal.qualifies(it, settings.rainThresholdPercent) }
            .maxByOrNull { RainSignal.effectiveProbability(it) }
        val peakProbability = rainPeak?.let { RainSignal.effectiveProbability(it) } ?: 0
        if (rainPeak != null) {
            val signature = "rain:${rainPeak.time.take(13)}"
            val cooldownPassed = CacheFreshness.ageMs(state.lastRainAt, now) >= RAIN_COOLDOWN_MS
            if (signature != state.lastRainSignature && cooldownPassed) {
                val peakMm = rainPeak.precipitationMm ?: 0.0
                val peakPrecipText = Units.formatPrecip(peakMm)
                val body = buildString {
                    append("Önümüzdeki $RAIN_LOOKAHEAD_HOURS saatte yağış olasılığı %$peakProbability")
                    if (peakMm > 0.0 && peakPrecipText != "0,0 mm") {
                        append(", beklenen yağış $peakPrecipText")
                    }
                    append(".")
                }
                alerts.add(
                    WeatherAlert(
                        kind = AlertKind.RAIN,
                        title = "Yağış uyarısı: $cityName",
                        body = body,
                        signature = signature
                    )
                )
            }
        }

        if (settings.severeWeatherEnabled) {
            val severeWindow = upcoming.take(SEVERE_LOOKAHEAD_HOURS)
            val candidates = buildList {
                severeCandidate(
                    time = forecast.current.time,
                    code = forecast.current.weatherCode,
                    precipitationMm = forecast.current.precipitationMm,
                    windGustsKmh = forecast.current.windGustsKmh ?: 0.0
                )?.let(::add)
                severeWindow.forEach { hour ->
                    severeCandidate(
                        time = hour.time,
                        code = hour.weatherCode,
                        precipitationMm = hour.precipitationMm ?: 0.0,
                        windGustsKmh = hour.windGustsKmh ?: 0.0
                    )?.let(::add)
                }
            }
            val worst = candidates.maxWithOrNull(SEVERE_COMPARATOR)
            if (worst != null) {
                val signature = "severe:${worst.time.take(13)}"
                val cooldownPassed = CacheFreshness.ageMs(state.lastSevereAt, now) >= SEVERE_COOLDOWN_MS
                if (signature != state.lastSevereSignature && cooldownPassed) {
                    alerts.add(
                        WeatherAlert(
                            kind = AlertKind.SEVERE,
                            title = "Şiddetli hava uyarısı: $cityName",
                            body = "$cityName için önümüzdeki $SEVERE_LOOKAHEAD_HOURS saatte ${severeDetail(worst)}",
                            signature = signature
                        )
                    )
                }
            }
        }
        return alerts
    }

    private fun severeCandidate(
        time: String,
        code: Int?,
        precipitationMm: Double,
        windGustsKmh: Double
    ): SevereCandidate? {
        val kind = when {
            WeatherCodes.isThunderstorm(code) -> SevereKind.THUNDERSTORM
            WeatherCodes.isFreezingRain(code) -> SevereKind.FREEZING_RAIN
            WeatherCodes.isHeavySnow(code) -> SevereKind.HEAVY_SNOW
            WeatherCodes.isHeavyRain(code) || precipitationMm >= HEAVY_PRECIP_MM -> SevereKind.HEAVY_RAIN
            windGustsKmh >= HIGH_GUST_KMH -> SevereKind.WIND
            else -> return null
        }
        return SevereCandidate(kind, time, precipitationMm, windGustsKmh)
    }

    private fun severeDetail(candidate: SevereCandidate): String = when (candidate.kind) {
        SevereKind.THUNDERSTORM -> "gök gürültülü fırtına bekleniyor."
        SevereKind.FREEZING_RAIN -> "donan yağmur bekleniyor."
        SevereKind.HEAVY_SNOW -> "yoğun kar yağışı bekleniyor."
        SevereKind.HEAVY_RAIN -> {
            if (candidate.precipitationMm > 0.0) {
                "kuvvetli yağış bekleniyor (${Units.formatPrecip(candidate.precipitationMm)})."
            } else {
                "kuvvetli yağış bekleniyor."
            }
        }
        SevereKind.WIND -> "kuvvetli rüzgâr hamlesi bekleniyor."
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
