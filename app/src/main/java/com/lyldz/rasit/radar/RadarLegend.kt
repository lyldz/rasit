package com.lyldz.rasit.radar

import androidx.compose.ui.graphics.Color

/** Yağış şiddeti lejandının tek öğesi. */
data class RadarLegendItem(
    val label: String,
    /** RainViewer Universal Blue (şema 2) renk tablosundan alınan temsili renk. */
    val color: Color
)

/**
 * RainViewer Universal Blue (renk şeması 2) kısa yağış şiddeti lejandı.
 *
 * Renkler RainViewer'ın resmi `rainviewer_api_colors_table.csv` tablosundaki
 * Universal Blue sütunuyla tutarlıdır:
 * - Hafif: dBZ 20 `#00A3E0`
 * - Orta: dBZ 35 `#FFEE00`
 * - Kuvvetli: dBZ 50 `#C10000`
 */
object RadarLegend {
    val items: List<RadarLegendItem> = listOf(
        RadarLegendItem("Hafif", Color(0xFF00A3E0)),
        RadarLegendItem("Orta", Color(0xFFFFEE00)),
        RadarLegendItem("Kuvvetli", Color(0xFFC10000))
    )

    val accessibilityLabel: String
        get() = "Yağış şiddeti: " + items.joinToString(", ") { it.label }
}
