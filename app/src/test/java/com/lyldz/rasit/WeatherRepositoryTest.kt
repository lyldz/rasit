package com.lyldz.rasit

import com.lyldz.rasit.data.model.AirQuality
import com.lyldz.rasit.data.model.CitySummary
import com.lyldz.rasit.data.model.CitySummaryDataSource
import com.lyldz.rasit.data.model.Forecast
import com.lyldz.rasit.data.model.ForecastModel
import com.lyldz.rasit.data.model.SavedCity
import com.lyldz.rasit.data.model.Settings
import com.lyldz.rasit.data.model.ServerPreset
import com.lyldz.rasit.data.model.WeatherDataSource
import com.lyldz.rasit.data.model.WeatherError
import com.lyldz.rasit.data.model.WeatherException
import com.lyldz.rasit.data.weather.HttpOfflineException
import com.lyldz.rasit.data.weather.HttpRateLimitException
import com.lyldz.rasit.data.weather.HttpTimeoutException
import com.lyldz.rasit.data.repository.DefaultWeatherRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

class WeatherRepositoryTest {

    private fun testAirQuality(aqi: Int = 42): AirQuality = AirQuality(
        time = "2026-12-29T08:00",
        europeanAqi = aqi,
        pm25 = 10.0,
        pm10 = 20.0,
        ozone = 30.0,
        nitrogenDioxide = 5.0,
        alderPollen = 0.0,
        birchPollen = 1.0,
        grassPollen = null,
        mugwortPollen = 0.0,
        olivePollen = 0.0,
        ragweedPollen = 0.0
    )

    private data class ErrorCase(
        val thrown: Exception,
        val settings: Settings,
        val expected: WeatherError
    )

    private fun source(
        forecast: Forecast,
        airQuality: AirQuality? = testAirQuality(),
        onForecast: (Double, Double) -> Unit = { _, _ -> },
        onAirQuality: (Double, Double) -> Unit = { _, _ -> }
    ): WeatherDataSource = object : WeatherDataSource {
        override suspend fun fetchForecast(latitude: Double, longitude: Double): Forecast {
            onForecast(latitude, longitude)
            return forecast
        }

        override suspend fun fetchAirQuality(latitude: Double, longitude: Double): AirQuality {
            onAirQuality(latitude, longitude)
            return airQuality ?: throw WeatherException(WeatherError.Network)
        }
    }

    @Test
    fun refresh_success_savesSnapshotAndAirQualityToCache() = runBlocking {
        val store = FakeWeatherCacheStore()
        val city = testCity("a", "A", latitude = 41.2, longitude = 29.3)
        val forecast = testForecast(fetchedAt = 4_321L, temperatureC = 18.5, weatherCode = 61)
        val air = testAirQuality(aqi = 46)
        var requestedSettings: Settings? = null
        val forecastCoordinates = ArrayList<Pair<Double, Double>>()
        val airCoordinates = ArrayList<Pair<Double, Double>>()
        val repository = DefaultWeatherRepository(store) { settings ->
            requestedSettings = settings
            source(
                forecast = forecast,
                airQuality = air,
                onForecast = { lat, lon -> forecastCoordinates += lat to lon },
                onAirQuality = { lat, lon -> airCoordinates += lat to lon }
            )
        }
        val settings = Settings(model = ForecastModel.ECMWF)

        val outcome = repository.refresh(city, settings)

        assertNull(outcome.error)
        assertNotNull(outcome.cached)
        val cached = outcome.cached!!
        assertEquals(settings, requestedSettings)
        assertEquals(listOf(41.2 to 29.3), forecastCoordinates)
        assertEquals(listOf(41.2 to 29.3), airCoordinates)
        assertEquals(forecast, cached.forecast)
        assertEquals(air, cached.airQuality)
        assertEquals(4_321L, cached.fetchedAt)
        assertFalse(cached.airQualityFailed)
        assertEquals(cached, store.entries[city.id])
        assertEquals(cached, repository.loadCached(city.id))
    }

    @Test
    fun refresh_networkError_returnsPreviousCacheWithoutOverwritingIt() = runBlocking {
        val store = FakeWeatherCacheStore()
        val city = testCity("a", "A")
        val previous = testCached(fetchedAt = 1_000L, temperatureC = 12.0).copy(
            airQuality = testAirQuality(aqi = 55),
            airQualityFailed = false
        )
        store.entries[city.id] = previous
        val repository = DefaultWeatherRepository(store) { _ ->
            object : WeatherDataSource {
                override suspend fun fetchForecast(latitude: Double, longitude: Double): Forecast =
                    throw IllegalStateException("ağ yok")

                override suspend fun fetchAirQuality(latitude: Double, longitude: Double): AirQuality =
                    throw IllegalStateException("ağ yok")
            }
        }

        val outcome = repository.refresh(city, Settings())

        assertEquals(WeatherError.Network, outcome.error)
        assertEquals(previous, outcome.cached)
        assertEquals(previous, store.entries[city.id])
        assertEquals(previous, repository.loadCached(city.id))
    }

    @Test
    fun refresh_weatherException_mapsErrorAndPreservesPreviousCache() = runBlocking {
        val city = testCity("a", "A")
        val previous = testCached(fetchedAt = 1_000L, temperatureC = 12.0)
        val cases = listOf(
            WeatherError.Server(503, "bakımda"),
            WeatherError.Parse,
            WeatherError.InvalidServer
        )
        for (expected in cases) {
            val store = FakeWeatherCacheStore()
            store.entries[city.id] = previous
            val repository = DefaultWeatherRepository(store) { _ ->
                object : WeatherDataSource {
                    override suspend fun fetchForecast(latitude: Double, longitude: Double): Forecast =
                        throw WeatherException(expected)

                    override suspend fun fetchAirQuality(latitude: Double, longitude: Double): AirQuality =
                        throw WeatherException(WeatherError.Network)
                }
            }

            val outcome = repository.refresh(city, Settings())

            assertEquals(expected, outcome.error)
            assertEquals(previous, outcome.cached)
            assertEquals(previous, store.entries[city.id])
        }
    }

    @Test
    fun refresh_airQualityFailure_keepsForecastSuccessAndMarksAirQualityFailed() = runBlocking {
        val store = FakeWeatherCacheStore()
        val city = testCity("a", "A")
        val previous = testCached(fetchedAt = 1_000L, temperatureC = 12.0).copy(
            airQuality = testAirQuality(aqi = 30),
            airQualityFailed = false
        )
        store.entries[city.id] = previous
        val forecast = testForecast(fetchedAt = 2_000L, temperatureC = 14.0, weatherCode = 61)
        val repository = DefaultWeatherRepository(store) { _ ->
            source(forecast = forecast, airQuality = null)
        }

        val outcome = repository.refresh(city, Settings())

        assertNull(outcome.error)
        val cached = outcome.cached!!
        assertEquals(forecast, cached.forecast)
        // AQI isteği başarısız olursa taze tahmin kaydedilir, ÖNCEKİ başarılı AQI korunur,
        // AQI başarısız işaretlenir (P1-04: geçici AQ kesintisi iyi değeri silmez).
        assertEquals(previous.airQuality, cached.airQuality)
        assertEquals(30, cached.airQuality!!.europeanAqi)
        assertTrue(cached.airQualityFailed)
        assertEquals(2_000L, cached.fetchedAt)
        assertEquals(cached, store.entries[city.id])
    }

    @Test
    fun refresh_invalidCustomServer_returnsInvalidServerWithoutCallingFactory() = runBlocking {
        val city = testCity("a", "A")
        val previous = testCached(fetchedAt = 1_000L, temperatureC = 12.0)
        val invalidUrls = listOf(
            "",
            "   ",
            "http://ornek.example.com",
            "https://kullanici:sifre@ornek.example.com",
            "https://ornek.example.com?x=1",
            "bozuk adres"
        )
        for (url in invalidUrls) {
            val store = FakeWeatherCacheStore()
            store.entries[city.id] = previous
            var factoryCalls = 0
            val repository = DefaultWeatherRepository(store) { _ ->
                factoryCalls++
                error("Geçersiz sunucu adresinde veri kaynağı oluşturulmamalıydı")
            }

            val outcome = repository.refresh(
                city,
                Settings(serverPreset = ServerPreset.CUSTOM, customServerUrl = url)
            )

            assertEquals(WeatherError.InvalidServer, outcome.error)
            assertEquals(previous, outcome.cached)
            assertEquals(previous, store.entries[city.id])
            assertEquals(0, factoryCalls)
        }
    }

    @Test
    fun refresh_dataSourceFactoryFailure_returnsInvalidServerAndPreservesCache() = runBlocking {
        val store = FakeWeatherCacheStore()
        val city = testCity("a", "A")
        val previous = testCached(fetchedAt = 1_000L, temperatureC = 12.0)
        store.entries[city.id] = previous
        var factoryCalls = 0
        val repository = DefaultWeatherRepository(store) { _ ->
            factoryCalls++
            throw IllegalArgumentException("veri kaynağı kurulamadı")
        }

        val outcome = repository.refresh(
            city,
            Settings(
                serverPreset = ServerPreset.CUSTOM,
                customServerUrl = "https://gecerli.example.com"
            )
        )

        assertEquals(WeatherError.InvalidServer, outcome.error)
        assertEquals(previous, outcome.cached)
        assertEquals(previous, store.entries[city.id])
        assertEquals(1, factoryCalls)
    }

    @Test
    fun refresh_invalidServerWithoutPreviousCache_returnsNullCached() = runBlocking {
        val store = FakeWeatherCacheStore()
        val city = testCity("a", "A")
        val repository = DefaultWeatherRepository(store) { _ ->
            error("Geçersiz sunucu adresinde veri kaynağı oluşturulmamalıydı")
        }

        val outcome = repository.refresh(
            city,
            Settings(serverPreset = ServerPreset.CUSTOM, customServerUrl = "")
        )

        assertEquals(WeatherError.InvalidServer, outcome.error)
        assertNull(outcome.cached)
        assertTrue(store.entries.isEmpty())
    }

    @Test
    fun refresh_forecastCancellation_isPropagatedInsteadOfReturningNetworkError() = runBlocking {
        val store = FakeWeatherCacheStore()
        val city = testCity("a", "A")
        val cancellation = CancellationException("iptal")
        val repository = DefaultWeatherRepository(store) { _ ->
            object : WeatherDataSource {
                override suspend fun fetchForecast(latitude: Double, longitude: Double): Forecast {
                    throw cancellation
                }

                override suspend fun fetchAirQuality(latitude: Double, longitude: Double): AirQuality =
                    throw WeatherException(WeatherError.Network)
            }
        }

        try {
            repository.refresh(city, Settings())
            fail("İptal istisnası yutulmamalıydı")
        } catch (e: CancellationException) {
            assertSame(cancellation, e)
        }
        assertTrue(store.entries.isEmpty())
    }

    @Test
    fun sameCityDoubleRefresh_olderGenerationDoesNotOverwriteNewerCache() = runBlocking {
        val store = FakeWeatherCacheStore()
        val city = testCity("a", "A")
        val firstStarted = CompletableDeferred<Unit>()
        val firstGate = CompletableDeferred<Unit>()
        val calls = AtomicInteger(0)
        val repository = DefaultWeatherRepository(store) { _ ->
            object : WeatherDataSource {
                override suspend fun fetchForecast(latitude: Double, longitude: Double): Forecast {
                    return if (calls.incrementAndGet() == 1) {
                        firstStarted.complete(Unit)
                        firstGate.await()
                        testForecast(fetchedAt = 1_000L, temperatureC = 10.0)
                    } else {
                        testForecast(fetchedAt = 2_000L, temperatureC = 20.0)
                    }
                }

                override suspend fun fetchAirQuality(latitude: Double, longitude: Double): AirQuality =
                    throw WeatherException(WeatherError.Network)
            }
        }

        val first = async(Dispatchers.Default) { repository.refresh(city, Settings()) }
        firstStarted.await()
        val second = repository.refresh(city, Settings())

        assertNull(second.error)
        assertEquals(20.0, second.cached!!.forecast.current.temperatureC, 0.0)
        assertEquals(20.0, store.entries["a"]!!.forecast.current.temperatureC, 0.0)

        firstGate.complete(Unit)
        val stale = first.await()
        assertNull(stale.error)
        // Eski nesil önbelleğe yazmaz; güncel önbelleği (veya sonucu) korur.
        assertEquals(20.0, stale.cached!!.forecast.current.temperatureC, 0.0)
        assertEquals(20.0, store.entries["a"]!!.forecast.current.temperatureC, 0.0)
    }

    @Test
    fun refresh_mapsHttpRateLimitToServer429AndPreservesPreviousCache() = runBlocking {
        val store = FakeWeatherCacheStore()
        val city = testCity("a", "A")
        val previous = testCached(fetchedAt = 1_000L, temperatureC = 12.0)
        store.entries[city.id] = previous
        val repository = DefaultWeatherRepository(store) { _ ->
            object : WeatherDataSource {
                override suspend fun fetchForecast(latitude: Double, longitude: Double): Forecast {
                    throw HttpRateLimitException(
                        retryAfterSeconds = 120L,
                        retryAfterEpochMs = 1_700_000_120_000L,
                        responseBody = "slow down"
                    )
                }

                override suspend fun fetchAirQuality(latitude: Double, longitude: Double): AirQuality =
                    throw WeatherException(WeatherError.Network)
            }
        }

        val outcome = repository.refresh(city, Settings())

        assertEquals(WeatherError.Server(429, "slow down"), outcome.error)
        assertEquals(previous, outcome.cached)
        assertEquals(previous, store.entries[city.id])
    }

    @Test
    fun refresh_airQualityFailureWithoutPrevious_keepsAirQualityNull() = runBlocking {
        val store = FakeWeatherCacheStore()
        val city = testCity("a", "A")
        val forecast = testForecast(fetchedAt = 2_000L, temperatureC = 14.0, weatherCode = 61)
        val repository = DefaultWeatherRepository(store) { _ ->
            source(forecast = forecast, airQuality = null)
        }

        val outcome = repository.refresh(city, Settings())

        assertNull(outcome.error)
        val cached = outcome.cached!!
        assertEquals(forecast, cached.forecast)
        assertNull(cached.airQuality)
        assertTrue(cached.airQualityFailed)
        assertEquals(cached, store.entries[city.id])
    }

    @Test
    fun refresh_airQualitySuccess_replacesPreviousAirQuality() = runBlocking {
        val store = FakeWeatherCacheStore()
        val city = testCity("a", "A")
        val previous = testCached(fetchedAt = 1_000L, temperatureC = 12.0).copy(
            airQuality = testAirQuality(aqi = 30),
            airQualityFailed = false
        )
        store.entries[city.id] = previous
        val forecast = testForecast(fetchedAt = 2_000L, temperatureC = 14.0, weatherCode = 61)
        val freshAir = testAirQuality(aqi = 55)
        val repository = DefaultWeatherRepository(store) { _ ->
            source(forecast = forecast, airQuality = freshAir)
        }

        val outcome = repository.refresh(city, Settings())

        assertNull(outcome.error)
        val cached = outcome.cached!!
        assertEquals(forecast, cached.forecast)
        assertEquals(freshAir, cached.airQuality)
        assertEquals(55, cached.airQuality!!.europeanAqi)
        assertFalse(cached.airQualityFailed)
        assertEquals(cached, store.entries[city.id])
    }

    @Test
    fun refresh_airQualityTimeout_isSwallowedAndKeepsPreviousAirQuality() = runBlocking {
        val store = FakeWeatherCacheStore()
        val city = testCity("a", "A")
        val previous = testCached(fetchedAt = 1_000L, temperatureC = 12.0).copy(
            airQuality = testAirQuality(aqi = 30),
            airQualityFailed = false
        )
        store.entries[city.id] = previous
        val forecast = testForecast(fetchedAt = 2_000L, temperatureC = 14.0, weatherCode = 61)
        val repository = DefaultWeatherRepository(store) { _ ->
            object : WeatherDataSource {
                override suspend fun fetchForecast(latitude: Double, longitude: Double): Forecast = forecast

                override suspend fun fetchAirQuality(latitude: Double, longitude: Double): AirQuality =
                    throw HttpTimeoutException()
            }
        }

        val outcome = repository.refresh(city, Settings())

        assertNull(outcome.error)
        val cached = outcome.cached!!
        assertEquals(forecast, cached.forecast)
        assertEquals(previous.airQuality, cached.airQuality)
        assertTrue(cached.airQualityFailed)
        assertEquals(cached, store.entries[city.id])
    }

    @Test
    fun newerRefreshFailure_doesNotDiscardOlderInFlightSuccess() = runBlocking {
        // N2/P2-03: yeni nesil hata verirse eski neslin başarılı taze yanıtı önbelleğe yazılır.
        val store = FakeWeatherCacheStore()
        val city = testCity("a", "A")
        val firstStarted = CompletableDeferred<Unit>()
        val firstGate = CompletableDeferred<Unit>()
        val calls = AtomicInteger(0)
        val repository = DefaultWeatherRepository(store) { _ ->
            object : WeatherDataSource {
                override suspend fun fetchForecast(latitude: Double, longitude: Double): Forecast {
                    return if (calls.incrementAndGet() == 1) {
                        firstStarted.complete(Unit)
                        firstGate.await()
                        testForecast(fetchedAt = 1_000L, temperatureC = 10.0)
                    } else {
                        throw WeatherException(WeatherError.Network)
                    }
                }

                override suspend fun fetchAirQuality(latitude: Double, longitude: Double): AirQuality =
                    throw WeatherException(WeatherError.Network)
            }
        }

        val older = async(Dispatchers.Default) { repository.refresh(city, Settings()) }
        firstStarted.await()
        val newer = repository.refresh(city, Settings())

        assertEquals(WeatherError.Network, newer.error)
        assertNull("Başarısız yeni istek eski başarıyı önbelleğe yazmayı engellememeli", store.entries["a"])

        firstGate.complete(Unit)
        val olderOutcome = older.await()

        assertNull(olderOutcome.error)
        assertEquals(10.0, olderOutcome.cached!!.forecast.current.temperatureC, 0.0)
        assertEquals(10.0, store.entries["a"]!!.forecast.current.temperatureC, 0.0)
    }

    @Test
    fun invalidSettingsEarlyReturn_doesNotDiscardOlderInFlightSuccess() = runBlocking {
        // P2-03: geçersiz ayar erken dönüşü nesil artırıp eski başarılı fetch'i düşürmemeli.
        val store = FakeWeatherCacheStore()
        val city = testCity("a", "A")
        val firstStarted = CompletableDeferred<Unit>()
        val firstGate = CompletableDeferred<Unit>()
        val repository = DefaultWeatherRepository(store) { _ ->
            object : WeatherDataSource {
                override suspend fun fetchForecast(latitude: Double, longitude: Double): Forecast {
                    firstStarted.complete(Unit)
                    firstGate.await()
                    return testForecast(fetchedAt = 1_000L, temperatureC = 10.0)
                }

                override suspend fun fetchAirQuality(latitude: Double, longitude: Double): AirQuality =
                    throw WeatherException(WeatherError.Network)
            }
        }

        val older = async(Dispatchers.Default) { repository.refresh(city, Settings()) }
        firstStarted.await()
        val invalid = repository.refresh(
            city,
            Settings(serverPreset = ServerPreset.CUSTOM, customServerUrl = "http://gecersiz.example.com")
        )
        assertEquals(WeatherError.InvalidServer, invalid.error)

        firstGate.complete(Unit)
        val olderOutcome = older.await()

        assertNull(olderOutcome.error)
        assertEquals(10.0, olderOutcome.cached!!.forecast.current.temperatureC, 0.0)
        assertEquals(10.0, store.entries["a"]!!.forecast.current.temperatureC, 0.0)
    }

    @Test
    fun newerFailureAfterOlderSuccess_returnsLatestCachedSuccess() = runBlocking {
        val store = FakeWeatherCacheStore()
        val city = testCity("a", "A")
        val calls = AtomicInteger(0)
        val repository = DefaultWeatherRepository(store) { _ ->
            object : WeatherDataSource {
                override suspend fun fetchForecast(latitude: Double, longitude: Double): Forecast {
                    return if (calls.incrementAndGet() == 1) {
                        testForecast(fetchedAt = 1_000L, temperatureC = 10.0)
                    } else {
                        throw WeatherException(WeatherError.Network)
                    }
                }

                override suspend fun fetchAirQuality(latitude: Double, longitude: Double): AirQuality =
                    throw WeatherException(WeatherError.Network)
            }
        }

        val first = repository.refresh(city, Settings())
        assertNull(first.error)
        assertEquals(10.0, first.cached!!.forecast.current.temperatureC, 0.0)

        val second = repository.refresh(city, Settings())
        assertEquals(WeatherError.Network, second.error)
        // Hata yanıtı başlangıçtaki eski kopyayı değil, önbellekteki en yeni başarıyı taşır.
        assertEquals(10.0, second.cached!!.forecast.current.temperatureC, 0.0)
        assertEquals(10.0, store.entries["a"]!!.forecast.current.temperatureC, 0.0)
    }

    @Test
    fun refresh_mapsTimeoutOfflineAndCustomServerErrors() = runBlocking {
        val city = testCity("a", "A")
        val customSettings = Settings(
            serverPreset = ServerPreset.CUSTOM,
            customServerUrl = "https://gecerli.example.com"
        )
        val cases = listOf(
            ErrorCase(HttpTimeoutException(), Settings(), WeatherError.Timeout),
            ErrorCase(HttpTimeoutException(), customSettings, WeatherError.Timeout),
            ErrorCase(HttpOfflineException(), Settings(), WeatherError.Network),
            ErrorCase(HttpOfflineException(), customSettings, WeatherError.CustomServerUnreachable),
            ErrorCase(WeatherException(WeatherError.Timeout), Settings(), WeatherError.Timeout),
            ErrorCase(
                WeatherException(WeatherError.CustomServerUnreachable),
                customSettings,
                WeatherError.CustomServerUnreachable
            )
        )
        for (case in cases) {
            val store = FakeWeatherCacheStore()
            val previous = testCached(fetchedAt = 1_000L, temperatureC = 12.0)
            store.entries[city.id] = previous
            val repository = DefaultWeatherRepository(store) { _ ->
                object : WeatherDataSource {
                    override suspend fun fetchForecast(latitude: Double, longitude: Double): Forecast =
                        throw case.thrown

                    override suspend fun fetchAirQuality(latitude: Double, longitude: Double): AirQuality =
                        throw WeatherException(WeatherError.Network)
                }
            }

            val outcome = repository.refresh(city, case.settings)

            assertEquals("Hata eşlemesi: ${case.thrown}", case.expected, outcome.error)
            assertEquals(previous, outcome.cached)
            assertEquals(previous, store.entries[city.id])
        }
    }

    @Test
    fun refresh_fetchesForecastAndAirQualityInParallel() = runBlocking {
        val store = FakeWeatherCacheStore()
        val city = testCity("a", "A")
        val forecast = testForecast(fetchedAt = 2_000L, temperatureC = 14.0)
        val air = testAirQuality(aqi = 42)
        val forecastStarted = CompletableDeferred<Unit>()
        val airStarted = CompletableDeferred<Unit>()
        val repository = DefaultWeatherRepository(store) { _ ->
            object : WeatherDataSource {
                override suspend fun fetchForecast(latitude: Double, longitude: Double): Forecast {
                    forecastStarted.complete(Unit)
                    // Sıralı çalışırsa burada sonsuza kadar bekler; paralelde AQI dalı da başlar.
                    airStarted.await()
                    return forecast
                }

                override suspend fun fetchAirQuality(latitude: Double, longitude: Double): AirQuality {
                    airStarted.complete(Unit)
                    forecastStarted.await()
                    return air
                }
            }
        }

        val outcome = withTimeout(5_000L) { repository.refresh(city, Settings()) }

        assertNull(outcome.error)
        assertEquals(forecast, outcome.cached!!.forecast)
        assertEquals(air, outcome.cached!!.airQuality)
        assertTrue(forecastStarted.isCompleted)
        assertTrue(airStarted.isCompleted)
    }

    @Test
    fun refresh_airQualityEarlyFailure_doesNotCancelForecastAndPreservesPreviousAirQuality() = runBlocking {
        val store = FakeWeatherCacheStore()
        val city = testCity("a", "A")
        val previous = testCached(fetchedAt = 1_000L, temperatureC = 12.0).copy(
            airQuality = testAirQuality(aqi = 30),
            airQualityFailed = false
        )
        store.entries[city.id] = previous
        val forecast = testForecast(fetchedAt = 2_000L, temperatureC = 14.0, weatherCode = 61)
        val forecastStarted = CompletableDeferred<Unit>()
        val forecastGate = CompletableDeferred<Unit>()
        val airFailed = CompletableDeferred<Unit>()
        val repository = DefaultWeatherRepository(store) { _ ->
            object : WeatherDataSource {
                override suspend fun fetchForecast(latitude: Double, longitude: Double): Forecast {
                    forecastStarted.complete(Unit)
                    forecastGate.await()
                    return forecast
                }

                override suspend fun fetchAirQuality(latitude: Double, longitude: Double): AirQuality {
                    try {
                        throw WeatherException(WeatherError.Network)
                    } finally {
                        airFailed.complete(Unit)
                    }
                }
            }
        }

        val refresh = async(Dispatchers.Default) { repository.refresh(city, Settings()) }
        withTimeout(5_000L) {
            forecastStarted.await()
            airFailed.await()
        }
        forecastGate.complete(Unit)
        val outcome = withTimeout(5_000L) { refresh.await() }

        assertNull(outcome.error)
        val cached = outcome.cached!!
        assertEquals(forecast, cached.forecast)
        assertEquals(previous.airQuality, cached.airQuality)
        assertEquals(30, cached.airQuality!!.europeanAqi)
        assertTrue(cached.airQualityFailed)
        assertEquals(cached, store.entries[city.id])
    }

    @Test
    fun refresh_forecastFailure_cancelsAirQualityAndPreservesPreviousCache() = runBlocking {
        val store = FakeWeatherCacheStore()
        val city = testCity("a", "A")
        val previous = testCached(fetchedAt = 1_000L, temperatureC = 12.0).copy(
            airQuality = testAirQuality(aqi = 30),
            airQualityFailed = false
        )
        store.entries[city.id] = previous
        val airStarted = CompletableDeferred<Unit>()
        val airCancelled = CompletableDeferred<Unit>()
        val repository = DefaultWeatherRepository(store) { _ ->
            object : WeatherDataSource {
                override suspend fun fetchForecast(latitude: Double, longitude: Double): Forecast {
                    airStarted.await()
                    throw WeatherException(WeatherError.Server(503, "bakımda"))
                }

                override suspend fun fetchAirQuality(latitude: Double, longitude: Double): AirQuality {
                    airStarted.complete(Unit)
                    try {
                        awaitCancellation()
                    } finally {
                        airCancelled.complete(Unit)
                    }
                }
            }
        }

        val outcome = withTimeout(5_000L) { repository.refresh(city, Settings()) }

        assertEquals(WeatherError.Server(503, "bakımda"), outcome.error)
        assertEquals(previous, outcome.cached)
        assertEquals(previous, store.entries[city.id])
        assertTrue("AQI dalı forecast hatasında iptal edilmeli", airCancelled.isCompleted)
    }

    @Test
    fun refresh_externalCancellation_cancelsBothBranchesAndPropagatesCancellation() = runBlocking {
        val store = FakeWeatherCacheStore()
        val city = testCity("a", "A")
        val forecastStarted = CompletableDeferred<Unit>()
        val airStarted = CompletableDeferred<Unit>()
        val forecastCancelled = CompletableDeferred<Unit>()
        val airCancelled = CompletableDeferred<Unit>()
        val repository = DefaultWeatherRepository(store) { _ ->
            object : WeatherDataSource {
                override suspend fun fetchForecast(latitude: Double, longitude: Double): Forecast {
                    forecastStarted.complete(Unit)
                    try {
                        awaitCancellation()
                    } finally {
                        forecastCancelled.complete(Unit)
                    }
                }

                override suspend fun fetchAirQuality(latitude: Double, longitude: Double): AirQuality {
                    airStarted.complete(Unit)
                    try {
                        awaitCancellation()
                    } finally {
                        airCancelled.complete(Unit)
                    }
                }
            }
        }

        val thrown = CompletableDeferred<Throwable>()
        val job = launch(Dispatchers.Default) {
            try {
                repository.refresh(city, Settings())
                thrown.complete(IllegalStateException("İptal istisnası bekleniyordu"))
            } catch (e: CancellationException) {
                thrown.complete(e)
                throw e
            }
        }
        withTimeout(5_000L) {
            forecastStarted.await()
            airStarted.await()
        }
        assertTrue(store.entries.isEmpty())
        job.cancel()
        job.join()

        val error = withTimeout(5_000L) { thrown.await() }
        assertTrue("refresh CancellationException fırlatmalı", error is CancellationException)
        assertTrue("Forecast dalı temiz iptal edilmeli", forecastCancelled.isCompleted)
        assertTrue("AQI dalı temiz iptal edilmeli", airCancelled.isCompleted)
        assertTrue(store.entries.isEmpty())
    }

    // ---------------------------------------------------------------- CitySummary batch

    private fun summary(temp: Double, fetchedAt: Long = 5_000L, code: Int? = 0): CitySummary =
        CitySummary(
            temperatureC = temp,
            weatherCode = code,
            isDay = true,
            tempMaxC = temp + 3.0,
            tempMinC = temp - 3.0,
            precipitationProbabilityMax = 20,
            fetchedAt = fetchedAt
        )

    private class FakeSummarySource(
        private val onSummaries: suspend (List<SavedCity>) -> List<CitySummary?>
    ) : WeatherDataSource, CitySummaryDataSource {
        val summaryCalls = CopyOnWriteArrayList<List<SavedCity>>()

        override suspend fun fetchForecast(latitude: Double, longitude: Double): Forecast =
            throw WeatherException(WeatherError.Network)

        override suspend fun fetchAirQuality(latitude: Double, longitude: Double): AirQuality =
            throw WeatherException(WeatherError.Network)

        override suspend fun fetchCitySummaries(cities: List<SavedCity>): List<CitySummary?> {
            summaryCalls += cities.toList()
            return onSummaries(cities)
        }
    }

    @Test
    fun citySummaries_batchesInChunksAndMapsByIdInOrder() = runBlocking {
        val store = FakeWeatherCacheStore()
        val cities = (0 until 30).map { testCity("c$it", "C$it") }
        val source = FakeSummarySource { chunk ->
            chunk.map { city -> summary(city.id.removePrefix("c").toDouble(), fetchedAt = 100L) }
        }
        val repository = DefaultWeatherRepository(store) { source }

        val outcome = repository.citySummaries(cities, Settings())

        assertNull(outcome.error)
        assertEquals(30, outcome.summaries.size)
        // Chunk ≤ 25: 30 şehir → 25 + 5.
        assertEquals(listOf(25, 5), source.summaryCalls.map { it.size })
        assertEquals(cities.map { it.id }, source.summaryCalls.flatten().map { it.id })
        for (i in 0 until 30) {
            assertEquals(i.toDouble(), outcome.summaries["c$i"]!!.temperatureC!!, 0.0)
        }
        assertTrue(store.entries.isEmpty())
    }

    @Test
    fun citySummaries_emptyListAndNonSupportingSourceReturnEmptyWithoutError() = runBlocking {
        var factoryCalls = 0
        val repository = DefaultWeatherRepository(FakeWeatherCacheStore()) { _ ->
            factoryCalls++
            source(forecast = testForecast())
        }

        val empty = repository.citySummaries(emptyList(), Settings())
        assertTrue(empty.summaries.isEmpty())
        assertNull(empty.error)
        assertEquals("Boş liste veri kaynağı kurmamalı", 0, factoryCalls)

        // CitySummaryDataSource uygulamayan kaynak: boş harita, hata yok (mevcut fake'ler kırılmaz).
        val unsupported = repository.citySummaries(listOf(testCity("a", "A")), Settings())
        assertTrue(unsupported.summaries.isEmpty())
        assertNull(unsupported.error)
        assertEquals(1, factoryCalls)
    }

    @Test
    fun citySummaries_batchFailure_smallListFallsBackIndividually() = runBlocking {
        val cities = listOf(testCity("a", "A"), testCity("b", "B"), testCity("c", "C"))
        val source = FakeSummarySource { chunk ->
            if (chunk.size > 1) throw WeatherException(WeatherError.Server(400))
            when (chunk.single().id) {
                "a" -> listOf(summary(11.0))
                "b" -> throw WeatherException(WeatherError.Parse)
                else -> listOf(summary(13.0))
            }
        }
        val repository = DefaultWeatherRepository(FakeWeatherCacheStore()) { source }

        val outcome = repository.citySummaries(cities, Settings())

        // Başarılı tek tek yanıtlar korunur, ilk hata raporlanır.
        assertEquals(setOf("a", "c"), outcome.summaries.keys)
        assertEquals(11.0, outcome.summaries["a"]!!.temperatureC!!, 0.0)
        assertEquals(13.0, outcome.summaries["c"]!!.temperatureC!!, 0.0)
        assertEquals(WeatherError.Parse, outcome.error)
        assertEquals(
            listOf(listOf("a", "b", "c"), listOf("a"), listOf("b"), listOf("c")),
            source.summaryCalls.map { call -> call.map { it.id } }
        )
    }

    @Test
    fun citySummaries_batchFailure_largeListReturnsEmptyAndErrorWithoutFallback() = runBlocking {
        val cities = (0 until 6).map { testCity("c$it", "C$it") }
        val source = FakeSummarySource { throw HttpTimeoutException() }
        val repository = DefaultWeatherRepository(FakeWeatherCacheStore()) { source }

        val outcome = repository.citySummaries(cities, Settings())

        assertTrue(outcome.summaries.isEmpty())
        assertEquals(WeatherError.Timeout, outcome.error)
        assertEquals("6 şehir > 5: tek tek fallback yapılmamalı", 1, source.summaryCalls.size)
    }

    @Test
    fun citySummaries_fallbackAllNullReportsOriginalBatchError() = runBlocking {
        val cities = listOf(testCity("a", "A"), testCity("b", "B"))
        val source = FakeSummarySource { chunk ->
            if (chunk.size > 1) throw WeatherException(WeatherError.Server(400))
            listOf(null)
        }
        val repository = DefaultWeatherRepository(FakeWeatherCacheStore()) { source }

        val outcome = repository.citySummaries(cities, Settings())

        assertTrue(outcome.summaries.isEmpty())
        assertEquals(WeatherError.Server(400), outcome.error)
        assertEquals(3, source.summaryCalls.size)
    }

    @Test
    fun citySummaries_invalidCustomServerReturnsInvalidServerWithoutFactoryCall() = runBlocking {
        var factoryCalls = 0
        val repository = DefaultWeatherRepository(FakeWeatherCacheStore()) { _ ->
            factoryCalls++
            error("Geçersiz sunucu adresinde veri kaynağı oluşturulmamalıydı")
        }

        val outcome = repository.citySummaries(
            listOf(testCity("a", "A")),
            Settings(serverPreset = ServerPreset.CUSTOM, customServerUrl = "http://gecersiz.example.com")
        )

        assertEquals(WeatherError.InvalidServer, outcome.error)
        assertTrue(outcome.summaries.isEmpty())
        assertEquals(0, factoryCalls)
    }

    @Test
    fun citySummaries_mapsTransportErrorsLikeRefresh() = runBlocking {
        val cities = (0 until 6).map { testCity("c$it", "C$it") }
        val customSettings = Settings(
            serverPreset = ServerPreset.CUSTOM,
            customServerUrl = "https://gecerli.example.com"
        )
        val cases = listOf(
            ErrorCase(HttpTimeoutException(), Settings(), WeatherError.Timeout),
            ErrorCase(
                HttpRateLimitException(retryAfterSeconds = 60L, responseBody = "slow"),
                Settings(),
                WeatherError.Server(429, "slow")
            ),
            ErrorCase(HttpOfflineException(), Settings(), WeatherError.Network),
            ErrorCase(HttpOfflineException(), customSettings, WeatherError.CustomServerUnreachable),
            ErrorCase(WeatherException(WeatherError.Parse), Settings(), WeatherError.Parse),
            ErrorCase(IllegalStateException("beklenmeyen"), Settings(), WeatherError.Network)
        )
        for (case in cases) {
            val source = FakeSummarySource { throw case.thrown }
            val repository = DefaultWeatherRepository(FakeWeatherCacheStore()) { source }

            val outcome = repository.citySummaries(cities, case.settings)

            assertEquals("Hata eşlemesi: ${case.thrown}", case.expected, outcome.error)
            assertTrue(outcome.summaries.isEmpty())
            assertEquals("6 şehirde fallback yok", 1, source.summaryCalls.size)
        }
    }

    @Test
    fun citySummaries_cancellationIsPropagated() = runBlocking {
        val cancellation = CancellationException("iptal")
        val source = FakeSummarySource { throw cancellation }
        val repository = DefaultWeatherRepository(FakeWeatherCacheStore()) { source }

        try {
            repository.citySummaries(listOf(testCity("a", "A")), Settings())
            fail("İptal istisnası yutulmamalıydı")
        } catch (e: CancellationException) {
            assertSame(cancellation, e)
        }
    }

    @Test
    fun citySummaries_smallListTimeoutDoesNotRepeatRequestPerCity() = runBlocking {
        val cities = listOf(testCity("a", "A"), testCity("b", "B"), testCity("c", "C"))
        val source = FakeSummarySource { throw HttpTimeoutException() }
        val repository = DefaultWeatherRepository(FakeWeatherCacheStore()) { source }

        val outcome = repository.citySummaries(cities, Settings())

        // Zaman aşımında tekil fallback yok: 3 şehir için 3×120 sn beklenmez, tek hata döner.
        assertEquals(WeatherError.Timeout, outcome.error)
        assertTrue(outcome.summaries.isEmpty())
        assertEquals("Zaman aşımında yalnız 1 batch isteği", 1, source.summaryCalls.size)
    }

    @Test
    fun citySummaries_singleCityBadRequestDoesNotRepeatSameRequest() = runBlocking {
        val source = FakeSummarySource { throw WeatherException(WeatherError.Server(400)) }
        val repository = DefaultWeatherRepository(FakeWeatherCacheStore()) { source }

        val outcome = repository.citySummaries(listOf(testCity("a", "A")), Settings())

        // Tek şehirde batch zaten tek istek; aynı istek ikinci kez tekrarlanmaz.
        assertEquals(WeatherError.Server(400), outcome.error)
        assertTrue(outcome.summaries.isEmpty())
        assertEquals(1, source.summaryCalls.size)
    }

    @Test
    fun citySummaries_smallListRateLimitDoesNotFallback() = runBlocking {
        val cities = listOf(testCity("a", "A"), testCity("b", "B"))
        val source = FakeSummarySource {
            throw HttpRateLimitException(retryAfterSeconds = 60L, responseBody = "slow")
        }
        val repository = DefaultWeatherRepository(FakeWeatherCacheStore()) { source }

        val outcome = repository.citySummaries(cities, Settings())

        // 429'da her şehir için yeni istek atmak rate limit'i daha da kötüleştirir.
        assertEquals(WeatherError.Server(429, "slow"), outcome.error)
        assertTrue(outcome.summaries.isEmpty())
        assertEquals(1, source.summaryCalls.size)
    }

    @Test
    fun citySummaries_customServerUnreachableDoesNotFallback() = runBlocking {
        val cities = listOf(testCity("a", "A"), testCity("b", "B"))
        val source = FakeSummarySource { throw HttpOfflineException() }
        val repository = DefaultWeatherRepository(FakeWeatherCacheStore()) { source }
        val settings = Settings(
            serverPreset = ServerPreset.CUSTOM,
            customServerUrl = "https://gecerli.example.com"
        )

        val outcome = repository.citySummaries(cities, settings)

        assertEquals(WeatherError.CustomServerUnreachable, outcome.error)
        assertTrue(outcome.summaries.isEmpty())
        assertEquals(1, source.summaryCalls.size)
    }
}
