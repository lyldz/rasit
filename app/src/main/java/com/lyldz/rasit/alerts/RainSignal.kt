package com.lyldz.rasit.alerts

import com.lyldz.rasit.data.model.HourlyPoint

/**
 * Yağış sinyali yardımcıları. ECMWF/ICON gibi bazı modeller
 * `precipitation_probability` döndürmediğinde yağış miktarı ve hava kodu yedeği kullanılır.
 */
object RainSignal {
    fun isRainWeatherCode(code: Int?): Boolean = when (code) {
        null -> false
        in 51..67, in 71..82, in 85..86, in 95..99 -> true
        else -> false
    }

    /** Açık olasılık varsa onu; yoksa mm ve hava kodundan güvenli tahmini olasılık döner. */
    fun effectiveProbability(hour: HourlyPoint): Int {
        hour.precipitationProbability?.let { return it.coerceIn(0, 100) }
        val mm = hour.precipitationMm ?: 0.0
        return when {
            mm >= 2.0 -> 80
            mm >= 0.5 -> 65
            mm > 0.0 -> 50
            isRainWeatherCode(hour.weatherCode) -> 50
            else -> 0
        }
    }

    /**
     * Açık olasılık varsa eski davranış korunur (eşik + ölçülebilir yağış).
     * Olasılık yoksa eşik, yağış miktarı veya yağış hava kodu üzerinden değerlendirilir.
     */
    fun qualifies(hour: HourlyPoint, thresholdPercent: Int): Boolean {
        val probability = hour.precipitationProbability
        val mm = hour.precipitationMm ?: 0.0
        return if (probability != null) {
            probability >= thresholdPercent && mm > 0.0
        } else {
            effectiveProbability(hour) >= thresholdPercent && (mm > 0.0 || isRainWeatherCode(hour.weatherCode))
        }
    }
}
