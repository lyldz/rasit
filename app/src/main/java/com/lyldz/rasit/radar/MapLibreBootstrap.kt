package com.lyldz.rasit.radar

import android.content.Context
import org.maplibre.android.MapLibre
import org.maplibre.android.maps.MapView

/**
 * MapLibre'nin MapView oluşturulmadan önce başlatılması zorunludur; aksi hâlde
 * MapView kurucusu MapLibreConfigurationException fırlatır. Bu sarmalayıcı
 * başlatmayı ana iş parçacığında güvenli biçimde yapar ve hataları sonuca çevirir.
 */
object MapLibreBootstrap {

    fun ensureInitialized(context: Context): Result<Unit> {
        val appContext = context.applicationContext
        return ensureInitialized(
            hasInstance = { MapLibre.hasInstance() },
            initialize = { MapLibre.getInstance(appContext) }
        )
    }

    internal fun ensureInitialized(
        hasInstance: () -> Boolean,
        initialize: () -> Unit
    ): Result<Unit> = runCatching {
        if (!hasInstance()) initialize()
    }

    fun createMapView(context: Context): Result<MapView> =
        ensureInitialized(context).mapCatching {
            val view = MapView(context)
            try {
                view.onCreate(null)
                view
            } catch (t: Throwable) {
                runCatching { if (!view.isDestroyed) view.onDestroy() }
                throw t
            }
        }
}
