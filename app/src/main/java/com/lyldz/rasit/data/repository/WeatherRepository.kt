package com.lyldz.rasit.data.repository

import com.lyldz.rasit.data.cache.WeatherCacheStore
import com.lyldz.rasit.data.model.CachedWeather
import com.lyldz.rasit.data.model.SavedCity
import com.lyldz.rasit.data.model.Settings
import com.lyldz.rasit.data.model.WeatherDataSource
import com.lyldz.rasit.data.model.WeatherError
import com.lyldz.rasit.data.model.WeatherException
import com.lyldz.rasit.data.weather.HttpRateLimitException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

data class RefreshOutcome(
    val cached: CachedWeather?,
    val error: WeatherError?
)

/** Hava durumu deposu sınırı; testlerde sahte uygulama ile değiştirilebilir. */
interface WeatherRepository {
    suspend fun loadCached(cityId: String): CachedWeather?

    suspend fun refresh(city: SavedCity, settings: Settings): RefreshOutcome
}

/**
 * Çevrimdışı öncelikli depo: önce önbelleği döndürür, ağdan taze veri çekince
 * hem bellekteki sonucu hem de kalıcı JSON önbelleğini günceller.
 */
class DefaultWeatherRepository(
    private val cacheStore: WeatherCacheStore,
    private val dataSourceFactory: (Settings) -> WeatherDataSource
) : WeatherRepository {
    private val generations = ConcurrentHashMap<String, AtomicLong>()
    private val cacheLocks = ConcurrentHashMap<String, Mutex>()

    override suspend fun loadCached(cityId: String): CachedWeather? = cacheStore.load(cityId)

    override suspend fun refresh(city: SavedCity, settings: Settings): RefreshOutcome {
        val generation = generations.computeIfAbsent(city.id) { AtomicLong() }.incrementAndGet()
        val previous = cacheStore.load(city.id)
        settings.customServerValidationError()?.let {
            return RefreshOutcome(previous, WeatherError.InvalidServer)
        }
        val source = try {
            dataSourceFactory(settings)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return RefreshOutcome(previous, WeatherError.InvalidServer)
        }
        return try {
            val forecast = source.fetchForecast(city.latitude, city.longitude)
            val airQuality = try {
                source.fetchAirQuality(city.latitude, city.longitude)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            val snapshot = CachedWeather(
                forecast = forecast,
                airQuality = airQuality,
                fetchedAt = forecast.fetchedAt,
                airQualityFailed = airQuality == null
            )
            val lock = cacheLocks.computeIfAbsent(city.id) { Mutex() }
            var result: CachedWeather? = snapshot
            try {
                lock.withLock {
                    if (generations[city.id]?.get() != generation) {
                        result = cacheStore.load(city.id)
                    } else {
                        cacheStore.save(city.id, snapshot)
                        result = snapshot
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Önbellek dosyası yazılamasa bile başarılı ağ sonucu kaybedilmez.
                result = snapshot
            }
            RefreshOutcome(result, null)
        } catch (e: HttpRateLimitException) {
            RefreshOutcome(previous, WeatherError.Server(429, e.responseBody))
        } catch (e: WeatherException) {
            RefreshOutcome(previous, e.error)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            RefreshOutcome(previous, WeatherError.Network)
        }
    }
}
