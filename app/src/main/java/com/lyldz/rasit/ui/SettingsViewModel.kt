package com.lyldz.rasit.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.lyldz.rasit.BuildConfig
import com.lyldz.rasit.data.DownloadResult
import com.lyldz.rasit.data.UpdateInfo
import com.lyldz.rasit.data.Updater
import com.lyldz.rasit.data.UpdaterService
import com.lyldz.rasit.data.local.SettingsRepository
import com.lyldz.rasit.data.model.Settings
import com.lyldz.rasit.di.AppContainer
import com.lyldz.rasit.di.AppForegroundState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/**
 * UI katmanının (Activity) APK kurulum intentini başlatması için tek seferlik istek.
 * Android `startActivity`/FileProvider çağrısı ViewModel'de değil, [InstallRequest.id]
 * ile eşleştirilen Activity/UI katmanında yapılır.
 */
data class InstallRequest(
    val id: Long,
    val info: UpdateInfo,
    val apkFile: File
)

/** Ayarlar ve uygulama içi güncelleme akışı (denetle/indir/kurulum/resume/iptal). */
class SettingsViewModel(
    private val settingsRepository: SettingsRepository,
    private val updaterService: UpdaterService,
    private val foregroundState: AppForegroundState
) : ViewModel() {

    val settings: StateFlow<Settings> = settingsRepository.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, Settings())

    private val _updateState = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val updateState: StateFlow<UpdateUiState> = _updateState.asStateFlow()

    private val _updateResumeTick = MutableStateFlow(0)
    val updateResumeTick: StateFlow<Int> = _updateResumeTick.asStateFlow()

    private val _installRequest = MutableStateFlow<InstallRequest?>(null)
    val installRequest: StateFlow<InstallRequest?> = _installRequest.asStateFlow()

    private var updateJob: Job? = null
    private val updateAttempt = AtomicInteger(0)
    private var nextInstallRequestId = 0L

    fun updateSettings(transform: (Settings) -> Settings) {
        viewModelScope.launch {
            settingsRepository.update(transform)
        }
    }

    private fun isAppInForeground(): Boolean = foregroundState.isForeground.value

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
            val info = updaterService.fetchLatest()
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
     * İndirme bittiğinde uygulama ön plandaysa kurulum isteği yayınlanır; arka plandaysa
     * Android arka plan başlatma kısıtına takılmamak için [UpdateUiState.ReadyToInstall]
     * durumunda bekletilir ve ilk `ON_RESUME` olayında kurulum isteği yayınlanır.
     */
    fun startUpdateDownload(info: UpdateInfo) {
        if (_updateState.value is UpdateUiState.Downloading) return
        updateJob?.cancel()
        _installRequest.value = null
        val attempt = updateAttempt.incrementAndGet()
        _updateState.value = UpdateUiState.Downloading(info, 0L, info.sizeBytes)
        updateJob = viewModelScope.launch {
            try {
                val result = updaterService.download(info) { done, total ->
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

    /**
     * APK kurulum intentini Activity/UI katmanının başlatması için istek yayınlar.
     * Dosya yoksa intent isteği oluşturulmadan güvenli hata durumuna geçilir.
     */
    private fun launchInstall(info: UpdateInfo, apkFile: File) {
        if (!apkFile.exists()) {
            _updateState.value = UpdateUiState.Failed(
                "İndirilen güncelleme dosyası bulunamadı. Lütfen güncellemeyi yeniden indirin.",
                info
            )
            return
        }
        _installRequest.value = InstallRequest(++nextInstallRequestId, info, apkFile)
        _updateState.value = UpdateUiState.Installing(info, apkFile)
    }

    /** Activity/UI katmanı kurulum intentini başarıyla başlattığında çağırır. */
    fun onInstallLaunched(requestId: Long) {
        if (_installRequest.value?.id == requestId) {
            _installRequest.value = null
        }
    }

    /** Activity/UI katmanı kurulum intentini başlatamadığında çağırır. */
    fun onInstallLaunchFailed(requestId: Long) {
        val request = _installRequest.value
        if (request?.id != requestId) return
        _installRequest.value = null
        _updateState.value = UpdateUiState.Failed("Kurulum ekranı açılamadı.", request.info)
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
     * Her `ON_RESUME` olayında çağrılır (MainActivity):
     * - Kurulum ekranından dönüşte [UpdateUiState.Installing] -> [UpdateUiState.ReadyToInstall]
     *   (yeniden indirme gerekmeden tekrar kurulabilir, denetleme açık kalır).
     * - Arka planda tamamlanan indirme için ilk ön plan dönüşünde kurulum isteği yayınlanır.
     */
    fun onUpdateResume() {
        _updateResumeTick.update { it + 1 }
        when (val current = _updateState.value) {
            is UpdateUiState.Installing -> {
                _installRequest.value = null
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
}

class SettingsViewModelFactory(private val container: AppContainer) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = SettingsViewModel(
        settingsRepository = container.settingsRepository,
        updaterService = container.updaterService,
        foregroundState = container.foregroundState
    ) as T
}
