package com.lyldz.rasit.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.lyldz.rasit.ui.components.Hairline
import com.lyldz.rasit.ui.components.LineIcon
import com.lyldz.rasit.ui.components.LineIconKind
import com.lyldz.rasit.ui.components.OnboardingBrandMark
import com.lyldz.rasit.ui.components.OnboardingDayArt
import com.lyldz.rasit.ui.components.OnboardingFeatureIcon
import com.lyldz.rasit.ui.components.OnboardingFeatureKind
import com.lyldz.rasit.ui.components.OnboardingHorizonArt
import com.lyldz.rasit.ui.components.OnboardingPermissionIcon
import com.lyldz.rasit.ui.components.OnboardingPermissionKind
import com.lyldz.rasit.ui.components.OnboardingPrivacyArt
import com.lyldz.rasit.ui.components.OnboardingRadarArt
import com.lyldz.rasit.ui.components.PrimaryButton
import com.lyldz.rasit.ui.theme.LocalRasitPalette
import com.lyldz.rasit.ui.theme.LocalReducedMotion
import com.lyldz.rasit.util.OnboardingPermissions
import com.lyldz.rasit.util.PermissionAction
import com.lyldz.rasit.util.PermissionStatus
import kotlinx.coroutines.launch

/**
 * İlk açılış akışının saf kararları (sayfa sayısı, ileri/geri, "Atla"/"Devam"/"Başla"
 * etiketleri). UI'dan bağımsız olduğu için birim testleriyle doğrulanır.
 */
object OnboardingFlow {
    const val PAGE_COUNT = 4
    const val PAGE_WELCOME = 0
    const val PAGE_DAY = 1
    const val PAGE_RADAR = 2
    const val PAGE_PERMISSIONS = 3
    const val PAGE_LAST = PAGE_PERMISSIONS

    fun isLastPage(page: Int): Boolean = page >= PAGE_LAST

    /** Üst sağdaki "Atla" yalnız son sayfaya kadar görünür. */
    fun showSkip(page: Int): Boolean = !isLastPage(page)

    /** Alt ana buton: son sayfada "Başla", öncesinde "Devam". */
    fun primaryLabel(page: Int): String = if (isLastPage(page)) "Başla" else "Devam"

    /** "Devam" hedefi; son sayfada değişmez. */
    fun nextPage(page: Int): Int = (page + 1).coerceAtMost(PAGE_LAST)

    /** Geri hedefi; ilk sayfada `null` döner (akış bitmez, uygulamadan çıkılmaz). */
    fun backTarget(page: Int): Int? = if (page > 0) (page - 1).coerceAtLeast(0) else null

    /** Ana buton akışı bitirir mi? Yalnız son sayfada. */
    fun finishOnPrimary(page: Int): Boolean = isLastPage(page)
}

/**
 * İlk açılış karşılama + izin akışı (4 sayfa, yatay pager).
 *
 * 1. Sakin Ufuk / Rasıt'ın vaadi · 2. Bir bakışta gün · 3. Radar, widget ve uyarılar ·
 * 4. İzinler sizde (konum, bildirim, pil).
 *
 * - "Atla" izin istemeden [onFinish] çağırır; son sayfadaki "Başla" da [onFinish] çağırır.
 * - Konum izni verildiğinde (veya Ayarlar'dan dönüldüğünde "Başla" ile) [onUseLocation]
 *   bir kez çağrılır; GPS şehri eklenir.
 * - Sistem geri tuşu önceki sayfaya döner; ilk sayfada akışı bitirmez ve uygulamadan
 *   çıkarmaz (`BackHandler` her zaman etkin).
 * - `LocalReducedMotion` açıkken sayfa geçişleri animasyonsuz (`scrollToPage`) olur.
 * - Sayfa içeriği dikey kaydırılabilir; %200 fontta taşma olmaz. Üst çubuk, sayfa
 *   göstergesi ve ana buton sabit kalır.
 *
 * @param initialPage Test/görsel doğrulama için başlangıç sayfası (üretimde 0).
 * @param onPageChanged Sayfa değiştiğinde bilgi amaçlı çağrılır (testlerde gözlem).
 */
@Composable
fun OnboardingScreen(
    onFinish: () -> Unit,
    onUseLocation: () -> Unit = {},
    modifier: Modifier = Modifier,
    initialPage: Int = OnboardingFlow.PAGE_WELCOME,
    onPageChanged: (Int) -> Unit = {}
) {
    val palette = LocalRasitPalette.current
    val reducedMotion = LocalReducedMotion.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val startPage = initialPage.coerceIn(0, OnboardingFlow.PAGE_LAST)
    val pagerState = rememberPagerState(initialPage = startPage, pageCount = { OnboardingFlow.PAGE_COUNT })
    val currentPage = pagerState.currentPage

    var locationAsked by rememberSaveable { mutableStateOf(false) }
    var notificationAsked by rememberSaveable { mutableStateOf(false) }
    var locationUseRequested by rememberSaveable { mutableStateOf(false) }
    // Kullanıcı konum satırındaki aksiyona ("İzin ver" / "Ayarları aç") dokundu mu?
    // Yalnız bu durumda "Başla" konumu kullanır; "Tanıtımı yeniden gör" akışında izin
    // zaten verilmişse kullanıcının seçili şehri istemeden değişmez.
    var locationActionTouched by rememberSaveable { mutableStateOf(false) }
    var locationStatus by remember {
        mutableStateOf(OnboardingPermissions.locationStatus(context, askedBefore = false))
    }
    var notificationStatus by remember {
        mutableStateOf(OnboardingPermissions.notificationStatus(context, askedBefore = false))
    }
    var batteryStatus by remember {
        mutableStateOf(OnboardingPermissions.batteryStatus(context))
    }

    val refreshStatuses: () -> Unit = {
        locationStatus = OnboardingPermissions.locationStatus(context, askedBefore = locationAsked)
        notificationStatus = OnboardingPermissions.notificationStatus(context, askedBefore = notificationAsked)
        batteryStatus = OnboardingPermissions.batteryStatus(context)
    }

    // Ayarlar'dan veya sistem pil diyaloğundan dönüşte durumları tazele.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        refreshStatuses()
    }

    val locationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        locationAsked = true
        val granted = OnboardingPermissions.locationGrantedFromResult(result) ||
            OnboardingPermissions.isLocationGranted(context)
        locationStatus = if (granted) {
            PermissionStatus.GRANTED
        } else {
            OnboardingPermissions.locationStatus(context, askedBefore = true)
        }
        if (granted && !locationUseRequested) {
            locationUseRequested = true
            onUseLocation()
        }
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { _ ->
        notificationAsked = true
        notificationStatus = OnboardingPermissions.notificationStatus(context, askedBefore = true)
    }

    val onLocationAction: () -> Unit = {
        locationActionTouched = true
        when (OnboardingPermissions.locationAction(locationStatus)) {
            PermissionAction.REQUEST -> locationLauncher.launch(OnboardingPermissions.requestedLocationPermissions())
            PermissionAction.OPEN_SETTINGS -> OnboardingPermissions.openAppSettings(context)
        }
    }

    val onNotificationAction: () -> Unit = {
        val sdk = Build.VERSION.SDK_INT
        val permissionGranted = OnboardingPermissions.isPostNotificationsGranted(context)
        when (OnboardingPermissions.notificationAction(sdk, permissionGranted, notificationStatus)) {
            PermissionAction.REQUEST -> {
                if (sdk >= Build.VERSION_CODES.TIRAMISU) {
                    notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    OnboardingPermissions.openNotificationSettings(context)
                }
            }
            PermissionAction.OPEN_SETTINGS -> OnboardingPermissions.openNotificationSettings(context)
        }
    }

    val onBatteryAction: () -> Unit = {
        when (OnboardingPermissions.batteryAction(batteryStatus)) {
            PermissionAction.REQUEST -> OnboardingPermissions.openBatteryOptimizationRequest(context)
            PermissionAction.OPEN_SETTINGS -> OnboardingPermissions.openBatteryOptimizationSettings(context)
        }
    }

    // "Başla": kullanıcı konum satırına dokunup izin Ayarlar'dan verildiyse (veya izin
    // daha önce verilmişse) konumu bir kez kullan. İzin satırına hiç dokunulmadıysa
    // (ör. "Tanıtımı yeniden gör") seçili şehir istemeden değiştirilmez.
    val finishFlow: () -> Unit = {
        if (!locationUseRequested && locationActionTouched && OnboardingPermissions.isLocationGranted(context)) {
            locationUseRequested = true
            onUseLocation()
        }
        onFinish()
    }

    val goToPage: (Int) -> Unit = { target ->
        val clamped = target.coerceIn(0, OnboardingFlow.PAGE_LAST)
        if (clamped != pagerState.currentPage) {
            scope.launch {
                if (reducedMotion) pagerState.scrollToPage(clamped) else pagerState.animateScrollToPage(clamped)
            }
        }
    }

    // Sistem geri tuşu: sayfa geri; ilk sayfada hiçbir şey yapmaz (uygulamadan çıkmaz).
    BackHandler {
        val target = OnboardingFlow.backTarget(pagerState.currentPage)
        if (target != null) goToPage(target)
    }

    // Sayfa değişimini senkron bildir (SideEffect): testlerde ve UI gözleminde
    // frame/looper zamanlamasına bağlı kalmaz. `refreshStatuses` ise izin sayfasına
    // gelindiğinde bir kez tazeler.
    val lastReportedPage = remember { intArrayOf(-1) }
    SideEffect {
        if (lastReportedPage[0] != currentPage) {
            lastReportedPage[0] = currentPage
            onPageChanged(currentPage)
        }
    }
    LaunchedEffect(currentPage) {
        if (currentPage == OnboardingFlow.PAGE_PERMISSIONS) refreshStatuses()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.background)
            .statusBarsPadding()
            .navigationBarsPadding(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        OnboardingTopBar(
            showSkip = OnboardingFlow.showSkip(currentPage),
            onSkip = onFinish
        )

        HorizontalPager(
            state = pagerState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            beyondViewportPageCount = 1
        ) { page ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Column(
                    modifier = Modifier
                        .widthIn(max = 560.dp)
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .padding(top = 4.dp, bottom = 20.dp)
                ) {
                    when (page) {
                        OnboardingFlow.PAGE_WELCOME -> WelcomePage()
                        OnboardingFlow.PAGE_DAY -> DayPage()
                        OnboardingFlow.PAGE_RADAR -> RadarPage()
                        else -> PermissionsPage(
                            locationStatus = locationStatus,
                            locationAsked = locationAsked,
                            onLocationAction = onLocationAction,
                            notificationStatus = notificationStatus,
                            notificationAsked = notificationAsked,
                            onNotificationAction = onNotificationAction,
                            batteryStatus = batteryStatus,
                            onBatteryAction = onBatteryAction
                        )
                    }
                }
            }
        }

        OnboardingBottomBar(
            currentPage = currentPage,
            onPrimary = {
                if (OnboardingFlow.finishOnPrimary(currentPage)) {
                    finishFlow()
                } else {
                    goToPage(OnboardingFlow.nextPage(currentPage))
                }
            }
        )
    }
}

// ---- Üst çubuk ---------------------------------------------------------------------

@Composable
private fun OnboardingTopBar(showSkip: Boolean, onSkip: () -> Unit) {
    val palette = LocalRasitPalette.current
    Row(
        modifier = Modifier
            .widthIn(max = 560.dp)
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(start = 12.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).padding(start = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OnboardingBrandMark(modifier = Modifier.size(26.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                text = "Rasıt",
                style = MaterialTheme.typography.titleMedium,
                color = palette.text,
                maxLines = 1
            )
        }
        if (showSkip) {
            TextButton(
                onClick = onSkip,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .semantics { contentDescription = "Tanıtımı atla" },
                contentPadding = PaddingValues(horizontal = 12.dp)
            ) {
                Text(
                    text = "Atla",
                    style = MaterialTheme.typography.labelLarge,
                    color = palette.accent,
                    maxLines = 1
                )
            }
        }
    }
}

// ---- Alt çubuk: sayfa göstergesi + ana buton --------------------------------------

@Composable
private fun OnboardingBottomBar(currentPage: Int, onPrimary: () -> Unit) {
    Column(
        modifier = Modifier
            .widthIn(max = 560.dp)
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(top = 10.dp, bottom = 12.dp)
    ) {
        PageIndicator(currentPage = currentPage, pageCount = OnboardingFlow.PAGE_COUNT)
        Spacer(Modifier.height(14.dp))
        PrimaryButton(
            text = OnboardingFlow.primaryLabel(currentPage),
            onClick = onPrimary,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun PageIndicator(currentPage: Int, pageCount: Int) {
    val palette = LocalRasitPalette.current
    val reducedMotion = LocalReducedMotion.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .semantics {
                contentDescription = "Sayfa ${currentPage + 1} / $pageCount"
                liveRegion = LiveRegionMode.Polite
            },
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        repeat(pageCount) { index ->
            val active = index == currentPage
            val width by animateDpAsState(
                targetValue = if (active) 20.dp else 6.dp,
                animationSpec = if (reducedMotion) snap() else tween(durationMillis = 180),
                label = "pageIndicatorWidth"
            )
            Box(
                modifier = Modifier
                    .padding(horizontal = 3.dp)
                    .size(width = width, height = 6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(if (active) palette.accent else palette.muted.copy(alpha = 0.38f))
            )
        }
    }
}

// ---- Sayfa başlıkları --------------------------------------------------------------

@Composable
private fun PageTitle(title: String, subtitle: String? = null) {
    val palette = LocalRasitPalette.current
    Text(
        text = title,
        style = MaterialTheme.typography.headlineMedium,
        color = palette.text,
        modifier = Modifier.semantics { heading() }
    )
    if (subtitle != null) {
        Spacer(Modifier.height(4.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.titleMedium,
            color = palette.accent
        )
    }
}

// ---- 1. Sayfa: Rasıt'a hoş geldiniz ------------------------------------------------

@Composable
private fun WelcomePage() {
    val palette = LocalRasitPalette.current
    OnboardingHorizonArt()
    Spacer(Modifier.height(22.dp))
    PageTitle(title = "Rasıt'a hoş geldiniz", subtitle = "Sakin bir gökyüzü okuması")
    Spacer(Modifier.height(12.dp))
    Text(
        text = "Gökyüzünü kalabalık olmadan okumak için küçük bir uygulama. Bir bakışta anlayın, gerisini bırakın.",
        style = MaterialTheme.typography.bodyLarge,
        color = palette.muted
    )
    Spacer(Modifier.height(22.dp))
    Hairline()
    Spacer(Modifier.height(14.dp))
    Text(
        text = "Rasıt'ın vaadi",
        style = MaterialTheme.typography.labelMedium,
        color = palette.muted
    )
    Spacer(Modifier.height(6.dp))
    PromiseRow("Reklamsız, takipsiz, ücretsiz")
    PromiseRow("Türkçe, sade ve okunaklı")
    PromiseRow("Veri: Open-Meteo · CC BY 4.0")
    PromiseRow("Kendi sunucunuzu bağlayabilirsiniz")
}

@Composable
private fun PromiseRow(text: String) {
    val palette = LocalRasitPalette.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(modifier = Modifier.padding(top = 3.dp).size(18.dp), contentAlignment = Alignment.Center) {
            LineIcon(
                kind = LineIconKind.CHECK,
                modifier = Modifier.size(16.dp),
                tint = palette.accent
            )
        }
        Spacer(Modifier.width(10.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = palette.text
        )
    }
}

// ---- 2. Sayfa: Bir bakışta gün -----------------------------------------------------

@Composable
private fun DayPage() {
    val palette = LocalRasitPalette.current
    OnboardingDayArt()
    Spacer(Modifier.height(22.dp))
    PageTitle(title = "Bir bakışta gün")
    Spacer(Modifier.height(12.dp))
    Text(
        text = "Şimdi, önümüzdeki 2 saat ve 10 gün tek ekranda.",
        style = MaterialTheme.typography.bodyLarge,
        color = palette.text
    )
    Spacer(Modifier.height(8.dp))
    Text(
        text = "15 dakikalık yağış tahmini, saatlik eğri, günlük aralıklar, hava kalitesi ve polen.",
        style = MaterialTheme.typography.bodyMedium,
        color = palette.muted
    )
}

// ---- 3. Sayfa: Radar, widget ve uyarılar -------------------------------------------

@Composable
private fun RadarPage() {
    val palette = LocalRasitPalette.current
    OnboardingRadarArt()
    Spacer(Modifier.height(22.dp))
    PageTitle(title = "Radar, widget ve uyarılar")
    Spacer(Modifier.height(12.dp))
    Text(
        text = "Yağışın yönünü görün; ana ekran widget'ları ve canlı bildirimle gözünüz hep gökyüzünde olsun.",
        style = MaterialTheme.typography.bodyLarge,
        color = palette.text
    )
    Spacer(Modifier.height(16.dp))
    FeatureRow(
        kind = OnboardingFeatureKind.RADAR,
        title = "Yağış radarı",
        detail = "Son 2 saati adım adım oynatın; yağışın yönünü görün."
    )
    FeatureRow(
        kind = OnboardingFeatureKind.WIDGET,
        title = "Ana ekran widget'ları",
        detail = "Sıcaklık ve saatlik eğri, uygulamayı açmadan."
    )
    FeatureRow(
        kind = OnboardingFeatureKind.ALERTS,
        title = "Uyarılar ve canlı bildirim",
        detail = "Yağmur başlamadan ve şiddetli havada haber veririz."
    )
    Spacer(Modifier.height(8.dp))
    Text(
        text = "Radar görüntüleri RainViewer'dan gelir.",
        style = MaterialTheme.typography.bodySmall,
        color = palette.muted
    )
}

@Composable
private fun FeatureRow(kind: OnboardingFeatureKind, title: String, detail: String) {
    val palette = LocalRasitPalette.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(palette.surface)
                .border(1.dp, palette.border, RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center
        ) {
            OnboardingFeatureIcon(
                kind = kind,
                modifier = Modifier.size(20.dp),
                tint = palette.text,
                accent = palette.accent
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = palette.text
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = detail,
                style = MaterialTheme.typography.bodyMedium,
                color = palette.muted
            )
        }
    }
}

// ---- 4. Sayfa: İzinler sizde -------------------------------------------------------

@Composable
private fun PermissionsPage(
    locationStatus: PermissionStatus,
    locationAsked: Boolean,
    onLocationAction: () -> Unit,
    notificationStatus: PermissionStatus,
    notificationAsked: Boolean,
    onNotificationAction: () -> Unit,
    batteryStatus: PermissionStatus,
    onBatteryAction: () -> Unit
) {
    val palette = LocalRasitPalette.current
    val locationAction = OnboardingPermissions.locationAction(locationStatus)
    val notificationAction = OnboardingPermissions.notificationAction(
        sdkInt = Build.VERSION.SDK_INT,
        permissionGranted = OnboardingPermissions.isPostNotificationsGranted(
            LocalContext.current
        ),
        status = notificationStatus
    )
    val batteryAction = OnboardingPermissions.batteryAction(batteryStatus)

    OnboardingPrivacyArt()
    Spacer(Modifier.height(14.dp))
    PageTitle(title = "İzinler sizde")
    Spacer(Modifier.height(12.dp))

    PermissionRow(
        kind = OnboardingPermissionKind.LOCATION,
        title = "Konum",
        rationale = "Bulunduğunuz yerin havasını göstermek için; koordinat yalnız seçtiğiniz veri sunucusuna gönderilir.",
        status = locationStatus,
        actionLabel = locationAction.label,
        onAction = onLocationAction,
        note = if (locationAsked && !locationStatus.granted) {
            "Daha sonra Ayarlar'dan verebilirsiniz."
        } else {
            null
        }
    )
    Spacer(Modifier.height(10.dp))
    PermissionRow(
        kind = OnboardingPermissionKind.NOTIFICATIONS,
        title = "Bildirim",
        rationale = "Yağmur başlamadan ve şiddetli havada haber verelim.",
        status = notificationStatus,
        actionLabel = notificationAction.label,
        onAction = onNotificationAction,
        note = if (notificationAsked && !notificationStatus.granted) {
            "Daha sonra Ayarlar'dan açabilirsiniz."
        } else {
            null
        }
    )
    Spacer(Modifier.height(10.dp))
    PermissionRow(
        kind = OnboardingPermissionKind.BATTERY,
        title = "Pil",
        rationale = "Arka plan yenilemesi ve canlı bildirim kesintisiz çalışsın diye pili kısıtlamayın.",
        status = batteryStatus,
        actionLabel = batteryAction.label,
        onAction = onBatteryAction,
        microNote = "HyperOS/Xiaomi'de ek olarak otomatik başlatma izni gerekebilir."
    )
    Spacer(Modifier.height(14.dp))
    Text(
        text = "İzinler isteğe bağlıdır; sonra Ayarlar'dan da verebilirsiniz.",
        style = MaterialTheme.typography.bodyMedium,
        color = palette.muted
    )
}

@Composable
private fun PermissionRow(
    kind: OnboardingPermissionKind,
    title: String,
    rationale: String,
    status: PermissionStatus,
    actionLabel: String,
    onAction: () -> Unit,
    note: String? = null,
    microNote: String? = null
) {
    val palette = LocalRasitPalette.current
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.surface)
            .border(1.dp, palette.border, shape)
            .padding(12.dp)
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.background)
                    .border(1.dp, palette.border, RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                OnboardingPermissionIcon(
                    kind = kind,
                    modifier = Modifier.size(22.dp),
                    tint = if (status.granted) palette.accent else palette.text,
                    accent = palette.accent
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = palette.text,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    PermissionStatusBadge(status)
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = rationale,
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.muted
                )
                if (microNote != null) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = microNote,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.muted
                    )
                }
                if (note != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = note,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.muted
                    )
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = onAction,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .semantics { contentDescription = "$title: $actionLabel" },
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                    border = BorderStroke(1.dp, if (status.granted) palette.border else palette.accent),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = Color.Transparent,
                        contentColor = if (status.granted) palette.text else palette.accent
                    )
                ) {
                    Text(
                        text = actionLabel,
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}

@Composable
private fun PermissionStatusBadge(status: PermissionStatus) {
    val palette = LocalRasitPalette.current
    val granted = status.granted
    val tint = if (granted) palette.accent else palette.muted
    Row(verticalAlignment = Alignment.CenterVertically) {
        Canvas(modifier = Modifier.size(14.dp)) {
            val w = size.width
            val h = size.height
            if (granted) {
                drawCircle(color = tint, radius = size.minDimension / 2f)
                val tick = Path().apply {
                    moveTo(0.28f * w, 0.52f * h)
                    lineTo(0.44f * w, 0.68f * h)
                    lineTo(0.74f * w, 0.34f * h)
                }
                drawPath(
                    path = tick,
                    color = palette.surface,
                    style = Stroke(
                        width = 1.7.dp.toPx(),
                        cap = StrokeCap.Round,
                        join = StrokeJoin.Round
                    )
                )
            } else {
                drawCircle(
                    color = tint,
                    radius = size.minDimension * 0.32f,
                    center = Offset(w / 2f, h / 2f),
                    style = Stroke(width = 1.4.dp.toPx())
                )
            }
        }
        Spacer(Modifier.width(5.dp))
        Text(
            text = status.label,
            style = MaterialTheme.typography.labelMedium,
            color = tint,
            maxLines = 1
        )
    }
}
