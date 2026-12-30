package com.lyldz.rasit.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lyldz.rasit.data.model.Forecast
import com.lyldz.rasit.ui.theme.LocalRasitPalette
import com.lyldz.rasit.ui.theme.LocalReducedMotion
import com.lyldz.rasit.ui.theme.tnum
import com.lyldz.rasit.util.SunArcCalculator
import com.lyldz.rasit.util.SunArcState
import com.lyldz.rasit.util.SunPhase
import kotlin.math.PI
import kotlin.math.sin

/**
 * Minimalist yatay "Gün Işığı Yayı" kartı.
 *
 * Ufuk çizgisi üzerindeki yayda güneşin anlık konumunu, toplam gün ışığı süresini ve
 * gün doğumuna/batımına kalan süreyi gösterir. Gündüz vurgusu [LocalRasitPalette.current]
 * `accent`, gece vurgusu `warn` rengidir. Hesaplanabilir veri yoksa hiçbir şey çizmez.
 * [LocalReducedMotion] açıkken konum animasyonsuz uygulanır.
 */
@Composable
fun SunArc(
    forecast: Forecast,
    modifier: Modifier = Modifier,
    nowEpochMillis: Long = System.currentTimeMillis()
) {
    val palette = LocalRasitPalette.current
    val reducedMotion = LocalReducedMotion.current
    val state = SunArcCalculator.compute(forecast, nowEpochMillis) ?: return
    val activeColor = if (state.isDay) palette.accent else palette.warn
    val animatedProgress by animateFloatAsState(
        targetValue = state.progress,
        animationSpec = if (reducedMotion) snap() else tween(durationMillis = 600),
        label = "sunArcProgress"
    )
    val progress = if (reducedMotion) state.progress else animatedProgress
    val remainingText = remainingLabel(state)
    val description = buildString {
        append("Gün ışığı: gün doğumu ").append(state.sunriseClock)
        append(", gün batımı ").append(state.sunsetClock)
        append(". Toplam gün ışığı ").append(SunArcCalculator.formatDuration(state.daylightMinutes))
        append(". ").append(remainingText).append(".")
        if (!state.isDay) append(" Şu an gece.")
    }
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .border(1.dp, palette.border, shape)
            .background(palette.surface)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .semantics(mergeDescendants = true) { contentDescription = description }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Gün ışığı",
                style = MaterialTheme.typography.labelMedium,
                color = palette.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = SunArcCalculator.formatDuration(state.daylightMinutes),
                style = MaterialTheme.typography.labelMedium.tnum(),
                color = palette.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.End,
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(6.dp))
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
        ) {
            val w = size.width
            val h = size.height
            val strokeWidth = 1.5.dp.toPx()
            val horizonY = h - 8.dp.toPx()
            val topY = 8.dp.toPx()
            val arcHeight = (horizonY - topY).coerceAtLeast(1f)
            val horizontalInset = 8.dp.toPx()
            val left = horizontalInset
            val right = (w - horizontalInset).coerceAtLeast(left + 1f)
            fun pointAt(t: Float): Offset {
                val clamped = t.coerceIn(0f, 1f)
                val x = left + (right - left) * clamped
                val y = horizonY - sin(PI * clamped).toFloat() * arcHeight
                return Offset(x, y)
            }
            fun arcPath(end: Float): Path {
                val path = Path()
                val clampedEnd = end.coerceIn(0f, 1f)
                if (clampedEnd <= 0f) return path
                val steps = 48
                val count = (steps * clampedEnd).toInt().coerceAtLeast(1)
                for (i in 0..count) {
                    val point = pointAt(clampedEnd * i / count)
                    if (i == 0) path.moveTo(point.x, point.y) else path.lineTo(point.x, point.y)
                }
                return path
            }
            val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
            drawLine(
                color = palette.border,
                start = Offset(0f, horizonY),
                end = Offset(w, horizonY),
                strokeWidth = 1.dp.toPx()
            )
            drawPath(
                path = arcPath(1f),
                color = palette.border,
                style = Stroke(
                    width = 1.dp.toPx(),
                    cap = StrokeCap.Round,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx()))
                )
            )
            if (progress > 0f) {
                drawPath(
                    path = arcPath(progress),
                    color = activeColor,
                    style = stroke
                )
            }
            val marker = pointAt(progress)
            if (state.isDay) {
                drawCircle(
                    color = activeColor.copy(alpha = 0.18f),
                    radius = 9.dp.toPx(),
                    center = marker
                )
                drawCircle(
                    color = activeColor,
                    radius = 4.dp.toPx(),
                    center = marker
                )
            } else {
                drawCircle(
                    color = activeColor,
                    radius = 4.dp.toPx(),
                    center = marker,
                    style = Stroke(width = strokeWidth)
                )
                drawCircle(
                    color = activeColor,
                    radius = 1.5.dp.toPx(),
                    center = marker
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = state.sunriseClock,
                style = MaterialTheme.typography.labelSmall.tnum(),
                color = palette.muted,
                maxLines = 1
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = remainingText,
                style = MaterialTheme.typography.labelMedium.tnum(),
                color = activeColor,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = state.sunsetClock,
                style = MaterialTheme.typography.labelSmall.tnum(),
                color = palette.muted,
                maxLines = 1
            )
        }
    }
}

private fun remainingLabel(state: SunArcState): String {
    val duration = SunArcCalculator.formatDuration(state.remainingMinutes)
    return when (state.phase) {
        SunPhase.BEFORE_SUNRISE, SunPhase.AFTER_SUNSET ->
            if (state.remainingMinutes < 1L) "Gün doğumuna az kaldı"
            else "Gün doğumuna $duration kaldı"
        SunPhase.DAY ->
            if (state.remainingMinutes < 1L) "Gün batımına az kaldı"
            else "Gün batımına $duration kaldı"
    }
}
