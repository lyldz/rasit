package com.lyldz.rasit

import com.lyldz.rasit.data.model.AirQuality
import com.lyldz.rasit.data.model.Forecast
import com.lyldz.rasit.data.model.Settings
import com.lyldz.rasit.data.model.WeatherDataSource
import com.lyldz.rasit.data.model.WeatherError
import com.lyldz.rasit.data.model.WeatherException
import com.lyldz.rasit.data.repository.DefaultWeatherRepository
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class WeatherRepositoryTest {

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
}
