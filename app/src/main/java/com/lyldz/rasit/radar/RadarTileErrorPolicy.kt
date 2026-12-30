package com.lyldz.rasit.radar

import org.maplibre.android.tile.TileOperation

/** Radar karolarının stil içindeki kaynak ve katman kimlikleri (tek kaynak). */
object RadarSourceIds {
    const val SOURCE_PREFIX = "rasit-radar-source-"
    const val LAYER_PREFIX = "rasit-radar-layer-"

    fun sourceId(index: Int): String = "$SOURCE_PREFIX$index"
    fun layerId(index: Int): String = "$LAYER_PREFIX$index"
    fun isRadarSource(sourceId: String?): Boolean =
        sourceId != null && sourceId.startsWith(SOURCE_PREFIX)
}

enum class RadarTileEvent {
    /** İlgisiz veya iptal edilmiş karo olayı; genel hata gösterme. */
    IGNORE,

    /** Yalnızca bu projenin radar kaynağına ait gerçek karo hatası. */
    RADAR_TILE_ERROR
}

/**
 * MapLibre Android 13.8.1'in gerçek karo olaylarını sınıflandırır.
 *
 * `MapView.OnTileActionListener.onTileAction(op, x, y, z, wrap, overscaledZ, sourceID)`
 * callback'i `TileOperation.Error` ve `TileOperation.Cancelled` üretir. Pan/zoom sırasında
 * iptal edilen karolar `Cancelled` olarak gelir ve hata sayılmaz; stil açılış hatası ise
 * ayrı olarak `OnDidFailLoadingMapListener` üzerinden yönetilir. Bu ayrım sayesinde
 * tekil radar karosu yüklenememesi tam ekran "harita yüklenemedi" hatasına dönüşmez.
 */
object RadarTileErrorPolicy {

    const val TITLE = "Radar karoları yüklenemedi"
    const val MESSAGE = "Bazı radar karoları yüklenemedi. Haritayı hareket ettirip tekrar deneyin."
    const val ACTION_LABEL = "Tekrar dene"

    fun classify(operation: TileOperation?, sourceId: String?): RadarTileEvent = when (operation) {
        TileOperation.Error -> if (RadarSourceIds.isRadarSource(sourceId)) {
            RadarTileEvent.RADAR_TILE_ERROR
        } else {
            RadarTileEvent.IGNORE
        }
        // Cancelled dahil diğer tüm işlemler (cache/network/parse) hata değildir.
        TileOperation.Cancelled,
        TileOperation.RequestedFromCache,
        TileOperation.RequestedFromNetwork,
        TileOperation.LoadFromNetwork,
        TileOperation.LoadFromCache,
        TileOperation.StartParse,
        TileOperation.EndParse,
        TileOperation.NullOp,
        null -> RadarTileEvent.IGNORE
    }

    /**
     * Karo olayları hiçbir zaman tam ekran harita/stil hatası üretmez; tekil radar
     * karosu hatası yalnızca kompakt uyarı olarak gösterilir.
     */
    fun isTileFailure(operation: TileOperation?, sourceId: String?): Boolean =
        classify(operation, sourceId) == RadarTileEvent.RADAR_TILE_ERROR
}
