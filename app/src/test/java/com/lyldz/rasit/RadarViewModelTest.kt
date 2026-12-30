@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.lyldz.rasit

import androidx.lifecycle.viewModelScope
import com.lyldz.rasit.data.model.RadarFrame
import com.lyldz.rasit.data.model.WeatherError
import com.lyldz.rasit.data.model.WeatherException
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
