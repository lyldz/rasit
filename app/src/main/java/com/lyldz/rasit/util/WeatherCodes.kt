package com.lyldz.rasit.util

enum class WeatherGlyphKind {
    CLEAR_DAY,
    CLEAR_NIGHT,
    PARTLY_CLOUDY,
    PARTLY_CLOUDY_NIGHT,
    CLOUDY,
    FOG,
    RAIN,
    SLEET,
    SNOW,
    THUNDER
}

object WeatherCodes {

    fun describe(code: Int?): String = when (code) {
        null -> "Bilinmiyor"
        0 -> "Açık"
        1 -> "Az bulutlu"
        2 -> "Parçalı bulutlu"
        3 -> "Kapalı"
        45, 48 -> "Sisli"
        51, 53, 55 -> "Çisenti"
        56, 57 -> "Donan çisenti"
        61 -> "Hafif yağmurlu"
        63 -> "Yağmurlu"
        65 -> "Şiddetli yağmurlu"
        66, 67 -> "Donan yağmur"
        71, 73, 75, 77 -> "Kar yağışlı"
        80 -> "Hafif sağanak"
        81 -> "Sağanak yağış"
        82 -> "Şiddetli sağanak"
        85, 86 -> "Kar sağanağı"
        95 -> "Gök gürültülü fırtına"
        96, 99 -> "Dolu ile fırtına"
        else -> "Bilinmiyor"
    }

    fun glyph(code: Int?, isDay: Boolean): WeatherGlyphKind = when (code) {
        0 -> if (isDay) WeatherGlyphKind.CLEAR_DAY else WeatherGlyphKind.CLEAR_NIGHT
        1, 2 -> if (isDay) WeatherGlyphKind.PARTLY_CLOUDY else WeatherGlyphKind.PARTLY_CLOUDY_NIGHT
        3 -> WeatherGlyphKind.CLOUDY
        45, 48 -> WeatherGlyphKind.FOG
        51, 53, 55, 56, 57, 61, 63, 65, 66, 67, 80, 81, 82 -> WeatherGlyphKind.RAIN
        71, 73, 75, 77, 85 -> WeatherGlyphKind.SNOW
        86 -> WeatherGlyphKind.SNOW
        95, 96, 99 -> WeatherGlyphKind.THUNDER
        else -> WeatherGlyphKind.CLOUDY
    }

    /** Fırtına veya vatandaşı uyarmayı gerektiren ağır hava koşulları. */
    fun isSevere(code: Int?): Boolean = when (code) {
        null -> false
        in 95..99 -> true
        65, 67, 75, 82, 86 -> true
        else -> false
    }
}
