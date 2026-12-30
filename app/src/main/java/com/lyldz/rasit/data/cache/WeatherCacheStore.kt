package com.lyldz.rasit.data.cache

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.lyldz.rasit.data.local.ensureCorruptionRecovery
import com.lyldz.rasit.data.local.getOrNull
import com.lyldz.rasit.data.model.CachedWeather
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import java.io.IOException

class WeatherCacheStore(private val dataStore: DataStore<Preferences>) {

    init {
        dataStore.ensureCorruptionRecovery()
    }

    suspend fun save(cityId: String, cached: CachedWeather) {
        dataStore.edit { prefs ->
            prefs[key(cityId)] = WeatherCacheCodec.encode(cached)
        }
    }

    suspend fun load(cityId: String): CachedWeather? {
        val prefs = try {
            dataStore.data.catch { error ->
                if (error is IOException) emit(emptyPreferences()) else throw error
            }.first()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return null
        }
        return WeatherCacheCodec.decode(prefs.getOrNull(key(cityId)))
    }

    suspend fun remove(cityId: String) {
        dataStore.edit { prefs -> prefs.remove(key(cityId)) }
    }

    private fun key(cityId: String) = stringPreferencesKey("weather_${cityId.replace(Regex("[^A-Za-z0-9]"), "_")}")
}
