package com.lyldz.rasit

import com.lyldz.rasit.data.model.WeatherError
import com.lyldz.rasit.radar.RadarError
import com.lyldz.rasit.radar.RadarOverlay
import com.lyldz.rasit.radar.RadarUiPolicy
import com.lyldz.rasit.radar.retryWaitSeconds
import com.lyldz.rasit.radar.toUi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RadarErrorUiTest {

    private val now = 1_700_000_000_000L

    @Test
    fun everyErrorType_mapsToActionableTitleMessageAndRetryAction() {
        val cases = listOf(
            RadarError.Offline,
            RadarError.RateLimited(retryAfterSeconds = 30L),
            RadarError.Network,
            RadarError.Server(503),
            RadarError.Parse,
            RadarError.InvalidServer
        )
        cases.forEach { error ->
            val ui = error.toUi(now)
            assertTrue("Başlık boş: $error", ui.title.isNotBlank())
            assertTrue("Mesaj boş: $error", ui.message.isNotBlank())
            assertEquals("Tekrar dene", ui.actionLabel)
            assertFalse(ui.message.contains("yağış yok", ignoreCase = true))
            assertFalse(ui.message.contains("yağış beklenmiyor", ignoreCase = true))
        }
        assertEquals("İnternet bağlantısı yok", RadarError.Offline.toUi(now).title)
        assertTrue(RadarError.Offline.toUi(now).message.contains("İnternet"))
        assertEquals("Radar sunucusuna ulaşılamadı", RadarError.Network.toUi(now).title)
        assertTrue(RadarError.Network.toUi(now).message.contains("İnternet"))
        assertEquals("Radar sunucusu yanıt vermedi", RadarError.Server(503).toUi(now).title)
        assertTrue(RadarError.Server(503).toUi(now).message.contains("503"))
        assertEquals("Radar verisi okunamadı", RadarError.Parse.toUi(now).title)
        assertEquals("Radar sunucu adresi geçersiz", RadarError.InvalidServer.toUi(now).title)
    }

    @Test
    fun rateLimited_includesRemainingCooldownWaitInReadableForm() {
        val twoMinutes = RadarError.RateLimited(
            retryAfterSeconds = 120L,
            retryAfterEpochMs = now + 120_000L
        )
        val twoMinuteUi = twoMinutes.toUi(now)
        assertEquals("Radar servisi istek sınırında", twoMinuteUi.title)
        assertTrue(twoMinuteUi.message.contains("2 dk"))
        assertTrue(twoMinuteUi.message.contains("tekrar deneyin"))

        val oneMinute = twoMinutes.toUi(now + 60_000L)
        assertTrue(oneMinute.message.contains("1 dk"))

        val thirtySeconds = twoMinutes.toUi(now + 90_000L)
        assertTrue(thirtySeconds.message.contains("30 saniye"))

        val oneSecond = RadarError.RateLimited(
            retryAfterEpochMs = now + 500L
        ).toUi(now)
        assertTrue(oneSecond.message.contains("1 saniye"))

        // Başlıkta mutlak zaman yoksa retryAfterSeconds kullanılır.
        val fallback = RadarError.RateLimited(retryAfterSeconds = 45L).toUi(now)
        assertTrue(fallback.message.contains("45 saniye"))

        val noWait = RadarError.RateLimited().toUi(now)
        assertTrue(noWait.message.contains("biraz sonra"))
        assertFalse(noWait.message.contains("saniye"))
        assertFalse(noWait.message.contains("dk"))
    }

    @Test
    fun rateLimited_elapsedOrOverflowingCooldownFallsBackSafely() {
        val rateLimited = RadarError.RateLimited(
            retryAfterSeconds = 120L,
            retryAfterEpochMs = now + 120_000L
        )
        assertEquals(120L, rateLimited.retryWaitSeconds(now))
        assertEquals(1L, rateLimited.retryWaitSeconds(now + 119_001L))
        assertNull(rateLimited.retryWaitSeconds(now + 120_000L))
        assertNull(rateLimited.retryWaitSeconds(now + 121_000L))

        val elapsedUi = rateLimited.toUi(now + 120_000L)
        assertTrue(elapsedUi.message.contains("biraz sonra"))
        assertFalse(elapsedUi.message.contains("saniye"))
        assertFalse(elapsedUi.message.contains("dk"))

        // Aşırı büyük cooldown taşmadan güvenli biçimde biçimlenir.
        val huge = RadarError.RateLimited(
            retryAfterEpochMs = Long.MAX_VALUE
        )
        val hugeUi = huge.toUi(1L)
        assertEquals("Radar servisi istek sınırında", hugeUi.title)
        assertTrue(hugeUi.message.contains("dk"))
    }

    @Test
    fun radarErrors_neverMapToEmptyStateWhenFramesAreMissingOrPreserved() {
        val errors = listOf(
            WeatherError.Network,
            WeatherError.Server(429),
            WeatherError.Server(503),
            WeatherError.Parse,
            WeatherError.InvalidServer
        )
        errors.forEach { weatherError ->
            assertEquals(
                "İlk yükleme hatası Empty değil API_ERROR olmalı: $weatherError",
                RadarOverlay.API_ERROR,
                RadarUiPolicy.overlay(
                    mapError = null,
                    apiError = weatherError,
                    isLoading = false,
                    frameCount = 0,
                    loadedOnce = true
                )
            )
            assertEquals(
                "Son kareler korunurken Empty değil NONE olmalı: $weatherError",
                RadarOverlay.NONE,
                RadarUiPolicy.overlay(
                    mapError = null,
                    apiError = weatherError,
                    isLoading = false,
                    frameCount = 13,
                    loadedOnce = true
                )
            )
        }
    }
}
