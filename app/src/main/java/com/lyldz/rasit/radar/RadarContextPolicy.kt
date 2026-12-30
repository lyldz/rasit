package com.lyldz.rasit.radar

import com.lyldz.rasit.alerts.RainSignal
import com.lyldz.rasit.data.cache.CacheFreshness
import com.lyldz.rasit.util.TimeFormat
import com.lyldz.rasit.util.Units

/**
 * Issue #9 ile eklenen ortak [RainSignal] sonucunu radar ekranındaki kısa
 * "Tahmin: ..." bağlam satırına dönüştürür.
 *
 * Bu satır geçmiş radar zaman çizelgesinin parçası değildir; ayrı bir bağlam
 * satırıdır. Veri yoksa, sinyal hesaplanamadıysa veya tahmin bayatsa `null` döner
 * ve UI satırı tamamen gizler. Olasılık yoksa yüzde uydurulmaz.
 */
object RadarContextPolicy {

    fun rainSummary(
        signal: RainSignal?,
        nowEpochMs: Long = System.currentTimeMillis()
    ): String? {
        if (signal == null || signal.isStale) return null
        if (CacheFreshness.isStale(signal.fetchedAt, nowEpochMs)) return null
        if (!signal.isRainExpected) {
            return "Tahmin: Önümüzdeki 2 saatte yağış beklenmiyor"
        }
        val clock = signal.startTime
            ?.let { TimeFormat.formatClock(it) }
            ?.takeIf { it != "—" }
        val details = buildList {
            if (clock != null) {
                add("$clock civarı ${signal.rainType}")
            } else {
                add("Önümüzdeki 2 saatte ${signal.rainType} bekleniyor")
            }
            signal.probabilityPercent?.let { add("%$it") }
            signal.totalPrecipitationMm
                ?.takeIf { it.isFinite() && it > 0.0 }
                ?.let { add(Units.formatPrecip(it)) }
        }
        return "Tahmin: " + details.joinToString(" · ")
    }
}
