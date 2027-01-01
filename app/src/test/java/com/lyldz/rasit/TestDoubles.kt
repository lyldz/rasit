package com.lyldz.rasit

import com.lyldz.rasit.alerts.AlertState
import com.lyldz.rasit.alerts.AlertStateStore
import com.lyldz.rasit.alerts.NotificationHelper
import com.lyldz.rasit.alerts.WeatherAlert
import com.lyldz.rasit.data.DownloadResult
import com.lyldz.rasit.data.UpdateInfo
import com.lyldz.rasit.data.UpdaterService
import com.lyldz.rasit.data.cache.WeatherCacheStore
import com.lyldz.rasit.data.cities.CityCatalog
import com.lyldz.rasit.data.cities.CitySearch
import com.lyldz.rasit.data.cities.TurkeyCity
import com.lyldz.rasit.data.local.CityRepository
import com.lyldz.rasit.data.local.SettingsRepository
import com.lyldz.rasit.data.location.GeoPoint
import com.lyldz.rasit.data.location.LocationProvider
import com.lyldz.rasit.data.model.CachedWeather
import com.lyldz.rasit.data.model.CurrentWeather
import com.lyldz.rasit.data.model.DailyPoint
import com.lyldz.rasit.data.model.Forecast
import com.lyldz.rasit.data.model.GeocodingDataSource
import com.lyldz.rasit.data.model.HourlyPoint
import com.lyldz.rasit.data.model.RadarFrame
import com.lyldz.rasit.data.model.RadarTileSource
import com.lyldz.rasit.data.model.SavedCity
import com.lyldz.rasit.data.model.Settings
import com.lyldz.rasit.data.repository.CitySummaryOutcome
import com.lyldz.rasit.data.repository.RefreshOutcome
import com.lyldz.rasit.data.repository.WeatherRepository
import com.lyldz.rasit.di.AppContainer
import com.lyldz.rasit.di.AppContainerDependencies
import com.lyldz.rasit.di.AppForegroundState
import com.lyldz.rasit.ui.CitiesViewModel
import com.lyldz.rasit.ui.HomeViewModel
import com.lyldz.rasit.ui.RadarViewModel
import com.lyldz.rasit.ui.SettingsViewModel
import com.lyldz.rasit.widget.WidgetUpdater
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
fun vmTest(block: suspend TestScope.() -> Unit) = runTest {
    Dispatchers.setMain(StandardTestDispatcher(testScheduler))
    try {
        block()
    } finally {
        Dispatchers.resetMain()
    }
}

fun testCity(
    id: String,
    name: String = id.uppercase(),
    latitude: Double = 41.0,
    longitude: Double = 29.0,
    isGps: Boolean = false
): SavedCity = SavedCity(
    id = id,
    name = name,
    region = "Türkiye",
    country = "Türkiye",
    latitude = latitude,
    longitude = longitude,
    isGps = isGps
)

fun testForecast(
    fetchedAt: Long = 1_000L,
    temperatureC: Double = 20.0,
    weatherCode: Int = 0,
    latitude: Double = 41.0,
    longitude: Double = 29.0
): Forecast {
    val current = CurrentWeather(
        time = "2026-12-29T08:30",
        temperatureC = temperatureC,
        apparentTemperatureC = temperatureC - 1.0,
        humidityPercent = 60,
        precipitationMm = 0.0,
        weatherCode = weatherCode,
        cloudCoverPercent = 20,
        pressureHpa = 1013.0,
        windSpeedKmh = 5.0,
        windGustsKmh = 10.0,
        windDirectionDeg = 180,
        isDay = true,
        dewPointC = 5.0
    )
    val hourly = (0 until 6).map { index ->
        HourlyPoint(
            time = "2026-12-29T${(8 + index).toString().padStart(2, '0')}:00",
            temperatureC = temperatureC + index,
            precipitationProbability = 0,
            precipitationMm = 0.0,
            weatherCode = 0,
            uvIndex = 0.5,
            humidityPercent = 60,
            windSpeedKmh = 5.0,
            windGustsKmh = 10.0,
            isDay = true
        )
    }
    val daily = listOf(
        DailyPoint(
            date = "2026-12-29",
            weatherCode = 0,
            tempMaxC = temperatureC + 5.0,
            tempMinC = temperatureC - 5.0,
            precipitationSumMm = 0.0,
            precipitationProbabilityMax = 0,
            sunrise = "2026-12-29T07:30",
            sunset = "2026-12-29T17:30",
            uvIndexMax = 2.0,
            windMaxKmh = 10.0,
            windGustsMaxKmh = 20.0
        )
    )
    return Forecast(
        timezone = "Europe/Istanbul",
        utcOffsetSeconds = 10800,
        fetchedAt = fetchedAt,
        latitude = latitude,
        longitude = longitude,
        current = current,
        hourly = hourly,
        daily = daily
    )
}

fun testCached(
    fetchedAt: Long = 1_000L,
    temperatureC: Double = 20.0,
    weatherCode: Int = 0
): CachedWeather = CachedWeather(
    forecast = testForecast(fetchedAt = fetchedAt, temperatureC = temperatureC, weatherCode = weatherCode),
    airQuality = null,
    fetchedAt = fetchedAt
)

class FakeSettingsRepository(initial: Settings = Settings()) : SettingsRepository {
    val state = MutableStateFlow(initial)
    val updates = CopyOnWriteArrayList<Settings>()
    override val settings: Flow<Settings> = state

    override suspend fun update(transform: (Settings) -> Settings) {
        val next = transform(state.value)
        state.value = next
        updates += next
    }
}

class FakeCityRepository(
    initialCities: List<SavedCity> = emptyList(),
    initialSelectedId: String? = initialCities.firstOrNull()?.id
) : CityRepository {
    val citiesState = MutableStateFlow(initialCities)
    val selectedState = MutableStateFlow(initialSelectedId)
    val removed = CopyOnWriteArrayList<String>()

    override val cities: Flow<List<SavedCity>> = citiesState
    override val selectedCityId: Flow<String?> = selectedState

    override suspend fun addCity(city: SavedCity, select: Boolean): Boolean {
        val existing = citiesState.value.firstOrNull { it.id == city.id }
        if (existing == null) {
            citiesState.value = if (city.isGps) listOf(city) + citiesState.value else citiesState.value + city
        }
        if (select || selectedState.value == null) selectedState.value = city.id
        return existing == null
    }

    override suspend fun updateGpsCity(city: SavedCity, select: Boolean) {
        val withoutGps = citiesState.value.filterNot { it.isGps }
        citiesState.value = listOf(city) + withoutGps
        if (select) selectedState.value = city.id
    }

    override suspend fun removeCity(id: String) {
        removed += id
        val next = citiesState.value.filterNot { it.id == id }
        citiesState.value = next
        if (selectedState.value == id) {
            selectedState.value = next.firstOrNull()?.id
        }
    }

    override suspend fun moveCity(id: String, delta: Int) {
        val current = citiesState.value.toMutableList()
        val index = current.indexOfFirst { it.id == id }
        val target = index + delta
        if (index < 0 || target !in current.indices) return
        val item = current.removeAt(index)
        current.add(target, item)
        citiesState.value = current
    }

    override suspend fun selectCity(id: String) {
        if (citiesState.value.any { it.id == id }) {
            selectedState.value = id
        }
    }
}

class FakeWeatherCacheStore : WeatherCacheStore {
    val entries = LinkedHashMap<String, CachedWeather>()
    val removed = CopyOnWriteArrayList<String>()

    override suspend fun save(cityId: String, cached: CachedWeather) {
        entries[cityId] = cached
    }

    override suspend fun load(cityId: String): CachedWeather? = entries[cityId]

    override suspend fun remove(cityId: String) {
        removed += cityId
        entries.remove(cityId)
    }
}

class FakeWeatherRepository(
    val cacheStore: FakeWeatherCacheStore = FakeWeatherCacheStore()
) : WeatherRepository {
    class RefreshCall(val city: SavedCity, val settings: Settings) {
        val outcome = CompletableDeferred<RefreshOutcome>()
        @Volatile
        var cancelled: Boolean = false
    }

    val calls = CopyOnWriteArrayList<RefreshCall>()
    val loadCachedCalls = CopyOnWriteArrayList<String>()
    val citySummaryCalls = CopyOnWriteArrayList<List<SavedCity>>()

    /** Şehir özetleri batch'i için varsayılan yanıt: boş harita, hata yok. */
    var citySummariesResponder: suspend (List<SavedCity>, Settings) -> CitySummaryOutcome =
        { _, _ -> CitySummaryOutcome(emptyMap(), null) }

    /**
     * null ise her çağrı [calls] içindeki [RefreshCall.outcome] tamamlanana kadar bekler.
     * Varsayılan olarak önbellekteki kaydı hata vermeden döndürür.
     */
    var autoRespond: (suspend (SavedCity, Settings, Int) -> RefreshOutcome)? = { city, _, _ ->
        RefreshOutcome(cacheStore.entries[city.id], null)
    }

    /** true ise iptal edilen çağrı yine de geç yanıtı işleyebilir (sınır testi için). */
    var ignoreCancellation: Boolean = false

    override suspend fun loadCached(cityId: String): CachedWeather? {
        loadCachedCalls += cityId
        return cacheStore.entries[cityId]
    }

    override suspend fun refresh(city: SavedCity, settings: Settings): RefreshOutcome {
        val call = RefreshCall(city, settings)
        calls += call
        val index = calls.size - 1
        autoRespond?.let { response ->
            call.outcome.complete(response(city, settings, index))
        }
        return try {
            if (ignoreCancellation) {
                withContext(NonCancellable) { call.outcome.await() }
            } else {
                call.outcome.await()
            }
        } catch (e: CancellationException) {
            call.cancelled = true
            throw e
        }
    }

    override suspend fun citySummaries(
        cities: List<SavedCity>,
        settings: Settings
    ): CitySummaryOutcome {
        citySummaryCalls += cities.toList()
        return citySummariesResponder(cities, settings)
    }
}

class FakeAlertStateStore(var state: AlertState = AlertState()) : AlertStateStore {
    val saves = CopyOnWriteArrayList<AlertState>()

    override suspend fun load(): AlertState = state

    override suspend fun save(state: AlertState) {
        this.state = state
        saves += state
    }
}

class FakeNotificationHelper : NotificationHelper {
    data class LiveShow(
        val forecast: Forecast,
        val cityName: String,
        val settings: Settings,
        val cityId: String?
    )

    val channelEnsured = AtomicInteger(0)
    val liveShows = CopyOnWriteArrayList<LiveShow>()
    val alerts = CopyOnWriteArrayList<WeatherAlert>()
    val cancelCount = AtomicInteger(0)

    override fun ensureChannel() {
        channelEnsured.incrementAndGet()
    }

    override fun showLiveWeather(
        forecast: Forecast,
        cityName: String,
        settings: Settings,
        cityId: String?
    ) {
        liveShows += LiveShow(forecast, cityName, settings, cityId)
    }

    override fun cancelLiveWeather() {
        cancelCount.incrementAndGet()
    }

    override fun notifyAlert(alert: WeatherAlert) {
        alerts += alert
    }
}

class FakeWidgetUpdater : WidgetUpdater {
    val updates = AtomicInteger(0)

    override suspend fun updateAll() {
        updates.incrementAndGet()
    }
}

class FakeLocationProvider(var point: GeoPoint? = null) : LocationProvider {
    var handler: (suspend () -> GeoPoint?)? = null

    override suspend fun currentLocation(): GeoPoint? {
        val custom = handler
        return if (custom != null) custom() else point
    }
}

class FakeCityCatalog(
    override val cities: List<TurkeyCity> = listOf(
        TurkeyCity("ist", "İstanbul", "İstanbul", "il", 41.0138, 28.9497),
        TurkeyCity("ank", "Ankara", "Ankara", "il", 39.9334, 32.8597)
    )
) : CityCatalog {
    override fun search(query: String, limit: Int): List<TurkeyCity> =
        CitySearch.search(cities, query, limit)

    override fun nearest(latitude: Double, longitude: Double): TurkeyCity? {
        if (cities.isEmpty()) return null
        return cities.minByOrNull { city ->
            val dLat = city.latitude - latitude
            val dLon = city.longitude - longitude
            dLat * dLat + dLon * dLon
        }
    }
}

class FakeRadarTileSource : RadarTileSource {
    override val maxZoom: Int = 7
    override val colorSchemeName: String = "Test"
    override val attribution: String = "Test"
    var frames: List<RadarFrame> = emptyList()
    var failure: Exception? = null
    val fetchCount = AtomicInteger(0)

    override suspend fun fetchFrames(): List<RadarFrame> {
        fetchCount.incrementAndGet()
        failure?.let { throw it }
        return frames
    }

    override fun tileUrlTemplate(frame: RadarFrame): String = frame.tileUrlTemplate
}

class FakeUpdaterService : UpdaterService {
    var fetchLatestHandler: suspend () -> UpdateInfo? = { null }
    var downloadHandler: suspend (UpdateInfo, (Long, Long) -> Unit) -> DownloadResult =
        { _, _ -> DownloadResult.Failed }

    val fetchCount = AtomicInteger(0)
    val downloads = CopyOnWriteArrayList<UpdateInfo>()

    override suspend fun fetchLatest(): UpdateInfo? {
        fetchCount.incrementAndGet()
        return fetchLatestHandler()
    }

    override suspend fun download(
        info: UpdateInfo,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): DownloadResult {
        downloads += info
        return downloadHandler(info, onProgress)
    }
}

class FakeGeocodingDataSource(
    private val results: List<SavedCity> = emptyList(),
    var failure: Exception? = null
) : GeocodingDataSource {
    override suspend fun search(query: String, count: Int): List<SavedCity> {
        failure?.let { throw it }
        return results.take(count)
    }
}

class FakeForegroundState(initial: Boolean = true) : AppForegroundState {
    val state = MutableStateFlow(initial)
    override val isForeground: StateFlow<Boolean> = state
}

class TestContainer(
    val settings: FakeSettingsRepository = FakeSettingsRepository(),
    val cities: FakeCityRepository = FakeCityRepository(),
    val cacheStore: FakeWeatherCacheStore = FakeWeatherCacheStore(),
    val weather: FakeWeatherRepository = FakeWeatherRepository(cacheStore),
    val catalog: FakeCityCatalog = FakeCityCatalog(),
    val radar: FakeRadarTileSource = FakeRadarTileSource(),
    val location: FakeLocationProvider = FakeLocationProvider(),
    val notifications: FakeNotificationHelper = FakeNotificationHelper(),
    val widgets: FakeWidgetUpdater = FakeWidgetUpdater(),
    val updater: FakeUpdaterService = FakeUpdaterService(),
    val foreground: FakeForegroundState = FakeForegroundState(),
    val alerts: FakeAlertStateStore = FakeAlertStateStore()
) {
    var geocodingFactory: (Settings) -> GeocodingDataSource = { FakeGeocodingDataSource() }

    val container: AppContainer = AppContainer(
        AppContainerDependencies(
            settingsRepository = settings,
            cityRepository = cities,
            alertStateStore = alerts,
            weatherCacheStore = cacheStore,
            weatherRepository = weather,
            geocodingDataSourceFactory = { geocodingFactory(it) },
            cityCatalog = catalog,
            radarTileSource = radar,
            locationProvider = location,
            notificationHelper = notifications,
            widgetUpdater = widgets,
            updaterService = updater,
            foregroundState = foreground
        )
    )
}

fun TestContainer.homeViewModel(): HomeViewModel = HomeViewModel(
    settingsRepository = settings,
    cityRepository = cities,
    weatherRepository = weather,
    notificationHelper = notifications,
    widgetUpdater = widgets,
    locationProvider = location,
    cityCatalog = catalog,
    weatherCacheStore = cacheStore
)

fun TestContainer.radarViewModel(): RadarViewModel = RadarViewModel(
    tileSource = radar,
    cityRepository = cities
)

fun TestContainer.citiesViewModel(): CitiesViewModel = CitiesViewModel(
    cityRepository = cities,
    weatherCacheStore = cacheStore,
    settingsRepository = settings,
    cityCatalog = catalog,
    geocodingDataSourceFactory = { geocodingFactory(it) },
    weatherRepository = weather
)

fun TestContainer.settingsViewModel(): SettingsViewModel = SettingsViewModel(
    settingsRepository = settings,
    updaterService = updater,
    foregroundState = foreground
)
