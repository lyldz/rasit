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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lyldz.rasit.ui.components.Hairline
import com.lyldz.rasit.ui.components.LineIcon
import com.lyldz.rasit.ui.components.LineIconKind
import com.lyldz.rasit.ui.screens.CitiesScreen
import com.lyldz.rasit.ui.screens.HomeScreen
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
    settingsViewModel: SettingsViewModel
) {
    val settings by settingsViewModel.settings.collectAsStateWithLifecycle()
    val homeMessage by homeViewModel.message.collectAsStateWithLifecycle()
    val citiesMessage by citiesViewModel.message.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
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
        AppScaffold(
            homeViewModel = homeViewModel,
            radarViewModel = radarViewModel,
            citiesViewModel = citiesViewModel,
            settingsViewModel = settingsViewModel,
            snackbarHostState = snackbarHostState
        )
    }
}

@Composable
private fun AppScaffold(
    homeViewModel: HomeViewModel,
    radarViewModel: RadarViewModel,
    citiesViewModel: CitiesViewModel,
    settingsViewModel: SettingsViewModel,
    snackbarHostState: SnackbarHostState
) {
    val palette = LocalRasitPalette.current
    val reduced = LocalReducedMotion.current
    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
    BackHandler(enabled = tab != Tab.HOME) {
        tab = Tab.HOME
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
                    RasitBottomBar(selected = tab, onSelect = { tab = it })
                }
            }
        ) { innerPadding ->
            Row(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                if (expanded) {
                    RasitRail(selected = tab, onSelect = { tab = it })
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
                                onOpenCities = { tab = Tab.CITIES },
                                onOpenSettings = { tab = Tab.SETTINGS },
                                wideContent = wideHome
                            )
                            Tab.RADAR -> RadarRoute(radarViewModel, homeViewModel)
                            Tab.CITIES -> CitiesRoute(
                                citiesViewModel = citiesViewModel,
                                homeViewModel = homeViewModel,
                                onCitySelected = { tab = Tab.HOME },
                                onOpenSettings = { tab = Tab.SETTINGS }
                            )
                            Tab.SETTINGS -> SettingsRoute(
                                settingsViewModel = settingsViewModel,
                                onLiveRefresh = homeViewModel::syncLiveNotification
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
    wideContent: Boolean
) {
    val home by homeViewModel.home.collectAsStateWithLifecycle()
    val settings by homeViewModel.settings.collectAsStateWithLifecycle()
    val cities by homeViewModel.cities.collectAsStateWithLifecycle()
    val selectedId by homeViewModel.selectedCityId.collectAsStateWithLifecycle()
    val initialized by homeViewModel.initialized.collectAsStateWithLifecycle()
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
        wideContent = wideContent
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
        onOpenSettings = onOpenSettings
    )
}

/** Ayarlar rotası yalnızca kendi SettingsViewModel state'ini toplar. */
@Composable
private fun SettingsRoute(
    settingsViewModel: SettingsViewModel,
    onLiveRefresh: () -> Unit
) {
    val settings by settingsViewModel.settings.collectAsStateWithLifecycle()
    val updateState by settingsViewModel.updateState.collectAsStateWithLifecycle()
    val updateResumeTick by settingsViewModel.updateResumeTick.collectAsStateWithLifecycle()
    SettingsScreen(
        settings = settings,
        onUpdate = settingsViewModel::updateSettings,
        onLiveRefresh = onLiveRefresh,
        updateState = updateState,
        updateResumeTick = updateResumeTick,
        onCheckUpdates = settingsViewModel::checkForUpdates,
        onDownloadUpdate = settingsViewModel::startUpdateDownload,
        onCancelUpdateDownload = settingsViewModel::cancelUpdateDownload,
        onInstallReady = settingsViewModel::installReadyUpdate
    )
}

@Composable
private fun RasitBottomBar(selected: Tab, onSelect: (Tab) -> Unit) {
    val palette = LocalRasitPalette.current
    Column(modifier = Modifier.fillMaxWidth().background(palette.background)) {
        Hairline()
        NavigationBar(
            containerColor = palette.background,
            tonalElevation = 0.dp
        ) {
            Tab.values().forEach { item ->
                val isSelected = item == selected
                NavigationBarItem(
                    selected = isSelected,
                    onClick = { onSelect(item) },
                    icon = {
                        LineIcon(
                            kind = item.icon,
                            modifier = Modifier.size(22.dp),
                            tint = if (isSelected) palette.accent else palette.muted
                        )
                    },
                    label = {
                        Text(
                            text = item.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isSelected) palette.accent else palette.muted,
                            maxLines = 1
                        )
                    },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = palette.accent,
                        selectedTextColor = palette.accent,
                        unselectedIconColor = palette.muted,
                        unselectedTextColor = palette.muted,
                        indicatorColor = palette.surface
                    )
                )
            }
        }
    }
}

@Composable
private fun RasitRail(selected: Tab, onSelect: (Tab) -> Unit) {
    val palette = LocalRasitPalette.current
    Column(
        modifier = Modifier
            .fillMaxHeight()
            .width(88.dp)
            .background(palette.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "Rasıt",
            style = MaterialTheme.typography.titleMedium,
            color = palette.text
        )
        Spacer(Modifier.height(24.dp))
        Tab.values().forEach { item ->
            val isSelected = item == selected
            val shape = RoundedCornerShape(12.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp)
                    .padding(vertical = 4.dp)
                    .heightIn(min = 64.dp)
                    .clip(shape)
                    .background(if (isSelected) palette.surface else Color.Transparent)
                    .selectable(
                        selected = isSelected,
                        onClick = { onSelect(item) },
                        role = Role.Tab
                    )
                    .padding(vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                LineIcon(
                    kind = item.icon,
                    modifier = Modifier.size(22.dp),
                    tint = if (isSelected) palette.accent else palette.muted
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = item.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isSelected) palette.accent else palette.muted,
                    maxLines = 1
                )
            }
        }
    }
}
