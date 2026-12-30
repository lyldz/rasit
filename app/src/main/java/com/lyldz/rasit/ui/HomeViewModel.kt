package com.lyldz.rasit.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.lyldz.rasit.alerts.NotificationHelper
import com.lyldz.rasit.alerts.RainSignal
import com.lyldz.rasit.data.cache.CacheFreshness
import com.lyldz.rasit.data.cities.CityCatalog
import com.lyldz.rasit.data.local.CityRepository
import com.lyldz.rasit.data.local.SettingsRepository
import com.lyldz.rasit.data.location.LocationProvider
import com.lyldz.rasit.data.model.CachedWeather
import com.lyldz.rasit.data.model.SavedCity
import com.lyldz.rasit.data.model.Settings
import com.lyldz.rasit.data.model.WeatherError
import com.lyldz.rasit.data.repository.WeatherRepository
import com.lyldz.rasit.di.AppContainer
import com.lyldz.rasit.util.Coordinates
import com.lyldz.rasit.widget.WidgetUpdater
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class HomeState(
    val city: SavedCity? = null,
    val cached: CachedWeather? = null,
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val error: WeatherError? = null
)

/**
 * Ana Sayfa özelliği: seçili şehrin tahmini, yenileme, önbellek/bildirim/widget senkronu
 * ve GPS konum isteği. Ayarlar ve aktif şehir mevcut repository'lerin tek kalıcı
 * kaynağından gözlemlenir.
 */
class HomeViewModel(
    private val settingsRepository: SettingsRepository,
    private val cityRepository: CityRepository,
    private val weatherRepository: WeatherRepository,
    private val notificationHelper: NotificationHelper,
    private val widgetUpdater: WidgetUpdater,
    private val locationProvider: LocationProvider,
    private val cityCatalog: CityCatalog
) : ViewModel() {

    val settings: StateFlow<Settings> = settingsRepository.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, Settings())

    val cities: StateFlow<List<SavedCity>> = cityRepository.cities
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val selectedCityId: StateFlow<String?> = cityRepository.selectedCityId
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _home = MutableStateFlow(HomeState())
    val home: StateFlow<HomeState> = _home.asStateFlow()

    /**
     * Seçili şehrin önbellekteki tahmininden Issue #9 ortak `RainSignal` sonucu.
     * Radar ekranındaki "Tahmin: ..." bağlam satırı bu akışı okur; veri yoksa null.
     */
    val rainSignal: StateFlow<RainSignal?> = combine(home, settings) { homeState, currentSettings ->
        val forecast = homeState.cached?.forecast ?: return@combine null
        RainSignal.compute(
            forecast = forecast,
            settings = currentSettings,
            now = System.currentTimeMillis(),
            cityName = homeState.city?.name.orEmpty()
        )
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _locationBusy = MutableStateFlow(false)
    val locationBusy: StateFlow<Boolean> = _locationBusy.asStateFlow()

    private val _initialized = MutableStateFlow(false)
    val initialized: StateFlow<Boolean> = _initialized.asStateFlow()

    private var selectedCity: SavedCity? = null
    private var refreshJob: Job? = null
    private var settingsInitialized = false
    private var lastSettings = Settings()

    init {
        viewModelScope.launch {
            settingsRepository.settings.collect { current ->
                val relevantChange = settingsInitialized && (
                    current.model != lastSettings.model ||
                        current.serverPreset != lastSettings.serverPreset ||
                        current.customServerUrl != lastSettings.customServerUrl
                    )
                val liveRelevant = settingsInitialized && (
                    current.liveNotificationEnabled != lastSettings.liveNotificationEnabled ||
                        current.tempUnit != lastSettings.tempUnit ||
                        current.rainThresholdPercent != lastSettings.rainThresholdPercent
                    )
                settingsInitialized = true
                lastSettings = current
                if (relevantChange) refreshHome(force = true)
                if (liveRelevant) syncLiveNotification()
            }
        }
        viewModelScope.launch {
            combine(cityRepository.cities, cityRepository.selectedCityId) { list, id -> list to id }
                .collect { (list, id) ->
                    val city = list.firstOrNull { it.id == id } ?: list.firstOrNull()
                    val current = selectedCity
                    when {
                        city == null -> {
                            selectedCity = null
                            refreshJob?.cancel()
                            _home.value = HomeState()
                            notificationHelper.cancelLiveWeather()
                        }
                        current == null || current.id != city.id ||
                            current.latitude != city.latitude || current.longitude != city.longitude -> {
                            selectedCity = city
                            loadCity(city)
                        }
                        else -> {
                            _home.update { if (it.city != null) it.copy(city = city) else it }
                        }
                    }
                    _initialized.value = true
                }
        }
    }

    private fun loadCity(city: SavedCity) {
        refreshJob?.cancel()
        _home.value = HomeState(
            city = city,
            cached = null,
            isLoading = true,
            isRefreshing = true,
            error = null
        )
        refreshJob = viewModelScope.launch {
            val cached = weatherRepository.loadCached(city.id)
            if (selectedCity?.id != city.id) return@launch
            if (cached != null) {
                _home.update { it.copy(cached = cached, isLoading = false) }
                notificationHelper.showLiveWeather(
                    forecast = cached.forecast,
                    cityName = city.name,
                    settings = settingsRepository.settings.first()
                )
            }
            refreshCity(city)
        }
    }

    private suspend fun refreshCity(city: SavedCity) {
        val settingsNow = settingsRepository.settings.first()
        val outcome = weatherRepository.refresh(city, settingsNow)
        val active = selectedCity
        if (active?.id != city.id || active.latitude != city.latitude || active.longitude != city.longitude) return
        val current = _home.value
        val cached = outcome.cached ?: current.cached
        _home.value = current.copy(
            city = city,
            cached = cached,
            isLoading = false,
            isRefreshing = false,
            error = outcome.error
        )
        if (outcome.error == null && outcome.cached != null) {
            widgetUpdater.updateAll()
            notificationHelper.showLiveWeather(
                forecast = outcome.cached.forecast,
                cityName = city.name,
                settings = settingsNow
            )
        }
    }

    /** Canlı hava durumu bildirimini mevcut ayar ve önbellekteki seçili şehre göre günceller. */
    fun syncLiveNotification() {
        val city = selectedCity
        val cached = _home.value.cached
        val currentSettings = settings.value
        if (city == null || cached == null) {
            if (!currentSettings.liveNotificationEnabled) {
                notificationHelper.cancelLiveWeather()
            }
            return
        }
        notificationHelper.showLiveWeather(
            forecast = cached.forecast,
            cityName = city.name,
            settings = currentSettings
        )
    }

    fun refreshHome(force: Boolean = true) {
        val city = selectedCity ?: return
        if (!force && CacheFreshness.isFresh(
                _home.value.cached?.fetchedAt,
                System.currentTimeMillis(),
                CacheFreshness.OPEN_REFRESH_MS
            )
        ) return
        refreshJob?.cancel()
        _home.update { it.copy(isRefreshing = true, error = null) }
        refreshJob = viewModelScope.launch {
            if (_home.value.cached == null) _home.update { it.copy(isLoading = true) }
            refreshCity(city)
        }
    }

    /** Uygulamaya dönüldüğünde önbellek 15 dakikadan eskiyse yeniler. */
    fun refreshIfStale() {
        val city = selectedCity ?: return
        val state = _home.value
        if (state.isLoading || state.isRefreshing) return
        if (CacheFreshness.needsRefresh(
                state.cached?.fetchedAt,
                System.currentTimeMillis(),
                CacheFreshness.OPEN_REFRESH_MS
            )
        ) {
            refreshHome(force = true)
        }
    }

    fun consumeMessage() {
        _message.value = null
    }

    /**
     * GPS konumunu alıp en yakın Türkiye ilçesini bölge etiketiyle "Mevcut Konum" şehri
     * olarak kaydeder. Kullanıcı istek sürerken şehir listesini veya seçimi değiştirirse
     * GPS şehri kaydedilir ama aktif seçim çalınmaz.
     */
    fun useCurrentLocation() {
        if (_locationBusy.value) return
        val cityIdsAtStart = cities.value.map { it.id }.toSet()
        val selectedIdAtStart = selectedCityId.value
        viewModelScope.launch {
            _locationBusy.value = true
            try {
                val point = locationProvider.currentLocation()
                if (point == null || !Coordinates.isValid(point.latitude, point.longitude)) {
                    _message.value = "Konum alınamadı. Şehri listeden seçebilirsiniz."
                } else {
                    val nearest = cityCatalog.nearest(point.latitude, point.longitude)
                    val region = nearest?.let {
                        val districtPart = if (it.province != it.name) "${it.name}, ${it.province}" else it.name
                        "$districtPart, Türkiye"
                    } ?: ""
                    val gpsCity = SavedCity(
                        id = GPS_CITY_ID,
                        name = "Mevcut Konum",
                        region = region,
                        country = "Türkiye",
                        latitude = point.latitude,
                        longitude = point.longitude,
                        isGps = true
                    )
                    val selectGps = cities.value.map { it.id }.toSet() == cityIdsAtStart &&
                        selectedCityId.value == selectedIdAtStart
                    try {
                        cityRepository.updateGpsCity(gpsCity, select = selectGps)
                        _message.value = "Konum güncellendi."
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        _message.value = "Konum güncellenemedi."
                    }
                }
            } finally {
                _locationBusy.value = false
            }
        }
    }

    fun onLocationPermissionDenied() {
        _message.value = "Konum izni verilmedi. Şehri listeden seçebilirsiniz."
    }

    companion object {
        const val GPS_CITY_ID = "gps"
    }
}

class HomeViewModelFactory(private val container: AppContainer) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = HomeViewModel(
        settingsRepository = container.settingsRepository,
        cityRepository = container.cityRepository,
        weatherRepository = container.weatherRepository,
        notificationHelper = container.notificationHelper,
        widgetUpdater = container.widgetUpdater,
        locationProvider = container.locationProvider,
        cityCatalog = container.cityCatalog
    ) as T
}
