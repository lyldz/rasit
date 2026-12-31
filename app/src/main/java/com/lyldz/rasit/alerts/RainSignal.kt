package com.lyldz.rasit.alerts

import com.lyldz.rasit.data.cache.CacheFreshness
import com.lyldz.rasit.data.model.Forecast
import com.lyldz.rasit.data.model.HourlyPoint
import com.lyldz.rasit.data.model.Minutely15Point
import com.lyldz.rasit.data.model.Settings
import com.lyldz.rasit.data.weather.ForecastSelector
import com.lyldz.rasit.util.WeatherCodes
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** 2 saatlik yağış penceresinin birincil veri çözünürlüğü. */
enum class RainSignalSource(val resolutionMinutes: Int) {
    MINUTELY_15(15),
    HOURLY(60)
}

/** Olasılık yüzdesinin geldiği kaynak. */
enum class RainProbabilitySource {
    MINUTELY_15,
    HOURLY
}

/**
 * Tek bir şehir için önümüzdeki 2 saatlik yağış penceresinin ortak sinyali.
 *
 * - [minutely15] verisi varsa 15 dakikalık noktalar, yoksa saatlik tahmin fallback'i kullanılır.
 * - [probabilityPercent] yalnızca geçerli (`0..100`) `precipitation_probability` değerlerinden
 *   gelir; mm miktarından asla yüzde türetilmez.
 * - 15 dakikalık miktar varken 15 dakikalık yüzde yoksa, pencereyle anlamlı örtüşen saatlik
 *   olasılık kullanılabilir; bu durum [probabilitySource] ve [usesHourlyFallback] ile açıktır.
 */
data class RainSignal(
    val cityName: String,
    val source: RainSignalSource,
    val resolutionMinutes: Int,
    val fetchedAt: Long,
    val ageMs: Long,
    val isStale: Boolean,
    val windowStartTime: String,
    val windowEndTime: String,
    val probabilityPercent: Int?,
    val probabilitySource: RainProbabilitySource?,
    val totalPrecipitationMm: Double?,
    val startTime: String?,
    val startEpochSec: Long?,
    val weatherCode: Int?,
    val rainType: String,
    val thresholdPercent: Int,
    val meetsThreshold: Boolean?,
    val isRainExpected: Boolean,
    /** Penceredeki en yoğun noktanın zamanı (en yüksek mm; yoksa en şiddetli yağış kodu). */
    val peakTime: String? = null,
    /** En yoğun noktadaki yağış miktarı; 0 veya eksikse `null`. */
    val peakPrecipitationMm: Double? = null,
    /** En yoğun noktanın hava kodu (varsa). */
    val peakWeatherCode: Int? = null
) {
    /** Olasılık veya miktar saatlik tahminden mi geliyor? */
    val usesHourlyFallback: Boolean
        get() = source == RainSignalSource.HOURLY ||
            probabilitySource == RainProbabilitySource.HOURLY

    private data class WindowPoint(
        val time: LocalDateTime,
        val timeRaw: String,
        val mm: Double?,
        val probability: Int?,
        val code: Int?
    )

    companion object {
        const val WINDOW_MINUTES: Long = 120L
        const val HOURLY_WINDOW_POINTS: Int = 2
        const val MIN_HOURLY_OVERLAP_MINUTES: Long = 30L

        private val MINUTE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")
        private val HEAVY_PRECIPITATION_CODES = setOf(
            63, 65, 66, 67, 75, 80, 81, 82, 86, 95, 96, 99
        )

        /**
         * Önümüzdeki 2 saatlik pencere `[currentTime, currentTime + 2 saat)` aralığıdır:
         * başlangıç anı dahil, tam bitiş anı hariç. Veri yoksa `null` döner.
         */
        fun compute(
            forecast: Forecast,
            settings: Settings,
            now: Long,
            cityName: String
        ): RainSignal? {
            val anchor = parseTime(forecast.current.time) ?: return null
            val windowEnd = anchor.plusMinutes(WINDOW_MINUTES)
            val ageMs = CacheFreshness.ageMs(forecast.fetchedAt, now)
            val stale = CacheFreshness.isStale(forecast.fetchedAt, now)
            val threshold = settings.rainThresholdPercent

            val minutelyPoints = forecast.minutely15
                ?.mapNotNull(::sanitizeMinutely)
                ?.filter { !it.time.isBefore(anchor) && it.time.isBefore(windowEnd) }
                .orEmpty()
            if (minutelyPoints.isNotEmpty()) {
                val minutelyProbability = minutelyPoints.mapNotNull { it.probability }.maxOrNull()
                val probability: Int?
                val probabilitySource: RainProbabilitySource?
                if (minutelyProbability != null) {
                    probability = minutelyProbability
                    probabilitySource = RainProbabilitySource.MINUTELY_15
                } else {
                    probability = hourlyOverlapProbability(forecast, anchor, windowEnd)
                    probabilitySource = probability?.let { RainProbabilitySource.HOURLY }
                }
                return buildSignal(
                    cityName = cityName,
                    source = RainSignalSource.MINUTELY_15,
                    points = minutelyPoints,
                    probability = probability,
                    probabilitySource = probabilitySource,
                    anchor = anchor,
                    windowEnd = windowEnd,
                    fetchedAt = forecast.fetchedAt,
                    ageMs = ageMs,
                    stale = stale,
                    threshold = threshold,
                    offsetSeconds = forecast.utcOffsetSeconds
                )
            }

            val hourlyPoints = ForecastSelector.next24Hours(forecast)
                .take(HOURLY_WINDOW_POINTS)
                .mapNotNull(::sanitizeHourly)
            if (hourlyPoints.isEmpty()) return null
            val hourlyProbability = hourlyPoints.mapNotNull { it.probability }.maxOrNull()
            return buildSignal(
                cityName = cityName,
                source = RainSignalSource.HOURLY,
                points = hourlyPoints,
                probability = hourlyProbability,
                probabilitySource = hourlyProbability?.let { RainProbabilitySource.HOURLY },
                anchor = anchor,
                windowEnd = windowEnd,
                fetchedAt = forecast.fetchedAt,
                ageMs = ageMs,
                stale = stale,
                threshold = threshold,
                offsetSeconds = forecast.utcOffsetSeconds
            )
        }

        private fun buildSignal(
            cityName: String,
            source: RainSignalSource,
            points: List<WindowPoint>,
            probability: Int?,
            probabilitySource: RainProbabilitySource?,
            anchor: LocalDateTime,
            windowEnd: LocalDateTime,
            fetchedAt: Long,
            ageMs: Long,
            stale: Boolean,
            threshold: Int,
            offsetSeconds: Int
        ): RainSignal {
            val mmValues = points.mapNotNull { it.mm }
            val totalMm = if (mmValues.isEmpty()) null else mmValues.sum().takeIf { it.isFinite() }
            val rainPoints = points.filter { point ->
                (point.mm != null && point.mm > 0.0) || isRainWeatherCode(point.code)
            }
            val startPoint = rainPoints.firstOrNull()
            val code = startPoint?.code
                ?: points.firstOrNull { isRainWeatherCode(it.code) }?.code
                ?: points.firstNotNullOfOrNull { it.code }
            // "En kötü" nokta: en yüksek ölçülebilir mm; hiç mm yoksa en şiddetli yağış kodu.
            val peakPoint = points
                .filter { (it.mm ?: 0.0) > 0.0 }
                .maxByOrNull { it.mm ?: 0.0 }
                ?: points
                    .filter { isRainWeatherCode(it.code) }
                    .maxByOrNull { rainSeverityRank(it.code) }
            val hasRainEvidence = (totalMm != null && totalMm > 0.0) ||
                points.any { isRainWeatherCode(it.code) }
            val meetsThreshold = probability?.let { it >= threshold }
            val rainExpected = when {
                probability != null -> meetsThreshold == true && hasRainEvidence
                else -> hasRainEvidence
            }
            return RainSignal(
                cityName = cityName,
                source = source,
                resolutionMinutes = source.resolutionMinutes,
                fetchedAt = fetchedAt,
                ageMs = ageMs,
                isStale = stale,
                windowStartTime = formatTime(anchor),
                windowEndTime = formatTime(windowEnd),
                probabilityPercent = probability,
                probabilitySource = probabilitySource,
                totalPrecipitationMm = totalMm,
                startTime = startPoint?.timeRaw,
                startEpochSec = startPoint?.let { epochSec(it.time, offsetSeconds) },
                weatherCode = code,
                rainType = rainType(code),
                thresholdPercent = threshold,
                meetsThreshold = meetsThreshold,
                isRainExpected = rainExpected,
                peakTime = peakPoint?.timeRaw,
                peakPrecipitationMm = peakPoint?.mm?.takeIf { it.isFinite() && it > 0.0 },
                peakWeatherCode = peakPoint?.code
            )
        }

        private fun sanitizeMinutely(point: Minutely15Point): WindowPoint? {
            val time = parseTime(point.time) ?: return null
            val mm = point.precipitationMm?.takeIf { it.isFinite() && it >= 0.0 }
            val probability = point.precipitationProbability?.takeIf { it in 0..100 }
            val code = point.weatherCode?.takeIf { it in 0..99 }
            if (mm == null && probability == null && code == null) return null
            return WindowPoint(time, formatTime(time), mm, probability, code)
        }

        private fun sanitizeHourly(point: HourlyPoint): WindowPoint? {
            val time = parseTime(point.time) ?: return null
            val mm = point.precipitationMm?.takeIf { it.isFinite() && it >= 0.0 }
            val probability = point.precipitationProbability?.takeIf { it in 0..100 }
            val code = point.weatherCode?.takeIf { it in 0..99 }
            if (mm == null && probability == null && code == null) return null
            return WindowPoint(time, formatTime(time), mm, probability, code)
        }

        /**
         * 15 dakikalık miktar varken yüzde yoksa, 2 saatlik pencereyle en az 30 dakika
         * örtüşen saatlik noktaların en yüksek geçerli olasılığını döner.
         */
        private fun hourlyOverlapProbability(
            forecast: Forecast,
            windowStart: LocalDateTime,
            windowEnd: LocalDateTime
        ): Int? {
            var best: Int? = null
            for (hour in forecast.hourly) {
                val probability = hour.precipitationProbability?.takeIf { it in 0..100 } ?: continue
                val hourStart = parseTime(hour.time) ?: continue
                val hourEnd = hourStart.plusHours(1)
                val overlapStart = if (hourStart.isAfter(windowStart)) hourStart else windowStart
                val overlapEnd = if (hourEnd.isBefore(windowEnd)) hourEnd else windowEnd
                if (!overlapEnd.isAfter(overlapStart)) continue
                val overlapMinutes = Duration.between(overlapStart, overlapEnd).toMinutes()
                if (overlapMinutes < MIN_HOURLY_OVERLAP_MINUTES) continue
                best = if (best == null || probability > best) probability else best
            }
            return best
        }

        private fun rainType(code: Int?): String = when {
            code == null -> "yağış"
            WeatherCodes.isThunderstorm(code) -> "gök gürültülü sağanak"
            code in 71..77 || code == 85 || code == 86 || WeatherCodes.isHeavySnow(code) -> "kar"
            code == 56 || code == 57 || code == 66 || code == 67 ||
                WeatherCodes.isFreezingRain(code) -> "donan yağmur"
            code == 80 || code == 81 || code == 82 -> "sağanak"
            code in 51..55 -> "çisenti"
            isRainWeatherCode(code) -> "yağmur"
            else -> "yağış"
        }

        /** Bir hava kodunun insan okunur yağış türü ("yağmur", "kar", "sağanak"...). */
        fun rainTypeFor(code: Int?): String = rainType(code)

        /** En kötü noktayı seçmek için kod şiddet sıralaması (büyük = daha şiddetli). */
        private fun rainSeverityRank(code: Int?): Int = when {
            code == null -> 0
            WeatherCodes.isThunderstorm(code) -> 6
            WeatherCodes.isFreezingRain(code) -> 5
            WeatherCodes.isHeavySnow(code) -> 4
            WeatherCodes.isHeavyRain(code) || code == 63 -> 4
            code == 80 || code == 81 -> 3
            isRainWeatherCode(code) -> 2
            else -> 0
        }

        private fun parseTime(raw: String?): LocalDateTime? {
            if (raw.isNullOrBlank()) return null
            return runCatching {
                LocalDateTime.parse(raw.trim(), DateTimeFormatter.ISO_LOCAL_DATE_TIME)
            }.getOrNull()
        }

        private fun formatTime(time: LocalDateTime): String = time.format(MINUTE_FORMAT)

        private fun epochSec(time: LocalDateTime, offsetSeconds: Int): Long? = runCatching {
            val offset = ZoneOffset.ofTotalSeconds(offsetSeconds.coerceIn(-18 * 3600, 18 * 3600))
            time.toEpochSecond(offset)
        }.getOrNull()

        fun isRainWeatherCode(code: Int?): Boolean = when (code) {
            null -> false
            in 51..67, in 71..82, in 85..86, in 95..99 -> true
            else -> false
        }

        /**
         * Eski bildirim akışı için saatlik noktadan yedek olasılık tahmini.
         * Yeni 2 saatlik [RainSignal] penceresi bu yöntemi kullanmaz ve mm'den yüzde türetmez.
         */
        fun effectiveProbability(hour: HourlyPoint): Int {
            hour.precipitationProbability?.let { return it.coerceIn(0, 100) }
            val mm = hour.precipitationMm ?: 0.0
            return when {
                mm >= 5.0 -> 95
                mm >= 2.0 -> 80
                mm >= 0.5 -> 65
                mm > 0.0 -> 50
                hour.weatherCode in HEAVY_PRECIPITATION_CODES -> 90
                isRainWeatherCode(hour.weatherCode) -> 50
                else -> 0
            }
        }

        /**
         * Açık olasılık varsa eski davranış korunur (eşik + ölçülebilir yağış).
         * Olasılık yoksa eşik, yağış miktarı veya yağış hava kodu üzerinden değerlendirilir.
         * Bu yöntem yalnızca mevcut saatlik bildirim akışı içindir.
         */
        fun qualifies(hour: HourlyPoint, thresholdPercent: Int): Boolean {
            val probability = hour.precipitationProbability
            val mm = hour.precipitationMm ?: 0.0
            return if (probability != null) {
                probability >= thresholdPercent && mm > 0.0
            } else {
                effectiveProbability(hour) >= thresholdPercent &&
                    (mm > 0.0 || isRainWeatherCode(hour.weatherCode))
            }
        }
    }
}
