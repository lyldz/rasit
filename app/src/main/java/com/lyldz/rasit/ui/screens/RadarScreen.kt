package com.lyldz.rasit.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.rememberSliderState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.lyldz.rasit.data.model.RadarFrame
import com.lyldz.rasit.data.model.RadarTileSource
import com.lyldz.rasit.data.model.SavedCity
import com.lyldz.rasit.radar.RainViewerRadarSource
import com.lyldz.rasit.ui.RadarState
import com.lyldz.rasit.ui.components.EmptyState
import com.lyldz.rasit.ui.components.ErrorState
import com.lyldz.rasit.ui.components.Hairline
import com.lyldz.rasit.ui.components.IconActionButton
import com.lyldz.rasit.ui.components.LineIcon
import com.lyldz.rasit.ui.components.LineIconKind
import com.lyldz.rasit.ui.components.LoadingState
import com.lyldz.rasit.ui.theme.LocalRasitPalette
import com.lyldz.rasit.ui.theme.tnum
import com.lyldz.rasit.util.TimeFormat
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.sources.RasterSource
import org.maplibre.android.style.sources.TileSet
import kotlin.math.roundToInt

@Composable
fun RadarScreen(
    state: RadarState,
    city: SavedCity?,
    tileSource: RadarTileSource,
    onLoad: () -> Unit,
    onRetry: () -> Unit,
    onSelectFrame: (Int) -> Unit,
    onTogglePlay: () -> Unit,
    onAdvance: () -> Unit,
    onPause: () -> Unit
) {
    val palette = LocalRasitPalette.current
    LaunchedEffect(Unit) { onLoad() }
    DisposableEffect(Unit) {
        onDispose { onPause() }
    }
    LaunchedEffect(state.isPlaying, state.frames.size) {
        if (state.isPlaying && state.frames.size > 1) {
            while (isActive) {
                delay(650)
                onAdvance()
            }
        }
    }

    val frame = state.frames.getOrNull(state.selectedIndex)
    Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Yağış Radarı",
                    style = MaterialTheme.typography.titleLarge,
                    color = palette.text
                )
                Text(
                    text = "Son 2 saat · ${tileSource.colorSchemeName} · Maks zoom ${tileSource.maxZoom}",
                    style = MaterialTheme.typography.labelMedium.tnum(),
                    color = palette.muted
                )
            }
            IconActionButton(
                kind = LineIconKind.REFRESH,
                contentDescription = "Radarı yenile",
                onClick = onRetry,
                enabled = !state.isLoading
            )
        }
        Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
            RadarMap(
                frames = state.frames,
                selectedIndex = state.selectedIndex,
                city = city,
                tileSource = tileSource,
                darkTheme = palette.isDark,
                modifier = Modifier.fillMaxSize()
            )

            if (state.isLoading && state.frames.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize().background(palette.background),
                    contentAlignment = Alignment.Center
                ) {
                    LoadingState(message = "Radar görüntüleri yükleniyor")
                }
            }

            if (state.error != null && state.frames.isEmpty() && !state.isLoading) {
                Box(
                    modifier = Modifier.fillMaxSize().background(palette.background),
                    contentAlignment = Alignment.Center
                ) {
                    ErrorState(
                        error = state.error,
                        onRetry = onRetry
                    )
                }
            }

            if (state.frames.isEmpty() && !state.isLoading && state.error == null && state.loadedOnce) {
                Box(
                    modifier = Modifier.fillMaxSize().background(palette.background),
                    contentAlignment = Alignment.Center
                ) {
                    EmptyState(
                        title = "Radar karesi bulunamadı",
                        message = "RainViewer şu an yağış karesi döndürmüyor.",
                        actionText = "Tekrar dene",
                        onAction = onRetry
                    )
                }
            }

            if (state.frames.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(palette.background)
                ) {
                    Hairline()
                    Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)) {
                        if (state.error != null) {
                            Text(
                                text = "Radar yenilenemedi. ${state.error.message}",
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.warn
                            )
                            Spacer(Modifier.height(6.dp))
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconActionButton(
                                kind = if (state.isPlaying) LineIconKind.PAUSE else LineIconKind.PLAY,
                                contentDescription = if (state.isPlaying) "Duraklat" else "Oynat",
                                onClick = onTogglePlay,
                                enabled = state.frames.size > 1,
                                tint = palette.accent
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = frame?.let { TimeFormat.formatRadarDateTime(it.timeSeconds) } ?: "—",
                                        style = MaterialTheme.typography.titleMedium.tnum(),
                                        color = palette.text,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = "${state.selectedIndex + 1}/${state.frames.size}",
                                        style = MaterialTheme.typography.labelMedium.tnum(),
                                        color = palette.muted
                                    )
                                }
                                if (state.frames.size > 1) {
                                    val sliderState = rememberSliderState(
                                        state.selectedIndex.toFloat(),
                                        (state.frames.size - 2).coerceAtLeast(0),
                                        0f..state.frames.lastIndex.toFloat()
                                    )
                                    LaunchedEffect(state.selectedIndex, state.frames.size) {
                                        val target = state.selectedIndex.toFloat()
                                        if (sliderState.value != target) sliderState.value = target
                                    }
                                    Slider(
                                        state = sliderState,
                                        onValueChange = {
                                            sliderState.value = it
                                            onSelectFrame(it.roundToInt())
                                        },
                                        colors = SliderDefaults.colors(
                                            thumbColor = palette.accent,
                                            activeTrackColor = palette.accent,
                                            inactiveTrackColor = palette.border,
                                            activeTickColor = palette.accent,
                                            inactiveTickColor = palette.border
                                        )
                                    )
                                } else {
                                    Spacer(Modifier.height(8.dp))
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Geçmiş",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.muted,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = "Şimdi",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.muted
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            LineIcon(
                                kind = LineIconKind.LOCATION,
                                modifier = Modifier.width(14.dp).height(14.dp),
                                tint = palette.muted
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = tileSource.attribution,
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.muted
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "RainViewer verisi kişisel kullanım içindir; ticari kullanım kapalıdır.",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.muted
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RadarMap(
    frames: List<RadarFrame>,
    selectedIndex: Int,
    city: SavedCity?,
    tileSource: RadarTileSource,
    darkTheme: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val layers = remember { RadarStyleLayers() }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    val mapView = remember {
        MapView(context).apply { onCreate(null) }
    }

    DisposableEffect(lifecycleOwner, mapView) {
        var started = false
        var resumed = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> if (!started) {
                    mapView.onStart()
                    started = true
                }
                Lifecycle.Event.ON_RESUME -> {
                    if (!started) {
                        mapView.onStart()
                        started = true
                    }
                    if (!resumed) {
                        mapView.onResume()
                        resumed = true
                    }
                }
                Lifecycle.Event.ON_PAUSE -> if (resumed) {
                    mapView.onPause()
                    resumed = false
                }
                Lifecycle.Event.ON_STOP -> if (started) {
                    mapView.onStop()
                    started = false
                }
                Lifecycle.Event.ON_DESTROY -> {
                    if (resumed) {
                        mapView.onPause()
                        resumed = false
                    }
                    if (started) {
                        mapView.onStop()
                        started = false
                    }
                    if (!mapView.isDestroyed) mapView.onDestroy()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        val state = lifecycleOwner.lifecycle.currentState
        if (state.isAtLeast(Lifecycle.State.STARTED)) {
            mapView.onStart()
            started = true
            if (state.isAtLeast(Lifecycle.State.RESUMED)) {
                mapView.onResume()
                resumed = true
            }
        }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            if (resumed) mapView.onPause()
            if (started) mapView.onStop()
            if (!mapView.isDestroyed) mapView.onDestroy()
        }
    }

    LaunchedEffect(mapView) {
        mapView.getMapAsync { readyMap ->
            if (mapView.isDestroyed) return@getMapAsync
            readyMap.setMinZoomPreference(2.0)
            readyMap.setMaxZoomPreference(tileSource.maxZoom.toDouble())
            readyMap.uiSettings.apply {
                setAttributionEnabled(true)
                setLogoEnabled(false)
                setCompassEnabled(false)
                setRotateGesturesEnabled(false)
                setTiltGesturesEnabled(false)
            }
            map = readyMap
        }
    }

    LaunchedEffect(map, darkTheme) {
        val readyMap = map ?: return@LaunchedEffect
        style = null
        val styleUrl = if (darkTheme) {
            RainViewerRadarSource.DARK_STYLE_URL
        } else {
            RainViewerRadarSource.PUBLIC_STYLE_URL
        }
        readyMap.setStyle(Style.Builder().fromUri(styleUrl)) { loadedStyle ->
            if (!mapView.isDestroyed) {
                style = loadedStyle
            }
        }
    }

    val targetLat = city?.latitude ?: 39.0
    val targetLon = city?.longitude ?: 35.0
    LaunchedEffect(map, city?.id, targetLat, targetLon) {
        val readyMap = map ?: return@LaunchedEffect
        val zoom = if (city == null) 5.0 else 6.0
        readyMap.cameraPosition = CameraPosition.Builder()
            .target(LatLng(targetLat, targetLon))
            .zoom(zoom)
            .tilt(0.0)
            .bearing(0.0)
            .build()
    }

    LaunchedEffect(style, frames, selectedIndex, tileSource) {
        val loadedStyle = style ?: return@LaunchedEffect
        if (frames.isEmpty()) {
            layers.clear(loadedStyle)
            return@LaunchedEffect
        }
        if (layers.isAttached(loadedStyle, frames)) {
            layers.select(loadedStyle, selectedIndex)
        } else {
            layers.attach(loadedStyle, frames, selectedIndex, tileSource)
        }
    }

    AndroidView(
        factory = { mapView },
        modifier = modifier
    )
}

private class RadarStyleLayers {
    private var attachedStyle: Style? = null
    private var attachedIds: List<String> = emptyList()

    private fun idsOf(frames: List<RadarFrame>): List<String> =
        frames.map { "${it.path}:${it.timeSeconds}" }

    fun isAttached(style: Style, frames: List<RadarFrame>): Boolean =
        attachedStyle === style && attachedIds == idsOf(frames)

    fun attach(
        style: Style,
        frames: List<RadarFrame>,
        selectedIndex: Int,
        tileSource: RadarTileSource
    ) {
        if (attachedStyle === style) {
            removeLayers(style)
        } else {
            attachedIds = emptyList()
        }
        frames.forEachIndexed { index, frame ->
            val tileSet = TileSet("rasit-radar-tiles-$index", tileSource.tileUrlTemplate(frame)).apply {
                attribution = tileSource.attribution
                minZoom = 0f
                maxZoom = tileSource.maxZoom.toFloat()
            }
            val sourceId = "rasit-radar-source-$index"
            val layerId = "rasit-radar-layer-$index"
            style.addSource(RasterSource(sourceId, tileSet, frame.size))
            val layer = RasterLayer(layerId, sourceId).withProperties(
                PropertyFactory.rasterOpacity(0.85f),
                PropertyFactory.rasterFadeDuration(0f),
                PropertyFactory.visibility(if (index == selectedIndex) Property.VISIBLE else Property.NONE)
            )
            style.addLayer(layer)
        }
        attachedStyle = style
        attachedIds = idsOf(frames)
    }

    fun select(style: Style, selectedIndex: Int) {
        for (index in attachedIds.indices) {
            val layer = style.getLayerAs<RasterLayer>("rasit-radar-layer-$index") ?: continue
            layer.setProperties(
                PropertyFactory.visibility(if (index == selectedIndex) Property.VISIBLE else Property.NONE)
            )
        }
    }

    fun clear(style: Style) {
        if (attachedStyle === style) {
            removeLayers(style)
        }
        attachedStyle = null
        attachedIds = emptyList()
    }

    private fun removeLayers(style: Style) {
        for (index in attachedIds.indices) {
            style.removeLayer("rasit-radar-layer-$index")
            style.removeSource("rasit-radar-source-$index")
        }
        attachedIds = emptyList()
    }
}
