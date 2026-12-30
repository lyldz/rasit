package com.lyldz.rasit.di

import android.app.Application
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.preferencesDataStoreFile
import com.lyldz.rasit.alerts.AlertStateStore
import com.lyldz.rasit.alerts.NotificationHelper
import com.lyldz.rasit.data.cache.WeatherCacheStore
import com.lyldz.rasit.data.cities.TurkeyCities
import com.lyldz.rasit.data.geocoding.OpenMeteoGeocodingDataSource
import com.lyldz.rasit.data.local.CityRepository
import com.lyldz.rasit.data.local.SettingsRepository
import com.lyldz.rasit.data.location.LocationProvider
import com.lyldz.rasit.data.model.GeocodingDataSource
import com.lyldz.rasit.data.model.RadarTileSource
import com.lyldz.rasit.data.model.Settings
import com.lyldz.rasit.data.repository.WeatherRepository
import com.lyldz.rasit.data.weather.OpenMeteoWeatherDataSource
import com.lyldz.rasit.radar.RainViewerRadarSource
import com.lyldz.rasit.widget.WidgetUpdater

/** Hafif kurucu (constructor) bağımlılık grafiği. */
class AppContainer(private val app: Application) {

    private val prefsDataStore: DataStore<Preferences> =
        PreferenceDataStoreFactory.create(
            ReplaceFileCorruptionHandler { emptyPreferences() }
        ) { app.preferencesDataStoreFile("rasit_prefs") }

    private val cacheDataStore: DataStore<Preferences> =
        PreferenceDataStoreFactory.create(
            ReplaceFileCorruptionHandler { emptyPreferences() }
        ) { app.preferencesDataStoreFile("rasit_cache") }

    val settingsRepository: SettingsRepository = SettingsRepository(prefsDataStore)
    val cityRepository: CityRepository = CityRepository(prefsDataStore)
    val alertStateStore: AlertStateStore = AlertStateStore(prefsDataStore)
    val weatherCacheStore: WeatherCacheStore = WeatherCacheStore(cacheDataStore)

    val weatherRepository: WeatherRepository = WeatherRepository(weatherCacheStore) { settings ->
        OpenMeteoWeatherDataSource(settings)
    }

    val geocodingDataSourceFactory: (Settings) -> GeocodingDataSource = { settings ->
        OpenMeteoGeocodingDataSource(endpointProvider = { settings.geocodingEndpoint() })
    }

    val turkeyCities: TurkeyCities = TurkeyCities(app)
    val radarTileSource: RadarTileSource = RainViewerRadarSource()
    val locationProvider: LocationProvider = LocationProvider(app)
    val notificationHelper: NotificationHelper = NotificationHelper(app)
    val widgetUpdater: WidgetUpdater = WidgetUpdater(app)
}
