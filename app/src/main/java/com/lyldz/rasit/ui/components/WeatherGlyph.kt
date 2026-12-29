package com.lyldz.rasit.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.lyldz.rasit.ui.theme.LocalRasitPalette
import com.lyldz.rasit.util.WeatherGlyphKind
import kotlin.math.cos
import kotlin.math.sin

/** Sade çizgi hava durumu ikonu (Canvas, tek renk + vurgu). */
@Composable
fun WeatherGlyph(
    kind: WeatherGlyphKind,
    modifier: Modifier = Modifier,
    tint: Color = LocalRasitPalette.current.text,
    accent: Color = LocalRasitPalette.current.accent,
    warn: Color = LocalRasitPalette.current.warn
) {
    Canvas(modifier = modifier) {
        val s = size.minDimension
        val ox = (size.width - s) / 2f
        val oy = (size.height - s) / 2f
        val strokeWidth = (s * 0.05f).coerceAtLeast(1.2.dp.toPx())
        val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun p(x: Float, y: Float) = Offset(ox + x * s, oy + y * s)

        when (kind) {
            WeatherGlyphKind.CLEAR_DAY -> {
                val c = p(0.5f, 0.5f)
                drawCircle(tint, radius = s * 0.17f, center = c, style = stroke)
                for (i in 0 until 8) {
                    val a = Math.toRadians(i * 45.0)
                    val dx = cos(a).toFloat()
                    val dy = sin(a).toFloat()
                    drawLine(
                        tint,
                        Offset(c.x + dx * s * 0.28f, c.y + dy * s * 0.28f),
                        Offset(c.x + dx * s * 0.38f, c.y + dy * s * 0.38f),
                        strokeWidth = strokeWidth,
                        cap = StrokeCap.Round
                    )
                }
            }
            WeatherGlyphKind.CLEAR_NIGHT -> {
                drawCrescent(tint, stroke, s, ox, oy, 0.5f, 0.5f, 1f)
                drawCircle(tint, radius = s * 0.025f, center = p(0.72f, 0.30f))
                drawCircle(tint, radius = s * 0.018f, center = p(0.80f, 0.62f))
            }
            WeatherGlyphKind.CLOUDY -> {
                drawCloud(tint, stroke, s, ox, oy, dx = 0f, dy = 0f, scale = 1f)
            }
            WeatherGlyphKind.PARTLY_CLOUDY -> {
                val c = p(0.36f, 0.32f)
                drawCircle(tint, radius = s * 0.115f, center = c, style = stroke)
                val angles = listOf(180.0, 225.0, 270.0, 315.0)
                for (deg in angles) {
                    val a = Math.toRadians(deg)
                    val dx = cos(a).toFloat()
                    val dy = sin(a).toFloat()
                    drawLine(
                        tint,
                        Offset(c.x + dx * s * 0.165f, c.y + dy * s * 0.165f),
                        Offset(c.x + dx * s * 0.235f, c.y + dy * s * 0.235f),
                        strokeWidth = strokeWidth,
                        cap = StrokeCap.Round
                    )
                }
                drawCloud(tint, stroke, s, ox, oy, dx = 0.12f, dy = 0.18f, scale = 0.86f)
            }
            WeatherGlyphKind.PARTLY_CLOUDY_NIGHT -> {
                drawCrescent(tint, stroke, s, ox, oy, 0.34f, 0.30f, 0.62f)
                drawCloud(tint, stroke, s, ox, oy, dx = 0.12f, dy = 0.18f, scale = 0.86f)
            }
            WeatherGlyphKind.FOG -> {
                drawCloud(tint, stroke, s, ox, oy, dx = 0f, dy = -0.14f, scale = 0.92f)
                for (i in 0 until 3) {
                    val y = 0.74f + i * 0.085f
                    val inset = if (i == 1) 0.20f else 0.14f
                    drawLine(tint, p(inset, y), p(1f - inset, y), strokeWidth = strokeWidth, cap = StrokeCap.Round)
                }
            }
            WeatherGlyphKind.RAIN -> {
                drawCloud(tint, stroke, s, ox, oy, dx = 0f, dy = -0.12f, scale = 0.94f)
                for (i in 0 until 3) {
                    val x = 0.34f + i * 0.16f
                    drawLine(accent, p(x, 0.76f), p(x - 0.04f, 0.92f), strokeWidth = strokeWidth, cap = StrokeCap.Round)
                }
            }
            WeatherGlyphKind.SLEET -> {
                drawCloud(tint, stroke, s, ox, oy, dx = 0f, dy = -0.12f, scale = 0.94f)
                drawLine(accent, p(0.36f, 0.76f), p(0.32f, 0.90f), strokeWidth = strokeWidth, cap = StrokeCap.Round)
                drawLine(accent, p(0.64f, 0.76f), p(0.60f, 0.90f), strokeWidth = strokeWidth, cap = StrokeCap.Round)
                drawCircle(accent, radius = s * 0.035f, center = p(0.48f, 0.86f))
            }
            WeatherGlyphKind.SNOW -> {
                drawCloud(tint, stroke, s, ox, oy, dx = 0f, dy = -0.12f, scale = 0.94f)
                val flakes = listOf(0.32f to 0.82f, 0.50f to 0.88f, 0.68f to 0.82f)
                for ((fx, fy) in flakes) {
                    val c = p(fx, fy)
                    val r = s * 0.045f
                    for (deg in listOf(0.0, 60.0, 120.0)) {
                        val a = Math.toRadians(deg)
                        val dx = cos(a).toFloat() * r
                        val dy = sin(a).toFloat() * r
                        drawLine(accent, Offset(c.x - dx, c.y - dy), Offset(c.x + dx, c.y + dy), strokeWidth = strokeWidth * 0.8f, cap = StrokeCap.Round)
                    }
                }
            }
            WeatherGlyphKind.THUNDER -> {
                drawCloud(tint, stroke, s, ox, oy, dx = 0f, dy = -0.16f, scale = 0.94f)
                val bolt = Path().apply {
                    val a = p(0.55f, 0.70f)
                    val b = p(0.42f, 0.84f)
                    val c = p(0.53f, 0.84f)
                    val d = p(0.46f, 0.97f)
                    moveTo(a.x, a.y)
                    lineTo(b.x, b.y)
                    lineTo(c.x, c.y)
                    lineTo(d.x, d.y)
                }
                drawPath(bolt, warn, style = stroke)
                drawLine(accent, p(0.70f, 0.74f), p(0.66f, 0.88f), strokeWidth = strokeWidth, cap = StrokeCap.Round)
            }
        }
    }
}

private fun DrawScope.drawCrescent(
    color: Color,
    stroke: Stroke,
    s: Float,
    ox: Float,
    oy: Float,
    cx: Float,
    cy: Float,
    scale: Float
) {
    fun p(x: Float, y: Float) = Offset(ox + x * s, oy + y * s)
    val path = Path().apply {
        fun q(nx: Float, ny: Float): Offset {
            val x = cx + (nx - 0.5f) * scale
            val y = cy + (ny - 0.5f) * scale
            return p(x, y)
        }
        val start = q(0.64f, 0.20f)
        moveTo(start.x, start.y)
        val c1 = q(0.36f, 0.24f); val c2 = q(0.24f, 0.50f); val e1 = q(0.38f, 0.70f)
        cubicTo(c1.x, c1.y, c2.x, c2.y, e1.x, e1.y)
        val c3 = q(0.46f, 0.82f); val c4 = q(0.64f, 0.86f); val e2 = q(0.80f, 0.78f)
        cubicTo(c3.x, c3.y, c4.x, c4.y, e2.x, e2.y)
        val c5 = q(0.58f, 0.74f); val c6 = q(0.48f, 0.56f); val e3 = q(0.54f, 0.40f)
        cubicTo(c5.x, c5.y, c6.x, c6.y, e3.x, e3.y)
        val c7 = q(0.56f, 0.32f); val c8 = q(0.60f, 0.25f); val end = q(0.64f, 0.20f)
        cubicTo(c7.x, c7.y, c8.x, c8.y, end.x, end.y)
        close()
    }
    drawPath(path, color, style = stroke)
}

private fun DrawScope.drawCloud(
    color: Color,
    stroke: Stroke,
    s: Float,
    ox: Float,
    oy: Float,
    dx: Float,
    dy: Float,
    scale: Float
) {
    fun p(x: Float, y: Float): Offset {
        val nx = dx + x * scale
        val ny = dy + y * scale
        return Offset(ox + nx * s, oy + ny * s)
    }
    val path = Path().apply {
        val start = p(0.22f, 0.70f)
        moveTo(start.x, start.y)
        val a1 = p(0.06f, 0.70f); val a2 = p(0.05f, 0.52f); val a3 = p(0.20f, 0.50f)
        cubicTo(a1.x, a1.y, a2.x, a2.y, a3.x, a3.y)
        val b1 = p(0.20f, 0.32f); val b2 = p(0.42f, 0.28f); val b3 = p(0.48f, 0.42f)
        cubicTo(b1.x, b1.y, b2.x, b2.y, b3.x, b3.y)
        val c1 = p(0.56f, 0.28f); val c2 = p(0.78f, 0.34f); val c3 = p(0.74f, 0.50f)
        cubicTo(c1.x, c1.y, c2.x, c2.y, c3.x, c3.y)
        val d1 = p(0.90f, 0.50f); val d2 = p(0.92f, 0.70f); val d3 = p(0.76f, 0.70f)
        cubicTo(d1.x, d1.y, d2.x, d2.y, d3.x, d3.y)
        close()
    }
    drawPath(path, color, style = stroke)
}
