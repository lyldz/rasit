package com.lyldz.rasit.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lyldz.rasit.alerts.BannerDecision
import com.lyldz.rasit.alerts.BannerDestination
import com.lyldz.rasit.alerts.WeatherBannerIcon
import com.lyldz.rasit.alerts.WeatherBannerKind
import com.lyldz.rasit.alerts.WeatherBannerSignal
import com.lyldz.rasit.ui.RasitNote
import com.lyldz.rasit.ui.RasitNoteKind
import com.lyldz.rasit.ui.theme.LocalRasitPalette
import com.lyldz.rasit.ui.theme.tnum
import com.lyldz.rasit.util.TimeFormat
import kotlin.math.cos
import kotlin.math.sin

/**
 * Şeride dokununca Ana Sayfa'nın uygulayacağı eylem. [BannerDestination] → eylem eşlemesi
 * [bannerActionFor] ve [alertSheetActionFor] saf fonksiyonlarındadır; UI yalnız bu
 * eylemleri tüketir.
 */
enum class BannerAction {
    OPEN_RADAR,
    OPEN_ALERTS_SHEET,
    OPEN_AQI_SHEET,
    OPEN_UV_DETAIL,
    DISMISS
}

/**
 * Şerit tıklama haritası: RADAR → Radar sekmesi; AIR_QUALITY → AQI sheet; UV_INDEX → UV
 * metrik detayı; ALERTS (fırtına) ve HOURLY_FORECAST (don) → uyarılar sheet'i.
 */
fun bannerActionFor(destination: BannerDestination): BannerAction = when (destination) {
    BannerDestination.RADAR -> BannerAction.OPEN_RADAR
    BannerDestination.AIR_QUALITY -> BannerAction.OPEN_AQI_SHEET
    BannerDestination.UV_INDEX -> BannerAction.OPEN_UV_DETAIL
    BannerDestination.ALERTS -> BannerAction.OPEN_ALERTS_SHEET
    BannerDestination.HOURLY_FORECAST -> BannerAction.OPEN_ALERTS_SHEET
}

/**
 * Uyarılar sheet'i içindeki hedef aksiyonlar: fırtına satırı Radarı açar, don satırı
 * saatlik tahmini kapatır (zaten ekranda), diğerleri ilgili detayı açar.
 */
fun alertSheetActionFor(destination: BannerDestination): BannerAction = when (destination) {
    BannerDestination.RADAR, BannerDestination.ALERTS -> BannerAction.OPEN_RADAR
    BannerDestination.AIR_QUALITY -> BannerAction.OPEN_AQI_SHEET
    BannerDestination.UV_INDEX -> BannerAction.OPEN_UV_DETAIL
    BannerDestination.HOURLY_FORECAST -> BannerAction.DISMISS
}

/** Şeridin TalkBack `onClickLabel` metni ("... aç"). */
fun bannerClickLabel(destination: BannerDestination): String = when (destination) {
    BannerDestination.RADAR -> "Radarı aç"
    BannerDestination.AIR_QUALITY -> "Hava kalitesi detayını aç"
    BannerDestination.UV_INDEX -> "UV detayını aç"
    BannerDestination.ALERTS -> "Uyarıları aç"
    BannerDestination.HOURLY_FORECAST -> "Uyarıları aç"
}

/** Uyarılar sheet'indeki satır aksiyon etiketi. */
fun alertSheetActionLabel(destination: BannerDestination): String = when (destination) {
    BannerDestination.RADAR -> "Radar'da gör"
    BannerDestination.ALERTS -> "Radar'da gör"
    BannerDestination.AIR_QUALITY -> "Hava kalitesi"
    BannerDestination.UV_INDEX -> "UV detayı"
    BannerDestination.HOURLY_FORECAST -> "Saatlik tahmin"
}

/**
 * Şeritte gösterilen metin: sinyalin kısa `text` alanı + varsa başlangıç saati
 * ("Yakında yağış · 12:45"). Motorun `text`/`accessibilityText` alanları değiştirilmez.
 */
fun bannerDisplayText(signal: WeatherBannerSignal): String {
    val clock = TimeFormat.formatClock(signal.startTime).takeIf { it != "—" }
    return if (clock != null) "${signal.text} · $clock" else signal.text
}

/**
 * Tek özet slotunun dedupe kuralı: banner RAIN/STORM iken RAIN notu, banner FROST iken
 * FROST notu gizlenir; WIND_GUST/TEMP_SWING notları korunur. Banner yoksa not listesi
 * olduğu gibi döner (eskisi gibi en yüksek öncelikli not gösterilir).
 *
 * `WeatherBannerKind`'a ileride eklenecek türler (ör. POLLEN) `else` dalıyla güvenli
 * biçimde ele alınır: yalnız yukarıdaki açık eşleşmeler notu gizler.
 */
fun visibleNotesAfterBanner(notes: List<RasitNote>, banner: BannerDecision?): List<RasitNote> {
    if (banner == null) return notes
    val bannerKind = banner.kind
    return notes.filter { note ->
        when (note.kind) {
            RasitNoteKind.RAIN -> bannerKind != WeatherBannerKind.RAIN &&
                bannerKind != WeatherBannerKind.STORM
            RasitNoteKind.FROST -> bannerKind != WeatherBannerKind.FROST
            RasitNoteKind.WIND_GUST, RasitNoteKind.TEMP_SWING -> true
        }
    }
}

/** Şerit tonu: yağış ve UV `accent`; fırtına, don, kötü AQI ve polen `warn`. */
fun bannerUsesWarnTone(kind: WeatherBannerKind): Boolean = when (kind) {
    WeatherBannerKind.RAIN, WeatherBannerKind.HIGH_UV -> false
    // STORM, FROST, BAD_AQI ve ileride eklenecek uyarı türleri (POLLEN dahil).
    else -> true
}

/**
 * Şerit ikonu eşlemesi `kind` üzerinden yapılır: POLLEN dahil AQI dışı bilinmeyen türler
 * `AIR_QUALITY` çizimini kullanır; `WeatherBannerIcon` enum'una dokunulmaz.
 */
fun bannerIconFor(kind: WeatherBannerKind): WeatherBannerIcon = when (kind) {
    WeatherBannerKind.STORM -> WeatherBannerIcon.STORM
    WeatherBannerKind.RAIN -> WeatherBannerIcon.RAIN
    WeatherBannerKind.FROST -> WeatherBannerIcon.FROST
    WeatherBannerKind.HIGH_UV -> WeatherBannerIcon.UV
    // BAD_AQI ve POLLEN (ve ileride eklenecek diğer uyarılar) hava kalitesi ikonu.
    else -> WeatherBannerIcon.AIR_QUALITY
}

/**
 * Hero altındaki tek satırlık durum şeridi: 3 dp renkli sol çubuk, ikon, kısa metin
 * (+ varsa saat), chevron. Tüm satır `Role.Button`; TalkBack `accessibilityText` okur ve
 * `liveRegion = Polite` ile şerit belirdiğinde duyurulur. `min 48 dp` dokunma hedefi
 * 14 dp dikey iç boşluk + 20 dp satır yüksekliğiyle garanti edilir; %200 fontta metin
 * satır sarar ve yükseklik büyür.
 */
@Composable
fun WeatherBanner(
    decision: BannerDecision,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalRasitPalette.current
    val tone = if (bannerUsesWarnTone(decision.kind)) palette.warn else palette.accent
    val shape = RoundedCornerShape(12.dp)
    val label = bannerClickLabel(decision.destination)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .clip(shape)
            .background(palette.surface)
            .border(1.dp, palette.border, shape)
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = decision.accessibilityText
                liveRegion = LiveRegionMode.Polite
            },
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Sol renk çubuğu: renk tek başına anlam taşımaz; ikon + metin de aynı olayı anlatır.
        Box(
            modifier = Modifier
                .width(3.dp)
                .fillMaxHeight()
                .background(tone)
        )
        Spacer(Modifier.width(12.dp))
        WeatherBannerGlyph(
            icon = bannerIconFor(decision.kind),
            tint = tone,
            modifier = Modifier.size(20.dp).clearAndSetSemantics { }
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = bannerDisplayText(decision.primary),
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium).tnum(),
            color = palette.text,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(vertical = 14.dp)
        )
        Spacer(Modifier.width(8.dp))
        LineIcon(
            kind = LineIconKind.CHEVRON_RIGHT,
            modifier = Modifier.size(16.dp),
            tint = palette.muted
        )
        Spacer(Modifier.width(12.dp))
    }
}

/**
 * Uyarılar sheet'i: `decision.ranked` sinyallerini öncelik sırasıyla ikon, kısa metin,
 * erişilebilir açıklama ve hedef aksiyonla listeler. Her satırın aksiyonu
 * [alertSheetActionFor] ile belirlenir; "Kapat" ve geri/dışarı dokunma kapatır.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WeatherAlertsSheet(
    decision: BannerDecision,
    onAction: (BannerAction) -> Unit,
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
        WeatherAlertsSheetContent(decision = decision, onAction = onAction, onDismiss = onDismiss)
    }
}

/**
 * Uyarılar sheet'inin içeriği: öncelik sırasıyla sinyaller, erişilebilir açıklama ve hedef
 * aksiyon. [WeatherAlertsSheet] bunu `ModalBottomSheet` içinde sunar; golden testleri
 * içeriği doğrudan render edebilir.
 */
@Composable
fun WeatherAlertsSheetContent(
    decision: BannerDecision,
    onAction: (BannerAction) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalRasitPalette.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 24.dp)
    ) {
        Text(
            text = "Hava uyarıları",
            style = MaterialTheme.typography.titleLarge,
            color = palette.text,
            modifier = Modifier.semantics { heading() }
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "Öncelik sırasıyla yaklaşan hava durumu.",
            style = MaterialTheme.typography.bodyMedium,
            color = palette.muted
        )
        Spacer(Modifier.height(8.dp))
        decision.ranked.forEach { signal ->
            AlertSignalRow(
                signal = signal,
                onAction = { onAction(alertSheetActionFor(signal.destination)) }
            )
        }
        Spacer(Modifier.height(4.dp))
        Hairline()
        Spacer(Modifier.height(8.dp))
        TextButton(
            onClick = onDismiss,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
        ) {
            Text(
                text = "Kapat",
                style = MaterialTheme.typography.labelLarge,
                color = palette.accent
            )
        }
    }
}

@Composable
private fun AlertSignalRow(
    signal: WeatherBannerSignal,
    onAction: () -> Unit
) {
    val palette = LocalRasitPalette.current
    val tone = if (bannerUsesWarnTone(signal.kind)) palette.warn else palette.accent
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.Top
    ) {
        WeatherBannerGlyph(
            icon = bannerIconFor(signal.kind),
            tint = tone,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(20.dp)
                .clearAndSetSemantics { }
        )
        Spacer(Modifier.width(12.dp))
        Column(
            modifier = Modifier
                .weight(1f)
                .semantics(mergeDescendants = true) {
                    contentDescription = signal.accessibilityText
                }
        ) {
            Text(
                text = bannerDisplayText(signal),
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium).tnum(),
                color = palette.text
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = signal.accessibilityText,
                style = MaterialTheme.typography.bodySmall,
                color = palette.muted
            )
            Spacer(Modifier.height(4.dp))
            TextButton(
                onClick = onAction,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(
                    text = alertSheetActionLabel(signal.destination),
                    style = MaterialTheme.typography.labelLarge,
                    color = palette.accent
                )
            }
        }
    }
}

/**
 * Şerit ikonları (20–24 dp): tek renk, yuvarlak uçlu 1,75–2 dp çizgi dili. `LineIcons`
 * ve `WeatherGlyph` dosyalarına dokunmadan beş minimal canvas çizim: STORM, RAIN, FROST,
 * AIR_QUALITY, UV.
 */
@Composable
fun WeatherBannerGlyph(
    icon: WeatherBannerIcon,
    tint: Color,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val s = size.minDimension
        val ox = (size.width - s) / 2f
        val oy = (size.height - s) / 2f
        val strokeWidth = (s * 0.085f).coerceAtLeast(1.2.dp.toPx())
        val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun p(x: Float, y: Float) = Offset(ox + x * s, oy + y * s)

        when (icon) {
            WeatherBannerIcon.RAIN -> {
                bannerCloud(tint, stroke, s, ox, oy)
                for (x in listOf(0.34f, 0.52f, 0.70f)) {
                    drawLine(
                        tint,
                        p(x, 0.74f),
                        p(x - 0.05f, 0.92f),
                        strokeWidth = strokeWidth,
                        cap = StrokeCap.Round
                    )
                }
            }
            WeatherBannerIcon.STORM -> {
                bannerCloud(tint, stroke, s, ox, oy, dy = -0.08f)
                val bolt = Path().apply {
                    val a = p(0.54f, 0.58f)
                    val b = p(0.40f, 0.76f)
                    val c = p(0.52f, 0.76f)
                    val d = p(0.45f, 0.96f)
                    moveTo(a.x, a.y)
                    lineTo(b.x, b.y)
                    lineTo(c.x, c.y)
                    lineTo(d.x, d.y)
                }
                drawPath(bolt, tint, style = stroke)
            }
            WeatherBannerIcon.FROST -> {
                val c = p(0.5f, 0.5f)
                val r = s * 0.34f
                for (deg in listOf(0.0, 60.0, 120.0)) {
                    val a = Math.toRadians(deg)
                    val dx = cos(a).toFloat()
                    val dy = sin(a).toFloat()
                    drawLine(
                        tint,
                        Offset(c.x - dx * r, c.y - dy * r),
                        Offset(c.x + dx * r, c.y + dy * r),
                        strokeWidth = strokeWidth,
                        cap = StrokeCap.Round
                    )
                    for (sign in listOf(-1f, 1f)) {
                        val bx = c.x + sign * dx * r * 0.62f
                        val by = c.y + sign * dy * r * 0.62f
                        val branch = Math.toRadians(deg + sign * 55.0)
                        val tx = cos(branch).toFloat() * r * 0.30f
                        val ty = sin(branch).toFloat() * r * 0.30f
                        drawLine(
                            tint,
                            Offset(bx - tx, by - ty),
                            Offset(bx + tx, by + ty),
                            strokeWidth = strokeWidth * 0.9f,
                            cap = StrokeCap.Round
                        )
                    }
                }
            }
            WeatherBannerIcon.AIR_QUALITY -> {
                val lines = listOf(0.30f to 0.62f, 0.52f to 0.84f, 0.74f to 0.56f)
                for ((y, endX) in lines) {
                    val wave = Path().apply {
                        val start = p(0.10f, y)
                        val c1 = p(0.30f, y - 0.11f)
                        val c2 = p(0.52f, y + 0.11f)
                        val end = p(endX, y)
                        moveTo(start.x, start.y)
                        cubicTo(c1.x, c1.y, c2.x, c2.y, end.x, end.y)
                    }
                    drawPath(wave, tint, style = stroke)
                }
            }
            WeatherBannerIcon.UV -> {
                val c = p(0.5f, 0.5f)
                drawCircle(tint, radius = s * 0.17f, center = c, style = stroke)
                for (i in 0 until 8) {
                    val a = Math.toRadians(i * 45.0)
                    val dx = cos(a).toFloat()
                    val dy = sin(a).toFloat()
                    drawLine(
                        tint,
                        Offset(c.x + dx * s * 0.27f, c.y + dy * s * 0.27f),
                        Offset(c.x + dx * s * 0.38f, c.y + dy * s * 0.38f),
                        strokeWidth = strokeWidth,
                        cap = StrokeCap.Round
                    )
                }
            }
        }
    }
}

private fun DrawScope.bannerCloud(
    color: Color,
    stroke: Stroke,
    s: Float,
    ox: Float,
    oy: Float,
    dy: Float = 0f
) {
    fun p(x: Float, y: Float) = Offset(ox + x * s, oy + (y + dy) * s)
    val path = Path().apply {
        val start = p(0.24f, 0.62f)
        moveTo(start.x, start.y)
        val a1 = p(0.08f, 0.62f); val a2 = p(0.07f, 0.46f); val a3 = p(0.22f, 0.44f)
        cubicTo(a1.x, a1.y, a2.x, a2.y, a3.x, a3.y)
        val b1 = p(0.22f, 0.28f); val b2 = p(0.44f, 0.24f); val b3 = p(0.50f, 0.38f)
        cubicTo(b1.x, b1.y, b2.x, b2.y, b3.x, b3.y)
        val c1 = p(0.58f, 0.24f); val c2 = p(0.80f, 0.30f); val c3 = p(0.76f, 0.46f)
        cubicTo(c1.x, c1.y, c2.x, c2.y, c3.x, c3.y)
        val d1 = p(0.90f, 0.46f); val d2 = p(0.92f, 0.62f); val d3 = p(0.76f, 0.62f)
        cubicTo(d1.x, d1.y, d2.x, d2.y, d3.x, d3.y)
        close()
    }
    drawPath(path, color, style = stroke)
}
