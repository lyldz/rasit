package com.lyldz.rasit

import androidx.compose.ui.graphics.Color
import com.lyldz.rasit.data.model.RadarFrame
import com.lyldz.rasit.data.model.WeatherError
import com.lyldz.rasit.radar.RadarLegend
import com.lyldz.rasit.radar.RadarPlaybackPolicy
import com.lyldz.rasit.radar.RadarSourceIds
import com.lyldz.rasit.radar.RadarTileErrorPolicy
import com.lyldz.rasit.radar.RadarTileEvent
import com.lyldz.rasit.radar.RadarUiPolicy
import com.lyldz.rasit.ui.screens.RadarStyleLayerInfo
import com.lyldz.rasit.ui.screens.firstLabelLayerId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.maplibre.android.tile.TileOperation

class RadarPlaybackPolicyTest {

    private fun frame(timeSeconds: Long) = RadarFrame(
        timeSeconds = timeSeconds,
        path = "/v2/radar/$timeSeconds",
        host = "https://tilecache.rainviewer.com"
    )

    // ------------------------------------------------------------------ boş / tek kare güvenliği

    @Test
    fun emptyFrames_areSafeForPlaybackSliderAndSelection() {
        assertFalse(RadarPlaybackPolicy.canPlay(0))
        assertNull(RadarPlaybackPolicy.selectedFrame(emptyList(), 0))
        assertNull(RadarPlaybackPolicy.sliderRange(0))
        val safeRange = RadarPlaybackPolicy.sliderStateRange(0)
        assertEquals(0f, safeRange.start, 0f)
        assertTrue(safeRange.endInclusive > safeRange.start)
        assertEquals(0f, RadarPlaybackPolicy.sliderValue(5, 0), 0f)
        assertEquals(0, RadarPlaybackPolicy.sliderIndex(0.5f, 0))
        assertEquals(0, RadarPlaybackPolicy.nextIndex(0, 0))
        assertEquals(0, RadarPlaybackPolicy.clampIndex(9, 0))
        assertEquals("0/0", RadarPlaybackPolicy.frameCounter(3, 0))
        assertEquals(0, RadarPlaybackPolicy.indexAfterRefresh(emptyList(), 100L))
    }

    @Test
    fun singleFrame_disablesPlaybackAndSliderWithoutInvalidRange() {
        val frames = listOf(frame(500))
        assertFalse(RadarPlaybackPolicy.canPlay(1))
        assertNull(RadarPlaybackPolicy.sliderRange(1))
        assertEquals(0, RadarPlaybackPolicy.sliderSteps(1))
        val safeRange = RadarPlaybackPolicy.sliderStateRange(1)
        assertEquals(0f, safeRange.start, 0f)
        assertEquals(1f, safeRange.endInclusive, 0f)
        assertTrue(safeRange.start < safeRange.endInclusive)
        assertEquals(0f, RadarPlaybackPolicy.sliderValue(0, 1), 0f)
        assertEquals(0f, RadarPlaybackPolicy.sliderValue(99, 1), 0f)
        assertEquals(0, RadarPlaybackPolicy.sliderIndex(0.9f, 1))
        assertEquals(500L, RadarPlaybackPolicy.selectedFrame(frames, 42)?.timeSeconds)
        assertEquals(0, RadarPlaybackPolicy.nextIndex(0, 1))
        assertEquals(0, RadarPlaybackPolicy.indexAfterRefresh(frames, 500L))
        assertEquals(0, RadarPlaybackPolicy.indexAfterRefresh(frames, 999L))
    }

    @Test
    fun multiFrame_sliderRangeStepsAndIndexConversion() {
        val frames = listOf(frame(100), frame(200), frame(300))
        assertTrue(RadarPlaybackPolicy.canPlay(3))
        assertEquals(0f, RadarPlaybackPolicy.sliderRange(3)!!.start, 0f)
        assertEquals(2f, RadarPlaybackPolicy.sliderRange(3)!!.endInclusive, 0f)
        assertEquals(1, RadarPlaybackPolicy.sliderSteps(3))
        assertEquals(2f, RadarPlaybackPolicy.sliderValue(2, 3), 0f)
        assertEquals(0f, RadarPlaybackPolicy.sliderValue(-3, 3), 0f)
        assertEquals(0, RadarPlaybackPolicy.sliderIndex(-5f, 3))
        assertEquals(1, RadarPlaybackPolicy.sliderIndex(1.4f, 3))
        assertEquals(2, RadarPlaybackPolicy.sliderIndex(1.6f, 3))
        assertEquals(2, RadarPlaybackPolicy.sliderIndex(99f, 3))
        assertEquals(0, RadarPlaybackPolicy.sliderIndex(Float.NaN, 3))
        assertEquals(0, RadarPlaybackPolicy.sliderIndex(Float.POSITIVE_INFINITY, 3))
        assertEquals(1, RadarPlaybackPolicy.nextIndex(0, 3))
        assertEquals(0, RadarPlaybackPolicy.nextIndex(2, 3))
        assertEquals("2/3", RadarPlaybackPolicy.frameCounter(1, 3))
    }

    // ------------------------------------------------------------------ yenilemede zaman eşleme

    @Test
    fun refreshSelection_matchesByFrameTimeNotStaleIndex() {
        val previous = listOf(frame(100), frame(200), frame(300))
        val previousTime = RadarPlaybackPolicy.selectedFrame(previous, 1)?.timeSeconds
        assertEquals(200L, previousTime)

        // Yeni manifestte kareler yeniden sıralanmış: eski indeks 1 artık 200'ü göstermiyor.
        val reordered = listOf(frame(400), frame(200), frame(100))
        val matched = RadarPlaybackPolicy.indexAfterRefresh(reordered, previousTime)
        assertEquals(1, matched)
        assertEquals(200L, RadarPlaybackPolicy.selectedFrame(reordered, matched)?.timeSeconds)

        // Zaman listesi kısalsa bile aynı zaman korunur.
        val extended = listOf(frame(100), frame(200), frame(300), frame(400))
        assertEquals(1, RadarPlaybackPolicy.indexAfterRefresh(extended, previousTime))
        assertEquals(200L, RadarPlaybackPolicy.selectedFrame(extended, 1)?.timeSeconds)

        // Aynı zaman yoksa en güncel kareye düşülür; geçersiz indeks çökmez.
        val withoutPrevious = listOf(frame(500), frame(600))
        assertEquals(1, RadarPlaybackPolicy.indexAfterRefresh(withoutPrevious, previousTime))
        assertEquals(1, RadarPlaybackPolicy.indexAfterRefresh(withoutPrevious, null))
        assertEquals(600L, RadarPlaybackPolicy.selectedFrame(withoutPrevious, 99)?.timeSeconds)
    }

    // ------------------------------------------------------------------ odak hedefi

    @Test
    fun focusTarget_isAvailableOnlyForValidCityCoordinates() {
        assertEquals("Konuma odaklan", RadarPlaybackPolicy.FOCUS_LOCATION_DESCRIPTION)
        assertNull(RadarPlaybackPolicy.focusTarget(null))
        assertNull(RadarPlaybackPolicy.focusTarget(testCity("bad", latitude = Double.NaN)))
        assertNull(RadarPlaybackPolicy.focusTarget(testCity("bad2", latitude = 95.0, longitude = 29.0)))
        val target = RadarPlaybackPolicy.focusTarget(testCity("ist", latitude = 41.01, longitude = 28.97))
        assertNotNull(target)
        assertEquals(41.01, target!!.latitude, 0.0)
        assertEquals(28.97, target.longitude, 0.0)
    }

    // ------------------------------------------------------------------ harita zoom / overzoom

    @Test
    fun mapZoomPolicy_usesDistrictFocusAndAllowsOverzoomWithoutRequestingTilesAboveSeven() {
        assertEquals(8.5, RadarPlaybackPolicy.FOCUS_ZOOM, 0.0)
        assertEquals(2.0, RadarPlaybackPolicy.MIN_MAP_ZOOM, 0.0)
        assertEquals(13.0, RadarPlaybackPolicy.MAX_MAP_ZOOM, 0.0)
        assertTrue(RadarPlaybackPolicy.FOCUS_ZOOM > 7.0)
        assertTrue(RadarPlaybackPolicy.MAX_MAP_ZOOM > RadarPlaybackPolicy.FOCUS_ZOOM)
    }

    @Test
    fun firstLabelLayerId_selectsFirstSymbolLayerOrFallsBackSafely() {
        val layers = listOf(
            RadarStyleLayerInfo(id = "background", isLabel = false),
            RadarStyleLayerInfo(id = "water", isLabel = false),
            RadarStyleLayerInfo(id = "road_one_way_arrow", isLabel = true),
            RadarStyleLayerInfo(id = "place_city", isLabel = true)
        )
        assertEquals("road_one_way_arrow", firstLabelLayerId(layers))

        // SymbolLayer yoksa addLayer fallback'i için null döner.
        assertNull(firstLabelLayerId(listOf(RadarStyleLayerInfo(id = "water", isLabel = false))))
        assertNull(firstLabelLayerId(emptyList()))
        assertNull(firstLabelLayerId(listOf(RadarStyleLayerInfo(id = null, isLabel = true))))
    }

    // ------------------------------------------------------------------ MapLibre karo hata sınıflandırma

    @Test
    fun tileErrorPolicy_reportsOnlyRealRadarSourceErrors() {
        assertEquals("rasit-radar-source-4", RadarSourceIds.sourceId(4))
        assertEquals("rasit-radar-layer-4", RadarSourceIds.layerId(4))
        assertTrue(RadarSourceIds.isRadarSource(RadarSourceIds.sourceId(0)))
        assertFalse(RadarSourceIds.isRadarSource(RadarSourceIds.layerId(0)))
        assertFalse(RadarSourceIds.isRadarSource(null))

        assertEquals(
            RadarTileEvent.RADAR_TILE_ERROR,
            RadarTileErrorPolicy.classify(TileOperation.Error, "rasit-radar-source-0")
        )
        assertEquals(
            RadarTileEvent.RADAR_TILE_ERROR,
            RadarTileErrorPolicy.classify(TileOperation.Error, "rasit-radar-source-12")
        )
        assertTrue(RadarTileErrorPolicy.isTileFailure(TileOperation.Error, "rasit-radar-source-0"))

        // Taban haritanın kendi kaynakları radar hatası sayılmaz.
        assertEquals(
            RadarTileEvent.IGNORE,
            RadarTileErrorPolicy.classify(TileOperation.Error, "openfreemap")
        )
        assertEquals(
            RadarTileEvent.IGNORE,
            RadarTileErrorPolicy.classify(TileOperation.Error, "rasit-radar-layer-0")
        )
        assertEquals(RadarTileEvent.IGNORE, RadarTileErrorPolicy.classify(TileOperation.Error, null))
        assertEquals(RadarTileEvent.IGNORE, RadarTileErrorPolicy.classify(TileOperation.Error, ""))
        assertFalse(RadarTileErrorPolicy.isTileFailure(TileOperation.Error, "openfreemap"))

        // Tekil radar karosu uyarısı, harita/stil açılış hatası başlıklarından ayrıdır.
        assertNotEquals(
            RadarUiPolicy.mapErrorTitle(WeatherError.MapLoad),
            RadarTileErrorPolicy.TITLE
        )
        assertNotEquals(
            RadarUiPolicy.mapErrorTitle(WeatherError.MapInit),
            RadarTileErrorPolicy.TITLE
        )
        assertEquals("Tekrar dene", RadarTileErrorPolicy.ACTION_LABEL)
        assertTrue(RadarTileErrorPolicy.MESSAGE.contains("karo"))
    }

    @Test
    fun tileErrorPolicy_ignoresCancelledTilesDuringPanAndZoom() {
        // Pan/zoom sırasında iptal edilen radar karoları genel veya tekil hata üretmez.
        assertEquals(
            RadarTileEvent.IGNORE,
            RadarTileErrorPolicy.classify(TileOperation.Cancelled, "rasit-radar-source-0")
        )
        assertFalse(RadarTileErrorPolicy.isTileFailure(TileOperation.Cancelled, "rasit-radar-source-0"))

        listOf(
            TileOperation.RequestedFromCache,
            TileOperation.RequestedFromNetwork,
            TileOperation.LoadFromNetwork,
            TileOperation.LoadFromCache,
            TileOperation.StartParse,
            TileOperation.EndParse,
            TileOperation.NullOp,
            null
        ).forEach { op ->
            assertEquals(
                "Beklenmeyen karo olayı: $op",
                RadarTileEvent.IGNORE,
                RadarTileErrorPolicy.classify(op, "rasit-radar-source-0")
            )
        }
    }

    // ------------------------------------------------------------------ lejand

    @Test
    fun legend_hasUniversalBlueLabelsAndOpaqueDistinctColors() {
        assertEquals(listOf("Hafif", "Orta", "Kuvvetli"), RadarLegend.items.map { it.label })
        assertEquals(
            listOf(Color(0xFF00A3E0), Color(0xFFFFEE00), Color(0xFFC10000)),
            RadarLegend.items.map { it.color }
        )
        assertEquals(3, RadarLegend.items.map { it.color }.toSet().size)
        assertTrue(RadarLegend.accessibilityLabel.contains("Hafif"))
        assertTrue(RadarLegend.accessibilityLabel.contains("Orta"))
        assertTrue(RadarLegend.accessibilityLabel.contains("Kuvvetli"))
    }
}
