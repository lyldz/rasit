package com.lyldz.rasit

import com.lyldz.rasit.data.model.AirQuality
import com.lyldz.rasit.data.model.Forecast
import com.lyldz.rasit.data.model.ForecastModel
import com.lyldz.rasit.data.model.Settings
import com.lyldz.rasit.data.model.ServerPreset
import com.lyldz.rasit.data.model.WeatherDataSource
import com.lyldz.rasit.data.model.WeatherError
import com.lyldz.rasit.data.model.WeatherException
import com.lyldz.rasit.data.weather.HttpRateLimitException
import com.lyldz.rasit.data.repository.DefaultWeatherRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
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
        // Mevcut davranış: AQI isteği başarısız olursa taze tahmin kaydedilir, AQI başarısız işaretlenir.
        assertNull(cached.airQuality)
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
}
