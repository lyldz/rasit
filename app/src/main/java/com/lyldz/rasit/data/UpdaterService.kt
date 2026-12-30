package com.lyldz.rasit.data

import android.content.Context
import java.io.File

/** Uygulama içi güncelleyici sınırı; testlerde ağ/kurulum olmadan sahte uygulama verilebilir. */
interface UpdaterService {
    suspend fun fetchLatest(): UpdateInfo?

    suspend fun download(
        info: UpdateInfo,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): DownloadResult

    fun install(apkFile: File)
}

class AndroidUpdaterService(private val context: Context) : UpdaterService {
    override suspend fun fetchLatest(): UpdateInfo? = Updater.fetchLatest()

    override suspend fun download(
        info: UpdateInfo,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): DownloadResult = Updater.download(context, info, onProgress)

    override fun install(apkFile: File) {
        Updater.install(context, apkFile)
    }
}
