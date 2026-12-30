package com.lyldz.rasit.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lyldz.rasit.BuildConfig
import com.lyldz.rasit.data.cache.CacheFreshness
import com.lyldz.rasit.data.model.AirQuality
import com.lyldz.rasit.data.model.CachedWeather
import com.lyldz.rasit.data.model.DailyPoint
import com.lyldz.rasit.data.model.ForecastModel
import com.lyldz.rasit.data.model.Forecast
import com.lyldz.rasit.data.model.HourlyPoint
import com.lyldz.rasit.data.model.SavedCity
import com.lyldz.rasit.data.model.Settings
import com.lyldz.rasit.data.weather.ForecastSelector
import com.lyldz.rasit.ui.HomeState
import com.lyldz.rasit.ui.RasitNote
import com.lyldz.rasit.ui.RasitNoteEngine
import com.lyldz.rasit.ui.RasitNoteKind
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
import com.lyldz.rasit.ui.components.SectionTitle
import com.lyldz.rasit.ui.components.SunArc
import com.lyldz.rasit.ui.components.UvScaleBar
import com.lyldz.rasit.ui.components.WeatherGlyph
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
    nowMillis: Long = System.currentTimeMillis()
) {
    val palette = LocalRasitPalette.current
    var showCitySheet by remember { mutableStateOf(false) }
    var detailTarget by remember { mutableStateOf<MetricDetailTarget?>(null) }
    val shownCity = state.city ?: cities.firstOrNull { it.id == selectedCityId } ?: cities.firstOrNull()

    Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(role = Role.Button) { showCitySheet = true }
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f, fill = false)) {
                    Text(
                        text = shownCity?.name ?: "Rasıt",
                        style = MaterialTheme.typography.titleLarge,
                        color = palette.text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (shownCity != null) {
                        Text(
                            text = shownCity.displayRegion,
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
                enabled = !state.isRefreshing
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
            state.city == null && !initialized -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    LoadingState(message = "Hazırlanıyor")
                }
            }
            state.city == null && cities.isEmpty() -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    EmptyState(
                        title = "Henüz şehir eklenmedi",
                        message = "Şehir arayın veya konumunuzu kullanarak başlayın.",
                        actionText = "Şehir ekle",
                        onAction = onOpenCities
                    )
                }
            }
            state.city == null -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    LoadingState(message = "Şehir hazırlanıyor")
                }
            }
            state.cached == null && state.error != null && !state.isLoading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    ErrorState(
                        error = state.error,
                        onRetry = onRefresh,
                        onOpenSettings = onOpenSettings
                    )
                }
            }
            state.cached == null -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    LoadingState(message = "Hava durumu yükleniyor")
                }
            }
            else -> {
                PullToRefreshBox(
                    isRefreshing = state.isRefreshing,
                    onRefresh = onRefresh,
                    modifier = Modifier.fillMaxSize()
                ) {
                    HomeContent(
                        state = state,
                        settings = settings,
                        wide = wideContent,
                        nowMillis = nowMillis,
                        onRetry = onRefresh,
                        onOpenSettings = onOpenSettings,
                        onMetricClick = { kind -> detailTarget = MetricDetailTarget.Metric(kind) },
                        onDayClick = { date -> detailTarget = MetricDetailTarget.Day(date) }
                    )
                }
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
                cities = cities,
                selectedCityId = state.city?.id ?: selectedCityId,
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
}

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
        Text("Şehir seç", style = MaterialTheme.typography.titleLarge, color = palette.text)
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
            LazyColumn(modifier = Modifier.heightIn(max = 360.dp)) {
                items(cities, key = { it.id }) { city ->
                    val selected = city.id == selectedCityId
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onSelectCity(city.id) }
                            .padding(horizontal = 4.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = city.name,
                                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                                color = palette.text
                            )
                            Text(
                                text = city.displayRegion,
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.muted
                            )
                        }
                        if (selected) {
                            LineIcon(
                                kind = LineIconKind.CHECK,
                                modifier = Modifier.size(20.dp),
                                tint = palette.accent,
                                contentDescription = "Seçili"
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

@Composable
private fun HomeContent(
    state: HomeState,
    settings: Settings,
    wide: Boolean,
    nowMillis: Long,
    onRetry: () -> Unit,
    onOpenSettings: () -> Unit,
    onMetricClick: (MetricKind) -> Unit,
    onDayClick: (String) -> Unit
) {
    val cached = state.cached ?: return
    val forecast = cached.forecast
    if (wide) {
        Row(
            modifier = Modifier.fillMaxSize().padding(horizontal = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(32.dp)
        ) {
            LazyColumn(
                modifier = Modifier.weight(1.15f).fillMaxHeight(),
                contentPadding = PaddingValues(top = 4.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                if (state.error != null) {
                    item(key = "error") {
                        InlineErrorBanner(error = state.error, onRetry = onRetry, onOpenSettings = onOpenSettings)
                    }
                }
                item(key = "hero") { HeroWithNote(forecast, cached, settings, nowMillis) }
                item(key = "hourly") { HourlySection(forecast, settings) }
                item(key = "daily") { DailySection(forecast, settings, onDayClick) }
            }
            LazyColumn(
                modifier = Modifier.weight(0.85f).fillMaxHeight(),
                contentPadding = PaddingValues(top = 4.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                item(key = "metrics") { MetricsGrid(forecast, settings, onMetricClick) }
                item(key = "sun") { SunArc(forecast, nowEpochMillis = nowMillis) }
                item(key = "air") { AirQualitySection(cached) }
                item(key = "footer") {
                    AttributionFooter(settings, cached.fetchedAt, forecast.utcOffsetSeconds, nowMillis)
                }
            }
        }
    } else {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            if (state.error != null) {
                item(key = "error") {
                    InlineErrorBanner(error = state.error, onRetry = onRetry, onOpenSettings = onOpenSettings)
                }
            }
            item(key = "hero") { HeroWithNote(forecast, cached, settings, nowMillis) }
            item(key = "metrics") { MetricsGrid(forecast, settings, onMetricClick) }
            item(key = "sun") { SunArc(forecast, nowEpochMillis = nowMillis) }
            item(key = "hourly") { HourlySection(forecast, settings) }
            item(key = "daily") { DailySection(forecast, settings, onDayClick) }
            item(key = "air") { AirQualitySection(cached) }
            item(key = "footer") {
                AttributionFooter(settings, cached.fetchedAt, forecast.utcOffsetSeconds, nowMillis)
            }
        }
    }
}

@Composable
private fun HeroWithNote(
    forecast: Forecast,
    cached: CachedWeather,
    settings: Settings,
    nowMillis: Long
) {
    val note = remember(forecast, settings, cached.fetchedAt) {
        RasitNoteEngine.evaluate(forecast, settings, cached.fetchedAt)
    }
    Column {
        CurrentHero(forecast, cached, settings, nowMillis)
        if (note != null) {
            Spacer(Modifier.height(10.dp))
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
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun CurrentHero(
    forecast: Forecast,
    cached: CachedWeather,
    settings: Settings,
    nowMillis: Long
) {
    val palette = LocalRasitPalette.current
    val reduced = LocalReducedMotion.current
    val current = forecast.current
    val today = ForecastSelector.today(forecast)
    val stale = CacheFreshness.isStale(cached.fetchedAt, nowMillis)
    val fetchedLabel = TimeFormat.formatLocalClock(cached.fetchedAt, forecast.utcOffsetSeconds)
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            AnimatedContent(
                targetState = Units.formatTemp(current.temperatureC, settings.tempUnit),
                transitionSpec = {
                    val duration = if (reduced) 0 else 160
                    fadeIn(tween(duration)) togetherWith fadeOut(tween(if (reduced) 0 else 100))
                },
                label = "temperature"
            ) { temp ->
                Text(
                    text = temp,
                    style = MaterialTheme.typography.displayLarge.tnum(),
                    color = palette.text
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = "${WeatherCodes.describe(current.weatherCode)} · Hissedilen ${
                    Units.formatTemp(current.apparentTemperatureC, settings.tempUnit)
                }",
                style = MaterialTheme.typography.bodyLarge.tnum(),
                color = palette.text
            )
            if (today != null) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "En yüksek ${Units.formatTemp(today.tempMaxC, settings.tempUnit)} · En düşük ${
                        Units.formatTemp(today.tempMinC, settings.tempUnit)
                    }",
                    style = MaterialTheme.typography.bodyMedium.tnum(),
                    color = palette.muted
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = if (stale) "Önbellek · $fetchedLabel" else "Güncellendi $fetchedLabel",
                style = MaterialTheme.typography.labelMedium.tnum(),
                color = if (stale) palette.warn else palette.muted
            )
        }
        Spacer(Modifier.width(12.dp))
        WeatherGlyph(
            kind = WeatherCodes.glyph(current.weatherCode, current.isDay),
            modifier = Modifier.size(96.dp),
            tint = palette.text,
            accent = palette.accent,
            warn = palette.warn
        )
    }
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
                            .heightIn(min = 76.dp)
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
private fun HourlySection(forecast: Forecast, settings: Settings) {
    val palette = LocalRasitPalette.current
    val hours = ForecastSelector.next24Hours(forecast)
    Column(modifier = Modifier.fillMaxWidth()) {
        SectionTitle("Saatlik")
        Spacer(Modifier.height(8.dp))
        if (hours.isEmpty()) {
            Text(
                text = "Saatlik tahmin verisi yok.",
                style = MaterialTheme.typography.bodyMedium,
                color = palette.muted
            )
        } else {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                contentPadding = PaddingValues(end = 8.dp)
            ) {
                itemsIndexed(hours, key = { _, hour -> hour.time }) { index, hour ->
                    Column(
                        modifier = Modifier.widthIn(min = 48.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = if (index == 0) "Şimdi" else TimeFormat.formatClock(hour.time),
                            style = MaterialTheme.typography.labelMedium.tnum(),
                            color = if (index == 0) palette.text else palette.muted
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
            Spacer(Modifier.height(16.dp))
            HourlyChart(hours, settings)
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
private fun HourlyChart(hours: List<HourlyPoint>, settings: Settings) {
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
    val timeLabel = if (safeIndex == 0) "Şimdi · $clock" else clock
    val selectedTimeSpoken = if (safeIndex == 0) "Şimdi ($clock)" else clock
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
                .height(144.dp)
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
        Spacer(Modifier.height(10.dp))
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .clearAndSetSemantics { },
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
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

@Composable
private fun DailySection(
    forecast: Forecast,
    settings: Settings,
    onDayClick: (String) -> Unit
) {
    val palette = LocalRasitPalette.current
    val shape = RoundedCornerShape(12.dp)
    val days = forecast.daily.take(10)
    // Referans ölçek: görünen tüm günlerin (en fazla 10) geçerli min/maks çiftleri.
    // Böylece ilk 7 gün de dahil tüm çubuklar aynı ölçekte karşılaştırılabilir kalır.
    val rangeScale: DailyRangeScale? = ChartMath.dailyRangeScale(days)
    val title = when {
        days.isEmpty() -> "Günlük tahmin"
        days.size >= 10 -> "10 günlük tahmin"
        else -> "${days.size} günlük tahmin"
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        SectionTitle(title)
        if (days.isNotEmpty() && days.size < 10) {
            Spacer(Modifier.height(2.dp))
            val note = if (settings.model == ForecastModel.AUTO) {
                "Bu konum için ${days.size} günlük veri sağlandı."
            } else {
                "${settings.model.label} bu konum için ${days.size} günlük veri sağladı."
            }
            Text(
                text = note,
                style = MaterialTheme.typography.bodySmall,
                color = palette.muted
            )
        }
        Spacer(Modifier.height(8.dp))
        if (days.isEmpty()) {
            Text(
                text = "Günlük tahmin verisi yok.",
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
private fun AirQualitySection(cached: CachedWeather) {
    val palette = LocalRasitPalette.current
    val air = cached.airQuality
    Column(modifier = Modifier.fillMaxWidth()) {
        SectionTitle("Hava kalitesi")
        Spacer(Modifier.height(8.dp))
        if (air == null) {
            Text(
                text = if (cached.airQualityFailed) {
                    "Hava kalitesi verisi alınamadı."
                } else {
                    "Hava kalitesi verisi yok."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = palette.muted
            )
        } else {
            AirQualityBody(air)
        }
    }
}

@Composable
private fun AirQualityBody(air: AirQuality) {
    val palette = LocalRasitPalette.current
    val aqi = air.europeanAqi
    val aqiColor = when {
        aqi == null -> palette.muted
        aqi <= 40 -> palette.accent
        aqi <= 60 -> palette.text
        else -> palette.warn
    }
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .border(1.dp, palette.border, shape)
            .background(palette.surface)
            .padding(horizontal = 14.dp, vertical = 14.dp)
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = aqi?.toString() ?: "—",
                style = MaterialTheme.typography.headlineMedium.tnum(),
                color = aqiColor
            )
            Spacer(Modifier.width(8.dp))
            Column {
                Text(
                    text = "Avrupa AQI",
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.muted
                )
                Text(
                    text = Units.aqiCategory(aqi),
                    style = MaterialTheme.typography.bodyMedium,
                    color = aqiColor
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        Hairline()
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PollutantColumn("PM2.5", air.pm25, Modifier.weight(1f))
            PollutantColumn("PM10", air.pm10, Modifier.weight(1f))
            PollutantColumn("O₃", air.ozone, Modifier.weight(1f))
            PollutantColumn("NO₂", air.nitrogenDioxide, Modifier.weight(1f))
        }
        Spacer(Modifier.height(14.dp))
        Text(
            text = "Polen",
            style = MaterialTheme.typography.labelMedium,
            color = palette.muted
        )
        Spacer(Modifier.height(4.dp))
        val pollen = air.pollenValues
        val active = pollen.filter { it.second > 0.0 }
        val pollenText = when {
            pollen.isEmpty() -> "Polen verisi yok."
            active.isEmpty() -> "Polen ölçümü düşük."
            else -> active.joinToString(" · ") { "${it.first}: ${Units.formatPollen(it.second)}" }
        }
        Text(
            text = pollenText,
            style = MaterialTheme.typography.bodyMedium.tnum(),
            color = palette.text
        )
    }
}

@Composable
private fun PollutantColumn(label: String, value: Double?, modifier: Modifier = Modifier) {
    val palette = LocalRasitPalette.current
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = palette.muted
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = Units.formatNumber(value ?: Double.NaN, 1),
            style = MaterialTheme.typography.bodyMedium.tnum(),
            color = palette.text
        )
        Text(
            text = "µg/m³",
            style = MaterialTheme.typography.labelSmall,
            color = palette.muted
        )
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
