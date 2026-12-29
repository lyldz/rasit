package com.lyldz.rasit.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.lyldz.rasit.ui.theme.LocalRasitPalette

enum class LineIconKind {
    HOME,
    RADAR,
    CITIES,
    SETTINGS,
    LOCATION,
    SEARCH,
    ADD,
    DELETE,
    CHEVRON_DOWN,
    CHEVRON_RIGHT,
    UP,
    DOWN,
    REFRESH,
    PLAY,
    PAUSE,
    CHECK,
    CLOSE,
    EXTERNAL
}

@Composable
fun LineIcon(
    kind: LineIconKind,
    modifier: Modifier = Modifier.size(24.dp),
    tint: Color = LocalRasitPalette.current.text,
    contentDescription: String? = null
) {
    Canvas(
        modifier = modifier.then(
            if (contentDescription != null) {
                Modifier.semanticsIcon(contentDescription)
            } else {
                Modifier
            }
        )
    ) {
        val w = size.width
        val h = size.height
        val s = size.minDimension
        val strokeWidth = s * 0.075f
        val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun p(x: Float, y: Float) = Offset(x * w, y * h)
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
            drawLine(tint, p(x1, y1), p(x2, y2), strokeWidth = strokeWidth, cap = StrokeCap.Round)

        when (kind) {
            LineIconKind.HOME -> {
                val roof = Path().apply {
                    moveTo(0.14f * w, 0.50f * h)
                    lineTo(0.50f * w, 0.16f * h)
                    lineTo(0.86f * w, 0.50f * h)
                }
                drawPath(roof, tint, style = stroke)
                val body = Path().apply {
                    moveTo(0.24f * w, 0.44f * h)
                    lineTo(0.24f * w, 0.84f * h)
                    lineTo(0.76f * w, 0.84f * h)
                    lineTo(0.76f * w, 0.44f * h)
                }
                drawPath(body, tint, style = stroke)
                line(0.42f, 0.84f, 0.42f, 0.62f)
                line(0.58f, 0.84f, 0.58f, 0.62f)
            }
            LineIconKind.RADAR -> {
                drawCircle(tint, radius = s * 0.34f, center = p(0.5f, 0.5f), style = stroke)
                drawCircle(tint, radius = s * 0.18f, center = p(0.5f, 0.5f), style = stroke)
                drawLine(tint, p(0.5f, 0.5f), p(0.78f, 0.30f), strokeWidth = strokeWidth, cap = StrokeCap.Round)
                drawCircle(tint, radius = s * 0.055f, center = p(0.5f, 0.5f))
            }
            LineIconKind.CITIES -> {
                drawCircle(tint, radius = s * 0.055f, center = p(0.22f, 0.32f))
                line(0.40f, 0.32f, 0.84f, 0.32f)
                drawCircle(tint, radius = s * 0.055f, center = p(0.22f, 0.50f))
                line(0.40f, 0.50f, 0.84f, 0.50f)
                drawCircle(tint, radius = s * 0.055f, center = p(0.22f, 0.68f))
                line(0.40f, 0.68f, 0.84f, 0.68f)
            }
            LineIconKind.SETTINGS -> {
                line(0.14f, 0.30f, 0.86f, 0.30f)
                drawCircle(tint, radius = s * 0.07f, center = p(0.36f, 0.30f), style = stroke)
                line(0.14f, 0.52f, 0.86f, 0.52f)
                drawCircle(tint, radius = s * 0.07f, center = p(0.64f, 0.52f), style = stroke)
                line(0.14f, 0.74f, 0.86f, 0.74f)
                drawCircle(tint, radius = s * 0.07f, center = p(0.44f, 0.74f), style = stroke)
            }
            LineIconKind.LOCATION -> {
                drawCircle(tint, radius = s * 0.22f, center = p(0.5f, 0.44f), style = stroke)
                drawCircle(tint, radius = s * 0.06f, center = p(0.5f, 0.44f))
                line(0.5f, 0.16f, 0.5f, 0.06f)
                line(0.5f, 0.72f, 0.5f, 0.92f)
                line(0.22f, 0.44f, 0.08f, 0.44f)
                line(0.78f, 0.44f, 0.92f, 0.44f)
            }
            LineIconKind.SEARCH -> {
                drawCircle(tint, radius = s * 0.25f, center = p(0.43f, 0.43f), style = stroke)
                line(0.62f, 0.62f, 0.84f, 0.84f)
            }
            LineIconKind.ADD -> {
                line(0.5f, 0.2f, 0.5f, 0.8f)
                line(0.2f, 0.5f, 0.8f, 0.5f)
            }
            LineIconKind.DELETE -> {
                line(0.18f, 0.28f, 0.82f, 0.28f)
                line(0.40f, 0.18f, 0.60f, 0.18f)
                val bin = Path().apply {
                    moveTo(0.28f * w, 0.28f * h)
                    lineTo(0.32f * w, 0.84f * h)
                    lineTo(0.68f * w, 0.84f * h)
                    lineTo(0.72f * w, 0.28f * h)
                }
                drawPath(bin, tint, style = stroke)
                line(0.44f, 0.42f, 0.44f, 0.70f)
                line(0.56f, 0.42f, 0.56f, 0.70f)
            }
            LineIconKind.CHEVRON_DOWN -> {
                val path = Path().apply {
                    moveTo(0.24f * w, 0.40f * h)
                    lineTo(0.50f * w, 0.66f * h)
                    lineTo(0.76f * w, 0.40f * h)
                }
                drawPath(path, tint, style = stroke)
            }
            LineIconKind.CHEVRON_RIGHT -> {
                val path = Path().apply {
                    moveTo(0.38f * w, 0.24f * h)
                    lineTo(0.64f * w, 0.50f * h)
                    lineTo(0.38f * w, 0.76f * h)
                }
                drawPath(path, tint, style = stroke)
            }
            LineIconKind.UP -> {
                val path = Path().apply {
                    moveTo(0.24f * w, 0.60f * h)
                    lineTo(0.50f * w, 0.34f * h)
                    lineTo(0.76f * w, 0.60f * h)
                }
                drawPath(path, tint, style = stroke)
            }
            LineIconKind.DOWN -> {
                val path = Path().apply {
                    moveTo(0.24f * w, 0.40f * h)
                    lineTo(0.50f * w, 0.66f * h)
                    lineTo(0.76f * w, 0.40f * h)
                }
                drawPath(path, tint, style = stroke)
            }
            LineIconKind.REFRESH -> {
                drawArc(
                    color = tint,
                    startAngle = -60f,
                    sweepAngle = 280f,
                    useCenter = false,
                    topLeft = Offset(w * 0.20f, h * 0.20f),
                    size = androidx.compose.ui.geometry.Size(w * 0.60f, h * 0.60f),
                    style = stroke
                )
                val arrow = Path().apply {
                    moveTo(0.74f * w, 0.18f * h)
                    lineTo(0.82f * w, 0.40f * h)
                    lineTo(0.60f * w, 0.38f * h)
                }
                drawPath(arrow, tint, style = stroke)
            }
            LineIconKind.PLAY -> {
                val path = Path().apply {
                    moveTo(0.32f * w, 0.20f * h)
                    lineTo(0.80f * w, 0.50f * h)
                    lineTo(0.32f * w, 0.80f * h)
                    close()
                }
                drawPath(path, tint, style = stroke)
            }
            LineIconKind.PAUSE -> {
                line(0.36f, 0.22f, 0.36f, 0.78f)
                line(0.64f, 0.22f, 0.64f, 0.78f)
            }
            LineIconKind.CHECK -> {
                val path = Path().apply {
                    moveTo(0.18f * w, 0.52f * h)
                    lineTo(0.42f * w, 0.76f * h)
                    lineTo(0.84f * w, 0.26f * h)
                }
                drawPath(path, tint, style = stroke)
            }
            LineIconKind.CLOSE -> {
                line(0.22f, 0.22f, 0.78f, 0.78f)
                line(0.78f, 0.22f, 0.22f, 0.78f)
            }
            LineIconKind.EXTERNAL -> {
                line(0.42f, 0.28f, 0.24f, 0.28f)
                line(0.24f, 0.28f, 0.24f, 0.76f)
                line(0.24f, 0.76f, 0.72f, 0.76f)
                line(0.72f, 0.76f, 0.72f, 0.58f)
                line(0.46f, 0.54f, 0.80f, 0.20f)
                line(0.60f, 0.20f, 0.80f, 0.20f)
                line(0.80f, 0.20f, 0.80f, 0.40f)
            }
        }
    }
}

private fun Modifier.semanticsIcon(description: String): Modifier =
    this.semantics { contentDescription = description }
