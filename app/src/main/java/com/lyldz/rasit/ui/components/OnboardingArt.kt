package com.lyldz.rasit.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lyldz.rasit.ui.theme.LocalRasitPalette
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * İlk açılış ekranının uygulama içinde çizilmiş (Canvas) illüstrasyonları.
 *
 * Dış görsel/asset yoktur; tüm çizimler `LocalRasitPalette` token'larıyla açık "Arduaz & Taş"
 * ve saf OLED koyu temada aynı kompozisyonu üretir. Hedef: sakin rasat — ince ufuk yayı,
 * terrakota güneş, ritmik yağış çizgileri, eş merkezli radar halkaları, taş dokusu hissi
 * veren küçük noktalar. Ağır blur/gölge yoktur; yalnız path, yay, çizgi ve düşük alfalı
 * gradyanlar kullanılır.
 *
 * Tasarım koordinatları 371 genişlikli sabit bir tuvalde tanımlanır; çizim ölçeği
 * kart genişliğine göre hesaplanır. İllüstrasyon içi mikro metinler kullanıcı font ölçeğinden
 * bağımsız (fontScale = 1) ölçülür; böylece %200 fontta taşmaz, ekrandaki gerçek metinler
 * ise normal ölçeklenir.
 */

/** Onboarding izin satırlarının ikon türleri. */
enum class OnboardingPermissionKind { LOCATION, NOTIFICATIONS, BATTERY }

/** 3. sayfadaki özellik satırlarının ikon türleri. */
enum class OnboardingFeatureKind { RADAR, WIDGET, ALERTS }

private const val DESIGN_WIDTH = 371f
private const val HORIZON_HEIGHT = 256f
private const val DAY_HEIGHT = 336f
private const val RADAR_HEIGHT = 260f
private const val PRIVACY_HEIGHT = 120f

// ---- Ortak çizim yardımcıları -------------------------------------------------------

private fun DrawScope.artStroke(widthDp: Float, cap: StrokeCap = StrokeCap.Round, join: StrokeJoin = StrokeJoin.Round, pathEffect: PathEffect? = null): Stroke =
    Stroke(width = widthDp * density, cap = cap, join = join, pathEffect = pathEffect)

/** Kart yüzeyi + 1 dp hairline çerçeve + TalkBack açıklaması; illüstrasyon dekoratif değil, betimlenir. */
@Composable
private fun OnboardingArtCard(
    modifier: Modifier,
    description: String,
    content: @Composable () -> Unit
) {
    val palette = LocalRasitPalette.current
    val shape = RoundedCornerShape(20.dp)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.surface)
            .border(1.dp, palette.border, shape)
            .semantics {
                contentDescription = description
                role = Role.Image
            }
    ) {
        content()
    }
}

/** Yumuşak kapalı leke (yağış hücresi) için Catmull-Rom → kübik Bezier path. */
private fun smoothClosedPath(points: List<Offset>, tension: Float = 1f): Path {
    val path = Path()
    val n = points.size
    if (n < 3) return path
    path.moveTo(points[0].x, points[0].y)
    for (i in 0 until n) {
        val p0 = points[(i - 1 + n) % n]
        val p1 = points[i]
        val p2 = points[(i + 1) % n]
        val p3 = points[(i + 2) % n]
        val c1 = Offset(p1.x + (p2.x - p0.x) * tension / 6f, p1.y + (p2.y - p0.y) * tension / 6f)
        val c2 = Offset(p2.x - (p3.x - p1.x) * tension / 6f, p2.y - (p3.y - p1.y) * tension / 6f)
        path.cubicTo(c1.x, c1.y, c2.x, c2.y, p2.x, p2.y)
    }
    path.close()
    return path
}

/** Açık eğri için yumuşatılmış path (saatlik sıcaklık eğrisi, kıvılcım çizgisi). */
private fun smoothOpenPath(points: List<Offset>, tension: Float = 1f): Path {
    val path = Path()
    if (points.isEmpty()) return path
    path.moveTo(points[0].x, points[0].y)
    for (i in 0 until points.size - 1) {
        val p0 = points[(i - 1).coerceAtLeast(0)]
        val p1 = points[i]
        val p2 = points[i + 1]
        val p3 = points[(i + 2).coerceAtMost(points.size - 1)]
        val c1 = Offset(p1.x + (p2.x - p0.x) * tension / 6f, p1.y + (p2.y - p0.y) * tension / 6f)
        val c2 = Offset(p2.x - (p3.x - p1.x) * tension / 6f, p2.y - (p3.y - p1.y) * tension / 6f)
        path.cubicTo(c1.x, c1.y, c2.x, c2.y, p2.x, p2.y)
    }
    return path
}

private fun blobPoints(
    center: Offset,
    rx: Float,
    ry: Float,
    lobes: Int,
    phase: Float,
    wobbleA: Float = 0.20f,
    wobbleB: Float = 0.11f
): List<Offset> = (0 until lobes).map { k ->
    val theta = (k.toDouble() / lobes) * 2.0 * PI
    val f = 1f + wobbleA * sin(2.0 * theta + phase).toFloat() + wobbleB * sin(4.0 * theta + phase * 2.7f).toFloat()
    Offset(
        center.x + cos(theta).toFloat() * rx * f,
        center.y + sin(theta).toFloat() * ry * f
    )
}

/** Taş dokusu: deterministik küçük noktalar. */
private fun DrawScope.dustDots(
    u: Float,
    color: Color,
    dots: List<Triple<Float, Float, Float>>,
    alpha: Float = 1f
) {
    dots.forEach { (x, y, r) ->
        drawCircle(
            color = color.copy(alpha = color.alpha * alpha),
            radius = r * u,
            center = Offset(x * u, y * u)
        )
    }
}

// ---- Marka motifi: C — Sakin Ufuk -------------------------------------------------

/**
 * Uygulama ikonundaki "C — Sakin Ufuk" motifi: ince bulut/ufuk yayı, ufuk çizgisi,
 * kısa alt çizgi ve tek sıcak nokta (güneş). Onboarding üst çubuğunda ve 1. sayfa
 * illüstrasyonundaki küçük mühürde kullanılır.
 */
@Composable
fun OnboardingBrandMark(
    modifier: Modifier = Modifier,
    tint: Color = LocalRasitPalette.current.accent,
    sun: Color = LocalRasitPalette.current.warn
) {
    Canvas(modifier = modifier) {
        val s = size.minDimension
        val ox = (size.width - s) / 2f
        val oy = (size.height - s) / 2f
        fun p(x: Float, y: Float) = Offset(ox + x * s, oy + y * s)
        val stroke = Stroke(width = s * 0.085f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        val arc = Path().apply {
            moveTo(p(0.20f, 0.62f).x, p(0.20f, 0.62f).y)
            quadraticTo(p(0.46f, 0.12f).x, p(0.46f, 0.12f).y, p(0.83f, 0.47f).x, p(0.83f, 0.47f).y)
        }
        drawPath(arc, tint, style = stroke)
        drawLine(
            tint,
            p(0.10f, 0.68f),
            p(0.90f, 0.68f),
            strokeWidth = s * 0.085f,
            cap = StrokeCap.Round
        )
        drawLine(
            tint.copy(alpha = 0.55f),
            p(0.29f, 0.84f),
            p(0.72f, 0.84f),
            strokeWidth = s * 0.07f,
            cap = StrokeCap.Round
        )
        drawCircle(sun, radius = s * 0.115f, center = p(0.74f, 0.31f))
    }
}

// ---- İzin ikonları -----------------------------------------------------------------

private fun DrawScope.drawPermissionGlyph(
    kind: OnboardingPermissionKind,
    center: Offset,
    box: Float,
    tint: Color,
    accent: Color,
    strokeWidth: Float
) {
    val k = box / 24f
    fun p(x: Float, y: Float) = Offset(center.x + (x - 12f) * k, center.y + (y - 12f) * k)
    val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
    when (kind) {
        OnboardingPermissionKind.LOCATION -> {
            val pin = Path().apply {
                moveTo(p(12f, 21.4f).x, p(12f, 21.4f).y)
                cubicTo(
                    p(8.4f, 16.4f).x, p(8.4f, 16.4f).y,
                    p(6.3f, 12.9f).x, p(6.3f, 12.9f).y,
                    p(6.3f, 9.8f).x, p(6.3f, 9.8f).y
                )
                cubicTo(
                    p(6.3f, 6.4f).x, p(6.3f, 6.4f).y,
                    p(8.8f, 4.2f).x, p(8.8f, 4.2f).y,
                    p(12f, 4.2f).x, p(12f, 4.2f).y
                )
                cubicTo(
                    p(15.2f, 4.2f).x, p(15.2f, 4.2f).y,
                    p(17.7f, 6.4f).x, p(17.7f, 6.4f).y,
                    p(17.7f, 9.8f).x, p(17.7f, 9.8f).y
                )
                cubicTo(
                    p(17.7f, 12.9f).x, p(17.7f, 12.9f).y,
                    p(15.6f, 16.4f).x, p(15.6f, 16.4f).y,
                    p(12f, 21.4f).x, p(12f, 21.4f).y
                )
                close()
            }
            drawPath(pin, accent.copy(alpha = 0.14f))
            drawPath(pin, tint, style = stroke)
            drawCircle(accent, radius = 2.3f * k, center = p(12f, 9.8f))
        }
        OnboardingPermissionKind.NOTIFICATIONS -> {
            val bell = Path().apply {
                moveTo(p(5.7f, 16.6f).x, p(5.7f, 16.6f).y)
                cubicTo(
                    p(7.4f, 15.3f).x, p(7.4f, 15.3f).y,
                    p(7.6f, 13.7f).x, p(7.6f, 13.7f).y,
                    p(7.6f, 11.4f).x, p(7.6f, 11.4f).y
                )
                cubicTo(
                    p(7.6f, 8.2f).x, p(7.6f, 8.2f).y,
                    p(9.4f, 5.6f).x, p(9.4f, 5.6f).y,
                    p(12f, 5.6f).x, p(12f, 5.6f).y
                )
                cubicTo(
                    p(14.6f, 5.6f).x, p(14.6f, 5.6f).y,
                    p(16.4f, 8.2f).x, p(16.4f, 8.2f).y,
                    p(16.4f, 11.4f).x, p(16.4f, 11.4f).y
                )
                cubicTo(
                    p(16.4f, 13.7f).x, p(16.4f, 13.7f).y,
                    p(16.6f, 15.3f).x, p(16.6f, 15.3f).y,
                    p(18.3f, 16.6f).x, p(18.3f, 16.6f).y
                )
                close()
            }
            drawPath(bell, accent.copy(alpha = 0.12f))
            drawPath(bell, tint, style = stroke)
            drawArc(
                color = tint,
                startAngle = 0f,
                sweepAngle = 180f,
                useCenter = false,
                topLeft = p(9.8f, 15.8f),
                size = Size(4.4f * k, 4.4f * k),
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
            )
        }
        OnboardingPermissionKind.BATTERY -> {
            val bodyTopLeft = p(2.9f, 7.2f)
            val bodySize = Size(14.6f * k, 9.6f * k)
            drawRoundRect(
                color = accent.copy(alpha = 0.14f),
                topLeft = bodyTopLeft,
                size = bodySize,
                cornerRadius = CornerRadius(2.8f * k, 2.8f * k)
            )
            drawRoundRect(
                color = tint,
                topLeft = bodyTopLeft,
                size = bodySize,
                cornerRadius = CornerRadius(2.8f * k, 2.8f * k),
                style = Stroke(width = strokeWidth, join = StrokeJoin.Round)
            )
            drawRoundRect(
                color = tint,
                topLeft = p(18.2f, 10.2f),
                size = Size(2.2f * k, 3.6f * k),
                cornerRadius = CornerRadius(1.1f * k, 1.1f * k)
            )
            val bolt = Path().apply {
                moveTo(p(12.7f, 8.5f).x, p(12.7f, 8.5f).y)
                lineTo(p(8.9f, 12.9f).x, p(8.9f, 12.9f).y)
                lineTo(p(11.9f, 12.9f).x, p(11.9f, 12.9f).y)
                lineTo(p(10.9f, 16.3f).x, p(10.9f, 16.3f).y)
                lineTo(p(15.1f, 11.6f).x, p(15.1f, 11.6f).y)
                lineTo(p(12.1f, 11.6f).x, p(12.1f, 11.6f).y)
                close()
            }
            drawPath(bolt, accent)
        }
    }
}

/** İzin satırı ikonu (dekoratif; satır başlığı aynı bilgiyi TalkBack'e taşır). */
@Composable
fun OnboardingPermissionIcon(
    kind: OnboardingPermissionKind,
    modifier: Modifier = Modifier,
    tint: Color = LocalRasitPalette.current.text,
    accent: Color = LocalRasitPalette.current.accent
) {
    Canvas(modifier = modifier) {
        val s = size.minDimension
        drawPermissionGlyph(
            kind = kind,
            center = Offset(size.width / 2f, size.height / 2f),
            box = s * 0.86f,
            tint = tint,
            accent = accent,
            strokeWidth = 1.8.dp.toPx()
        )
    }
}

/** 3. sayfa özellik satırı ikonu: radar halkaları, widget çerçevesi veya bildirim zili. */
@Composable
fun OnboardingFeatureIcon(
    kind: OnboardingFeatureKind,
    modifier: Modifier = Modifier,
    tint: Color = LocalRasitPalette.current.text,
    accent: Color = LocalRasitPalette.current.accent
) {
    Canvas(modifier = modifier) {
        val s = size.minDimension
        val c = Offset(size.width / 2f, size.height / 2f)
        val strokeW = 1.8.dp.toPx()
        val stroke = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)
        when (kind) {
            OnboardingFeatureKind.RADAR -> {
                drawCircle(tint, radius = s * 0.40f, center = c, style = stroke)
                drawCircle(tint.copy(alpha = 0.55f), radius = s * 0.20f, center = c, style = stroke)
                drawLine(
                    accent,
                    c,
                    Offset(c.x + s * 0.32f, c.y - s * 0.26f),
                    strokeWidth = strokeW,
                    cap = StrokeCap.Round
                )
                drawCircle(accent, radius = s * 0.08f, center = c)
            }
            OnboardingFeatureKind.WIDGET -> {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(c.x - s * 0.40f, c.y - s * 0.34f),
                    size = Size(s * 0.80f, s * 0.68f),
                    cornerRadius = CornerRadius(s * 0.16f, s * 0.16f),
                    style = stroke
                )
                val curve = Path().apply {
                    moveTo(c.x - s * 0.25f, c.y + s * 0.14f)
                    quadraticTo(c.x - s * 0.09f, c.y - s * 0.18f, c.x + s * 0.05f, c.y + s * 0.02f)
                    quadraticTo(c.x + s * 0.15f, c.y + s * 0.14f, c.x + s * 0.27f, c.y - s * 0.10f)
                }
                drawPath(curve, accent, style = stroke)
            }
            OnboardingFeatureKind.ALERTS -> drawPermissionGlyph(
                kind = OnboardingPermissionKind.NOTIFICATIONS,
                center = c,
                box = s * 0.86f,
                tint = tint,
                accent = accent,
                strokeWidth = strokeW
            )
        }
    }
}

// ---- 1. Sayfa: Sakin Ufuk ---------------------------------------------------------

/**
 * Ufuk yayı, terrakota güneş, ince bulut çizgileri ve ritmik yağış çizgileri.
 * "C — Sakin Ufuk" kimliğinin büyük, sakin bir manzara yorumu; sol üstte küçük mühür.
 */
@Composable
fun OnboardingHorizonArt(modifier: Modifier = Modifier) {
    OnboardingArtCard(
        modifier = modifier.aspectRatio(DESIGN_WIDTH / HORIZON_HEIGHT),
        description = "Çizim: Ufukta alçalan sıcak güneş, ince bulutlar ve ritmik yağış çizgileri."
    ) {
        val palette = LocalRasitPalette.current
        Canvas(modifier = Modifier.fillMaxSize()) {
            val u = size.width / DESIGN_WIDTH
            fun X(v: Float) = v * u
            fun Y(v: Float) = v * u
            val dark = palette.isDark
            val accent = palette.accent
            val warn = palette.warn
            val muted = palette.muted
            val border = palette.border
            val bg = palette.background
            val text = palette.text

            // Sıcak güneş halesi.
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(warn.copy(alpha = if (dark) 0.24f else 0.20f), warn.copy(alpha = 0f)),
                    center = Offset(X(262f), Y(108f)),
                    radius = X(160f)
                ),
                radius = X(160f),
                center = Offset(X(262f), Y(108f))
            )

            // Taş/toz dokusu.
            dustDots(
                u = u,
                color = muted,
                dots = listOf(
                    Triple(38f, 32f, 1.3f), Triple(76f, 22f, 1.0f), Triple(112f, 46f, 1.4f),
                    Triple(166f, 28f, 1.0f), Triple(204f, 52f, 1.2f), Triple(316f, 30f, 1.3f),
                    Triple(340f, 72f, 1.0f), Triple(96f, 92f, 1.0f), Triple(188f, 96f, 1.2f),
                    Triple(338f, 150f, 1.1f), Triple(62f, 154f, 1.0f), Triple(222f, 30f, 0.9f)
                ),
                alpha = if (dark) 0.50f else 0.34f
            )

            // Sol üst: "C — Sakin Ufuk" mührü.
            drawRoundRect(
                color = bg,
                topLeft = Offset(X(18f), Y(16f)),
                size = Size(X(36f), Y(36f)),
                cornerRadius = CornerRadius(X(10f), X(10f))
            )
            drawRoundRect(
                color = border.copy(alpha = if (dark) 0.9f else 0.85f),
                topLeft = Offset(X(18f), Y(16f)),
                size = Size(X(36f), Y(36f)),
                cornerRadius = CornerRadius(X(10f), X(10f)),
                style = Stroke(width = 1.dp.toPx())
            )
            val stampArc = Path().apply {
                moveTo(X(25f), Y(38f))
                quadraticTo(X(34f), Y(21f), X(45f), Y(33f))
            }
            drawPath(stampArc, accent, style = artStroke(1.7f))
            drawLine(accent, Offset(X(24f), Y(40f)), Offset(X(47f), Y(40f)), strokeWidth = 1.7.dp.toPx(), cap = StrokeCap.Round)
            drawLine(
                accent.copy(alpha = 0.55f),
                Offset(X(30f), Y(45f)),
                Offset(X(43f), Y(45f)),
                strokeWidth = 1.4.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawCircle(warn, radius = X(3.2f), center = Offset(X(43f), Y(28f)))

            // Güneş: halkalar + terrakota disk + ince kenar ışığı.
            drawCircle(warn.copy(alpha = 0.34f), radius = X(53f), center = Offset(X(262f), Y(108f)), style = artStroke(1.2f))
            drawCircle(warn.copy(alpha = 0.16f), radius = X(66f), center = Offset(X(262f), Y(108f)), style = artStroke(1.1f))
            drawCircle(warn.copy(alpha = if (dark) 0.94f else 0.90f), radius = X(38f), center = Offset(X(262f), Y(108f)))
            drawArc(
                color = Color.White.copy(alpha = if (dark) 0.20f else 0.24f),
                startAngle = 198f,
                sweepAngle = 74f,
                useCenter = false,
                topLeft = Offset(X(238f), Y(84f)),
                size = Size(X(48f), Y(48f)),
                style = artStroke(2.4f)
            )

            // İnce bulut çizgileri (sol üst kütle, sağ üst küçük bulut).
            val cloudA = Path().apply {
                moveTo(X(62f), Y(72f))
                cubicTo(X(84f), Y(44f), X(150f), Y(40f), X(178f), Y(64f))
            }
            drawPath(cloudA, muted.copy(alpha = if (dark) 0.72f else 0.62f), style = artStroke(1.6f))
            drawLine(
                muted.copy(alpha = if (dark) 0.52f else 0.42f),
                Offset(X(76f), Y(82f)),
                Offset(X(164f), Y(82f)),
                strokeWidth = 1.5.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawLine(
                muted.copy(alpha = if (dark) 0.36f else 0.28f),
                Offset(X(94f), Y(92f)),
                Offset(X(142f), Y(92f)),
                strokeWidth = 1.4.dp.toPx(),
                cap = StrokeCap.Round
            )
            val cloudB = Path().apply {
                moveTo(X(288f), Y(64f))
                cubicTo(X(298f), Y(48f), X(322f), Y(46f), X(334f), Y(58f))
            }
            drawPath(cloudB, muted.copy(alpha = if (dark) 0.60f else 0.48f), style = artStroke(1.5f))
            drawLine(
                muted.copy(alpha = if (dark) 0.42f else 0.30f),
                Offset(X(298f), Y(72f)),
                Offset(X(332f), Y(72f)),
                strokeWidth = 1.4.dp.toPx(),
                cap = StrokeCap.Round
            )

            // Yağış kaynağı alt bulut.
            val rainCloud = Path().apply {
                moveTo(X(70f), Y(120f))
                cubicTo(X(82f), Y(100f), X(118f), Y(98f), X(136f), Y(112f))
            }
            drawPath(rainCloud, accent.copy(alpha = if (dark) 0.80f else 0.68f), style = artStroke(1.7f))
            drawLine(
                accent.copy(alpha = 0.42f),
                Offset(X(84f), Y(128f)),
                Offset(X(126f), Y(128f)),
                strokeWidth = 1.5.dp.toPx(),
                cap = StrokeCap.Round
            )

            // Ritmik yağış çizgileri (sağdan hafif eğimli).
            val drops = listOf(
                Triple(86f, 138f, 20f), Triple(98f, 144f, 28f), Triple(110f, 136f, 15f),
                Triple(122f, 142f, 32f), Triple(134f, 138f, 22f), Triple(146f, 146f, 26f),
                Triple(158f, 140f, 13f)
            )
            drops.forEachIndexed { index, (x, top, len) ->
                val alpha = when (index) {
                    0 -> 0.62f
                    1 -> 0.80f
                    2 -> 0.50f
                    3 -> 0.86f
                    4 -> 0.62f
                    5 -> 0.72f
                    else -> 0.44f
                }
                drawLine(
                    color = accent.copy(alpha = alpha),
                    start = Offset(X(x), Y(top)),
                    end = Offset(X(x - 4f), Y(top + len)),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }

            // Ufuk yayı: gezegen kavisi + su yüzeyi.
            val horizon = Path().apply {
                moveTo(X(-12f), Y(196f))
                quadraticTo(X(185f), Y(136f), X(383f), Y(194f))
                lineTo(X(383f), Y(HORIZON_HEIGHT + 8f))
                lineTo(X(-12f), Y(HORIZON_HEIGHT + 8f))
                close()
            }
            drawPath(
                horizon,
                brush = Brush.verticalGradient(
                    colors = listOf(
                        accent.copy(alpha = if (dark) 0.26f else 0.18f),
                        accent.copy(alpha = if (dark) 0.10f else 0.05f)
                    ),
                    startY = Y(164f),
                    endY = Y(HORIZON_HEIGHT)
                )
            )
            val horizonLine = Path().apply {
                moveTo(X(-12f), Y(196f))
                quadraticTo(X(185f), Y(136f), X(383f), Y(194f))
            }
            drawPath(horizonLine, accent.copy(alpha = if (dark) 0.78f else 0.66f), style = artStroke(1.9f))

            // Güneşin su üstündeki sıcak yansıması.
            val reflections = listOf(
                Triple(188f, 46f, 0.44f), Triple(199f, 34f, 0.36f),
                Triple(210f, 24f, 0.28f), Triple(222f, 14f, 0.20f)
            )
            reflections.forEach { (y, halfWidth, alpha) ->
                drawLine(
                    color = warn.copy(alpha = alpha),
                    start = Offset(X(262f - halfWidth), Y(y)),
                    end = Offset(X(262f + halfWidth), Y(y)),
                    strokeWidth = 2.4.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }

            // Ön plan: sıcak taş kıyı.
            val shore = Path().apply {
                moveTo(X(-12f), Y(238f))
                quadraticTo(X(185f), Y(208f), X(383f), Y(234f))
                lineTo(X(383f), Y(HORIZON_HEIGHT + 8f))
                lineTo(X(-12f), Y(HORIZON_HEIGHT + 8f))
                close()
            }
            drawPath(shore, border.copy(alpha = if (dark) 0.85f else 0.72f))
            val shoreLine = Path().apply {
                moveTo(X(-12f), Y(238f))
                quadraticTo(X(185f), Y(208f), X(383f), Y(234f))
            }
            drawPath(shoreLine, text.copy(alpha = if (dark) 0.22f else 0.18f), style = artStroke(1.2f))

            // İki küçük kuş.
            val birds = listOf(Triple(176f, 84f, 4.4f), Triple(192f, 76f, 3.6f))
            birds.forEach { (bx, by, span) ->
                val bird = Path().apply {
                    moveTo(X(bx - span), Y(by))
                    quadraticTo(X(bx - span * 0.45f), Y(by - span * 0.9f), X(bx), Y(by))
                    quadraticTo(X(bx + span * 0.45f), Y(by - span * 0.9f), X(bx + span), Y(by))
                }
                drawPath(bird, muted.copy(alpha = if (dark) 0.72f else 0.62f), style = artStroke(1.4f))
            }
        }
    }
}

// ---- 2. Sayfa: Bir bakışta gün ----------------------------------------------------

/**
 * Mini ana ekran maketi: hero sıcaklık, nowcast şeridi, saatlik eğri ve günlük aralık
 * çubukları. Kartın içi gerçek ekranın hiyerarşisini (şimdi → 2 saat → saatlik → günlük)
 * tek bakışta gösterir; mikro metinler kullanıcı font ölçeğinden bağımsızdır.
 */
@Composable
fun OnboardingDayArt(modifier: Modifier = Modifier) {
    OnboardingArtCard(
        modifier = modifier.aspectRatio(DESIGN_WIDTH / DAY_HEIGHT),
        description = "Çizim: Ana ekran maketi — 7 derece, parçalı bulutlu; yağış şeridi, saatlik sıcaklık eğrisi ve günlük sıcaklık aralıkları."
    ) {
        val palette = LocalRasitPalette.current
        val textMeasurer = rememberTextMeasurer()
        val localDensity = LocalDensity.current
        val artDensity = remember(localDensity) { Density(localDensity.density, fontScale = 1f) }
        Canvas(modifier = Modifier.fillMaxSize()) {
            val u = size.width / DESIGN_WIDTH
            fun X(v: Float) = v * u
            fun Y(v: Float) = v * u
            val dark = palette.isDark
            val accent = palette.accent
            val warn = palette.warn
            val muted = palette.muted
            val text = palette.text
            val border = palette.border
            val surface = palette.surface

            fun layoutOf(
                value: String,
                size: Float,
                color: Color,
                weight: FontWeight = FontWeight.Medium
            ): TextLayoutResult = textMeasurer.measure(
                text = value,
                style = TextStyle(
                    fontSize = (size * u / localDensity.density).sp,
                    color = color,
                    fontWeight = weight
                ),
                density = artDensity,
                maxLines = 1,
                softWrap = false
            )

            fun label(
                value: String,
                x: Float,
                yTop: Float,
                size: Float,
                color: Color,
                weight: FontWeight = FontWeight.Medium,
                align: TextAlign = TextAlign.Left
            ) {
                val layout = layoutOf(value, size, color, weight)
                val width = layout.size.width / u
                val left = when (align) {
                    TextAlign.Right, TextAlign.End -> x - width
                    TextAlign.Center -> x - width / 2f
                    else -> x
                }
                drawText(layout, topLeft = Offset(X(left), Y(yTop)))
            }

            val left = 22f
            val right = 349f
            val contentWidth = right - left

            // Sıcak güneş ışığı (sağ üst, çok hafif).
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(warn.copy(alpha = if (dark) 0.14f else 0.11f), warn.copy(alpha = 0f)),
                    center = Offset(X(330f), Y(56f)),
                    radius = X(96f)
                ),
                radius = X(96f),
                center = Offset(X(330f), Y(56f))
            )

            // --- Üst meta: konum + AQI çipi ---
            drawPermissionGlyph(
                kind = OnboardingPermissionKind.LOCATION,
                center = Offset(X(27f), Y(24f)),
                box = 15f * u,
                tint = accent,
                accent = accent,
                strokeWidth = 1.3.dp.toPx()
            )
            label("Ilgın, Konya", 38f, 17.5f, 10f, muted, FontWeight.Medium)

            val aqiText = "AQI 46 · İyi"
            val aqiLayout = layoutOf(aqiText, 8.8f, accent, FontWeight.SemiBold)
            val aqiW = aqiLayout.size.width / u + 20f
            val aqiLeft = right - aqiW
            drawRoundRect(
                color = accent.copy(alpha = 0.10f),
                topLeft = Offset(X(aqiLeft), Y(14f)),
                size = Size(X(aqiW), Y(20f)),
                cornerRadius = CornerRadius(X(10f), X(10f))
            )
            drawRoundRect(
                color = accent.copy(alpha = 0.32f),
                topLeft = Offset(X(aqiLeft), Y(14f)),
                size = Size(X(aqiW), Y(20f)),
                cornerRadius = CornerRadius(X(10f), X(10f)),
                style = Stroke(width = 1.dp.toPx())
            )
            drawCircle(accent, radius = X(2.4f), center = Offset(X(aqiLeft + 10f), Y(24f)))
            drawText(
                aqiLayout,
                topLeft = Offset(X(aqiLeft + 16f), Y(19.4f))
            )

            // --- Hero: 7° + durum + glyph ---
            label("7°", 21f, 38f, 38f, text, FontWeight.Medium)
            label("Parçalı bulutlu", 23f, 86f, 11f, muted, FontWeight.Normal)

            // Güneş + bulut glyph'i (hero sağı).
            drawCircle(warn.copy(alpha = 0.20f), radius = X(21f), center = Offset(X(324f), Y(62f)))
            drawCircle(warn.copy(alpha = 0.95f), radius = X(10.5f), center = Offset(X(327f), Y(56f)))
            val cloud = Path().apply {
                moveTo(X(300f), Y(80f))
                cubicTo(X(290f), Y(80f), X(288f), Y(67f), X(299f), Y(66f))
                cubicTo(X(299f), Y(55f), X(316f), Y(53f), X(319f), Y(63f))
                cubicTo(X(328f), Y(61f), X(334f), Y(69f), X(330f), Y(74f))
                cubicTo(X(329f), Y(78f), X(327f), Y(80f), X(324f), Y(80f))
                close()
            }
            drawPath(cloud, surface)
            drawPath(cloud, accent.copy(alpha = if (dark) 0.92f else 0.82f), style = artStroke(1.9f))

            // --- Ayırıcı ---
            drawLine(
                border.copy(alpha = if (dark) 0.9f else 0.85f),
                Offset(X(left), Y(108f)),
                Offset(X(right), Y(108f)),
                strokeWidth = 1.dp.toPx()
            )

            // --- Nowcast: "Şimdi · 2 saat" + segmentli şerit ---
            val drop = Path().apply {
                moveTo(X(26f), Y(118f))
                cubicTo(X(22.4f), Y(123.4f), X(22.4f), Y(127.6f), X(26f), Y(127.6f))
                cubicTo(X(29.6f), Y(127.6f), X(29.6f), Y(123.4f), X(26f), Y(118f))
                close()
            }
            drawPath(drop, accent)
            label("Şimdi · 2 saat", 34f, 116f, 9.6f, muted, FontWeight.Medium)
            label("35 dk içinde", right, 116f, 9.6f, accent, FontWeight.SemiBold, TextAlign.Right)

            val segments = 10
            val gap = 3f
            val segW = (contentWidth - gap * (segments - 1)) / segments
            val alphas = listOf(0.90f, 0.82f, 0.70f, 0.58f, 0.44f, 0.32f, 0.22f)
            for (i in 0 until segments) {
                val x = left + i * (segW + gap)
                val color = if (i < alphas.size) accent.copy(alpha = alphas[i]) else border
                drawRoundRect(
                    color = color,
                    topLeft = Offset(X(x), Y(134f)),
                    size = Size(X(segW), Y(11f)),
                    cornerRadius = CornerRadius(X(5.5f), X(5.5f))
                )
            }

            // --- Saatlik eğri ---
            label("Saatlik", left, 154f, 9.6f, muted, FontWeight.Medium)
            label("24 saat", right, 154f, 8.6f, muted.copy(alpha = 0.85f), FontWeight.Medium, TextAlign.Right)

            val temps = listOf(7.4f, 8.0f, 8.2f, 7.6f, 6.9f, 6.2f, 5.6f, 5.2f, 4.9f, 4.7f, 4.9f, 5.6f)
            val chartTop = 172f
            val chartBottom = 220f
            val tMin = 4.0f
            val tMax = 8.8f
            val stepX = contentWidth / (temps.size - 1)
            val points = temps.mapIndexed { index, t ->
                Offset(
                    X(left + index * stepX),
                    Y(chartBottom - ((t - tMin) / (tMax - tMin)) * (chartBottom - chartTop))
                )
            }
            val curve = smoothOpenPath(points)
            val area = Path().apply {
                addPath(curve)
                lineTo(X(right), Y(chartBottom + 2f))
                lineTo(X(left), Y(chartBottom + 2f))
                close()
            }
            drawPath(
                area,
                brush = Brush.verticalGradient(
                    colors = listOf(accent.copy(alpha = if (dark) 0.30f else 0.20f), accent.copy(alpha = 0f)),
                    startY = Y(chartTop),
                    endY = Y(chartBottom + 2f)
                )
            )
            drawPath(curve, accent.copy(alpha = if (dark) 0.98f else 0.90f), style = artStroke(2.3f))

            // "Şimdi" işaretçisi (2. nokta).
            val nowPoint = points[1]
            drawLine(
                color = accent.copy(alpha = 0.38f),
                start = Offset(nowPoint.x, Y(chartTop - 6f)),
                end = Offset(nowPoint.x, Y(chartBottom + 6f)),
                strokeWidth = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.6f * u, 2.6f * u), 0f)
            )
            drawCircle(surface, radius = 5.2f * u, center = nowPoint)
            drawCircle(accent, radius = 3.1f * u, center = nowPoint)
            label("Şimdi", left + stepX + 7f, 168f, 8.2f, accent, FontWeight.SemiBold)

            val hourLabels = listOf("12:00", "15:00", "18:00", "21:00", "00:00")
            val hourIndexes = listOf(0, 3, 6, 9, 11)
            hourLabels.forEachIndexed { i, value ->
                val cx = left + hourIndexes[i] * stepX
                val align = when (i) {
                    0 -> TextAlign.Left
                    hourLabels.lastIndex -> TextAlign.Right
                    else -> TextAlign.Center
                }
                label(value, cx, 224f, 8.4f, muted.copy(alpha = 0.9f), FontWeight.Normal, align)
            }

            // --- Ayırıcı ---
            drawLine(
                border.copy(alpha = if (dark) 0.9f else 0.85f),
                Offset(X(left), Y(244f)),
                Offset(X(right), Y(244f)),
                strokeWidth = 1.dp.toPx()
            )

            // --- Günlük aralıklar ---
            label("Günlük · 10 gün", left, 250f, 9.6f, muted, FontWeight.Medium)

            val days = listOf("Bugün", "Yarın", "Pzt", "Sal")
            val ranges = listOf(5.1f to 9.8f, 4.8f to 10.4f, 5.6f to 11.2f, 5.2f to 10.6f)
            val dMin = 3.5f
            val dMax = 12.5f
            val trackLeft = 80f
            val trackRight = 288f
            val rowTop = 268f
            val rowStep = 16.5f
            days.forEachIndexed { i, day ->
                val top = rowTop + i * rowStep
                val centerY = top + 7.5f
                val (lo, hi) = ranges[i]
                label(
                    day,
                    left,
                    top + 0.5f,
                    9.8f,
                    if (i == 0) text else muted,
                    if (i == 0) FontWeight.SemiBold else FontWeight.Normal
                )
                drawLine(
                    color = border.copy(alpha = if (dark) 0.95f else 0.8f),
                    start = Offset(X(trackLeft), Y(centerY)),
                    end = Offset(X(trackRight), Y(centerY)),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round
                )
                val xLo = trackLeft + ((lo - dMin) / (dMax - dMin)) * (trackRight - trackLeft)
                val xHi = trackLeft + ((hi - dMin) / (dMax - dMin)) * (trackRight - trackLeft)
                drawLine(
                    color = accent.copy(alpha = if (i == 0) 0.72f else 0.50f),
                    start = Offset(X(xLo), Y(centerY)),
                    end = Offset(X(xHi), Y(centerY)),
                    strokeWidth = 4.2.dp.toPx(),
                    cap = StrokeCap.Round
                )
                drawCircle(accent.copy(alpha = 0.55f), radius = 2.1f * u, center = Offset(X(xLo), Y(centerY)))
                drawCircle(accent, radius = 2.5f * u, center = Offset(X(xHi), Y(centerY)))
                label("${hi.toInt()}°", 328f, top + 0.5f, 9.8f, if (i == 0) text else muted, FontWeight.Medium, TextAlign.Right)
                label("${lo.toInt()}°", 349f, top + 0.5f, 9.8f, muted, FontWeight.Normal, TextAlign.Right)
            }

            // Kenar taş dokusu.
            dustDots(
                u = u,
                color = muted,
                dots = listOf(
                    Triple(344f, 44f, 1.1f), Triple(354f, 96f, 0.9f), Triple(12f, 140f, 1.0f),
                    Triple(358f, 160f, 0.9f), Triple(14f, 236f, 0.9f)
                ),
                alpha = if (dark) 0.42f else 0.26f
            )
        }
    }
}

// ---- 3. Sayfa: Radar, widget ve uyarılar ------------------------------------------

/**
 * Eş merkezli radar halkaları, tarama izi, yağış lekeleri; sağda mini widget, yağmur
 * bildirimi ve fırtına uyarısı. Sol taraf yön/yağış, sağ taraf uygulamanın büyük
 * resimdeki diğer iki yüzeyi.
 */
@Composable
fun OnboardingRadarArt(modifier: Modifier = Modifier) {
    OnboardingArtCard(
        modifier = modifier.aspectRatio(DESIGN_WIDTH / RADAR_HEIGHT),
        description = "Çizim: Eş merkezli radar halkaları ve yağış lekeleri; yanında mini hava durumu widget'ı, yağmur bildirimi ve fırtına uyarısı."
    ) {
        val palette = LocalRasitPalette.current
        val textMeasurer = rememberTextMeasurer()
        val localDensity = LocalDensity.current
        val artDensity = remember(localDensity) { Density(localDensity.density, fontScale = 1f) }
        Canvas(modifier = Modifier.fillMaxSize()) {
            val u = size.width / DESIGN_WIDTH
            fun X(v: Float) = v * u
            fun Y(v: Float) = v * u
            val dark = palette.isDark
            val accent = palette.accent
            val warn = palette.warn
            val muted = palette.muted
            val text = palette.text
            val border = palette.border
            val bg = palette.background
            val surface = palette.surface

            fun layoutOf(value: String, size: Float, color: Color, weight: FontWeight = FontWeight.Medium): TextLayoutResult =
                textMeasurer.measure(
                    text = value,
                    style = TextStyle(
                        fontSize = (size * u / localDensity.density).sp,
                        color = color,
                        fontWeight = weight
                    ),
                    density = artDensity,
                    maxLines = 1,
                    softWrap = false
                )

            fun label(
                value: String,
                x: Float,
                yTop: Float,
                size: Float,
                color: Color,
                weight: FontWeight = FontWeight.Medium,
                align: TextAlign = TextAlign.Left
            ) {
                val layout = layoutOf(value, size, color, weight)
                val width = layout.size.width / u
                val leftPos = when (align) {
                    TextAlign.Right, TextAlign.End -> x - width
                    TextAlign.Center -> x - width / 2f
                    else -> x
                }
                drawText(layout, topLeft = Offset(X(leftPos), Y(yTop)))
            }

            val cx = 118f
            val cy = 132f
            val radius = 84f
            val center = Offset(X(cx), Y(cy))

            // Radar zemini: yumuşak soğuk ışık + hafif taş dokusu.
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(accent.copy(alpha = if (dark) 0.14f else 0.09f), accent.copy(alpha = 0f)),
                    center = center,
                    radius = X(radius + 46f)
                ),
                radius = X(radius + 46f),
                center = center
            )
            dustDots(
                u = u,
                color = muted,
                dots = listOf(
                    Triple(26f, 32f, 1.2f), Triple(204f, 26f, 1.0f), Triple(354f, 250f, 1.0f),
                    Triple(26f, 240f, 1.1f), Triple(212f, 248f, 0.9f), Triple(8f, 132f, 0.9f)
                ),
                alpha = if (dark) 0.46f else 0.28f
            )

            // Kadran çentikleri (15°'de bir; çiftler daha uzun).
            for (i in 0 until 24) {
                val angle = Math.toRadians(i * 15.0)
                val dir = Offset(cos(angle).toFloat(), sin(angle).toFloat())
                val inner = if (i % 2 == 0) radius + 5f else radius + 3f
                val outer = if (i % 2 == 0) radius + 11f else radius + 8f
                drawLine(
                    color = muted.copy(alpha = if (i % 2 == 0) 0.48f else 0.28f),
                    start = Offset(center.x + dir.x * X(inner), center.y + dir.y * X(inner)),
                    end = Offset(center.x + dir.x * X(outer), center.y + dir.y * X(outer)),
                    strokeWidth = 1.1.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }

            // Eş merkezli halkalar.
            drawCircle(accent.copy(alpha = if (dark) 0.72f else 0.62f), radius = X(radius), center = center, style = artStroke(1.7f))
            drawCircle(accent.copy(alpha = 0.30f), radius = X(62f), center = center, style = artStroke(1.2f))
            drawCircle(accent.copy(alpha = 0.24f), radius = X(40f), center = center, style = artStroke(1.1f))
            drawCircle(accent.copy(alpha = 0.20f), radius = X(18f), center = center, style = artStroke(1.1f))

            // Artı işaretleri.
            drawLine(accent.copy(alpha = 0.18f), Offset(X(cx - radius), Y(cy)), Offset(X(cx + radius), Y(cy)), strokeWidth = 1.dp.toPx())
            drawLine(accent.copy(alpha = 0.18f), Offset(X(cx), Y(cy - radius)), Offset(X(cx), Y(cy + radius)), strokeWidth = 1.dp.toPx())

            // Tarama izi: -60° yönünde (sağ üst) dönen hafif koni + öncü çizgi.
            val sweepAngle = Math.toRadians(-60.0)
            val sweepDir = Offset(cos(sweepAngle).toFloat(), sin(sweepAngle).toFloat())
            val radarClip = Path().apply { addOval(Rect(center, radius * u)) }
            clipPath(radarClip) {
                drawCircle(
                    brush = Brush.sweepGradient(
                        0f to accent.copy(alpha = 0f),
                        0.68f to accent.copy(alpha = 0f),
                        0.80f to accent.copy(alpha = if (dark) 0.18f else 0.13f),
                        0.835f to accent.copy(alpha = if (dark) 0.34f else 0.26f),
                        0.90f to accent.copy(alpha = if (dark) 0.12f else 0.08f),
                        1f to accent.copy(alpha = 0f),
                        center = center
                    ),
                    radius = X(radius),
                    center = center
                )
            }
            drawLine(
                color = accent.copy(alpha = 0.86f),
                start = center,
                end = Offset(center.x + sweepDir.x * X(radius), center.y + sweepDir.y * X(radius)),
                strokeWidth = 1.9.dp.toPx(),
                cap = StrokeCap.Round
            )

            // Ana yağış hücresi (sağ üst kadran) + ince yağış taraması.
            val mainBlob = smoothClosedPath(
                blobPoints(Offset(X(158f), Y(100f)), rx = X(31f), ry = X(24f), lobes = 9, phase = 0.7f)
            )
            drawPath(mainBlob, accent.copy(alpha = if (dark) 0.34f else 0.26f))
            drawPath(mainBlob, accent.copy(alpha = 0.88f), style = artStroke(1.5f))
            listOf(
                Triple(148f, 96f, 6f), Triple(157f, 98f, 6.5f), Triple(167f, 95f, 6f),
                Triple(153f, 106f, 5f), Triple(163f, 106f, 5f)
            ).forEach { (x, y, len) ->
                drawLine(
                    color = accent.copy(alpha = 0.62f),
                    start = Offset(X(x), Y(y)),
                    end = Offset(X(x - 3f), Y(y + len)),
                    strokeWidth = 1.5.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }

            // Küçük takip hücresi.
            val smallBlob = smoothClosedPath(
                blobPoints(Offset(X(183f), Y(136f)), rx = X(11f), ry = X(8.5f), lobes = 7, phase = 2.1f)
            )
            drawPath(smallBlob, accent.copy(alpha = if (dark) 0.26f else 0.18f))
            drawPath(smallBlob, accent.copy(alpha = 0.60f), style = artStroke(1.2f))

            // Uyarı hücresi (sol alt kadran): fırtına çekirdeği.
            val warnBlob = smoothClosedPath(
                blobPoints(Offset(X(82f), Y(176f)), rx = X(17f), ry = X(13f), lobes = 8, phase = 4.0f)
            )
            drawPath(warnBlob, warn.copy(alpha = if (dark) 0.34f else 0.24f))
            drawPath(warnBlob, warn.copy(alpha = 0.88f), style = artStroke(1.4f))

            // Merkez: konum iğnesi + halka ("siz").
            drawCircle(accent.copy(alpha = 0.40f), radius = X(10.5f), center = center, style = artStroke(1.3f))
            val pin = Path().apply {
                moveTo(X(cx), Y(cy + 9f))
                cubicTo(X(cx - 5.2f), Y(cy + 2.4f), X(cx - 6.2f), Y(cy - 0.4f), X(cx - 6.2f), Y(cy - 2.6f))
                cubicTo(X(cx - 6.2f), Y(cy - 6.2f), X(cx - 3.2f), Y(cy - 8.4f), X(cx), Y(cy - 8.4f))
                cubicTo(X(cx + 3.2f), Y(cy - 8.4f), X(cx + 6.2f), Y(cy - 6.2f), X(cx + 6.2f), Y(cy - 2.6f))
                cubicTo(X(cx + 6.2f), Y(cy - 0.4f), X(cx + 5.2f), Y(cy + 2.4f), X(cx), Y(cy + 9f))
                close()
            }
            drawPath(pin, bg.copy(alpha = 0.92f))
            drawPath(pin, accent, style = artStroke(1.8f))
            drawCircle(accent, radius = X(2.1f), center = Offset(X(cx), Y(cy - 2.4f)))

            // Radar ölçek notu.
            label("20 km", 160f, 220f, 8.2f, muted.copy(alpha = 0.9f), FontWeight.Medium)

            // ---- Sağ sütun: widget + bildirim + uyarı ----
            val colLeft = 226f
            val colRight = 349f
            val colWidth = colRight - colLeft

            fun card(
                top: Float,
                height: Float,
                radiusDp: Float,
                strokeColor: Color = border
            ) {
                drawRoundRect(
                    color = bg,
                    topLeft = Offset(X(colLeft), Y(top)),
                    size = Size(X(colWidth), Y(height)),
                    cornerRadius = CornerRadius(X(radiusDp), X(radiusDp))
                )
                drawRoundRect(
                    color = strokeColor,
                    topLeft = Offset(X(colLeft), Y(top)),
                    size = Size(X(colWidth), Y(height)),
                    cornerRadius = CornerRadius(X(radiusDp), X(radiusDp)),
                    style = Stroke(width = 1.dp.toPx())
                )
            }

            // Mini widget (2x2): "Ilgın", 7°, durum, kıvılcım eğrisi.
            card(top = 22f, height = 102f, radiusDp = 16f)
            drawPermissionGlyph(
                kind = OnboardingPermissionKind.LOCATION,
                center = Offset(X(238f), Y(37f)),
                box = 13f * u,
                tint = accent,
                accent = accent,
                strokeWidth = 1.2.dp.toPx()
            )
            label("Ilgın", 247f, 31.5f, 9.4f, muted, FontWeight.Medium)
            label("Rasıt", colRight - 10f, 32f, 7.6f, muted.copy(alpha = 0.72f), FontWeight.Medium, TextAlign.Right)

            label("7°", 238f, 46f, 29f, text, FontWeight.Medium)
            label("Parçalı bulutlu", 240f, 86f, 8.2f, muted, FontWeight.Normal)

            // Widget glyph: güneş + bulut.
            drawCircle(warn.copy(alpha = 0.95f), radius = X(6.6f), center = Offset(X(324f), Y(56f)))
            drawCircle(warn.copy(alpha = 0.20f), radius = X(13.5f), center = Offset(X(324f), Y(56f)))
            val wCloud = Path().apply {
                moveTo(X(306f), Y(74f))
                cubicTo(X(298f), Y(74f), X(297f), Y(64f), X(305f), Y(63f))
                cubicTo(X(305f), Y(55f), X(318f), Y(54f), X(320f), Y(61f))
                cubicTo(X(327f), Y(60f), X(332f), Y(66f), X(329f), Y(70f))
                cubicTo(X(328f), Y(73f), X(326f), Y(74f), X(323f), Y(74f))
                close()
            }
            drawPath(wCloud, bg)
            drawPath(wCloud, accent.copy(alpha = 0.85f), style = artStroke(1.6f))

            // Widget kıvılcım eğrisi.
            val sparkPoints = listOf(
                Offset(X(240f), Y(110f)), Offset(X(258f), Y(106f)), Offset(X(276f), Y(108f)),
                Offset(X(294f), Y(101f)), Offset(X(312f), Y(103f)), Offset(X(330f), Y(96f)),
                Offset(X(340f), Y(99f))
            )
            val spark = smoothOpenPath(sparkPoints)
            val sparkArea = Path().apply {
                addPath(spark)
                lineTo(X(340f), Y(116f))
                lineTo(X(240f), Y(116f))
                close()
            }
            drawPath(
                sparkArea,
                brush = Brush.verticalGradient(
                    colors = listOf(accent.copy(alpha = 0.18f), accent.copy(alpha = 0f)),
                    startY = Y(94f),
                    endY = Y(116f)
                )
            )
            drawPath(spark, accent.copy(alpha = 0.90f), style = artStroke(1.8f))
            drawCircle(surface, radius = 3.2f * u, center = sparkPoints.last())
            drawCircle(accent, radius = 1.9f * u, center = sparkPoints.last())

            // Yağmur bildirimi (canlı bildirim / uyarı).
            card(top = 136f, height = 50f, radiusDp = 16f)
            val notifDrop = Path().apply {
                moveTo(X(248f), Y(148f))
                cubicTo(X(242.6f), Y(156.2f), X(242.6f), Y(162.6f), X(248f), Y(162.6f))
                cubicTo(X(253.4f), Y(162.6f), X(253.4f), Y(156.2f), X(248f), Y(148f))
                close()
            }
            drawPath(notifDrop, accent)
            label("Yağmur başlıyor", 260f, 145.5f, 9.2f, text, FontWeight.SemiBold)
            label("35 dk içinde · %70", 260f, 160f, 8.2f, muted, FontWeight.Normal)
            drawCircle(accent, radius = X(2.2f), center = Offset(X(336f), Y(152f)))

            // Fırtına uyarısı satırı.
            card(top = 198f, height = 42f, radiusDp = 14f)
            drawRoundRect(
                color = warn,
                topLeft = Offset(X(234f), Y(206f)),
                size = Size(X(3f), Y(26f)),
                cornerRadius = CornerRadius(X(1.5f), X(1.5f))
            )
            drawCircle(warn, radius = X(3.2f), center = Offset(X(248f), Y(214f)))
            label("Fırtına uyarısı", 258f, 205.5f, 8.8f, text, FontWeight.SemiBold)
            label("15:00 · 45 km/sa", 258f, 218f, 8.0f, muted, FontWeight.Normal)
        }
    }
}

// ---- 4. Sayfa: İzinler sizde ------------------------------------------------------

/**
 * Kalkan içinde "Sakin Ufuk" motifi; çevresinde konum, bildirim ve pil rozetleri ince
 * kesikli çizgilerle kalkana bağlanır. Mesaj: izinler sizde, çerçevesi sakin.
 * İzin satırlarının ikonları için [OnboardingPermissionIcon] kullanılır.
 */
@Composable
fun OnboardingPrivacyArt(modifier: Modifier = Modifier) {
    OnboardingArtCard(
        modifier = modifier.aspectRatio(DESIGN_WIDTH / PRIVACY_HEIGHT),
        description = "Çizim: İçinde ufuk ve güneş motifi olan bir kalkan; konum, bildirim ve pil ikonları kalkana bağlanıyor."
    ) {
        val palette = LocalRasitPalette.current
        Canvas(modifier = Modifier.fillMaxSize()) {
            val u = size.width / DESIGN_WIDTH
            fun X(v: Float) = v * u
            fun Y(v: Float) = v * u
            val dark = palette.isDark
            val accent = palette.accent
            val warn = palette.warn
            val muted = palette.muted
            val border = palette.border
            val bg = palette.background

            // Kalkan arkasında sıcak ışık.
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(warn.copy(alpha = if (dark) 0.16f else 0.12f), warn.copy(alpha = 0f)),
                    center = Offset(X(185f), Y(52f)),
                    radius = X(76f)
                ),
                radius = X(76f),
                center = Offset(X(185f), Y(52f))
            )

            dustDots(
                u = u,
                color = muted,
                dots = listOf(
                    Triple(28f, 22f, 1.2f), Triple(96f, 16f, 1.0f), Triple(140f, 28f, 1.1f),
                    Triple(238f, 24f, 1.0f), Triple(286f, 20f, 1.2f), Triple(346f, 90f, 1.0f),
                    Triple(34f, 102f, 1.1f), Triple(118f, 108f, 0.9f), Triple(262f, 104f, 1.0f),
                    Triple(176f, 12f, 0.9f), Triple(228f, 108f, 0.9f), Triple(200f, 14f, 0.8f)
                ),
                alpha = if (dark) 0.46f else 0.28f
            )

            // Bağlantı çizgileri (kesikli, yumuşak kavis) + kalkan ucundaki düğümler.
            val dash = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 4.dp.toPx()), 0f)
            val pinLink = Path().apply {
                moveTo(X(72f), Y(36f))
                cubicTo(X(100f), Y(36f), X(122f), Y(44f), X(149f), Y(44f))
            }
            drawPath(pinLink, accent.copy(alpha = 0.42f), style = artStroke(1.3f, pathEffect = dash))
            val bellLink = Path().apply {
                moveTo(X(72f), Y(86f))
                cubicTo(X(100f), Y(86f), X(122f), Y(78f), X(149f), Y(76f))
            }
            drawPath(bellLink, accent.copy(alpha = 0.42f), style = artStroke(1.3f, pathEffect = dash))
            drawLine(
                color = accent.copy(alpha = 0.42f),
                start = Offset(X(298f), Y(62f)),
                end = Offset(X(222f), Y(62f)),
                strokeWidth = 1.3.dp.toPx(),
                pathEffect = dash,
                cap = StrokeCap.Round
            )
            listOf(Offset(X(151f), Y(44f)), Offset(X(151f), Y(76f)), Offset(X(220f), Y(62f))).forEach { dot ->
                drawCircle(accent, radius = 2.5f * u, center = dot)
            }

            // Kalkan.
            val shield = Path().apply {
                moveTo(X(151f), Y(16f))
                lineTo(X(219f), Y(16f))
                lineTo(X(219f), Y(52f))
                cubicTo(X(219f), Y(78f), X(203f), Y(96f), X(185f), Y(108f))
                cubicTo(X(167f), Y(96f), X(151f), Y(78f), X(151f), Y(52f))
                close()
            }
            drawPath(shield, accent.copy(alpha = if (dark) 0.16f else 0.10f))
            drawPath(shield, accent.copy(alpha = if (dark) 0.95f else 0.88f), style = artStroke(2f))

            // Kalkan içi: "C — Sakin Ufuk" — ufuk yayı + güneş + kısa alt çizgi.
            drawCircle(warn.copy(alpha = 0.22f), radius = X(13f), center = Offset(X(197f), Y(46f)))
            drawCircle(warn.copy(alpha = 0.95f), radius = X(5.8f), center = Offset(X(198f), Y(45f)))
            val innerArc = Path().apply {
                moveTo(X(167f), Y(60f))
                quadraticTo(X(183f), Y(41f), X(204f), Y(57f))
            }
            drawPath(innerArc, accent.copy(alpha = 0.95f), style = artStroke(1.7f))
            drawLine(
                accent.copy(alpha = 0.50f),
                Offset(X(175f), Y(70f)),
                Offset(X(197f), Y(69f)),
                strokeWidth = 1.5.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawLine(
                accent.copy(alpha = 0.28f),
                Offset(X(182f), Y(79f)),
                Offset(X(190f), Y(79f)),
                strokeWidth = 1.4.dp.toPx(),
                cap = StrokeCap.Round
            )

            // Rozetler: konum (sol üst), bildirim (sol alt), pil (sağ).
            fun badge(centerX: Float, centerY: Float, kind: OnboardingPermissionKind) {
                drawCircle(bg, radius = X(19f), center = Offset(X(centerX), Y(centerY)))
                drawCircle(border, radius = X(19f), center = Offset(X(centerX), Y(centerY)), style = artStroke(1.1f))
                drawPermissionGlyph(
                    kind = kind,
                    center = Offset(X(centerX), Y(centerY)),
                    box = 22f * u,
                    tint = accent,
                    accent = accent,
                    strokeWidth = 1.8.dp.toPx()
                )
            }
            badge(53f, 36f, OnboardingPermissionKind.LOCATION)
            badge(53f, 86f, OnboardingPermissionKind.NOTIFICATIONS)
            badge(317f, 62f, OnboardingPermissionKind.BATTERY)

            // İnce yörünge yayları (dekoratif).
            drawArc(
                color = accent.copy(alpha = 0.22f),
                startAngle = 200f,
                sweepAngle = 70f,
                useCenter = false,
                topLeft = Offset(X(92f), Y(10f)),
                size = Size(X(60f), Y(60f)),
                style = artStroke(1.1f)
            )
            drawArc(
                color = accent.copy(alpha = 0.22f),
                startAngle = -20f,
                sweepAngle = 70f,
                useCenter = false,
                topLeft = Offset(X(258f), Y(82f)),
                size = Size(X(60f), Y(60f)),
                style = artStroke(1.1f)
            )
        }
    }
}
