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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.lyldz.rasit.data.UpdateInfo
import com.lyldz.rasit.ui.UpdateUiState
import com.lyldz.rasit.ui.theme.LocalRasitPalette
import com.lyldz.rasit.ui.theme.tnum
import java.util.Locale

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

/**
 * Ayarlar > Güncellemeler: lyldz/rasit GitHub Releases üzerinden denetim, indirme, iptal ve kurulum.
 * İndirme durumu ve Job'ı RasitViewModel'de tutulur; bu bileşen yalnızca görüntüler.
 */
@Composable
fun UpdateSection(
    currentVersion: String,
    state: UpdateUiState,
    resumeTick: Int,
    onCheck: () -> Unit,
    onDownload: (UpdateInfo) -> Unit,
    onCancelDownload: () -> Unit,
    onInstallReady: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val palette = LocalRasitPalette.current
    // ON_RESUME her zaman compose olan RasitApp'te ViewModel'e iletilir; tick değişimi burada
    // kurulum izni durumunun da tazelenmesini sağlar (UpdateSection kaydırma ile disposed olsa bile).
    val canInstall = remember(resumeTick) { context.packageManager.canRequestPackageInstalls() }
    var installPermissionRequested by remember { mutableStateOf(false) }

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
                        onClick = { onDownload(current.info) },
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
                    onClick = onCancelDownload,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
            }
            is UpdateUiState.ReadyToInstall -> {
                Text(
                    text = "Yeni sürüm: ${current.info.version} indirildi",
                    style = MaterialTheme.typography.titleMedium.tnum(),
                    color = palette.text
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Kuruluma hazır. Yeniden indirmeniz gerekmez; kurulumdan vazgeçip dönseniz bile buradan tekrar açabilirsiniz.",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.muted
                )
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
                        text = "Güncellemeyi kur",
                        onClick = onInstallReady,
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
            is UpdateUiState.Installing -> {
                Text(
                    text = "${current.info.version} sürümü kuruluyor. Kurulum ekranı açıldı; talimatları izleyerek güncellemeyi tamamlayın.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.accent
                )
                Spacer(Modifier.height(8.dp))
                SecondaryButton(
                    text = "Kurulum ekranını yeniden aç",
                    onClick = onInstallReady,
                    modifier = Modifier.fillMaxWidth()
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
                            onClick = { onDownload(current.info) },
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
            onClick = onCheck,
            enabled = state !is UpdateUiState.Checking &&
                state !is UpdateUiState.Downloading &&
                state !is UpdateUiState.ReadyToInstall &&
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
