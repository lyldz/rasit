package com.lyldz.rasit

import androidx.compose.ui.graphics.Color
import com.lyldz.rasit.ui.theme.DarkPalette
import com.lyldz.rasit.ui.theme.LightPalette
import com.lyldz.rasit.ui.theme.RasitPalette
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Grafik renklerinin açık tema ve saf OLED koyu tema zeminlerine karşı
 * WCAG kontrast oranlarını ayrı ayrı doğrular:
 * - sıcaklık eğrisi, yağış çubukları ve seçim işaretçisi (sayfa zemini),
 * - haftalık aralık çubuğu ve sıfır aralık işaretçisi (kart yüzeyi).
 */
class ChartContrastTest {

    private fun channelLuminance(channel: Float): Double {
        val c = channel.toDouble()
        return if (c <= 0.03928) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }

    private fun luminance(color: Color): Double =
        0.2126 * channelLuminance(color.red) +
            0.7152 * channelLuminance(color.green) +
            0.0722 * channelLuminance(color.blue)

    private fun contrast(a: Color, b: Color): Double {
        val la = luminance(a)
        val lb = luminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    private fun assertGraphicsAndTextContrast(name: String, palette: RasitPalette) {
        val curveOnBackground = contrast(palette.accent, palette.background)
        val barsOnBackground = contrast(palette.accent, palette.background)
        val markerOnBackground = contrast(palette.text, palette.background)
        val rangeBarOnSurface = contrast(palette.accent, palette.surface)
        val zeroRangeMarkerOnSurface = contrast(palette.text, palette.surface)

        assertTrue(
            "$name: sıcaklık eğrisi kontrastı düşük ($curveOnBackground)",
            curveOnBackground >= 4.5
        )
        assertTrue(
            "$name: yağış çubuğu kontrastı düşük ($barsOnBackground)",
            barsOnBackground >= 4.5
        )
        assertTrue(
            "$name: seçim işaretçisi kontrastı düşük ($markerOnBackground)",
            markerOnBackground >= 4.5
        )
        assertTrue(
            "$name: haftalık aralık çubuğu kontrastı düşük ($rangeBarOnSurface)",
            rangeBarOnSurface >= 4.5
        )
        assertTrue(
            "$name: sıfır aralık işaretçisi kontrastı düşük ($zeroRangeMarkerOnSurface)",
            zeroRangeMarkerOnSurface >= 4.5
        )
    }

    @Test
    fun chartColors_meetContrastOnLightAndOledDarkPalettes() {
        assertGraphicsAndTextContrast("Açık tema", LightPalette)
        assertGraphicsAndTextContrast("OLED koyu tema", DarkPalette)
        // Saf OLED koyu temada zemin gerçekten siyahtır.
        assertTrue(DarkPalette.isDark)
        assertTrue(DarkPalette.background.red == 0f && DarkPalette.background.green == 0f && DarkPalette.background.blue == 0f)
    }
}
