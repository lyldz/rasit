package com.lyldz.rasit.ui.screens

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.rememberSliderState
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.lyldz.rasit.BuildConfig
import com.lyldz.rasit.alerts.LiveWeatherNotification
import com.lyldz.rasit.data.UpdateInfo
import com.lyldz.rasit.data.model.ForecastModel
import com.lyldz.rasit.data.model.ServerDefaults
import com.lyldz.rasit.data.model.ServerPreset
import com.lyldz.rasit.data.model.Settings
import com.lyldz.rasit.data.model.TempUnit
import com.lyldz.rasit.data.model.ThemeMode
import com.lyldz.rasit.data.model.WindUnit
import com.lyldz.rasit.data.weather.ServerProbeMessages
import com.lyldz.rasit.ui.components.Hairline
import com.lyldz.rasit.ui.components.LineIcon
import com.lyldz.rasit.ui.components.LineIconKind
import com.lyldz.rasit.ui.components.PrimaryButton
import com.lyldz.rasit.ui.components.SecondaryButton
import com.lyldz.rasit.ui.components.SectionTitle
import com.lyldz.rasit.ui.components.UpdateSection
import com.lyldz.rasit.ui.ServerTestUiState
import com.lyldz.rasit.ui.UpdateUiState
import com.lyldz.rasit.ui.theme.LocalReducedMotion
import com.lyldz.rasit.ui.theme.LocalRasitPalette
import com.lyldz.rasit.ui.theme.tnum
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    settings: Settings,
    onUpdate: ((Settings) -> Settings) -> Unit,
    onLiveRefresh: () -> Unit = {},
    updateState: UpdateUiState = UpdateUiState.Idle,
    updateResumeTick: Int = 0,
    onCheckUpdates: () -> Unit = {},
    onDownloadUpdate: (UpdateInfo) -> Unit = {},
    onCancelUpdateDownload: () -> Unit = {},
    onInstallReady: () -> Unit = {},
    serverTestState: ServerTestUiState = ServerTestUiState.Idle,
    onTestServer: (String?) -> Unit = {},
    onResetServerTest: () -> Unit = {},
    onReopenOnboarding: () -> Unit = {},
    /**
     * Yalnız önizleme/golden testleri için başlangıç durumu. `null` ise kayıtlı geçerli
     * adres yokken gelişmiş sunucu düzenlemesi otomatik açılır, varsa kapalı başlar.
     */
    initialServerEditorExpanded: Boolean? = null
) {
    val palette = LocalRasitPalette.current
    val context = LocalContext.current

    var notificationsGranted by remember { mutableStateOf(hasPostNotificationsPermission(context)) }
    var systemNotificationsEnabled by remember {
        mutableStateOf(NotificationManagerCompat.from(context).areNotificationsEnabled())
    }
    var livePromotable by remember { mutableStateOf(LiveWeatherNotification.canPostPromoted(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        val oldGranted = notificationsGranted
        val oldSystemEnabled = systemNotificationsEnabled
        val oldPromotable = livePromotable
        val newGranted = hasPostNotificationsPermission(context)
        val newSystemEnabled = NotificationManagerCompat.from(context).areNotificationsEnabled()
        val newPromotable = LiveWeatherNotification.canPostPromoted(context)
        notificationsGranted = newGranted
        systemNotificationsEnabled = newSystemEnabled
        livePromotable = newPromotable
        val wasReady = oldGranted && oldSystemEnabled
        val isReady = newGranted && newSystemEnabled
        if (settings.liveNotificationEnabled &&
            isReady && (!wasReady || (newPromotable && !oldPromotable))
        ) {
            onLiveRefresh()
        }
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        notificationsGranted = granted || hasPostNotificationsPermission(context)
        systemNotificationsEnabled = NotificationManagerCompat.from(context).areNotificationsEnabled()
        if (notificationsGranted && systemNotificationsEnabled) onLiveRefresh()
    }

    var serverUrlInput by remember { mutableStateOf(settings.customServerUrl) }
    var serverError by remember { mutableStateOf<String?>(null) }
    val savedCustomServerUrl = Settings.normalizeCustomServerUrl(settings.customServerUrl)
    val hasSavedCustomServerUrl = savedCustomServerUrl.isNotEmpty() &&
        Settings.validateHttpsUrl(savedCustomServerUrl, "Sunucu adresi girin.") == null
    var serverEditorExpanded by remember {
        mutableStateOf(
            initialServerEditorExpanded ?:
                (settings.serverPreset == ServerPreset.CUSTOM && !hasSavedCustomServerUrl)
        )
    }
    LaunchedEffect(settings.customServerUrl) {
        if (settings.customServerUrl != serverUrlInput.trim()) {
            serverUrlInput = settings.customServerUrl
        }
    }
    LaunchedEffect(settings.serverPreset, hasSavedCustomServerUrl) {
        when {
            settings.serverPreset != ServerPreset.CUSTOM -> serverEditorExpanded = false
            !hasSavedCustomServerUrl -> serverEditorExpanded = true
        }
    }
    // Adres alanı (veya sunucu ön ayarı) değişince eski bağlantı testi sonucu geçersizdir.
    val reducedMotion = LocalReducedMotion.current
    LaunchedEffect(serverUrlInput, settings.serverPreset) {
        if (serverTestState !is ServerTestUiState.Idle) onResetServerTest()
    }
    var geocodingInput by remember { mutableStateOf(settings.customGeocodingUrl) }
    var geocodingError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(settings.customGeocodingUrl) {
        if (settings.customGeocodingUrl != geocodingInput.trim()) {
            geocodingInput = settings.customGeocodingUrl
        }
    }

    var rainThreshold by remember { mutableFloatStateOf(settings.rainThresholdPercent.toFloat()) }
    val rainSliderState = rememberSliderState(
        rainThreshold,
        15,
        10f..90f
    )
    LaunchedEffect(settings.rainThresholdPercent) {
        rainThreshold = settings.rainThresholdPercent.toFloat()
        if (rainSliderState.value != rainThreshold) rainSliderState.value = rainThreshold
    }

    Box(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
        LazyColumn(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxSize()
                .widthIn(max = 720.dp),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            item(key = "title") {
                Text(
                    text = "Ayarlar",
                    style = MaterialTheme.typography.titleLarge,
                    color = palette.text
                )
            }

            item(key = "theme") {
                Column {
                    SectionTitle("Görünüm")
                    Spacer(Modifier.height(4.dp))
                    ThemeMode.values().forEach { mode ->
                        val detail = when (mode) {
                            ThemeMode.SYSTEM -> "Telefonunuzun temasına uyar"
                            ThemeMode.LIGHT -> "Arduaz & Taş, açık"
                            ThemeMode.DARK -> "Saf siyah, OLED için"
                        }
                        ChoiceRow(
                            title = mode.label,
                            subtitle = detail,
                            selected = settings.theme == mode,
                            onClick = { onUpdate { it.copy(theme = mode) } }
                        )
                    }
                }
            }

            item(key = "units") {
                Column {
                    SectionTitle("Birimler")
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Sıcaklık",
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.muted
                    )
                    TempUnit.values().forEach { unit ->
                        ChoiceRow(
                            title = unit.symbol,
                            subtitle = if (unit == TempUnit.CELSIUS) "Santigrat" else "Fahrenhayt",
                            selected = settings.tempUnit == unit,
                            onClick = { onUpdate { it.copy(tempUnit = unit) } }
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Rüzgâr hızı",
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.muted
                    )
                    WindUnit.values().forEach { unit ->
                        ChoiceRow(
                            title = unit.label,
                            subtitle = if (unit == WindUnit.KMH) "Kilometre / saat" else "Metre / saniye",
                            selected = settings.windUnit == unit,
                            onClick = { onUpdate { it.copy(windUnit = unit) } }
                        )
                    }
                }
            }

            item(key = "model") {
                Column {
                    SectionTitle("Tahmin modeli")
                    Spacer(Modifier.height(4.dp))
                    ForecastModel.values().forEach { model ->
                        ChoiceRow(
                            title = model.label,
                            subtitle = model.detail,
                            selected = settings.model == model,
                            onClick = { onUpdate { it.copy(model = model) } }
                        )
                    }
                }
            }

            item(key = "server") {
                Column {
                    SectionTitle("Veri sunucusu")
                    Spacer(Modifier.height(4.dp))
                    ServerPreset.values().forEach { preset ->
                        val detail = when (preset) {
                            ServerPreset.OPEN_METEO -> "Varsayılan · ek ayar gerekmez"
                            ServerPreset.CUSTOM ->
                                "Kendi Open-Meteo uyumlu HTTPS sunucunuz (ör. Tailscale üzerinden)"
                        }
                        ChoiceRow(
                            title = preset.label,
                            subtitle = detail,
                            selected = settings.serverPreset == preset,
                            onClick = {
                                serverError = null
                                serverEditorExpanded =
                                    preset == ServerPreset.CUSTOM && !hasSavedCustomServerUrl
                                onUpdate { it.copy(serverPreset = preset) }
                            }
                        )
                    }
                    if (settings.serverPreset == ServerPreset.OPEN_METEO) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Varsayılan sunucu: api.open-meteo.com — ek kurulum gerektirmez.",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.muted
                        )
                    }
                    if (settings.serverPreset == ServerPreset.CUSTOM) {
                        Spacer(Modifier.height(8.dp))
                        if (hasSavedCustomServerUrl) {
                            Row(
                                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Kayıtlı adres: $savedCustomServerUrl",
                                    modifier = Modifier.weight(1f),
                                    style = MaterialTheme.typography.bodyMedium.tnum(),
                                    color = palette.text,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.width(8.dp))
                                TextButton(
                                    onClick = { serverEditorExpanded = true },
                                    modifier = Modifier.heightIn(min = 48.dp),
                                    contentPadding = PaddingValues(horizontal = 8.dp)
                                ) {
                                    Text(
                                        text = "Düzenle",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = palette.accent
                                    )
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                        }
                        ServerAdvancedToggle(
                            expanded = serverEditorExpanded,
                            onToggle = { serverEditorExpanded = !serverEditorExpanded }
                        )
                        AnimatedVisibility(
                            visible = serverEditorExpanded,
                            enter = if (reducedMotion) {
                                EnterTransition.None
                            } else {
                                expandVertically(animationSpec = tween(250)) +
                                    fadeIn(animationSpec = tween(200))
                            },
                            exit = if (reducedMotion) {
                                ExitTransition.None
                            } else {
                                shrinkVertically(animationSpec = tween(200)) +
                                    fadeOut(animationSpec = tween(150))
                            }
                        ) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Spacer(Modifier.height(8.dp))
                                OutlinedTextField(
                                    value = serverUrlInput,
                                    onValueChange = {
                                        serverUrlInput = it
                                        serverError = null
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    label = { Text("Sunucu adresi") },
                                    placeholder = { Text(ServerDefaults.CUSTOM_SERVER_PLACEHOLDER) },
                                    singleLine = true,
                                    isError = serverError != null,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = settingsFieldColors()
                                )
                                if (serverError != null) {
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = serverError ?: "",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.warn
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
                                PrimaryButton(
                                    text = "Sunucuyu kaydet",
                                    onClick = {
                                        val error = Settings.validateHttpsUrl(
                                            serverUrlInput,
                                            "Sunucu adresi girin."
                                        )
                                        if (error != null) {
                                            serverError = error
                                        } else {
                                            serverError = null
                                            val normalized =
                                                Settings.normalizeCustomServerUrl(serverUrlInput)
                                            serverUrlInput = normalized
                                            serverEditorExpanded = false
                                            onUpdate {
                                                it.copy(
                                                    serverPreset = ServerPreset.CUSTOM,
                                                    customServerUrl = normalized
                                                )
                                            }
                                        }
                                    }
                                )
                                Spacer(Modifier.height(8.dp))
                                SecondaryButton(
                                    text = "Bağlantıyı test et",
                                    onClick = { onTestServer(serverUrlInput) },
                                    enabled = serverTestState !is ServerTestUiState.Testing,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Spacer(Modifier.height(8.dp))
                                ServerTestResultRow(serverTestState, reducedMotion)
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = "Bağlantı testi sunucuya küçük bir istek gönderir; veri indirmez.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.muted
                                )
                                val activeError = settings.customServerValidationError()
                                if (activeError == null && settings.forecastBaseUrl().isNotBlank()) {
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        text = "Etkin adres: ${settings.forecastBaseUrl()}",
                                        style = MaterialTheme.typography.labelSmall.tnum(),
                                        color = palette.muted
                                    )
                                } else if (settings.serverPreset == ServerPreset.CUSTOM) {
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        text = "Etkin adres yok — geçerli bir sunucu adresi kaydedin.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.muted
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item(key = "search") {
                Column {
                    SectionTitle("Şehir arama")
                    Spacer(Modifier.height(4.dp))
                    SwitchRow(
                        title = "Yurt dışı şehir arama",
                        subtitle = "Türkiye dışındaki şehirleri de arayın (Open-Meteo araması)",
                        checked = settings.geoEnabled,
                        onCheckedChange = { enabled ->
                            geocodingError = null
                            onUpdate { it.copy(geoEnabled = enabled) }
                        }
                    )
                    if (settings.geoEnabled) {
                        Spacer(Modifier.height(4.dp))
                        OutlinedTextField(
                            value = geocodingInput,
                            onValueChange = {
                                geocodingInput = it
                                geocodingError = null
                            },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("Şehir arama sunucusu (isteğe bağlı)") },
                            placeholder = { Text(ServerDefaults.GEOCODING_URL) },
                            singleLine = true,
                            isError = geocodingError != null,
                            shape = RoundedCornerShape(12.dp),
                            colors = settingsFieldColors()
                        )
                        if (geocodingError != null) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = geocodingError ?: "",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.warn
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            SecondaryButton(
                                text = "Adresi kaydet",
                                onClick = {
                                    val raw = geocodingInput.trim()
                                    val error = if (raw.isEmpty()) {
                                        null
                                    } else {
                                        Settings.validateHttpsUrl(raw, "Şehir arama adresi girin.")
                                    }
                                    if (error != null) {
                                        geocodingError = error
                                    } else {
                                        geocodingError = null
                                        onUpdate { it.copy(customGeocodingUrl = raw) }
                                    }
                                }
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "Etkin kaynak: ${settings.geocodingSourceLabel()}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.text
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = "Kullanılan adres: ${settings.geocodingEndpoint()}",
                            style = MaterialTheme.typography.labelSmall.tnum(),
                            color = palette.muted
                        )
                        val customGeocoding = settings.customGeocodingUrl.isNotBlank()
                        if (settings.serverPreset == ServerPreset.CUSTOM || customGeocoding) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = if (customGeocoding && !settings.geoPublicFallback) {
                                    "Kendi Open-Meteo sunucunuzda şehir arama yoktur; yalnız kendi sunucunuz kullanılır."
                                } else {
                                    "Kendi Open-Meteo sunucunuzda şehir arama yoktur; " +
                                        "yurt dışı şehirler genel Open-Meteo'dan aranır."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.muted
                            )
                        }
                        if (customGeocoding) {
                            Spacer(Modifier.height(8.dp))
                            SwitchRow(
                                title = if (settings.geoPublicFallback) {
                                    "Genel Open-Meteo'ya da sor"
                                } else {
                                    "Yalnız kendi sunucum"
                                },
                                subtitle = if (settings.geoPublicFallback) {
                                    "Kendi sunucunuzda sonuç bulunamazsa genel Open-Meteo da aranır."
                                } else {
                                    "Yurt dışı şehir arama yalnız kendi sunucunuz üzerinden yapılır."
                                },
                                checked = settings.geoPublicFallback,
                                onCheckedChange = { fallback ->
                                    onUpdate { it.copy(geoPublicFallback = fallback) }
                                }
                            )
                        }
                    }
                }
            }

            item(key = "notifications") {
                Column {
                    SectionTitle("Bildirimler")
                    Spacer(Modifier.height(4.dp))
                    SwitchRow(
                        title = "Hava uyarıları",
                        subtitle = "Yağmur ve fırtına için önceden haber ver",
                        checked = settings.notificationsEnabled,
                        onCheckedChange = { enabled ->
                            onUpdate { it.copy(notificationsEnabled = enabled) }
                        }
                    )
                    if (settings.notificationsEnabled || settings.liveNotificationEnabled) {
                        Spacer(Modifier.height(6.dp))
                        NotificationPermissionRow(
                            title = "Bildirim izni",
                            status = when {
                                !notificationsGranted -> "Bildirim izni henüz verilmedi"
                                !systemNotificationsEnabled -> "Telefon ayarlarında bildirimler kapalı"
                                else -> "Bildirimler açık"
                            },
                            ok = notificationsGranted && systemNotificationsEnabled,
                            actionText = when {
                                !notificationsGranted -> "İzin ver"
                                !systemNotificationsEnabled -> "Ayarları aç"
                                else -> null
                            },
                            onAction = {
                                if (!notificationsGranted) {
                                    permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else {
                                    openAppNotificationSettings(context)
                                }
                            }
                        )
                    }
                    if (settings.notificationsEnabled) {
                        Spacer(Modifier.height(12.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Yağmur olasılığı eşiği",
                                style = MaterialTheme.typography.bodyLarge,
                                color = palette.text,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "%${rainThreshold.roundToInt()}",
                                style = MaterialTheme.typography.titleMedium.tnum(),
                                color = palette.accent
                            )
                        }
                        Text(
                            text = "Önümüzdeki 2 saatte yağış ihtimali %${rainThreshold.roundToInt()}'i geçerse haber veririz.",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.muted
                        )
                        Slider(
                            state = rainSliderState,
                            onValueChange = { rainThreshold = it },
                            onValueChangeFinished = {
                                val rounded = ((rainThreshold / 5f).roundToInt() * 5).coerceIn(10, 90)
                                rainThreshold = rounded.toFloat()
                                rainSliderState.value = rainThreshold
                                onUpdate { it.copy(rainThresholdPercent = rounded) }
                            },
                            colors = SliderDefaults.colors(
                                thumbColor = palette.accent,
                                activeTrackColor = palette.accent,
                                inactiveTrackColor = palette.border,
                                activeTickColor = palette.accent,
                                inactiveTickColor = palette.border
                            )
                        )
                        Spacer(Modifier.height(8.dp))
                        SwitchRow(
                            title = "Şiddetli hava uyarıları",
                            subtitle = "Fırtına, kuvvetli yağış ve rüzgâr hamlesi (sonraki 12 saat)",
                            checked = settings.severeWeatherEnabled,
                            onCheckedChange = { enabled ->
                                onUpdate { it.copy(severeWeatherEnabled = enabled) }
                            }
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Uyarılar saatte bir kontrol edilir; aynı olay için 3–6 saatte bir hatırlatırız.",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.muted
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Hairline()
                    Spacer(Modifier.height(8.dp))
                    SwitchRow(
                        title = "Canlı hava durumu bildirimi",
                        subtitle = "Üst çubukta anlık sıcaklık (Android 16+)",
                        checked = settings.liveNotificationEnabled,
                        onCheckedChange = { enabled ->
                            onUpdate { it.copy(liveNotificationEnabled = enabled) }
                        }
                    )
                    if (settings.liveNotificationEnabled) {
                        Spacer(Modifier.height(4.dp))
                        val liveReady = Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA &&
                            livePromotable && notificationsGranted && systemNotificationsEnabled
                        val liveStatus = when {
                            Build.VERSION.SDK_INT < Build.VERSION_CODES.BAKLAVA ->
                                "Bu telefon Canlı Güncellemeler'i desteklemiyor; sıcaklık sessiz bir bildirimde görünür."
                            !notificationsGranted || !systemNotificationsEnabled ->
                                "Bildirim izni olmadan canlı bildirim görünmez."
                            livePromotable -> "Android canlı güncelleme izni: Açık"
                            else -> "Android canlı güncelleme izni: Kapalı — Ayarlar > Bildirimler'den canlı güncellemeleri açın."
                        }
                        Text(
                            text = liveStatus,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (liveReady) palette.accent else palette.muted
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Xiaomi HyperOS 3'te HyperIsland açıksa kamera adacığında, kapalıysa sol üstte görünür. Standart Android Canlı Güncellemeler API'si kullanılır.",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.muted
                        )
                        Spacer(Modifier.height(8.dp))
                        SecondaryButton(
                            text = "Bildirim ayarlarını aç",
                            onClick = { openLiveNotificationSettings(context) },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(8.dp))
                        SecondaryButton(
                            text = "Canlı bildirimi güncelle",
                            onClick = onLiveRefresh,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Canlı bildirim saatte bir arka plan yenilemesinde ve uygulama açıldığında güncellenir.",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.muted
                        )
                    }
                }
            }

            item(key = "updates") {
                UpdateSection(
                    currentVersion = BuildConfig.VERSION_NAME,
                    state = updateState,
                    resumeTick = updateResumeTick,
                    onCheck = onCheckUpdates,
                    onDownload = onDownloadUpdate,
                    onCancelDownload = onCancelUpdateDownload,
                    onInstallReady = onInstallReady
                )
            }

            item(key = "about") {
                Column {
                    SectionTitle("Kaynaklar ve lisanslar")
                    Spacer(Modifier.height(4.dp))
                    AttributionRow(
                        title = "Open-Meteo",
                        detail = "Hava durumu ve hava kalitesi verisi · CC BY 4.0",
                        url = "https://open-meteo.com/en/license",
                        context = context
                    )
                    Hairline()
                    AttributionRow(
                        title = "RainViewer",
                        detail = "Yağış radarı · kişisel kullanım (ticari kullanım kapalı)",
                        url = "https://www.rainviewer.com/api.html",
                        context = context
                    )
                    Hairline()
                    AttributionRow(
                        title = "MapLibre",
                        detail = "Açık kaynak harita motoru",
                        url = "https://maplibre.org/",
                        context = context
                    )
                    Hairline()
                    AttributionRow(
                        title = "OpenFreeMap / OpenStreetMap",
                        detail = "Harita altlığı ve veri · ODbL",
                        url = "https://openfreemap.org/",
                        context = context
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "Rasıt ${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.labelMedium.tnum(),
                        color = palette.muted
                    )
                    Spacer(Modifier.height(12.dp))
                    SecondaryButton(
                        text = "Tanıtımı yeniden gör",
                        onClick = onReopenOnboarding,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

/**
 * "Gelişmiş" sunucu ayarları açılır bölüm başlığı: en az 48 dp dokunma hedefi,
 * düğme rolü, başlık ve açık/kapalı semantik durumu; yüksek kontrastlı yüzey/çerçeve.
 */
@Composable
private fun ServerAdvancedToggle(
    expanded: Boolean,
    onToggle: () -> Unit
) {
    val palette = LocalRasitPalette.current
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(palette.surface)
            .border(1.dp, palette.border, shape)
            .clickable(
                role = Role.Button,
                onClickLabel = if (expanded) "Gelişmiş ayarları kapat" else "Gelişmiş ayarları aç",
                onClick = onToggle
            )
            .semantics(mergeDescendants = true) {
                heading()
                contentDescription = "Gelişmiş sunucu ayarları"
                stateDescription = if (expanded) "Açık" else "Kapalı"
            }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "Gelişmiş",
            style = MaterialTheme.typography.labelLarge,
            color = palette.text
        )
        Spacer(Modifier.weight(1f))
        LineIcon(
            kind = if (expanded) LineIconKind.UP else LineIconKind.CHEVRON_DOWN,
            modifier = Modifier.size(18.dp),
            tint = palette.accent
        )
    }
}

/**
 * "Bağlantıyı test et" sonucu: boşta hiçbir şey çizmez; test sürerken kısa spinner
 * (hareket azaltma açıksa yalnız metin), başarıda accent renkli "Erişilebilir · 165 ms",
 * hatada warn renkli net Türkçe mesaj. Sonuç satırı `liveRegion = Polite` ile TalkBack'e
 * otomatik duyurulur.
 */
@Composable
private fun ServerTestResultRow(state: ServerTestUiState, reducedMotion: Boolean) {
    val palette = LocalRasitPalette.current
    when (state) {
        ServerTestUiState.Idle -> Unit
        ServerTestUiState.Testing -> Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 24.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (!reducedMotion) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    color = palette.accent,
                    strokeWidth = 2.dp
                )
            }
            Text(
                text = "Bağlantı test ediliyor…",
                style = MaterialTheme.typography.bodyMedium,
                color = palette.muted
            )
        }
        is ServerTestUiState.Success -> Text(
            text = ServerProbeMessages.reachable(state.latencyMs),
            style = MaterialTheme.typography.bodyMedium.tnum(),
            color = palette.accent,
            modifier = Modifier
                .fillMaxWidth()
                .semantics { liveRegion = LiveRegionMode.Polite }
        )
        is ServerTestUiState.Failure -> Text(
            text = state.message,
            style = MaterialTheme.typography.bodyMedium,
            color = palette.warn,
            modifier = Modifier
                .fillMaxWidth()
                .semantics { liveRegion = LiveRegionMode.Polite }
        )
    }
}

@Composable
private fun settingsFieldColors() = run {
    val palette = LocalRasitPalette.current
    OutlinedTextFieldDefaults.colors(
        focusedBorderColor = palette.accent,
        unfocusedBorderColor = palette.border,
        errorBorderColor = palette.warn,
        focusedTextColor = palette.text,
        unfocusedTextColor = palette.text,
        focusedLabelColor = palette.accent,
        unfocusedLabelColor = palette.muted,
        cursorColor = palette.accent,
        focusedContainerColor = palette.surface,
        unfocusedContainerColor = palette.surface,
        focusedPlaceholderColor = palette.muted,
        unfocusedPlaceholderColor = palette.muted
    )
}

@Composable
private fun ChoiceRow(
    title: String,
    subtitle: String?,
    selected: Boolean,
    onClick: () -> Unit
) {
    val palette = LocalRasitPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(8.dp))
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(
            selected = selected,
            onClick = null,
            colors = RadioButtonDefaults.colors(
                selectedColor = palette.accent,
                unselectedColor = palette.muted
            )
        )
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = palette.text
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.muted
                )
            }
        }
    }
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalRasitPalette.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(role = Role.Switch) { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = palette.text
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.muted
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = if (palette.isDark) Color(0xFF06131C) else Color.White,
                checkedTrackColor = palette.accent,
                checkedBorderColor = palette.accent,
                uncheckedThumbColor = palette.muted,
                uncheckedTrackColor = palette.surface,
                uncheckedBorderColor = palette.border
            )
        )
    }
}

@Composable
private fun AttributionRow(
    title: String,
    detail: String,
    url: String,
    context: Context
) {
    val palette = LocalRasitPalette.current
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(shape)
            .clickable(role = Role.Button) { openUrl(context, url) }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = palette.text
            )
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = palette.muted
            )
        }
        Spacer(Modifier.width(8.dp))
        LineIcon(
            kind = LineIconKind.EXTERNAL,
            modifier = Modifier.size(18.dp),
            tint = palette.accent
        )
    }
}

private fun openUrl(context: Context, url: String) {
    try {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (_: Exception) {
        // Tarayıcı yoksa sessizce geç.
    }
}

@Composable
private fun NotificationPermissionRow(
    title: String,
    status: String,
    ok: Boolean,
    actionText: String?,
    onAction: () -> Unit
) {
    val palette = LocalRasitPalette.current
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = palette.text
            )
            Text(
                text = status,
                style = MaterialTheme.typography.bodySmall,
                color = if (ok) palette.accent else palette.muted
            )
        }
        if (actionText != null) {
            Spacer(Modifier.width(12.dp))
            SecondaryButton(text = actionText, onClick = onAction)
        }
    }
}

private fun openAppNotificationSettings(context: Context) {
    val notificationIntent = Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
        putExtra(AndroidSettings.EXTRA_APP_PACKAGE, context.packageName)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    val fallback = Intent(
        AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.parse("package:${context.packageName}")
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    if (!runCatching { context.startActivity(notificationIntent) }.isSuccess) {
        runCatching { context.startActivity(fallback) }
    }
}

/** Canlı güncelleme izni API 36+ için özel ekran; yoksa uygulama bildirim ayarlarına düşer. */
private fun openLiveNotificationSettings(context: Context) {
    val candidates = ArrayList<Intent>()
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
        candidates.add(
            Intent(AndroidSettings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS).apply {
                putExtra(AndroidSettings.EXTRA_APP_PACKAGE, context.packageName)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
    }
    candidates.add(
        Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(AndroidSettings.EXTRA_APP_PACKAGE, context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    )
    candidates.add(
        Intent(
            AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    )
    for (intent in candidates) {
        if (runCatching { context.startActivity(intent) }.isSuccess) return
    }
}

private fun hasPostNotificationsPermission(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
    return ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED
}
