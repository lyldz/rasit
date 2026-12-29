package com.lyldz.rasit.util

import com.lyldz.rasit.data.model.TempUnit
import com.lyldz.rasit.data.model.WindUnit
import java.util.Locale

object Units {

    fun convertTemp(celsius: Double, unit: TempUnit): Double = when (unit) {
        TempUnit.CELSIUS -> celsius
        TempUnit.FAHRENHEIT -> celsius * 9.0 / 5.0 + 32.0
    }

    fun formatNumber(value: Double, decimals: Int = 0): String {
        if (value.isNaN() || value.isInfinite()) return "—"
        return String.format(Locale.ROOT, "%.${decimals}f", value).replace('.', ',')
    }

    /** "7°" biçiminde sıcaklık. */
    fun formatTemp(celsius: Double?, unit: TempUnit, decimals: Int = 0): String {
        if (celsius == null || celsius.isNaN()) return "—"
        val converted = convertTemp(celsius, unit)
        val rounded = forDisplay(converted, decimals)
        return "${formatNumber(rounded, decimals)}°"
    }

    fun formatTempRange(minC: Double?, maxC: Double?, unit: TempUnit): String {
        if (minC == null && maxC == null) return "—"
        val min = formatTemp(minC, unit)
        val max = formatTemp(maxC, unit)
        return "$min / $max"
    }

    fun formatWind(kmh: Double?, unit: WindUnit): String {
        if (kmh == null || kmh.isNaN()) return "—"
        return when (unit) {
            WindUnit.KMH -> "${formatNumber(kmh, 0)} km/sa"
            WindUnit.MS -> "${formatNumber(kmh / 3.6, 1)} m/s"
        }
    }

    fun formatWindNumber(kmh: Double?, unit: WindUnit): String {
        if (kmh == null || kmh.isNaN()) return "—"
        return when (unit) {
            WindUnit.KMH -> formatNumber(kmh, 0)
            WindUnit.MS -> formatNumber(kmh / 3.6, 1)
        }
    }

    fun windUnitLabel(unit: WindUnit): String = unit.label

    fun formatPrecip(mm: Double?): String =
        if (mm == null || mm.isNaN()) "—" else "${formatNumber(mm, 1)} mm"

    fun formatHumidity(percent: Int?): String = if (percent == null) "—" else "%$percent"

    fun formatPressure(hpa: Double?): String =
        if (hpa == null || hpa.isNaN()) "—" else "${formatNumber(hpa, 0)} hPa"

    fun formatUv(uv: Double?): String =
        if (uv == null || uv.isNaN()) "—" else formatNumber(uv, 1)

    fun uvCategory(uv: Double?): String = when {
        uv == null -> "Veri yok"
        uv < 3 -> "Düşük"
        uv < 6 -> "Orta"
        uv < 8 -> "Yüksek"
        uv < 11 -> "Çok yüksek"
        else -> "Aşırı"
    }

    fun formatPercentage(percent: Int?): String = if (percent == null) "—" else "%$percent"

    fun aqiCategory(aqi: Int?): String = when {
        aqi == null -> "Veri yok"
        aqi <= 20 -> "İyi"
        aqi <= 40 -> "Makul"
        aqi <= 60 -> "Orta"
        aqi <= 80 -> "Kötü"
        aqi <= 100 -> "Çok kötü"
        else -> "Aşırı kötü"
    }

    fun formatConcentration(value: Double?): String =
        if (value == null || value.isNaN()) "—" else "${formatNumber(value, 1)} µg/m³"

    fun formatPollen(value: Double?): String =
        if (value == null || value.isNaN()) "—" else "${formatNumber(value, 0)} tane/m³"

    private fun forDisplay(value: Double, decimals: Int): Double {
        // -0,0 görünümünü engelle.
        val rounded = Math.round(value * pow10(decimals)) / pow10(decimals)
        return if (rounded == 0.0) 0.0 else rounded
    }

    private fun pow10(exp: Int): Double {
        var result = 1.0
        repeat(exp) { result *= 10.0 }
        return result
    }
}
