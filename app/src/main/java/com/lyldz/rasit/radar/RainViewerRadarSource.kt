package com.lyldz.rasit.radar

import com.lyldz.rasit.data.model.RadarFrame
import com.lyldz.rasit.data.model.RadarTileSource
import com.lyldz.rasit.data.weather.HttpJsonClient
import com.lyldz.rasit.data.weather.RainViewerParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * RainViewer kamu harita API'si üzerinden son 2 saatlik yağış karelerini sağlar.
 * Renk şeması 2 = Universal Blue, en yüksek zoom 7. Kişisel kullanım içindir.
 */
class RainViewerRadarSource(
    private val endpoint: String = DEFAULT_ENDPOINT,
    private val http: HttpJsonClient = HttpJsonClient(),
    override val maxZoom: Int = 7,
    private val colorScheme: Int = UNIVERSAL_BLUE,
    private val tileSize: Int = 256,
    private val options: String = "1_1"
) : RadarTileSource {

    override val colorSchemeName: String = "Universal Blue"

    override val attribution: String =
        "Yağış verisi: RainViewer (kişisel kullanım) · Harita: OpenFreeMap, OpenStreetMap"

    override suspend fun fetchFrames(): List<RadarFrame> = withContext(Dispatchers.IO) {
        val body = http.get(endpoint)
        RainViewerParser.parse(
            json = body,
            maxZoom = maxZoom,
            colorScheme = colorScheme,
            tileSize = tileSize,
            options = options
        )
    }

    override fun tileUrlTemplate(frame: RadarFrame): String =
        frame.copy(maxZoom = maxZoom.coerceIn(1, 7), color = colorScheme, size = tileSize, options = options).tileUrlTemplate

    companion object {
        const val DEFAULT_ENDPOINT = "https://api.rainviewer.com/public/weather-maps.json"
        const val PUBLIC_STYLE_URL = "https://tiles.openfreemap.org/styles/positron"
        const val DARK_STYLE_URL = "https://tiles.openfreemap.org/styles/dark"
        const val UNIVERSAL_BLUE = 2
        const val MAX_ZOOM = 7
    }
}
