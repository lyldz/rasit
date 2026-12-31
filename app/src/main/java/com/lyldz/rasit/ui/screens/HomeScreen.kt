package com.lyldz.rasit.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lyldz.rasit.BuildConfig
import com.lyldz.rasit.alerts.BannerDecision
import com.lyldz.rasit.alerts.WeatherAlertEvaluator
import com.lyldz.rasit.data.cache.CacheFreshness
import com.lyldz.rasit.data.model.AirQuality
import com.lyldz.rasit.data.model.CachedWeather
import com.lyldz.rasit.data.model.DailyPoint
import com.lyldz.rasit.data.model.Forecast
import com.lyldz.rasit.data.model.HourlyPoint
import com.lyldz.rasit.data.model.SavedCity
import com.lyldz.rasit.data.model.ServerPreset
import com.lyldz.rasit.data.model.Settings
import com.lyldz.rasit.data.weather.ForecastSelector
import com.lyldz.rasit.ui.HomeState
import com.lyldz.rasit.ui.RasitNote
import com.lyldz.rasit.ui.RasitNoteEngine
import com.lyldz.rasit.ui.RasitNoteKind
import com.lyldz.rasit.ui.components.AirQualityCard
import com.lyldz.rasit.ui.components.AirQualitySheet
import com.lyldz.rasit.ui.components.BannerAction
import com.lyldz.rasit.ui.components.EmptyState
import com.lyldz.rasit.ui.components.ErrorState
import com.lyldz.rasit.ui.components.Hairline
import com.lyldz.rasit.ui.components.IconActionButton
import com.lyldz.rasit.ui.components.InlineErrorBanner
import com.lyldz.rasit.ui.components.LineIcon
import com.lyldz.rasit.ui.components.LineIconKind
import com.lyldz.rasit.ui.components.LoadingState
import com.lyldz.rasit.ui.components.MetricDetailSheet
import com.lyldz.rasit.ui.components.MetricDetailTarget
import com.lyldz.rasit.ui.components.MetricKind
import com.lyldz.rasit.ui.components.PrimaryButton
import com.lyldz.rasit.ui.components.SunArc
import com.lyldz.rasit.ui.components.UvScaleBar
import com.lyldz.rasit.ui.components.WeatherAlertsSheet
import com.lyldz.rasit.ui.components.WeatherBanner
import com.lyldz.rasit.ui.components.WeatherGlyph
import com.lyldz.rasit.ui.components.bannerActionFor
import com.lyldz.rasit.ui.components.visibleNotesAfterBanner
import com.lyldz.rasit.ui.theme.LocalRasitPalette
import com.lyldz.rasit.ui.theme.LocalReducedMotion
import com.lyldz.rasit.ui.theme.rememberChartSelection
import com.lyldz.rasit.ui.theme.tnum
import com.lyldz.rasit.util.ChartMath
import com.lyldz.rasit.util.DailyRangePosition
import com.lyldz.rasit.util.DailyRangeScale
import com.lyldz.rasit.util.ForecastTransparency
import com.lyldz.rasit.util.TimeFormat
import com.lyldz.rasit.util.Units
import com.lyldz.rasit.util.WeatherCodes
import com.lyldz.rasit.util.WeatherInsights
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.roundToInt

/** Canlı saat tick aralığı (ms): bayatlık, SunArc, şerit "now"u ve "Şimdi" etiketi. */
private const val HOME_NOW_TICK_MS: Long = 30_000L

/** Bölümler arası dikey ritim (dp). */
private const val HOME_SECTION_GAP_DP: Int = 20

/** Pager yerleşmesinden sonra seçim isteği için kısa debounce (ms). */
private const val SETTLED_SELECT_DEBOUNCE_MS: Long = 120L

/**
 * Ana Sayfa ekranı: hero, tek dinamik satır (şerit ∨ Rasıt Notu), saatlik, günlük, rasat
 * (metrikler + gün ışığı), AQI/polen kartı ve künye. Çoklu şehirde sayfalar arası yatay
 * pager, başlık `currentPage` ile, şehir seçimi `settledPage` ile senkronlanır.
 *
 * @param nowMillis testler için sabit "şimdi"; `null` ise 30 sn'de bir tikleyen canlı saat.
 * @param cityCaches seçili olmayan pager sayfaları için şehir bazlı önbellek.
 * @param onOpenRadar şerit RADAR hedefi; varsayılan no-op eski çağrıları derler tutar.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    state: HomeState,
    settings: Settings,
    cities: List<SavedCity>,
    selectedCityId: String?,
    onRefresh: () -> Unit,
    onSelectCity: (String) -> Unit,
    onOpenCities: () -> Unit,
    onOpenSettings: () -> Unit,
    initialized: Boolean = true,
    wideContent: Boolean = false,
    nowMillis: Long? = null,
    cityCaches: Map<String, CachedWeather> = emptyMap(),
    onOpenRadar: () -> Unit = {}
) {
    val palette = LocalRasitPalette.current
    val reducedMotion = LocalReducedMotion.current
    var showCitySheet by remember { mutableStateOf(false) }
    var detailTarget by remember { mutableStateOf<MetricDetailTarget?>(null) }
    var aqiSheetAir by remember { mutableStateOf<AirQuality?>(null) }
    var alertsSheetDecision by remember { mutableStateOf<BannerDecision?>(null) }

    // Canlı saat: testlerde nowMillis sabit verilir; verilmezse 30 sn'de bir güncellenir.
    val liveNow by produceState(
        initialValue = nowMillis ?: System.currentTimeMillis(),
        nowMillis
    ) {
        if (nowMillis != null) {
            value = nowMillis
            return@produceState
        }
        while (true) {
            value = System.currentTimeMillis()
            delay(HOME_NOW_TICK_MS)
        }
    }
    val now = nowMillis ?: liveNow

    val pageCities = cities
    val multiCity = pageCities.size > 1
    val selectedCity = state.city
    val resolvedSelectedId = selectedCity?.id ?: selectedCityId ?: pageCities.firstOrNull()?.id
    val selectedIndex = pageCities.indexOfFirst { it.id == resolvedSelectedId }.let { if (it >= 0) it else 0 }
    val pagerState = rememberPagerState(
        initialPage = selectedIndex,
        pageCount = { pageCities.size.coerceAtLeast(1) }
    )
    val latestSelectedId by rememberUpdatedState(resolvedSelectedId)
    val latestCities by rememberUpdatedState(pageCities)
    val latestOnSelectCity by rememberUpdatedState(onSelectCity)

    // Dış değişim (sheet/seçim/silme) → pager'ı hedef sayfaya kaydır; azaltılmış harekette anlık.
    LaunchedEffect(resolvedSelectedId, pageCities.size) {
        if (pageCities.isEmpty()) return@LaunchedEffect
        val target = pageCities.indexOfFirst { it.id == latestSelectedId }.coerceIn(0, pageCities.lastIndex)
        if (pagerState.currentPage != target) {
            if (reducedMotion) pagerState.scrollToPage(target) else pagerState.animateScrollToPage(target)
        }
    }

    // Kullanıcı kaydırması: sayfa yerleşince (settledPage) seçili şehri güncelle. Kısa
    // debounce + yerleşme doğrulaması sayesinde hızlı kaydırmada ara sayfalar için seçim/
    // ağ isteği tetiklenmez; programatik kaydırma sırasında da yanlış sayfa seçilmez.
    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage }.collectLatest { page ->
            delay(SETTLED_SELECT_DEBOUNCE_MS)
            val settled = pagerState.settledPage
            if (settled != page || pagerState.currentPage != settled) return@collectLatest
            val city = latestCities.getOrNull(settled) ?: return@collectLatest
            val currentId = latestSelectedId
            if (currentId != null && city.id != currentId) latestOnSelectCity(city.id)
        }
    }

    val openMetric: (MetricKind) -> Unit = { kind -> detailTarget = MetricDetailTarget.Metric(kind) }
    val openDay: (String) -> Unit = { date -> detailTarget = MetricDetailTarget.Day(date) }
    val openAqi: (AirQuality) -> Unit = { air -> aqiSheetAir = air }
    val handleBanner: (BannerDecision, CachedWeather?) -> Unit = { decision, pageCached ->
        when (bannerActionFor(decision.destination)) {
            BannerAction.OPEN_RADAR -> onOpenRadar()
            BannerAction.OPEN_AQI_SHEET -> pageCached?.airQuality?.let { aqiSheetAir = it }
            BannerAction.OPEN_UV_DETAIL -> detailTarget = MetricDetailTarget.Metric(MetricKind.UV)
            BannerAction.OPEN_ALERTS_SHEET -> alertsSheetDecision = decision
            BannerAction.DISMISS -> Unit
        }
    }

    val pagerPage = if (pageCities.isEmpty()) 0 else pagerState.currentPage.coerceIn(0, pageCities.lastIndex)
    val headerCity = when {
        multiCity -> pageCities.getOrNull(pagerPage)
            ?: selectedCity
            ?: pageCities.firstOrNull { it.id == selectedCityId }
        else -> selectedCity
            ?: pageCities.firstOrNull { it.id == selectedCityId }
            ?: pageCities.firstOrNull()
    }

    Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
        HomeHeader(
            city = headerCity,
            isRefreshing = state.isRefreshing,
            onOpenCitySheet = { showCitySheet = true },
            onRefresh = onRefresh
        )
        if (multiCity) {
            PagerIndicator(
                index = pagerPage,
                count = pageCities.size,
                cityName = pageCities.getOrNull(pagerPage)?.name.orEmpty()
            )
        }
        if (state.isRefreshing) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().height(2.dp),
                color = palette.accent,
                trackColor = palette.border
            )
        }

        when {
            pageCities.isEmpty() && !initialized -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    LoadingState(message = "Hazırlanıyor")
                }
            }
            pageCities.isEmpty() -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    EmptyState(
                        title = "Henüz şehir yok",
                        message = "İlk şehrinizi seçin ya da konumunuzu kullanın.",
                        actionText = "Şehir seç",
                        onAction = onOpenCities
                    )
                }
            }
            selectedCity == null -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    LoadingState(message = "Şehir seçiliyor…")
                }
            }
            multiCity -> {
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxSize(),
                    beyondViewportPageCount = 1
                ) { index ->
                    val city = pageCities.getOrNull(index) ?: return@HorizontalPager
                    val isSelected = city.id == resolvedSelectedId
                    // `loadCity` seçili şehirde kısa süre `cached = null` bırakabilir; bilinen
                    // önbellek varsa geçiş sırasında "Tahmin hazırlanıyor" parlamasını önle.
                    val pageCached = state.cached ?: cityCaches[city.id]
                    HomePage(
                        city = city,
                        isSelected = isSelected,
                        cached = pageCached,
                        selectedState = state,
                        settings = settings,
                        wide = wideContent,
                        nowMillis = now,
                        onRefresh = onRefresh,
                        onOpenSettings = onOpenSettings,
                        onMetricClick = openMetric,
                        onDayClick = openDay,
                        onAqiClick = openAqi,
                        onBannerAction = { decision -> handleBanner(decision, pageCached) }
                    )
                }
            }
            else -> {
                HomePage(
                    city = selectedCity,
                    isSelected = true,
                    cached = state.cached,
                    selectedState = state,
                    settings = settings,
                    wide = wideContent,
                    nowMillis = now,
                    onRefresh = onRefresh,
                    onOpenSettings = onOpenSettings,
                    onMetricClick = openMetric,
                    onDayClick = openDay,
                    onAqiClick = openAqi,
                    onBannerAction = { decision -> handleBanner(decision, state.cached) }
                )
            }
        }
    }

    if (showCitySheet) {
        ModalBottomSheet(
            onDismissRequest = { showCitySheet = false },
            containerColor = palette.background,
            contentColor = palette.text,
            tonalElevation = 0.dp,
            dragHandle = { BottomSheetDefaults.DragHandle(color = palette.border) }
        ) {
            CitySwitcherSheet(
                cities = pageCities,
                selectedCityId = resolvedSelectedId,
                onSelectCity = { id ->
                    onSelectCity(id)
                    showCitySheet = false
                },
                onManageCities = {
                    showCitySheet = false
                    onOpenCities()
                }
            )
        }
    }

    val detailForecast = state.cached?.forecast
    val currentDetailTarget = detailTarget
    if (currentDetailTarget != null && detailForecast != null) {
        MetricDetailSheet(
            target = currentDetailTarget,
            forecast = detailForecast,
            settings = settings,
            onDismiss = { detailTarget = null }
        )
    }

    aqiSheetAir?.let { air ->
        AirQualitySheet(air = air, onDismiss = { aqiSheetAir = null })
    }

    alertsSheetDecision?.let { decision ->
        WeatherAlertsSheet(
            decision = decision,
            onDismiss = { alertsSheetDecision = null },
            onAction = { action ->
                when (action) {
                    BannerAction.OPEN_RADAR -> {
                        alertsSheetDecision = null
                        onOpenRadar()
                    }
                    BannerAction.OPEN_AQI_SHEET -> {
                        alertsSheetDecision = null
                        state.cached?.airQuality?.let { aqiSheetAir = it }
                    }
                    BannerAction.OPEN_UV_DETAIL -> {
                        alertsSheetDecision = null
                        detailTarget = MetricDetailTarget.Metric(MetricKind.UV)
                    }
                    BannerAction.DISMISS -> alertsSheetDecision = null
                    BannerAction.OPEN_ALERTS_SHEET -> alertsSheetDecision = null
                }
            }
        )
    }
}

/**
 * Başlık: GPS şehrinde başlıktan önce konum ikonu; alt satır her zaman `displayRegion`
 * ("Ilgın, Konya" / "İstanbul, Türkiye"). Başlık+alt satır tek düğüm olarak okunur.
 */
@Composable
private fun HomeHeader(
    city: SavedCity?,
    isRefreshing: Boolean,
    onOpenCitySheet: () -> Unit,
    onRefresh: () -> Unit
) {
    val palette = LocalRasitPalette.current
    val title = headerTitle(city)
    val subtitle = headerSubtitle(city)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable(role = Role.Button, onClickLabel = "Şehir değiştir") { onOpenCitySheet() }
                .semantics(mergeDescendants = true) { contentDescription = headerDescription(city) }
                .padding(horizontal = 4.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (city?.isGps == true) {
                LineIcon(
                    kind = LineIconKind.LOCATION,
                    modifier = Modifier.size(16.dp),
                    tint = palette.accent
                )
                Spacer(Modifier.width(6.dp))
            }
            Column(modifier = Modifier.weight(1f, fill = false)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleLarge,
                    color = palette.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (subtitle != null) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(Modifier.width(4.dp))
            LineIcon(
                kind = LineIconKind.CHEVRON_DOWN,
                modifier = Modifier.size(18.dp),
                tint = palette.muted
            )
        }
        IconActionButton(
            kind = LineIconKind.REFRESH,
            contentDescription = "Hava durumunu yenile",
            onClick = onRefresh,
            enabled = !isRefreshing
        )
    }
}

/**
 * Pager sayfa göstergesi: başlığın hemen altında, ortada, 14 dp şerit. ≤8 şehirde nokta +
 * aktif accent pill; >8 şehirde "3 / 12" metni. Dokunma hedefi değildir; TalkBack tek
 * düğüm olarak "Şehir 3 / 12: İstanbul" okur ve sayfa değişince duyurulur.
 */
@Composable
private fun PagerIndicator(index: Int, count: Int, cityName: String) {
    val palette = LocalRasitPalette.current
    val safeIndex = index.coerceIn(0, (count - 1).coerceAtLeast(0))
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp, bottom = 8.dp)
            .clearAndSetSemantics {
                contentDescription = pagerIndicatorDescription(safeIndex, count, cityName)
                liveRegion = LiveRegionMode.Polite
            },
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (count <= 8) {
            repeat(count) { i ->
                val selected = i == safeIndex
                Box(
                    modifier = Modifier
                        .padding(horizontal = 3.dp)
                        .size(width = if (selected) 18.dp else 4.dp, height = 4.dp)
                        .clip(CircleShape)
                        .background(if (selected) palette.accent else palette.muted)
                )
            }
        } else {
            Text(
                text = "${safeIndex + 1} / $count",
                style = MaterialTheme.typography.labelMedium.tnum(),
                color = palette.muted
            )
        }
    }
}

/**
 * Tek pager sayfasının içeriği: seçili sayfada `selectedState` (hata/yükleme/yenileme
 * dahil), diğer sayfalarda yalnız `cityCaches` önbelleği. Hata ve iskelet yalnız seçili
 * sayfada görünür; önbelleği olmayan komşu sayfa sade bir "veri yok" mesajı gösterir.
 */
@Composable
private fun HomePage(
    city: SavedCity,
    isSelected: Boolean,
    cached: CachedWeather?,
    selectedState: HomeState,
    settings: Settings,
    wide: Boolean,
    nowMillis: Long,
    onRefresh: () -> Unit,
    onOpenSettings: () -> Unit,
    onMetricClick: (MetricKind) -> Unit,
    onDayClick: (String) -> Unit,
    onAqiClick: (AirQuality) -> Unit,
    onBannerAction: (BannerDecision) -> Unit
) {
    val error = if (isSelected) selectedState.error else null
    val loading = isSelected && selectedState.isLoading
    val pageState = HomeState(
        city = city,
        cached = cached,
        isLoading = loading,
        isRefreshing = isSelected && selectedState.isRefreshing,
        error = error
    )
    when {
        cached != null -> {
            if (isSelected) {
                PullToRefreshBox(
                    isRefreshing = selectedState.isRefreshing,
                    onRefresh = onRefresh,
                    modifier = Modifier.fillMaxSize()
                ) {
                    HomeContent(
                        state = pageState,
                        settings = settings,
                        wide = wide,
                        nowMillis = nowMillis,
                        onRetry = onRefresh,
                        onOpenSettings = onOpenSettings,
                        onMetricClick = onMetricClick,
                        onDayClick = onDayClick,
                        onAqiClick = onAqiClick,
                        onBannerAction = onBannerAction
                    )
                }
            } else {
                HomeContent(
                    state = pageState,
                    settings = settings,
                    wide = wide,
                    nowMillis = nowMillis,
                    onRetry = onRefresh,
                    onOpenSettings = onOpenSettings,
                    onMetricClick = onMetricClick,
                    onDayClick = onDayClick,
                    onAqiClick = onAqiClick,
                    onBannerAction = onBannerAction
                )
            }
        }
        isSelected && error != null && !loading -> {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                ErrorState(
                    error = error,
                    onRetry = onRefresh,
                    onOpenSettings = onOpenSettings
                )
            }
        }
        isSelected -> {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                LoadingState(message = homeLoadingMessage(settings))
            }
        }
        else -> EmptyCityPlaceholder(city)
    }
}

@Composable
private fun EmptyCityPlaceholder(city: SavedCity) {
    val palette = LocalRasitPalette.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "Bu şehir için henüz veri yok",
                style = MaterialTheme.typography.titleMedium,
                color = palette.text,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "${city.name} sayfasını seçtiğinizde tahmin yüklenir.",
                style = MaterialTheme.typography.bodyMedium,
                color = palette.muted,
                textAlign = TextAlign.Center
            )
        }
    }
}

/**
 * Şehir değiştirme sheet'i (erişilebilir yedek + hızlı seçim). Satırlar başlıkla aynı
 * biçimi kullanır: GPS'te konum ikonu + `name`, alt satır `displayRegion`.
 */
@Composable
private fun CitySwitcherSheet(
    cities: List<SavedCity>,
    selectedCityId: String?,
    onSelectCity: (String) -> Unit,
    onManageCities: () -> Unit
) {
    val palette = LocalRasitPalette.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp)
    ) {
        Text(
            text = "Şehir seç",
            style = MaterialTheme.typography.titleLarge,
            color = palette.text,
            modifier = Modifier.semantics { heading() }
        )
        Spacer(Modifier.height(12.dp))
        if (cities.isEmpty()) {
            Text(
                text = "Henüz kayıtlı şehir yok.",
                style = MaterialTheme.typography.bodyMedium,
                color = palette.muted
            )
            Spacer(Modifier.height(16.dp))
            PrimaryButton(
                text = "Şehir ekle",
                onClick = onManageCities,
                modifier = Modifier.fillMaxWidth()
            )
        } else {
            LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
                items(cities, key = { it.id }) { city ->
                    val selected = city.id == selectedCityId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(role = Role.Button, onClickLabel = "Şehri seç") {
                                onSelectCity(city.id)
                            }
                            .semantics(mergeDescendants = true) {
                                contentDescription = cityRowDescription(city, selected)
                            }
                            .padding(horizontal = 4.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (city.isGps) {
                            LineIcon(
                                kind = LineIconKind.LOCATION,
                                modifier = Modifier.size(16.dp),
                                tint = palette.accent
                            )
                            Spacer(Modifier.width(6.dp))
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = city.name,
                                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                                color = palette.text
                            )
                            val region = city.displayRegion
                            if (region.isNotBlank() && region != city.name) {
                                Text(
                                    text = region,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.muted
                                )
                            }
                        }
                        if (selected) {
                            LineIcon(
                                kind = LineIconKind.CHECK,
                                modifier = Modifier.size(20.dp),
                                tint = palette.accent
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Hairline()
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(role = Role.Button, onClick = onManageCities)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Şehirleri yönet",
                    style = MaterialTheme.typography.labelLarge,
                    color = palette.accent,
                    modifier = Modifier.weight(1f)
                )
                LineIcon(
                    kind = LineIconKind.CHEVRON_RIGHT,
                    modifier = Modifier.size(18.dp),
                    tint = palette.accent
                )
            }
        }
    }
}

// ---------------------------------------------------------------- saf yardımcılar

/** Başlık metni: GPS'te "Mevcut Konum", normalde şehir adı; şehir yoksa "Rasıt". */
internal fun headerTitle(city: SavedCity?): String = when {
    city == null -> "Rasıt"
    city.isGps -> city.name.ifBlank { "Mevcut Konum" }
    else -> city.name
}

/** Başlık alt satırı: `displayRegion`; başlıkla aynıysa veya boşsa gizlenir. */
internal fun headerSubtitle(city: SavedCity?): String? {
    if (city == null) return null
    val region = city.displayRegion
    return region.takeIf { it.isNotBlank() && it != city.name }
}

/**
 * Tek konum etiketi: GPS'te "Mevcut konum, Ilgın, Konya"; normal şehirde "Ilgın, Konya"
 * (bölge adı zaten şehir adıyla başlıyorsa "İstanbul, Türkiye" tekrarı yapılmaz).
 */
internal fun locationLabel(city: SavedCity): String {
    val region = city.displayRegion
    return when {
        city.isGps -> if (region.isNotBlank() && region != city.name) "Mevcut konum, $region" else "Mevcut konum"
        region.isBlank() || region == city.name -> city.name
        region.startsWith("${city.name},") -> region
        else -> "${city.name}, $region"
    }
}

/** Başlık düğümünün TalkBack açıklaması ("Konum: ... Şehir değiştirmek için dokunun"). */
internal fun headerDescription(city: SavedCity?): String {
    if (city == null) return "Konum seçilmedi. Şehir seçmek için dokunun"
    return "Konum: ${locationLabel(city)}. Şehir değiştirmek için dokunun"
}

/** Şehir satırı TalkBack metni ("Ilgın, Konya. Seçili."). */
internal fun cityRowDescription(city: SavedCity, selected: Boolean): String =
    locationLabel(city) + if (selected) ". Seçili." else "."

/** Pager göstergesi TalkBack metni: "Şehir 3 / 12: İstanbul". */
internal fun pagerIndicatorDescription(index: Int, count: Int, cityName: String): String {
    val safeCount = count.coerceAtLeast(1)
    val safeIndex = index.coerceIn(0, safeCount - 1)
    val base = "Şehir ${safeIndex + 1} / $safeCount"
    return if (cityName.isNotBlank()) "$base: $cityName" else base
}

/**
 * Yükleme metni: kendi sunucu soğuk başlatma dayanıklılığı için açıklayıcı, genel
 * sunucuda tek dil ("Tahmin hazırlanıyor…").
 */
internal fun homeLoadingMessage(settings: Settings): String =
    if (settings.serverPreset == ServerPreset.CUSTOM) {
        "Sunucu ısınıyor… ilk yanıt 1–2 dakika sürebilir"
    } else {
        "Tahmin hazırlanıyor…"
    }

/**
 * Canlı saate göre şehrin yerel saat dilimindeki saat başı ("2026-12-29T13:00").
 * Hesaplanamazsa null döner; çağıran saatlik listeyi olduğu gibi kullanır.
 */
internal fun liveHourIso(forecast: Forecast, nowMillis: Long): String? {
    if (nowMillis <= 0L) return null
    val offset = ZoneOffset.ofTotalSeconds(forecast.utcOffsetSeconds.coerceIn(-64800, 64800))
    return runCatching {
        Instant.ofEpochMilli(nowMillis).atOffset(offset)
            .format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:00"))
    }.getOrNull()
}

/**
 * Saatlik listeyi canlı saate göre hizalar: önbellek eskiyse geçmiş saatler düşer ve
 * ilk hücre canlı saatin saat başı olur ("Şimdi" yanlış saati göstermez). Saatlik
 * veri yoksa veya canlı saat listeden önce/sonraysa liste olduğu gibi döner.
 */
internal fun anchoredHours(forecast: Forecast, nowMillis: Long): List<HourlyPoint> {
    val all = ForecastSelector.next24Hours(forecast)
    if (all.isEmpty()) return all
    val liveHour = liveHourIso(forecast, nowMillis) ?: return all
    val startIndex = all.indexOfFirst { it.time >= liveHour }
    return if (startIndex > 0) all.drop(startIndex) else all
}

/**
 * "Düne göre" hero meta atomu: bugünün en yüksek sıcaklığı ile dünün (`daily` içinden
 * `current.time`'ın bir önceki günü) en yüksek sıcaklığı farkı.
 *
 * - `|Δ| < 1°` → "Dünle aynı"
 * - `Δ ≥ +1°` → "Düne göre N° daha sıcak"
 * - `Δ ≤ -1°` → "Düne göre N° daha serin"
 * - dün veya bugün verisi yoksa (eski önbellek, eksik alan) `null` → atom gizli.
 *
 * Fark Celsius'ta eşiklenir; Fahrenheit seçiliyse gösterim 9/5 oranıyla çevrilir.
 */
internal fun yesterdayComparisonText(forecast: Forecast, settings: Settings): String? {
    val todayDate = forecast.current.time.take(10)
    val todayParsed = runCatching { LocalDate.parse(todayDate) }.getOrNull() ?: return null
    val yesterdayDate = todayParsed.minusDays(1).toString()
    val today = forecast.daily.firstOrNull { it.date == todayDate } ?: return null
    val yesterday = forecast.daily.firstOrNull { it.date == yesterdayDate } ?: return null
    val todayMax = today.tempMaxC?.takeIf { it.isFinite() } ?: return null
    val yesterdayMax = yesterday.tempMaxC?.takeIf { it.isFinite() } ?: return null
    val diffC = todayMax - yesterdayMax
    if (!diffC.isFinite()) return null
    if (abs(diffC) < 1.0) return "Dünle aynı"
    val diffDisplay = when (settings.tempUnit) {
        com.lyldz.rasit.data.model.TempUnit.CELSIUS -> diffC
        com.lyldz.rasit.data.model.TempUnit.FAHRENHEIT -> diffC * 9.0 / 5.0
    }
    val degrees = abs(diffDisplay).roundToInt()
    return if (diffDisplay > 0) "Düne göre $degrees° daha sıcak" else "Düne göre $degrees° daha serin"
}

/** Hero'nun tek düğüm TalkBack açıklaması: sayı, durum, meta atomları, bayatlık. */
internal fun heroDescription(
    temperature: String,
    status: String,
    apparent: String,
    high: String?,
    low: String?,
    yesterday: String?,
    staleLabel: String?
): String = buildString {
    append("$temperature, $status. ")
    append("$apparent.")
    if (high != null) append(" $high.")
    if (low != null) append(" $low.")
    if (yesterday != null) append(" $yesterday.")
    if (staleLabel != null) append(" $staleLabel.")
}.trim()

@Composable
private fun HomeContent(
    state: HomeState,
    settings: Settings,
    wide: Boolean,
    nowMillis: Long,
    onRetry: () -> Unit,
    onOpenSettings: () -> Unit,
    onMetricClick: (MetricKind) -> Unit,
    onDayClick: (String) -> Unit,
    onAqiClick: (AirQuality) -> Unit,
    onBannerAction: (BannerDecision) -> Unit
) {
    val cached = state.cached ?: return
    val forecast = cached.forecast
    val gap = HOME_SECTION_GAP_DP.dp
    if (wide) {
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(32.dp)
        ) {
            LazyColumn(
                modifier = Modifier.weight(1.15f).fillMaxHeight(),
                contentPadding = PaddingValues(top = 0.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(gap)
            ) {
                if (state.error != null) {
                    item(key = "error") {
                        InlineErrorBanner(error = state.error, onRetry = onRetry, onOpenSettings = onOpenSettings)
                    }
                }
                item(key = "hero") {
                    HeroWithNote(forecast, cached, state.city, settings, nowMillis, onBannerAction)
                }
                item(key = "hourly") { HourlySection(forecast, settings, nowMillis) }
                item(key = "daily") { DailySection(forecast, settings, onDayClick) }
            }
            LazyColumn(
                modifier = Modifier.weight(0.85f).fillMaxHeight(),
                contentPadding = PaddingValues(top = 0.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(gap)
            ) {
                item(key = "rasat") {
                    RasatSection(forecast, settings, nowMillis, onMetricClick)
                }
                item(key = "air") { AirQualityCard(cached = cached, onClick = onAqiClick) }
                item(key = "footer") {
                    AttributionFooter(settings, cached.fetchedAt, forecast.utcOffsetSeconds, nowMillis)
                }
            }
        }
    } else {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 0.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(gap)
        ) {
            if (state.error != null) {
                item(key = "error") {
                    InlineErrorBanner(error = state.error, onRetry = onRetry, onOpenSettings = onOpenSettings)
                }
            }
            item(key = "hero") {
                HeroWithNote(forecast, cached, state.city, settings, nowMillis, onBannerAction)
            }
            item(key = "hourly") { HourlySection(forecast, settings, nowMillis) }
            item(key = "daily") { DailySection(forecast, settings, onDayClick) }
            item(key = "rasat") {
                RasatSection(forecast, settings, nowMillis, onMetricClick)
            }
            item(key = "air") { AirQualityCard(cached = cached, onClick = onAqiClick) }
            item(key = "footer") {
                AttributionFooter(settings, cached.fetchedAt, forecast.utcOffsetSeconds, nowMillis)
            }
        }
    }
}

/** "Rasat" bölümü: 2×3 metrik ızgarası + kompakt gün ışığı yayı. */
@Composable
private fun RasatSection(
    forecast: Forecast,
    settings: Settings,
    nowMillis: Long,
    onMetricClick: (MetricKind) -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        SectionHeader(title = "Rasat")
        Spacer(Modifier.height(10.dp))
        MetricsGrid(forecast, settings, onMetricClick)
        Spacer(Modifier.height(12.dp))
        SunArc(forecast, nowEpochMillis = nowMillis)
    }
}

/** Bölüm başlığı: solda başlık, sağda kısa meta; TalkBack'te `heading()` olarak gezilir. */
@Composable
private fun SectionHeader(title: String, meta: String? = null) {
    val palette = LocalRasitPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) { heading() },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            color = palette.text,
            modifier = Modifier.weight(1f)
        )
        if (meta != null) {
            Spacer(Modifier.width(8.dp))
            Text(
                text = meta,
                style = MaterialTheme.typography.labelMedium.tnum(),
                color = palette.muted
            )
        }
    }
}

/**
 * Hero + tek dinamik alan: şerit varsa şerit (AnimatedVisibility; azaltılmış harekette
 * anlık), dedupe sonrası kalan ilk Rasıt Notu ayrı satırda. Aynı olay iki kez yazılmaz;
 * hiçbiri yoksa boşluk bırakılmaz.
 */
@Composable
private fun HeroWithNote(
    forecast: Forecast,
    cached: CachedWeather,
    city: SavedCity?,
    settings: Settings,
    nowMillis: Long,
    onBannerAction: (BannerDecision) -> Unit
) {
    val reducedMotion = LocalReducedMotion.current
    val cityName = city?.name.orEmpty()
    val decision = remember(forecast, cached.airQuality, settings, nowMillis, cityName) {
        WeatherAlertEvaluator.bannerDecision(
            forecast = forecast,
            airQuality = cached.airQuality,
            settings = settings,
            now = nowMillis,
            cityName = cityName
        )
    }
    val note = remember(forecast, settings, nowMillis, decision) {
        val notes = RasitNoteEngine.evaluateAll(forecast, settings, nowMillis)
        visibleNotesAfterBanner(notes, decision).firstOrNull()
    }
    // Çıkış animasyonu sırasında son şeridi göstermek için; görünürken güncel karar kullanılır.
    var lastDecision by remember { mutableStateOf<BannerDecision?>(null) }
    if (decision != null) lastDecision = decision
    val shownDecision = decision ?: lastDecision
    Column(modifier = Modifier.fillMaxWidth()) {
        CurrentHero(forecast, cached, settings, nowMillis)
        AnimatedVisibility(
            visible = decision != null,
            enter = if (reducedMotion) {
                EnterTransition.None
            } else {
                fadeIn(tween(120)) + expandVertically(tween(120))
            },
            exit = if (reducedMotion) {
                ExitTransition.None
            } else {
                fadeOut(tween(100)) + shrinkVertically(tween(100))
            }
        ) {
            if (shownDecision != null) {
                Column {
                    Spacer(Modifier.height(8.dp))
                    WeatherBanner(
                        decision = shownDecision,
                        onClick = { onBannerAction(shownDecision) }
                    )
                }
            }
        }
        if (note != null) {
            Spacer(Modifier.height(8.dp))
            RasitNoteLine(note)
        }
    }
}

@Composable
private fun RasitNoteLine(note: RasitNote) {
    val palette = LocalRasitPalette.current
    val accent = when (note.kind) {
        RasitNoteKind.FROST, RasitNoteKind.WIND_GUST -> palette.warn
        RasitNoteKind.RAIN, RasitNoteKind.TEMP_SWING -> palette.accent
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) { contentDescription = "Rasıt Notu: ${note.text}" },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(accent)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = note.text,
            style = MaterialTheme.typography.bodyMedium.tnum(),
            color = palette.text,
            modifier = Modifier.weight(1f)
        )
    }
}

/**
 * Hero: sıcaklık (autoSize 40–76 sp, tek satır, asla kırılmaz), ayrı durum satırı,
 * atomik meta `FlowRow`'u ("Hissedilen", "En yüksek", "En düşük", varsa "Düne göre"),
 * yalnız bayatsa "Önbellek · HH:mm" satırı ve sağda dikeyde ortalanmış ikon
 * (fontScale ≥ 1.5'te 72 dp). "Güncellendi" satırı künyeye devredildi.
 */
@Composable
private fun CurrentHero(
    forecast: Forecast,
    cached: CachedWeather,
    settings: Settings,
    nowMillis: Long
) {
    val palette = LocalRasitPalette.current
    val reduced = LocalReducedMotion.current
    val density = LocalDensity.current
    val current = forecast.current
    val today = ForecastSelector.today(forecast)
    val stale = CacheFreshness.isStale(cached.fetchedAt, nowMillis)
    val fetchedLabel = TimeFormat.formatLocalClock(cached.fetchedAt, forecast.utcOffsetSeconds)
    val staleLabel = if (stale) "Önbellek · $fetchedLabel" else null
    val yesterday = remember(forecast, settings) { yesterdayComparisonText(forecast, settings) }
    val status = WeatherCodes.describe(current.weatherCode)
    val temperatureText = Units.formatTemp(current.temperatureC, settings.tempUnit)
    val apparentText = "Hissedilen ${Units.formatTemp(current.apparentTemperatureC, settings.tempUnit)}"
    val highText = today?.let { "En yüksek ${Units.formatTemp(it.tempMaxC, settings.tempUnit)}" }
    val lowText = today?.let { "En düşük ${Units.formatTemp(it.tempMinC, settings.tempUnit)}" }
    val glyphSize = if (density.fontScale >= 1.5f) 72.dp else 96.dp
    val description = heroDescription(
        temperature = temperatureText,
        status = status,
        apparent = apparentText,
        high = highText,
        low = lowText,
        yesterday = yesterday,
        staleLabel = staleLabel
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .clearAndSetSemantics { contentDescription = description }
        ) {
            AnimatedContent(
                targetState = temperatureText,
                transitionSpec = {
                    val duration = if (reduced) 0 else 160
                    fadeIn(tween(duration)) togetherWith fadeOut(tween(if (reduced) 0 else 100))
                },
                label = "temperature"
            ) { temp ->
                Text(
                    text = temp,
                    style = MaterialTheme.typography.displayLarge.tnum(),
                    color = palette.text,
                    maxLines = 1,
                    softWrap = false,
                    autoSize = TextAutoSize.StepBased(40.sp, 76.sp, 4.sp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Spacer(Modifier.height(2.dp))
            Text(
                text = status,
                style = MaterialTheme.typography.bodyLarge.tnum(),
                color = palette.text,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(0.dp)
            ) {
                MetaAtom(text = apparentText, color = palette.text)
                if (highText != null) MetaAtom(text = highText, color = palette.muted)
                if (lowText != null) MetaAtom(text = lowText, color = palette.muted)
                if (yesterday != null) {
                    // "Düne göre ..." bir etiket-değer çifti değil cümledir: %200 fontta 240 dp
                    // kolona sığmazsa kelime sınırından sarar (kırpılmaz); kısa atomlar gibi
                    // tek satıra zorlanmaz.
                    MetaAtom(text = yesterday, color = palette.accent, emphasized = true, wrap = true)
                }
            }
            if (staleLabel != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = staleLabel,
                    style = MaterialTheme.typography.labelMedium.tnum(),
                    color = palette.warn
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        WeatherGlyph(
            kind = WeatherCodes.glyph(current.weatherCode, current.isDay),
            modifier = Modifier.size(glyphSize).clearAndSetSemantics { },
            tint = palette.text,
            accent = palette.accent,
            warn = palette.warn
        )
    }
}

/**
 * Hero meta atomu: değer etiketinden ayrı satıra düşmez (`maxLines = 1`,
 * `softWrap = false`); sığmazsa FlowRow öğenin tamamını alt satıra taşır.
 */
@Composable
private fun MetaAtom(
    text: String,
    color: Color,
    emphasized: Boolean = false,
    wrap: Boolean = false
) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium.copy(
            fontWeight = if (emphasized) FontWeight.Medium else FontWeight.Normal
        ).tnum(),
        color = color,
        maxLines = if (wrap) 3 else 1,
        softWrap = wrap
    )
}

private data class MetricCellData(
    val label: String,
    val value: String,
    val sub: String,
    val kind: MetricKind,
    val uvValue: Double? = null
)

@Composable
private fun MetricsGrid(
    forecast: Forecast,
    settings: Settings,
    onMetricClick: (MetricKind) -> Unit
) {
    val palette = LocalRasitPalette.current
    val current = forecast.current
    val hour = ForecastSelector.currentHour(forecast)
    val today = ForecastSelector.today(forecast)
    val pressureTrend = WeatherInsights.pressureTrend(forecast.hourly, current.time)
    val windDirection = WeatherInsights.windCompass(current.windDirectionDeg)
    val cells = listOf(
        MetricCellData(
            label = "Yağış",
            value = Units.formatPrecip(hour?.precipitationMm ?: current.precipitationMm),
            sub = "Olasılık ${Units.formatPercentage(hour?.precipitationProbability)}",
            kind = MetricKind.PRECIPITATION
        ),
        MetricCellData(
            label = "Rüzgâr",
            value = Units.formatWind(current.windSpeedKmh, settings.windUnit),
            sub = buildString {
                append("Hamle ${Units.formatWind(current.windGustsKmh, settings.windUnit)}")
                windDirection?.let { append(" · ${it.label}") }
            },
            kind = MetricKind.WIND
        ),
        MetricCellData(
            label = "Nem",
            value = Units.formatHumidity(current.humidityPercent),
            sub = WeatherInsights.humidityContextLabel(
                current.humidityPercent,
                current.temperatureC,
                current.dewPointC
            ).ifBlank { "Veri yok" },
            kind = MetricKind.HUMIDITY
        ),
        MetricCellData(
            label = "Basınç",
            value = Units.formatPressure(current.pressureHpa),
            sub = WeatherInsights.pressureContextLabel(current.pressureHpa, pressureTrend),
            kind = MetricKind.PRESSURE
        ),
        MetricCellData(
            label = "Çiy noktası",
            value = Units.formatTemp(current.dewPointC, settings.tempUnit),
            sub = WeatherInsights.dewPointComfortLabel(current.temperatureC, current.dewPointC)
                .ifBlank { "Veri yok" },
            kind = MetricKind.DEW_POINT
        ),
        MetricCellData(
            label = "UV",
            value = Units.formatUv(hour?.uvIndex),
            sub = buildString {
                append(Units.uvCategory(hour?.uvIndex))
                today?.uvIndexMax?.let { append(" · Maks ${Units.formatUv(it)}") }
            },
            kind = MetricKind.UV,
            uvValue = hour?.uvIndex
        )
    )
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .border(1.dp, palette.border, shape)
            .background(palette.surface)
    ) {
        cells.chunked(2).forEachIndexed { rowIndex, row ->
            if (rowIndex > 0) Hairline()
            Row(
                modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)
            ) {
                row.forEachIndexed { columnIndex, cell ->
                    if (columnIndex > 0) {
                        Box(
                            modifier = Modifier
                                .width(1.dp)
                                .fillMaxHeight()
                                .background(palette.border)
                        )
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 72.dp)
                            .clickable(
                                role = Role.Button,
                                onClickLabel = "${cell.label} detayını aç"
                            ) { onMetricClick(cell.kind) }
                            .semantics(mergeDescendants = true) {
                                contentDescription =
                                    "${cell.label}: ${cell.value}. ${cell.sub}. Detay için dokunun."
                            }
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        Text(
                            text = cell.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.muted
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = cell.value,
                            style = MaterialTheme.typography.titleMedium.tnum(),
                            color = palette.text
                        )
                        if (cell.sub.isNotBlank()) {
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = cell.sub,
                                style = MaterialTheme.typography.labelSmall.tnum(),
                                color = palette.muted
                            )
                        }
                        if (cell.kind == MetricKind.UV) {
                            Spacer(Modifier.height(6.dp))
                            UvScaleBar(cell.uvValue)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HourlySection(forecast: Forecast, settings: Settings, nowMillis: Long) {
    val palette = LocalRasitPalette.current
    // Saatlik liste canlı saate göre hizalanır: önbellek eskiyse geçmiş saatler düşer.
    val hours = remember(forecast.current.time, forecast.hourly, nowMillis) {
        anchoredHours(forecast, nowMillis)
    }
    val liveHour = remember(forecast.utcOffsetSeconds, nowMillis) {
        liveHourIso(forecast, nowMillis)
    }
    val nowAtStart = hours.isNotEmpty() && liveHour != null && hours.first().time == liveHour
    Column(modifier = Modifier.fillMaxWidth()) {
        SectionHeader(title = "Saatlik", meta = if (hours.isEmpty()) null else "24 saat")
        Spacer(Modifier.height(6.dp))
        if (hours.isEmpty()) {
            Text(
                text = "Saatlik tahmin yok.",
                style = MaterialTheme.typography.bodyMedium,
                color = palette.muted
            )
        } else {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                contentPadding = PaddingValues(end = 8.dp)
            ) {
                itemsIndexed(hours, key = { _, hour -> hour.time }) { index, hour ->
                    val isNow = index == 0 && nowAtStart
                    Column(
                        modifier = Modifier.widthIn(min = 48.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = if (isNow) "Şimdi" else TimeFormat.formatClock(hour.time),
                            style = MaterialTheme.typography.labelMedium.tnum(),
                            color = if (isNow) palette.text else palette.muted,
                            maxLines = 1
                        )
                        Spacer(Modifier.height(6.dp))
                        WeatherGlyph(
                            kind = WeatherCodes.glyph(hour.weatherCode, hour.isDay),
                            modifier = Modifier.size(28.dp),
                            tint = palette.text,
                            accent = palette.accent,
                            warn = palette.warn
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = Units.formatTemp(hour.temperatureC, settings.tempUnit),
                            style = MaterialTheme.typography.titleMedium.tnum(),
                            color = palette.text
                        )
                        Spacer(Modifier.height(2.dp))
                        val prob = hour.precipitationProbability ?: 0
                        Text(
                            text = if (prob >= 10) "%$prob" else " ",
                            style = MaterialTheme.typography.labelSmall.tnum(),
                            color = palette.accent
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            HourlyChart(hours, settings, nowAtStart)
        }
    }
}

private data class HourlyPrecipSeries(
    val values: List<Double?>,
    val maxValue: Double,
    val isProbability: Boolean,
    val hasBars: Boolean,
    val totalMm: Double,
    val maxProbability: Int?
)

/**
 * Yağış çubukları için kaynak seçer: anlamlı miktar (mm > 0) varsa miktarı,
 * yoksa sıfırdan büyük olasılık (%) değerlerini kullanır. Değer yoksa çubuk çizilmez.
 */
private fun buildHourlyPrecipSeries(hours: List<HourlyPoint>): HourlyPrecipSeries {
    val amounts = hours.map { hour ->
        hour.precipitationMm?.takeIf { it.isFinite() && it >= 0.0 }
    }
    val maxAmount = amounts.filterNotNull().maxOrNull() ?: 0.0
    if (maxAmount > 0.0) {
        return HourlyPrecipSeries(
            values = amounts,
            maxValue = maxAmount,
            isProbability = false,
            hasBars = true,
            totalMm = amounts.filterNotNull().sum(),
            maxProbability = null
        )
    }
    val probabilities = hours.map { hour ->
        hour.precipitationProbability?.takeIf { it in 0..100 }
    }
    val maxProbability = probabilities.filterNotNull().maxOrNull()
    if (maxProbability != null && maxProbability > 0) {
        return HourlyPrecipSeries(
            values = probabilities.map { it?.toDouble() },
            maxValue = maxProbability.toDouble(),
            isProbability = true,
            hasBars = true,
            totalMm = 0.0,
            maxProbability = maxProbability
        )
    }
    return HourlyPrecipSeries(
        values = List(hours.size) { null },
        maxValue = 0.0,
        isProbability = false,
        hasBars = false,
        totalMm = 0.0,
        maxProbability = null
    )
}

private fun formatPrecipReading(hour: HourlyPoint?): String {
    if (hour == null) return "—"
    val probability = hour.precipitationProbability?.takeIf { it in 0..100 }
    val amount = hour.precipitationMm?.takeIf { it.isFinite() && it >= 0.0 }
    return when {
        probability == null && amount == null -> "—"
        probability != null && amount != null ->
            "${Units.formatPercentage(probability)} · ${Units.formatPrecip(amount)}"
        probability != null -> Units.formatPercentage(probability)
        else -> Units.formatPrecip(amount)
    }
}

@Composable
private fun HourlyChart(hours: List<HourlyPoint>, settings: Settings, nowAtStart: Boolean) {
    if (hours.isEmpty()) return
    val palette = LocalRasitPalette.current
    val reducedMotion = LocalReducedMotion.current
    val haptic = LocalHapticFeedback.current
    var selectedIndex by remember(
        hours.size,
        hours.firstOrNull()?.time,
        hours.lastOrNull()?.time
    ) { mutableStateOf<Int?>(null) }
    val safeIndex = (selectedIndex ?: 0).coerceIn(0, hours.lastIndex)
    val selectedHour = hours.getOrNull(safeIndex)
    val count = hours.size

    val temps = hours.map { hour -> hour.temperatureC?.takeIf { it.isFinite() } }
    val validTemps = temps.filterNotNull()
    val minTemp = validTemps.minOrNull()
    val maxTemp = validTemps.maxOrNull()
    val tempRange: ClosedFloatingPointRange<Double>? = if (minTemp != null && maxTemp != null) {
        val span = maxTemp - minTemp
        when {
            !span.isFinite() -> minTemp..maxTemp
            span < 1.0 -> {
                val center = (minTemp + maxTemp) / 2.0
                (center - 0.5)..(center + 0.5)
            }
            else -> {
                val pad = span * 0.08
                val lower = minTemp - pad
                val upper = maxTemp + pad
                if (lower.isFinite() && upper.isFinite()) lower..upper else minTemp..maxTemp
            }
        }
    } else {
        null
    }

    val precipSeries = buildHourlyPrecipSeries(hours)
    val precipReading = formatPrecipReading(selectedHour)
    val clock = TimeFormat.formatClock(selectedHour?.time)
    val nowLabel = safeIndex == 0 && nowAtStart
    val timeLabel = if (nowLabel) "Şimdi · $clock" else clock
    val selectedTimeSpoken = if (nowLabel) "Şimdi ($clock)" else clock
    val precipLegend = when {
        precipSeries.isProbability -> "Yağış olasılığı (%)"
        precipSeries.hasBars -> "Yağış (mm)"
        else -> null
    }
    val precipDetail = when {
        precipSeries.isProbability -> "En yüksek %${precipSeries.maxProbability ?: 0}"
        precipSeries.hasBars -> "Toplam ${Units.formatPrecip(precipSeries.totalMm)}"
        else -> "Yağış beklenmiyor"
    }
    val chartSummary = buildString {
        append("Saatlik sıcaklık ve yağış grafiği. ")
        if (minTemp != null && maxTemp != null) {
            append("Sıcaklık ${Units.formatTemp(minTemp, settings.tempUnit)} – ")
            append("${Units.formatTemp(maxTemp, settings.tempUnit)}. ")
        } else {
            append("Sıcaklık verisi yok. ")
        }
        append("Seçili saat $selectedTimeSpoken: ")
        append("sıcaklık ${Units.formatTemp(selectedHour?.temperatureC, settings.tempUnit)}, ")
        append("hissedilen ${Units.formatTemp(selectedHour?.apparentTemperatureC, settings.tempUnit)}, ")
        append("yağış $precipReading, ")
        append("rüzgâr ${Units.formatWind(selectedHour?.windSpeedKmh, settings.windUnit)}. ")
        append("$count saatlik tahmin. Önceki saat, sonraki saat veya şimdi eylemlerini kullanın.")
    }
    val targetTempFraction = if (tempRange != null) {
        ChartMath.valueFraction(selectedHour?.temperatureC, tempRange.start, tempRange.endInclusive)
    } else {
        0.5f
    }
    val animatedSlot = rememberChartSelection(safeIndex.toFloat(), reducedMotion)
    val animatedTempFraction = rememberChartSelection(targetTempFraction, reducedMotion)

    Column(modifier = Modifier.fillMaxWidth()) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = "Sıcaklık",
                style = MaterialTheme.typography.labelMedium,
                color = palette.muted
            )
            Text(
                text = if (precipLegend != null) "$precipLegend · $precipDetail" else precipDetail,
                style = MaterialTheme.typography.labelSmall.tnum(),
                color = palette.muted
            )
        }
        Spacer(Modifier.height(6.dp))
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(120.dp)
                .semantics {
                    contentDescription = chartSummary
                    customActions = listOf(
                        CustomAccessibilityAction("Önceki saat") {
                            val current = selectedIndex ?: 0
                            val target = (current - 1).coerceAtLeast(0)
                            selectedIndex = if (target <= 0) null else target
                            true
                        },
                        CustomAccessibilityAction("Sonraki saat") {
                            val current = selectedIndex ?: 0
                            val target = (current + 1).coerceAtMost(hours.lastIndex)
                            selectedIndex = if (target <= 0) null else target
                            true
                        },
                        CustomAccessibilityAction("Şimdi") {
                            selectedIndex = null
                            true
                        }
                    )
                }
                .pointerInput(hours.size) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val widthPx = size.width.toFloat()
                        val horizontal = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ ->
                            change.consume()
                        } ?: return@awaitEachGesture
                        fun selectAt(x: Float) {
                            val newIndex = ChartMath.nearestHourIndex(x, count, widthPx)
                            if (newIndex != (selectedIndex ?: 0)) {
                                selectedIndex = newIndex
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                        }
                        selectAt(horizontal.position.x)
                        try {
                            drag(horizontal.id) { change ->
                                change.consume()
                                selectAt(change.position.x)
                            }
                        } finally {
                            // Parmak kalkınca veya jest iptalinde net biçimde "Şimdi"ye dön.
                            selectedIndex = null
                        }
                    }
                }
        ) {
            val w = size.width
            val h = size.height
            val tempTop = 10.dp.toPx()
            val tempBottom = h * 0.64f
            val precipTop = h * 0.76f
            val precipBaseline = h - 4.dp.toPx()

            // İnce yatay kılavuzlar: sıcaklık alanının ortası (kesikli) ve yağış tabanı.
            val tempMidY = (tempTop + tempBottom) / 2f
            drawLine(
                color = palette.border.copy(alpha = 0.45f),
                start = Offset(0f, tempMidY),
                end = Offset(w, tempMidY),
                strokeWidth = 1.dp.toPx(),
                pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(
                    floatArrayOf(4.dp.toPx(), 4.dp.toPx())
                )
            )
            drawLine(
                color = palette.border.copy(alpha = 0.7f),
                start = Offset(0f, precipBaseline),
                end = Offset(w, precipBaseline),
                strokeWidth = 1.dp.toPx()
            )

            // Tek renkli ince sıcaklık eğrisi; eksik değerde çizgi kesilir.
            val curve = Path()
            val isolatedPoints = ArrayList<Offset>()
            var previous: Offset? = null
            for (index in hours.indices) {
                val temp = temps.getOrNull(index) ?: run {
                    previous = null
                    continue
                }
                val x = ChartMath.hourlySlotCenter(index.toFloat(), count, w)
                val y = if (tempRange != null) {
                    ChartMath.valueToY(temp, tempRange.start, tempRange.endInclusive, tempTop, tempBottom)
                } else {
                    tempMidY
                }
                val point = Offset(x, y)
                if (previous == null) curve.moveTo(point.x, point.y) else curve.lineTo(point.x, point.y)
                previous = point
                val hasPreviousValue = index > 0 && temps.getOrNull(index - 1) != null
                val hasNextValue = index < count - 1 && temps.getOrNull(index + 1) != null
                if (!hasPreviousValue && !hasNextValue) isolatedPoints.add(point)
            }
            drawPath(
                path = curve,
                color = palette.accent,
                style = Stroke(
                    width = 2.dp.toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round
                )
            )
            isolatedPoints.forEach { point ->
                drawCircle(color = palette.accent, radius = 2.2.dp.toPx(), center = point)
            }

            // Yağış çubukları: eğriyle birebir aynı saat merkezlerini kullanır.
            if (precipSeries.hasBars) {
                val slot = w / count.toFloat()
                val barWidth = (slot * 0.5f)
                    .coerceAtLeast(2.dp.toPx())
                    .coerceAtMost((slot * 0.8f).coerceAtLeast(1f))
                val maxBarHeight = (precipBaseline - precipTop).coerceAtLeast(1f)
                for (index in hours.indices) {
                    val value = precipSeries.values.getOrNull(index) ?: continue
                    if (!value.isFinite() || value <= 0.0) continue
                    val fraction = (value / precipSeries.maxValue).coerceIn(0.0, 1.0).toFloat()
                    val barHeight = (maxBarHeight * fraction)
                        .coerceAtLeast(2.dp.toPx())
                        .coerceAtMost(maxBarHeight)
                    val centerX = ChartMath.hourlySlotCenter(index.toFloat(), count, w)
                    drawRoundRect(
                        color = palette.accent,
                        topLeft = Offset(centerX - barWidth / 2f, precipBaseline - barHeight),
                        size = Size(barWidth, barHeight),
                        cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                    )
                }
            }

            // Seçim işaretçisi: yalnız renkle değil çizgi + halka + nokta ile gösterilir.
            val markerX = ChartMath.hourlySlotCenter(animatedSlot, count, w)
            drawLine(
                color = palette.text,
                start = Offset(markerX, tempTop),
                end = Offset(markerX, precipBaseline),
                strokeWidth = 1.2.dp.toPx(),
                cap = StrokeCap.Round
            )
            if (tempRange != null && temps.getOrNull(safeIndex) != null) {
                val markerY = tempBottom - animatedTempFraction * (tempBottom - tempTop)
                val center = Offset(markerX, markerY)
                val ringRadius = 4.5.dp.toPx()
                drawCircle(
                    color = palette.background,
                    radius = ringRadius + 1.5.dp.toPx(),
                    center = center
                )
                drawCircle(
                    color = palette.text,
                    radius = ringRadius,
                    center = center,
                    style = Stroke(width = 1.5.dp.toPx())
                )
                drawCircle(
                    color = palette.accent,
                    radius = 2.dp.toPx(),
                    center = center
                )
            }
        }
        Spacer(Modifier.height(4.dp))
        val axisIndices = listOf(0, count / 2, hours.lastIndex).distinct()
        Row(modifier = Modifier.fillMaxWidth()) {
            axisIndices.forEachIndexed { position, index ->
                val alignment = when {
                    position == 0 -> TextAlign.Start
                    position == axisIndices.lastIndex -> TextAlign.End
                    else -> TextAlign.Center
                }
                Text(
                    text = TimeFormat.formatClock(hours.getOrNull(index)?.time),
                    style = MaterialTheme.typography.labelSmall.tnum(),
                    color = palette.muted,
                    textAlign = alignment,
                    modifier = Modifier.weight(1f)
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .clearAndSetSemantics { },
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(0.dp)
        ) {
            Text(
                text = timeLabel,
                style = MaterialTheme.typography.titleMedium.tnum(),
                color = palette.text
            )
            Text(
                text = "Sıcaklık ${Units.formatTemp(selectedHour?.temperatureC, settings.tempUnit)}",
                style = MaterialTheme.typography.bodyMedium.tnum(),
                color = palette.text
            )
            Text(
                text = "Hissedilen ${Units.formatTemp(selectedHour?.apparentTemperatureC, settings.tempUnit)}",
                style = MaterialTheme.typography.bodyMedium.tnum(),
                color = palette.text
            )
            Text(
                text = "Yağış $precipReading",
                style = MaterialTheme.typography.bodyMedium.tnum(),
                color = palette.text
            )
            Text(
                text = "Rüzgâr ${Units.formatWind(selectedHour?.windSpeedKmh, settings.windUnit)}",
                style = MaterialTheme.typography.bodyMedium.tnum(),
                color = palette.text
            )
        }
    }
}

/**
 * Günlük bölüm: `daily` listesi bugünden (`current.time.take(10)`) itibaren filtrelenir
 * (`past_days=1` ile gelen dün satırı gizlenir) ve en fazla 10 gün gösterilir. Eski
 * önbelleklerde liste zaten bugünle başladığı için filtre sonucu değişmez.
 */
@Composable
private fun DailySection(
    forecast: Forecast,
    settings: Settings,
    onDayClick: (String) -> Unit
) {
    val palette = LocalRasitPalette.current
    val shape = RoundedCornerShape(12.dp)
    val todayDate = forecast.current.time.take(10)
    val days = remember(todayDate, forecast.daily) {
        forecast.daily.filter { it.date >= todayDate }.take(10)
            .ifEmpty { forecast.daily.take(10) }
    }
    // Referans ölçek: görünen tüm günlerin (en fazla 10) geçerli min/maks çiftleri.
    // Böylece ilk 7 gün de dahil tüm çubuklar aynı ölçekte karşılaştırılabilir kalır.
    val rangeScale: DailyRangeScale? = ChartMath.dailyRangeScale(days)
    Column(modifier = Modifier.fillMaxWidth()) {
        SectionHeader(
            title = "Günlük",
            meta = if (days.isEmpty()) null else "${days.size} gün"
        )
        Spacer(Modifier.height(8.dp))
        if (days.isEmpty()) {
            Text(
                text = "Günlük tahmin yok.",
                style = MaterialTheme.typography.bodyMedium,
                color = palette.muted
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .border(1.dp, palette.border, shape)
                    .background(palette.surface)
            ) {
                days.forEachIndexed { index, day ->
                    if (index > 0) Hairline()
                    DailyRow(
                        index = index,
                        day = day,
                        settings = settings,
                        rangeScale = rangeScale,
                        onClick = { onDayClick(day.date) }
                    )
                }
            }
        }
    }
}

@Composable
private fun DailyRow(
    index: Int,
    day: DailyPoint,
    settings: Settings,
    rangeScale: DailyRangeScale?,
    onClick: () -> Unit
) {
    val palette = LocalRasitPalette.current
    val label = TimeFormat.dayLabel(index, day.date)
    val shortDate = TimeFormat.formatShortDate(day.date)
    val prob = day.precipitationProbabilityMax ?: 0
    val rangePosition = ChartMath.dailyRangePosition(day, rangeScale)
    val description = buildString {
        append("$label $shortDate")
        append(", en düşük ${Units.formatTemp(day.tempMinC, settings.tempUnit)}")
        append(", en yüksek ${Units.formatTemp(day.tempMaxC, settings.tempUnit)}")
        if (prob >= 10) append(", yağış olasılığı %$prob")
        append(". Detay için dokunun.")
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 54.dp)
            .clickable(
                role = Role.Button,
                onClickLabel = "$label günü detayını aç"
            ) { onClick() }
            .semantics(mergeDescendants = true) { contentDescription = description }
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = palette.text
                    )
                    Text(
                        text = shortDate,
                        style = MaterialTheme.typography.labelSmall.tnum(),
                        color = palette.muted
                    )
                }
                WeatherGlyph(
                    kind = WeatherCodes.glyph(day.weatherCode, isDay = true),
                    modifier = Modifier.size(30.dp),
                    tint = palette.text,
                    accent = palette.accent,
                    warn = palette.warn
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (prob >= 10) "%$prob" else "",
                    style = MaterialTheme.typography.labelMedium.tnum(),
                    color = palette.accent,
                    textAlign = TextAlign.End,
                    modifier = Modifier.widthIn(min = 34.dp)
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = Units.formatTemp(day.tempMinC, settings.tempUnit),
                    style = MaterialTheme.typography.bodyMedium.tnum(),
                    color = palette.muted,
                    textAlign = TextAlign.Start,
                    modifier = Modifier.widthIn(min = 36.dp)
                )
                Spacer(Modifier.width(6.dp))
                DailyRangeBar(
                    position = rangePosition,
                    modifier = Modifier
                        .weight(1f)
                        .height(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = Units.formatTemp(day.tempMaxC, settings.tempUnit),
                    style = MaterialTheme.typography.titleMedium.tnum(),
                    color = palette.text,
                    textAlign = TextAlign.End,
                    modifier = Modifier.widthIn(min = 40.dp)
                )
            }
        }
    }
}

/**
 * Günün en düşük–en yüksek sıcaklığını ortak referans ölçekte gösteren ince
 * yatay aralık çubuğu. Eksik/geçersiz çiftte çubuk alanı boş bırakılır; sıfır aralıkta
 * (min == max) ortada dikey çentik + nokta işareti çizilir.
 */
@Composable
private fun DailyRangeBar(
    position: DailyRangePosition?,
    modifier: Modifier = Modifier
) {
    val palette = LocalRasitPalette.current
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas
        if (position == null) return@Canvas
        val cy = h / 2f
        val trackHeight = 3.dp.toPx().coerceAtMost(h)
        drawRoundRect(
            color = palette.border,
            topLeft = Offset(0f, cy - trackHeight / 2f),
            size = Size(w, trackHeight),
            cornerRadius = CornerRadius(trackHeight / 2f, trackHeight / 2f)
        )
        val startFraction = position.startFraction.coerceIn(0f, 1f)
        val endFraction = position.endFraction.coerceIn(0f, 1f)
        if (position.isZeroRange) {
            val markerRadius = 4.dp.toPx().coerceAtMost(w / 2f)
            val markerX = (((startFraction + endFraction) / 2f) * w)
                .coerceIn(markerRadius, (w - markerRadius).coerceAtLeast(markerRadius))
            val halfTick = (h * 0.32f).coerceAtLeast(2.dp.toPx())
            drawLine(
                color = palette.text,
                start = Offset(markerX, cy - halfTick),
                end = Offset(markerX, cy + halfTick),
                strokeWidth = 1.6.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawCircle(
                color = palette.accent,
                radius = markerRadius - 1.5.dp.toPx().coerceAtLeast(0.5f),
                center = Offset(markerX, cy)
            )
        } else {
            val startX = (startFraction * w).coerceIn(0f, w)
            val endX = (endFraction * w).coerceIn(startX, w)
            val segmentHeight = 5.dp.toPx().coerceAtMost(h)
            val minWidth = 2.dp.toPx().coerceAtMost(w)
            val segmentWidth = (endX - startX).coerceAtLeast(minWidth).coerceAtMost(w)
            val segmentLeft = startX.coerceIn(0f, (w - segmentWidth).coerceAtLeast(0f))
            drawRoundRect(
                color = palette.accent,
                topLeft = Offset(segmentLeft, cy - segmentHeight / 2f),
                size = Size(segmentWidth, segmentHeight),
                cornerRadius = CornerRadius(segmentHeight / 2f, segmentHeight / 2f)
            )
        }
    }
}

@Composable
private fun AttributionFooter(
    settings: Settings,
    fetchedAt: Long,
    utcOffsetSeconds: Int,
    now: Long
) {
    val palette = LocalRasitPalette.current
    val transparency = ForecastTransparency.footerLine(settings, fetchedAt, utcOffsetSeconds, now)
    val transparencyDescription =
        ForecastTransparency.footerDescription(settings, fetchedAt, utcOffsetSeconds, now)
    Column(modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
        Hairline()
        Spacer(Modifier.height(12.dp))
        Text(
            text = transparency,
            style = MaterialTheme.typography.labelSmall.tnum(),
            color = palette.muted,
            softWrap = true,
            modifier = Modifier
                .fillMaxWidth()
                .semantics { contentDescription = transparencyDescription }
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = "Hava verisi: Open-Meteo · CC BY 4.0",
            style = MaterialTheme.typography.labelSmall,
            color = palette.muted,
            softWrap = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = "Rasıt ${BuildConfig.VERSION_NAME}",
            style = MaterialTheme.typography.labelSmall,
            color = palette.muted
        )
    }
}
