package com.lyldz.rasit.data.local

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.lyldz.rasit.data.model.ForecastModel
import com.lyldz.rasit.data.model.ServerPreset
import com.lyldz.rasit.data.model.Settings
import com.lyldz.rasit.data.model.TempUnit
import com.lyldz.rasit.data.model.ThemeMode
import com.lyldz.rasit.data.model.WindUnit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.io.IOException

object PrefKeys {
    val THEME = stringPreferencesKey("settings_theme")
    val TEMP_UNIT = stringPreferencesKey("settings_temp_unit")
    val WIND_UNIT = stringPreferencesKey("settings_wind_unit")
    val MODEL = stringPreferencesKey("settings_model")
    val SERVER_PRESET = stringPreferencesKey("settings_server_preset")
    val CUSTOM_SERVER_URL = stringPreferencesKey("settings_custom_server_url")
    val GEO_ENABLED = booleanPreferencesKey("settings_geo_enabled")
    val CUSTOM_GEOCODING_URL = stringPreferencesKey("settings_custom_geocoding_url")
    val GEO_PUBLIC_FALLBACK = booleanPreferencesKey("settings_geo_public_fallback")
    val NOTIFICATIONS_ENABLED = booleanPreferencesKey("settings_notifications_enabled")
    val LIVE_NOTIFICATION_ENABLED = booleanPreferencesKey("settings_live_notification_enabled")
    val RAIN_THRESHOLD = intPreferencesKey("settings_rain_threshold")
    val SEVERE_WEATHER_ENABLED = booleanPreferencesKey("settings_severe_enabled")
    val ONBOARDING_COMPLETED = booleanPreferencesKey("settings_onboarding_completed")

    val SAVED_CITIES = stringPreferencesKey("saved_cities")
    val SELECTED_CITY = stringPreferencesKey("selected_city")

    val ALERT_LAST_RAIN_AT = stringPreferencesKey("alert_last_rain_at")
    val ALERT_LAST_RAIN_SIG = stringPreferencesKey("alert_last_rain_sig")
    val ALERT_LAST_SEVERE_AT = stringPreferencesKey("alert_last_severe_at")
    val ALERT_LAST_SEVERE_SIG = stringPreferencesKey("alert_last_severe_sig")
}

private fun <T : Enum<T>> String?.toEnum(values: Array<T>, default: T): T =
    this?.let { name -> values.firstOrNull { it.name == name } } ?: default

/** Kaldırılan eski sunucu ön ayarı ("OWN") dahil bilinmeyen değerleri güvenle varsayılana düşürür. */
internal fun serverPresetOrDefault(raw: String?): ServerPreset =
    raw?.let { name -> ServerPreset.values().firstOrNull { it.name == name } } ?: ServerPreset.OPEN_METEO

fun Preferences.toSettings(): Settings = Settings(
    theme = this.getOrNull(PrefKeys.THEME).toEnum(ThemeMode.values(), ThemeMode.SYSTEM),
    tempUnit = this.getOrNull(PrefKeys.TEMP_UNIT).toEnum(TempUnit.values(), TempUnit.CELSIUS),
    windUnit = this.getOrNull(PrefKeys.WIND_UNIT).toEnum(WindUnit.values(), WindUnit.KMH),
    model = this.getOrNull(PrefKeys.MODEL).toEnum(ForecastModel.values(), ForecastModel.AUTO),
    serverPreset = serverPresetOrDefault(this.getOrNull(PrefKeys.SERVER_PRESET)),
    customServerUrl = this.getOrNull(PrefKeys.CUSTOM_SERVER_URL) ?: "",
    geoEnabled = this.getOrNull(PrefKeys.GEO_ENABLED) ?: true,
    customGeocodingUrl = this.getOrNull(PrefKeys.CUSTOM_GEOCODING_URL) ?: "",
    geoPublicFallback = this.getOrNull(PrefKeys.GEO_PUBLIC_FALLBACK) ?: true,
    notificationsEnabled = this.getOrNull(PrefKeys.NOTIFICATIONS_ENABLED) ?: true,
    liveNotificationEnabled = this.getOrNull(PrefKeys.LIVE_NOTIFICATION_ENABLED) ?: true,
    rainThresholdPercent = (this.getOrNull(PrefKeys.RAIN_THRESHOLD) ?: 50).coerceIn(5, 95),
    severeWeatherEnabled = this.getOrNull(PrefKeys.SEVERE_WEATHER_ENABLED) ?: true,
    onboardingCompleted = this.getOrNull(PrefKeys.ONBOARDING_COMPLETED) ?: false
)

/** Ayar deposu sınırı; testlerde sahte uygulama ile değiştirilebilir. */
interface SettingsRepository {
    val settings: Flow<Settings>

    suspend fun update(transform: (Settings) -> Settings)
}

class DataStoreSettingsRepository(private val dataStore: DataStore<Preferences>) : SettingsRepository {

    init {
        dataStore.ensureCorruptionRecovery()
    }

    override val settings: Flow<Settings> = dataStore.data
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { it.toSettings() }
        .distinctUntilChanged()

    override suspend fun update(transform: (Settings) -> Settings) {
        dataStore.edit { prefs ->
            val next = transform(prefs.toSettings())
            prefs[PrefKeys.THEME] = next.theme.name
            prefs[PrefKeys.TEMP_UNIT] = next.tempUnit.name
            prefs[PrefKeys.WIND_UNIT] = next.windUnit.name
            prefs[PrefKeys.MODEL] = next.model.name
            prefs[PrefKeys.SERVER_PRESET] = next.serverPreset.name
            prefs[PrefKeys.CUSTOM_SERVER_URL] = next.customServerUrl
            prefs[PrefKeys.GEO_ENABLED] = next.geoEnabled
            prefs[PrefKeys.CUSTOM_GEOCODING_URL] = next.customGeocodingUrl
            prefs[PrefKeys.GEO_PUBLIC_FALLBACK] = next.geoPublicFallback
            prefs[PrefKeys.NOTIFICATIONS_ENABLED] = next.notificationsEnabled
            prefs[PrefKeys.LIVE_NOTIFICATION_ENABLED] = next.liveNotificationEnabled
            prefs[PrefKeys.RAIN_THRESHOLD] = next.rainThresholdPercent.coerceIn(5, 95)
            prefs[PrefKeys.SEVERE_WEATHER_ENABLED] = next.severeWeatherEnabled
            prefs[PrefKeys.ONBOARDING_COMPLETED] = next.onboardingCompleted
        }
    }
}
