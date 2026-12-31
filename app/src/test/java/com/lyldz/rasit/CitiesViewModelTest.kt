@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.lyldz.rasit

import androidx.lifecycle.viewModelScope
import com.lyldz.rasit.data.model.CitySummary
import com.lyldz.rasit.data.model.Settings
import com.lyldz.rasit.data.model.TempUnit
import com.lyldz.rasit.data.model.WeatherError
import com.lyldz.rasit.data.model.WeatherException
import com.lyldz.rasit.data.repository.CitySummaryOutcome
import com.lyldz.rasit.ui.CitiesViewModel
import com.lyldz.rasit.ui.screens.CityRowFormatting
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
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
            assertEquals("Yurt dışı şehir araması şu an yanıt vermiyor.", vm.search.value.externalError)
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
            assertEquals("Yurt dışı şehir araması şu an yanıt vermiyor.", vm.search.value.externalError)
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

    // ---------------------------------------------------------------- Şehir özetleri (batch)

    private fun summary(
        temp: Double,
        fetchedAt: Long = 5_000L,
        code: Int? = 0,
        maxC: Double? = temp + 4.0,
        minC: Double? = temp - 4.0,
        precip: Int? = 20
    ): CitySummary = CitySummary(
        temperatureC = temp,
        weatherCode = code,
        isDay = true,
        tempMaxC = maxC,
        tempMinC = minC,
        precipitationProbabilityMax = precip,
        fetchedAt = fetchedAt
    )

    @Test
    fun summaries_deriveFromCacheImmediatelyThenBatchRefreshes() = vmTest {
        val cityA = testCity("a", "A")
        val cityB = testCity("b", "B")
        val deps = TestContainer(cities = FakeCityRepository(listOf(cityA, cityB), cityA.id))
        deps.cacheStore.entries["a"] = testCached(
            fetchedAt = 1_000L,
            temperatureC = 10.0,
            weatherCode = 3
        )
        val gate = CompletableDeferred<Unit>()
        val batchCalls = ArrayList<List<String>>()
        deps.weather.citySummariesResponder = { cities, _ ->
            batchCalls += cities.map { it.id }
            gate.await()
            CitySummaryOutcome(
                summaries = mapOf(
                    "a" to summary(8.0, fetchedAt = 5_000L, code = 61, maxC = 12.0, minC = 4.0, precip = 60),
                    "b" to summary(15.0, fetchedAt = 5_000L, code = 0, maxC = 18.0, minC = 9.0, precip = 10)
                ),
                error = null
            )
        }
        val vm = deps.citiesViewModel()
        try {
            advanceUntilIdle()
            // Batch beklemedeyken önbellekten türetilmiş özetler anında hazır (çevrimdışı anı).
            assertEquals(10.0, vm.summaries.value["a"]!!.temperatureC!!, 0.0)
            assertEquals(3, vm.summaries.value["a"]!!.weatherCode)
            assertEquals(15.0, vm.summaries.value["a"]!!.tempMaxC!!, 0.0)
            assertEquals(5.0, vm.summaries.value["a"]!!.tempMinC!!, 0.0)
            assertEquals(0, vm.summaries.value["a"]!!.precipitationProbabilityMax)
            assertEquals(1_000L, vm.summaries.value["a"]!!.fetchedAt)
            assertNull("B için önbellek yok; özet olmamalı", vm.summaries.value["b"])
            assertTrue(vm.summariesLoading.value)
            assertEquals(listOf(listOf("a", "b")), batchCalls)
            assertEquals(listOf(listOf("a", "b")), deps.weather.citySummaryCalls.map { call -> call.map { it.id } })

            gate.complete(Unit)
            advanceUntilIdle()
            assertFalse(vm.summariesLoading.value)
            assertNull(vm.summariesError.value)
            assertEquals(8.0, vm.summaries.value["a"]!!.temperatureC!!, 0.0)
            assertEquals(61, vm.summaries.value["a"]!!.weatherCode)
            assertEquals(60, vm.summaries.value["a"]!!.precipitationProbabilityMax)
            assertEquals(15.0, vm.summaries.value["b"]!!.temperatureC!!, 0.0)
            assertEquals(5_000L, vm.summaries.value["b"]!!.fetchedAt)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun summaries_errorKeepsExistingAndRefreshRecovers() = vmTest {
        val cityA = testCity("a", "A")
        val deps = TestContainer(cities = FakeCityRepository(listOf(cityA), cityA.id))
        deps.cacheStore.entries["a"] = testCached(fetchedAt = 1_000L, temperatureC = 10.0)
        deps.weather.citySummariesResponder = { _, _ ->
            CitySummaryOutcome(emptyMap(), WeatherError.Network)
        }
        val vm = deps.citiesViewModel()
        try {
            advanceUntilIdle()
            // Hata: mevcut/önbellek özeti korunur, kısa mesaj gösterilir.
            assertEquals(10.0, vm.summaries.value["a"]!!.temperatureC!!, 0.0)
            assertEquals("Şehir özetleri yenilenemedi.", vm.summariesError.value)
            assertEquals(CitiesViewModel.SUMMARIES_ERROR_MESSAGE, vm.summariesError.value)
            assertFalse(vm.summariesLoading.value)

            // Yenile: başarılı batch önceki özeti tazeler ve hatayı temizler.
            deps.weather.citySummariesResponder = { _, _ ->
                CitySummaryOutcome(
                    mapOf("a" to summary(7.0, fetchedAt = 6_000L, code = 61, maxC = 11.0, minC = 3.0, precip = 80)),
                    error = null
                )
            }
            vm.refreshSummaries()
            advanceUntilIdle()
            assertNull(vm.summariesError.value)
            assertFalse(vm.summariesLoading.value)
            assertEquals(7.0, vm.summaries.value["a"]!!.temperatureC!!, 0.0)
            assertEquals(80, vm.summaries.value["a"]!!.precipitationProbabilityMax)
            assertEquals(2, deps.weather.citySummaryCalls.size)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun summaries_partialBatchWithErrorMergesAndKeepsCacheForMissingCities() = vmTest {
        val cityA = testCity("a", "A")
        val cityB = testCity("b", "B")
        val deps = TestContainer(cities = FakeCityRepository(listOf(cityA, cityB), cityA.id))
        deps.cacheStore.entries["a"] = testCached(fetchedAt = 1_000L, temperatureC = 10.0)
        deps.cacheStore.entries["b"] = testCached(fetchedAt = 1_000L, temperatureC = 20.0)
        deps.weather.citySummariesResponder = { _, _ ->
            CitySummaryOutcome(
                summaries = mapOf("a" to summary(8.0, fetchedAt = 5_000L)),
                error = WeatherError.Parse
            )
        }
        val vm = deps.citiesViewModel()
        try {
            advanceUntilIdle()
            // Kısmi başarı birleştirilir; eksik şehir önbellekteki özetini korur; hata mesajı kalır.
            assertEquals(8.0, vm.summaries.value["a"]!!.temperatureC!!, 0.0)
            assertEquals(20.0, vm.summaries.value["b"]!!.temperatureC!!, 0.0)
            assertEquals("Şehir özetleri yenilenemedi.", vm.summariesError.value)
            assertFalse(vm.summariesLoading.value)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun summaries_citiesChangeCancelsInFlightRequestAndRefreshesNewList() = vmTest {
        val cityA = testCity("a", "A")
        val cityB = testCity("b", "B")
        val deps = TestContainer(cities = FakeCityRepository(listOf(cityA), cityA.id))
        val firstStarted = CompletableDeferred<Unit>()
        val firstGate = CompletableDeferred<Unit>()
        var cancelled = false
        var attempt = 0
        deps.weather.citySummariesResponder = { cities, _ ->
            attempt++
            if (attempt == 1) {
                firstStarted.complete(Unit)
                try {
                    firstGate.await()
                } catch (e: CancellationException) {
                    cancelled = true
                    throw e
                }
                CitySummaryOutcome(emptyMap(), null)
            } else {
                CitySummaryOutcome(
                    summaries = cities.associate { it.id to summary(1.0, fetchedAt = 5_000L) },
                    error = null
                )
            }
        }
        val vm = deps.citiesViewModel()
        try {
            advanceUntilIdle()
            assertTrue(firstStarted.isCompleted)
            assertTrue(vm.summariesLoading.value)

            // Liste değişince (şehir ekleme/sıralama/silme) önceki istek iptal edilir, tek job kalır.
            deps.cities.citiesState.value = listOf(cityA, cityB)
            advanceUntilIdle()
            assertTrue("Önceki özet isteği iptal edilmeliydi", cancelled)
            assertEquals(2, deps.weather.citySummaryCalls.size)
            assertFalse(vm.summariesLoading.value)
            assertNull(vm.summariesError.value)
            assertEquals(setOf("a", "b"), vm.summaries.value.keys)
            assertEquals(1.0, vm.summaries.value["b"]!!.temperatureC!!, 0.0)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun summaries_removingLastCityClearsState() = vmTest {
        val cityA = testCity("a", "A")
        val deps = TestContainer(cities = FakeCityRepository(listOf(cityA), cityA.id))
        deps.cacheStore.entries["a"] = testCached(fetchedAt = 1_000L, temperatureC = 10.0)
        deps.weather.citySummariesResponder = { _, _ ->
            CitySummaryOutcome(mapOf("a" to summary(8.0)), null)
        }
        val vm = deps.citiesViewModel()
        try {
            advanceUntilIdle()
            assertEquals(8.0, vm.summaries.value["a"]!!.temperatureC!!, 0.0)
            assertEquals("Tek şehirde de batch çalışır", 1, deps.weather.citySummaryCalls.size)

            vm.removeCity(cityA)
            advanceUntilIdle()
            assertTrue(vm.summaries.value.isEmpty())
            assertFalse(vm.summariesLoading.value)
            assertNull(vm.summariesError.value)
            assertNull(vm.selectedCityId.value)
            assertEquals(1, deps.weather.citySummaryCalls.size)
        } finally {
            vm.viewModelScope.cancel()
        }
    }

    @Test
    fun cityRowFormatting_buildsSecondaryTextAndAccessibilityLabel() {
        val city = testCity("ist", "İstanbul")
        val summary = CitySummary(
            temperatureC = 7.0,
            weatherCode = 61,
            isDay = true,
            tempMaxC = 10.0,
            tempMinC = 5.0,
            precipitationProbabilityMax = 20,
            fetchedAt = 1_000L
        )
        // Yağış eşiğin altındaysa "en yüksek / en düşük" (max/min) gösterilir.
        val plain = CityRowFormatting.secondary(summary, TempUnit.CELSIUS)!!
        assertEquals("10° / 5°", plain.text)
        assertFalse(plain.highlight)
        // Yağış olasılığı eşiği (≥%50) aşarsa "%60" öne çıkar.
        val rainy = summary.copy(precipitationProbabilityMax = 60)
        val highlighted = CityRowFormatting.secondary(rainy, TempUnit.CELSIUS)!!
        assertEquals("%60", highlighted.text)
        assertTrue(highlighted.highlight)
        assertNull(CityRowFormatting.secondary(null, TempUnit.CELSIUS))
        assertNull(
            CityRowFormatting.secondary(
                CitySummary(null, null, true, null, null, null, 1_000L),
                TempUnit.CELSIUS
            )
        )
        // Sıcaklık yok ama olasılık varsa yine "%x" gösterilir.
        val precipOnly = CitySummary(null, null, true, null, null, 30, 1_000L)
        assertEquals("%30", CityRowFormatting.secondary(precipOnly, TempUnit.CELSIUS)!!.text)

        // Erişilebilirlik etiketi: ad, sıcaklık, en düşük/en yüksek, yağış, bölge, Seçili.
        assertEquals(
            "İstanbul, 7°, en düşük 5°, en yüksek 10°, yağış olasılığı %20, Türkiye, Seçili",
            CityRowFormatting.contentDescription(
                city = city,
                selected = true,
                summary = summary,
                tempUnit = TempUnit.CELSIUS
            )
        )
        // Veri yoksa "—" okunmaz; açık ifade kullanılır.
        assertEquals(
            "İstanbul, sıcaklık verisi yok, Türkiye",
            CityRowFormatting.contentDescription(
                city = city,
                selected = false,
                summary = null,
                tempUnit = TempUnit.CELSIUS
            )
        )
        // Fahrenheit tercihi hem ikincil metne hem erişilebilirlik etiketine yansır (7°C→45°F, 5°C→41°F, 10°C→50°F).
        assertEquals("50° / 41°", CityRowFormatting.secondary(summary, TempUnit.FAHRENHEIT)!!.text)
        val fahrenheitLabel = CityRowFormatting.contentDescription(
            city = city,
            selected = false,
            summary = summary,
            tempUnit = TempUnit.FAHRENHEIT
        )
        assertTrue(fahrenheitLabel.contains("45°"))
        assertTrue(fahrenheitLabel.contains("en düşük 41°"))
        assertTrue(fahrenheitLabel.contains("en yüksek 50°"))
    }

}
