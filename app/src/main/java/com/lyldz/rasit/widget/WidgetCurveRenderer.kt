package com.lyldz.rasit.widget

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.core.graphics.createBitmap
import kotlin.math.max
import kotlin.math.min

/**
 * Glance Compose `Canvas` desteklemediği için 6 saatlik sıcaklık eğrisini hafif bir
 * Android [Bitmap] üzerine çizer; widget bunu `ImageProvider(bitmap)` ile gösterir.
 *
 * - Boyut sabit ve sınırlıdır: 480×80 px ARGB_8888 (≈150 KB).
 * - Zemin şeffaf bırakılır; Glance tarafındaki yüzey rengi (açık/koyu tema) arkadan görünür.
 * - Bitmap, `ImageProvider` tarafından composition sırasında kullanılabildiği için burada
 *   `recycle()` çağrılmaz; sınırlı boyutu sayesinde GC'ye bırakılması güvenlidir.
 */
object WidgetCurveRenderer {
    const val BITMAP_WIDTH = 480
    const val BITMAP_HEIGHT = 80

    private const val HORIZONTAL_PADDING = 14f
    private const val CURVE_TOP = 10f
    private const val CURVE_BOTTOM = 50f
    private const val BAR_BASELINE = 72f
    private const val BAR_MAX_HEIGHT = 16f
    private const val BAR_WIDTH = 18f
    private const val CURVE_STROKE_WIDTH = 2.6f
    private const val POINT_RADIUS = 3.2f
    private const val POINT_HALO_RADIUS = 5.4f

    private data class CurveColors(
        val accent: Int,
        val warn: Int,
        val muted: Int,
        val surface: Int
    )

    private val lightColors = CurveColors(
        accent = WidgetPaletteSpec.LIGHT_ACCENT,
        warn = WidgetPaletteSpec.LIGHT_WARN,
        muted = WidgetPaletteSpec.LIGHT_MUTED,
        surface = WidgetPaletteSpec.LIGHT_SURFACE
    )
    private val darkColors = CurveColors(
        accent = WidgetPaletteSpec.DARK_ACCENT,
        warn = WidgetPaletteSpec.DARK_WARN,
        muted = WidgetPaletteSpec.DARK_MUTED,
        surface = WidgetPaletteSpec.DARK_SURFACE
    )

    fun isNightMode(context: Context): Boolean {
        val uiMode = context.resources.configuration.uiMode
        return (uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    }

    fun render(model: WidgetCurveModel, isNight: Boolean): Bitmap? {
        if (!model.hasTemperatureCurve) return null
        val colors = if (isNight) darkColors else lightColors
        val bitmap = createBitmap(BITMAP_WIDTH, BITMAP_HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val count = model.hours.size
        val usableWidth = BITMAP_WIDTH - 2f * HORIZONTAL_PADDING

        drawBaseline(canvas, colors)
        drawRainBars(canvas, colors, model, count, usableWidth)
        drawCurve(canvas, colors, model)
        return bitmap
    }

    private fun drawBaseline(canvas: Canvas, colors: CurveColors) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1f
            color = colors.muted
            alpha = 70
        }
        canvas.drawLine(
            HORIZONTAL_PADDING,
            CURVE_BOTTOM,
            BITMAP_WIDTH - HORIZONTAL_PADDING,
            CURVE_BOTTOM,
            paint
        )
    }

    private fun drawRainBars(
        canvas: Canvas,
        colors: CurveColors,
        model: WidgetCurveModel,
        count: Int,
        usableWidth: Float
    ) {
        if (count <= 0) return
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = colors.warn
        }
        val slotSpacing = if (count > 1) usableWidth / (count - 1).toFloat() else usableWidth
        val barWidth = min(BAR_WIDTH, max(6f, slotSpacing * 0.42f))
        val rect = RectF()
        for (slot in 0 until count) {
            val fraction = model.rainBars.getOrNull(slot)?.takeIf { it.isFinite() && it > 0.01f }
                ?: continue
            val x = xFor(WidgetCurveMath.slotXFraction(slot, count))
            val height = max(2f, fraction.coerceIn(0f, 1f) * BAR_MAX_HEIGHT)
            rect.set(
                x - barWidth / 2f,
                BAR_BASELINE - height,
                x + barWidth / 2f,
                BAR_BASELINE
            )
            canvas.drawRoundRect(rect, 3f, 3f, paint)
        }
    }

    private fun drawCurve(canvas: Canvas, colors: CurveColors, model: WidgetCurveModel) {
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = CURVE_STROKE_WIDTH
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            color = colors.accent
        }
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = colors.accent
            alpha = 36
        }
        val markerHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = colors.surface
        }
        val markerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = colors.accent
        }

        for (run in WidgetCurveMath.contiguousRuns(model.points)) {
            if (run.size < 2) continue
            val path = buildSmoothPath(run)
            val firstX = xFor(run.first().xFraction)
            val lastX = xFor(run.last().xFraction)
            val fillPath = Path(path).apply {
                lineTo(lastX, CURVE_BOTTOM)
                lineTo(firstX, CURVE_BOTTOM)
                close()
            }
            canvas.drawPath(fillPath, fillPaint)
            canvas.drawPath(path, strokePaint)
        }

        for (point in model.points) {
            val x = xFor(point.xFraction)
            val y = yFor(point.temperatureFraction)
            canvas.drawCircle(x, y, POINT_HALO_RADIUS, markerHaloPaint)
            canvas.drawCircle(x, y, POINT_RADIUS, markerPaint)
        }
    }

    private fun buildSmoothPath(points: List<WidgetCurvePoint>): Path {
        val path = Path()
        if (points.isEmpty()) return path
        val xs = points.map { xFor(it.xFraction) }
        val ys = points.map { yFor(it.temperatureFraction) }
        path.moveTo(xs.first(), ys.first())
        for (i in 0 until points.size - 1) {
            val p0x = xs[max(i - 1, 0)]
            val p0y = ys[max(i - 1, 0)]
            val p1x = xs[i]
            val p1y = ys[i]
            val p2x = xs[i + 1]
            val p2y = ys[i + 1]
            val p3x = xs[min(i + 2, points.size - 1)]
            val p3y = ys[min(i + 2, points.size - 1)]
            val c1x = p1x + (p2x - p0x) / 6f
            val c1y = p1y + (p2y - p0y) / 6f
            val c2x = p2x - (p3x - p1x) / 6f
            val c2y = p2y - (p3y - p1y) / 6f
            path.cubicTo(c1x, c1y, c2x, c2y, p2x, p2y)
        }
        return path
    }

    private fun xFor(fraction: Float): Float =
        HORIZONTAL_PADDING + fraction.coerceIn(0f, 1f) * (BITMAP_WIDTH - 2f * HORIZONTAL_PADDING)

    private fun yFor(fraction: Float): Float =
        CURVE_BOTTOM - fraction.coerceIn(0f, 1f) * (CURVE_BOTTOM - CURVE_TOP)
}
