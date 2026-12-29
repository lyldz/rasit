package com.lyldz.rasit.ui

import com.lyldz.rasit.data.UpdateInfo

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
    data class Installing(val info: UpdateInfo) : UpdateUiState
    data class Failed(val message: String, val info: UpdateInfo? = null) : UpdateUiState
}
