package com.lyldz.rasit.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lyldz.rasit.alerts.NotificationDeepLink
import com.lyldz.rasit.alerts.NotificationDestination
import com.lyldz.rasit.ui.components.Hairline
import com.lyldz.rasit.ui.components.LineIcon
import com.lyldz.rasit.ui.components.LineIconKind
import com.lyldz.rasit.ui.screens.CitiesScreen
import com.lyldz.rasit.ui.screens.HomeScreen
import com.lyldz.rasit.ui.screens.OnboardingScreen
import com.lyldz.rasit.ui.screens.RadarScreen
import com.lyldz.rasit.ui.screens.SettingsScreen
import com.lyldz.rasit.ui.theme.LocalRasitPalette
import com.lyldz.rasit.ui.theme.LocalReducedMotion
import com.lyldz.rasit.ui.theme.RasitTheme

enum class Tab(val label: String, val icon: LineIconKind) {
    HOME("Ana Sayfa", LineIconKind.HOME),
    RADAR("Radar", LineIconKind.RADAR),
    CITIES("Şehirler", LineIconKind.CITIES),
    SETTINGS("Ayarlar", LineIconKind.SETTINGS)
}

@Composable
fun RasitApp(
    homeViewModel: HomeViewModel,
    radarViewModel: RadarViewModel,
    citiesViewModel: CitiesViewModel,
    settingsViewModel: SettingsViewModel,
    pendingNotification: NotificationDestination? = null,
    onNotificationConsumed: () -> Unit = {}
) {
    val settings by settingsViewModel.settings.collectAsStateWithLifecycle()
    val settingsLoaded by settingsViewModel.settingsLoaded.collectAsStateWithLifecycle()
    val homeMessage by homeViewModel.message.collectAsStateWithLifecycle()
    val citiesMessage by citiesViewModel.message.collectAsStateWithLifecycle()
    val cities by citiesViewModel.cities.collectAsStateWithLifecycle()
    val citiesLoaded by citiesViewModel.citiesLoaded.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    // "Tanıtımı yeniden gör" (Ayarlar) için; ilk açılış `settings.onboardingCompleted` ile yönetilir.
    var showOnboarding by rememberSaveable { mutableStateOf(false) }
    // Sekme durumu AppScaffold'un üstünde tutulur: onboarding "Tanıtımı yeniden gör" ile
    // açıldığında AppScaffold kompozisyondan çıkar; kapanınca kullanıcı aynı sekmeye döner.
    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
    val onboardingNeeded = !settings.onboardingCompleted || showOnboarding
    LaunchedEffect(
        pendingNotification,
        settingsLoaded,
        onboardingNeeded,
        citiesLoaded,
        cities
    ) {
        val destination = pendingNotification ?: return@LaunchedEffect
        // Splash veya onboarding sürerken isteği bırakma: iskelet görününce uygula.
        if (!settingsLoaded || onboardingNeeded) return@LaunchedEffect
        if (destination.cityKey != null) {
            // Soğuk açılışta kayıtlı şehirler henüz okunmadıysa gelince tekrar dene.
            if (!citiesLoaded) return@LaunchedEffect
            val matched = NotificationDeepLink.resolveCity(cities, destination.cityKey)
            if (matched != null) citiesViewModel.selectCity(matched.id)
        }
        tab = destination.tab
        onNotificationConsumed()
    }
    LaunchedEffect(homeMessage) {
        val current = homeMessage
        if (current != null) {
            snackbarHostState.showSnackbar(current)
            homeViewModel.consumeMessage()
        }
    }
    LaunchedEffect(citiesMessage) {
        val current = citiesMessage
        if (current != null) {
            snackbarHostState.showSnackbar(current)
            citiesViewModel.consumeMessage()
        }
    }
    RasitTheme(themeMode = settings.theme) {
        val palette = LocalRasitPalette.current
        when {
            // DataStore'dan ilk gerçek ayarlar gelene kadar nötr tema zemini: her açılışta
            // bir an onboarding görünmesini (flicker) engeller; `Settings()` varsayılanı
            // `onboardingCompleted = false` olduğu için bu bekleme şart.
            !settingsLoaded -> Box(modifier = Modifier.fillMaxSize().background(palette.background))
            onboardingNeeded -> OnboardingScreen(
                onFinish = {
                    showOnboarding = false
                    settingsViewModel.updateSettings { it.copy(onboardingCompleted = true) }
                    homeViewModel.refreshIfStale()
                },
                onUseLocation = { homeViewModel.useCurrentLocation() }
            )
            else -> AppScaffold(
                homeViewModel = homeViewModel,
                radarViewModel = radarViewModel,
                citiesViewModel = citiesViewModel,
                settingsViewModel = settingsViewModel,
                snackbarHostState = snackbarHostState,
                tab = tab,
                onSelectTab = { tab = it },
                onReopenOnboarding = { showOnboarding = true }
            )
        }
    }
}

@Composable
private fun AppScaffold(
    homeViewModel: HomeViewModel,
    radarViewModel: RadarViewModel,
    citiesViewModel: CitiesViewModel,
    settingsViewModel: SettingsViewModel,
    snackbarHostState: SnackbarHostState,
    tab: Tab,
    onSelectTab: (Tab) -> Unit,
    onReopenOnboarding: () -> Unit
) {
    val palette = LocalRasitPalette.current
    val reduced = LocalReducedMotion.current
    BackHandler(enabled = tab != Tab.HOME) {
        onSelectTab(Tab.HOME)
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize().background(palette.background)) {
        val expanded = maxWidth >= 720.dp
        val wideHome = maxWidth >= 1000.dp
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = palette.background,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = {
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            },
            bottomBar = {
                if (!expanded) {
                    RasitBottomBar(selected = tab, onSelect = onSelectTab)
                }
            }
        ) { innerPadding ->
            Row(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                if (expanded) {
                    RasitRail(selected = tab, onSelect = onSelectTab)
                    Box(
                        modifier = Modifier
                            .width(1.dp)
                            .fillMaxHeight()
                            .background(palette.border)
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .then(if (expanded) Modifier.navigationBarsPadding() else Modifier)
                ) {
                    AnimatedContent(
                        targetState = tab,
                        transitionSpec = {
                            val enterDuration = if (reduced) 0 else 180
                            val exitDuration = if (reduced) 0 else 120
                            fadeIn(tween(enterDuration)) togetherWith fadeOut(tween(exitDuration))
                        },
                        label = "tab-content"
                    ) { targetTab ->
                        when (targetTab) {
                            Tab.HOME -> HomeRoute(
                                homeViewModel = homeViewModel,
                                citiesViewModel = citiesViewModel,
                                onOpenCities = { onSelectTab(Tab.CITIES) },
                                onOpenSettings = { onSelectTab(Tab.SETTINGS) },
                                onOpenRadar = { onSelectTab(Tab.RADAR) },
                                wideContent = wideHome
                            )
                            Tab.RADAR -> RadarRoute(radarViewModel, homeViewModel)
                            Tab.CITIES -> CitiesRoute(
                                citiesViewModel = citiesViewModel,
                                homeViewModel = homeViewModel,
                                onCitySelected = { onSelectTab(Tab.HOME) },
                                onOpenSettings = { onSelectTab(Tab.SETTINGS) }
                            )
                            Tab.SETTINGS -> SettingsRoute(
                                settingsViewModel = settingsViewModel,
                                onLiveRefresh = homeViewModel::syncLiveNotification,
                                onReopenOnboarding = onReopenOnboarding
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Ana Sayfa rotası yalnızca kendi HomeViewModel state'ini toplar. */
@Composable
private fun HomeRoute(
    homeViewModel: HomeViewModel,
    citiesViewModel: CitiesViewModel,
    onOpenCities: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenRadar: () -> Unit,
    wideContent: Boolean
) {
    val home by homeViewModel.home.collectAsStateWithLifecycle()
    val settings by homeViewModel.settings.collectAsStateWithLifecycle()
    val cities by homeViewModel.cities.collectAsStateWithLifecycle()
    val selectedId by homeViewModel.selectedCityId.collectAsStateWithLifecycle()
    val initialized by homeViewModel.initialized.collectAsStateWithLifecycle()
    val cityCaches by homeViewModel.cityCaches.collectAsStateWithLifecycle()
    HomeScreen(
        state = home,
        settings = settings,
        cities = cities,
        selectedCityId = selectedId,
        onRefresh = { homeViewModel.refreshHome() },
        onSelectCity = citiesViewModel::selectCity,
        onOpenCities = onOpenCities,
        onOpenSettings = onOpenSettings,
        initialized = initialized,
        wideContent = wideContent,
        cityCaches = cityCaches,
        onOpenRadar = onOpenRadar
    )
}

/**
 * Radar rotası kendi RadarViewModel state'ini ve Issue #9 ortak `RainSignal`
 * sonucunu toplar; bağlam satırı radar ekranına ayrı bir prop olarak geçer.
 */
@Composable
private fun RadarRoute(radarViewModel: RadarViewModel, homeViewModel: HomeViewModel) {
    val state by radarViewModel.radar.collectAsStateWithLifecycle()
    val city by radarViewModel.city.collectAsStateWithLifecycle()
    val rainSignal by homeViewModel.rainSignal.collectAsStateWithLifecycle()
    RadarScreen(
        state = state,
        city = city,
        tileSource = radarViewModel.tileSource,
        onLoad = { radarViewModel.loadRadar() },
        onRetry = { radarViewModel.loadRadar(force = true) },
        onSelectFrame = radarViewModel::selectRadarFrame,
        onTogglePlay = radarViewModel::toggleRadarPlayback,
        onAdvance = radarViewModel::advanceRadarFrame,
        onPause = radarViewModel::pauseRadar,
        rainSignal = rainSignal
    )
}

/**
 * Şehirler rotası kendi CitiesViewModel state'ini toplar; GPS isteği HomeViewModel'de
 * olduğu için yalnız locationBusy ve iki callback HomeViewModel'dan alınır.
 */
@Composable
private fun CitiesRoute(
    citiesViewModel: CitiesViewModel,
    homeViewModel: HomeViewModel,
    onCitySelected: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val cities by citiesViewModel.cities.collectAsStateWithLifecycle()
    val selectedId by citiesViewModel.selectedCityId.collectAsStateWithLifecycle()
    val search by citiesViewModel.search.collectAsStateWithLifecycle()
    val locationBusy by homeViewModel.locationBusy.collectAsStateWithLifecycle()
    val geoEnabled by citiesViewModel.geoEnabled.collectAsStateWithLifecycle()
    val homeSettings by homeViewModel.settings.collectAsStateWithLifecycle()
    val summaries by citiesViewModel.summaries.collectAsStateWithLifecycle()
    val summariesLoading by citiesViewModel.summariesLoading.collectAsStateWithLifecycle()
    val summariesError by citiesViewModel.summariesError.collectAsStateWithLifecycle()
    CitiesScreen(
        cities = cities,
        selectedCityId = selectedId,
        search = search,
        locationBusy = locationBusy,
        geoEnabled = geoEnabled,
        onQueryChange = citiesViewModel::onSearchQueryChange,
        onAddCity = citiesViewModel::addCity,
        onSelectCity = {
            citiesViewModel.selectCity(it.id)
            onCitySelected()
        },
        onDeleteCity = citiesViewModel::removeCity,
        onMoveCity = { city, delta -> citiesViewModel.moveCity(city.id, delta) },
        onUseLocation = homeViewModel::useCurrentLocation,
        onLocationDenied = homeViewModel::onLocationPermissionDenied,
        onOpenSettings = onOpenSettings,
        summaries = summaries,
        summariesLoading = summariesLoading,
        summariesError = summariesError,
        onRefreshSummaries = citiesViewModel::refreshSummaries,
        tempUnit = homeSettings.tempUnit
    )
}

/** Ayarlar rotası yalnızca kendi SettingsViewModel state'ini toplar. */
@Composable
private fun SettingsRoute(
    settingsViewModel: SettingsViewModel,
    onLiveRefresh: () -> Unit,
    onReopenOnboarding: () -> Unit
) {
    val settings by settingsViewModel.settings.collectAsStateWithLifecycle()
    val updateState by settingsViewModel.updateState.collectAsStateWithLifecycle()
    val updateResumeTick by settingsViewModel.updateResumeTick.collectAsStateWithLifecycle()
    val serverTestState by settingsViewModel.serverTestState.collectAsStateWithLifecycle()
    SettingsScreen(
        settings = settings,
        onUpdate = settingsViewModel::updateSettings,
        onLiveRefresh = onLiveRefresh,
        updateState = updateState,
        updateResumeTick = updateResumeTick,
        onCheckUpdates = settingsViewModel::checkForUpdates,
        onDownloadUpdate = settingsViewModel::startUpdateDownload,
        onCancelUpdateDownload = settingsViewModel::cancelUpdateDownload,
        onInstallReady = settingsViewModel::installReadyUpdate,
        serverTestState = serverTestState,
        onTestServer = settingsViewModel::testServer,
        onResetServerTest = settingsViewModel::resetServerTest,
        onReopenOnboarding = onReopenOnboarding
    )
}

/**
 * Alt gezinme çubuğu. Seçili öğe: `surface` kapsül içinde ikon + altında 3 dp `accent`
 * gösterge çubuğu + `accent` etiket; seçili olmayanlar `muted`. Kapsül `surface` (#E6E4DC)
 * arka planla düşük kontrast olduğundan seçimi asıl accent çubuk ve renk taşır.
 * Etiketler 2 satıra kadar sarar; %200 fontta taşma/kesilme olmaz, 48 dp hedef korunur.
 */
@Composable
internal fun RasitBottomBar(selected: Tab, onSelect: (Tab) -> Unit) {
    val palette = LocalRasitPalette.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(palette.background)
            .navigationBarsPadding()
    ) {
        Hairline()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Tab.values().forEach { item ->
                val isSelected = item == selected
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 56.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .selectable(
                            selected = isSelected,
                            onClick = { onSelect(item) },
                            role = Role.Tab
                        )
                        .padding(horizontal = 2.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    NavItemIconCapsule(
                        icon = item.icon,
                        selected = isSelected,
                        tint = if (isSelected) palette.accent else palette.muted
                    )
                    Spacer(Modifier.height(3.dp))
                    Box(
                        modifier = Modifier
                            .width(18.dp)
                            .height(3.dp)
                            .clip(RoundedCornerShape(1.5.dp))
                            .background(if (isSelected) palette.accent else Color.Transparent)
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = item.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isSelected) palette.accent else palette.muted,
                        maxLines = 2,
                        textAlign = TextAlign.Center,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/**
 * Geniş ekran rayı: alt çubukla aynı seçim dili (surface kapsül + 3 dp accent çubuk).
 * %200 font ve kısa ekranlarda taşmamak için dikey kaydırılabilir.
 */
@Composable
internal fun RasitRail(selected: Tab, onSelect: (Tab) -> Unit) {
    val palette = LocalRasitPalette.current
    // %150+ fontta rayı biraz genişlet: "Şehirler"/"Ayarlar" tek kelime olduğu için
    // 88 dp içinde kelime ortasından kırılıyordu; 112 dp'de tek satıra sığar.
    val fontScale = LocalDensity.current.fontScale
    val railWidth = if (fontScale >= 1.5f) 112.dp else 88.dp
    Column(
        modifier = Modifier
            .fillMaxHeight()
            .width(railWidth)
            .background(palette.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "Rasıt",
            style = MaterialTheme.typography.titleMedium,
            color = palette.text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(20.dp))
        Tab.values().forEach { item ->
            val isSelected = item == selected
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp)
                    .padding(vertical = 3.dp)
                    .heightIn(min = 56.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .selectable(
                        selected = isSelected,
                        onClick = { onSelect(item) },
                        role = Role.Tab
                    )
                    .padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                NavItemIconCapsule(
                    icon = item.icon,
                    selected = isSelected,
                    tint = if (isSelected) palette.accent else palette.muted
                )
                Spacer(Modifier.height(3.dp))
                Box(
                    modifier = Modifier
                        .width(18.dp)
                        .height(3.dp)
                        .clip(RoundedCornerShape(1.5.dp))
                        .background(if (isSelected) palette.accent else Color.Transparent)
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = item.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isSelected) palette.accent else palette.muted,
                    maxLines = 2,
                    textAlign = TextAlign.Center,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/** Seçili gezinme öğesinin `surface` kapsülü içindeki ikonu. */
@Composable
private fun NavItemIconCapsule(icon: LineIconKind, selected: Boolean, tint: Color) {
    val palette = LocalRasitPalette.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) palette.surface else Color.Transparent)
            .padding(horizontal = 14.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        LineIcon(
            kind = icon,
            modifier = Modifier.size(22.dp),
            tint = tint
        )
    }
}
