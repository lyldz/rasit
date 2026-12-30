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

/** Radar ekranındaki metin/uyarı renklerinin açık (Taş) ve koyu (Arduaz) tema kontrastı. */
class RadarThemeContrastTest {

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

    private fun assertRadarContrast(name: String, palette: RasitPalette) {
        listOf(
            "muted/background" to contrast(palette.muted, palette.background),
            "muted/surface" to contrast(palette.muted, palette.surface),
            "text/background" to contrast(palette.text, palette.background),
            "text/surface" to contrast(palette.text, palette.surface),
            "warn/background" to contrast(palette.warn, palette.background),
            "warn/surface" to contrast(palette.warn, palette.surface)
        ).forEach { (pair, ratio) ->
            assertTrue("$name $pair kontrastı düşük ($ratio)", ratio >= 4.5)
        }
    }

    @Test
    fun radarColors_meetContrastOnLightAndDarkThemes() {
        assertRadarContrast("Açık tema (Taş)", LightPalette)
        assertRadarContrast("Koyu tema (Arduaz)", DarkPalette)
    }
}
