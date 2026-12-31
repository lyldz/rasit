package com.lyldz.rasit

import com.lyldz.rasit.util.WeatherCodes
import com.lyldz.rasit.util.WeatherGlyphKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherCodesTest {

    private fun expectedDescription(code: Int): String = when (code) {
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

    private fun expectedGlyph(code: Int, isDay: Boolean): WeatherGlyphKind = when (code) {
        0 -> if (isDay) WeatherGlyphKind.CLEAR_DAY else WeatherGlyphKind.CLEAR_NIGHT
        1, 2 -> if (isDay) WeatherGlyphKind.PARTLY_CLOUDY else WeatherGlyphKind.PARTLY_CLOUDY_NIGHT
        3 -> WeatherGlyphKind.CLOUDY
        45, 48 -> WeatherGlyphKind.FOG
        51, 53, 55, 61, 63, 65, 80, 81, 82 -> WeatherGlyphKind.RAIN
        // Donan çisenti (56/57) ve donan yağmur (66/67) SLEET; kar sağanağı (86) SNOW.
        56, 57, 66, 67 -> WeatherGlyphKind.SLEET
        71, 73, 75, 77, 85, 86 -> WeatherGlyphKind.SNOW
        95, 96, 99 -> WeatherGlyphKind.THUNDER
        else -> WeatherGlyphKind.CLOUDY
    }

    @Test
    fun describe_coversAllWmoRangesAndUnknownValues() {
        for (code in 0..99) {
            assertEquals("Kod $code açıklaması", expectedDescription(code), WeatherCodes.describe(code))
        }
        assertEquals("Bilinmiyor", WeatherCodes.describe(null))
        assertEquals("Bilinmiyor", WeatherCodes.describe(-1))
        assertEquals("Bilinmiyor", WeatherCodes.describe(100))
        assertEquals("Bilinmiyor", WeatherCodes.describe(1234))
        assertEquals("Bilinmiyor", WeatherCodes.describe(Int.MIN_VALUE))
        assertEquals("Bilinmiyor", WeatherCodes.describe(Int.MAX_VALUE))
    }

    @Test
    fun glyph_coverAllCodesBothDayAndNight() {
        for (code in 0..99) {
            assertEquals("Kod $code gündüz", expectedGlyph(code, isDay = true), WeatherCodes.glyph(code, isDay = true))
            assertEquals("Kod $code gece", expectedGlyph(code, isDay = false), WeatherCodes.glyph(code, isDay = false))
        }
        assertEquals(WeatherGlyphKind.CLOUDY, WeatherCodes.glyph(null, isDay = true))
        assertEquals(WeatherGlyphKind.CLOUDY, WeatherCodes.glyph(null, isDay = false))
        assertEquals(WeatherGlyphKind.CLOUDY, WeatherCodes.glyph(-1, isDay = true))
        assertEquals(WeatherGlyphKind.CLOUDY, WeatherCodes.glyph(100, isDay = false))
        assertEquals(WeatherGlyphKind.CLOUDY, WeatherCodes.glyph(Int.MIN_VALUE, isDay = true))
    }

    @Test
    fun isThunderstorm_matchesInclusiveBoundariesAndNull() {
        assertFalse(WeatherCodes.isThunderstorm(null))
        assertFalse(WeatherCodes.isThunderstorm(Int.MIN_VALUE))
        assertFalse(WeatherCodes.isThunderstorm(94))
        assertTrue(WeatherCodes.isThunderstorm(95))
        assertTrue(WeatherCodes.isThunderstorm(96))
        assertTrue(WeatherCodes.isThunderstorm(97))
        assertTrue(WeatherCodes.isThunderstorm(98))
        assertTrue(WeatherCodes.isThunderstorm(99))
        assertFalse(WeatherCodes.isThunderstorm(100))
        assertFalse(WeatherCodes.isThunderstorm(Int.MAX_VALUE))
    }

    @Test
    fun isHeavyRain_matchesOnly65And82() {
        assertFalse(WeatherCodes.isHeavyRain(null))
        assertFalse(WeatherCodes.isHeavyRain(63))
        assertFalse(WeatherCodes.isHeavyRain(64))
        assertTrue(WeatherCodes.isHeavyRain(65))
        assertFalse(WeatherCodes.isHeavyRain(66))
        assertFalse(WeatherCodes.isHeavyRain(81))
        assertTrue(WeatherCodes.isHeavyRain(82))
        assertFalse(WeatherCodes.isHeavyRain(83))
        assertFalse(WeatherCodes.isHeavyRain(95))
    }

    @Test
    fun freezingRainAndHeavySnowBoundaries() {
        assertFalse(WeatherCodes.isFreezingRain(null))
        // 66 (hafif donan yağmur) ve 67 (kuvvetli donan yağmur) birlikte donan yağmur sayılır.
        assertTrue(WeatherCodes.isFreezingRain(66))
        assertTrue(WeatherCodes.isFreezingRain(67))
        assertFalse(WeatherCodes.isFreezingRain(65))
        assertFalse(WeatherCodes.isFreezingRain(68))

        assertFalse(WeatherCodes.isHeavySnow(null))
        assertFalse(WeatherCodes.isHeavySnow(73))
        assertFalse(WeatherCodes.isHeavySnow(74))
        assertTrue(WeatherCodes.isHeavySnow(75))
        assertFalse(WeatherCodes.isHeavySnow(76))
        assertFalse(WeatherCodes.isHeavySnow(85))
        assertTrue(WeatherCodes.isHeavySnow(86))
        assertFalse(WeatherCodes.isHeavySnow(87))
    }

    @Test
    fun isSevere_equalsThunderstormHeavyRainFreezingRainOrHeavySnowForEveryCode() {
        for (code in -5..120) {
            val expected = WeatherCodes.isThunderstorm(code) ||
                WeatherCodes.isHeavyRain(code) ||
                WeatherCodes.isFreezingRain(code) ||
                WeatherCodes.isHeavySnow(code)
            assertEquals("Kod $code şiddet sınıflandırması", expected, WeatherCodes.isSevere(code))
        }
        assertFalse(WeatherCodes.isSevere(null))
        assertTrue(WeatherCodes.isSevere(65))
        assertTrue(WeatherCodes.isSevere(67))
        assertTrue(WeatherCodes.isSevere(75))
        assertTrue(WeatherCodes.isSevere(82))
        assertTrue(WeatherCodes.isSevere(86))
        assertTrue(WeatherCodes.isSevere(95))
        assertTrue(WeatherCodes.isSevere(96))
        assertTrue(WeatherCodes.isSevere(97))
        assertTrue(WeatherCodes.isSevere(98))
        assertTrue(WeatherCodes.isSevere(99))
        assertFalse(WeatherCodes.isSevere(64))
        assertTrue(WeatherCodes.isSevere(66))
        assertFalse(WeatherCodes.isSevere(74))
        assertFalse(WeatherCodes.isSevere(81))
        assertFalse(WeatherCodes.isSevere(85))
        assertFalse(WeatherCodes.isSevere(94))
        assertFalse(WeatherCodes.isSevere(100))
    }

    @Test
    fun sleetAndSnowShowerGlyphs_areMappedToDedicatedKinds() {
        for (code in listOf(56, 57, 66, 67)) {
            assertEquals("Kod $code SLEET olmalı", WeatherGlyphKind.SLEET, WeatherCodes.glyph(code, isDay = true))
            assertEquals("Kod $code SLEET olmalı", WeatherGlyphKind.SLEET, WeatherCodes.glyph(code, isDay = false))
        }
        for (code in listOf(71, 73, 75, 77, 85, 86)) {
            assertEquals("Kod $code SNOW olmalı", WeatherGlyphKind.SNOW, WeatherCodes.glyph(code, isDay = true))
        }
        // 96/99 dolu ile fırtına olarak THUNDER kalır; SLEET'e düşmez.
        for (code in listOf(95, 96, 99)) {
            assertEquals(WeatherGlyphKind.THUNDER, WeatherCodes.glyph(code, isDay = true))
        }
        // Donan yağmur/çisenti açıklamaları değişmez.
        assertEquals("Donan çisenti", WeatherCodes.describe(56))
        assertEquals("Donan yağmur", WeatherCodes.describe(66))
        assertEquals("Kar sağanağı", WeatherCodes.describe(86))
    }
}
