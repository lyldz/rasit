package com.lyldz.rasit.ui

import com.lyldz.rasit.data.UpdateInfo
import java.io.File

/** Uygulama içi güncelleyici durumu; indirme ViewModel ömürlü olduğu için sekme/kaydırma değişiminden etkilenmez. */
sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Checking : UpdateUiState
    data object UpToDate : UpdateUiState
    data class Available(val info: UpdateInfo) : UpdateUiState
    data class Downloading(
        val info: UpdateInfo,
        val downloadedBytes: Long,
        val totalBytes: Long
    ) : UpdateUiState

    /** İndirme tamamlandı; kurulum ekranı açılmayı bekliyor (yeniden indirme gerekmez). */
    data class ReadyToInstall(
        val info: UpdateInfo,
        val apkFile: File,
        val autoInstall: Boolean = false
    ) : UpdateUiState

    /** Kurulum ekranı açıldı; kullanıcı kurulumdan dönünce [ReadyToInstall]'a düşer. */
    data class Installing(val info: UpdateInfo, val apkFile: File) : UpdateUiState

    data class Failed(val message: String, val info: UpdateInfo? = null) : UpdateUiState
}
