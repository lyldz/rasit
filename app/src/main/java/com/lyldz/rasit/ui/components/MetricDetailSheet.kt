package com.lyldz.rasit.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.lyldz.rasit.data.model.DailyPoint
import com.lyldz.rasit.data.model.Forecast
import com.lyldz.rasit.data.model.HourlyPoint
import com.lyldz.rasit.data.model.Settings
import com.lyldz.rasit.data.weather.ForecastSelector
import com.lyldz.rasit.ui.theme.LocalRasitPalette
import com.lyldz.rasit.ui.theme.tnum
import com.lyldz.rasit.util.LocalDayTimeline
import com.lyldz.rasit.util.PressureDirection
import com.lyldz.rasit.util.TimeFormat
import com.lyldz.rasit.util.Units
import com.lyldz.rasit.util.WeatherInsights
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt

/** Metrik kartlarının hangi detay görünümünü açacağı. */
enum class MetricKind {
    PRECIPITATION,
    WIND,
    HUMIDITY,
    PRESSURE,
    DEW_POINT,
    UV
}

/** Açık detay bottom sheet'inin hedefi: tek metrik veya haftalık gün. */
sealed interface MetricDetailTarget {
    data class Metric(val kind: MetricKind) : MetricDetailTarget
    data class Day(val date: String) : MetricDetailTarget
}

private const val UV_SCALE_MAX = 11f

/**
 * UV kartının altındaki ince 0–11 ölçek çubuğu. Mevcut değer oransal konumlandırılır;
 * ekran okuyucu için ölçek açıklaması ve aralık bilgisi sağlanır.
 */
@Composable
fun UvScaleBar(uv: Double?, modifier: Modifier = Modifier) {
    val palette = LocalRasitPalette.current
    val finite = uv?.takeIf { it.isFinite() && it >= 0.0 }
    val clamped = finite?.coerceIn(0.0, UV_SCALE_MAX.toDouble())
    val description = if (finite != null && clamped != null) {
        "UV ölçeği: ${Units.formatUv(finite)}, ${Units.uvCategory(finite)}, " +
            "0–${UV_SCALE_MAX.toInt()} aralığında ${Units.formatUv(clamped)}"
    } else {
        "UV ölçeği: veri yok"
    }
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(10.dp)
            .semantics {
                contentDescription = description
                if (clamped != null) {
                    progressBarRangeInfo = ProgressBarRangeInfo(
                        current = clamped.toFloat(),
                        range = 0f..UV_SCALE_MAX
                    )
                }
            }
    ) {
        val markerRadius = 3.dp.toPx()
        val strokeWidth = 3.dp.toPx()
        val cy = size.height / 2f
        val startX = markerRadius
        val endX = size.width - markerRadius
        val usable = (endX - startX).coerceAtLeast(1f)
        drawLine(
            color = palette.border,
            start = Offset(startX, cy),
            end = Offset(endX, cy),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round
        )
        // Kategori sınırları (3, 6, 8) ince çentiklerle gösterilir.
        listOf(3f, 6f, 8f).forEach { threshold ->
            val x = startX + (threshold / UV_SCALE_MAX) * usable
            drawLine(
                color = palette.muted.copy(alpha = 0.55f),
                start = Offset(x, cy - 3.dp.toPx()),
                end = Offset(x, cy + 3.dp.toPx()),
                strokeWidth = 1.dp.toPx()
            )
        }
        if (clamped != null) {
            val markerX = startX + (clamped / UV_SCALE_MAX).toFloat() * usable
            drawLine(
                color = palette.accent,
                start = Offset(startX, cy),
                end = Offset(markerX, cy),
                strokeWidth = strokeWidth,
                cap = StrokeCap.Round
            )
            drawCircle(
                color = palette.background,
                radius = markerRadius + 1.5.dp.toPx(),
                center = Offset(markerX, cy)
            )
            drawCircle(color = palette.text, radius = markerRadius, center = Offset(markerX, cy))
        }
    }
}

/**
 * Metrik kartı veya haftalık gün için açılan detay bottom sheet'i.
 * Geri tuşu ve dışarı dokunma Material3 [ModalBottomSheet] tarafından
 * [onDismiss] ile kapatılır.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MetricDetailSheet(
    target: MetricDetailTarget,
    forecast: Forecast,
    settings: Settings,
    onDismiss: () -> Unit
) {
    val palette = LocalRasitPalette.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = palette.background,
        contentColor = palette.text,
        tonalElevation = 0.dp,
        dragHandle = { BottomSheetDefaults.DragHandle(color = palette.border) }
    ) {
        when (target) {
            is MetricDetailTarget.Metric -> SeriesDetailBody(target.kind, forecast, settings)
            is MetricDetailTarget.Day -> DayDetailBody(target.date, forecast, settings)
        }
    }
}

private data class ChartSample(
    val timeIso: String,
    val x: Float,
    val instantMillis: Long,
    val value: Double?
)

private data class MetricDetailModel(
    val title: String,
    val chartLabel: String,
    val samples: List<ChartSample>,
    val values: List<Double>,
    val comment: String,
    val range: ClosedFloatingPointRange<Double>,
    val rangeText: String?,
    val chartDescription: String
)

@Composable
private fun SeriesDetailBody(kind: MetricKind, forecast: Forecast, settings: Settings) {
    val palette = LocalRasitPalette.current
    val model = buildSeriesDetail(kind, forecast, settings)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp)
    ) {
        Text(
            text = model.title,
            style = MaterialTheme.typography.titleLarge,
            color = palette.text
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "Sonraki 24 saat",
            style = MaterialTheme.typography.labelMedium,
            color = palette.muted
        )
        Spacer(Modifier.height(14.dp))
        if (model.values.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = model.chartLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.muted
                )
                model.rangeText?.let { range ->
                    Text(
                        text = range,
                        style = MaterialTheme.typography.labelSmall.tnum(),
                        color = palette.muted
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            MiniLineChart(
                samples = model.samples,
                lineColor = palette.accent,
                range = model.range,
                contentDescription = model.chartDescription
            )
            Spacer(Modifier.height(4.dp))
            SeriesAxisLabels(model.samples)
        } else {
            NoDataChartBox(description = model.chartDescription)
        }
        Spacer(Modifier.height(16.dp))
        CommentCard(model.comment)
    }
}

@Composable
private fun SeriesAxisLabels(samples: List<ChartSample>) {
    val palette = LocalRasitPalette.current
    if (samples.isEmpty()) return
    val labels = listOf(
        samples.first().timeIso,
        samples.getOrNull(samples.size / 2)?.timeIso,
        samples.last().timeIso
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        labels.forEach { time ->
            Text(
                text = TimeFormat.formatClock(time),
                style = MaterialTheme.typography.labelSmall.tnum(),
                color = palette.muted
            )
        }
    }
}

@Composable
private fun NoDataChartBox(description: String) {
    val palette = LocalRasitPalette.current
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(104.dp)
            .clip(shape)
            .background(palette.surface)
            .border(1.dp, palette.border, shape)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = "24 saatlik veri yok.",
            style = MaterialTheme.typography.bodyMedium,
            color = palette.muted
        )
    }
}

@Composable
private fun CommentCard(comment: String) {
    val palette = LocalRasitPalette.current
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .border(1.dp, palette.border, shape)
            .background(palette.surface)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Text(
            text = "Yorum",
            style = MaterialTheme.typography.labelMedium,
            color = palette.muted
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = comment,
            style = MaterialTheme.typography.bodyMedium,
            color = palette.text
        )
    }
}

@Composable
private fun DayDetailBody(date: String, forecast: Forecast, settings: Settings) {
    val palette = LocalRasitPalette.current
    val index = forecast.daily.indexOfFirst { it.date == date }
    val day = forecast.daily.getOrNull(index)
    val timeline = WeatherInsights.localDayTimeline(
        hourly = forecast.hourly,
        date = date,
        timezone = forecast.timezone,
        utcOffsetSeconds = forecast.utcOffsetSeconds
    )
    val dayLengthHours = timeline?.dayLengthHours ?: 24
    val header = buildString {
        append(if (index >= 0) TimeFormat.dayLabel(index, date) else TimeFormat.weekdayName(date))
        val shortDate = TimeFormat.formatShortDate(date)
        if (shortDate != "—") append(" · ").append(shortDate)
    }
    val samples = timeline?.points?.map { point ->
        ChartSample(
            timeIso = point.hour.time,
            x = point.fraction,
            instantMillis = point.instantMillis,
            value = point.hour.temperatureC?.takeIf { it.isFinite() }
        )
    }.orEmpty()
    val values = samples.mapNotNull { it.value }
    val range = chartRange(values, minSpan = 2.0, zeroBaseline = false)
    val rangeText = if (values.isEmpty()) null else {
        "${Units.formatTemp(values.min(), settings.tempUnit)} – " +
            "${Units.formatTemp(values.max(), settings.tempUnit)}"
    }
    val partial = timeline != null && timeline.points.size < timeline.dayLengthHours
    val chartDescription = if (values.isEmpty()) {
        "Bu gün için 24 saatlik sıcaklık grafiği verisi yok."
    } else {
        buildString {
            append("24 saatlik sıcaklık grafiği: en düşük ")
            append(Units.formatTemp(values.min(), settings.tempUnit))
            append(", en yüksek ")
            append(Units.formatTemp(values.max(), settings.tempUnit))
            append(". Yerel gün $dayLengthHours saat.")
            if (partial) append(" Kısmi veri; eksik saatler boş bırakıldı.")
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp)
    ) {
        Text(
            text = header,
            style = MaterialTheme.typography.titleLarge,
            color = palette.text
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = if (dayLengthHours == 24) {
                "Yerel gün · 24 saat"
            } else {
                "Yerel gün · $dayLengthHours saat (yaz saati geçişi)"
            },
            style = MaterialTheme.typography.labelMedium,
            color = palette.muted
        )
        Spacer(Modifier.height(14.dp))
        if (values.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "24 saatlik sıcaklık",
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.muted
                )
                rangeText?.let { range ->
                    Text(
                        text = range,
                        style = MaterialTheme.typography.labelSmall.tnum(),
                        color = palette.muted
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            MiniLineChart(
                samples = samples,
                lineColor = palette.accent,
                range = range,
                contentDescription = chartDescription
            )
            Spacer(Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                listOf("00:00", "12:00", "24:00").forEach { label ->
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall.tnum(),
                        color = palette.muted
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            CommentCard(dayComment(day, timeline, values, settings))
        } else {
            DayFallbackCard(day, settings)
        }
    }
}

private fun dayComment(
    day: DailyPoint?,
    timeline: LocalDayTimeline?,
    values: List<Double>,
    settings: Settings
): String {
    val timelineHours = timeline?.points?.map { it.hour }.orEmpty()
    val minTemp = values.minOrNull()
    val maxTemp = values.maxOrNull()
    val dailyPrecip = day?.precipitationSumMm?.takeIf { it.isFinite() && it >= 0.0 }
    val hourlyPrecip = timelineHours.mapNotNull {
        it.precipitationMm?.takeIf { value -> value.isFinite() && value >= 0.0 }
    }
    return buildString {
        if (minTemp != null && maxTemp != null) {
            if (minTemp == maxTemp) {
                append("Gün boyunca sıcaklık ${Units.formatTemp(minTemp, settings.tempUnit)} civarında.")
            } else {
                append("Gün boyunca sıcaklık ${Units.formatTemp(minTemp, settings.tempUnit)} – ")
                append("${Units.formatTemp(maxTemp, settings.tempUnit)} arasında.")
            }
        }
        val precipText = when {
            dailyPrecip != null && dailyPrecip > 0.0 ->
                " Günlük toplam yağış ${Units.formatPrecip(dailyPrecip)}."
            dailyPrecip != null -> " Yağış beklenmiyor."
            hourlyPrecip.isNotEmpty() && hourlyPrecip.sum() > 0.0 ->
                " Saatlik verilere göre toplam yağış ${Units.formatPrecip(hourlyPrecip.sum())}."
            hourlyPrecip.isNotEmpty() -> " Yağış beklenmiyor."
            else -> ""
        }
        append(precipText)
        timeline?.let { t ->
            if (t.dayLengthHours != 24) {
                append(" Bu gün yerel saatle ${t.dayLengthHours} saat sürüyor.")
            }
            if (t.points.size < t.dayLengthHours) {
                append(" Bazı saatlerde veri yok; grafikte boşluklar korunuyor.")
            }
        }
    }.trim()
}

@Composable
private fun DayFallbackCard(day: DailyPoint?, settings: Settings) {
    val palette = LocalRasitPalette.current
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .border(1.dp, palette.border, shape)
            .background(palette.surface)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Text(
            text = "Saatlik veri yok",
            style = MaterialTheme.typography.labelLarge,
            color = palette.text
        )
        if (day == null) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Bu gün için günlük özet verisi de yok.",
                style = MaterialTheme.typography.bodyMedium,
                color = palette.muted
            )
        } else {
            val summary = WeatherInsights.dailyFallbackSummary(day, settings.tempUnit)
            Spacer(Modifier.height(4.dp))
            Text(
                text = summary.tempRange,
                style = MaterialTheme.typography.bodyMedium.tnum(),
                color = palette.text
            )
            summary.precipitation?.let { precipitation ->
                Spacer(Modifier.height(2.dp))
                Text(
                    text = precipitation,
                    style = MaterialTheme.typography.bodyMedium.tnum(),
                    color = palette.muted
                )
            }
        }
    }
}

@Composable
private fun MiniLineChart(
    samples: List<ChartSample>,
    lineColor: Color,
    range: ClosedFloatingPointRange<Double>,
    contentDescription: String,
    modifier: Modifier = Modifier
) {
    val palette = LocalRasitPalette.current
    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(120.dp)
            .semantics { this.contentDescription = contentDescription }
    ) {
        val left = 6.dp.toPx()
        val right = size.width - 6.dp.toPx()
        val top = 10.dp.toPx()
        val bottom = size.height - 10.dp.toPx()
        val chartWidth = (right - left).coerceAtLeast(1f)
        val chartHeight = (bottom - top).coerceAtLeast(1f)
        for (i in 0..2) {
            val y = top + chartHeight * i / 2f
            drawLine(
                color = palette.border.copy(alpha = if (i == 2) 0.9f else 0.5f),
                start = Offset(left, y),
                end = Offset(right, y),
                strokeWidth = 1.dp.toPx(),
                pathEffect = if (i == 1) {
                    PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))
                } else {
                    null
                }
            )
        }
        val minY = range.start
        val maxY = range.endInclusive
        val spanY = (maxY - minY).takeIf { it > 0.0 && it.isFinite() } ?: 1.0
        fun xOf(sample: ChartSample): Float =
            left + sample.x.coerceIn(0f, 1f) * chartWidth

        fun yOf(value: Double): Float {
            val fraction = ((value - minY) / spanY).coerceIn(0.0, 1.0)
            return top + (1.0 - fraction).toFloat() * chartHeight
        }

        var previous: Pair<ChartSample, Offset>? = null
        for (sample in samples) {
            val value = sample.value?.takeIf { it.isFinite() }
            if (value == null) {
                previous = null
                continue
            }
            val point = Offset(xOf(sample), yOf(value))
            val prev = previous
            if (prev != null) {
                val delta = sample.instantMillis - prev.first.instantMillis
                if (delta in 1L..WeatherInsights.GAP_THRESHOLD_MILLIS) {
                    drawLine(
                        color = lineColor,
                        start = prev.second,
                        end = point,
                        strokeWidth = 2.5.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
            }
            previous = sample to point
        }
        // Nokta işaretleri: kısmi veride tek başına kalan değerler görünür kalır.
        for (sample in samples) {
            val value = sample.value?.takeIf { it.isFinite() } ?: continue
            drawCircle(
                color = lineColor,
                radius = 2.2.dp.toPx(),
                center = Offset(xOf(sample), yOf(value))
            )
        }
    }
}

private fun buildSeriesDetail(
    kind: MetricKind,
    forecast: Forecast,
    settings: Settings
): MetricDetailModel {
    val hours = ForecastSelector.next24Hours(forecast)
    val zone = WeatherInsights.resolveZone(forecast.timezone, forecast.utcOffsetSeconds)
    val samples = when (kind) {
        MetricKind.PRECIPITATION -> buildSamples(hours, zone) {
            it.precipitationMm?.takeIf { value -> value.isFinite() && value >= 0.0 }
        }
        MetricKind.WIND -> buildSamples(hours, zone) {
            it.windSpeedKmh?.takeIf { value -> value.isFinite() && value >= 0.0 }
        }
        MetricKind.HUMIDITY -> buildSamples(hours, zone) {
            it.humidityPercent?.takeIf { value -> value in 0..100 }?.toDouble()
        }
        MetricKind.PRESSURE -> buildSamples(hours, zone) {
            it.pressureHpa?.takeIf { value -> value.isFinite() }
        }
        MetricKind.DEW_POINT -> buildSamples(hours, zone) {
            WeatherInsights.dewPointFromHumidity(it.temperatureC, it.humidityPercent)
        }
        MetricKind.UV -> buildSamples(hours, zone) {
            it.uvIndex?.takeIf { value -> value.isFinite() && value >= 0.0 }
        }
    }
    val values = samples.mapNotNull { it.value }
    val minValue = values.minOrNull()
    val maxValue = values.maxOrNull()

    val title: String
    val chartLabel: String
    val comment: String
    val range: ClosedFloatingPointRange<Double>
    val rangeText: String?

    when (kind) {
        MetricKind.PRECIPITATION -> {
            title = "Yağış"
            chartLabel = "24 saatlik yağış (mm)"
            val total = values.sum()
            val peak = samples.maxByOrNull { it.value ?: Double.NEGATIVE_INFINITY }
            val max = maxValue ?: 0.0
            comment = when {
                values.isEmpty() -> "24 saatlik yağış verisi yok."
                max <= 0.0 -> "Önümüzdeki 24 saatte yağış beklenmiyor."
                else -> "24 saatte toplam ${Units.formatPrecip(total)} yağış bekleniyor; " +
                    "en yüksek ${Units.formatPrecip(max)} (${TimeFormat.formatClock(peak?.timeIso)})."
            }
            range = chartRange(values, minSpan = 0.5, zeroBaseline = true)
            rangeText = when {
                values.isEmpty() -> null
                max <= 0.0 -> "Yağış yok"
                else -> "Toplam ${Units.formatPrecip(total)}"
            }
        }
        MetricKind.WIND -> {
            title = "Rüzgâr"
            chartLabel = "24 saatlik rüzgâr (${settings.windUnit.label})"
            val max = maxValue
            val peak = samples.maxByOrNull { it.value ?: Double.NEGATIVE_INFINITY }
            val direction = WeatherInsights.windCompass(forecast.current.windDirectionDeg)
            val gust = forecast.current.windGustsKmh
                ?.takeIf { it.isFinite() }
                ?.let { Units.formatWind(it, settings.windUnit) }
            comment = if (max == null) {
                "24 saatlik rüzgâr verisi yok."
            } else {
                buildString {
                    append("En yüksek rüzgâr ${Units.formatWind(max, settings.windUnit)}")
                    append(" (${TimeFormat.formatClock(peak?.timeIso)})")
                    if (gust != null) append("; anlık hamle $gust")
                    if (direction != null) append(". Yön: ${direction.label} (${direction.name})")
                    append(".")
                }
            }
            range = chartRange(values, minSpan = 5.0, zeroBaseline = true)
            rangeText = if (minValue != null && max != null) {
                "${Units.formatWind(minValue, settings.windUnit)} – " +
                    Units.formatWind(max, settings.windUnit)
            } else {
                null
            }
        }
        MetricKind.HUMIDITY -> {
            title = "Nem"
            chartLabel = "24 saatlik bağıl nem (%)"
            val comfort = WeatherInsights.humidityContextLabel(
                forecast.current.humidityPercent,
                forecast.current.temperatureC,
                forecast.current.dewPointC
            )
            comment = if (minValue == null || maxValue == null) {
                "24 saatlik nem verisi yok."
            } else {
                buildString {
                    if (minValue == maxValue) {
                        append("Nem 24 saat boyunca %${Units.formatNumber(minValue, 0)} civarında.")
                    } else {
                        append("Nem %${Units.formatNumber(minValue, 0)} – ")
                        append("%${Units.formatNumber(maxValue, 0)} arasında değişiyor.")
                    }
                    if (comfort.isNotBlank()) append(" Şu an: $comfort.")
                }
            }
            range = chartRange(values, minSpan = 10.0, zeroBaseline = false)
            rangeText = if (minValue != null && maxValue != null) {
                "${Units.formatHumidity(minValue.roundToInt())} – " +
                    Units.formatHumidity(maxValue.roundToInt())
            } else {
                null
            }
        }
        MetricKind.PRESSURE -> {
            title = "Basınç"
            chartLabel = "24 saatlik basınç (hPa)"
            val trend = WeatherInsights.pressureTrend(forecast.hourly, forecast.current.time)
            val level = WeatherInsights.pressureLevelLabel(forecast.current.pressureHpa)
            comment = if (values.isEmpty()) {
                "24 saatlik basınç verisi yok."
            } else {
                buildString {
                    if (trend == null) {
                        append("Son 3 saatlik eğilim için yeterli veri yok.")
                    } else {
                        val amount = Units.formatNumber(abs(trend.deltaHpa), 1)
                        when (trend.direction) {
                            PressureDirection.RISING ->
                                append("Son 3 saatte basınç $amount hPa yükseldi.")
                            PressureDirection.FALLING ->
                                append("Son 3 saatte basınç $amount hPa düştü.")
                            PressureDirection.STEADY ->
                                append("Son 3 saatte basınç sabit kaldı ($amount hPa değişim).")
                        }
                    }
                    if (level != null) {
                        append(" Anlık basınç ${Units.formatPressure(forecast.current.pressureHpa)} ($level).")
                    }
                }
            }
            range = chartRange(values, minSpan = 2.0, zeroBaseline = false)
            rangeText = if (minValue != null && maxValue != null) {
                "${Units.formatPressure(minValue)} – ${Units.formatPressure(maxValue)}"
            } else {
                null
            }
        }
        MetricKind.DEW_POINT -> {
            title = "Çiy noktası"
            chartLabel = "24 saatlik çiy noktası"
            val comfort = WeatherInsights.dewPointComfortLabel(
                forecast.current.temperatureC,
                forecast.current.dewPointC
            )
            comment = if (minValue == null || maxValue == null) {
                "24 saatlik çiy noktası verisi yok."
            } else {
                buildString {
                    if (minValue == maxValue) {
                        append("Çiy noktası 24 saat boyunca ")
                        append("${Units.formatTemp(minValue, settings.tempUnit)} civarında.")
                    } else {
                        append("Çiy noktası 24 saatte ")
                        append("${Units.formatTemp(minValue, settings.tempUnit)} – ")
                        append("${Units.formatTemp(maxValue, settings.tempUnit)} arasında.")
                    }
                    when (comfort) {
                        "Kırağı riski" ->
                            append(" Kırağı riski var; hassas yüzeylere dikkat edin.")
                        "" -> Unit
                        else -> append(" Şu an: $comfort.")
                    }
                }
            }
            range = chartRange(values, minSpan = 2.0, zeroBaseline = false)
            rangeText = if (minValue != null && maxValue != null) {
                "${Units.formatTemp(minValue, settings.tempUnit)} – " +
                    Units.formatTemp(maxValue, settings.tempUnit)
            } else {
                null
            }
        }
        MetricKind.UV -> {
            title = "UV"
            chartLabel = "24 saatlik UV indeksi (0–11)"
            val peak = samples.maxByOrNull { it.value ?: Double.NEGATIVE_INFINITY }
            comment = if (maxValue == null) {
                "24 saatlik UV verisi yok."
            } else {
                buildString {
                    append("En yüksek UV ${Units.formatUv(maxValue)} ")
                    append("(${Units.uvCategory(maxValue)}) ")
                    append("${TimeFormat.formatClock(peak?.timeIso)} civarında.")
                    when {
                        maxValue >= 6.0 -> append(" Güneşten korunun.")
                        maxValue >= 3.0 -> append(" Öğle saatlerinde gölge tercih edin.")
                        else -> append(" UV düşük.")
                    }
                }
            }
            range = chartRange(values, minSpan = 1.0, zeroBaseline = true)
            rangeText = if (minValue != null && maxValue != null) {
                "${Units.formatUv(minValue)} – ${Units.formatUv(maxValue)}"
            } else {
                null
            }
        }
    }

    val chartDescription = if (values.isEmpty() || minValue == null || maxValue == null) {
        "24 saatlik $title grafiği: veri yok."
    } else {
        "24 saatlik $title grafiği: en düşük ${formatMetricValue(kind, minValue, settings)}, " +
            "en yüksek ${formatMetricValue(kind, maxValue, settings)}."
    }
    return MetricDetailModel(
        title = title,
        chartLabel = chartLabel,
        samples = samples,
        values = values,
        comment = comment,
        range = range,
        rangeText = rangeText,
        chartDescription = chartDescription
    )
}

private fun formatMetricValue(kind: MetricKind, value: Double, settings: Settings): String =
    when (kind) {
        MetricKind.PRECIPITATION -> Units.formatPrecip(value)
        MetricKind.WIND -> Units.formatWind(value, settings.windUnit)
        MetricKind.HUMIDITY -> Units.formatHumidity(value.roundToInt())
        MetricKind.PRESSURE -> Units.formatPressure(value)
        MetricKind.DEW_POINT -> Units.formatTemp(value, settings.tempUnit)
        MetricKind.UV -> Units.formatUv(value)
    }

/**
 * Sonraki 24 saat noktalarını şehrin saat dilimindeki gerçek anlara göre
 * ölçekler. Yaz saati geçişindeki tekrarlanan yerel saatler sırayla çözülür;
 * eksik saatler x ekseninde boşluk bırakır.
 */
private fun buildSamples(
    hours: List<HourlyPoint>,
    zone: ZoneId,
    selector: (HourlyPoint) -> Double?
): List<ChartSample> {
    val parsed = hours.mapNotNull { hour ->
        val local = WeatherInsights.parseIsoDateTime(hour.time) ?: return@mapNotNull null
        local to hour
    }.sortedBy { it.first }
    if (parsed.isEmpty()) return emptyList()
    val seen = HashMap<LocalDateTime, Int>()
    val timed = parsed.mapNotNull { (local, hour) ->
        val occurrence = seen[local] ?: 0
        seen[local] = occurrence + 1
        val offsets = zone.rules.getValidOffsets(local)
        val offset = when {
            offsets.isEmpty() -> return@mapNotNull null
            occurrence < offsets.size -> offsets[occurrence]
            else -> offsets.last()
        }
        Triple(
            local.toInstant(offset).toEpochMilli(),
            hour,
            selector(hour)?.takeIf { it.isFinite() }
        )
    }.sortedBy { it.first }
    if (timed.isEmpty()) return emptyList()
    val firstMillis = timed.first().first
    val lastMillis = timed.last().first
    val span = (lastMillis - firstMillis).coerceAtLeast(1L)
    return timed.map { (millis, hour, value) ->
        ChartSample(
            timeIso = hour.time,
            x = if (timed.size == 1) 0.5f else {
                ((millis - firstMillis).toDouble() / span.toDouble()).toFloat()
            },
            instantMillis = millis,
            value = value
        )
    }
}

private fun chartRange(
    values: List<Double>,
    minSpan: Double,
    zeroBaseline: Boolean
): ClosedFloatingPointRange<Double> {
    val finite = values.filter { it.isFinite() }
    if (finite.isEmpty()) return 0.0..1.0
    val rawMin = finite.min()
    val rawMax = finite.max()
    if (zeroBaseline) {
        val upper = maxOf(rawMax, minSpan)
        return 0.0..maxOf(upper * 1.12, minSpan)
    }
    val span = rawMax - rawMin
    if (span < minSpan) {
        val center = (rawMax + rawMin) / 2.0
        return (center - minSpan / 2.0)..(center + minSpan / 2.0)
    }
    val pad = maxOf(span * 0.12, 0.01)
    return (rawMin - pad)..(rawMax + pad)
}
