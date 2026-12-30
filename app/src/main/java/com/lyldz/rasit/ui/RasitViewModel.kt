package com.lyldz.rasit.ui

import android.app.Activity
import android.app.Application
import android.os.Bundle
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.lyldz.rasit.BuildConfig
import com.lyldz.rasit.RasitApplication
import com.lyldz.rasit.data.cache.CacheFreshness
import com.lyldz.rasit.data.cities.CitySearch
import com.lyldz.rasit.data.cities.TurkeyCity
import com.lyldz.rasit.data.DownloadResult
import com.lyldz.rasit.data.UpdateInfo
import com.lyldz.rasit.data.Updater
import com.lyldz.rasit.data.model.CachedWeather
import com.lyldz.rasit.data.model.RadarFrame
import com.lyldz.rasit.data.model.SavedCity
import com.lyldz.rasit.data.model.Settings
import com.lyldz.rasit.data.model.WeatherError
import com.lyldz.rasit.data.model.WeatherException
import com.lyldz.rasit.util.Coordinates
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

data class HomeState(
    val city: SavedCity? = null,
    val cached: CachedWeather? = null,
    val isLoading: Boolean = false,
    val isRefreshing: Boolean = false,
    val error: WeatherError? = null
)

data class SearchState(
    val query: String = "",
    val localResults: List<TurkeyCity> = emptyList(),
    val externalResults: List<SavedCity> = emptyList(),
    val externalLoading: Boolean = false,
    val externalError: String? = null
)

data class RadarState(
    val frames: List<RadarFrame> = emptyList(),
    val selectedIndex: Int = 0,
    val isPlaying: Boolean = false,
    val isLoading: Boolean = false,
    val error: WeatherError? = null,
    val loadedOnce: Boolean = false
)

class RasitViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext: Application = application
    private val container = (application as RasitApplication).container
    private val settingsRepository = container.settingsRepository
    private val cityRepository = container.cityRepository

    val radarTileSource: com.lyldz.rasit.data.model.RadarTileSource get() = container.radarTileSource

    val settings: StateFlow<Settings> = settingsRepository.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, Settings())

    val cities: StateFlow<List<SavedCity>> = cityRepository.cities
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    val selectedCityId: StateFlow<String?> = cityRepository.selectedCityId
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _home = MutableStateFlow(HomeState())
    val home: StateFlow<HomeState> = _home.asStateFlow()

    private val _search = MutableStateFlow(SearchState())
    val search: StateFlow<SearchState> = _search.asStateFlow()

    private val _radar = MutableStateFlow(RadarState())
    val radar: StateFlow<RadarState> = _radar.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _locationBusy = MutableStateFlow(false)
    val locationBusy: StateFlow<Boolean> = _locationBusy.asStateFlow()

    private val _initialized = MutableStateFlow(false)
    val initialized: StateFlow<Boolean> = _initialized.asStateFlow()

    private val _updateState = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val updateState: StateFlow<UpdateUiState> = _updateState.asStateFlow()

    private val _updateResumeTick = MutableStateFlow(0)
    val updateResumeTick: StateFlow<Int> = _updateResumeTick.asStateFlow()

    private var selectedCity: SavedCity? = null
    private var refreshJob: Job? = null
    private var searchJob: Job? = null
    private var radarJob: Job? = null
    private var updateJob: Job? = null
    private val updateAttempt = AtomicInteger(0)
    private val selectionRevision = AtomicInteger(0)
    private val searchRevision = AtomicInteger(0)
    private val foregroundActivities = AtomicInteger(0)
    private var settingsInitialized = false
    private var lastSettings = Settings()

    private val activityLifecycleCallbacks = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityStarted(activity: Activity) {
            foregroundActivities.incrementAndGet()
        }

        override fun onActivityStopped(activity: Activity) {
            foregroundActivities.updateAndGet { count -> (count - 1).coerceAtLeast(0) }
        }

        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
        override fun onActivityResumed(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    }

    init {
        appContext.registerActivityLifecycleCallbacks(activityLifecycleCallbacks)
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
                            container.notificationHelper.cancelLiveWeather()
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
            val cached = container.weatherRepository.loadCached(city.id)
            if (selectedCity?.id != city.id) return@launch
            if (cached != null) {
                _home.update { it.copy(cached = cached, isLoading = false) }
                container.notificationHelper.showLiveWeather(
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
        val outcome = container.weatherRepository.refresh(city, settingsNow)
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
            container.widgetUpdater.updateAll()
            container.notificationHelper.showLiveWeather(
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
                container.notificationHelper.cancelLiveWeather()
            }
            return
        }
        container.notificationHelper.showLiveWeather(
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

    fun updateSettings(transform: (Settings) -> Settings) {
        viewModelScope.launch {
            settingsRepository.update(transform)
        }
    }

    fun addCity(city: SavedCity) {
        selectionRevision.incrementAndGet()
        val searchRevisionAtStart = searchRevision.get()
        viewModelScope.launch {
            val added = cityRepository.addCity(city, select = true)
            _message.value = if (added) "${city.name} eklendi." else "${city.name} zaten kayıtlı."
            if (searchRevision.get() == searchRevisionAtStart) clearSearch()
        }
    }

    fun removeCity(city: SavedCity) {
        selectionRevision.incrementAndGet()
        viewModelScope.launch {
            cityRepository.removeCity(city.id)
            container.weatherCacheStore.remove(city.id)
            _message.value = "${city.name} kaldırıldı."
        }
    }

    fun moveCity(id: String, delta: Int) {
        viewModelScope.launch { cityRepository.moveCity(id, delta) }
    }

    fun selectCity(id: String) {
        selectionRevision.incrementAndGet()
        viewModelScope.launch { cityRepository.selectCity(id) }
    }

    fun onSearchQueryChange(query: String) {
        searchRevision.incrementAndGet()
        searchJob?.cancel()
        val local = container.turkeyCities.search(query)
        _search.value = SearchState(
            query = query,
            localResults = local,
            externalResults = emptyList(),
            externalLoading = false,
            externalError = null
        )
        val trimmed = query.trim()
        if (trimmed.length < 2) return
        searchJob = viewModelScope.launch {
            val currentSettings = settingsRepository.settings.first()
            if (!currentSettings.geoEnabled) return@launch
            currentSettings.customGeocodingValidationError()?.let { validationError ->
                if (_search.value.query == query) {
                    _search.update { it.copy(externalError = validationError) }
                }
                return@launch
            }
            _search.update { it.copy(externalLoading = true, externalError = null) }
            delay(350)
            try {
                val source = container.geocodingDataSourceFactory(currentSettings)
                val results = source.search(trimmed, 8)
                if (_search.value.query != query) return@launch
                val existingIds = cities.value.map { it.id }.toSet()
                val localNames = container.turkeyCities.search(query, 30)
                    .map { CitySearch.normalize(it.name) }
                    .toSet()
                val filtered = results.filter {
                    it.id !in existingIds && CitySearch.normalize(it.name) !in localNames
                }
                _search.update {
                    it.copy(externalResults = filtered, externalLoading = false, externalError = null)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: WeatherException) {
                if (_search.value.query == query) {
                    _search.update {
                        it.copy(
                            externalResults = emptyList(),
                            externalLoading = false,
                            externalError = "Ek şehir araması şu an yanıt vermiyor."
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (_search.value.query == query) {
                    _search.update {
                        it.copy(
                            externalResults = emptyList(),
                            externalLoading = false,
                            externalError = "Ek şehir araması şu an yanıt vermiyor."
                        )
                    }
                }
            }
        }
    }

    fun clearSearch() {
        searchRevision.incrementAndGet()
        searchJob?.cancel()
        _search.value = SearchState()
    }

    fun consumeMessage() {
        _message.value = null
    }

    fun useCurrentLocation() {
        if (_locationBusy.value) return
        val revisionAtStart = selectionRevision.get()
        viewModelScope.launch {
            _locationBusy.value = true
            try {
                val point = container.locationProvider.currentLocation()
                if (point == null || !Coordinates.isValid(point.latitude, point.longitude)) {
                    _message.value = "Konum alınamadı. Şehri listeden seçebilirsiniz."
                } else {
                    val nearest = container.turkeyCities.nearest(point.latitude, point.longitude)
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
                    val selectGps = selectionRevision.get() == revisionAtStart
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

    fun loadRadar(force: Boolean = false) {
        if (!force && (_radar.value.loadedOnce || _radar.value.isLoading)) return
        radarJob?.cancel()
        _radar.update { it.copy(isLoading = true, error = null) }
        radarJob = viewModelScope.launch {
            try {
                val frames = container.radarTileSource.fetchFrames()
                val previousTime = _radar.value.frames.getOrNull(_radar.value.selectedIndex)?.timeSeconds
                val keptIndex = if (previousTime != null) {
                    frames.indexOfFirst { it.timeSeconds == previousTime }
                } else {
                    -1
                }
                val index = if (keptIndex >= 0) keptIndex else (frames.size - 1).coerceAtLeast(0)
                _radar.value = RadarState(
                    frames = frames,
                    selectedIndex = index,
                    isPlaying = false,
                    isLoading = false,
                    error = null,
                    loadedOnce = true
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: WeatherException) {
                _radar.update { it.copy(isLoading = false, error = e.error, loadedOnce = true) }
            } catch (_: Exception) {
                _radar.update { it.copy(isLoading = false, error = WeatherError.Network, loadedOnce = true) }
            }
        }
    }

    fun selectRadarFrame(index: Int) {
        _radar.update { state ->
            if (state.frames.isEmpty()) state
            else state.copy(
                selectedIndex = index.coerceIn(0, state.frames.lastIndex),
                isPlaying = false
            )
        }
    }

    fun toggleRadarPlayback() {
        _radar.update { state ->
            if (state.frames.size <= 1) state else state.copy(isPlaying = !state.isPlaying)
        }
    }

    fun advanceRadarFrame() {
        _radar.update { state ->
            if (!state.isPlaying || state.frames.isEmpty()) state
            else state.copy(selectedIndex = (state.selectedIndex + 1) % state.frames.size)
        }
    }

    fun pauseRadar() {
        _radar.update { it.copy(isPlaying = false) }
    }

    private fun isAppInForeground(): Boolean = foregroundActivities.get() > 0

    /** Güncellemeleri GitHub Releases üzerinden denetler; indirme durumundan bağımsız yaşam döngüsü ViewModel'dedir. */
    fun checkForUpdates() {
        when (_updateState.value) {
            is UpdateUiState.Checking,
            is UpdateUiState.Downloading,
            is UpdateUiState.ReadyToInstall,
            is UpdateUiState.Installing -> return
            else -> Unit
        }
        updateJob?.cancel()
        val attempt = updateAttempt.incrementAndGet()
        _updateState.value = UpdateUiState.Checking
        updateJob = viewModelScope.launch {
            val info = Updater.fetchLatest()
            if (updateAttempt.get() == attempt) {
                _updateState.value = when {
                    info == null -> UpdateUiState.Failed(
                        "Güncelleme bilgisi alınamadı. İnternet bağlantınızı kontrol edip tekrar deneyin."
                    )
                    Updater.isNewer(info.version, BuildConfig.VERSION_NAME) -> UpdateUiState.Available(info)
                    else -> UpdateUiState.UpToDate
                }
            }
        }
    }

    /**
     * Güncellemeyi indirir. İndirme ViewModel kapsamında sürer; Ayarlar'dan çıkmak, sekmeyi
     * değiştirmek veya kaydırmak indirmeyi iptal etmez. Yalnızca [cancelUpdateDownload]
     * veya ViewModel'in temizlenmesi iptal eder.
     *
     * İndirme bittiğinde uygulama ön plandaysa kurulum ekranı doğrudan açılır; arka plandaysa
     * Android arka plan başlatma kısıtına takılmamak için [UpdateUiState.ReadyToInstall]
     * durumunda bekletilir ve ilk `ON_RESUME` olayında kurulum ekranı açılır.
     */
    fun startUpdateDownload(info: UpdateInfo) {
        if (_updateState.value is UpdateUiState.Downloading) return
        updateJob?.cancel()
        val attempt = updateAttempt.incrementAndGet()
        _updateState.value = UpdateUiState.Downloading(info, 0L, info.sizeBytes)
        updateJob = viewModelScope.launch {
            try {
                val result = Updater.download(appContext, info) { done, total ->
                    _updateState.update { state ->
                        if (updateAttempt.get() == attempt && state is UpdateUiState.Downloading &&
                            state.info.downloadUrl == info.downloadUrl
                        ) {
                            state.copy(downloadedBytes = done, totalBytes = total)
                        } else {
                            state
                        }
                    }
                }
                if (updateAttempt.get() != attempt) return@launch
                if (result is DownloadResult.Ok) {
                    if (isAppInForeground()) {
                        launchInstall(info, result.file)
                    } else {
                        _updateState.value = UpdateUiState.ReadyToInstall(info, result.file, autoInstall = true)
                    }
                    return@launch
                }
                _updateState.value = when (result) {
                    DownloadResult.HashMismatch ->
                        UpdateUiState.Failed("İndirilen dosyanın SHA-256 özeti uyuşmuyor. Güncelleme iptal edildi.", info)
                    DownloadResult.NetworkError ->
                        UpdateUiState.Failed("Ağ hatası: güncelleme indirilemedi. İnternet bağlantınızı kontrol edip tekrar deneyin.", info)
                    DownloadResult.IncompatibleApk ->
                        UpdateUiState.Failed(
                            "İndirilen APK bu uygulamayla uyumlu değil (paket adı, sürüm veya imza farklı). " +
                                "v0.1.0/v0.1.1 debug imzalı sürümden geçerken uygulamayı bir kez kaldırıp " +
                                "https://github.com/lyldz/rasit/releases adresindeki yeni sürümü kurun.",
                            info
                        )
                    DownloadResult.Failed ->
                        UpdateUiState.Failed("Güncelleme indirilemedi. Lütfen tekrar deneyin.", info)
                    is DownloadResult.Ok ->
                        UpdateUiState.Failed("Güncelleme indirilemedi. Lütfen tekrar deneyin.", info)
                }
            } catch (e: CancellationException) {
                if (updateAttempt.get() == attempt) {
                    _updateState.update { state ->
                        if (state is UpdateUiState.Downloading) UpdateUiState.Available(state.info) else state
                    }
                }
                throw e
            } finally {
                if (updateAttempt.get() == attempt) updateJob = null
            }
        }
    }

    private fun launchInstall(info: UpdateInfo, apkFile: File) {
        if (!apkFile.exists()) {
            _updateState.value = UpdateUiState.Failed(
                "İndirilen güncelleme dosyası bulunamadı. Lütfen güncellemeyi yeniden indirin.",
                info
            )
            return
        }
        val launched = runCatching { Updater.install(appContext, apkFile) }.isSuccess
        _updateState.value = if (launched) {
            UpdateUiState.Installing(info, apkFile)
        } else {
            UpdateUiState.Failed("Kurulum ekranı açılamadı.", info)
        }
    }

    /** İndirilmiş APK'yı yeniden indirmeden kurulum ekranına verir (ReadyToInstall veya Installing). */
    fun installReadyUpdate() {
        val current = _updateState.value
        val info: UpdateInfo
        val apkFile: File
        when (current) {
            is UpdateUiState.ReadyToInstall -> {
                info = current.info
                apkFile = current.apkFile
            }
            is UpdateUiState.Installing -> {
                info = current.info
                apkFile = current.apkFile
            }
            else -> return
        }
        if (isAppInForeground()) {
            launchInstall(info, apkFile)
        } else if (current is UpdateUiState.ReadyToInstall) {
            _updateState.value = current.copy(autoInstall = true)
        }
    }

    /** Yalnızca açık "İndirmeyi iptal et" eylemi indirmeyi durdurur. */
    fun cancelUpdateDownload() {
        val current = _updateState.value
        if (current is UpdateUiState.Downloading) {
            updateAttempt.incrementAndGet()
            updateJob?.cancel()
            updateJob = null
            _updateState.value = UpdateUiState.Available(current.info)
        }
    }

    /**
     * Her `ON_RESUME` olayında çağrılır (RasitApp'te her zaman compose olan bileşen):
     * - Kurulum ekranından dönüşte [UpdateUiState.Installing] -> [UpdateUiState.ReadyToInstall]
     *   (yeniden indirme gerekmeden tekrar kurulabilir, denetleme açık kalır).
     * - Arka planda tamamlanan indirme için ilk ön plan dönüşünde kurulum ekranını açar.
     */
    fun onUpdateResume() {
        _updateResumeTick.update { it + 1 }
        when (val current = _updateState.value) {
            is UpdateUiState.Installing -> {
                _updateState.value = UpdateUiState.ReadyToInstall(current.info, current.apkFile, autoInstall = false)
            }
            is UpdateUiState.ReadyToInstall -> {
                if (current.autoInstall && isAppInForeground()) {
                    launchInstall(current.info, current.apkFile)
                }
            }
            else -> Unit
        }
    }

    override fun onCleared() {
        appContext.unregisterActivityLifecycleCallbacks(activityLifecycleCallbacks)
        super.onCleared()
    }

    companion object {
        const val GPS_CITY_ID = "gps"
    }
}

class RasitViewModelFactory(private val application: Application) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        return RasitViewModel(application) as T
    }
}
