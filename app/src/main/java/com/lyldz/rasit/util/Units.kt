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
        if (!value.isFinite()) return "—"
        val formatted = String.format(Locale.ROOT, "%.${decimals}f", value)
        val normalized = if (formatted.startsWith("-") &&
            formatted.drop(1).all { it == '0' || it == '.' || it == ',' }
        ) {
            formatted.drop(1)
        } else {
            formatted
        }
        return normalized.replace('.', ',')
    }

    /** "7°" biçiminde sıcaklık. */
    fun formatTemp(celsius: Double?, unit: TempUnit, decimals: Int = 0): String {
        if (celsius == null || !celsius.isFinite()) return "—"
        val converted = convertTemp(celsius, unit)
        if (!converted.isFinite()) return "—"
        return "${formatNumber(converted, decimals)}°"
    }

    fun formatTempRange(minC: Double?, maxC: Double?, unit: TempUnit): String {
        if (minC == null && maxC == null) return "—"
        val min = formatTemp(minC, unit)
        val max = formatTemp(maxC, unit)
        return "$min / $max"
    }

    fun formatWind(kmh: Double?, unit: WindUnit): String {
        if (kmh == null || !kmh.isFinite()) return "—"
        return when (unit) {
            WindUnit.KMH -> "${formatNumber(kmh, 0)} km/sa"
            WindUnit.MS -> "${formatNumber(kmh / 3.6, 1)} m/s"
        }
    }

    fun formatWindNumber(kmh: Double?, unit: WindUnit): String {
        if (kmh == null || !kmh.isFinite()) return "—"
        return when (unit) {
            WindUnit.KMH -> formatNumber(kmh, 0)
            WindUnit.MS -> formatNumber(kmh / 3.6, 1)
        }
    }

    fun windUnitLabel(unit: WindUnit): String = unit.label

    fun formatPrecip(mm: Double?): String =
        if (mm == null || !mm.isFinite()) "—" else "${formatNumber(mm, 1)} mm"

    fun formatHumidity(percent: Int?): String = if (percent == null) "—" else "%$percent"

    fun formatPressure(hpa: Double?): String =
        if (hpa == null || !hpa.isFinite()) "—" else "${formatNumber(hpa, 0)} hPa"

    fun formatUv(uv: Double?): String =
        if (uv == null || !uv.isFinite()) "—" else formatNumber(uv, 1)

    fun uvCategory(uv: Double?): String = when {
        uv == null || !uv.isFinite() -> "Veri yok"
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
        if (value == null || !value.isFinite()) "—" else "${formatNumber(value, 1)} µg/m³"

    /**
     * Polen derişimi: "12 tane/m³", "3,2 tane/m³". 0,05–9,95 arası değerler tek ondalıkla
     * yazılır; böylece 0,4 gibi küçük bir ölçüm "0 tane/m³" diye yanlış sıfırlanmaz.
     * Tam sıfır (-0,0 dahil) korunur: "0 tane/m³" (mevcut sözleşme testi).
     */
    fun formatPollen(value: Double?): String {
        if (value == null || !value.isFinite()) return "—"
        if (value == 0.0) return "0 tane/m³"
        val magnitude = kotlin.math.abs(value)
        val decimals = if (magnitude < 10.0) 1 else 0
        return "${formatNumber(value, decimals)} tane/m³"
    }

    /** Süreyi "9 sa 15 dk" biçiminde yazar; geçersiz/negatif sürede "—" döner. */
    fun formatDayLength(minutes: Int?): String {
        if (minutes == null || minutes <= 0) return "—"
        val hours = minutes / 60
        val remaining = minutes % 60
        return when {
            hours == 0 -> "$remaining dk"
            remaining == 0 -> "$hours sa"
            else -> "$hours sa $remaining dk"
        }
    }
}
