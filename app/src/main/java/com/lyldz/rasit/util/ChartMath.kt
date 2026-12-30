package com.lyldz.rasit.util

import com.lyldz.rasit.data.model.DailyPoint
import kotlin.math.abs

/** Günlük sıcaklık aralığı çubukları için ortak referans ölçek (°C). */
data class DailyRangeScale(
    val minC: Double,
    val maxC: Double
)

/**
 * Tek günün ortak referans ölçeğe göre 0f..1f aralık konumu.
 * [startFraction] == [endFraction] ise gün sıfır aralıklıdır (min == max).
 */
data class DailyRangePosition(
    val startFraction: Float,
    val endFraction: Float,
    val isZeroRange: Boolean
)

/**
 * Saatlik grafik ve haftalık aralık çubukları için Android/Compose bağımsız
 * güvenli geometri hesapları. Tüm oranlar 0f..1f aralığına sınırlanır.
 */
object ChartMath {

    /** Haftalık aralık çubuklarında referans ölçeğe dahil edilen en fazla gün sayısı. */
    const val MAX_WEEKLY_RANGE_DAYS = 10

    fun isValidRange(minC: Double?, maxC: Double?): Boolean =
        minC != null && maxC != null &&
            minC.isFinite() && maxC.isFinite() && minC <= maxC

    /**
     * Görünen günlerin (en fazla [maxDays]) tüm geçerli min/maks çiftlerinden ortak
     * referans ölçeği üretir. Eksik veya geçersiz (min > max, non-finite) çiftler
     * ölçeğe katılmaz; hiç geçerli çift yoksa `null` döner.
     */
    fun dailyRangeScale(
        days: List<DailyPoint>,
        maxDays: Int = MAX_WEEKLY_RANGE_DAYS
    ): DailyRangeScale? {
        val visible = if (maxDays <= 0) emptyList() else days.take(maxDays)
        var min = Double.POSITIVE_INFINITY
        var max = Double.NEGATIVE_INFINITY
        var found = false
        for (day in visible) {
            val low = day.tempMinC
            val high = day.tempMaxC
            if (!isValidRange(low, high)) continue
            found = true
            if (low!! < min) min = low
            if (high!! > max) max = high
        }
        if (!found || !min.isFinite() || !max.isFinite()) return null
        return DailyRangeScale(minC = min, maxC = max)
    }

    /**
     * Günü ortak ölçeğe göre güvenli 0f..1f aralığına yerleştirir. Eksik/geçersiz
     * min/maks çiftinde `null` döner (çubuk alanı boş kalır). Ölçek aralığı sıfırsa
     * işaret 0.5'e (ray ortası) yerleşir. Aşırı büyük değerlerde taşmayı önlemek
     * için oran ölçeğe göre normalize edilerek hesaplanır.
     */
    fun dailyRangePosition(day: DailyPoint, scale: DailyRangeScale?): DailyRangePosition? {
        val low = day.tempMinC
        val high = day.tempMaxC
        if (!isValidRange(low, high)) return null
        val minC = low!!
        val maxC = high!!
        if (scale == null || !scale.minC.isFinite() || !scale.maxC.isFinite() || scale.maxC < scale.minC) {
            return null
        }
        val magnitude = maxOf(abs(scale.minC), abs(scale.maxC))
        val normalizedSpan = if (magnitude > 0.0) {
            (scale.maxC / magnitude) - (scale.minC / magnitude)
        } else {
            0.0
        }
        if (!normalizedSpan.isFinite() || normalizedSpan <= 0.0) {
            return DailyRangePosition(0.5f, 0.5f, isZeroRange = minC == maxC)
        }
        val normalizedMin = scale.minC / magnitude
        val start = ((minC / magnitude - normalizedMin) / normalizedSpan)
            .coerceIn(0.0, 1.0)
            .toFloat()
        val end = ((maxC / magnitude - normalizedMin) / normalizedSpan)
            .coerceIn(0.0, 1.0)
            .toFloat()
        return if (minC == maxC) {
            DailyRangePosition(start, start, isZeroRange = true)
        } else {
            DailyRangePosition(minOf(start, end), maxOf(start, end), isZeroRange = false)
        }
    }

    /**
     * Grafikte tek bir saat diliminin merkez x koordinatı. Sıcaklık eğrisi, yağış
     * çubukları ve seçim işaretçisi bu aynı fonksiyonu kullanarak hizalanır.
     * [index] ondalıklı olabilir (seçim animasyonu); 0..count-1 aralığına sınırlanır.
     */
    fun hourlySlotCenter(index: Float, count: Int, width: Float): Float {
        if (count <= 0 || width <= 0f || !width.isFinite() || !index.isFinite()) return 0f
        val clampedIndex = index.coerceIn(0f, (count - 1).toFloat())
        return ((clampedIndex + 0.5f) / count.toFloat()) * width
    }

    /**
     * Dokunma/parmak x koordinatını en yakın saat dilimi indeksine eşler.
     * Sınır dışındaki ve geçersiz koordinatlar 0..count-1 aralığına kilitlenir.
     */
    fun nearestHourIndex(x: Float, count: Int, width: Float): Int {
        if (count <= 0) return 0
        if (width <= 0f || !width.isFinite() || !x.isFinite()) return 0
        val slot = width / count.toFloat()
        if (slot <= 0f || !slot.isFinite()) return 0
        return (x / slot).toInt().coerceIn(0, count - 1)
    }

    /**
     * Değerin [minY]..[maxY] aralığındaki 0f..1f oranı (0 = min, 1 = max).
     * Eksik/geçersiz değer veya sıfır aralıkta güvenli biçimde 0.5 döner.
     */
    fun valueFraction(value: Double?, minY: Double, maxY: Double): Float {
        if (value == null || !value.isFinite()) return 0.5f
        val span = maxY - minY
        if (!minY.isFinite() || !maxY.isFinite() || !span.isFinite() || span <= 0.0) return 0.5f
        return ((value - minY) / span).coerceIn(0.0, 1.0).toFloat()
    }

    /**
     * Değeri [minY]..[maxY] arasından [top]..[bottom] piksel aralığına eşler.
     * Geçersiz değer veya sıfır aralıkta güvenli biçimde dikey ortaya (0.5) düşer.
     */
    fun valueToY(value: Double, minY: Double, maxY: Double, top: Float, bottom: Float): Float {
        val fraction = valueFraction(value, minY, maxY).toDouble()
        return top + (1.0 - fraction).toFloat() * (bottom - top)
    }
}
