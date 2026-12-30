package com.lyldz.rasit.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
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
import androidx.glance.layout.Column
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
    val background = DayNightColor(day = Color(0xFFF5F4EF), night = Color(0xFF000000))
    val surface = DayNightColor(day = Color(0xFFECEAE2), night = Color(0xFF101214))
    val text = DayNightColor(day = Color(0xFF17191C), night = Color(0xFFECEBE6))
    val muted = DayNightColor(day = Color(0xFF535A61), night = Color(0xFF98A1A8))
    val accent = DayNightColor(day = Color(0xFF285875), night = Color(0xFF6BA4C8))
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

class RasitSmallWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = RasitSmallWidget()
}

class RasitMediumWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = RasitMediumWidget()
}

/** Widget güncelleme sınırı; testlerde sahte uygulama ile değiştirilebilir. */
interface WidgetUpdater {
    suspend fun updateAll()
}

class GlanceWidgetUpdater(private val context: Context) : WidgetUpdater {
    override suspend fun updateAll() {
        for (widget in listOf(RasitSmallWidget(), RasitMediumWidget())) {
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
