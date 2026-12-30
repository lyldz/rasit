package com.lyldz.rasit.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.lyldz.rasit.data.local.CityRepository
import com.lyldz.rasit.data.model.RadarFrame
import com.lyldz.rasit.data.model.RadarTileSource
import com.lyldz.rasit.data.model.SavedCity
import com.lyldz.rasit.data.model.WeatherError
import com.lyldz.rasit.data.model.WeatherException
import com.lyldz.rasit.di.AppContainer
import com.lyldz.rasit.radar.RadarError
import com.lyldz.rasit.radar.RadarException
import com.lyldz.rasit.radar.RadarPlaybackPolicy
import com.lyldz.rasit.radar.toWeatherError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class RadarState(
    val frames: List<RadarFrame> = emptyList(),
    val selectedIndex: Int = 0,
    val isPlaying: Boolean = false,
    val isLoading: Boolean = false,
    val error: WeatherError? = null,
    val loadedOnce: Boolean = false,
    val radarError: RadarError? = null
) {
    /** Uzun `Retry-After` beklemesinin bitiş zamanı; PR-2 UI geri sayımı için hazırdır. */
    val cooldownUntilEpochMs: Long?
        get() = (radarError as? RadarError.RateLimited)?.cooldownUntilEpochMs

    /** UI'ın güvenli indeksle eriştiği seçili kare. */
    val selectedFrame: RadarFrame?
        get() = RadarPlaybackPolicy.selectedFrame(frames, selectedIndex)
}

/** Radar ekranı: yağış katmanı kareleri, seçili kare, yükleme ve oynatma kontrolü. */
class RadarViewModel(
    val tileSource: RadarTileSource,
    cityRepository: CityRepository
) : ViewModel() {

    /** Haritanın odaklanacağı aktif şehir; CityRepository'nin tek kaynağından gözlemlenir. */
    val city: StateFlow<SavedCity?> = combine(
        cityRepository.cities,
        cityRepository.selectedCityId
    ) { list, id ->
        list.firstOrNull { it.id == id } ?: list.firstOrNull()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _radar = MutableStateFlow(RadarState())
    val radar: StateFlow<RadarState> = _radar.asStateFlow()

    private var radarJob: Job? = null

    fun loadRadar(force: Boolean = false) {
        if (!force && (_radar.value.loadedOnce || _radar.value.isLoading)) return
        radarJob?.cancel()
        _radar.update { it.copy(isLoading = true, error = null, radarError = null) }
        radarJob = viewModelScope.launch {
            try {
                val frames = tileSource.fetchFrames()
                if (frames.isEmpty()) {
                    applyRadarFailure(RadarError.Parse)
                    return@launch
                }
                // Seçili kare indeksine değil kare zamanına (`timeSeconds`) göre korunur.
                val previousTime = RadarPlaybackPolicy
                    .selectedFrame(_radar.value.frames, _radar.value.selectedIndex)
                    ?.timeSeconds
                val index = RadarPlaybackPolicy.indexAfterRefresh(frames, previousTime)
                _radar.value = RadarState(
                    frames = frames,
                    selectedIndex = index,
                    isPlaying = false,
                    isLoading = false,
                    error = null,
                    loadedOnce = true,
                    radarError = null
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: RadarException) {
                applyRadarFailure(e.error)
            } catch (e: WeatherException) {
                applyRadarFailure(RadarError.fromWeatherError(e.error))
            } catch (_: Exception) {
                applyRadarFailure(RadarError.Network)
            }
        }
    }

    /**
     * Yenileme hatasında mevcut `frames`/`selectedIndex` korunur; böylece son geçerli
     * zaman çizelgesi silinmez ve hata "yağış yok" (Empty) durumuna düşmez.
     */
    private fun applyRadarFailure(error: RadarError) {
        _radar.update {
            it.copy(
                isLoading = false,
                error = error.toWeatherError(),
                loadedOnce = true,
                radarError = error
            )
        }
    }

    /** Kullanıcı kare seçer/slider'ı sürükler; oynatma her zaman otomatik durur. */
    fun selectRadarFrame(index: Int) {
        _radar.update { state ->
            if (state.frames.isEmpty()) state
            else state.copy(
                selectedIndex = RadarPlaybackPolicy.clampIndex(index, state.frames.size),
                isPlaying = false
            )
        }
    }

    fun toggleRadarPlayback() {
        _radar.update { state ->
            if (!RadarPlaybackPolicy.canPlay(state.frames.size)) state
            else state.copy(isPlaying = !state.isPlaying)
        }
    }

    fun advanceRadarFrame() {
        _radar.update { state ->
            if (!state.isPlaying || state.frames.isEmpty()) state
            else state.copy(
                selectedIndex = RadarPlaybackPolicy.nextIndex(state.selectedIndex, state.frames.size)
            )
        }
    }

    fun pauseRadar() {
        _radar.update { it.copy(isPlaying = false) }
    }
}

class RadarViewModelFactory(private val container: AppContainer) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = RadarViewModel(
        tileSource = container.radarTileSource,
        cityRepository = container.cityRepository
    ) as T
}
