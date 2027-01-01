package com.lyldz.rasit.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.lyldz.rasit.data.cache.WeatherCacheStore
import com.lyldz.rasit.data.cities.CityCatalog
import com.lyldz.rasit.data.cities.CitySearch
import com.lyldz.rasit.data.cities.TurkeyCity
import com.lyldz.rasit.data.local.CityRepository
import com.lyldz.rasit.data.local.SettingsRepository
import com.lyldz.rasit.data.model.CachedWeather
import com.lyldz.rasit.data.model.CitySummary
import com.lyldz.rasit.data.model.GeocodingDataSource
import com.lyldz.rasit.data.model.SavedCity
import com.lyldz.rasit.data.model.Settings
import com.lyldz.rasit.data.model.WeatherException
import com.lyldz.rasit.data.repository.WeatherRepository
import com.lyldz.rasit.data.weather.ForecastSelector
import com.lyldz.rasit.di.AppContainer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger

data class SearchState(
    val query: String = "",
    val localResults: List<TurkeyCity> = emptyList(),
    val externalResults: List<SavedCity> = emptyList(),
    val externalLoading: Boolean = false,
    val externalError: String? = null
)

/** Şehirler ekranı: arama, ekleme/silme/sıralama ve aktif şehir seçimi. */
class CitiesViewModel(
    private val cityRepository: CityRepository,
    private val weatherCacheStore: WeatherCacheStore,
    private val settingsRepository: SettingsRepository,
    private val cityCatalog: CityCatalog,
    private val geocodingDataSourceFactory: (Settings) -> GeocodingDataSource,
    private val weatherRepository: WeatherRepository
) : ViewModel() {

    private val _cities = MutableStateFlow<List<SavedCity>>(emptyList())
    val cities: StateFlow<List<SavedCity>> = _cities.asStateFlow()

    /** Kayıtlı şehirler depodan en az bir kez okundu mu? (bildirim şehir eşlemesi için) */
    private val _citiesLoaded = MutableStateFlow(false)
    val citiesLoaded: StateFlow<Boolean> = _citiesLoaded.asStateFlow()

    val selectedCityId: StateFlow<String?> = cityRepository.selectedCityId
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val geoEnabled: StateFlow<Boolean> = settingsRepository.settings
        .map { it.geoEnabled }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, true)

    private val _search = MutableStateFlow(SearchState())
    val search: StateFlow<SearchState> = _search.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    /** Kayıtlı şehirlerin liste özetleri (`city.id -> özet`); önce önbellekten, sonra batch'ten. */
    private val _summaries = MutableStateFlow<Map<String, CitySummary>>(emptyMap())
    val summaries: StateFlow<Map<String, CitySummary>> = _summaries.asStateFlow()

    private val _summariesLoading = MutableStateFlow(false)
    val summariesLoading: StateFlow<Boolean> = _summariesLoading.asStateFlow()

    private val _summariesError = MutableStateFlow<String?>(null)
    val summariesError: StateFlow<String?> = _summariesError.asStateFlow()

    private var searchJob: Job? = null
    private val searchRevision = AtomicInteger(0)
    private var summariesJob: Job? = null
    private val summariesRevision = AtomicInteger(0)

    init {
        viewModelScope.launch {
            try {
                // Kayıtlı liste değiştikçe (ekleme/silme/sıralama) önce önbellekten anlık özet
                // türet, sonra tek bir batch istekle yenile. Aynı anda tek özet isteği çalışır.
                cityRepository.cities.collect { currentCities ->
                    _cities.value = currentCities
                    _citiesLoaded.value = true
                    onCitiesChanged(currentCities)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _citiesLoaded.value = true
            }
        }
    }

    private suspend fun onCitiesChanged(currentCities: List<SavedCity>) {
        val ids = currentCities.map { it.id }.toSet()
        val cachedSummaries = LinkedHashMap<String, CitySummary>()
        for (city in currentCities) {
            weatherCacheStore.load(city.id)?.let { cached ->
                cachedSummaries[city.id] = summaryFromCache(cached)
            }
        }
        _summaries.update { current ->
            val merged = LinkedHashMap<String, CitySummary>()
            current.filterKeys { it in ids }.forEach { (id, summary) -> merged[id] = summary }
            for ((id, cachedSummary) in cachedSummaries) {
                val existing = merged[id]
                // Daha taze olan kazanır: Home yenilemesi önbelleğe daha yeni veri yazmış olabilir.
                if (existing == null || cachedSummary.fetchedAt > existing.fetchedAt) {
                    merged[id] = cachedSummary
                }
            }
            merged
        }
        refreshSummaries()
    }

    /**
     * Şehir özetlerini [WeatherRepository.citySummaries] batch'i ile yeniler. Hata olursa
     * mevcut/önbellek özetleri korunur ve [summariesError] kısa mesajla dolar; "Yenile"
     * ile tekrar çağrılabilir. Önceki istek iptal edilir (tek Job).
     */
    fun refreshSummaries() {
        val currentCities = cities.value
        val revision = summariesRevision.incrementAndGet()
        summariesJob?.cancel()
        if (currentCities.isEmpty()) {
            summariesJob = null
            _summariesLoading.value = false
            _summariesError.value = null
            _summaries.value = emptyMap()
            return
        }
        summariesJob = viewModelScope.launch {
            _summariesLoading.value = true
            _summariesError.value = null
            try {
                val currentSettings = settingsRepository.settings.first()
                val outcome = weatherRepository.citySummaries(currentCities, currentSettings)
                if (summariesRevision.get() != revision) return@launch
                val ids = currentCities.map { it.id }.toSet()
                if (outcome.summaries.isNotEmpty()) {
                    _summaries.update { current ->
                        val merged = LinkedHashMap<String, CitySummary>()
                        current.filterKeys { it in ids }.forEach { (id, summary) -> merged[id] = summary }
                        outcome.summaries.forEach { (id, summary) ->
                            if (id in ids) {
                                val existing = merged[id]
                                if (existing == null || summary.fetchedAt >= existing.fetchedAt) {
                                    merged[id] = summary
                                }
                            }
                        }
                        merged
                    }
                }
                _summariesError.value = if (outcome.error != null) SUMMARIES_ERROR_MESSAGE else null
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (summariesRevision.get() == revision) {
                    _summariesError.value = SUMMARIES_ERROR_MESSAGE
                }
            } finally {
                if (summariesRevision.get() == revision) {
                    _summariesLoading.value = false
                }
            }
        }
    }

    private fun summaryFromCache(cached: CachedWeather): CitySummary {
        val forecast = cached.forecast
        val today = ForecastSelector.today(forecast)
        return CitySummary(
            temperatureC = forecast.current.temperatureC,
            weatherCode = forecast.current.weatherCode,
            isDay = forecast.current.isDay,
            tempMaxC = today?.tempMaxC,
            tempMinC = today?.tempMinC,
            precipitationProbabilityMax = today?.precipitationProbabilityMax,
            fetchedAt = cached.fetchedAt
        )
    }

    fun addCity(city: SavedCity) {
        val searchRevisionAtStart = searchRevision.get()
        viewModelScope.launch {
            val added = cityRepository.addCity(city, select = true)
            _message.value = if (added) "${city.name} eklendi." else "${city.name} zaten kayıtlı."
            if (searchRevision.get() == searchRevisionAtStart) clearSearch()
        }
    }

    fun removeCity(city: SavedCity) {
        viewModelScope.launch {
            cityRepository.removeCity(city.id)
            weatherCacheStore.remove(city.id)
            _message.value = "${city.name} kaldırıldı."
        }
    }

    fun moveCity(id: String, delta: Int) {
        viewModelScope.launch { cityRepository.moveCity(id, delta) }
    }

    fun selectCity(id: String) {
        viewModelScope.launch { cityRepository.selectCity(id) }
    }

    fun onSearchQueryChange(query: String) {
        searchRevision.incrementAndGet()
        searchJob?.cancel()
        val local = cityCatalog.search(query)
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
                val source = geocodingDataSourceFactory(currentSettings)
                val results = source.search(trimmed, 8)
                if (_search.value.query != query) return@launch
                val existingIds = cities.value.map { it.id }.toSet()
                val localNames = cityCatalog.search(query, 30)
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
                            externalError = "Yurt dışı şehir araması şu an yanıt vermiyor."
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
                            externalError = "Yurt dışı şehir araması şu an yanıt vermiyor."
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

    companion object {
        const val SUMMARIES_ERROR_MESSAGE = "Şehir özetleri yenilenemedi."
    }
}

class CitiesViewModelFactory(private val container: AppContainer) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = CitiesViewModel(
        cityRepository = container.cityRepository,
        weatherCacheStore = container.weatherCacheStore,
        settingsRepository = container.settingsRepository,
        cityCatalog = container.cityCatalog,
        geocodingDataSourceFactory = container.geocodingDataSourceFactory,
        weatherRepository = container.weatherRepository
    ) as T
}
