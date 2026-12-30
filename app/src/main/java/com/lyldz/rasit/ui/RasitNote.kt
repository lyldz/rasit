package com.lyldz.rasit.ui

import com.lyldz.rasit.alerts.RainSignal
import com.lyldz.rasit.data.model.Forecast
import com.lyldz.rasit.data.model.Settings
import com.lyldz.rasit.data.model.TempUnit
import com.lyldz.rasit.data.weather.ForecastSelector
import com.lyldz.rasit.util.TimeFormat
import com.lyldz.rasit.util.Units
import kotlin.math.ln

/** Rasıt Notu'nun kural türü ve öncelik puanı (büyük puan önce gelir). */
enum class RasitNoteKind(val priority: Int) {
    FROST(100),
    WIND_GUST(80),
    RAIN(60),
    TEMP_SWING(40)
}

/** Hero altında gösterilen tek satırlık bağlamsal özet. */
data class RasitNote(
    val kind: RasitNoteKind,
    val text: String
) {
    val priority: Int get() = kind.priority
}

/**
 * Tamamen yerel, kural tabanlı Rasıt Notu motoru.
 *
 * Öncelik sırası: don/kırağı (100) → sert rüzgâr hamlesi (80) → yaklaşan yağış (60) →
 * yüksek gün içi sıcaklık farkı (40). Hiçbir kural tetiklenmezse veya yeterli geçerli
 * veri yoksa [evaluate] `null` döner; UI bu durumda satırı tamamen gizler.
 */
object RasitNoteEngine {
    const val FROST_HARD_MAX_C: Double = 0.0
    const val FROST_MARGINAL_MAX_C: Double = 2.0
    const val FROST_APPARENT_MAX_C: Double = 0.0
    const val FROST_DEW_POINT_MAX_C: Double = 0.0
    const val FROST_HUMIDITY_MIN: Int = 80
    const val WIND_GUST_THRESHOLD_KMH: Double = 55.0
    const val WIND_LOOKAHEAD_HOURS: Int = 12
    const val TEMP_SWING_THRESHOLD_C: Double = 12.0

    private data class ColdCandidate(
        val temperatureC: Double,
        val apparentC: Double?,
        val humidityPercent: Int?,
        val dewPointC: Double?,
        val time: String?
    )

    private data class GustCandidate(val gustKmh: Double, val time: String?)

    fun evaluate(
        forecast: Forecast,
        settings: Settings = Settings(),
        nowEpochMillis: Long = forecast.fetchedAt
    ): RasitNote? = evaluateAll(forecast, settings, nowEpochMillis).firstOrNull()

    /** Tetiklenen tüm notları öncelik sırasına göre döner; veri yoksa boş liste. */
    fun evaluateAll(
        forecast: Forecast,
        settings: Settings = Settings(),
        nowEpochMillis: Long = forecast.fetchedAt
    ): List<RasitNote> = buildList {
        frostNote(forecast, settings)?.let(::add)
        windGustNote(forecast, settings)?.let(::add)
        rainNote(forecast, settings, nowEpochMillis)?.let(::add)
        tempSwingNote(forecast, settings)?.let(::add)
    }.sortedByDescending { it.priority }

    private fun frostNote(forecast: Forecast, settings: Settings): RasitNote? {
        val current = forecast.current
        val candidates = ArrayList<ColdCandidate>()
        if (current.temperatureC.isFinite()) {
            val humidity = current.humidityPercent?.takeIf { it in 0..100 }
            val dewPoint = current.dewPointC?.takeIf { it.isFinite() }
                ?: dewPointFrom(current.temperatureC, humidity)
            candidates.add(
                ColdCandidate(
                    temperatureC = current.temperatureC,
                    apparentC = current.apparentTemperatureC.takeIf { it.isFinite() },
                    humidityPercent = humidity,
                    dewPointC = dewPoint,
                    time = current.time.takeIf(String::isNotBlank)
                )
            )
        }
        ForecastSelector.next24Hours(forecast).forEach { hour ->
            val temp = hour.temperatureC?.takeIf { it.isFinite() } ?: return@forEach
            val humidity = hour.humidityPercent?.takeIf { it in 0..100 }
            candidates.add(
                ColdCandidate(
                    temperatureC = temp,
                    apparentC = null,
                    humidityPercent = humidity,
                    dewPointC = dewPointFrom(temp, humidity),
                    time = hour.time.takeIf(String::isNotBlank)
                )
            )
        }
        ForecastSelector.today(forecast)?.tempMinC?.takeIf { it.isFinite() }?.let { minTemp ->
            // Günlük minimumda nem/çiy noktası yok: yalnız donma noktası ve altı kesin don sayılır.
            candidates.add(ColdCandidate(minTemp, null, null, null, null))
        }

        val coldest = candidates.filter(::isFrostRisk).minByOrNull { it.temperatureC } ?: return null
        val apparent = coldest.apparentC?.takeIf { it <= coldest.temperatureC - 2.0 }
        val text = buildString {
            append("Don/kırağı riski · en düşük ")
            append(Units.formatTemp(coldest.temperatureC, settings.tempUnit))
            if (apparent != null) {
                append(" · hissedilen ")
                append(Units.formatTemp(apparent, settings.tempUnit))
            }
        }
        return RasitNote(RasitNoteKind.FROST, text)
    }

    /**
     * Kesin don: sıcaklık ≤ 0 °C. Sınırda don/kırağı: 0–2 °C arasında hissedilen ≤ 0 °C,
     * nem ≥ %80 veya çiy noktası ≤ 0 °C koşullarından biri sağlanıyorsa tetiklenir.
     */
    private fun isFrostRisk(candidate: ColdCandidate): Boolean {
        val temp = candidate.temperatureC
        if (temp <= FROST_HARD_MAX_C) return true
        if (temp > FROST_MARGINAL_MAX_C) return false
        val apparent = candidate.apparentC
        return (apparent != null && apparent <= FROST_APPARENT_MAX_C) ||
            (candidate.humidityPercent != null && candidate.humidityPercent >= FROST_HUMIDITY_MIN) ||
            (candidate.dewPointC != null && candidate.dewPointC <= FROST_DEW_POINT_MAX_C)
    }

    /** Saatlik noktalarda çiy noktası yoksa Magnus formülüyle türetir. */
    private fun dewPointFrom(tempC: Double, humidityPercent: Int?): Double? {
        val rh = humidityPercent?.takeIf { it in 1..100 } ?: return null
        if (!tempC.isFinite()) return null
        val gamma = ln(rh / 100.0) + 17.62 * tempC / (243.12 + tempC)
        return (243.12 * gamma / (17.62 - gamma)).takeIf { it.isFinite() }
    }

    private fun windGustNote(forecast: Forecast, settings: Settings): RasitNote? {
        val candidates = ArrayList<GustCandidate>(1 + WIND_LOOKAHEAD_HOURS)
        forecast.current.windGustsKmh?.takeIf { it.isFinite() && it >= 0.0 }?.let {
            candidates.add(GustCandidate(it, forecast.current.time.takeIf(String::isNotBlank)))
        }
        ForecastSelector.next24Hours(forecast)
            .take(WIND_LOOKAHEAD_HOURS)
            .forEach { hour ->
                hour.windGustsKmh?.takeIf { it.isFinite() && it >= 0.0 }?.let {
                    candidates.add(GustCandidate(it, hour.time.takeIf(String::isNotBlank)))
                }
            }
        val peak = candidates.maxByOrNull { it.gustKmh } ?: return null
        if (peak.gustKmh < WIND_GUST_THRESHOLD_KMH) return null
        val clock = peak.time?.let { TimeFormat.formatClock(it) }?.takeIf { it != "—" }
        val text = buildString {
            append("Sert rüzgâr hamlesi · ")
            append(Units.formatWind(peak.gustKmh, settings.windUnit))
            if (clock != null) append(" (").append(clock).append(")")
        }
        return RasitNote(RasitNoteKind.WIND_GUST, text)
    }

    private fun rainNote(forecast: Forecast, settings: Settings, nowEpochMillis: Long): RasitNote? {
        val signal = RainSignal.compute(forecast, settings, nowEpochMillis, cityName = "") ?: return null
        if (!signal.isRainExpected) return null
        val parts = ArrayList<String>(4)
        parts.add("Yaklaşan yağış")
        val clock = signal.startTime?.let { TimeFormat.formatClock(it) }?.takeIf { it != "—" }
        if (clock != null) parts.add(clock)
        signal.probabilityPercent?.let { parts.add("%$it") }
        signal.totalPrecipitationMm?.takeIf { it.isFinite() && it > 0.0 }?.let {
            parts.add(Units.formatPrecip(it))
        }
        return RasitNote(RasitNoteKind.RAIN, parts.joinToString(" · "))
    }

    private fun tempSwingNote(forecast: Forecast, settings: Settings): RasitNote? {
        val today = ForecastSelector.today(forecast) ?: return null
        val min = today.tempMinC?.takeIf { it.isFinite() } ?: return null
        val max = today.tempMaxC?.takeIf { it.isFinite() } ?: return null
        if (max < min) return null
        val diff = max - min
        if (!diff.isFinite() || diff < TEMP_SWING_THRESHOLD_C) return null
        val diffValue = when (settings.tempUnit) {
            TempUnit.CELSIUS -> diff
            TempUnit.FAHRENHEIT -> diff * 9.0 / 5.0
        }
        return RasitNote(
            kind = RasitNoteKind.TEMP_SWING,
            text = "Gün içi sıcaklık farkı ${Units.formatNumber(diffValue, 0)}° · katmanlı giyinin"
        )
    }
}
