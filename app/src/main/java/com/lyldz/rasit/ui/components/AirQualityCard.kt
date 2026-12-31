package com.lyldz.rasit.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.lyldz.rasit.data.model.AirQuality
import com.lyldz.rasit.data.model.CachedWeather
import com.lyldz.rasit.ui.theme.LocalRasitPalette
import com.lyldz.rasit.ui.theme.RasitPalette
import com.lyldz.rasit.ui.theme.tnum
import com.lyldz.rasit.util.TimeFormat
import com.lyldz.rasit.util.Units

/** 0,1 tane/m³ altı "ölçüm düşük" sayılır; 0,05 üstü "etkin" polen kabul edilir. */
const val POLLEN_LOW_THRESHOLD: Double = 0.1

/** Bu eşiğin üstündeki en yüksek polen değeri sheet yorumuna maske uyarısı ekler. */
const val POLLEN_HIGH_THRESHOLD: Double = 20.0

/** Polen sheet'inin veri durumu: hiç veri yok / tümü düşük / anlamlı değerler var. */
enum class PollenSheetState { NO_DATA, LOW, VALUES }

/** Sheet'te gösterilen tek polen türü satırı. */
data class PollenRow(
    val name: String,
    val value: Double,
    val isDominant: Boolean
)

/**
 * Kategori rengi: ≤40 `accent` (iyi/makul), ≤60 `text` (orta), >60 `warn` (kötü ve üstü).
 * Renk tek başına anlam taşımaz; kategori adı her zaman yazılıdır (AA kontrast korunur).
 */
fun aqiColorFor(palette: RasitPalette, aqi: Int?): Color = when {
    aqi == null -> palette.muted
    aqi <= 40 -> palette.accent
    aqi <= 60 -> palette.text
    else -> palette.warn
}

/**
 * AQI değerine göre kısa, kural tabanlı Türkçe sağlık yorumu. [maxPollen] yüksekse
 * (≥ [POLLEN_HIGH_THRESHOLD]) alerji notu eklenir.
 */
fun aqiHealthComment(aqi: Int?, maxPollen: Double? = null): String {
    val base = when {
        aqi == null -> "Hava kalitesi verisi yok."
        aqi <= 40 -> "Hava temiz; dışarıda rahatça vakit geçirebilirsiniz."
        aqi <= 60 -> "Hava orta; hassas gruplar dışarıda uzun süre kalmamalı."
        aqi <= 80 -> "Hava kirli; dışarıda uzun süre kalmayın."
        aqi <= 100 -> "Hava çok kirli; mümkünse kısa süre dışarıda kalın."
        else -> "Hava aşırı kirli; mümkünse dışarı çıkmayın."
    }
    val pollen = maxPollen?.takeIf { it.isFinite() && it >= POLLEN_HIGH_THRESHOLD }
    return if (pollen != null) {
        "$base Polen yüksek; alerjiniz varsa maskeyi unutmayın."
    } else {
        base
    }
}

/** En yüksek değerli etkin polen türü (tür adı + değer); anlamlı değer yoksa null. */
fun dominantPollen(air: AirQuality): Pair<String, Double>? =
    air.pollenValues
        // Kart ile detay sayfası aynı eşiği kullanır: 0,1'in altı "ölçüm düşük" sayılır.
        .filter { it.second.isFinite() && it.second >= POLLEN_LOW_THRESHOLD }
        .maxByOrNull { it.second }

/** Kompakt kartın sağ bloğu: "Huş 2,5 tane/m³" · "Ölçüm düşük" · "Polen verisi yok". */
fun pollenCardValue(air: AirQuality): String {
    if (!air.hasPollenData) return "Polen verisi yok"
    val dominant = dominantPollen(air) ?: return "Ölçüm düşük"
    return "${dominant.first} ${Units.formatPollen(dominant.second)}"
}

/** Sheet'teki polen veri durumu: hiç veri yok / tümü 0,1 altı / anlamlı değerler var. */
fun pollenSheetState(air: AirQuality): PollenSheetState {
    val values = air.pollenValues
    if (values.isEmpty()) return PollenSheetState.NO_DATA
    val meaningful = values.any { it.second.isFinite() && it.second >= POLLEN_LOW_THRESHOLD }
    return if (meaningful) PollenSheetState.VALUES else PollenSheetState.LOW
}

/** Sheet polen satırları (yalnız anlamlı veri varken): sabit tür sırası, baskın tür işaretli. */
fun pollenSheetRows(air: AirQuality): List<PollenRow> {
    if (pollenSheetState(air) != PollenSheetState.VALUES) return emptyList()
    val entries = air.pollenValues.filter { it.second.isFinite() }
    val maxValue = entries.maxOfOrNull { it.second } ?: 0.0
    return entries.map { (name, value) ->
        PollenRow(name = name, value = value, isDominant = value == maxValue)
    }
}

/** Satır değeri: 0,1 altı "0 tane/m³" diye yanlış sıfırlanmaz; "<0,1 tane/m³" yazılır. */
fun formatPollenRow(value: Double): String =
    if (!value.isFinite()) "—"
    else if (value < POLLEN_LOW_THRESHOLD) "<0,1 tane/m³"
    else Units.formatPollen(value)

/** Sheet'teki polen satırının TalkBack metni: "Çimen: 12 tane/m³". */
fun pollenRowDescription(row: PollenRow): String {
    val spoken = if (row.value < POLLEN_LOW_THRESHOLD) "0,1'den az tane/m³" else Units.formatPollen(row.value)
    return "${row.name}: $spoken" + if (row.isDominant) ", en yüksek" else ""
}

/** Kartın alt satırı: "Hava kalitesi verisi · 12:00 itibarıyla". */
fun aqiCardMetaLine(air: AirQuality): String {
    val clock = TimeFormat.formatClock(air.time).takeIf { it != "—" }
    return if (clock != null) "Hava kalitesi verisi · $clock itibarıyla" else "Hava kalitesi verisi"
}

/** Sheet alt başlığı: "Avrupa Hava Kalitesi İndeksi · 12:00 itibarıyla". */
fun aqiSheetSubtitle(air: AirQuality): String {
    val clock = TimeFormat.formatClock(air.time).takeIf { it != "—" }
    return if (clock != null) "Avrupa Hava Kalitesi İndeksi · $clock itibarıyla" else "Avrupa Hava Kalitesi İndeksi"
}

/** Kompakt kartın tek düğüm TalkBack açıklaması. */
fun aqiCardDescription(air: AirQuality): String {
    val aqi = air.europeanAqi
    val aqiText = aqi?.toString() ?: "—"
    val category = Units.aqiCategory(aqi)
    val pollen = pollenCardValue(air)
    val clock = TimeFormat.formatClock(air.time).takeIf { it != "—" }
    return buildString {
        append("Hava kalitesi: Avrupa AQI $aqiText, $category. ")
        append("Polen: $pollen. ")
        if (clock != null) append("Veri zamanı $clock. ")
        append("Detay için dokunun.")
    }
}

/** Veri yokken kompakt satır metni; "alınamadı" ile "veri yok" ayrı kalır. */
fun aqiEmptyText(airQualityFailed: Boolean): String =
    if (airQualityFailed) "Hava kalitesi · alınamadı" else "Hava kalitesi · veri yok"

/** Kirletici satırları (etiket, biçimlenmiş değer): PM2.5, PM10, O₃, NO₂. */
fun pollutantRows(air: AirQuality): List<Pair<String, String>> = listOf(
    "PM2.5" to Units.formatConcentration(air.pm25),
    "PM10" to Units.formatConcentration(air.pm10),
    "O₃" to Units.formatConcentration(air.ozone),
    "NO₂" to Units.formatConcentration(air.nitrogenDioxide)
)

/** Kirletici satırının TalkBack metni: "PM2.5: 20,6 mikrogram metreküp" / "PM2.5: veri yok". */
fun pollutantDescription(label: String, value: Double?): String =
    if (value == null || !value.isFinite()) "$label: veri yok"
    else "$label: ${Units.formatNumber(value, 1)} mikrogram metreküp"

/**
 * Kompakt AQI/polen kartı (#11): büyük AQI + kategori + kısa bağlam, sağda en yüksek
 * polen (yoksa PM2.5), altta veri zamanı ve chevron. Tüm kart tek düğüm (`Role.Button`)
 * ve `onClickLabel` taşır. Veri yoksa tıklanamayan kompakt satır gösterilir.
 */
@Composable
fun AirQualityCard(
    cached: CachedWeather,
    onClick: (AirQuality) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalRasitPalette.current
    val air = cached.airQuality
    if (air == null) {
        val text = aqiEmptyText(cached.airQualityFailed)
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = palette.muted,
            modifier = modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp)
                .semantics(mergeDescendants = true) { contentDescription = text }
        )
        return
    }
    val shape = RoundedCornerShape(12.dp)
    val aqi = air.europeanAqi
    val aqiColor = aqiColorFor(palette, aqi)
    val side: Pair<String, String>? = when {
        air.hasPollenData -> "Polen" to pollenCardValue(air)
        air.pm25 != null -> "PM2.5" to Units.formatConcentration(air.pm25)
        else -> null
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(palette.surface)
            .border(1.dp, palette.border, shape)
            .clickable(role = Role.Button, onClickLabel = "Hava kalitesi detayını aç") {
                onClick(air)
            }
            .semantics(mergeDescendants = true) { contentDescription = aqiCardDescription(air) }
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.Bottom
            ) {
                Text(
                    text = aqi?.toString() ?: "—",
                    style = MaterialTheme.typography.headlineMedium.tnum(),
                    color = aqiColor,
                    maxLines = 1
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
            if (side != null) {
                Spacer(Modifier.width(10.dp))
                Column(
                    horizontalAlignment = Alignment.End,
                    modifier = Modifier.widthIn(max = 140.dp)
                ) {
                    Text(
                        text = side.first,
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.muted
                    )
                    Text(
                        text = side.second,
                        style = MaterialTheme.typography.bodyMedium.tnum(),
                        color = palette.text,
                        textAlign = TextAlign.End
                    )
                }
            }
            Spacer(Modifier.width(6.dp))
            LineIcon(
                kind = LineIconKind.CHEVRON_RIGHT,
                modifier = Modifier.size(18.dp),
                tint = palette.muted
            )
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = aqiCardMetaLine(air),
            style = MaterialTheme.typography.labelSmall.tnum(),
            color = palette.muted
        )
    }
}

/**
 * AQI ve polen detay sheet'i: başlık, büyük AQI + kategori, kısa sağlık yorumu, kirletici
 * satırları, polen türleri (veri yok / ölçüm düşük / değerler), veri zamanı ve kaynak.
 * `air != null` iken kart tıklamasıyla açılır; veri yoksa kart tıklanamaz.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AirQualitySheet(
    air: AirQuality,
    onDismiss: () -> Unit
) {
    val palette = LocalRasitPalette.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.background,
        contentColor = palette.text,
        tonalElevation = 0.dp,
        dragHandle = { BottomSheetDefaults.DragHandle(color = palette.border) }
    ) {
        AirQualitySheetContent(air = air, onDismiss = onDismiss)
    }
}

/**
 * AQI/polen sheet'inin içeriği (başlık, büyük AQI, yorum, kirleticiler, polen, kaynak,
 * kapat). [AirQualitySheet] bunu `ModalBottomSheet` içinde sunar; golden testleri
 * içeriği doğrudan render edebilir.
 */
@Composable
fun AirQualitySheetContent(
    air: AirQuality,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalRasitPalette.current
    val aqi = air.europeanAqi
    val aqiColor = aqiColorFor(palette, aqi)
    val maxPollen = air.pollenValues.maxOfOrNull { it.second }
    val clock = TimeFormat.formatClock(air.time).takeIf { it != "—" }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 24.dp)
    ) {
        Text(
            text = "Hava kalitesi ve polen",
            style = MaterialTheme.typography.titleLarge,
            color = palette.text,
            modifier = Modifier.semantics { heading() }
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = aqiSheetSubtitle(air),
            style = MaterialTheme.typography.bodyMedium.tnum(),
            color = palette.muted
        )
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = aqi?.toString() ?: "—",
                style = MaterialTheme.typography.headlineLarge.tnum(),
                color = aqiColor,
                maxLines = 1
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.padding(bottom = 4.dp)) {
                Text(
                    text = "Avrupa AQI",
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.muted
                )
                Text(
                    text = Units.aqiCategory(aqi),
                    style = MaterialTheme.typography.titleMedium,
                    color = aqiColor
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        AqiCommentCard(comment = aqiHealthComment(aqi, maxPollen))
        Spacer(Modifier.height(18.dp))
        Text(
            text = "Kirleticiler",
            style = MaterialTheme.typography.titleMedium,
            color = palette.text,
            modifier = Modifier.semantics { heading() }
        )
        Spacer(Modifier.height(4.dp))
        pollutantRows(air).forEach { (label, formatted) ->
            val raw = when (label) {
                "PM2.5" -> air.pm25
                "PM10" -> air.pm10
                "O₃" -> air.ozone
                else -> air.nitrogenDioxide
            }
            PollutantRow(label = label, formatted = formatted, spoken = pollutantDescription(label, raw))
        }
        Spacer(Modifier.height(18.dp))
        Text(
            text = "Polen",
            style = MaterialTheme.typography.titleMedium,
            color = palette.text,
            modifier = Modifier.semantics { heading() }
        )
        Spacer(Modifier.height(4.dp))
        when (pollenSheetState(air)) {
            PollenSheetState.NO_DATA -> Text(
                text = "Polen verisi yok",
                style = MaterialTheme.typography.bodyMedium,
                color = palette.muted
            )
            PollenSheetState.LOW -> Text(
                text = "Polen ölçümü düşük — mevsim dışı olabilir.",
                style = MaterialTheme.typography.bodyMedium,
                color = palette.muted
            )
            PollenSheetState.VALUES -> {
                Text(
                    text = "tane/m³",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.muted
                )
                Spacer(Modifier.height(2.dp))
                pollenSheetRows(air).forEach { row -> PollenRowView(row) }
            }
        }
        Spacer(Modifier.height(18.dp))
        Hairline()
        Spacer(Modifier.height(10.dp))
        Text(
            text = "Kaynak: Open-Meteo · CAMS (Avrupa AQI)",
            style = MaterialTheme.typography.labelSmall,
            color = palette.muted
        )
        if (clock != null) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = "Veri zamanı: $clock",
                style = MaterialTheme.typography.labelSmall.tnum(),
                color = palette.muted
            )
        }
        Spacer(Modifier.height(12.dp))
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
private fun AqiCommentCard(comment: String) {
    val palette = LocalRasitPalette.current
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .border(1.dp, palette.border, shape)
            .background(palette.surface)
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .semantics(mergeDescendants = true) { contentDescription = "Yorum: $comment" }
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
private fun PollutantRow(label: String, formatted: String, spoken: String) {
    val palette = LocalRasitPalette.current
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 40.dp)
            .padding(vertical = 6.dp)
            .semantics(mergeDescendants = true) { contentDescription = spoken },
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = palette.text
        )
        Text(
            text = formatted,
            style = MaterialTheme.typography.titleMedium.tnum(),
            color = palette.text
        )
    }
}

@Composable
private fun PollenRowView(row: PollenRow) {
    val palette = LocalRasitPalette.current
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 40.dp)
            .padding(vertical = 6.dp)
            .semantics(mergeDescendants = true) { contentDescription = pollenRowDescription(row) },
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = row.name,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = if (row.isDominant) FontWeight.SemiBold else FontWeight.Normal
                ),
                color = palette.text
            )
            if (row.isDominant) {
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "en yüksek",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.accent
                )
            }
        }
        Text(
            text = formatPollenRow(row.value),
            style = MaterialTheme.typography.bodyMedium.tnum(),
            color = palette.text
        )
    }
}
