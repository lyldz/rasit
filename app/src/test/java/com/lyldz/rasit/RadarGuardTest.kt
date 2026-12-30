package com.lyldz.rasit

import com.lyldz.rasit.data.model.WeatherError
import com.lyldz.rasit.radar.MapLibreBootstrap
import com.lyldz.rasit.radar.RadarError
import com.lyldz.rasit.radar.RadarOverlay
import com.lyldz.rasit.radar.RadarUiPolicy
import com.lyldz.rasit.radar.toWeatherError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RadarGuardTest {

    @Test
    fun mapError_takesPrecedenceEvenWhenFramesExist() {
        assertEquals(
            RadarOverlay.MAP_ERROR,
            RadarUiPolicy.overlay(
                mapError = WeatherError.MapLoad,
                apiError = null,
                isLoading = false,
                frameCount = 13,
                loadedOnce = true
            )
        )
        assertEquals(
            RadarOverlay.MAP_ERROR,
            RadarUiPolicy.overlay(
                mapError = WeatherError.MapInit,
                apiError = WeatherError.Network,
                isLoading = true,
                frameCount = 0,
                loadedOnce = false
            )
        )
    }

    @Test
    fun loading_isShownBeforeFirstResult() {
        assertEquals(
            RadarOverlay.LOADING,
            RadarUiPolicy.overlay(
                mapError = null,
                apiError = null,
                isLoading = true,
                frameCount = 0,
                loadedOnce = false
            )
        )
        assertEquals(
            RadarOverlay.LOADING,
            RadarUiPolicy.overlay(
                mapError = null,
                apiError = null,
                isLoading = false,
                frameCount = 0,
                loadedOnce = false
            )
        )
        assertEquals(
            RadarOverlay.LOADING,
            RadarUiPolicy.overlay(
                mapError = null,
                apiError = WeatherError.Network,
                isLoading = true,
                frameCount = 0,
                loadedOnce = true
            )
        )
    }

    @Test
    fun apiError_andEmptyStates_whenNoFrames() {
        assertEquals(
            RadarOverlay.API_ERROR,
            RadarUiPolicy.overlay(
                mapError = null,
                apiError = WeatherError.Network,
                isLoading = false,
                frameCount = 0,
                loadedOnce = true
            )
        )
        assertEquals(
            RadarOverlay.EMPTY,
            RadarUiPolicy.overlay(
                mapError = null,
                apiError = null,
                isLoading = false,
                frameCount = 0,
                loadedOnce = true
            )
        )
    }

    @Test
    fun framesWithMapOk_hideFullScreenOverlays() {
        assertEquals(
            RadarOverlay.NONE,
            RadarUiPolicy.overlay(
                mapError = null,
                apiError = null,
                isLoading = false,
                frameCount = 13,
                loadedOnce = true
            )
        )
        assertEquals(
            RadarOverlay.NONE,
            RadarUiPolicy.overlay(
                mapError = null,
                apiError = WeatherError.Network,
                isLoading = true,
                frameCount = 13,
                loadedOnce = true
            )
        )
    }

    @Test
    fun mapErrorTitles_areCalmTurkish() {
        assertEquals("Harita başlatılamadı", RadarUiPolicy.mapErrorTitle(WeatherError.MapInit))
        assertEquals("Harita yüklenemedi", RadarUiPolicy.mapErrorTitle(WeatherError.MapLoad))
        assertEquals("Harita yüklenemedi", RadarUiPolicy.mapErrorTitle(WeatherError.Network))
        assertEquals("Harita yüklenemedi", RadarUiPolicy.mapErrorTitle(null))
        assertTrue(WeatherError.MapInit.message.contains("Harita"))
        assertTrue(WeatherError.MapLoad.message.contains("İnternet"))
    }

    @Test
    fun rateLimitOrNetworkError_neverFallsBackToEmptyOrHidesLastFrames() {
        // İlk yükleme 429 ile biterse "yağış yok" değil API hatası gösterilir.
        assertEquals(
            RadarOverlay.API_ERROR,
            RadarUiPolicy.overlay(
                mapError = null,
                apiError = WeatherError.Server(429),
                isLoading = false,
                frameCount = 0,
                loadedOnce = true
            )
        )
        // Yenileme hatasında son geçerli kareler korunur; tam ekran Empty görünmez.
        assertEquals(
            RadarOverlay.NONE,
            RadarUiPolicy.overlay(
                mapError = null,
                apiError = WeatherError.Server(429),
                isLoading = false,
                frameCount = 12,
                loadedOnce = true
            )
        )
        assertEquals(
            RadarOverlay.NONE,
            RadarUiPolicy.overlay(
                mapError = null,
                apiError = WeatherError.Network,
                isLoading = false,
                frameCount = 12,
                loadedOnce = true
            )
        )
    }

    @Test
    fun radarError_classifiesOfflineRateLimitAndOtherNetworkFailures() {
        val rateLimited = RadarError.RateLimited(
            retryAfterSeconds = 120L,
            retryAfterEpochMs = 1_700_000_120_000L
        )
        assertEquals(1_700_000_120_000L, rateLimited.cooldownUntilEpochMs)
        assertTrue(rateLimited.hasRetryAfter)
        assertTrue(rateLimited.message.contains("sınırında"))
        assertEquals(WeatherError.Server(429), rateLimited.toWeatherError())

        assertEquals(RadarError.Network, RadarError.fromWeatherError(WeatherError.Network))
        assertEquals(RadarError.Parse, RadarError.fromWeatherError(WeatherError.Parse))
        assertEquals(
            RadarError.Server(503, """{"error":"busy"}"""),
            RadarError.fromWeatherError(WeatherError.Server(503, """{"error":"busy"}"""))
        )
        assertEquals(WeatherError.Network, RadarError.Offline.toWeatherError())
        assertEquals(
            WeatherError.Server(503),
            RadarError.Server(503).toWeatherError()
        )
    }

    @Test
    fun mapLibreBootstrap_initializesOnlyWhenMissing() {
        var hasInstanceCalls = 0
        var initializeCalls = 0
        val first = MapLibreBootstrap.ensureInitialized(
            hasInstance = {
                hasInstanceCalls++
                false
            },
            initialize = { initializeCalls++ }
        )
        assertTrue(first.isSuccess)
        assertEquals(1, hasInstanceCalls)
        assertEquals(1, initializeCalls)

        val second = MapLibreBootstrap.ensureInitialized(
            hasInstance = {
                hasInstanceCalls++
                true
            },
            initialize = { initializeCalls++ }
        )
        assertTrue(second.isSuccess)
        assertEquals(2, hasInstanceCalls)
        assertEquals(1, initializeCalls)
    }

    @Test
    fun mapLibreBootstrap_swallowsInitializationFailure() {
        val result = MapLibreBootstrap.ensureInitialized(
            hasInstance = { false },
            initialize = { throw IllegalStateException("MapLibre başlatılamadı") }
        )
        assertTrue(result.isFailure)
        assertEquals("MapLibre başlatılamadı", result.exceptionOrNull()?.message)
    }
}
