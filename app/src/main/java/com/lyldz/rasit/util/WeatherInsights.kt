package com.lyldz.rasit.util

import com.lyldz.rasit.data.model.DailyPoint
import com.lyldz.rasit.data.model.HourlyPoint
import com.lyldz.rasit.data.model.TempUnit
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.math.ln

/** 3 saatlik basınç eğiliminin yönü ve kısa Türkçe etiketi. */
enum class PressureDirection(val arrow: String, val label: String) {
    RISING("↑", "Yükseliyor"),
    STEADY("→", "Sabit"),
    FALLING("↓", "Düşüyor")
}

/** [deltaHpa] = en güncel geçmiş saat − tam 3 saat öncesi (hPa). */
data class PressureTrend(
    val deltaHpa: Double,
    val direction: PressureDirection
)

/**
 * 8 yönlü pusula karşılığı. Open-Meteo `wind_direction_10m` değeri rüzgârın
 * **geldiği** yönü (meteorolojik) verir; ok ve Türkçe pusula kodu bu geliş
 * yönünü birlikte gösterir (0° kuzeyden gelen rüzgâr → "↑ K").
 */
data class WindCompass(
    val arrow: String,
    val code: String,
    val name: String
) {
    val label: String
        get() = "$arrow $code"
}

/** Yerel gün içindeki tek saatlik nokta; [fraction] 0..1 arasında gün konumudur. */
data class DayTimelinePoint(
    val hour: HourlyPoint,
    val instantMillis: Long,
    val fraction: Float
)

/** Şehrin kendi saat dilimindeki yerel gün (00:00 → ertesi 00:00) dilimi. */
data class LocalDayTimeline(
    val date: String,
    val zoneId: ZoneId,
    /** Yaz saati geçişine göre 23, 24 veya 25 saat. */
    val dayLengthHours: Int,
    val points: List<DayTimelinePoint>
) {
    val hours: List<HourlyPoint>
        get() = points.map { it.hour }

    val hasHourlyData: Boolean
        get() = points.isNotEmpty()
}

/** Saatlik veri yokken günlük özetten üretilen güvenli yedek metinler. */
data class DailyFallbackSummary(
    val tempRange: String,
    val precipitation: String?
)

/**
 * Metrik kartları ve detay sayfası için saf hesaplama/etiket yardımcıları.
 * Android/Compose bağımlılığı yoktur; birim testleriyle doğrulanır.
 */
object WeatherInsights {

    /** Basınç eğilimi için gereken geriye dönük pencere (saat). */
    const val PRESSURE_TREND_HOURS = 3L

    /** En güncel geçmiş saat bu süreden eskiyse eğilim "veri yok" sayılır. */
    const val MAX_TREND_AGE_MINUTES = 90L

    /** Eğilim yönü için eşik (hPa): Δ ≥ +1 yükseliyor, Δ ≤ −1 düşüyor. */
    const val PRESSURE_TREND_THRESHOLD_HPA = 1.0

    /** Ardışık saatlik noktalar arasındaki bu süreden büyük boşluk grafikte kesilir. */
    const val GAP_THRESHOLD_MILLIS = 90L * 60L * 1000L

    private const val MAX_OFFSET_SECONDS = 18 * 3600

    private val WIND_SECTORS = listOf(
        WindCompass("↑", "K", "Kuzey"),
        WindCompass("↗", "KD", "Kuzeydoğu"),
        WindCompass("→", "D", "Doğu"),
        WindCompass("↘", "GD", "Güneydoğu"),
        WindCompass("↓", "G", "Güney"),
        WindCompass("↙", "GB", "Güneybatı"),
        WindCompass("←", "B", "Batı"),
        WindCompass("↖", "KB", "Kuzeybatı")
    )

    private val ISO_LOCAL_DATE_TIME_FORMATTER = DateTimeFormatter.ISO_LOCAL_DATE_TIME

    fun parseIsoDateTime(raw: String?): LocalDateTime? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            LocalDateTime.parse(raw.trim(), ISO_LOCAL_DATE_TIME_FORMATTER)
        }.getOrNull()
    }

    /**
     * Saatlik basınç verisinden son 3 saatlik eğilimi hesaplar.
     *
     * - [nowIso]: şehrin yerel saatiyle "şimdi" (Open-Meteo `current.time`).
     * - En güncel geçmiş saat ile tam 3 saat öncesi **zaman damgasıyla** eşlenir;
     *   eksik arada saat olması veya liste sırası indeksi kaydırmaz.
     * - En güncel geçmiş nokta [MAX_TREND_AGE_MINUTES] dakikadan eskiyse, 3 saat
     *   öncesi yoksa veya iki değerden biri `null`/sonlu değilse `null` döner.
     */
    fun pressureTrend(hourly: List<HourlyPoint>, nowIso: String): PressureTrend? {
        val now = parseIsoDateTime(nowIso) ?: return null
        val candidates = hourly.mapNotNull { hour ->
            val time = parseIsoDateTime(hour.time) ?: return@mapNotNull null
            if (time.isAfter(now)) return@mapNotNull null
            time to hour
        }.sortedBy { it.first }
        val latest = candidates.lastOrNull() ?: return null
        val age = Duration.between(latest.first, now)
        if (age > Duration.ofMinutes(MAX_TREND_AGE_MINUTES)) return null
        val earlierTime = latest.first.minusHours(PRESSURE_TREND_HOURS)
        val earlier = candidates.lastOrNull { it.first == earlierTime } ?: return null
        val latestPressure = latest.second.pressureHpa?.takeIf { it.isFinite() } ?: return null
        val earlierPressure = earlier.second.pressureHpa?.takeIf { it.isFinite() } ?: return null
        val delta = latestPressure - earlierPressure
        if (!delta.isFinite()) return null
        val direction = when {
            delta >= PRESSURE_TREND_THRESHOLD_HPA -> PressureDirection.RISING
            delta <= -PRESSURE_TREND_THRESHOLD_HPA -> PressureDirection.FALLING
            else -> PressureDirection.STEADY
        }
        return PressureTrend(deltaHpa = delta, direction = direction)
    }

    /** Deniz seviyesi basınç kısa durum etiketi; geçersiz değerde `null`. */
    fun pressureLevelLabel(hpa: Double?): String? {
        if (hpa == null || !hpa.isFinite()) return null
        return when {
            hpa >= 1015.0 -> "Yüksek"
            hpa <= 1000.0 -> "Düşük"
            else -> "Normal"
        }
    }

    /**
     * Basınç kartı alt satırı. Eğilim yoksa yanlış ok göstermez; seviye biliniyorsa
     * "Yüksek · Eğilim yok", hiçbir veri yoksa "Veri yok" döner.
     */
    fun pressureContextLabel(currentPressureHpa: Double?, trend: PressureTrend?): String {
        val level = pressureLevelLabel(currentPressureHpa)
        val trendText = trend?.let { "${it.direction.label} ${it.direction.arrow}" }
        return when {
            level != null && trendText != null -> "$level · $trendText"
            level != null -> "$level · Eğilim yok"
            trendText != null -> trendText
            else -> "Veri yok"
        }
    }

    /** Rüzgârın geldiği yönü 8 yönlü ok + Türkçe pusula koduna çevirir. */
    fun windCompass(degrees: Int?): WindCompass? {
        if (degrees == null) return null
        val normalized = ((degrees % 360) + 360) % 360
        val index = ((normalized + 22.5) / 45.0).toInt() % WIND_SECTORS.size
        return WIND_SECTORS[index]
    }

    fun windDirectionLabel(degrees: Int?): String = windCompass(degrees)?.label.orEmpty()

    /**
     * Sıcaklık ile çiy noktası farkına dayalı konfor/kırağı etiketi.
     * Eksik veya sonlu olmayan değerde boş metin döner (güvenli fallback).
     */
    fun dewPointComfortLabel(temperatureC: Double?, dewPointC: Double?): String {
        if (temperatureC == null || dewPointC == null) return ""
        if (!temperatureC.isFinite() || !dewPointC.isFinite()) return ""
        if (temperatureC <= 2.0 && dewPointC <= 0.0) return "Kırağı riski"
        val spread = temperatureC - dewPointC
        return when {
            spread >= 15.0 -> "Kuru"
            spread >= 8.0 -> "Rahat"
            else -> "Nemli"
        }
    }

    /**
     * Nem kartı bağlam etiketi. Önce sıcaklık/çiy noktası farkına bakar; bu veriler
     * yoksa bağıl nem yüzdesinden güvenli bir etiket türetir.
     */
    fun humidityContextLabel(
        humidityPercent: Int?,
        temperatureC: Double?,
        dewPointC: Double?
    ): String {
        val comfort = dewPointComfortLabel(temperatureC, dewPointC)
        if (comfort.isNotEmpty()) return comfort
        val humidity = humidityPercent?.takeIf { it in 0..100 } ?: return ""
        return when {
            humidity < 30 -> "Kuru"
            humidity <= 65 -> "Rahat"
            else -> "Nemli"
        }
    }

    /**
     * Saatlik sıcaklık ve bağıl nemden Magnus yaklaşımıyla çiy noktası (°C) türetir.
     * Eksik, aralık dışı veya sonlu olmayan girdide `null` döner.
     */
    fun dewPointFromHumidity(temperatureC: Double?, humidityPercent: Int?): Double? {
        if (temperatureC == null || !temperatureC.isFinite()) return null
        val humidity = humidityPercent?.takeIf { it in 1..100 } ?: return null
        val a = 17.62
        val b = 243.12
        val denomTemp = b + temperatureC
        if (denomTemp <= 0.0) return null
        val gamma = ln(humidity / 100.0) + a * temperatureC / denomTemp
        val denominator = a - gamma
        if (!gamma.isFinite() || !denominator.isFinite() || denominator == 0.0) return null
        val dewPoint = b * gamma / denominator
        return dewPoint.takeIf { it.isFinite() }
    }

    /** Şehir saat dilimini çözer; tanınmazsa UTC ofsetine veya UTC'ye düşer. */
    fun resolveZone(timezone: String?, utcOffsetSeconds: Int): ZoneId {
        val zoneName = timezone?.trim().orEmpty()
        if (zoneName.isNotEmpty()) {
            runCatching { ZoneId.of(zoneName) }.getOrNull()?.let { return it }
        }
        val clamped = utcOffsetSeconds.coerceIn(-MAX_OFFSET_SECONDS, MAX_OFFSET_SECONDS)
        return ZoneOffset.ofTotalSeconds(clamped)
    }

    /**
     * Seçilen günün yerel gece yarısından ertesi gece yarısına kadar olan saatlik
     * noktaları şehrin kendi saat diliminde dilimler.
     *
     * Yaz saati geçişinde gün 23/25 saat olabilir; tekrarlanan yerel saatler
     * (sonbahar geri alma) sırayla önce/sonra ofsetiyle çözülür. Zaman damgası
     * geçersiz veya gün dışındaki noktalar atlanır; eksik saatler doldurulmaz,
     * böylece grafikte boşluk görünür kalır.
     */
    fun localDayTimeline(
        hourly: List<HourlyPoint>,
        date: String,
        timezone: String?,
        utcOffsetSeconds: Int
    ): LocalDayTimeline? {
        val localDate = runCatching { LocalDate.parse(date.trim()) }.getOrNull() ?: return null
        val zone = resolveZone(timezone, utcOffsetSeconds)
        val start = localDate.atStartOfDay(zone).toInstant()
        val end = localDate.plusDays(1).atStartOfDay(zone).toInstant()
        val dayMillis = Duration.between(start, end).toMillis()
        if (dayMillis <= 0L) return null
        val dayLengthHours = Duration.between(start, end).toHours().toInt()
        val startMillis = start.toEpochMilli()

        val sorted = hourly.mapNotNull { hour ->
            val localTime = parseIsoDateTime(hour.time) ?: return@mapNotNull null
            if (localTime.toLocalDate() != localDate) return@mapNotNull null
            localTime to hour
        }.sortedBy { it.first }

        val seen = HashMap<LocalDateTime, Int>()
        val points = ArrayList<DayTimelinePoint>(sorted.size)
        for ((localTime, hour) in sorted) {
            val occurrence = (seen[localTime] ?: 0).also { seen[localTime] = it + 1 }
            val offset = resolveOffset(zone, localTime, occurrence) ?: continue
            val instant = localTime.toInstant(offset)
            if (instant.isBefore(start) || !instant.isBefore(end)) continue
            val instantMillis = instant.toEpochMilli()
            val fraction = ((instantMillis - startMillis).toDouble() / dayMillis.toDouble())
                .toFloat()
                .coerceIn(0f, 1f)
            points.add(
                DayTimelinePoint(
                    hour = hour,
                    instantMillis = instantMillis,
                    fraction = fraction
                )
            )
        }
        points.sortBy { it.instantMillis }
        return LocalDayTimeline(
            date = localDate.toString(),
            zoneId = zone,
            dayLengthHours = dayLengthHours,
            points = points
        )
    }

    private fun resolveOffset(zone: ZoneId, localTime: LocalDateTime, occurrence: Int): ZoneOffset? {
        val validOffsets = zone.rules.getValidOffsets(localTime)
        return when {
            validOffsets.isEmpty() -> null
            occurrence < validOffsets.size -> validOffsets[occurrence]
            else -> validOffsets.last()
        }
    }

    /** Gün doğumu–gün batımı arası süre (dakika); geçersizse `null`. */
    fun dayLengthMinutes(day: DailyPoint?): Int? {
        if (day == null) return null
        val sunrise = parseIsoDateTime(day.sunrise) ?: return null
        val sunset = parseIsoDateTime(day.sunset) ?: return null
        val minutes = Duration.between(sunrise, sunset).toMinutes()
        if (minutes <= 0L || minutes > 24L * 60L) return null
        return minutes.toInt()
    }

    fun dayLengthLabel(day: DailyPoint?): String {
        val minutes = dayLengthMinutes(day) ?: return ""
        return "Gündüz ${Units.formatDayLength(minutes)}"
    }

    /** Saatlik veri yokken günlük min/maks sıcaklık ve varsa yağış özeti. */
    fun dailyFallbackSummary(day: DailyPoint, tempUnit: TempUnit): DailyFallbackSummary {
        val range = "En düşük ${Units.formatTemp(day.tempMinC, tempUnit)} · " +
            "En yüksek ${Units.formatTemp(day.tempMaxC, tempUnit)}"
        val precipitation = day.precipitationSumMm
            ?.takeIf { it.isFinite() && it >= 0.0 }
            ?.let { "Günlük yağış ${Units.formatPrecip(it)}" }
        return DailyFallbackSummary(tempRange = range, precipitation = precipitation)
    }
}
