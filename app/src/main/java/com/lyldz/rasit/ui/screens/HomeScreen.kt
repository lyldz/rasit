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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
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
import com.lyldz.rasit.ui.theme.tnum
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
    wideContent: Boolean = false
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
                item(key = "hero") { HeroWithNote(forecast, cached, settings) }
                item(key = "hourly") { HourlySection(forecast, settings) }
                item(key = "daily") { DailySection(forecast, settings, onDayClick) }
            }
            LazyColumn(
                modifier = Modifier.weight(0.85f).fillMaxHeight(),
                contentPadding = PaddingValues(top = 4.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                item(key = "metrics") { MetricsGrid(forecast, settings, onMetricClick) }
                item(key = "sun") { SunArc(forecast) }
                item(key = "air") { AirQualitySection(cached) }
                item(key = "footer") {
                    AttributionFooter(settings, cached.fetchedAt, forecast.utcOffsetSeconds)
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
            item(key = "hero") { HeroWithNote(forecast, cached, settings) }
            item(key = "metrics") { MetricsGrid(forecast, settings, onMetricClick) }
            item(key = "sun") { SunArc(forecast) }
            item(key = "hourly") { HourlySection(forecast, settings) }
            item(key = "daily") { DailySection(forecast, settings, onDayClick) }
            item(key = "air") { AirQualitySection(cached) }
            item(key = "footer") {
                AttributionFooter(settings, cached.fetchedAt, forecast.utcOffsetSeconds)
            }
        }
    }
}

@Composable
private fun HeroWithNote(forecast: Forecast, cached: CachedWeather, settings: Settings) {
    val note = remember(forecast, settings, cached.fetchedAt) {
        RasitNoteEngine.evaluate(forecast, settings, cached.fetchedAt)
    }
    Column {
        CurrentHero(forecast, cached, settings)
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
private fun CurrentHero(forecast: Forecast, cached: CachedWeather, settings: Settings) {
    val palette = LocalRasitPalette.current
    val reduced = LocalReducedMotion.current
    val current = forecast.current
    val today = ForecastSelector.today(forecast)
    val stale = CacheFreshness.isStale(cached.fetchedAt, System.currentTimeMillis())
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
            PrecipChart(hours)
        }
    }
}

@Composable
private fun PrecipChart(hours: List<HourlyPoint>) {
    val palette = LocalRasitPalette.current
    val values = hours.map { it.precipitationMm ?: 0.0 }
    val maxMm = values.maxOrNull() ?: 0.0
    val maxScale = maxMm.coerceAtLeast(0.5)
    val total = values.sum()
    val chartDescription = if (maxMm <= 0.0) {
        "24 saatlik yağış grafiği: yağış beklenmiyor."
    } else {
        "24 saatlik yağış grafiği: toplam ${Units.formatPrecip(total)}, en yüksek ${Units.formatPrecip(maxMm)}."
    }
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Yağış (mm)",
                style = MaterialTheme.typography.labelMedium,
                color = palette.muted
            )
            Text(
                text = if (maxMm <= 0.0) "Yağış beklenmiyor" else "Toplam ${Units.formatPrecip(total)}",
                style = MaterialTheme.typography.labelSmall.tnum(),
                color = palette.muted
            )
        }
        Spacer(Modifier.height(6.dp))
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(88.dp)
                .semantics { contentDescription = chartDescription }
        ) {
            val w = size.width
            val h = size.height
            val baselineY = h - 1.dp.toPx()
            drawLine(
                color = palette.border,
                start = Offset(0f, baselineY),
                end = Offset(w, baselineY),
                strokeWidth = 1.dp.toPx()
            )
            drawLine(
                color = palette.border.copy(alpha = 0.5f),
                start = Offset(0f, h * 0.5f),
                end = Offset(w, h * 0.5f),
                strokeWidth = 1.dp.toPx(),
                pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))
            )
            val slot = w / hours.size.coerceAtLeast(1)
            val barWidth = (slot * 0.56f).coerceAtLeast(2.dp.toPx())
            hours.forEachIndexed { index, hour ->
                val mm = hour.precipitationMm ?: 0.0
                if (mm > 0.0) {
                    val fraction = (mm / maxScale).coerceIn(0.0, 1.0).toFloat()
                    val barHeight = (baselineY * fraction).coerceAtLeast(3.dp.toPx())
                    val left = index * slot + (slot - barWidth) / 2f
                    drawRoundRect(
                        color = palette.accent,
                        topLeft = Offset(left, baselineY - barHeight),
                        size = Size(barWidth, barHeight),
                        cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                    )
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            val first = hours.firstOrNull()
            val mid = hours.getOrNull(hours.size / 2)
            val last = hours.lastOrNull()
            listOf(first, mid, last).forEach { hour ->
                Text(
                    text = hour?.let { TimeFormat.formatClock(it.time) } ?: "—",
                    style = MaterialTheme.typography.labelSmall.tnum(),
                    color = palette.muted
                )
            }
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
    onClick: () -> Unit
) {
    val palette = LocalRasitPalette.current
    val label = TimeFormat.dayLabel(index, day.date)
    val shortDate = TimeFormat.formatShortDate(day.date)
    val prob = day.precipitationProbabilityMax ?: 0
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
        Column(modifier = Modifier.width(96.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = palette.text,
                maxLines = 1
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
        Spacer(Modifier.width(10.dp))
        Text(
            text = if (prob >= 10) "%$prob" else "",
            style = MaterialTheme.typography.labelMedium.tnum(),
            color = palette.accent,
            modifier = Modifier.weight(1f)
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = Units.formatTemp(day.tempMinC, settings.tempUnit),
                style = MaterialTheme.typography.bodyMedium.tnum(),
                color = palette.muted,
                textAlign = TextAlign.End,
                modifier = Modifier.widthIn(min = 36.dp)
            )
            Text(
                text = " / ",
                style = MaterialTheme.typography.bodyMedium,
                color = palette.muted
            )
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
private fun AttributionFooter(settings: Settings, fetchedAt: Long, utcOffsetSeconds: Int) {
    val palette = LocalRasitPalette.current
    val now = System.currentTimeMillis()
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
