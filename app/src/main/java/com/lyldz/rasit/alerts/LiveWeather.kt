package com.lyldz.rasit.alerts

import com.lyldz.rasit.data.model.Forecast
import com.lyldz.rasit.data.model.Settings
import com.lyldz.rasit.data.model.TempUnit
import com.lyldz.rasit.data.weather.ForecastSelector
import com.lyldz.rasit.util.TimeFormat
import com.lyldz.rasit.util.Units
import com.lyldz.rasit.util.WeatherCodes
import com.lyldz.rasit.util.WeatherInsights
import java.time.Duration
import java.time.LocalDateTime
import kotlin.math.roundToInt

/** Canlı bildirim ilerleyiş çubuğunun hangi veriye göre dolduğunu belirtir. */
enum class LiveWeatherProgressMode {
    /** Yaklaşan yağışa kalan süre (6 saatlik pencere içinde yağışa yaklaşma). */
    RAIN_COUNTDOWN,

    /** Yağış yokken gün içi min–max sıcaklık aralığındaki güncel konum. */
    TEMPERATURE_RANGE
}

/** Yaklaşan yağışın başlangıcı ve geri sayım bilgisi (saf veri). */
data class UpcomingRainInfo(
    val startTime: String,
    val clock: String,
    val minutesUntil: Long?,
    val probability: Int?,
    val fromMinutely15: Boolean
)

/** Canlı hava durumu bildirimi (Android 16+ Canlı Güncellemeler / HyperOS 3 HyperIsland) içeriği. */
data class LiveWeatherContent(
    val title: String,
    val text: String,
    val shortCriticalText: String,
    val progress: Int,
    val progressMax: Int,
    val rainClock: String?,
    val rainProbability: Int?,
    val progressMode: LiveWeatherProgressMode = LiveWeatherProgressMode.TEMPERATURE_RANGE,
    val rainEtaMinutes: Long? = null
)

object LiveWeatherFormat {
    const val RAIN_LOOKAHEAD_HOURS = 6
    const val RAIN_LOOKAHEAD_MINUTES = RAIN_LOOKAHEAD_HOURS * 60L
    const val PROGRESS_MAX = 100
    const val MAX_SHORT_TEXT_LENGTH = 7

    /** Yağış bir saatten yakınsa kısa çip sıcaklık yerine geri sayımı gösterir. */
    const val SHORT_COUNTDOWN_MAX_MINUTES = 60L

    private const val MINUTES_PER_HOUR = 60L
    private const val MINUTES_PER_DAY = 24L * 60L

    /**
     * Durum çubuğu çipi / HyperIsland hapı için çok kısa metin (≤ 7 karakter).
     * Uzun/Unicode değerler kod noktası sınırında güvenle kesilir.
     */
    fun shortText(temperatureC: Double, tempUnit: TempUnit): String =
        truncateShortText(Units.formatTemp(temperatureC, tempUnit))

    /**
     * [raw] metnini en fazla [maxLength] UTF-16 karakterine sığdırır; surrogate
     * çiftini bölmez ve boşsa "—" döner.
     */
    fun truncateShortText(raw: String, maxLength: Int = MAX_SHORT_TEXT_LENGTH): String {
        if (maxLength <= 0) return ""
        val text = raw.trim().ifEmpty { "—" }
        if (text.length <= maxLength) return text
        // UTF-16 uzunluğu da sınırı aşmasın ve surrogate çifti ortadan bölünmesin.
        var end = 0
        while (end < text.length) {
            val codePoint = text.codePointAt(end)
            val charCount = Character.charCount(codePoint)
            if (end + charCount > maxLength) break
            end += charCount
        }
        if (end == 0) return "—"
        return text.substring(0, end)
    }

    /** Kısa çip için geri sayım: "Şimdi", "20 dk", "1 sa", "1 gün" (≤ 7 karakter). */
    fun countdownShortText(minutesUntil: Long): String {
        if (minutesUntil <= 0L) return "Şimdi"
        val text = when {
            minutesUntil < MINUTES_PER_HOUR -> "$minutesUntil dk"
            minutesUntil < MINUTES_PER_DAY -> "${minutesUntil / MINUTES_PER_HOUR} sa"
            else -> "${minutesUntil / MINUTES_PER_DAY} gün"
        }
        return truncateShortText(text)
    }

    /** İçerik metni için okunaklı geri sayım: "20 dk", "1 sa", "2 sa 30 dk". */
    fun formatCountdownLong(minutesUntil: Long): String {
        if (minutesUntil <= 0L) return "0 dk"
        val hours = minutesUntil / MINUTES_PER_HOUR
        val minutes = minutesUntil % MINUTES_PER_HOUR
        return when {
            hours == 0L -> "$minutes dk"
            minutes == 0L -> "$hours sa"
            else -> "$hours sa $minutes dk"
        }
    }

    fun clampProgress(value: Int): Int = value.coerceIn(0, PROGRESS_MAX)

    /**
     * Güncel sıcaklığın gün içi min–max aralığındaki konumu. Eksik, sonlu olmayan
     * veya sıfır/negatif aralıkta [fallback] (varsayılan 50) döner.
     */
    fun progressForTemperatureRange(
        currentC: Double?,
        minC: Double?,
        maxC: Double?,
        fallback: Int = 50
    ): Int {
        val safeFallback = clampProgress(fallback)
        if (currentC == null || minC == null || maxC == null) return safeFallback
        if (!currentC.isFinite() || !minC.isFinite() || !maxC.isFinite()) return safeFallback
        if (maxC <= minC) return safeFallback
        val span = maxC - minC
        if (!span.isFinite() || span <= 0.0) return safeFallback
        val fraction = (currentC - minC) / span
        if (fraction.isNaN()) return safeFallback
        val clamped = fraction.coerceIn(0.0, 1.0)
        val scaled = clamped * PROGRESS_MAX.toDouble()
        if (!scaled.isFinite()) return safeFallback
        return clampProgress(scaled.roundToInt())
    }

    /**
     * Yağışa kalan süre [minutesUntil] için 0..100 ilerleyiş: 6 saatlik pencerenin
     * başında 0, yağış başladığında 100. Geçersiz/negatif sürede `null` döner.
     */
    fun progressForRainCountdown(minutesUntil: Long?): Int? {
        val minutes = minutesUntil ?: return null
        if (minutes < 0L) return null
        val clampedMinutes = minutes.coerceIn(0L, RAIN_LOOKAHEAD_MINUTES)
        val elapsedMinutes = RAIN_LOOKAHEAD_MINUTES - clampedMinutes
        val fraction = elapsedMinutes.toDouble() / RAIN_LOOKAHEAD_MINUTES.toDouble()
        if (!fraction.isFinite()) return null
        return clampProgress((fraction * PROGRESS_MAX.toDouble()).roundToInt())
    }

    /**
     * Önümüzdeki 6 saat içindeki ilk yaklaşan yağışı bulur. Önce geçerli
     * `minutely_15` nowcast noktalarına, yoksa mevcut saatlik seçime bakılır.
     * Saf ve deterministiktir; saat farkı `forecast.current.time` referansına göredir.
     */
    fun findUpcomingRain(forecast: Forecast, settings: Settings): UpcomingRainInfo? {
        val anchor = WeatherInsights.parseIsoDateTime(forecast.current.time)
        return minutelyRain(forecast, settings, anchor)
            ?: hourlyRain(forecast, settings, anchor)
    }

    private data class MinutelyRainCandidate(
        val time: LocalDateTime,
        val rawTime: String,
        val mm: Double?,
        val probability: Int?,
        val code: Int?
    )

    private fun minutelyRain(
        forecast: Forecast,
        settings: Settings,
        anchor: LocalDateTime?
    ): UpcomingRainInfo? {
        val minutely = forecast.minutely15 ?: return null
        if (minutely.isEmpty() || anchor == null) return null
        val windowEnd = anchor.plusHours(RAIN_LOOKAHEAD_HOURS.toLong())
        val threshold = settings.rainThresholdPercent
        val candidates = minutely.mapNotNull { point ->
            val clean = point.sanitized() ?: return@mapNotNull null
            val time = WeatherInsights.parseIsoDateTime(clean.time) ?: return@mapNotNull null
            if (time.isBefore(anchor) || !time.isBefore(windowEnd)) return@mapNotNull null
            val mm = clean.precipitationMm?.takeIf { it.isFinite() && it >= 0.0 }
            val probability = clean.precipitationProbability?.takeIf { it in 0..100 }
            val code = clean.weatherCode?.takeIf { it in 0..99 }
            if (mm == null && probability == null && code == null) return@mapNotNull null
            MinutelyRainCandidate(
                time = time,
                rawTime = clean.time,
                mm = mm,
                probability = probability,
                code = code
            )
        }
        val rainPoints = candidates.filter { qualifiesMinutely(it, threshold) }
        val first = rainPoints.minByOrNull { it.time } ?: return null
        val minutesUntil = runCatching {
            Duration.between(anchor, first.time).toMinutes().coerceAtLeast(0L)
        }.getOrNull()
        return UpcomingRainInfo(
            startTime = first.rawTime,
            clock = TimeFormat.formatClock(first.rawTime),
            minutesUntil = minutesUntil,
            probability = rainPoints.mapNotNull { it.probability }.maxOrNull(),
            fromMinutely15 = true
        )
    }

    private fun qualifiesMinutely(candidate: MinutelyRainCandidate, threshold: Int): Boolean {
        val hasEvidence = (candidate.mm != null && candidate.mm > 0.0) ||
            RainSignal.isRainWeatherCode(candidate.code)
        return if (candidate.probability != null) {
            candidate.probability >= threshold && hasEvidence
        } else {
            hasEvidence
        }
    }

    private fun hourlyRain(
        forecast: Forecast,
        settings: Settings,
        anchor: LocalDateTime?
    ): UpcomingRainInfo? {
        val upcoming = ForecastSelector.next24Hours(forecast).take(RAIN_LOOKAHEAD_HOURS)
        val rainHour = upcoming
            .filter { RainSignal.qualifies(it, settings.rainThresholdPercent) }
            .maxByOrNull { RainSignal.effectiveProbability(it) }
            ?: return null
        val start = WeatherInsights.parseIsoDateTime(rainHour.time)
        val minutesUntil = if (anchor != null && start != null) {
            runCatching {
                Duration.between(anchor, start).toMinutes().coerceAtLeast(0L)
            }.getOrNull()
        } else {
            null
        }
        return UpcomingRainInfo(
            startTime = rainHour.time,
            clock = TimeFormat.formatClock(rainHour.time),
            minutesUntil = minutesUntil,
            probability = RainSignal.effectiveProbability(rainHour),
            fromMinutely15 = false
        )
    }

    fun build(forecast: Forecast, cityName: String, settings: Settings): LiveWeatherContent {
        val current = forecast.current
        val upcomingRain = findUpcomingRain(forecast, settings)
        val rainClock = upcomingRain?.clock
        val rainProbability = upcomingRain?.probability

        val condition = WeatherCodes.describe(current.weatherCode)
        val title = if (rainClock != null) {
            "$cityName · $condition · Yağış $rainClock"
        } else {
            "$cityName · $condition · Yağış yok"
        }

        val today = ForecastSelector.today(forecast)
        val text = buildString {
            append("Hissedilen ").append(Units.formatTemp(current.apparentTemperatureC, settings.tempUnit))
            if (today?.tempMaxC != null && today.tempMinC != null) {
                append(" · En yüksek ").append(Units.formatTemp(today.tempMaxC, settings.tempUnit))
                append(" / En düşük ").append(Units.formatTemp(today.tempMinC, settings.tempUnit))
            }
            if (rainClock != null) {
                if (rainProbability != null) {
                    append(" · Yağış ").append(rainClock).append(" · %").append(rainProbability)
                } else {
                    append(" · Yağış ").append(rainClock)
                }
                upcomingRain.minutesUntil?.let { minutes ->
                    append(" · Yağışa ").append(formatCountdownLong(minutes))
                }
            }
        }

        // Kısa çip her durumda ≤ 7 karakterdir; yağış çok yakınsa geri sayım önceliklidir.
        val rainEta = upcomingRain?.minutesUntil
        val shortCritical = if (rainEta != null && rainEta <= SHORT_COUNTDOWN_MAX_MINUTES) {
            countdownShortText(rainEta)
        } else {
            shortText(current.temperatureC, settings.tempUnit)
        }.let { truncateShortText(it) }

        val rainProgress = if (upcomingRain != null && rainEta != null) {
            progressForRainCountdown(rainEta)
        } else {
            null
        }
        val progressMode: LiveWeatherProgressMode
        val progress: Int
        if (rainProgress != null) {
            progressMode = LiveWeatherProgressMode.RAIN_COUNTDOWN
            progress = clampProgress(rainProgress)
        } else {
            progressMode = LiveWeatherProgressMode.TEMPERATURE_RANGE
            val currentTemp = current.temperatureC.takeIf { it.isFinite() }
            val minTemp = today?.tempMinC?.takeIf { it.isFinite() } ?: currentTemp
            val maxTemp = today?.tempMaxC?.takeIf { it.isFinite() } ?: currentTemp
            progress = progressForTemperatureRange(currentTemp, minTemp, maxTemp)
        }

        return LiveWeatherContent(
            title = title,
            text = text,
            shortCriticalText = shortCritical,
            progress = progress,
            progressMax = PROGRESS_MAX,
            rainClock = rainClock,
            rainProbability = rainProbability,
            progressMode = progressMode,
            rainEtaMinutes = rainEta
        )
    }
}
