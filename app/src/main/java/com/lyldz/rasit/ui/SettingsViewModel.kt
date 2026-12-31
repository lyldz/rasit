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
import com.lyldz.rasit.data.weather.DefaultServerProbe
import com.lyldz.rasit.data.weather.ServerProbe
import com.lyldz.rasit.data.weather.ServerProbeMessages
import com.lyldz.rasit.data.weather.ServerProbeResult
import com.lyldz.rasit.di.AppContainer
import com.lyldz.rasit.di.AppForegroundState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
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

/**
 * "Bağlantıyı test et" akışının arayüz durumu.
 *
 * [Success] yalnız sunucu erişilebilir olduğunda (2xx) oluşur; [latencyMs] ölçülen
 * gidiş-dönüş süresidir. [Failure] kullanıcıya gösterilecek net Türkçe mesajı taşır
 * (geçersiz adres doğrulaması dahil).
 */
sealed interface ServerTestUiState {
    data object Idle : ServerTestUiState
    data object Testing : ServerTestUiState
    data class Success(val latencyMs: Long?) : ServerTestUiState
    data class Failure(val message: String) : ServerTestUiState
}

/** Ayarlar ve uygulama içi güncelleme akışı (denetle/indir/kurulum/resume/iptal). */
class SettingsViewModel(
    private val settingsRepository: SettingsRepository,
    private val updaterService: UpdaterService,
    private val foregroundState: AppForegroundState,
    private val serverProbe: ServerProbe = DefaultServerProbe()
) : ViewModel() {

    val settings: StateFlow<Settings> = settingsRepository.settings
        .stateIn(viewModelScope, SharingStarted.Eagerly, Settings())

    /**
     * Depodan ilk gerçek ayar okundu mu? [settings] `SharingStarted.Eagerly` ile başlangıçta
     * varsayılan `Settings()` yayınladığı için onboarding gibi "ilk açılış" kararları bu
     * bayrak `true` olmadan değerlendirilmemelidir (aksi halde her açılışta bir an
     * onboarding görünebilir).
     */
    private val _settingsLoaded = MutableStateFlow(false)
    val settingsLoaded: StateFlow<Boolean> = _settingsLoaded.asStateFlow()

    init {
        viewModelScope.launch {
            try {
                settingsRepository.settings.first()
                _settingsLoaded.value = true
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Depo okunamazsa kullanıcıyı sonsuz beklemede bırakma; varsayılanlarla devam et.
                _settingsLoaded.value = true
            }
        }
    }

    private val _updateState = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val updateState: StateFlow<UpdateUiState> = _updateState.asStateFlow()

    private val _updateResumeTick = MutableStateFlow(0)
    val updateResumeTick: StateFlow<Int> = _updateResumeTick.asStateFlow()

    private val _installRequest = MutableStateFlow<InstallRequest?>(null)
    val installRequest: StateFlow<InstallRequest?> = _installRequest.asStateFlow()

    private var updateJob: Job? = null
    private val updateAttempt = AtomicInteger(0)
    private var nextInstallRequestId = 0L

    private val _serverTestState = MutableStateFlow<ServerTestUiState>(ServerTestUiState.Idle)
    val serverTestState: StateFlow<ServerTestUiState> = _serverTestState.asStateFlow()
    private var serverTestJob: Job? = null
    private val serverTestAttempt = AtomicInteger(0)

    fun updateSettings(transform: (Settings) -> Settings) {
        viewModelScope.launch {
            settingsRepository.update(transform)
        }
    }

    /**
     * Kayıtlı ya da girilen kendi sunucu adresine `OPTIONS /v1/forecast` probu atar.
     *
     * - [url] boş/`null` ise kayıtlı `customServerUrl` kullanılır.
     * - Adres geçersizse prob atılmaz; doğrulama mesajı [ServerTestUiState.Failure] olur.
     * - Aynı anda tek test çalışır: [ServerTestUiState.Testing] sırasında yeni çağrı yok sayılır.
     * - ViewModel temizlenince (veya [resetServerTest] çağrılınca) uçuşan test iptal edilir;
     *   geç dönen eski sonuç yeni durumu ezmez.
     */
    fun testServer(url: String?) {
        val entered = url?.trim().orEmpty()
        val raw = entered.ifEmpty { settings.value.customServerUrl.trim() }
        val validationError = Settings.validateHttpsUrl(raw, ServerProbeMessages.BLANK_URL)
        if (validationError != null) {
            serverTestAttempt.incrementAndGet()
            serverTestJob?.cancel()
            serverTestJob = null
            _serverTestState.value = ServerTestUiState.Failure(validationError)
            return
        }
        if (_serverTestState.value is ServerTestUiState.Testing) return
        serverTestJob?.cancel()
        val attempt = serverTestAttempt.incrementAndGet()
        val baseUrl = Settings.normalizeCustomServerUrl(raw)
        _serverTestState.value = ServerTestUiState.Testing
        serverTestJob = viewModelScope.launch {
            val result = try {
                serverProbe.probe(baseUrl)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                ServerProbeResult(ok = false, latencyMs = null, message = ServerProbeMessages.GENERIC)
            }
            if (serverTestAttempt.get() != attempt) return@launch
            serverTestJob = null
            _serverTestState.value = if (result.ok) {
                ServerTestUiState.Success(result.latencyMs)
            } else {
                ServerTestUiState.Failure(result.message)
            }
        }
    }

    /** Uçuşan bağlantı testini iptal eder ve sonucu temizler (ör. adres alanı değişince). */
    fun resetServerTest() {
        serverTestAttempt.incrementAndGet()
        serverTestJob?.cancel()
        serverTestJob = null
        _serverTestState.value = ServerTestUiState.Idle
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
                        "Güncelleme bilgisi alınamadı. İnterneti kontrol edip tekrar deneyin."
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
                        UpdateUiState.Failed(
                            "İndirilen dosya bütünlük kontrolünden geçmedi; güvenlik için iptal edildi.",
                            info
                        )
                    DownloadResult.NetworkError ->
                        UpdateUiState.Failed("Ağ hatası: güncelleme indirilemedi. İnterneti kontrol edip tekrar deneyin.", info)
                    DownloadResult.IncompatibleApk ->
                        UpdateUiState.Failed(
                            "İndirilen APK bu uygulamayla uyumlu değil (paket adı, sürüm veya imza farklı). " +
                                "v0.1.0/v0.1.1 debug imzalı sürümden geçerken uygulamayı bir kez kaldırıp " +
                                "https://github.com/lyldz/rasit/releases adresindeki yeni sürümü kurun.",
                            info
                        )
                    DownloadResult.Failed ->
                        UpdateUiState.Failed("Güncelleme indirilemedi. Tekrar deneyin.", info)
                    is DownloadResult.Ok ->
                        UpdateUiState.Failed("Güncelleme indirilemedi. Tekrar deneyin.", info)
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
                "İndirilen güncelleme dosyası bulunamadı. Güncellemeyi yeniden indirin.",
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
        foregroundState = container.foregroundState,
        serverProbe = container.serverProbe
    ) as T
}
