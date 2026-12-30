@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.lyldz.rasit

import androidx.lifecycle.viewModelScope
import com.lyldz.rasit.data.model.Settings
import com.lyldz.rasit.data.model.WeatherError
import com.lyldz.rasit.data.model.WeatherException
import com.lyldz.rasit.ui.CitiesViewModel
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CitiesViewModelTest {

    @Test
    fun addCity_selectsNewCityClearsSearchAndKeepsDuplicateBehavior() = vmTest {
        val cityA = testCity("a", "A")
        val deps = TestContainer(cities = FakeCityRepository(emptyList(), null))
        val vm = deps.citiesViewModel()
        try {
            advanceUntilIdle()
            assertTrue(vm.geoEnabled.value)
            vm.onSearchQueryChange("an")
            assertEquals("an", vm.search.value.query)
            assertTrue(vm.search.value.localResults.isNotEmpty())

            vm.addCity(cityA)
            advanceUntilIdle()
            assertEquals(listOf(cityA), deps.cities.citiesState.value)
            assertEquals("a", vm.selectedCityId.value)
            assertEquals("A eklendi.", vm.message.value)
            assertTrue(vm.search.value.query.isEmpty())
            vm.consumeMessage()
            assertNull(vm.message.value)

            vm.onSearchQueryChange("an")
            vm.addCity(cityA)
            advanceUntilIdle()
            assertEquals(listOf(cityA), deps.cities.citiesState.value)
            assertEquals("A zaten kayıtlı.", vm.message.value)
            assertTrue(vm.search.value.query.isEmpty())
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun removeCity_removesCacheEntryAndKeepsRepositorySelectionInSync() = vmTest {
        val cityA = testCity("a", "A")
        val cityB = testCity("b", "B")
        val deps = TestContainer(cities = FakeCityRepository(listOf(cityA, cityB), cityB.id))
        deps.cacheStore.entries["b"] = testCached(temperatureC = 20.0)
        val vm = deps.citiesViewModel()
        try {
            advanceUntilIdle()
            vm.removeCity(cityB)
            advanceUntilIdle()
            assertEquals("b", deps.cacheStore.removed.single())
            assertEquals(listOf(cityA), deps.cities.citiesState.value)
            assertEquals("a", deps.cities.selectedState.value)
            assertEquals("a", vm.selectedCityId.value)
            assertEquals("B kaldırıldı.", vm.message.value)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun moveCity_reordersAndSelectCityOnlyExisting() = vmTest {
        val cityA = testCity("a", "A")
        val cityB = testCity("b", "B")
        val cityC = testCity("c", "C")
        val deps = TestContainer(cities = FakeCityRepository(listOf(cityA, cityB, cityC), cityA.id))
        val vm = deps.citiesViewModel()
        try {
            advanceUntilIdle()
            vm.moveCity("b", -1)
            advanceUntilIdle()
            assertEquals(listOf("b", "a", "c"), deps.cities.citiesState.value.map { it.id })

            vm.moveCity("a", 1)
            advanceUntilIdle()
            assertEquals(listOf("b", "c", "a"), deps.cities.citiesState.value.map { it.id })

            vm.moveCity("b", 1)
            advanceUntilIdle()
            assertEquals(listOf("c", "b", "a"), deps.cities.citiesState.value.map { it.id })

            vm.moveCity("missing", -1)
            vm.moveCity("c", 99)
            advanceUntilIdle()
            assertEquals(listOf("c", "b", "a"), deps.cities.citiesState.value.map { it.id })

            vm.selectCity("missing")
            advanceUntilIdle()
            assertEquals("a", vm.selectedCityId.value)

            vm.selectCity("c")
            advanceUntilIdle()
            assertEquals("c", vm.selectedCityId.value)
            assertEquals("c", deps.cities.selectedState.value)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun searchQuery_loadsLocalThenExternalResultsFiltersExistingAndLocalNames() = vmTest {
        val existingCity = testCity("geo:1", "Existing")
        val deps = TestContainer(cities = FakeCityRepository(listOf(existingCity), existingCity.id))
        val external = listOf(
            testCity("geo:1", "Existing"),
            testCity("geo:2", "Ankara"),
            testCity("geo:3", "Londra")
        )
        deps.geocodingFactory = { FakeGeocodingDataSource(external) }
        val vm = deps.citiesViewModel()
        try {
            advanceUntilIdle()
            vm.onSearchQueryChange("an")
            assertEquals("an", vm.search.value.query)
            assertTrue(vm.search.value.localResults.any { it.name == "Ankara" })
            advanceTimeBy(100)
            assertTrue(vm.search.value.externalLoading)

            advanceUntilIdle()
            val state = vm.search.value
            assertFalse(state.externalLoading)
            assertNull(state.externalError)
            // Mevcut şehir (id) ve yerel katalogda bulunan Ankara dışarıda bırakılır.
            assertEquals(listOf("geo:3"), state.externalResults.map { it.id })
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun searchQuery_respectsGeoSettingValidationAndErrorHandling() = vmTest {
        val deps = TestContainer()
        var factoryCalls = 0
        deps.geocodingFactory = { settings ->
            factoryCalls++
            FakeGeocodingDataSource(
                emptyList(),
                if (settings.geoEnabled) WeatherException(WeatherError.Network) else null
            )
        }
        val vm = deps.citiesViewModel()
        try {
            advanceUntilIdle()

            // Kısa sorgu dış arama başlatmaz.
            vm.onSearchQueryChange("a")
            advanceUntilIdle()
            assertFalse(vm.search.value.externalLoading)
            assertEquals(0, factoryCalls)

            // Geocoding kapalıysa dış arama yapılmaz.
            deps.settings.state.value = Settings(geoEnabled = false)
            advanceUntilIdle()
            assertFalse(vm.geoEnabled.value)
            vm.onSearchQueryChange("londra")
            advanceUntilIdle()
            assertFalse(vm.search.value.externalLoading)
            assertTrue(vm.search.value.externalResults.isEmpty())
            assertEquals(0, factoryCalls)

            // Geçersiz özel geocoding adresi doğrulama hatası gösterir.
            deps.settings.state.value = Settings(
                geoEnabled = true,
                customGeocodingUrl = "http://geo.example.com"
            )
            advanceUntilIdle()
            assertTrue(vm.geoEnabled.value)
            vm.onSearchQueryChange("ankara")
            advanceUntilIdle()
            assertEquals("Adres https:// ile başlamalıdır.", vm.search.value.externalError)
            assertFalse(vm.search.value.externalLoading)
            assertEquals(0, factoryCalls)

            // Geçerli ayarla ağ hatası kullanıcıya güvenli mesajla yansır.
            deps.settings.state.value = Settings(geoEnabled = true)
            advanceUntilIdle()
            vm.onSearchQueryChange("londra")
            advanceUntilIdle()
            assertEquals("Ek şehir araması şu an yanıt vermiyor.", vm.search.value.externalError)
            assertFalse(vm.search.value.externalLoading)
            assertEquals(1, factoryCalls)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun clearSearch_resetsQueryAndCancelsPendingExternalSearch() = vmTest {
        val deps = TestContainer()
        var factoryCalls = 0
        deps.geocodingFactory = {
            factoryCalls++
            FakeGeocodingDataSource(emptyList())
        }
        val vm = deps.citiesViewModel()
        try {
            advanceUntilIdle()
            vm.onSearchQueryChange("londra")
            advanceTimeBy(100)
            vm.clearSearch()
            advanceUntilIdle()
            assertEquals("", vm.search.value.query)
            assertTrue(vm.search.value.localResults.isEmpty())
            assertFalse(vm.search.value.externalLoading)
            assertEquals(0, factoryCalls)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun newSearchQueryDuringDebounce_cancelsEarlierRequestAndShowsOnlyLatest() = vmTest {
        val deps = TestContainer()
        var factoryCalls = 0
        deps.geocodingFactory = {
            factoryCalls++
            FakeGeocodingDataSource(
                listOf(
                    testCity("geo:2", "Ankara"),
                    testCity("geo:3", "Londra")
                )
            )
        }
        val vm = deps.citiesViewModel()
        try {
            advanceUntilIdle()
            vm.onSearchQueryChange("lo")
            assertEquals("lo", vm.search.value.query)
            advanceTimeBy(100)
            assertTrue(vm.search.value.externalLoading)

            vm.onSearchQueryChange("ank")
            assertEquals("ank", vm.search.value.query)
            advanceUntilIdle()
            assertEquals(1, factoryCalls)
            val state = vm.search.value
            assertEquals("ank", state.query)
            assertFalse(state.externalLoading)
            assertNull(state.externalError)
            // "Ankara" yerel katalogda bulunduğu için dış sonuçlardan çıkarılır.
            assertEquals(listOf("geo:3"), state.externalResults.map { it.id })
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun externalSearchError_recoversOnNextSuccessfulQuery() = vmTest {
        val deps = TestContainer()
        var attempt = 0
        deps.geocodingFactory = {
            attempt++
            FakeGeocodingDataSource(
                results = listOf(testCity("geo:3", "Londra")),
                failure = if (attempt == 1) WeatherException(WeatherError.Network) else null
            )
        }
        val vm = deps.citiesViewModel()
        try {
            advanceUntilIdle()
            vm.onSearchQueryChange("londra")
            advanceUntilIdle()
            assertEquals("Ek şehir araması şu an yanıt vermiyor.", vm.search.value.externalError)
            assertTrue(vm.search.value.externalResults.isEmpty())

            vm.onSearchQueryChange("lond")
            advanceUntilIdle()
            assertNull(vm.search.value.externalError)
            assertFalse(vm.search.value.externalLoading)
            assertEquals(listOf("geo:3"), vm.search.value.externalResults.map { it.id })
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun removeLastCity_clearsSelectionAndCache() = vmTest {
        val cityA = testCity("a", "A")
        val deps = TestContainer(cities = FakeCityRepository(listOf(cityA), cityA.id))
        deps.cacheStore.entries["a"] = testCached(temperatureC = 10.0)
        val vm = deps.citiesViewModel()
        try {
            advanceUntilIdle()
            vm.removeCity(cityA)
            advanceUntilIdle()
            assertTrue(deps.cities.citiesState.value.isEmpty())
            assertNull(vm.selectedCityId.value)
            assertNull(deps.cities.selectedState.value)
            assertEquals("a", deps.cacheStore.removed.single())
            assertEquals("A kaldırıldı.", vm.message.value)
            vm.consumeMessage()
            assertNull(vm.message.value)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

}
