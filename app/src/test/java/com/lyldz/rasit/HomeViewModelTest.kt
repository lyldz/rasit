@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.lyldz.rasit

import androidx.lifecycle.viewModelScope
import com.lyldz.rasit.data.location.GeoPoint
import com.lyldz.rasit.data.model.ForecastModel
import com.lyldz.rasit.data.model.ServerPreset
import com.lyldz.rasit.data.model.TempUnit
import com.lyldz.rasit.data.model.ThemeMode
import com.lyldz.rasit.data.model.WeatherError
import com.lyldz.rasit.data.repository.RefreshOutcome
import com.lyldz.rasit.radar.RadarContextPolicy
import com.lyldz.rasit.ui.HomeViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceUntilIdle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeViewModelTest {

    @Test
    fun citySwitch_lateResponseFromPreviousCityIsIgnored() = vmTest {
        val cityA = testCity("a", "A")
        val cityB = testCity("b", "B")
        val deps = TestContainer(cities = FakeCityRepository(listOf(cityA, cityB), cityA.id))
        deps.cacheStore.entries["a"] = testCached(temperatureC = 10.0)
        deps.cacheStore.entries["b"] = testCached(temperatureC = 20.0)
        deps.weather.ignoreCancellation = true
        deps.weather.autoRespond = null
        val vm = deps.homeViewModel()
        try {
            advanceUntilIdle()
            assertEquals("a", vm.home.value.city?.id)
            assertEquals(10.0, vm.home.value.cached!!.forecast.current.temperatureC, 0.0)
            assertEquals(1, deps.weather.calls.size)

            deps.cities.selectedState.value = "b"
            advanceUntilIdle()
            assertEquals("b", vm.home.value.city?.id)
            assertEquals(20.0, vm.home.value.cached!!.forecast.current.temperatureC, 0.0)
            assertEquals(2, deps.weather.calls.size)

            deps.weather.calls[1].outcome.complete(
                RefreshOutcome(testCached(temperatureC = 22.0), null)
            )
            advanceUntilIdle()
            assertEquals(22.0, vm.home.value.cached!!.forecast.current.temperatureC, 0.0)
            assertEquals(1, deps.widgets.updates.get())

            // A'nın geç yanıtı B'nin state'ini, widget'ını veya bildirimini ezmemeli.
            deps.weather.calls[0].outcome.complete(
                RefreshOutcome(testCached(temperatureC = 11.0), null)
            )
            advanceUntilIdle()
            assertEquals("b", vm.home.value.city?.id)
            assertEquals(22.0, vm.home.value.cached!!.forecast.current.temperatureC, 0.0)
            assertEquals(1, deps.widgets.updates.get())
            assertFalse(
                deps.notifications.liveShows.any {
                    it.cityName == "A" && it.forecast.current.temperatureC == 11.0
                }
            )
            assertTrue(
                deps.notifications.liveShows.any {
                    it.cityName == "B" && it.forecast.current.temperatureC == 22.0
                }
            )
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun sameCityDoubleRefresh_latestResponseWinsAndStaleResponseIsIgnored() = vmTest {
        val cityA = testCity("a", "A")
        val deps = TestContainer(cities = FakeCityRepository(listOf(cityA), cityA.id))
        deps.cacheStore.entries["a"] = testCached(temperatureC = 10.0)
        deps.weather.autoRespond = null
        val vm = deps.homeViewModel()
        try {
            advanceUntilIdle()
            assertEquals(1, deps.weather.calls.size)

            vm.refreshHome(force = true)
            advanceUntilIdle()
            assertEquals(2, deps.weather.calls.size)
            assertTrue(deps.weather.calls[0].cancelled)
            assertFalse(deps.weather.calls[1].cancelled)

            deps.weather.calls[1].outcome.complete(
                RefreshOutcome(testCached(fetchedAt = 5000L, temperatureC = 25.0), null)
            )
            advanceUntilIdle()
            assertEquals(25.0, vm.home.value.cached!!.forecast.current.temperatureC, 0.0)
            assertEquals(1, deps.widgets.updates.get())

            deps.weather.calls[0].outcome.complete(
                RefreshOutcome(testCached(fetchedAt = 1000L, temperatureC = 15.0), null)
            )
            advanceUntilIdle()
            assertEquals(25.0, vm.home.value.cached!!.forecast.current.temperatureC, 0.0)
            assertEquals(1, deps.widgets.updates.get())
            assertEquals(
                1,
                deps.notifications.liveShows.count {
                    it.cityName == "A" && it.forecast.current.temperatureC == 25.0
                }
            )
            assertEquals(
                0,
                deps.notifications.liveShows.count {
                    it.cityName == "A" && it.forecast.current.temperatureC == 15.0
                }
            )
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun settingsChanges_refreshRelevantSettingsAndSyncLiveNotification() = vmTest {
        val cityA = testCity("a", "A")
        val deps = TestContainer(cities = FakeCityRepository(listOf(cityA), cityA.id))
        deps.cacheStore.entries["a"] = testCached(temperatureC = 10.0)
        deps.weather.autoRespond = { _, _, _ ->
            RefreshOutcome(testCached(fetchedAt = 2000L, temperatureC = 12.0), null)
        }
        val homeVm = deps.homeViewModel()
        val settingsVm = deps.settingsViewModel()
        try {
            advanceUntilIdle()
            assertEquals(1, deps.weather.calls.size)
            assertEquals(12.0, homeVm.home.value.cached!!.forecast.current.temperatureC, 0.0)
            assertEquals(1, deps.widgets.updates.get())
            val showsAfterInitial = deps.notifications.liveShows.size

            settingsVm.updateSettings { it.copy(theme = ThemeMode.DARK) }
            advanceUntilIdle()
            assertEquals(1, deps.weather.calls.size)
            assertEquals(showsAfterInitial, deps.notifications.liveShows.size)
            assertEquals(ThemeMode.DARK, settingsVm.settings.value.theme)
            assertEquals(ThemeMode.DARK, homeVm.settings.value.theme)

            settingsVm.updateSettings { it.copy(model = ForecastModel.ECMWF) }
            advanceUntilIdle()
            assertEquals(2, deps.weather.calls.size)
            assertEquals(ForecastModel.ECMWF, deps.weather.calls.last().settings.model)

            val showsBeforeUnit = deps.notifications.liveShows.size
            val widgetsBeforeUnit = deps.widgets.updates.get()
            settingsVm.updateSettings { it.copy(tempUnit = TempUnit.FAHRENHEIT) }
            advanceUntilIdle()
            assertEquals(2, deps.weather.calls.size)
            assertEquals(widgetsBeforeUnit, deps.widgets.updates.get())
            assertEquals(showsBeforeUnit + 1, deps.notifications.liveShows.size)
            assertEquals(TempUnit.FAHRENHEIT, deps.notifications.liveShows.last().settings.tempUnit)

            settingsVm.updateSettings { it.copy(liveNotificationEnabled = false) }
            advanceUntilIdle()
            assertEquals(2, deps.weather.calls.size)
            assertFalse(deps.notifications.liveShows.last().settings.liveNotificationEnabled)
        } finally {
            homeVm.viewModelScope.cancel()
            settingsVm.viewModelScope.cancel()
        }
    }

    @Test
    fun modelChange_forcesRefreshEvenWhenCacheIsFresh() = vmTest {
        val cityA = testCity("a", "A")
        val deps = TestContainer(cities = FakeCityRepository(listOf(cityA), cityA.id))
        deps.cacheStore.entries["a"] = testCached(
            fetchedAt = System.currentTimeMillis(),
            temperatureC = 10.0
        )
        deps.weather.autoRespond = { _, _, _ ->
            RefreshOutcome(
                testCached(fetchedAt = System.currentTimeMillis(), temperatureC = 12.0),
                null
            )
        }
        val homeVm = deps.homeViewModel()
        val settingsVm = deps.settingsViewModel()
        try {
            advanceUntilIdle()
            assertEquals(1, deps.weather.calls.size)

            // Önbellek taze olsa bile model değişimi zorunlu yenileme yapmalı.
            settingsVm.updateSettings { it.copy(model = ForecastModel.ICON) }
            advanceUntilIdle()
            assertEquals(2, deps.weather.calls.size)
            assertEquals(ForecastModel.ICON, deps.weather.calls.last().settings.model)
            assertEquals(ForecastModel.ICON, homeVm.settings.value.model)
            assertEquals(12.0, homeVm.home.value.cached!!.forecast.current.temperatureC, 0.0)
        } finally {
            homeVm.viewModelScope.cancel()
            settingsVm.viewModelScope.cancel()
        }
    }

    @Test
    fun activeCityFlow_switchesCitiesUpdatesMetadataAndFallsBackOnRemoval() = vmTest {
        val cityA = testCity("a", "A")
        val cityB = testCity("b", "B")
        val deps = TestContainer(cities = FakeCityRepository(listOf(cityA, cityB), cityA.id))
        deps.cacheStore.entries["a"] = testCached(temperatureC = 10.0)
        deps.cacheStore.entries["b"] = testCached(temperatureC = 20.0)
        deps.weather.autoRespond = { city, _, _ ->
            val temp = if (city.id == "a") 11.0 else 22.0
            RefreshOutcome(testCached(fetchedAt = 3000L, temperatureC = temp), null)
        }
        val homeVm = deps.homeViewModel()
        val citiesVm = deps.citiesViewModel()
        try {
            advanceUntilIdle()
            assertEquals("a", homeVm.home.value.city?.id)
            assertEquals(11.0, homeVm.home.value.cached!!.forecast.current.temperatureC, 0.0)
            assertTrue(homeVm.initialized.value)
            assertEquals(1, deps.weather.calls.size)
            assertEquals(1, deps.widgets.updates.get())

            citiesVm.selectCity("b")
            advanceUntilIdle()
            assertEquals("b", citiesVm.selectedCityId.value)
            assertEquals("b", homeVm.selectedCityId.value)
            assertEquals("b", homeVm.home.value.city?.id)
            assertEquals(22.0, homeVm.home.value.cached!!.forecast.current.temperatureC, 0.0)
            assertEquals(2, deps.weather.calls.size)
            assertEquals("b", deps.weather.calls.last().city.id)
            assertEquals("B", deps.notifications.liveShows.last().cityName)
            assertEquals("b", deps.notifications.liveShows.last().cityId)
            assertEquals(2, deps.widgets.updates.get())

            // Aynı id ve koordinat yalnızca ad değiştirirse yenileme yapılmaz, state güncellenir.
            val renamedB = cityB.copy(name = "B Yeni")
            deps.cities.citiesState.value = listOf(cityA, renamedB)
            advanceUntilIdle()
            assertEquals(2, deps.weather.calls.size)
            assertEquals("B Yeni", homeVm.home.value.city?.name)
            assertEquals(22.0, homeVm.home.value.cached!!.forecast.current.temperatureC, 0.0)

            // Seçili şehir kaldırılınca ilk şehre düşülür ve önbelleği temizlenir.
            citiesVm.removeCity(renamedB)
            advanceUntilIdle()
            assertEquals("b", deps.cacheStore.removed.single())
            assertEquals("a", citiesVm.selectedCityId.value)
            assertEquals("a", homeVm.selectedCityId.value)
            assertEquals("a", homeVm.home.value.city?.id)
            assertEquals(11.0, homeVm.home.value.cached!!.forecast.current.temperatureC, 0.0)
            assertEquals(3, deps.weather.calls.size)

            // Son şehir de kaldırılınca Ana Sayfa temizlenir ve canlı bildirim iptal edilir.
            citiesVm.removeCity(cityA)
            advanceUntilIdle()
            assertNull(citiesVm.selectedCityId.value)
            assertNull(homeVm.selectedCityId.value)
            assertNull(homeVm.home.value.city)
            assertNull(homeVm.home.value.cached)
            assertTrue(deps.notifications.cancelCount.get() >= 1)
        } finally {
            homeVm.viewModelScope.cancel()
            citiesVm.viewModelScope.cancel()
        }
    }

    @Test
    fun notificationTriggers_fireOnlyOnSuccessfulRefreshAndCancelWhenNoCity() = vmTest {
        val cityA = testCity("a", "A")
        val deps = TestContainer(cities = FakeCityRepository(listOf(cityA), cityA.id))
        deps.cacheStore.entries["a"] = testCached(temperatureC = 10.0)
        deps.weather.autoRespond = null
        val homeVm = deps.homeViewModel()
        val settingsVm = deps.settingsViewModel()
        try {
            advanceUntilIdle()
            assertEquals(1, deps.notifications.liveShows.size)
            assertEquals(10.0, deps.notifications.liveShows.single().forecast.current.temperatureC, 0.0)
            assertEquals("a", deps.notifications.liveShows.single().cityId)
            assertEquals(0, deps.widgets.updates.get())

            // Başarısız yenileme widget/bildirim tetiklemez; önbellekteki veri korunur.
            deps.weather.calls.single().outcome.complete(
                RefreshOutcome(testCached(temperatureC = 10.0), WeatherError.Network)
            )
            advanceUntilIdle()
            assertEquals(WeatherError.Network, homeVm.home.value.error)
            assertEquals(10.0, homeVm.home.value.cached!!.forecast.current.temperatureC, 0.0)
            assertEquals(1, deps.notifications.liveShows.size)
            assertEquals(0, deps.widgets.updates.get())

            settingsVm.updateSettings { it.copy(liveNotificationEnabled = false) }
            advanceUntilIdle()
            assertFalse(deps.notifications.liveShows.last().settings.liveNotificationEnabled)

            // Şehri kaldır: Ana Sayfa temizlenir ve canlı bildirim iptal edilir.
            deps.cities.removeCity(cityA.id)
            advanceUntilIdle()
            assertNull(homeVm.home.value.city)
            assertNull(homeVm.home.value.cached)
            assertTrue(deps.notifications.cancelCount.get() >= 1)
            val cancelAfterRemove = deps.notifications.cancelCount.get()
            val showsAfterRemove = deps.notifications.liveShows.size

            // P1-01: şehir/önbellek yokken açma da eski canlı bildirimi temizler (iptal çağrısı).
            settingsVm.updateSettings { it.copy(liveNotificationEnabled = true) }
            advanceUntilIdle()
            assertEquals(cancelAfterRemove + 1, deps.notifications.cancelCount.get())
            assertEquals(showsAfterRemove, deps.notifications.liveShows.size)

            // Şehir yokken kapatma da iptal çağrısı üretir.
            settingsVm.updateSettings { it.copy(liveNotificationEnabled = false) }
            advanceUntilIdle()
            assertEquals(cancelAfterRemove + 2, deps.notifications.cancelCount.get())
        } finally {
            homeVm.viewModelScope.cancel()
            settingsVm.viewModelScope.cancel()
        }
    }

    @Test
    fun notificationTriggers_doNotFireWhenSuccessfulOutcomeHasNoCachedData() = vmTest {
        val cityA = testCity("a", "A")
        val deps = TestContainer(cities = FakeCityRepository(listOf(cityA), cityA.id))
        deps.weather.autoRespond = { _, _, _ -> RefreshOutcome(null, null) }
        val vm = deps.homeViewModel()
        try {
            advanceUntilIdle()
            assertEquals("a", vm.home.value.city?.id)
            assertNull(vm.home.value.cached)
            assertEquals(0, deps.notifications.liveShows.size)
            assertEquals(0, deps.widgets.updates.get())
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun useCurrentLocation_updatesAndSelectsGpsCityWithNearestRegion() = vmTest {
        val cityA = testCity("a", "A")
        val deps = TestContainer(cities = FakeCityRepository(listOf(cityA), cityA.id))
        deps.location.point = GeoPoint(41.01, 28.95)
        val vm = deps.homeViewModel()
        try {
            advanceUntilIdle()
            vm.useCurrentLocation()
            advanceUntilIdle()

            val gpsCity = deps.cities.citiesState.value.first()
            assertEquals(HomeViewModel.GPS_CITY_ID, gpsCity.id)
            assertTrue(gpsCity.isGps)
            assertEquals("Mevcut Konum", gpsCity.name)
            assertEquals("İstanbul, Türkiye", gpsCity.region)
            assertEquals(HomeViewModel.GPS_CITY_ID, deps.cities.selectedState.value)
            assertEquals(HomeViewModel.GPS_CITY_ID, vm.home.value.city?.id)
            assertEquals("Konum güncellendi.", vm.message.value)
            assertFalse(vm.locationBusy.value)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun useCurrentLocation_whenSelectionChangesDuringRequest_doesNotStealSelection() = vmTest {
        val cityA = testCity("a", "A")
        val cityB = testCity("b", "B")
        val deps = TestContainer(cities = FakeCityRepository(listOf(cityA, cityB), cityA.id))
        val gate = CompletableDeferred<GeoPoint?>()
        deps.location.handler = { gate.await() }
        val vm = deps.homeViewModel()
        try {
            advanceUntilIdle()
            vm.useCurrentLocation()
            advanceUntilIdle()
            assertTrue(vm.locationBusy.value)

            // Kullanıcı konum isteği sürerken başka şehri seçer.
            deps.cities.selectedState.value = "b"
            advanceUntilIdle()
            assertEquals("b", vm.selectedCityId.value)

            gate.complete(GeoPoint(39.9334, 32.8597))
            advanceUntilIdle()
            val gpsCity = deps.cities.citiesState.value.first()
            assertEquals(HomeViewModel.GPS_CITY_ID, gpsCity.id)
            assertEquals("Ankara, Türkiye", gpsCity.region)
            assertEquals("b", deps.cities.selectedState.value)
            assertEquals("b", vm.home.value.city?.id)
            assertEquals("Konum güncellendi.", vm.message.value)
            assertFalse(vm.locationBusy.value)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun useCurrentLocation_invalidPointAndPermissionDeniedSetMessages() = vmTest {
        val cityA = testCity("a", "A")
        val deps = TestContainer(cities = FakeCityRepository(listOf(cityA), cityA.id))
        val vm = deps.homeViewModel()
        try {
            advanceUntilIdle()
            vm.useCurrentLocation()
            advanceUntilIdle()
            assertEquals("Konum alınamadı. Şehri listeden seçebilirsiniz.", vm.message.value)
            assertEquals("a", deps.cities.selectedState.value)
            assertFalse(vm.locationBusy.value)
            vm.consumeMessage()
            assertNull(vm.message.value)

            vm.onLocationPermissionDenied()
            assertEquals("Konum izni verilmedi. Şehri listeden seçebilirsiniz.", vm.message.value)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun initialLoad_exposesCachedDataWhileRefreshIsInFlightThenAppliesOutcome() = vmTest {
        val cityA = testCity("a", "A")
        val deps = TestContainer(cities = FakeCityRepository(listOf(cityA), cityA.id))
        deps.cacheStore.entries["a"] = testCached(fetchedAt = 1_000L, temperatureC = 10.0)
        deps.weather.autoRespond = null
        val vm = deps.homeViewModel()
        try {
            advanceUntilIdle()
            val loading = vm.home.value
            assertEquals(cityA, loading.city)
            assertEquals(10.0, loading.cached!!.forecast.current.temperatureC, 0.0)
            assertFalse(loading.isLoading)
            assertTrue(loading.isRefreshing)
            assertNull(loading.error)
            assertEquals(1, deps.weather.calls.size)
            assertEquals(1, deps.notifications.liveShows.size)
            assertEquals(0, deps.widgets.updates.get())

            deps.weather.calls.single().outcome.complete(
                RefreshOutcome(testCached(fetchedAt = 2_000L, temperatureC = 15.0), null)
            )
            advanceUntilIdle()
            val done = vm.home.value
            assertFalse(done.isLoading)
            assertFalse(done.isRefreshing)
            assertNull(done.error)
            assertEquals(15.0, done.cached!!.forecast.current.temperatureC, 0.0)
            assertEquals(1, deps.widgets.updates.get())
            assertEquals(2, deps.notifications.liveShows.size)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun refreshHome_notForced_skipsFreshCacheAndRefreshesStaleCache() = vmTest {
        val cityA = testCity("a", "A")
        val deps = TestContainer(cities = FakeCityRepository(listOf(cityA), cityA.id))
        deps.cacheStore.entries["a"] = testCached(fetchedAt = 0L, temperatureC = 10.0)
        var responses = 0
        deps.weather.autoRespond = { _, _, _ ->
            responses++
            if (responses == 1) {
                RefreshOutcome(testCached(fetchedAt = 0L, temperatureC = 12.0), null)
            } else {
                RefreshOutcome(
                    testCached(fetchedAt = System.currentTimeMillis(), temperatureC = 13.0),
                    null
                )
            }
        }
        val vm = deps.homeViewModel()
        try {
            advanceUntilIdle()
            assertEquals(1, deps.weather.calls.size)
            assertEquals(0L, vm.home.value.cached!!.fetchedAt)

            // Önbellek bayat olduğu için zorlamasız yenileme ağ çağrısı yapar.
            vm.refreshHome(force = false)
            advanceUntilIdle()
            assertEquals(2, deps.weather.calls.size)
            assertEquals(13.0, vm.home.value.cached!!.forecast.current.temperatureC, 0.0)

            // Önbellek taze olduğu için zorlamasız yenileme ağ çağrısı yapmaz.
            vm.refreshHome(force = false)
            advanceUntilIdle()
            assertEquals(2, deps.weather.calls.size)

            // Zorlamalı yenileme taze önbellekte de çalışır.
            vm.refreshHome(force = true)
            advanceUntilIdle()
            assertEquals(3, deps.weather.calls.size)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun refreshIfStale_skipsWhileBusyAndWhenFresh_refreshesWhenStaleAndIdle() = vmTest {
        val cityA = testCity("a", "A")
        val deps = TestContainer(cities = FakeCityRepository(listOf(cityA), cityA.id))
        deps.cacheStore.entries["a"] = testCached(fetchedAt = 0L, temperatureC = 10.0)
        deps.weather.autoRespond = null
        val vm = deps.homeViewModel()
        try {
            advanceUntilIdle()
            assertEquals(1, deps.weather.calls.size)
            assertTrue(vm.home.value.isRefreshing)

            // Yenileme sürerken ikinci istek yapılmaz.
            vm.refreshIfStale()
            advanceUntilIdle()
            assertEquals(1, deps.weather.calls.size)

            // Bayat sonuçla biten yenilemeden sonra taze değilse yeniden başlatılır.
            deps.weather.calls.single().outcome.complete(
                RefreshOutcome(testCached(fetchedAt = 0L, temperatureC = 12.0), null)
            )
            advanceUntilIdle()
            assertFalse(vm.home.value.isRefreshing)
            assertTrue(vm.home.value.cached!!.fetchedAt == 0L)

            deps.weather.autoRespond = { _, _, _ ->
                RefreshOutcome(
                    testCached(fetchedAt = System.currentTimeMillis(), temperatureC = 14.0),
                    null
                )
            }
            vm.refreshIfStale()
            advanceUntilIdle()
            assertEquals(2, deps.weather.calls.size)
            assertEquals(14.0, vm.home.value.cached!!.forecast.current.temperatureC, 0.0)

            // Artık taze olduğu için ek çağrı yapılmaz.
            vm.refreshIfStale()
            advanceUntilIdle()
            assertEquals(2, deps.weather.calls.size)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun refreshFailure_keepsCachedDataClearsFlagsAndRetryClearsError() = vmTest {
        val cityA = testCity("a", "A")
        val deps = TestContainer(cities = FakeCityRepository(listOf(cityA), cityA.id))
        val previous = testCached(fetchedAt = 1_000L, temperatureC = 10.0)
        deps.cacheStore.entries["a"] = previous
        deps.weather.autoRespond = null
        val vm = deps.homeViewModel()
        try {
            advanceUntilIdle()
            assertEquals(1, deps.weather.calls.size)

            deps.weather.calls.single().outcome.complete(
                RefreshOutcome(previous, WeatherError.Network)
            )
            advanceUntilIdle()
            val failed = vm.home.value
            assertEquals(WeatherError.Network, failed.error)
            assertEquals(previous, failed.cached)
            assertFalse(failed.isLoading)
            assertFalse(failed.isRefreshing)
            assertEquals(1, deps.notifications.liveShows.size)
            assertEquals(0, deps.widgets.updates.get())

            deps.weather.autoRespond = { _, _, _ ->
                RefreshOutcome(testCached(fetchedAt = 2_000L, temperatureC = 20.0), null)
            }
            vm.refreshHome()
            advanceUntilIdle()
            val recovered = vm.home.value
            assertNull(recovered.error)
            assertEquals(20.0, recovered.cached!!.forecast.current.temperatureC, 0.0)
            assertFalse(recovered.isLoading)
            assertFalse(recovered.isRefreshing)
            assertEquals(1, deps.widgets.updates.get())
            assertEquals(
                1,
                deps.notifications.liveShows.count {
                    it.cityName == "A" && it.forecast.current.temperatureC == 20.0
                }
            )
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun settingsServerPresetAndRainThreshold_refreshAndSyncLiveNotificationAsExpected() = vmTest {
        val cityA = testCity("a", "A")
        val deps = TestContainer(cities = FakeCityRepository(listOf(cityA), cityA.id))
        deps.cacheStore.entries["a"] = testCached(fetchedAt = 1_000L, temperatureC = 10.0)
        deps.weather.autoRespond = { _, _, _ ->
            RefreshOutcome(testCached(fetchedAt = 2_000L, temperatureC = 12.0), null)
        }
        val homeVm = deps.homeViewModel()
        val settingsVm = deps.settingsViewModel()
        try {
            advanceUntilIdle()
            assertEquals(1, deps.weather.calls.size)

            settingsVm.updateSettings {
                it.copy(
                    serverPreset = ServerPreset.CUSTOM,
                    customServerUrl = "https://ornek.example.com"
                )
            }
            advanceUntilIdle()
            assertEquals(2, deps.weather.calls.size)
            assertEquals(ServerPreset.CUSTOM, deps.weather.calls.last().settings.serverPreset)
            assertEquals(
                "https://ornek.example.com",
                deps.weather.calls.last().settings.customServerUrl
            )

            settingsVm.updateSettings { it.copy(customServerUrl = "https://yeni.example.com") }
            advanceUntilIdle()
            assertEquals(3, deps.weather.calls.size)
            val showsBeforeRainThreshold = deps.notifications.liveShows.size

            settingsVm.updateSettings { it.copy(rainThresholdPercent = 70) }
            advanceUntilIdle()
            assertEquals(3, deps.weather.calls.size)
            assertEquals(showsBeforeRainThreshold + 1, deps.notifications.liveShows.size)
            assertEquals(70, deps.notifications.liveShows.last().settings.rainThresholdPercent)

            settingsVm.updateSettings { it.copy(theme = ThemeMode.LIGHT) }
            advanceUntilIdle()
            assertEquals(3, deps.weather.calls.size)
            assertEquals(showsBeforeRainThreshold + 1, deps.notifications.liveShows.size)
        } finally {
            homeVm.viewModelScope.cancel()
            settingsVm.viewModelScope.cancel()
        }
    }

    @Test
    fun useCurrentLocation_whileBusyIgnoresSecondCallAndHandlesMissingNearestCity() = vmTest {
        val cityA = testCity("a", "A")
        val gate = CompletableDeferred<GeoPoint?>()
        var locationCalls = 0
        val deps = TestContainer(
            cities = FakeCityRepository(listOf(cityA), cityA.id),
            catalog = FakeCityCatalog(emptyList())
        )
        deps.location.handler = {
            locationCalls++
            gate.await()
        }
        val vm = deps.homeViewModel()
        try {
            advanceUntilIdle()
            vm.useCurrentLocation()
            advanceUntilIdle()
            assertTrue(vm.locationBusy.value)

            vm.useCurrentLocation()
            advanceUntilIdle()
            assertEquals(1, locationCalls)
            assertTrue(vm.locationBusy.value)

            gate.complete(GeoPoint(41.01, 28.95))
            advanceUntilIdle()
            assertEquals(1, locationCalls)
            assertFalse(vm.locationBusy.value)
            val gpsCity = deps.cities.citiesState.value.first()
            assertEquals(HomeViewModel.GPS_CITY_ID, gpsCity.id)
            assertEquals("", gpsCity.region)
            assertEquals("Türkiye", gpsCity.displayRegion)
            assertEquals(HomeViewModel.GPS_CITY_ID, deps.cities.selectedState.value)
            assertEquals("Konum güncellendi.", vm.message.value)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun useCurrentLocation_whenGpsCityIdChanges_removesObsoleteGpsCacheAndMemoryEntry() = vmTest {
        val oldGps = testCity("gps_old", "Mevcut Konum", latitude = 40.0, longitude = 30.0, isGps = true)
        val cityA = testCity("a", "A")
        val deps = TestContainer(
            cities = FakeCityRepository(listOf(oldGps, cityA), oldGps.id)
        )
        deps.cacheStore.entries["gps_old"] = testCached(fetchedAt = 1_000L, temperatureC = 10.0)
        deps.location.point = GeoPoint(41.01, 28.95)
        val vm = deps.homeViewModel()
        try {
            advanceUntilIdle()
            assertTrue(vm.cityCaches.value.containsKey("gps_old"))

            vm.useCurrentLocation()
            advanceUntilIdle()

            assertEquals(listOf("gps_old"), deps.cacheStore.removed)
            assertFalse(vm.cityCaches.value.containsKey("gps_old"))
            assertFalse(deps.cacheStore.entries.containsKey("gps_old"))
            assertEquals(HomeViewModel.GPS_CITY_ID, deps.cities.selectedState.value)
            assertEquals(HomeViewModel.GPS_CITY_ID, vm.home.value.city?.id)
            assertEquals("Konum güncellendi.", vm.message.value)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun rainSignal_readsSharedRainSignalForRadarContextLineAndHidesWithoutData() = vmTest {
        val cityA = testCity("a", "İstanbul")
        val deps = TestContainer(cities = FakeCityRepository(listOf(cityA), cityA.id))
        deps.cacheStore.entries["a"] = testCached(fetchedAt = System.currentTimeMillis())
        val vm = deps.homeViewModel()
        try {
            advanceUntilIdle()
            val signal = vm.rainSignal.value
            assertTrue(signal != null)
            assertEquals("İstanbul", signal!!.cityName)
            assertEquals(
                "Tahmin: Önümüzdeki 2 saatte yağış beklenmiyor",
                RadarContextPolicy.rainSummary(signal, signal.fetchedAt)
            )
        } finally {
            vm.viewModelScope.cancel()
        }

        val emptyDeps = TestContainer()
        val emptyVm = emptyDeps.homeViewModel()
        try {
            advanceUntilIdle()
            assertNull(emptyVm.rainSignal.value)
            assertNull(RadarContextPolicy.rainSummary(emptyVm.rainSignal.value, System.currentTimeMillis()))
        } finally {
            emptyVm.viewModelScope.cancel()
        }
    }

    // ------------------------------------------------------------ v0.2.0: çoklu şehir önbelleği

    @Test
    fun cityCaches_holdsEveryRegisteredCity_updatesOnRefresh_andPrunesRemoved() = vmTest {
        val cityA = testCity("a", "İstanbul")
        val cityB = testCity("b", "Ankara")
        val deps = TestContainer(cities = FakeCityRepository(listOf(cityA, cityB), cityA.id))
        deps.cacheStore.entries["a"] = testCached(fetchedAt = 1_000L, temperatureC = 10.0)
        deps.cacheStore.entries["b"] = testCached(fetchedAt = 2_000L, temperatureC = 20.0)
        deps.weather.autoRespond = { city, _, _ ->
            RefreshOutcome(
                testCached(
                    fetchedAt = 5_000L,
                    temperatureC = if (city.id == "a") 12.0 else 22.0
                ),
                null
            )
        }
        val vm = deps.homeViewModel()
        try {
            advanceUntilIdle()
            // Tüm kayıtlı şehirlerin önbelleği diskten yüklenir (seçili olmayan dahil).
            assertEquals(setOf("a", "b"), vm.cityCaches.value.keys)
            assertEquals(12.0, vm.cityCaches.value.getValue("a").forecast.current.temperatureC, 0.0)
            assertEquals(20.0, vm.cityCaches.value.getValue("b").forecast.current.temperatureC, 0.0)

            // Şehir değişimi: seçili olmayan şehrin kaydı korunur, yeni seçili tazelenir.
            deps.cities.selectCity("b")
            advanceUntilIdle()
            assertEquals(12.0, vm.cityCaches.value.getValue("a").forecast.current.temperatureC, 0.0)
            assertEquals(22.0, vm.cityCaches.value.getValue("b").forecast.current.temperatureC, 0.0)
            assertEquals(22.0, vm.home.value.cached!!.forecast.current.temperatureC, 0.0)
            assertEquals("b", vm.home.value.city?.id)

            // Silinen şehrin kaydı temizlenir; kalan şehir seçili olur.
            deps.cities.removeCity("b")
            advanceUntilIdle()
            assertEquals(setOf("a"), vm.cityCaches.value.keys)
            assertEquals("a", vm.home.value.city?.id)
            assertEquals("a", deps.cities.selectedState.value)
            assertEquals(12.0, vm.cityCaches.value.getValue("a").forecast.current.temperatureC, 0.0)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun cityCaches_failedRefreshWithoutCachedData_keepsPreviousEntry() = vmTest {
        val cityA = testCity("a", "İstanbul")
        val deps = TestContainer(cities = FakeCityRepository(listOf(cityA), cityA.id))
        deps.cacheStore.entries["a"] = testCached(fetchedAt = 1_000L, temperatureC = 10.0)
        deps.weather.autoRespond = { _, _, _ -> RefreshOutcome(null, WeatherError.Network) }
        val vm = deps.homeViewModel()
        try {
            advanceUntilIdle()
            assertEquals("a", vm.home.value.city?.id)
            assertEquals(10.0, vm.cityCaches.value.getValue("a").forecast.current.temperatureC, 0.0)
            assertEquals(10.0, vm.home.value.cached!!.forecast.current.temperatureC, 0.0)
            assertEquals(WeatherError.Network, vm.home.value.error)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun cityCaches_lateRefreshForRemovedCityIsNotReinserted() = vmTest {
        val cityA = testCity("a", "İstanbul")
        val cityB = testCity("b", "Ankara")
        val deps = TestContainer(cities = FakeCityRepository(listOf(cityA, cityB), cityA.id))
        deps.cacheStore.entries["a"] = testCached(fetchedAt = 1_000L, temperatureC = 10.0)
        deps.cacheStore.entries["b"] = testCached(fetchedAt = 2_000L, temperatureC = 20.0)
        deps.weather.ignoreCancellation = true
        deps.weather.autoRespond = null
        val vm = deps.homeViewModel()
        try {
            advanceUntilIdle()
            assertEquals("a", vm.home.value.city?.id)

            // A'nın yenilemesi tamamlanmadan B'ye geç, sonra B'yi sil.
            deps.cities.selectCity("b")
            advanceUntilIdle()
            val bCall = deps.weather.calls.last { it.city.id == "b" }
            deps.cities.removeCity("b")
            advanceUntilIdle()
            assertEquals(setOf("a"), vm.cityCaches.value.keys)

            // Silinen şehir için geç gelen başarılı yanıt haritaya geri yazılmaz.
            bCall.outcome.complete(RefreshOutcome(testCached(fetchedAt = 9_000L, temperatureC = 25.0), null))
            advanceUntilIdle()
            assertFalse(vm.cityCaches.value.containsKey("b"))
            assertEquals("a", vm.home.value.city?.id)

            // Kalan şehrin yenilemesi tamamlanınca harita güncellenir.
            deps.weather.calls.last { it.city.id == "a" }.outcome.complete(
                RefreshOutcome(testCached(fetchedAt = 9_500L, temperatureC = 11.0), null)
            )
            advanceUntilIdle()
            assertEquals(11.0, vm.cityCaches.value.getValue("a").forecast.current.temperatureC, 0.0)
            assertEquals(11.0, vm.home.value.cached!!.forecast.current.temperatureC, 0.0)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    // ------------------------------------------------------------ v0.2.0: canlı saat / rainSignal

    @Test
    fun rainSignal_recomputesWithLiveClockTicks() = vmTest {
        val cityA = testCity("a", "İstanbul")
        val deps = TestContainer(cities = FakeCityRepository(listOf(cityA), cityA.id))
        val baseNow = 1_000_000_000_000L
        deps.cacheStore.entries["a"] = testCached(fetchedAt = baseNow, temperatureC = 10.0)
        val ticker = MutableStateFlow(baseNow + 10L * 60_000L)
        val vm = HomeViewModel(
            settingsRepository = deps.settings,
            cityRepository = deps.cities,
            weatherRepository = deps.weather,
            notificationHelper = deps.notifications,
            widgetUpdater = deps.widgets,
            locationProvider = deps.location,
            cityCatalog = deps.catalog,
            clockTicker = ticker
        )
        try {
            advanceUntilIdle()
            val fresh = vm.rainSignal.value
            assertNotNull(fresh)
            assertEquals("İstanbul", fresh!!.cityName)
            assertFalse(fresh.isStale)
            assertEquals(10L * 60_000L, fresh.ageMs)

            // 60 sn'lik canlı saat tiki: yaş ve bayatlık önbellekteki current.time'a değil,
            // canlı saate göre yeniden hesaplanır (Radar bağlam satırı tazeliği doğru kalır).
            ticker.value = baseNow + 61L * 60_000L
            advanceUntilIdle()
            val stale = vm.rainSignal.value
            assertNotNull(stale)
            assertTrue(stale!!.isStale)
            assertEquals(61L * 60_000L, stale.ageMs)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun rainSignal_emptyCity_remainsNullWithClockTicker() = vmTest {
        val deps = TestContainer()
        val ticker = MutableStateFlow(1_000_000L)
        val vm = HomeViewModel(
            settingsRepository = deps.settings,
            cityRepository = deps.cities,
            weatherRepository = deps.weather,
            notificationHelper = deps.notifications,
            widgetUpdater = deps.widgets,
            locationProvider = deps.location,
            cityCatalog = deps.catalog,
            clockTicker = ticker
        )
        try {
            advanceUntilIdle()
            assertNull(vm.rainSignal.value)
            ticker.value = 2_000_000L
            advanceUntilIdle()
            assertNull(vm.rainSignal.value)
        } finally {
            vm.viewModelScope.cancel()
        }
    }


    // ------------------------------------------------------------ v0.2.0: P1-01 canlı bildirim

    @Test
    fun cachelessRefreshFailure_cancelsLiveNotification() = vmTest {
        val cityA = testCity("a", "A")
        val deps = TestContainer(cities = FakeCityRepository(listOf(cityA), cityA.id))
        deps.weather.autoRespond = { _, _, _ -> RefreshOutcome(null, WeatherError.Network) }
        val vm = deps.homeViewModel()
        try {
            advanceUntilIdle()
            assertEquals("a", vm.home.value.city?.id)
            assertNull(vm.home.value.cached)
            assertEquals(WeatherError.Network, vm.home.value.error)
            assertTrue(deps.notifications.liveShows.isEmpty())
            // loadCity başındaki temizlik + hata/önbelleksiz dalı: eski bildirim kalmaz.
            assertTrue(deps.notifications.cancelCount.get() >= 2)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun citySwitchToUncachedCity_withFailedRefresh_cancelsOldLiveNotification() = vmTest {
        val cityA = testCity("a", "A")
        val cityB = testCity("b", "B")
        val deps = TestContainer(cities = FakeCityRepository(listOf(cityA, cityB), cityA.id))
        deps.cacheStore.entries["a"] = testCached(fetchedAt = 1_000L, temperatureC = 10.0)
        deps.weather.autoRespond = { city, _, _ ->
            if (city.id == "b") {
                RefreshOutcome(null, WeatherError.Network)
            } else {
                RefreshOutcome(deps.cacheStore.entries[city.id], null)
            }
        }
        val vm = deps.homeViewModel()
        try {
            advanceUntilIdle()
            // A şehrinin canlı bildirimi gösterildi (önce önbellekten, sonra başarılı yenilemeden).
            assertEquals(2, deps.notifications.liveShows.count { it.cityName == "A" })
            val cancelBefore = deps.notifications.cancelCount.get()
            val showsBefore = deps.notifications.liveShows.size

            // B'ye geç: önbellek yok, yenileme ağ hatasıyla düşüyor → A'nın bildirimi kalmaz.
            deps.cities.selectCity("b")
            advanceUntilIdle()
            assertEquals("b", vm.home.value.city?.id)
            assertNull(vm.home.value.cached)
            assertEquals(WeatherError.Network, vm.home.value.error)
            assertEquals(showsBefore, deps.notifications.liveShows.size)
            assertTrue(deps.notifications.cancelCount.get() >= cancelBefore + 2)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun syncLiveNotification_withoutCachedData_cancelsEvenWhenLiveEnabled() = vmTest {
        val cityA = testCity("a", "A")
        val deps = TestContainer(cities = FakeCityRepository(listOf(cityA), cityA.id))
        deps.weather.autoRespond = { _, _, _ -> RefreshOutcome(null, null) }
        val vm = deps.homeViewModel()
        try {
            advanceUntilIdle()
            assertEquals("a", vm.home.value.city?.id)
            assertNull(vm.home.value.cached)
            assertTrue(deps.notifications.liveShows.isEmpty())
            val cancelBefore = deps.notifications.cancelCount.get()
            // Şehir var ama gösterilecek önbellek yok; canlı bildirim açık olsa bile eski
            // bildirim iptal edilir (P1-01).
            vm.syncLiveNotification()
            assertEquals(cancelBefore + 1, deps.notifications.cancelCount.get())
        } finally {
            vm.viewModelScope.cancel()
        }
    }

}
