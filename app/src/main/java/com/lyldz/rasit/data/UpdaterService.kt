package com.lyldz.rasit.data

import android.content.Context

/**
 * Güncelleme denetimi/indirme sınırı; testlerde ağ olmadan sahte uygulama verilebilir.
 * APK kurulum intenti Android katmanını gerektirdiği için Activity/UI katmanında başlatılır.
 */
interface UpdaterService {
    suspend fun fetchLatest(): UpdateInfo?

    suspend fun download(
        info: UpdateInfo,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): DownloadResult
}

class AndroidUpdaterService(private val context: Context) : UpdaterService {
    override suspend fun fetchLatest(): UpdateInfo? = Updater.fetchLatest()

    override suspend fun download(
        info: UpdateInfo,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): DownloadResult = Updater.download(context, info, onProgress)
}
