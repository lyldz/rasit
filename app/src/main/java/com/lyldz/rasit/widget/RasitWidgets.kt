package com.lyldz.rasit.widget

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.color.ColorProvider as DayNightColor
import androidx.glance.unit.ColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.text.FontFamily
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.lyldz.rasit.MainActivity
import com.lyldz.rasit.util.TimeFormat
import com.lyldz.rasit.util.Units
import kotlinx.coroutines.CancellationException

/** Arduaz & Taş paleti (Glance renk sağlayıcıları). */
private object WidgetPalette {
    val background = DayNightColor(
        day = Color(WidgetPaletteSpec.LIGHT_BACKGROUND),
        night = Color(WidgetPaletteSpec.DARK_BACKGROUND)
    )
    val surface = DayNightColor(
        day = Color(WidgetPaletteSpec.LIGHT_SURFACE),
        night = Color(WidgetPaletteSpec.DARK_SURFACE)
    )
    val text = DayNightColor(
        day = Color(WidgetPaletteSpec.LIGHT_TEXT),
        night = Color(WidgetPaletteSpec.DARK_TEXT)
    )
    val muted = DayNightColor(
        day = Color(WidgetPaletteSpec.LIGHT_MUTED),
        night = Color(WidgetPaletteSpec.DARK_MUTED)
    )
    val accent = DayNightColor(
        day = Color(WidgetPaletteSpec.LIGHT_ACCENT),
        night = Color(WidgetPaletteSpec.DARK_ACCENT)
    )
    val warn = DayNightColor(
        day = Color(WidgetPaletteSpec.LIGHT_WARN),
        night = Color(WidgetPaletteSpec.DARK_WARN)
    )
}

private fun textStyle(
    color: ColorProvider,
    size: Int,
    bold: Boolean = false,
    numeric: Boolean = false
): TextStyle = TextStyle(
    color = color,
    fontSize = size.sp,
    fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
    fontFamily = if (numeric) FontFamily.Monospace else FontFamily.SansSerif
)

private fun openAppAction(context: Context) =
    actionStartActivity(Intent(context, MainActivity::class.java))

@Composable
private fun SmallContent(context: Context, data: WidgetData?) {
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(WidgetPalette.background)
            .padding(12.dp)
            .clickable(openAppAction(context)),
        verticalAlignment = Alignment.Vertical.CenterVertically
    ) {
        if (data == null) {
            Text("Rasıt", style = textStyle(WidgetPalette.text, 15, bold = true))
            Spacer(GlanceModifier.height(4.dp))
            Text("Şehir ekleyip veriyi yenileyin.", style = textStyle(WidgetPalette.muted, 12))
            return@Column
        }
        Text(
            text = data.cityName,
            style = textStyle(WidgetPalette.muted, 12),
            maxLines = 1
        )
        Spacer(GlanceModifier.height(6.dp))
        Text(
            text = Units.formatTemp(data.temperatureC, data.tempUnit),
            style = textStyle(WidgetPalette.text, 34, bold = true, numeric = true),
            maxLines = 1
        )
        Spacer(GlanceModifier.height(2.dp))
        Text(
            text = data.condition,
            style = textStyle(WidgetPalette.muted, 13),
            maxLines = 1
        )
    }
}

@Composable
private fun MediumContent(context: Context, data: WidgetData?) {
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(WidgetPalette.background)
            .padding(12.dp)
            .clickable(openAppAction(context))
    ) {
        if (data == null) {
            Text("Rasıt", style = textStyle(WidgetPalette.text, 15, bold = true))
            Spacer(GlanceModifier.height(4.dp))
            Text("Şehir ekleyip veriyi yenileyin.", style = textStyle(WidgetPalette.muted, 12))
            return@Column
        }
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.Vertical.CenterVertically
        ) {
            Column(modifier = GlanceModifier.defaultWeight()) {
                Text(data.cityName, style = textStyle(WidgetPalette.text, 14, bold = true), maxLines = 1)
                Spacer(GlanceModifier.height(2.dp))
                Text(data.condition, style = textStyle(WidgetPalette.muted, 12), maxLines = 1)
                Spacer(GlanceModifier.height(2.dp))
                Text(
                    text = "Güncellendi ${TimeFormat.formatLocalClock(data.updatedAt, data.utcOffsetSeconds)}",
                    style = textStyle(WidgetPalette.muted, 11, numeric = true),
                    maxLines = 1
                )
            }
            Text(
                text = Units.formatTemp(data.temperatureC, data.tempUnit),
                style = textStyle(WidgetPalette.accent, 32, bold = true, numeric = true),
                maxLines = 1
            )
        }
        Spacer(GlanceModifier.height(10.dp))
        if (data.hourly.isEmpty()) {
            Text(
                text = "Saatlik veri yok.",
                style = textStyle(WidgetPalette.muted, 11),
                maxLines = 1
            )
        } else Row(
            modifier = GlanceModifier
                .fillMaxWidth()
                .background(WidgetPalette.surface)
                .padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.Vertical.CenterVertically
        ) {
            data.hourly.forEach { hour ->
                Column(
                    modifier = GlanceModifier.defaultWeight().padding(horizontal = 2.dp),
                    horizontalAlignment = Alignment.Horizontal.CenterHorizontally
                ) {
                    Text(
                        text = hour.time.take(16).let { if (it.length >= 16) it.substring(11, 16) else it },
                        style = textStyle(WidgetPalette.muted, 11, numeric = true),
                        maxLines = 1
                    )
                    Spacer(GlanceModifier.height(2.dp))
                    Text(
                        text = Units.formatTemp(hour.temperatureC, data.tempUnit),
                        style = textStyle(WidgetPalette.text, 13, bold = true, numeric = true),
                        maxLines = 1
                    )
                    Spacer(GlanceModifier.height(2.dp))
                    Text(
                        text = hour.precipitationProbability?.takeIf { it >= 10 }?.let { "%$it" } ?: " ",
                        style = textStyle(WidgetPalette.accent, 11, numeric = true),
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun CurveContent(
    data: WidgetData?,
    model: WidgetCurveModel?,
    curveBitmap: Bitmap?
) {
    // Glance composition içinde Compose UI LocalContext kullanılmaz; Glance'ın kendi
    // sağladığı LocalContext (#3 P1-01 regresyonu) kullanılır.
    val context = LocalContext.current
    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .background(WidgetPalette.background)
            .padding(10.dp)
            .clickable(openAppAction(context))
    ) {
        if (data == null) {
            Text("Rasıt", style = textStyle(WidgetPalette.text, 15, bold = true))
            Spacer(GlanceModifier.height(4.dp))
            Text("Şehir ekleyip veriyi yenileyin.", style = textStyle(WidgetPalette.muted, 12))
            return@Column
        }
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.Vertical.CenterVertically
        ) {
            Column(modifier = GlanceModifier.defaultWeight()) {
                Text(
                    text = data.cityName,
                    style = textStyle(WidgetPalette.text, 13, bold = true),
                    maxLines = 1
                )
                Text(
                    text = data.condition,
                    style = textStyle(WidgetPalette.muted, 11),
                    maxLines = 1
                )
            }
            Text(
                text = Units.formatTemp(data.temperatureC, data.tempUnit),
                style = textStyle(WidgetPalette.accent, 24, bold = true, numeric = true),
                maxLines = 1
            )
        }
        Spacer(GlanceModifier.height(4.dp))
        if (model == null || !model.hasTemperatureCurve) {
            Box(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .height(44.dp)
                    .background(WidgetPalette.surface)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Column {
                    Text(
                        text = "Tahmin verisi yok.",
                        style = textStyle(WidgetPalette.text, 12, bold = true),
                        maxLines = 1
                    )
                    Spacer(GlanceModifier.height(2.dp))
                    Text(
                        text = "Saatlik tahmin bulunamadı.",
                        style = textStyle(WidgetPalette.muted, 10),
                        maxLines = 1
                    )
                }
            }
        } else {
            Box(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .height(42.dp)
                    .background(WidgetPalette.surface)
                    .padding(2.dp),
                contentAlignment = Alignment.Center
            ) {
                if (curveBitmap != null) {
                    Image(
                        provider = ImageProvider(curveBitmap),
                        contentDescription = WidgetCurveMath.curveDescription(model, data.tempUnit),
                        modifier = GlanceModifier.fillMaxSize(),
                        contentScale = ContentScale.FillBounds
                    )
                } else {
                    Text(
                        text = "Grafik çizilemedi.",
                        style = textStyle(WidgetPalette.muted, 11),
                        maxLines = 1
                    )
                }
            }
            Spacer(GlanceModifier.height(3.dp))
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.Vertical.CenterVertically
            ) {
                model.hours.forEachIndexed { index, hour ->
                    Column(
                        modifier = GlanceModifier.defaultWeight(),
                        horizontalAlignment = Alignment.Horizontal.CenterHorizontally
                    ) {
                        Text(
                            text = WidgetCurveMath.formatHourLabel(index, hour.time),
                            style = textStyle(WidgetPalette.muted, 9, numeric = true),
                            maxLines = 1
                        )
                        Text(
                            text = Units.formatTemp(hour.temperatureC, data.tempUnit),
                            style = textStyle(WidgetPalette.text, 10, bold = true, numeric = true),
                            maxLines = 1
                        )
                    }
                }
            }
            Spacer(GlanceModifier.height(3.dp))
            val summary = model.rainSummary
            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.Vertical.CenterVertically
            ) {
                Text(
                    text = WidgetCurveMath.rainSummaryText(summary),
                    modifier = GlanceModifier.defaultWeight(),
                    style = textStyle(
                        if (summary.hasRain) WidgetPalette.warn else WidgetPalette.muted,
                        11,
                        bold = summary.hasRain,
                        numeric = true
                    ),
                    maxLines = 1
                )
                Text(
                    text = "Güncellendi ${TimeFormat.formatLocalClock(data.updatedAt, data.utcOffsetSeconds)}",
                    style = textStyle(WidgetPalette.muted, 9, numeric = true),
                    maxLines = 1
                )
            }
        }
    }
}

class RasitSmallWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val data = WidgetDataLoader.load(context)
        provideContent { SmallContent(context, data) }
    }
}

class RasitMediumWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val data = WidgetDataLoader.load(context)
        provideContent { MediumContent(context, data) }
    }
}

class RasitCurveWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val data = WidgetDataLoader.load(context)
        val model = data?.let { WidgetCurveMath.buildModel(it.curveHours) }
        val bitmap = model
            ?.takeIf { it.hasTemperatureCurve }
            ?.let { safeModel ->
                try {
                    WidgetCurveRenderer.render(
                        safeModel,
                        WidgetCurveRenderer.isNightMode(context)
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            }
        provideContent { CurveContent(data, model, bitmap) }
    }
}

class RasitSmallWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = RasitSmallWidget()
}

class RasitMediumWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = RasitMediumWidget()
}

class RasitCurveWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = RasitCurveWidget()
}

/** Widget güncelleme sınırı; testlerde sahte uygulama ile değiştirilebilir. */
interface WidgetUpdater {
    suspend fun updateAll()
}

class GlanceWidgetUpdater(private val context: Context) : WidgetUpdater {
    override suspend fun updateAll() {
        updateAllWidgets(context, widgetsForUpdate())
    }

    companion object {
        /** Üretimde güncellenen üç widget (küçük 2x2, orta 4x2, saatlik eğri 4x2). */
        internal fun widgetsForUpdate(): List<GlanceAppWidget> = listOf(
            RasitSmallWidget(),
            RasitMediumWidget(),
            RasitCurveWidget()
        )

        internal suspend fun updateAllWidgets(
            context: Context,
            widgets: List<GlanceAppWidget>
        ) {
            for (widget in widgets) {
                try {
                    widget.updateAll(context)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Widget güncellenemediyse uygulama akışını bozma.
                }
            }
        }
    }
}
