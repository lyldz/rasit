package com.lyldz.rasit.ui.screens

import android.content.ComponentCallbacks2
import android.content.res.Configuration
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.lyldz.rasit.alerts.RainSignal
import com.lyldz.rasit.data.model.RadarFrame
import com.lyldz.rasit.data.model.RadarTileSource
import com.lyldz.rasit.data.model.SavedCity
import com.lyldz.rasit.data.model.WeatherError
import com.lyldz.rasit.radar.MapLibreBootstrap
import com.lyldz.rasit.radar.RadarContextPolicy
import com.lyldz.rasit.radar.RadarError
import com.lyldz.rasit.radar.RadarErrorUi
import com.lyldz.rasit.radar.RadarLegend
import com.lyldz.rasit.radar.RadarMemoryPolicy
import com.lyldz.rasit.radar.RadarOverlay
import com.lyldz.rasit.radar.RadarPlaybackPolicy
import com.lyldz.rasit.radar.RadarSourceIds
import com.lyldz.rasit.radar.RadarTileErrorPolicy
import com.lyldz.rasit.radar.RadarTileEvent
import com.lyldz.rasit.radar.RadarUiPolicy
import com.lyldz.rasit.radar.RainViewerRadarSource
import com.lyldz.rasit.radar.toUi
import com.lyldz.rasit.ui.RadarState
import com.lyldz.rasit.ui.components.EmptyState
import com.lyldz.rasit.ui.components.ErrorState
import com.lyldz.rasit.ui.components.Hairline
import com.lyldz.rasit.ui.components.IconActionButton
import com.lyldz.rasit.ui.components.LineIcon
import com.lyldz.rasit.ui.components.LineIconKind
import com.lyldz.rasit.ui.components.LoadingState
import com.lyldz.rasit.ui.theme.LocalRasitPalette
import com.lyldz.rasit.ui.theme.LocalReducedMotion
import com.lyldz.rasit.ui.theme.tnum
import com.lyldz.rasit.util.TimeFormat
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.RasterLayer
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.RasterSource
import org.maplibre.android.style.sources.TileSet
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

private const val STYLE_LOAD_TIMEOUT_MS = 15_000L
private const val MAP_READY_TIMEOUT_MS = 15_000L
private const val PLAYBACK_STEP_MS = 650L
private const val RELATIVE_TIME_TICK_MS = 30_000L
private const val PANEL_MAX_HEIGHT_FRACTION = 0.5f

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
    onPause: () -> Unit,
    rainSignal: RainSignal? = null
) {
    val palette = LocalRasitPalette.current
    val reducedMotion = LocalReducedMotion.current
    val currentOnAdvance by rememberUpdatedState(onAdvance)
    var mapAttempt by remember { mutableIntStateOf(0) }
    var mapError by remember { mutableStateOf<WeatherError?>(null) }
    var tileError by remember { mutableStateOf(false) }
    var tileRetryRequest by remember { mutableIntStateOf(0) }
    var focusRequest by remember { mutableIntStateOf(0) }

    // Göreli zaman etiketi cihaz saati ilerledikçe de doğru kalsın diye düşük maliyetli
    // 30 saniyelik saat tiki; kare değişiminde ayrıca recomposition ile güncellenir.
    val nowEpochMs by produceState(initialValue = System.currentTimeMillis()) {
        while (isActive) {
            delay(RELATIVE_TIME_TICK_MS)
            value = System.currentTimeMillis()
        }
    }

    LaunchedEffect(Unit) { onLoad() }
    DisposableEffect(Unit) {
        onDispose { onPause() }
    }
    val canPlay = RadarPlaybackPolicy.canPlay(state.frames.size)
    LaunchedEffect(state.isPlaying, canPlay) {
        if (state.isPlaying && canPlay) {
            while (isActive) {
                delay(PLAYBACK_STEP_MS)
                currentOnAdvance()
            }
        }
    }

    val retryData: () -> Unit = {
        tileError = false
        onRetry()
    }
    val retryTiles: () -> Unit = {
        tileError = false
        tileRetryRequest += 1
        onRetry()
    }
    val retryMapAndData: () -> Unit = {
        mapError = null
        tileError = false
        mapAttempt += 1
        onRetry()
    }

    val radarError: RadarError? = state.radarError ?: state.error?.let(RadarError::fromWeatherError)
    val errorUi: RadarErrorUi? = radarError?.toUi(nowEpochMs)
    val focusTarget = RadarPlaybackPolicy.focusTarget(city)
    val rainContext = RadarContextPolicy.rainSummary(rainSignal, nowEpochMs)
    val overlay = RadarUiPolicy.overlay(
        mapError = mapError,
        apiError = state.error,
        isLoading = state.isLoading,
        frameCount = state.frames.size,
        loadedOnce = state.loadedOnce
    )

    BoxWithConstraints(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
        val panelMaxHeight = maxHeight * PANEL_MAX_HEIGHT_FRACTION

        Column(modifier = Modifier.fillMaxSize()) {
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
                Spacer(Modifier.width(8.dp))
                IconActionButton(
                    kind = LineIconKind.REFRESH,
                    contentDescription = "Radarı yenile",
                    onClick = { if (mapError != null) retryMapAndData() else retryData() },
                    enabled = !state.isLoading
                )
            }

            // Geçmiş radar zaman çizelgesinden ayrı, kısa Open-Meteo tahmin bağlam satırı.
            // Veri yoksa veya sinyal bayatsa hiç gösterilmez.
            if (rainContext != null) {
                Text(
                    text = rainContext,
                    style = MaterialTheme.typography.labelMedium.tnum(),
                    color = palette.muted,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 20.dp, bottom = 8.dp)
                )
            }

            Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                // MapView yalnızca harita hatasından sonra "Tekrar dene" ile (mapAttempt)
                // yeniden kurulur. Kare seçimi/yenileme yalnızca stil katmanlarını günceller.
                key(mapAttempt) {
                    RadarMap(
                        frames = state.frames,
                        selectedIndex = state.selectedIndex,
                        city = city,
                        tileSource = tileSource,
                        darkTheme = palette.isDark,
                        reducedMotion = reducedMotion,
                        focusRequest = focusRequest,
                        tileRetryRequest = tileRetryRequest,
                        onError = { error -> mapError = error },
                        onTileError = { tileError = true },
                        modifier = Modifier.fillMaxSize()
                    )
                }

                when (overlay) {
                    RadarOverlay.LOADING -> {
                        Box(
                            modifier = Modifier.fillMaxSize().background(palette.background),
                            contentAlignment = Alignment.Center
                        ) {
                            LoadingState(
                                message = "Radar görüntüleri yükleniyor",
                                modifier = Modifier.verticalScroll(rememberScrollState())
                            )
                        }
                    }
                    RadarOverlay.MAP_ERROR -> {
                        Box(
                            modifier = Modifier.fillMaxSize().background(palette.background),
                            contentAlignment = Alignment.Center
                        ) {
                            ErrorState(
                                error = mapError ?: WeatherError.MapLoad,
                                onRetry = retryMapAndData,
                                title = RadarUiPolicy.mapErrorTitle(mapError),
                                modifier = Modifier.verticalScroll(rememberScrollState())
                            )
                        }
                    }
                    RadarOverlay.API_ERROR -> {
                        val apiUi = errorUi ?: RadarError.Network.toUi(nowEpochMs)
                        Box(
                            modifier = Modifier.fillMaxSize().background(palette.background),
                            contentAlignment = Alignment.Center
                        ) {
                            ErrorState(
                                error = state.error ?: WeatherError.Network,
                                onRetry = retryData,
                                title = apiUi.title,
                                message = apiUi.message,
                                modifier = Modifier.verticalScroll(rememberScrollState())
                            )
                        }
                    }
                    RadarOverlay.EMPTY -> {
                        Box(
                            modifier = Modifier.fillMaxSize().background(palette.background),
                            contentAlignment = Alignment.Center
                        ) {
                            EmptyState(
                                title = "Radar karesi bulunamadı",
                                message = "Şu an gösterilecek radar karesi yok. Daha sonra tekrar deneyin.",
                                actionText = errorUi?.actionLabel ?: "Tekrar dene",
                                onAction = retryData,
                                modifier = Modifier.verticalScroll(rememberScrollState())
                            )
                        }
                    }
                    RadarOverlay.NONE -> Unit
                }

                if (focusTarget != null && overlay == RadarOverlay.NONE) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(12.dp)
                            .clip(CircleShape)
                            .background(palette.surface)
                            .border(1.dp, palette.border, CircleShape)
                    ) {
                        IconActionButton(
                            kind = LineIconKind.LOCATION,
                            contentDescription = RadarPlaybackPolicy.FOCUS_LOCATION_DESCRIPTION,
                            onClick = { focusRequest += 1 },
                            tint = palette.accent
                        )
                    }
                }
            }

            // Alt kontrol paneli haritanın üstüne binmez; harita görünür alanını ortalar.
            if (state.frames.isNotEmpty() && overlay != RadarOverlay.MAP_ERROR) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = panelMaxHeight)
                        .background(palette.background)
                ) {
                    Hairline()
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp, vertical = 10.dp)
                    ) {
                        if (tileError) {
                            RadarWarningBanner(
                                title = RadarTileErrorPolicy.TITLE,
                                message = RadarTileErrorPolicy.MESSAGE,
                                actionLabel = RadarTileErrorPolicy.ACTION_LABEL,
                                onRetry = retryTiles
                            )
                            Spacer(Modifier.height(8.dp))
                        }
                        if (state.error != null && errorUi != null) {
                            RadarWarningBanner(
                                title = errorUi.title,
                                message = errorUi.message + " Son geçerli radar görüntüsü korunuyor.",
                                actionLabel = errorUi.actionLabel,
                                onRetry = retryData
                            )
                            Spacer(Modifier.height(8.dp))
                        }

                        RadarTimeline(
                            frames = state.frames,
                            selectedIndex = state.selectedIndex,
                            isPlaying = state.isPlaying,
                            nowEpochMs = nowEpochMs,
                            onTogglePlay = onTogglePlay,
                            onSelectFrame = onSelectFrame,
                            onPause = onPause
                        )

                        Spacer(Modifier.height(8.dp))
                        RadarIntensityLegend()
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
                                color = palette.muted,
                                modifier = Modifier.weight(1f)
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
private fun RadarTimeline(
    frames: List<RadarFrame>,
    selectedIndex: Int,
    isPlaying: Boolean,
    nowEpochMs: Long,
    onTogglePlay: () -> Unit,
    onSelectFrame: (Int) -> Unit,
    onPause: () -> Unit
) {
    val palette = LocalRasitPalette.current
    val selectedFrame = RadarPlaybackPolicy.selectedFrame(frames, selectedIndex)
    val canPlay = RadarPlaybackPolicy.canPlay(frames.size)
    val relativeLabel = selectedFrame
        ?.let { TimeFormat.formatRadarRelative(it.timeSeconds, nowEpochMs) }
        ?: "—"
    val absoluteLabel = selectedFrame
        ?.let { TimeFormat.formatRadarDateTime(it.timeSeconds) }
        ?: "—"
    val counter = RadarPlaybackPolicy.frameCounter(selectedIndex, frames.size)

    Row(verticalAlignment = Alignment.CenterVertically) {
        IconActionButton(
            kind = if (isPlaying) LineIconKind.PAUSE else LineIconKind.PLAY,
            contentDescription = if (isPlaying) "Duraklat" else "Oynat",
            onClick = onTogglePlay,
            enabled = canPlay,
            tint = palette.accent
        )
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = relativeLabel,
                        style = MaterialTheme.typography.titleMedium.tnum(),
                        color = palette.text
                    )
                    Text(
                        text = absoluteLabel,
                        style = MaterialTheme.typography.labelMedium.tnum(),
                        color = palette.muted
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = counter,
                    style = MaterialTheme.typography.labelMedium.tnum(),
                    color = palette.muted
                )
            }
            RadarTimelineSlider(
                frameCount = frames.size,
                selectedIndex = selectedIndex,
                enabled = canPlay,
                onScrubStart = onPause,
                onSelectFrame = onSelectFrame
            )
            if (canPlay) {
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
            } else {
                Text(
                    text = "Tek kare mevcut",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.muted
                )
            }
        }
    }
}

@Composable
private fun RadarTimelineSlider(
    frameCount: Int,
    selectedIndex: Int,
    enabled: Boolean,
    onScrubStart: () -> Unit,
    onSelectFrame: (Int) -> Unit
) {
    val palette = LocalRasitPalette.current
    val range = RadarPlaybackPolicy.sliderStateRange(frameCount)
    val steps = RadarPlaybackPolicy.sliderSteps(frameCount)
    val initialValue = RadarPlaybackPolicy.sliderValue(selectedIndex, frameCount)
    val currentOnScrubStart by rememberUpdatedState(onScrubStart)
    val currentOnSelectFrame by rememberUpdatedState(onSelectFrame)

    // Slider durumu yalnızca zaman çizelgesinin kare sayısı değişince yeniden kurulur;
    // oynatma tiklerindeki her recomposition'da yeniden yaratılmaz.
    key(frameCount) {
        val sliderState = rememberSliderState(
            value = initialValue,
            steps = steps,
            trackRange = range
        )
        LaunchedEffect(selectedIndex, frameCount, sliderState.isDragging) {
            if (!sliderState.isDragging) {
                val target = RadarPlaybackPolicy.sliderValue(selectedIndex, frameCount)
                if (sliderState.value != target) sliderState.value = target
            }
        }
        // Kullanıcı slider'a dokunup sürüklemeye başladığında oynatma otomatik durur.
        LaunchedEffect(sliderState.isDragging) {
            if (sliderState.isDragging) currentOnScrubStart()
        }
        Slider(
            state = sliderState,
            enabled = enabled,
            onValueChange = { raw ->
                val index = RadarPlaybackPolicy.sliderIndex(raw, frameCount)
                if (sliderState.value != raw) sliderState.value = raw
                currentOnSelectFrame(index)
            },
            modifier = Modifier
                .fillMaxWidth()
                .semantics { contentDescription = RadarPlaybackPolicy.TIMELINE_SLIDER_DESCRIPTION },
            colors = SliderDefaults.colors(
                thumbColor = palette.accent,
                activeTrackColor = palette.accent,
                inactiveTrackColor = palette.border,
                activeTickColor = palette.accent,
                inactiveTickColor = palette.border,
                disabledThumbColor = palette.muted,
                disabledActiveTrackColor = palette.border,
                disabledInactiveTrackColor = palette.border,
                disabledActiveTickColor = palette.border,
                disabledInactiveTickColor = palette.border
            )
        )
    }
}

@Composable
private fun RadarIntensityLegend() {
    val palette = LocalRasitPalette.current
    val items = RadarLegend.items
    val shape = RoundedCornerShape(3.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) {
                contentDescription = RadarLegend.accessibilityLabel
            }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(shape)
                .border(1.dp, palette.border, shape)
        ) {
            items.forEach { item ->
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(item.color)
                )
            }
        }
        Spacer(Modifier.height(2.dp))
        Row(modifier = Modifier.fillMaxWidth()) {
            items.forEachIndexed { index, item ->
                Text(
                    text = item.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.muted,
                    textAlign = when (index) {
                        0 -> TextAlign.Start
                        items.lastIndex -> TextAlign.End
                        else -> TextAlign.Center
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun RadarWarningBanner(
    title: String,
    message: String,
    actionLabel: String,
    onRetry: () -> Unit
) {
    val palette = LocalRasitPalette.current
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .border(1.dp, palette.warn, shape)
            .background(palette.surface)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = palette.warn,
                modifier = Modifier.weight(1f)
            )
            TextButton(
                onClick = onRetry,
                modifier = Modifier.heightIn(min = 48.dp),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
            ) {
                Text(
                    text = actionLabel,
                    style = MaterialTheme.typography.labelLarge,
                    color = palette.warn
                )
            }
        }
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall.tnum(),
            color = palette.text
        )
    }
}

@Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")
@Composable
private fun RadarMap(
    frames: List<RadarFrame>,
    selectedIndex: Int,
    city: SavedCity?,
    tileSource: RadarTileSource,
    darkTheme: Boolean,
    reducedMotion: Boolean,
    focusRequest: Int,
    tileRetryRequest: Int,
    onError: (WeatherError?) -> Unit,
    onTileError: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val palette = LocalRasitPalette.current
    val layers = remember { RadarStyleLayers() }
    val styleRequest = remember { AtomicLong(0L) }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val disposed = remember { AtomicBoolean(false) }
    val destroyed = remember { AtomicBoolean(false) }
    val currentOnError = rememberUpdatedState(onError)
    val currentOnTileError = rememberUpdatedState(onTileError)

    val mapResult = remember { MapLibreBootstrap.createMapView(context) }
    val mapView = mapResult.getOrNull()
    if (mapView == null) {
        LaunchedEffect(Unit) {
            currentOnError.value(WeatherError.MapInit)
        }
        Box(modifier = modifier.background(palette.background))
        return
    }

    val report: (WeatherError?) -> Unit = remember {
        { error ->
            mainHandler.post {
                if (!disposed.get()) currentOnError.value(error)
            }
        }
    }

    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    var styleReady by remember { mutableStateOf(false) }

    fun destroyOnce() {
        if (!mapView.isDestroyed && destroyed.compareAndSet(false, true)) {
            runCatching { mapView.onDestroy() }
        }
    }

    DisposableEffect(lifecycleOwner, mapView) {
        var started = false
        var resumed = false
        val failListener = MapView.OnDidFailLoadingMapListener {
            if (!disposed.get() && !styleReady) {
                report(WeatherError.MapLoad)
            }
        }
        // MapLibre 13.8.1: OnTileActionListener son parametresi sourceID'dir.
        // Yalnızca RadarSourceIds ile eşleşen gerçek Error olayı radar karo hatası sayılır;
        // Cancelled (pan/zoom iptali) ve taban harita kaynakları yok sayılır.
        val tileListener = MapView.OnTileActionListener { operation, _, _, _, _, _, sourceId ->
            if (!disposed.get() &&
                RadarTileErrorPolicy.classify(operation, sourceId) == RadarTileEvent.RADAR_TILE_ERROR
            ) {
                mainHandler.post {
                    if (!disposed.get()) currentOnTileError.value()
                }
            }
        }
        runCatching { mapView.addOnDidFailLoadingMapListener(failListener) }
        runCatching { mapView.addOnTileActionListener(tileListener) }

        val appContext = context.applicationContext
        var memoryCallbacksRegistered = false
        val memoryCallbacks = object : ComponentCallbacks2 {
            private fun forwardLowMemory() {
                mainHandler.post {
                    if (!disposed.get() && !mapView.isDestroyed) {
                        runCatching { mapView.onLowMemory() }
                    }
                }
            }

            override fun onTrimMemory(level: Int) {
                if (RadarMemoryPolicy.shouldForwardLowMemory(level)) forwardLowMemory()
            }

            override fun onLowMemory() = forwardLowMemory()

            override fun onConfigurationChanged(newConfig: Configuration) = Unit
        }
        runCatching { appContext.registerComponentCallbacks(memoryCallbacks) }
            .onSuccess { memoryCallbacksRegistered = true }

        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> if (!started) {
                    if (runCatching { mapView.onStart() }.isSuccess) started = true
                }
                Lifecycle.Event.ON_RESUME -> {
                    if (!started) {
                        if (runCatching { mapView.onStart() }.isSuccess) started = true
                    }
                    if (!resumed) {
                        if (runCatching { mapView.onResume() }.isSuccess) resumed = true
                    }
                    // Arka plandan dönüşte yüzeyin yeniden çizilmesini teşvik et.
                    runCatching { mapView.invalidate() }
                }
                Lifecycle.Event.ON_PAUSE -> if (resumed) {
                    runCatching { mapView.onPause() }
                    resumed = false
                }
                Lifecycle.Event.ON_STOP -> if (started) {
                    runCatching { mapView.onStop() }
                    started = false
                }
                Lifecycle.Event.ON_DESTROY -> {
                    disposed.set(true)
                    if (resumed) {
                        runCatching { mapView.onPause() }
                        resumed = false
                    }
                    if (started) {
                        runCatching { mapView.onStop() }
                        started = false
                    }
                    destroyOnce()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        val lifecycleState = lifecycleOwner.lifecycle.currentState
        if (lifecycleState.isAtLeast(Lifecycle.State.STARTED)) {
            if (runCatching { mapView.onStart() }.isSuccess) started = true
            if (lifecycleState.isAtLeast(Lifecycle.State.RESUMED)) {
                if (runCatching { mapView.onResume() }.isSuccess) resumed = true
            }
        }
        onDispose {
            styleRequest.incrementAndGet()
            disposed.set(true)
            lifecycleOwner.lifecycle.removeObserver(observer)
            runCatching { mapView.removeOnDidFailLoadingMapListener(failListener) }
            runCatching { mapView.removeOnTileActionListener(tileListener) }
            if (memoryCallbacksRegistered) {
                runCatching { appContext.unregisterComponentCallbacks(memoryCallbacks) }
            }
            if (resumed) runCatching { mapView.onPause() }
            if (started) runCatching { mapView.onStop() }
            // Görünüm hiyerarşisinden çıkarıldıktan sonra yok etmek için ana döngüye bırak.
            mainHandler.post { destroyOnce() }
        }
    }

    LaunchedEffect(mapView) {
        val result = runCatching {
            mapView.getMapAsync { readyMap ->
                mainHandler.post {
                    if (disposed.get() || mapView.isDestroyed) return@post
                    map = readyMap
                    runCatching {
                        readyMap.setMinZoomPreference(RadarPlaybackPolicy.MIN_MAP_ZOOM)
                        readyMap.setMaxZoomPreference(RadarPlaybackPolicy.MAX_MAP_ZOOM)
                        readyMap.uiSettings.apply {
                            // Tam atıf metni alt panelde gösterilir; harita üstündeki
                            // ikinci atıf rozeti panel/kenar tarafından kapanmasın.
                            setAttributionEnabled(false)
                            setLogoEnabled(false)
                            setCompassEnabled(false)
                            setRotateGesturesEnabled(false)
                            setTiltGesturesEnabled(false)
                        }
                    }.onFailure { report(WeatherError.MapLoad) }
                }
            }
        }
        if (result.isFailure) {
            report(WeatherError.MapInit)
            return@LaunchedEffect
        }
        delay(MAP_READY_TIMEOUT_MS)
        if (map == null && !disposed.get() && !mapView.isDestroyed) {
            report(WeatherError.MapInit)
        }
    }

    val readyMap = map
    // tileRetryRequest yalnızca kullanıcı karo hatasındaki "Tekrar dene"ye bastığında
    // artar; stili yeniden yükler ama MapView'ı yeniden kurmaz.
    LaunchedEffect(readyMap, darkTheme, tileRetryRequest) {
        val mapInstance = readyMap ?: return@LaunchedEffect
        if (disposed.get()) return@LaunchedEffect
        val requestId = styleRequest.incrementAndGet()
        style = null
        styleReady = false
        val styleUrl = if (darkTheme) {
            RainViewerRadarSource.DARK_STYLE_URL
        } else {
            RainViewerRadarSource.PUBLIC_STYLE_URL
        }
        val result = runCatching {
            mapInstance.setStyle(Style.Builder().fromUri(styleUrl)) { loadedStyle ->
                mainHandler.post {
                    // Hızlı tema/servis değişiminde eski OnStyleLoaded callback'i yeni stili ezmesin.
                    if (!disposed.get() && styleRequest.get() == requestId) {
                        style = loadedStyle
                        styleReady = true
                        report(null)
                    }
                }
            }
        }
        if (result.isFailure) {
            if (styleRequest.get() == requestId) report(WeatherError.MapLoad)
            return@LaunchedEffect
        }
        delay(STYLE_LOAD_TIMEOUT_MS)
        if (!styleReady && !disposed.get() && styleRequest.get() == requestId) {
            report(WeatherError.MapLoad)
        }
    }

    val loadedStyle = style
    LaunchedEffect(loadedStyle, frames, selectedIndex, tileSource) {
        val activeStyle = loadedStyle ?: return@LaunchedEffect
        val result = runCatching {
            if (frames.isEmpty()) {
                layers.clear(activeStyle)
            } else if (layers.isAttached(activeStyle, frames)) {
                layers.select(activeStyle, selectedIndex)
            } else {
                layers.attach(activeStyle, frames, selectedIndex, tileSource)
            }
        }
        if (result.isFailure) {
            report(WeatherError.MapLoad)
        }
    }

    val initialTarget = RadarPlaybackPolicy.focusTarget(city)
    val targetLat = initialTarget?.latitude ?: 39.0
    val targetLon = initialTarget?.longitude ?: 35.0
    LaunchedEffect(readyMap, city?.id, targetLat, targetLon) {
        val mapInstance = readyMap ?: return@LaunchedEffect
        if (disposed.get()) return@LaunchedEffect
        val zoom = if (initialTarget == null) 5.0 else RadarPlaybackPolicy.FOCUS_ZOOM
        runCatching {
            mapInstance.cameraPosition = CameraPosition.Builder()
                .target(LatLng(targetLat, targetLon))
                .zoom(zoom)
                .tilt(0.0)
                .bearing(0.0)
                .build()
        }
    }

    // "Konuma odaklan" butonuna basıldığında yalnızca kamera yumuşakça hareket eder;
    // MapView yeniden kurulmaz. Konum yoksa buton zaten gizlidir.
    LaunchedEffect(readyMap, focusRequest) {
        val mapInstance = readyMap ?: return@LaunchedEffect
        if (disposed.get() || focusRequest <= 0) return@LaunchedEffect
        val target = RadarPlaybackPolicy.focusTarget(city) ?: return@LaunchedEffect
        runCatching {
            mapInstance.animateCamera(
                CameraUpdateFactory.newCameraPosition(
                    CameraPosition.Builder()
                        .target(LatLng(target.latitude, target.longitude))
                        .zoom(RadarPlaybackPolicy.FOCUS_ZOOM)
                        .tilt(0.0)
                        .bearing(0.0)
                        .build()
                ),
                if (reducedMotion) 0 else RadarPlaybackPolicy.FOCUS_ANIMATION_MS
            )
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
        val labelLayerId = firstLabelLayerId(
            style.layers.map { layer ->
                RadarStyleLayerInfo(id = layer.id, isLabel = layer is SymbolLayer)
            }
        )
        frames.forEachIndexed { index, frame ->
            val tileSet = TileSet("rasit-radar-tiles-$index", tileSource.tileUrlTemplate(frame)).apply {
                attribution = tileSource.attribution
                minZoom = 0f
                maxZoom = tileSource.maxZoom.toFloat()
            }
            val sourceId = RadarSourceIds.sourceId(index)
            val layerId = RadarSourceIds.layerId(index)
            style.addSource(RasterSource(sourceId, tileSet, frame.size))
            val layer = RasterLayer(layerId, sourceId).withProperties(
                PropertyFactory.rasterOpacity(0.85f),
                PropertyFactory.rasterFadeDuration(0f),
                PropertyFactory.visibility(if (index == selectedIndex) Property.VISIBLE else Property.NONE)
            )
            if (labelLayerId != null) {
                style.addLayerBelow(layer, labelLayerId)
            } else {
                style.addLayer(layer)
            }
        }
        attachedStyle = style
        attachedIds = idsOf(frames)
    }

    fun select(style: Style, selectedIndex: Int) {
        for (index in attachedIds.indices) {
            val layer = style.getLayerAs<RasterLayer>(RadarSourceIds.layerId(index)) ?: continue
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
            style.removeLayer(RadarSourceIds.layerId(index))
            style.removeSource(RadarSourceIds.sourceId(index))
        }
        attachedIds = emptyList()
    }
}

/** Stildeki katmanları etiket katmanı olup olmadığıyla temsil eden saf yardımcı model. */
internal data class RadarStyleLayerInfo(val id: String?, val isLabel: Boolean)

/**
 * İlk etiket (`SymbolLayer`) katmanının kimliğini döner; yoksa `null` (güvenli fallback).
 * Yağış raster katmanları bu etiket katmanının altına eklenir.
 */
internal fun firstLabelLayerId(layers: List<RadarStyleLayerInfo>): String? =
    layers.firstOrNull { it.isLabel }?.id
