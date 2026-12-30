package com.lyldz.rasit.widget

import com.lyldz.rasit.data.model.TempUnit
import com.lyldz.rasit.util.TimeFormat
import com.lyldz.rasit.util.Units

/** Arduaz & Taş widget paleti (Android Canvas ve Glance için tek kaynak). */
object WidgetPaletteSpec {
    val LIGHT_BACKGROUND: Int = 0xFFF5F4EF.toInt()
    val LIGHT_SURFACE: Int = 0xFFECEAE2.toInt()
    val LIGHT_TEXT: Int = 0xFF17191C.toInt()
    val LIGHT_MUTED: Int = 0xFF535A61.toInt()
    val LIGHT_ACCENT: Int = 0xFF285875.toInt()
    val LIGHT_WARN: Int = 0xFF9A4D0D.toInt()

    val DARK_BACKGROUND: Int = 0xFF000000.toInt()
    val DARK_SURFACE: Int = 0xFF101214.toInt()
    val DARK_TEXT: Int = 0xFFECEBE6.toInt()
    val DARK_MUTED: Int = 0xFF98A1A8.toInt()
    val DARK_ACCENT: Int = 0xFF6BA4C8.toInt()
    val DARK_WARN: Int = 0xFFE59B4C.toInt()
}

/** 6 saatlik eğride tek bir geçerli sıcaklık noktası (0f..1f normalize). */
data class WidgetCurvePoint(
    val slot: Int,
    val xFraction: Float,
    val temperatureFraction: Float
)

data class WidgetRainSummary(
    val maxProbability: Int?,
    val totalPrecipitationMm: Double?,
    val hasRain: Boolean
) {
    val hasData: Boolean
        get() = maxProbability != null || totalPrecipitationMm != null
}

data class WidgetCurveModel(
    val hours: List<WidgetHour>,
    val points: List<WidgetCurvePoint>,
    val rainBars: List<Float?>,
    val rainSummary: WidgetRainSummary,
    val minTempC: Double?,
    val maxTempC: Double?
) {
    /**
     * En az iki ardışık saatlik geçerli sıcaklık noktası yoksa çizilecek anlamlı bir
     * eğri yoktur; veri yetersiz sayılır ve widget boş durum gösterir.
     */
    val hasTemperatureCurve: Boolean
        get() = WidgetCurveMath.contiguousRuns(points)
            .any { it.size >= WidgetCurveMath.MIN_CURVE_POINTS }
}

/**
 * Yeni 4x2 "Saatlik Eğri" widget'ının Android/Compose bağımsız saf hesapları:
 * 6 saatlik veri seçimiyle uyumlu eğri geometrisi, yağış özeti ve çubuk oranları.
 * Tüm oranlar 0f..1f aralığına kenetlenir; sonlu olmayan değerler yok sayılır.
 */
object WidgetCurveMath {
    const val WIDGET_HOURS = 6
    const val MIN_CURVE_POINTS = 2
    const val RAIN_PROBABILITY_THRESHOLD = 10
    const val RAIN_BAR_MIN_MM = 0.0

    fun buildModel(hours: List<WidgetHour>): WidgetCurveModel {
        val safeHours = hours.take(WIDGET_HOURS)
        val temperatures = safeHours.mapNotNull { hour ->
            hour.temperatureC?.takeIf { it.isFinite() }
        }
        val minTemp = temperatures.minOrNull()
        val maxTemp = temperatures.maxOrNull()
        val points = if (minTemp != null && maxTemp != null) {
            val span = maxTemp - minTemp
            safeHours.mapIndexedNotNull { slot, hour ->
                val temperature = hour.temperatureC?.takeIf { it.isFinite() }
                    ?: return@mapIndexedNotNull null
                val fraction = if (span > 0.0 && span.isFinite()) {
                    (((temperature - minTemp) / span).takeIf { it.isFinite() } ?: 0.5)
                        .coerceIn(0.0, 1.0)
                } else {
                    0.5
                }
                WidgetCurvePoint(
                    slot = slot,
                    xFraction = slotXFraction(slot, safeHours.size),
                    temperatureFraction = fraction.toFloat()
                )
            }
        } else {
            emptyList()
        }
        val hasCurve = contiguousRuns(points).any { it.size >= MIN_CURVE_POINTS }
        return WidgetCurveModel(
            hours = safeHours,
            points = points,
            rainBars = rainBarFractions(safeHours),
            rainSummary = rainSummary(safeHours),
            minTempC = if (hasCurve) minTemp else null,
            maxTempC = if (hasCurve) maxTemp else null
        )
    }

    fun slotXFraction(slot: Int, count: Int): Float {
        if (count <= 1) return 0.5f
        return (slot.toFloat() / (count - 1).toFloat()).coerceIn(0f, 1f)
    }

    /**
     * Eğri noktalarını ardışık saat dilimlerine göre parçalara ayırır. Eksik
     * saatte çizgi kesilir; iki ayrı zaman dilimi yanlışlıkla birleştirilmez.
     */
    fun contiguousRuns(points: List<WidgetCurvePoint>): List<List<WidgetCurvePoint>> {
        if (points.isEmpty()) return emptyList()
        val runs = ArrayList<List<WidgetCurvePoint>>()
        var current = ArrayList<WidgetCurvePoint>()
        for (point in points.sortedBy { it.slot }) {
            if (current.isNotEmpty() && point.slot != current.last().slot + 1) {
                runs.add(current)
                current = ArrayList()
            }
            current.add(point)
        }
        if (current.isNotEmpty()) runs.add(current)
        return runs
    }

    fun rainSummary(hours: List<WidgetHour>): WidgetRainSummary {
        val probabilities = hours.mapNotNull { hour ->
            hour.precipitationProbability?.takeIf { it in 0..100 }
        }
        val maxProbability = probabilities.maxOrNull()
        val amounts = hours.mapNotNull { hour ->
            hour.precipitationMm?.takeIf { it.isFinite() && it >= 0.0 }
        }
        val totalMm = if (amounts.isEmpty()) {
            null
        } else {
            amounts.sum().takeIf { it.isFinite() && it >= 0.0 }
        }
        val hasRain = (maxProbability ?: 0) >= RAIN_PROBABILITY_THRESHOLD ||
            (totalMm ?: 0.0) > RAIN_BAR_MIN_MM
        return WidgetRainSummary(
            maxProbability = maxProbability,
            totalPrecipitationMm = totalMm,
            hasRain = hasRain
        )
    }

    /** "Yağış %65 · 1,2 mm", "Yağış yok · %0 · 0,0 mm" veya "Yağış verisi yok". */
    fun rainSummaryText(summary: WidgetRainSummary): String {
        if (!summary.hasData) return "Yağış verisi yok"
        val parts = buildList {
            summary.maxProbability?.let { add("%$it") }
            summary.totalPrecipitationMm?.let { add(Units.formatPrecip(it)) }
        }
        if (parts.isEmpty()) return "Yağış verisi yok"
        val detail = parts.joinToString(" · ")
        return if (summary.hasRain) "Yağış $detail" else "Yağış yok · $detail"
    }

    /**
     * Eğri altındaki yağış çubukları için 0f..1f oranlar. Geçerli olasılık varsa
     * o kullanılır; hiç olasılık yoksa miktar (mm) en yüksek miktara göre normalize
     * edilir. Veri yoksa ilgili dilim `null` döner (çubuk çizilmez).
     */
    fun rainBarFractions(hours: List<WidgetHour>): List<Float?> {
        if (hours.isEmpty()) return emptyList()
        val probabilities = hours.map { hour ->
            hour.precipitationProbability?.takeIf { it in 0..100 }
        }
        if (probabilities.any { it != null }) {
            return probabilities.map { probability ->
                probability?.let { (it / 100f).coerceIn(0f, 1f) }
            }
        }
        val amounts = hours.map { hour ->
            hour.precipitationMm?.takeIf { it.isFinite() && it >= 0.0 }
        }
        val maxAmount = amounts.filterNotNull().maxOrNull() ?: return List(hours.size) { null }
        if (maxAmount <= 0.0) return List(hours.size) { null }
        return amounts.map { amount ->
            amount?.let { (it / maxAmount).coerceIn(0.0, 1.0).toFloat() }
        }
    }

    /** İlk saat "Şimdi", diğerleri "HH:mm"; geçersiz zaman damgası "—". */
    fun formatHourLabel(index: Int, isoTime: String?): String {
        val clock = TimeFormat.formatClock(isoTime)
        return if (index == 0 && clock != "—") "Şimdi" else clock
    }

    fun curveDescription(model: WidgetCurveModel, tempUnit: TempUnit): String {
        val minTemp = model.minTempC
        val maxTemp = model.maxTempC
        val rangeText = when {
            minTemp != null && maxTemp != null && minTemp != maxTemp ->
                "Saatlik sıcaklık eğrisi ${Units.formatTemp(minTemp, tempUnit)} ile ${Units.formatTemp(maxTemp, tempUnit)} arası"
            minTemp != null -> "Saatlik sıcaklık eğrisi ${Units.formatTemp(minTemp, tempUnit)}"
            else -> "Saatlik sıcaklık eğrisi"
        }
        val hourlyText = model.hours.mapIndexedNotNull { index, hour ->
            val temperature = hour.temperatureC?.takeIf { it.isFinite() }
                ?: return@mapIndexedNotNull null
            "${formatHourLabel(index, hour.time)} ${Units.formatTemp(temperature, tempUnit)}"
        }.joinToString(", ")
        return buildString {
            append(rangeText)
            append(". ")
            if (hourlyText.isNotEmpty()) append(hourlyText).append(". ")
            append(rainSummaryText(model.rainSummary)).append(".")
        }
    }
}
