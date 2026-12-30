package com.lyldz.rasit.util

import com.lyldz.rasit.data.model.DailyPoint
import com.lyldz.rasit.data.model.Forecast
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** Gün ışığı yayının anlık evresi. */
enum class SunPhase {
    BEFORE_SUNRISE,
    DAY,
    AFTER_SUNSET
}

/**
 * Gün Işığı Yayı için saf hesaplama sonucu.
 *
 * [progress] yay üzerindeki 0..1 konumdur: gün doğumunda 0, gün batımında 1.
 * [remainingMinutes] asla negatif değildir; gün batımı sonrası ertesi günün
 * doğumuna kalan süreyi taşır.
 */
data class SunArcState(
    val phase: SunPhase,
    val sunriseClock: String,
    val sunsetClock: String,
    val daylightMinutes: Long,
    val remainingMinutes: Long,
    val progress: Float
) {
    val isDay: Boolean get() = phase == SunPhase.DAY
}

/**
 * `Forecast.utcOffsetSeconds` ve günün `sunrise`/`sunset` saatlerinden (gün batımı
 * sonrası ertesi günün doğumundan) güneş konumunu hesaplayan saf Kotlin yardımcı.
 *
 * Eksik, bozuk veya tutarsız veride çökmez; hesaplanamıyorsa `null` döner ve UI
 * bileşeni tamamen gizlenir.
 */
object SunArcCalculator {
    private const val MIN_OFFSET_SECONDS = -18 * 3600
    private const val MAX_OFFSET_SECONDS = 18 * 3600
    private val CLOCK_FORMAT = DateTimeFormatter.ofPattern("HH:mm")
    private val TIME_FORMAT = DateTimeFormatter.ISO_LOCAL_DATE_TIME

    fun compute(forecast: Forecast, nowEpochMillis: Long): SunArcState? =
        compute(nowEpochMillis, forecast.utcOffsetSeconds, forecast.daily)

    fun compute(nowEpochMillis: Long, utcOffsetSeconds: Int, daily: List<DailyPoint>): SunArcState? {
        if (utcOffsetSeconds !in MIN_OFFSET_SECONDS..MAX_OFFSET_SECONDS) return null
        val offset = runCatching { ZoneOffset.ofTotalSeconds(utcOffsetSeconds) }.getOrNull() ?: return null
        val localNow = runCatching {
            Instant.ofEpochMilli(nowEpochMillis).atOffset(offset).toLocalDateTime()
        }.getOrNull() ?: return null
        return compute(localNow, daily)
    }

    fun compute(localNow: LocalDateTime, daily: List<DailyPoint>): SunArcState? {
        val todayDate = localNow.toLocalDate()
        val today = daily.firstOrNull { it.date == todayDate.toString() } ?: return null
        val sunrise = parseLocalDateTime(today.sunrise) ?: return null
        val sunset = parseLocalDateTime(today.sunset) ?: return null
        if (sunrise.toLocalDate() != todayDate || sunset.toLocalDate() != todayDate) return null
        if (!sunset.isAfter(sunrise)) return null
        val daylight = Duration.between(sunrise, sunset)
        val daylightMinutes = daylight.toMinutes()
        if (daylightMinutes <= 0L) return null
        val sunriseClock = sunrise.format(CLOCK_FORMAT)
        val sunsetClock = sunset.format(CLOCK_FORMAT)

        if (localNow.isBefore(sunrise)) {
            val remaining = Duration.between(localNow, sunrise).toMinutes().coerceAtLeast(0L)
            return SunArcState(
                phase = SunPhase.BEFORE_SUNRISE,
                sunriseClock = sunriseClock,
                sunsetClock = sunsetClock,
                daylightMinutes = daylightMinutes,
                remainingMinutes = remaining,
                progress = 0f
            )
        }
        if (localNow.isBefore(sunset)) {
            val totalMillis = daylight.toMillis().coerceAtLeast(1L)
            val elapsedMillis = Duration.between(sunrise, localNow).toMillis().coerceAtLeast(0L)
            val progress = (elapsedMillis.toDouble() / totalMillis.toDouble())
                .takeIf { it.isFinite() }
                ?.toFloat()
                ?.coerceIn(0f, 1f)
                ?: 0f
            val remaining = Duration.between(localNow, sunset).toMinutes().coerceAtLeast(0L)
            return SunArcState(
                phase = SunPhase.DAY,
                sunriseClock = sunriseClock,
                sunsetClock = sunsetClock,
                daylightMinutes = daylightMinutes,
                remainingMinutes = remaining,
                progress = progress
            )
        }

        // Gün battı: kalan süre ertesi günün doğumuna göredir.
        val nextDate = todayDate.plusDays(1)
        val tomorrow = daily.firstOrNull { it.date == nextDate.toString() } ?: return null
        val nextSunrise = parseLocalDateTime(tomorrow.sunrise) ?: return null
        if (nextSunrise.toLocalDate() != nextDate) return null
        if (!nextSunrise.isAfter(sunset)) return null
        val remaining = Duration.between(localNow, nextSunrise).toMinutes().coerceAtLeast(0L)
        return SunArcState(
            phase = SunPhase.AFTER_SUNSET,
            sunriseClock = sunriseClock,
            sunsetClock = sunsetClock,
            daylightMinutes = daylightMinutes,
            remainingMinutes = remaining,
            progress = 1f
        )
    }

    /** "9 sa 32 dk" / "45 dk" / "2 sa" biçiminde süre; negatif girdi 0 kabul edilir. */
    fun formatDuration(totalMinutes: Long): String {
        val safe = if (totalMinutes < 0L) 0L else totalMinutes
        val hours = safe / 60L
        val minutes = safe % 60L
        return when {
            hours > 0L && minutes > 0L -> "$hours sa $minutes dk"
            hours > 0L -> "$hours sa"
            else -> "$minutes dk"
        }
    }

    private fun parseLocalDateTime(raw: String?): LocalDateTime? {
        val value = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return runCatching { LocalDateTime.parse(value, TIME_FORMAT) }.getOrNull()
    }
}
