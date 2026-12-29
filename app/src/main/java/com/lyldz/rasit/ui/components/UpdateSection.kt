package com.lyldz.rasit.ui.components

import android.content.Intent
import android.net.Uri
import android.provider.Settings as AndroidSettings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.lyldz.rasit.data.DownloadResult
import com.lyldz.rasit.data.UpdateInfo
import com.lyldz.rasit.data.Updater
import com.lyldz.rasit.ui.theme.LocalRasitPalette
import com.lyldz.rasit.ui.theme.tnum
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.Locale

private sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Checking : UpdateUiState
    data object UpToDate : UpdateUiState
    data class Available(val info: UpdateInfo) : UpdateUiState
    data class Downloading(val info: UpdateInfo, val downloadedBytes: Long, val totalBytes: Long) : UpdateUiState
    data class Installing(val info: UpdateInfo) : UpdateUiState
    data class Failed(val message: String, val info: UpdateInfo? = null) : UpdateUiState
}

private fun formatMb(bytes: Long): String =
    String.format(Locale.ROOT, "%.1f", bytes / (1024.0 * 1024.0)).replace('.', ',')

internal fun formatUpdateProgress(downloadedBytes: Long, totalBytes: Long): String {
    val downloaded = "${formatMb(downloadedBytes)} MB"
    return if (totalBytes > 0L) {
        val percent = ((downloadedBytes * 100L) / totalBytes).coerceIn(0L, 100L)
        "$downloaded / ${formatMb(totalBytes)} MB · %$percent"
    } else {
        downloaded
    }
}

/** Ayarlar > Güncellemeler: lyldz/rasit GitHub Releases üzerinden denetim, indirme, iptal ve kurulum. */
@Composable
fun UpdateSection(
    currentVersion: String,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val palette = LocalRasitPalette.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf<UpdateUiState>(UpdateUiState.Idle) }
    var downloadJob by remember { mutableStateOf<Job?>(null) }
    var canInstall by remember { mutableStateOf(context.packageManager.canRequestPackageInstalls()) }
    var installPermissionRequested by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose { downloadJob?.cancel() }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        canInstall = context.packageManager.canRequestPackageInstalls()
    }

    fun openInstallPermission() {
        installPermissionRequested = true
        val appDetails = Intent(
            AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val launched = runCatching {
            context.startActivity(
                Intent(
                    AndroidSettings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.isSuccess
        if (!launched) {
            runCatching { context.startActivity(appDetails) }
        }
    }

    fun startDownload(info: UpdateInfo) {
        downloadJob?.cancel()
        state = UpdateUiState.Downloading(info, 0L, info.sizeBytes)
        downloadJob = scope.launch {
            try {
                val result = Updater.download(context, info) { done, total ->
                    if (state is UpdateUiState.Downloading) {
                        state = UpdateUiState.Downloading(info, done, total)
                    }
                }
                state = when (result) {
                    is DownloadResult.Ok -> {
                        val launched = runCatching { Updater.install(context, result.file) }.isSuccess
                        if (launched) {
                            UpdateUiState.Installing(info)
                        } else {
                            UpdateUiState.Failed("Kurulum ekranı açılamadı.", info)
                        }
                    }
                    DownloadResult.HashMismatch ->
                        UpdateUiState.Failed("İndirilen dosyanın SHA-256 özeti uyuşmuyor. Güncelleme iptal edildi.", info)
                    DownloadResult.IncompatibleApk ->
                        UpdateUiState.Failed("İndirilen APK bu uygulamayla uyumlu değil (paket adı, sürüm veya imza farklı).", info)
                    DownloadResult.Failed ->
                        UpdateUiState.Failed("Güncelleme indirilemedi. İnternet bağlantınızı kontrol edip tekrar deneyin.", info)
                }
            } catch (e: CancellationException) {
                state = UpdateUiState.Available(info)
                throw e
            } finally {
                downloadJob = null
            }
        }
    }

    fun checkForUpdates() {
        scope.launch {
            state = UpdateUiState.Checking
            val info = Updater.fetchLatest()
            state = when {
                info == null -> UpdateUiState.Failed(
                    "Güncelleme bilgisi alınamadı. İnternet bağlantınızı kontrol edip tekrar deneyin."
                )
                Updater.isNewer(info.version, currentVersion) -> UpdateUiState.Available(info)
                else -> UpdateUiState.UpToDate
            }
        }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        SectionTitle("Güncellemeler")
        Spacer(Modifier.height(4.dp))
        Text(
            text = "Kurulu sürüm: $currentVersion",
            style = MaterialTheme.typography.bodyMedium.tnum(),
            color = palette.muted
        )
        Spacer(Modifier.height(10.dp))

        when (val current = state) {
            UpdateUiState.Idle -> Unit
            UpdateUiState.Checking -> Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    color = palette.accent,
                    strokeWidth = 2.dp
                )
                Text(
                    text = "Güncellemeler denetleniyor...",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.muted
                )
            }
            UpdateUiState.UpToDate -> Text(
                text = "Uygulama güncel.",
                style = MaterialTheme.typography.bodyMedium,
                color = palette.accent
            )
            is UpdateUiState.Available -> {
                Text(
                    text = "Yeni sürüm: ${current.info.version}${if (current.info.isPrerelease) " (ön sürüm)" else ""}",
                    style = MaterialTheme.typography.titleMedium.tnum(),
                    color = palette.text
                )
                if (current.info.notes.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = current.info.notes,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.muted
                    )
                }
                if (current.info.sizeBytes > 0L) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Boyut: ${formatMb(current.info.sizeBytes)} MB",
                        style = MaterialTheme.typography.labelMedium.tnum(),
                        color = palette.muted
                    )
                }
                if (installPermissionRequested && !canInstall) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Kurulum izni gerekli: açılan ekranda bu kaynak için uygulama yükleme iznini açıp geri dönün.",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.warn
                    )
                }
                Spacer(Modifier.height(8.dp))
                if (canInstall) {
                    PrimaryButton(
                        text = "Güncellemeyi indir ve kur",
                        onClick = { startDownload(current.info) },
                        modifier = Modifier.fillMaxWidth()
                    )
                } else {
                    PrimaryButton(
                        text = "Kurulum iznini ver",
                        onClick = { openInstallPermission() },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Spacer(Modifier.height(8.dp))
            }
            is UpdateUiState.Downloading -> {
                Text(
                    text = "Güncelleme indiriliyor",
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.text
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = formatUpdateProgress(current.downloadedBytes, current.totalBytes),
                    style = MaterialTheme.typography.bodyMedium.tnum(),
                    color = palette.muted
                )
                Spacer(Modifier.height(8.dp))
                if (current.totalBytes > 0L) {
                    LinearProgressIndicator(
                        progress = { (current.downloadedBytes.toFloat() / current.totalBytes.toFloat()).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(4.dp),
                        color = palette.accent,
                        trackColor = palette.border
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth().height(4.dp),
                        color = palette.accent,
                        trackColor = palette.border
                    )
                }
                Spacer(Modifier.height(10.dp))
                SecondaryButton(
                    text = "İndirmeyi iptal et",
                    onClick = { downloadJob?.cancel() },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
            }
            is UpdateUiState.Installing -> {
                Text(
                    text = "${current.info.version} sürümü indirildi. Kurulum ekranı açıldı; talimatları izleyerek güncellemeyi tamamlayın.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.accent
                )
                Spacer(Modifier.height(8.dp))
            }
            is UpdateUiState.Failed -> {
                Text(
                    text = current.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.warn
                )
                if (current.info != null) {
                    Spacer(Modifier.height(8.dp))
                    if (canInstall) {
                        PrimaryButton(
                            text = "Tekrar dene",
                            onClick = { startDownload(current.info) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        PrimaryButton(
                            text = "Kurulum iznini ver",
                            onClick = { openInstallPermission() },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        }

        SecondaryButton(
            text = "Güncellemeleri denetle",
            onClick = { checkForUpdates() },
            enabled = state !is UpdateUiState.Checking &&
                state !is UpdateUiState.Downloading &&
                state !is UpdateUiState.Installing,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Denetim yalnızca lyldz/rasit GitHub Releases üzerinden yapılır; cihaz bilgisi gönderilmez. İndirilen APK'lar SHA-256 (varsa), paket adı, sürüm ve imza doğrulamasından geçer.",
            style = MaterialTheme.typography.bodySmall,
            color = palette.muted
        )
    }
}
