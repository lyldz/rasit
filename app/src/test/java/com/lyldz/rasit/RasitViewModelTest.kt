package com.lyldz.rasit

import androidx.lifecycle.viewModelScope
import com.lyldz.rasit.data.DownloadResult
import com.lyldz.rasit.data.UpdateInfo
import com.lyldz.rasit.data.model.ForecastModel
import com.lyldz.rasit.data.model.TempUnit
import com.lyldz.rasit.data.model.ThemeMode
import com.lyldz.rasit.data.model.WeatherError
import com.lyldz.rasit.data.repository.RefreshOutcome
import com.lyldz.rasit.ui.RasitViewModel
import com.lyldz.rasit.ui.UpdateUiState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class RasitViewModelTest {

    private fun vmTest(block: suspend TestScope.() -> Unit) = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            block()
        } finally {
            Dispatchers.resetMain()
        }
    }

    private fun updateInfo(
        version: String = "99.0.0",
        downloadUrl: String = "https://github.com/lyldz/rasit/releases/download/v99.0.0/app-release.apk"
    ): UpdateInfo = UpdateInfo(
        version = version,
        downloadUrl = downloadUrl,
        notes = "",
        sizeBytes = 1024L
    )

    @Test
    fun citySwitch_lateResponseFromPreviousCityIsIgnored() = vmTest {
        val cityA = testCity("a", "A")
        val cityB = testCity("b", "B")
        val deps = TestContainer(cities = FakeCityRepository(listOf(cityA, cityB), cityA.id))
        deps.cacheStore.entries["a"] = testCached(temperatureC = 10.0)
        deps.cacheStore.entries["b"] = testCached(temperatureC = 20.0)
        deps.weather.ignoreCancellation = true
        deps.weather.autoRespond = null
        val vm = RasitViewModel(deps.container)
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
        val vm = RasitViewModel(deps.container)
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
        val vm = RasitViewModel(deps.container)
        try {
            advanceUntilIdle()
            assertEquals(1, deps.weather.calls.size)
            assertEquals(12.0, vm.home.value.cached!!.forecast.current.temperatureC, 0.0)
            assertEquals(1, deps.widgets.updates.get())
            val showsAfterInitial = deps.notifications.liveShows.size

            vm.updateSettings { it.copy(theme = ThemeMode.DARK) }
            advanceUntilIdle()
            assertEquals(1, deps.weather.calls.size)
            assertEquals(showsAfterInitial, deps.notifications.liveShows.size)

            vm.updateSettings { it.copy(model = ForecastModel.ECMWF) }
            advanceUntilIdle()
            assertEquals(2, deps.weather.calls.size)
            assertEquals(ForecastModel.ECMWF, deps.weather.calls.last().settings.model)

            val showsBeforeUnit = deps.notifications.liveShows.size
            val widgetsBeforeUnit = deps.widgets.updates.get()
            vm.updateSettings { it.copy(tempUnit = TempUnit.FAHRENHEIT) }
            advanceUntilIdle()
            assertEquals(2, deps.weather.calls.size)
            assertEquals(widgetsBeforeUnit, deps.widgets.updates.get())
            assertEquals(showsBeforeUnit + 1, deps.notifications.liveShows.size)
            assertEquals(TempUnit.FAHRENHEIT, deps.notifications.liveShows.last().settings.tempUnit)

            vm.updateSettings { it.copy(liveNotificationEnabled = false) }
            advanceUntilIdle()
            assertEquals(2, deps.weather.calls.size)
            assertFalse(deps.notifications.liveShows.last().settings.liveNotificationEnabled)
        } finally {
            vm.viewModelScope.cancel()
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
        val vm = RasitViewModel(deps.container)
        try {
            advanceUntilIdle()
            assertEquals("a", vm.home.value.city?.id)
            assertEquals(11.0, vm.home.value.cached!!.forecast.current.temperatureC, 0.0)
            assertTrue(vm.initialized.value)
            assertEquals(1, deps.weather.calls.size)
            assertEquals(1, deps.widgets.updates.get())

            vm.selectCity("b")
            advanceUntilIdle()
            assertEquals("b", vm.selectedCityId.value)
            assertEquals("b", vm.home.value.city?.id)
            assertEquals(22.0, vm.home.value.cached!!.forecast.current.temperatureC, 0.0)
            assertEquals(2, deps.weather.calls.size)
            assertEquals("b", deps.weather.calls.last().city.id)
            assertEquals("B", deps.notifications.liveShows.last().cityName)
            assertEquals(2, deps.widgets.updates.get())

            // Aynı id ve koordinat yalnızca ad değiştirirse yenileme yapılmaz, state güncellenir.
            val renamedB = cityB.copy(name = "B Yeni")
            deps.cities.citiesState.value = listOf(cityA, renamedB)
            advanceUntilIdle()
            assertEquals(2, deps.weather.calls.size)
            assertEquals("B Yeni", vm.home.value.city?.name)
            assertEquals(22.0, vm.home.value.cached!!.forecast.current.temperatureC, 0.0)

            // Seçili şehir kaldırılınca ilk şehre düşülür ve önbelleği temizlenir.
            vm.removeCity(renamedB)
            advanceUntilIdle()
            assertEquals("b", deps.cacheStore.removed.single())
            assertEquals("a", vm.selectedCityId.value)
            assertEquals("a", vm.home.value.city?.id)
            assertEquals(11.0, vm.home.value.cached!!.forecast.current.temperatureC, 0.0)
            assertEquals(3, deps.weather.calls.size)

            // Son şehir de kaldırılınca Ana Sayfa temizlenir ve canlı bildirim iptal edilir.
            vm.removeCity(cityA)
            advanceUntilIdle()
            assertNull(vm.selectedCityId.value)
            assertNull(vm.home.value.city)
            assertNull(vm.home.value.cached)
            assertTrue(deps.notifications.cancelCount.get() >= 1)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun addCity_selectsNewCityAndKeepsDuplicateBehavior() = vmTest {
        val cityA = testCity("a", "A")
        val deps = TestContainer(
            cities = FakeCityRepository(emptyList(), null),
            catalog = FakeCityCatalog(listOf())
        )
        deps.weather.autoRespond = { city, _, _ ->
            RefreshOutcome(testCached(temperatureC = if (city.id == "a") 11.0 else 12.0), null)
        }
        val vm = RasitViewModel(deps.container)
        try {
            advanceUntilIdle()
            assertNull(vm.home.value.city)
            assertTrue(vm.initialized.value)

            vm.addCity(cityA)
            advanceUntilIdle()
            assertEquals("a", vm.selectedCityId.value)
            assertEquals("a", vm.home.value.city?.id)
            assertEquals("A eklendi.", vm.message.value)
            vm.consumeMessage()
            assertNull(vm.message.value)

            vm.addCity(cityA)
            advanceUntilIdle()
            assertEquals(listOf(cityA), deps.cities.citiesState.value)
            assertEquals("A zaten kayıtlı.", vm.message.value)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun checkForUpdates_guardsConcurrentChecksAndAppliesLatestAttempt() = vmTest {
        val deps = TestContainer()
        val gate = CompletableDeferred<UpdateInfo?>()
        deps.updater.fetchLatestHandler = { gate.await() }
        val vm = RasitViewModel(deps.container)
        try {
            advanceUntilIdle()
            vm.checkForUpdates()
            advanceUntilIdle()
            assertEquals(UpdateUiState.Checking, vm.updateState.value)
            assertEquals(1, deps.updater.fetchCount.get())

            // Checking sırasında ikinci istek yok sayılır.
            vm.checkForUpdates()
            advanceUntilIdle()
            assertEquals(1, deps.updater.fetchCount.get())
            assertEquals(UpdateUiState.Checking, vm.updateState.value)

            val newer = updateInfo(version = "99.0.0")
            gate.complete(newer)
            advanceUntilIdle()
            assertEquals(UpdateUiState.Available(newer), vm.updateState.value)

            val gate2 = CompletableDeferred<UpdateInfo?>()
            deps.updater.fetchLatestHandler = { gate2.await() }
            vm.checkForUpdates()
            advanceUntilIdle()
            assertEquals(UpdateUiState.Checking, vm.updateState.value)
            assertEquals(2, deps.updater.fetchCount.get())
            gate2.complete(updateInfo(version = "0.0.1"))
            advanceUntilIdle()
            assertEquals(UpdateUiState.UpToDate, vm.updateState.value)

            val gate3 = CompletableDeferred<UpdateInfo?>()
            deps.updater.fetchLatestHandler = { gate3.await() }
            vm.checkForUpdates()
            advanceUntilIdle()
            gate3.complete(null)
            advanceUntilIdle()
            val failed = vm.updateState.value as UpdateUiState.Failed
            assertTrue(failed.message.contains("Güncelleme bilgisi alınamadı"))
            assertEquals(3, deps.updater.fetchCount.get())
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun updateDownload_waitsForForegroundBeforeInstalling() = vmTest {
        val deps = TestContainer()
        deps.foreground.state.value = false
        val apk = File.createTempFile("rasit-test-", ".apk")
        try {
            apk.writeText("apk")
            deps.updater.downloadHandler = { _, onProgress ->
                onProgress(512L, 1024L)
                DownloadResult.Ok(apk)
            }
            val info = updateInfo()
            val vm = RasitViewModel(deps.container)
            try {
                advanceUntilIdle()
                vm.startUpdateDownload(info)
                advanceUntilIdle()
                assertEquals(
                    UpdateUiState.ReadyToInstall(info, apk, autoInstall = true),
                    vm.updateState.value
                )
                assertTrue(deps.updater.installs.isEmpty())
                assertEquals(listOf(info), deps.updater.downloads)

                // Arka planda manuel kurulum ve resume kurulum ekranını açmaz.
                vm.installReadyUpdate()
                advanceUntilIdle()
                assertEquals(
                    UpdateUiState.ReadyToInstall(info, apk, autoInstall = true),
                    vm.updateState.value
                )
                vm.onUpdateResume()
                advanceUntilIdle()
                assertEquals(
                    UpdateUiState.ReadyToInstall(info, apk, autoInstall = true),
                    vm.updateState.value
                )
                assertTrue(deps.updater.installs.isEmpty())

                // Ön plana dönünce kurulum ekranı açılır.
                deps.foreground.state.value = true
                vm.onUpdateResume()
                advanceUntilIdle()
                assertEquals(UpdateUiState.Installing(info, apk), vm.updateState.value)
                assertEquals(listOf(apk), deps.updater.installs)

                // Kurulumdan dönüş ReadyToInstall(autoInstall=false) olur; manuel kurulum tekrar açar.
                vm.onUpdateResume()
                advanceUntilIdle()
                assertEquals(
                    UpdateUiState.ReadyToInstall(info, apk, autoInstall = false),
                    vm.updateState.value
                )
                vm.installReadyUpdate()
                advanceUntilIdle()
                assertEquals(UpdateUiState.Installing(info, apk), vm.updateState.value)
                assertEquals(2, deps.updater.installs.size)
            } finally {
                vm.viewModelScope.cancel()
            }
        } finally {
            apk.delete()
        }
    }

    @Test
    fun updateDownload_foregroundDirectInstallAndFailureSafety() = vmTest {
        val deps = TestContainer()
        deps.foreground.state.value = true
        val apk = File.createTempFile("rasit-test-", ".apk")
        try {
            apk.writeText("apk")
            val info = updateInfo()
            deps.updater.downloadHandler = { _, _ -> DownloadResult.Ok(apk) }
            val vm = RasitViewModel(deps.container)
            try {
                advanceUntilIdle()
                vm.startUpdateDownload(info)
                advanceUntilIdle()
                assertEquals(UpdateUiState.Installing(info, apk), vm.updateState.value)
                assertEquals(listOf(apk), deps.updater.installs)

                // İndirme hatası kurulum açmaz ve güvenli hata durumuna geçer.
                val info2 = updateInfo(
                    downloadUrl = "https://github.com/lyldz/rasit/releases/download/v99.0.0/app-release-2.apk"
                )
                deps.updater.downloadHandler = { _, _ -> DownloadResult.HashMismatch }
                vm.startUpdateDownload(info2)
                advanceUntilIdle()
                val failed = vm.updateState.value as UpdateUiState.Failed
                assertTrue(failed.message.contains("SHA-256"))
                assertEquals(info2, failed.info)
                assertEquals(1, deps.updater.installs.size)

                // Kurulum ekranı açılamazsa Failed döner.
                val info3 = updateInfo(
                    downloadUrl = "https://github.com/lyldz/rasit/releases/download/v99.0.0/app-release-3.apk"
                )
                deps.updater.downloadHandler = { _, _ -> DownloadResult.Ok(apk) }
                deps.updater.installHandler = { throw IllegalStateException("installer yok") }
                vm.startUpdateDownload(info3)
                advanceUntilIdle()
                val installFailed = vm.updateState.value as UpdateUiState.Failed
                assertEquals("Kurulum ekranı açılamadı.", installFailed.message)
                assertEquals(info3, installFailed.info)

                // APK dosyası bulunamazsa kurulum denenmeden Failed döner.
                val missing = File(apk.parentFile, "rasit-missing-${System.nanoTime()}.apk")
                assertFalse(missing.exists())
                val installsBeforeMissing = deps.updater.installs.size
                deps.updater.installHandler = {}
                deps.updater.downloadHandler = { _, _ -> DownloadResult.Ok(missing) }
                val info4 = updateInfo(
                    downloadUrl = "https://github.com/lyldz/rasit/releases/download/v99.0.0/app-release-4.apk"
                )
                vm.startUpdateDownload(info4)
                advanceUntilIdle()
                val missingFailed = vm.updateState.value as UpdateUiState.Failed
                assertTrue(missingFailed.message.contains("bulunamadı"))
                assertEquals(info4, missingFailed.info)
                assertEquals(installsBeforeMissing, deps.updater.installs.size)
            } finally {
                vm.viewModelScope.cancel()
            }
        } finally {
            apk.delete()
        }
    }

    @Test
    fun cancelUpdateDownload_preventsLateCompletionFromChangingState() = vmTest {
        val deps = TestContainer()
        val gate = CompletableDeferred<DownloadResult>()
        val apk = File.createTempFile("rasit-test-", ".apk")
        try {
            apk.writeText("apk")
            val info = updateInfo()
            deps.updater.downloadHandler = { _, _ -> gate.await() }
            val vm = RasitViewModel(deps.container)
            try {
                advanceUntilIdle()
                vm.startUpdateDownload(info)
                advanceUntilIdle()
                assertTrue(vm.updateState.value is UpdateUiState.Downloading)

                vm.cancelUpdateDownload()
                advanceUntilIdle()
                assertEquals(UpdateUiState.Available(info), vm.updateState.value)

                gate.complete(DownloadResult.Ok(apk))
                advanceUntilIdle()
                assertEquals(UpdateUiState.Available(info), vm.updateState.value)
                assertTrue(deps.updater.installs.isEmpty())
            } finally {
                vm.viewModelScope.cancel()
            }
        } finally {
            apk.delete()
        }
    }

    @Test
    fun notificationTriggers_fireOnlyOnSuccessfulRefreshAndCancelWhenNoCity() = vmTest {
        val cityA = testCity("a", "A")
        val deps = TestContainer(cities = FakeCityRepository(listOf(cityA), cityA.id))
        deps.cacheStore.entries["a"] = testCached(temperatureC = 10.0)
        deps.weather.autoRespond = null
        val vm = RasitViewModel(deps.container)
        try {
            advanceUntilIdle()
            assertEquals(1, deps.notifications.liveShows.size)
            assertEquals(10.0, deps.notifications.liveShows.single().forecast.current.temperatureC, 0.0)
            assertEquals(0, deps.widgets.updates.get())

            // Başarısız yenileme widget/bildirim tetiklemez; önbellekteki veri korunur.
            deps.weather.calls.single().outcome.complete(
                RefreshOutcome(testCached(temperatureC = 10.0), WeatherError.Network)
            )
            advanceUntilIdle()
            assertEquals(WeatherError.Network, vm.home.value.error)
            assertEquals(10.0, vm.home.value.cached!!.forecast.current.temperatureC, 0.0)
            assertEquals(1, deps.notifications.liveShows.size)
            assertEquals(0, deps.widgets.updates.get())

            vm.updateSettings { it.copy(liveNotificationEnabled = false) }
            advanceUntilIdle()
            assertFalse(deps.notifications.liveShows.last().settings.liveNotificationEnabled)

            // Şehri kaldır: Ana Sayfa temizlenir ve canlı bildirim iptal edilir.
            vm.removeCity(cityA)
            advanceUntilIdle()
            assertNull(vm.home.value.city)
            assertNull(vm.home.value.cached)
            assertTrue(deps.notifications.cancelCount.get() >= 1)
            val cancelAfterRemove = deps.notifications.cancelCount.get()
            val showsAfterRemove = deps.notifications.liveShows.size

            // Şehir yokken açma ek bildirim/iptal çağrısı üretmez.
            vm.updateSettings { it.copy(liveNotificationEnabled = true) }
            advanceUntilIdle()
            assertEquals(cancelAfterRemove, deps.notifications.cancelCount.get())
            assertEquals(showsAfterRemove, deps.notifications.liveShows.size)

            // Şehir yokken kapatma iptal çağrısı üretir.
            vm.updateSettings { it.copy(liveNotificationEnabled = false) }
            advanceUntilIdle()
            assertEquals(cancelAfterRemove + 1, deps.notifications.cancelCount.get())
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun notificationTriggers_doNotFireWhenSuccessfulOutcomeHasNoCachedData() = vmTest {
        val cityA = testCity("a", "A")
        val deps = TestContainer(cities = FakeCityRepository(listOf(cityA), cityA.id))
        deps.weather.autoRespond = { _, _, _ -> RefreshOutcome(null, null) }
        val vm = RasitViewModel(deps.container)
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
}
