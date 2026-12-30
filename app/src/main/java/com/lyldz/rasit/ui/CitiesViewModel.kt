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
import com.lyldz.rasit.data.model.GeocodingDataSource
import com.lyldz.rasit.data.model.SavedCity
import com.lyldz.rasit.data.model.Settings
import com.lyldz.rasit.data.model.WeatherException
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
    private val geocodingDataSourceFactory: (Settings) -> GeocodingDataSource
) : ViewModel() {

    val cities: StateFlow<List<SavedCity>> = cityRepository.cities
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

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

    private var searchJob: Job? = null
    private val searchRevision = AtomicInteger(0)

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
}

class CitiesViewModelFactory(private val container: AppContainer) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = CitiesViewModel(
        cityRepository = container.cityRepository,
        weatherCacheStore = container.weatherCacheStore,
        settingsRepository = container.settingsRepository,
        cityCatalog = container.cityCatalog,
        geocodingDataSourceFactory = container.geocodingDataSourceFactory
    ) as T
}
