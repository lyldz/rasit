package com.lyldz.rasit.radar

import com.lyldz.rasit.data.model.WeatherError

enum class RadarOverlay {
    NONE,
    LOADING,
    MAP_ERROR,
    API_ERROR,
    EMPTY
}

/**
 * Radar ekranında hangi durum katmanının görüneceğini belirler.
 * Harita hatası, kareler önbellekte olsa bile her zaman önceliklidir; böylece
 * boş/donuk bir harita üzerinde sessizce kalınmaz.
 */
object RadarUiPolicy {
    fun overlay(
        mapError: WeatherError?,
        apiError: WeatherError?,
        isLoading: Boolean,
        frameCount: Int,
        loadedOnce: Boolean
    ): RadarOverlay = when {
        mapError != null -> RadarOverlay.MAP_ERROR
        frameCount > 0 -> RadarOverlay.NONE
        isLoading -> RadarOverlay.LOADING
        apiError != null -> RadarOverlay.API_ERROR
        loadedOnce -> RadarOverlay.EMPTY
        else -> RadarOverlay.LOADING
    }

    fun mapErrorTitle(error: WeatherError?): String = when (error) {
        is WeatherError.MapInit -> "Harita başlatılamadı"
        else -> "Harita yüklenemedi"
    }
}
