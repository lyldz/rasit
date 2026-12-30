package com.lyldz.rasit.data.local

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import com.lyldz.rasit.data.model.SavedCity
import com.lyldz.rasit.util.Coordinates
import com.lyldz.rasit.util.optStrictBooleanOrNull
import com.lyldz.rasit.util.optStrictDoubleOrNull
import com.lyldz.rasit.util.optStrictStringOrNull
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

object CityCodec {
    fun encode(cities: List<SavedCity>): String {
        val array = JSONArray()
        cities.forEach { c ->
            require(Coordinates.isValid(c.latitude, c.longitude)) { "Geçersiz şehir koordinatı" }
            array.put(JSONObject().apply {
                put("id", c.id)
                put("name", c.name)
                put("region", c.region)
                put("country", c.country)
                put("lat", c.latitude)
                put("lon", c.longitude)
                put("gps", c.isGps)
            })
        }
        return array.toString()
    }

    fun decode(raw: String?): List<SavedCity> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val array = JSONArray(raw)
            val result = ArrayList<SavedCity>(array.length())
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i) ?: continue
                val id = o.optStrictStringOrNull("id")
                val name = o.optStrictStringOrNull("name")
                if (id.isNullOrBlank() || name.isNullOrBlank()) continue
                val latitude = o.optStrictDoubleOrNull("lat") ?: continue
                val longitude = o.optStrictDoubleOrNull("lon") ?: continue
                if (!Coordinates.isValid(latitude, longitude)) continue
                result.add(
                    SavedCity(
                        id = id,
                        name = name,
                        region = o.optStrictStringOrNull("region") ?: "",
                        country = o.optStrictStringOrNull("country") ?: "Türkiye",
                        latitude = latitude,
                        longitude = longitude,
                        isGps = o.optStrictBooleanOrNull("gps") ?: false
                    )
                )
            }
            result
        } catch (_: Exception) {
            emptyList()
        }
    }
}

/** Şehir listesi ve seçili şehir deposu sınırı; testlerde sahte uygulama ile değiştirilebilir. */
interface CityRepository {
    val cities: Flow<List<SavedCity>>
    val selectedCityId: Flow<String?>

    /** Şehri ekler; zaten varsa yalnızca seçer. Yeni eklendiyse true döner. */
    suspend fun addCity(city: SavedCity, select: Boolean = true): Boolean

    suspend fun updateGpsCity(city: SavedCity, select: Boolean = true)

    suspend fun removeCity(id: String)

    /** delta = -1 yukarı, +1 aşağı. */
    suspend fun moveCity(id: String, delta: Int)

    suspend fun selectCity(id: String)
}

class DataStoreCityRepository(private val dataStore: DataStore<Preferences>) : CityRepository {

    init {
        dataStore.ensureCorruptionRecovery()
    }

    override val cities: Flow<List<SavedCity>> = dataStore.data
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { CityCodec.decode(it.getOrNull(PrefKeys.SAVED_CITIES)) }
        .distinctUntilChanged()

    override val selectedCityId: Flow<String?> = dataStore.data
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { it.getOrNull(PrefKeys.SELECTED_CITY) }
        .distinctUntilChanged()

    override suspend fun addCity(city: SavedCity, select: Boolean): Boolean {
        require(Coordinates.isValid(city.latitude, city.longitude)) { "Geçersiz şehir koordinatı" }
        var added = false
        dataStore.edit { prefs ->
            val current = CityCodec.decode(prefs.getOrNull(PrefKeys.SAVED_CITIES))
            val existing = current.firstOrNull { it.id == city.id }
            if (existing == null) {
                val next = if (city.isGps) listOf(city) + current else current + city
                prefs[PrefKeys.SAVED_CITIES] = CityCodec.encode(next)
                added = true
            }
            if (select || prefs.getOrNull(PrefKeys.SELECTED_CITY) == null) {
                prefs[PrefKeys.SELECTED_CITY] = city.id
            }
        }
        return added
    }

    override suspend fun updateGpsCity(city: SavedCity, select: Boolean) {
        require(Coordinates.isValid(city.latitude, city.longitude)) { "Geçersiz şehir koordinatı" }
        dataStore.edit { prefs ->
            val current = CityCodec.decode(prefs.getOrNull(PrefKeys.SAVED_CITIES))
            val withoutGps = current.filterNot { it.isGps }
            val next = listOf(city) + withoutGps
            prefs[PrefKeys.SAVED_CITIES] = CityCodec.encode(next)
            if (select) {
                prefs[PrefKeys.SELECTED_CITY] = city.id
            }
        }
    }

    override suspend fun removeCity(id: String) {
        dataStore.edit { prefs ->
            val current = CityCodec.decode(prefs.getOrNull(PrefKeys.SAVED_CITIES))
            val next = current.filterNot { it.id == id }
            prefs[PrefKeys.SAVED_CITIES] = CityCodec.encode(next)
            if (prefs.getOrNull(PrefKeys.SELECTED_CITY) == id) {
                next.firstOrNull()?.id?.let { prefs[PrefKeys.SELECTED_CITY] = it }
                    ?: prefs.remove(PrefKeys.SELECTED_CITY)
            }
        }
    }

    override suspend fun moveCity(id: String, delta: Int) {
        dataStore.edit { prefs ->
            val current = CityCodec.decode(prefs.getOrNull(PrefKeys.SAVED_CITIES)).toMutableList()
            val index = current.indexOfFirst { it.id == id }
            val target = index + delta
            if (index < 0 || target !in current.indices) return@edit
            val item = current.removeAt(index)
            current.add(target, item)
            prefs[PrefKeys.SAVED_CITIES] = CityCodec.encode(current)
        }
    }

    override suspend fun selectCity(id: String) {
        dataStore.edit { prefs ->
            val current = CityCodec.decode(prefs.getOrNull(PrefKeys.SAVED_CITIES))
            if (current.any { it.id == id }) {
                prefs[PrefKeys.SELECTED_CITY] = id
            }
        }
    }
}
