package com.lyldz.rasit.data.repository

import com.lyldz.rasit.data.cache.WeatherCacheStore
import com.lyldz.rasit.data.model.CachedWeather
import com.lyldz.rasit.data.model.SavedCity
import com.lyldz.rasit.data.model.Settings
import com.lyldz.rasit.data.model.WeatherDataSource
import com.lyldz.rasit.data.model.WeatherError
import com.lyldz.rasit.data.model.WeatherException
import kotlinx.coroutines.CancellationException

data class RefreshOutcome(
    val cached: CachedWeather?,
    val error: WeatherError?
)

/**
 * Çevrimdışı öncelikli depo: önce önbelleği döndürür, ağdan taze veri çekince
 * hem bellekteki sonucu hem de kalıcı JSON önbelleğini günceller.
 */
class WeatherRepository(
    private val cacheStore: WeatherCacheStore,
    private val dataSourceFactory: (Settings) -> WeatherDataSource
) {
    suspend fun loadCached(cityId: String): CachedWeather? = cacheStore.load(cityId)

    suspend fun refresh(city: SavedCity, settings: Settings): RefreshOutcome {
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
            cacheStore.save(city.id, snapshot)
            RefreshOutcome(snapshot, null)
        } catch (e: WeatherException) {
            RefreshOutcome(previous, e.error)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            RefreshOutcome(previous, WeatherError.Network)
        }
    }
}
