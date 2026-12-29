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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lyldz.rasit.data.model.Settings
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
fun RasitApp(viewModel: RasitViewModel) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    RasitTheme(themeMode = settings.theme) {
        AppScaffold(viewModel = viewModel, settings = settings)
    }
}

@Composable
private fun AppScaffold(viewModel: RasitViewModel, settings: Settings) {
    val palette = LocalRasitPalette.current
    val reduced = LocalReducedMotion.current
    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }

    val home by viewModel.home.collectAsStateWithLifecycle()
    val cities by viewModel.cities.collectAsStateWithLifecycle()
    val selectedId by viewModel.selectedCityId.collectAsStateWithLifecycle()
    val initialized by viewModel.initialized.collectAsStateWithLifecycle()
    val search by viewModel.search.collectAsStateWithLifecycle()
    val radar by viewModel.radar.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    val updateResumeTick by viewModel.updateResumeTick.collectAsStateWithLifecycle()
    val locationBusy by viewModel.locationBusy.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(message) {
        val current = message
        if (current != null) {
            snackbarHostState.showSnackbar(current)
            viewModel.consumeMessage()
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        // UpdateSection LazyColumn içinde dispose olabildiği için kurulum/izin dönüşü burada ele alınır.
        viewModel.onUpdateResume()
        viewModel.refreshIfStale()
    }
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
                            Tab.HOME -> HomeScreen(
                                state = home,
                                settings = settings,
                                cities = cities,
                                selectedCityId = selectedId,
                                onRefresh = { viewModel.refreshHome() },
                                onSelectCity = { viewModel.selectCity(it) },
                                onOpenCities = { tab = Tab.CITIES },
                                onOpenSettings = { tab = Tab.SETTINGS },
                                initialized = initialized,
                                wideContent = wideHome
                            )
                            Tab.RADAR -> RadarScreen(
                                state = radar,
                                city = home.city ?: cities.firstOrNull { it.id == selectedId } ?: cities.firstOrNull(),
                                tileSource = viewModel.radarTileSource,
                                onLoad = { viewModel.loadRadar() },
                                onRetry = { viewModel.loadRadar(force = true) },
                                onSelectFrame = { viewModel.selectRadarFrame(it) },
                                onTogglePlay = { viewModel.toggleRadarPlayback() },
                                onAdvance = { viewModel.advanceRadarFrame() },
                                onPause = { viewModel.pauseRadar() }
                            )
                            Tab.CITIES -> CitiesScreen(
                                cities = cities,
                                selectedCityId = selectedId,
                                search = search,
                                locationBusy = locationBusy,
                                geoEnabled = settings.geoEnabled,
                                onQueryChange = { viewModel.onSearchQueryChange(it) },
                                onAddCity = { viewModel.addCity(it) },
                                onSelectCity = {
                                    viewModel.selectCity(it.id)
                                    tab = Tab.HOME
                                },
                                onDeleteCity = { viewModel.removeCity(it) },
                                onMoveCity = { city, delta -> viewModel.moveCity(city.id, delta) },
                                onUseLocation = { viewModel.useCurrentLocation() },
                                onLocationDenied = { viewModel.onLocationPermissionDenied() },
                                onOpenSettings = { tab = Tab.SETTINGS }
                            )
                            Tab.SETTINGS -> SettingsScreen(
                                settings = settings,
                                onUpdate = { viewModel.updateSettings(it) },
                                onLiveRefresh = { viewModel.syncLiveNotification() },
                                updateState = updateState,
                                updateResumeTick = updateResumeTick,
                                onCheckUpdates = { viewModel.checkForUpdates() },
                                onDownloadUpdate = { viewModel.startUpdateDownload(it) },
                                onCancelUpdateDownload = { viewModel.cancelUpdateDownload() },
                                onInstallReady = { viewModel.installReadyUpdate() }
                            )
                        }
                    }
                }
            }
        }
    }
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
