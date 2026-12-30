@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.lyldz.rasit

import androidx.lifecycle.viewModelScope
import com.lyldz.rasit.data.model.RadarFrame
import com.lyldz.rasit.data.model.WeatherError
import com.lyldz.rasit.data.model.WeatherException
import com.lyldz.rasit.radar.RadarError
import com.lyldz.rasit.radar.RadarException
import com.lyldz.rasit.radar.RadarOverlay
import com.lyldz.rasit.radar.RadarPlaybackPolicy
import com.lyldz.rasit.radar.RadarUiPolicy
import com.lyldz.rasit.ui.RadarViewModel
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.advanceUntilIdle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RadarViewModelTest {

    private fun frame(timeSeconds: Long) = RadarFrame(
        timeSeconds = timeSeconds,
        path = "/v2/radar/$timeSeconds",
        host = "https://tilecache.rainviewer.com"
    )

    @Test
    fun loadRadar_loadsFramesSelectsLatestAndPreservesFrameOnForcedRefresh() = vmTest {
        val deps = TestContainer(cities = FakeCityRepository(listOf(testCity("a", "A"))))
        val vm = deps.radarViewModel()
        try {
            advanceUntilIdle()
            assertEquals("a", vm.city.value?.id)
            assertEquals(7, vm.tileSource.maxZoom)

            deps.radar.frames = listOf(frame(100), frame(200), frame(300))
            vm.loadRadar()
            advanceUntilIdle()
            val first = vm.radar.value
            assertEquals(listOf(100L, 200L, 300L), first.frames.map { it.timeSeconds })
            assertEquals(2, first.selectedIndex)
            assertTrue(first.loadedOnce)
            assertFalse(first.isLoading)
            assertNull(first.error)
            assertEquals(1, deps.radar.fetchCount.get())

            // loadedOnce true iken zorlamasız ikinci yükleme ağ çağrısı yapmaz.
            vm.loadRadar()
            advanceUntilIdle()
            assertEquals(1, deps.radar.fetchCount.get())

            // Zorlamalı yenilemede önceki seçili karenin zamanı korunur.
            vm.selectRadarFrame(1)
            assertEquals(200L, vm.radar.value.frames[vm.radar.value.selectedIndex].timeSeconds)
            deps.radar.frames = listOf(frame(300), frame(400), frame(200))
            vm.loadRadar(force = true)
            advanceUntilIdle()
            assertEquals(2, deps.radar.fetchCount.get())
            assertEquals(2, vm.radar.value.selectedIndex)
            assertEquals(200L, vm.radar.value.frames[vm.radar.value.selectedIndex].timeSeconds)
            assertFalse(vm.radar.value.isPlaying)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun radarPlayback_selectAdvanceToggleAndPause() = vmTest {
        val deps = TestContainer(cities = FakeCityRepository(listOf(testCity("a", "A"))))
        deps.radar.frames = listOf(frame(100), frame(200), frame(300))
        val vm = deps.radarViewModel()
        try {
            advanceUntilIdle()
            vm.loadRadar()
            advanceUntilIdle()
            assertEquals(2, vm.radar.value.selectedIndex)
            assertFalse(vm.radar.value.isPlaying)

            // Oynatma kapalıyken ilerlemez.
            vm.advanceRadarFrame()
            assertEquals(2, vm.radar.value.selectedIndex)

            vm.toggleRadarPlayback()
            assertTrue(vm.radar.value.isPlaying)
            vm.advanceRadarFrame()
            assertEquals(0, vm.radar.value.selectedIndex)
            vm.advanceRadarFrame()
            assertEquals(1, vm.radar.value.selectedIndex)

            vm.pauseRadar()
            assertFalse(vm.radar.value.isPlaying)
            vm.advanceRadarFrame()
            assertEquals(1, vm.radar.value.selectedIndex)

            // Kare seçimi sınırlanır ve oynatmayı durdurur.
            vm.toggleRadarPlayback()
            assertTrue(vm.radar.value.isPlaying)
            vm.selectRadarFrame(99)
            assertEquals(2, vm.radar.value.selectedIndex)
            assertFalse(vm.radar.value.isPlaying)
            vm.selectRadarFrame(-5)
            assertEquals(0, vm.radar.value.selectedIndex)

            // Tek kare varken oynatma açılmaz.
            deps.radar.frames = listOf(frame(500))
            vm.loadRadar(force = true)
            advanceUntilIdle()
            vm.toggleRadarPlayback()
            assertFalse(vm.radar.value.isPlaying)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun loadRadar_mapsErrorsAndKeepsLoadedOnce() = vmTest {
        val deps = TestContainer(cities = FakeCityRepository(listOf(testCity("a", "A"))))
        deps.radar.failure = WeatherException(WeatherError.Server(503))
        val vm = deps.radarViewModel()
        try {
            advanceUntilIdle()
            vm.loadRadar()
            advanceUntilIdle()
            assertEquals(WeatherError.Server(503), vm.radar.value.error)
            assertTrue(vm.radar.value.loadedOnce)
            assertFalse(vm.radar.value.isLoading)
            assertEquals(1, deps.radar.fetchCount.get())

            // Hata sonrası zorlamasız çağrı tekrar denemez; retry force=true ile yapılır.
            vm.loadRadar()
            advanceUntilIdle()
            assertEquals(1, deps.radar.fetchCount.get())

            deps.radar.failure = IllegalStateException("boom")
            vm.loadRadar(force = true)
            advanceUntilIdle()
            assertEquals(WeatherError.Network, vm.radar.value.error)
            assertTrue(vm.radar.value.loadedOnce)
            assertEquals(2, deps.radar.fetchCount.get())
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun loadRadar_rateLimitFailure_preservesLastValidPastScheduleAndIsNotShownAsEmpty() = vmTest {
        val deps = TestContainer(cities = FakeCityRepository(listOf(testCity("a", "A"))))
        deps.radar.frames = listOf(frame(100), frame(200), frame(300))
        val vm = deps.radarViewModel()
        try {
            advanceUntilIdle()
            vm.loadRadar()
            advanceUntilIdle()
            vm.selectRadarFrame(1)
            val before = vm.radar.value
            assertEquals(listOf(100L, 200L, 300L), before.frames.map { it.timeSeconds })
            assertEquals(1, before.selectedIndex)

            val cooldownUntil = 1_700_000_120_000L
            deps.radar.failure = RadarException(
                RadarError.RateLimited(retryAfterSeconds = 120L, retryAfterEpochMs = cooldownUntil)
            )
            vm.loadRadar(force = true)
            advanceUntilIdle()

            val after = vm.radar.value
            assertEquals(listOf(100L, 200L, 300L), after.frames.map { it.timeSeconds })
            assertEquals(1, after.selectedIndex)
            assertTrue(after.loadedOnce)
            assertFalse(after.isLoading)
            assertEquals(WeatherError.Server(429), after.error)
            assertEquals(
                RadarError.RateLimited(retryAfterSeconds = 120L, retryAfterEpochMs = cooldownUntil),
                after.radarError
            )
            assertEquals(cooldownUntil, after.cooldownUntilEpochMs)
            assertEquals(
                RadarOverlay.NONE,
                RadarUiPolicy.overlay(
                    mapError = null,
                    apiError = after.error,
                    isLoading = after.isLoading,
                    frameCount = after.frames.size,
                    loadedOnce = after.loadedOnce
                )
            )
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun loadRadar_networkFailure_preservesLastValidPastSchedule() = vmTest {
        val deps = TestContainer(cities = FakeCityRepository(listOf(testCity("a", "A"))))
        deps.radar.frames = listOf(frame(100), frame(200), frame(300))
        val vm = deps.radarViewModel()
        try {
            advanceUntilIdle()
            vm.loadRadar()
            advanceUntilIdle()
            vm.selectRadarFrame(0)

            deps.radar.failure = RadarException(RadarError.Offline)
            vm.loadRadar(force = true)
            advanceUntilIdle()

            val state = vm.radar.value
            assertEquals(listOf(100L, 200L, 300L), state.frames.map { it.timeSeconds })
            assertEquals(0, state.selectedIndex)
            assertEquals(RadarError.Offline, state.radarError)
            assertEquals(WeatherError.Network, state.error)
            assertTrue(state.loadedOnce)
            assertFalse(state.isLoading)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun loadRadar_initialRateLimitFailure_showsApiErrorNotEmpty() = vmTest {
        val deps = TestContainer(cities = FakeCityRepository(listOf(testCity("a", "A"))))
        deps.radar.failure = RadarException(
            RadarError.RateLimited(retryAfterSeconds = 30L, retryAfterEpochMs = 1_700_000_030_000L)
        )
        val vm = deps.radarViewModel()
        try {
            advanceUntilIdle()
            vm.loadRadar()
            advanceUntilIdle()

            val state = vm.radar.value
            assertTrue(state.frames.isEmpty())
            assertEquals(WeatherError.Server(429), state.error)
            assertTrue(state.radarError is RadarError.RateLimited)
            assertTrue(state.loadedOnce)
            assertFalse(state.isLoading)
            assertEquals(
                RadarOverlay.API_ERROR,
                RadarUiPolicy.overlay(
                    mapError = null,
                    apiError = state.error,
                    isLoading = state.isLoading,
                    frameCount = state.frames.size,
                    loadedOnce = state.loadedOnce
                )
            )
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun loadRadar_emptyManifest_keepsPreviousFramesAndReportsParseError() = vmTest {
        val deps = TestContainer(cities = FakeCityRepository(listOf(testCity("a", "A"))))
        deps.radar.frames = listOf(frame(100), frame(200), frame(300))
        val vm = deps.radarViewModel()
        try {
            advanceUntilIdle()
            vm.loadRadar()
            advanceUntilIdle()
            vm.selectRadarFrame(1)

            deps.radar.frames = emptyList()
            vm.loadRadar(force = true)
            advanceUntilIdle()

            val state = vm.radar.value
            assertEquals(listOf(100L, 200L, 300L), state.frames.map { it.timeSeconds })
            assertEquals(1, state.selectedIndex)
            assertEquals(WeatherError.Parse, state.error)
            assertEquals(RadarError.Parse, state.radarError)
            assertTrue(state.loadedOnce)
            assertFalse(state.isLoading)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun sliderScrub_stopsPlaybackAndKeepsSelectionMatchedByTimeAcrossRefresh() = vmTest {
        val deps = TestContainer(cities = FakeCityRepository(listOf(testCity("a", "A"))))
        deps.radar.frames = listOf(frame(100), frame(200), frame(300))
        val vm = deps.radarViewModel()
        try {
            advanceUntilIdle()
            vm.loadRadar()
            advanceUntilIdle()
            vm.toggleRadarPlayback()
            assertTrue(vm.radar.value.isPlaying)

            // Slider sürüklemesini ham değerden güvenli kare indeksine çevir.
            val scrubIndex = RadarPlaybackPolicy.sliderIndex(0.2f, deps.radar.frames.size)
            assertEquals(0, scrubIndex)
            vm.selectRadarFrame(scrubIndex)
            assertFalse("Sürükleme oynatmayı durdurmalı", vm.radar.value.isPlaying)
            assertEquals(100L, vm.radar.value.selectedFrame?.timeSeconds)
            assertEquals(
                RadarPlaybackPolicy.sliderValue(vm.radar.value.selectedIndex, deps.radar.frames.size),
                RadarPlaybackPolicy.sliderValue(scrubIndex, deps.radar.frames.size),
                0f
            )

            // Yenilemede aynı zaman (100) yeni manifestte farklı indekste olsa bile korunur.
            deps.radar.frames = listOf(frame(300), frame(100), frame(200))
            vm.loadRadar(force = true)
            advanceUntilIdle()
            val refreshed = vm.radar.value
            assertEquals(1, refreshed.selectedIndex)
            assertEquals(100L, refreshed.selectedFrame?.timeSeconds)
            assertEquals(1f, RadarPlaybackPolicy.sliderValue(refreshed.selectedIndex, refreshed.frames.size), 0f)
            assertEquals("2/3", RadarPlaybackPolicy.frameCounter(refreshed.selectedIndex, refreshed.frames.size))
            assertFalse(refreshed.isPlaying)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun emptyAndSingleFrameStates_areSafeForPlaybackSelectionAndAdvance() = vmTest {
        val deps = TestContainer(cities = FakeCityRepository(listOf(testCity("a", "A"))))
        val vm = deps.radarViewModel()
        try {
            advanceUntilIdle()
            // Hiç kare yokken tüm kontroller çökmeden yok sayılır.
            vm.toggleRadarPlayback()
            vm.advanceRadarFrame()
            vm.selectRadarFrame(7)
            vm.pauseRadar()
            val empty = vm.radar.value
            assertTrue(empty.frames.isEmpty())
            assertEquals(0, empty.selectedIndex)
            assertFalse(empty.isPlaying)
            assertNull(empty.selectedFrame)
            assertEquals("0/0", RadarPlaybackPolicy.frameCounter(empty.selectedIndex, empty.frames.size))

            // Tek karede oynatma ve ilerletme kapalı kalır; seçim güvenle 0'da kalır.
            deps.radar.frames = listOf(frame(500))
            vm.loadRadar(force = true)
            advanceUntilIdle()
            vm.toggleRadarPlayback()
            assertFalse(vm.radar.value.isPlaying)
            vm.advanceRadarFrame()
            vm.selectRadarFrame(9)
            val single = vm.radar.value
            assertEquals(0, single.selectedIndex)
            assertEquals(500L, single.selectedFrame?.timeSeconds)
            assertFalse(RadarPlaybackPolicy.canPlay(single.frames.size))
            assertNull(RadarPlaybackPolicy.sliderRange(single.frames.size))
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun city_followsActiveCityFromRepositoryAndFallsBack() = vmTest {
        val cityA = testCity("a", "A")
        val cityB = testCity("b", "B")
        val deps = TestContainer(cities = FakeCityRepository(listOf(cityA, cityB), cityB.id))
        val vm = deps.radarViewModel()
        try {
            advanceUntilIdle()
            assertEquals("b", vm.city.value?.id)

            deps.cities.selectedState.value = "a"
            advanceUntilIdle()
            assertEquals("a", vm.city.value?.id)

            deps.cities.removeCity("a")
            advanceUntilIdle()
            assertEquals("b", vm.city.value?.id)

            deps.cities.removeCity("b")
            advanceUntilIdle()
            assertNull(vm.city.value)
        } finally {
            vm.viewModelScope.cancel()
        }
    }
}
