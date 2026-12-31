package com.lyldz.rasit.di

import android.app.Application
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.preferencesDataStoreFile
import com.lyldz.rasit.alerts.AlertStateStore
import com.lyldz.rasit.alerts.AndroidNotificationHelper
import com.lyldz.rasit.alerts.DataStoreAlertStateStore
import com.lyldz.rasit.alerts.NotificationHelper
import com.lyldz.rasit.data.AndroidUpdaterService
import com.lyldz.rasit.data.UpdaterService
import com.lyldz.rasit.data.cache.DataStoreWeatherCacheStore
import com.lyldz.rasit.data.cache.WeatherCacheStore
import com.lyldz.rasit.data.cities.CityCatalog
import com.lyldz.rasit.data.cities.TurkeyCities
import com.lyldz.rasit.data.geocoding.OpenMeteoGeocodingDataSource
import com.lyldz.rasit.data.local.CityRepository
import com.lyldz.rasit.data.local.DataStoreCityRepository
import com.lyldz.rasit.data.local.DataStoreSettingsRepository
import com.lyldz.rasit.data.local.SettingsRepository
import com.lyldz.rasit.data.location.AndroidLocationProvider
import com.lyldz.rasit.data.location.LocationProvider
import com.lyldz.rasit.data.model.GeocodingDataSource
import com.lyldz.rasit.data.model.RadarTileSource
import com.lyldz.rasit.data.model.Settings
import com.lyldz.rasit.data.repository.DefaultWeatherRepository
import com.lyldz.rasit.data.repository.WeatherRepository
import com.lyldz.rasit.data.weather.DefaultServerProbe
import com.lyldz.rasit.data.weather.OpenMeteoWeatherDataSource
import com.lyldz.rasit.data.weather.ServerProbe
import com.lyldz.rasit.radar.RainViewerRadarSource
import com.lyldz.rasit.widget.GlanceWidgetUpdater
import com.lyldz.rasit.widget.WidgetUpdater

/**
 * Uygulama bağımlılıklarının sınırları. Üretimde [productionDependencies] doldurur;
 * testler sahte repository/servislerle aynı sınıfı kurabilir.
 */
class AppContainerDependencies(
    val settingsRepository: SettingsRepository,
    val cityRepository: CityRepository,
    val alertStateStore: AlertStateStore,
    val weatherCacheStore: WeatherCacheStore,
    val weatherRepository: WeatherRepository,
    val geocodingDataSourceFactory: (Settings) -> GeocodingDataSource,
    val cityCatalog: CityCatalog,
    val radarTileSource: RadarTileSource,
    val locationProvider: LocationProvider,
    val notificationHelper: NotificationHelper,
    val widgetUpdater: WidgetUpdater,
    val updaterService: UpdaterService,
    val foregroundState: AppForegroundState
)

/** Hafif kurucu (constructor) bağımlılık grafiği. */
class AppContainer(
    private val dependencies: AppContainerDependencies
) {
    val settingsRepository: SettingsRepository get() = dependencies.settingsRepository
    val cityRepository: CityRepository get() = dependencies.cityRepository
    val alertStateStore: AlertStateStore get() = dependencies.alertStateStore
    val weatherCacheStore: WeatherCacheStore get() = dependencies.weatherCacheStore
    val weatherRepository: WeatherRepository get() = dependencies.weatherRepository
    val geocodingDataSourceFactory: (Settings) -> GeocodingDataSource
        get() = dependencies.geocodingDataSourceFactory
    val cityCatalog: CityCatalog get() = dependencies.cityCatalog
    val radarTileSource: RadarTileSource get() = dependencies.radarTileSource
    val locationProvider: LocationProvider get() = dependencies.locationProvider
    val notificationHelper: NotificationHelper get() = dependencies.notificationHelper
    val widgetUpdater: WidgetUpdater get() = dependencies.widgetUpdater
    val updaterService: UpdaterService get() = dependencies.updaterService
    val foregroundState: AppForegroundState get() = dependencies.foregroundState

    /**
     * Kendi sunucu bağlantı testi. Durum tutmayan hafif bir sınır olduğu için her
     * erişimde kurulur; testler `SettingsViewModel`'e sahte `ServerProbe` geçirir.
     */
    val serverProbe: ServerProbe get() = DefaultServerProbe()

    /** Üretim: Application başına tek örneği bu kurucu ile oluşturur. */
    constructor(app: Application) : this(productionDependencies(app))
}

/**
 * Üretim şehir arama kaynağı: her ayar anlık görüntüsü için uç noktaları
 * `Settings.geocodingEndpoints()` üzerinden sıralı olarak verir (kendi sunucu → genel
 * Open-Meteo fallback'i). Ayrı fonksiyon, Android bağımlılığı olmadan test edilebilir.
 */
internal fun defaultGeocodingDataSourceFactory(): (Settings) -> GeocodingDataSource = { settings ->
    OpenMeteoGeocodingDataSource(endpointsProvider = { settings.geocodingEndpoints() })
}

private fun productionDependencies(app: Application): AppContainerDependencies {
    val prefsDataStore: DataStore<Preferences> =
        PreferenceDataStoreFactory.create(
            ReplaceFileCorruptionHandler { emptyPreferences() }
        ) { app.preferencesDataStoreFile("rasit_prefs") }

    val cacheDataStore: DataStore<Preferences> =
        PreferenceDataStoreFactory.create(
            ReplaceFileCorruptionHandler { emptyPreferences() }
        ) { app.preferencesDataStoreFile("rasit_cache") }

    val weatherCacheStore: WeatherCacheStore = DataStoreWeatherCacheStore(cacheDataStore)
    val settingsRepository: SettingsRepository = DataStoreSettingsRepository(prefsDataStore)
    val cityRepository: CityRepository = DataStoreCityRepository(prefsDataStore)
    val alertStateStore: AlertStateStore = DataStoreAlertStateStore(prefsDataStore)

    return AppContainerDependencies(
        settingsRepository = settingsRepository,
        cityRepository = cityRepository,
        alertStateStore = alertStateStore,
        weatherCacheStore = weatherCacheStore,
        weatherRepository = DefaultWeatherRepository(weatherCacheStore) { settings ->
            OpenMeteoWeatherDataSource(settings)
        },
        geocodingDataSourceFactory = defaultGeocodingDataSourceFactory(),
        cityCatalog = TurkeyCities(app),
        radarTileSource = RainViewerRadarSource(),
        locationProvider = AndroidLocationProvider(app),
        notificationHelper = AndroidNotificationHelper(app),
        widgetUpdater = GlanceWidgetUpdater(app),
        updaterService = AndroidUpdaterService(app),
        foregroundState = ActivityForegroundState(app)
    )
}
