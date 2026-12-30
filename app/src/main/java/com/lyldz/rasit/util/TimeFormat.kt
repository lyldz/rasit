package com.lyldz.rasit.util

import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

object TimeFormat {

    private val clock = DateTimeFormatter.ofPattern("HH:mm")
    private val shortMonths = arrayOf(
        "Oca", "Şub", "Mar", "Nis", "May", "Haz",
        "Tem", "Ağu", "Eyl", "Eki", "Kas", "Ara"
    )

    /** "2026-12-29T08:30" → "08:30" */
    fun formatClock(isoDateTime: String?): String {
        if (isoDateTime == null || isoDateTime.length < 16) return "—"
        return isoDateTime.substring(11, 16)
    }

    /** "2026-12-29" → "29 Ara" */
    fun formatShortDate(isoDate: String?): String {
        if (isoDate == null || isoDate.length < 10) return "—"
        val date = runCatching { LocalDate.parse(isoDate) }.getOrNull() ?: return "—"
        val month = shortMonths.getOrNull(date.monthValue - 1) ?: return "—"
        return "${date.dayOfMonth} $month"
    }

    /** Gün listesinde ilk iki satır Bugün / Yarın, sonrası haftanın günü. */
    fun dayLabel(index: Int, isoDate: String?): String {
        if (index == 0) return "Bugün"
        if (index == 1) return "Yarın"
        val date = runCatching { LocalDate.parse(isoDate ?: "") }.getOrNull() ?: return "—"
        return when (date.dayOfWeek.value) {
            1 -> "Pazartesi"
            2 -> "Salı"
            3 -> "Çarşamba"
            4 -> "Perşembe"
            5 -> "Cuma"
            6 -> "Cumartesi"
            else -> "Pazar"
        }
    }

    /** Epoch milisaniyesini kaynak şehrin UTC ofsetine göre "HH:mm" yapar. */
    fun formatLocalClock(epochMillis: Long, utcOffsetSeconds: Int): String {
        val offset = runCatching {
            ZoneOffset.ofTotalSeconds(utcOffsetSeconds.coerceIn(-64800, 64800))
        }.getOrDefault(ZoneOffset.UTC)
        return runCatching {
            Instant.ofEpochMilli(epochMillis).atOffset(offset).format(clock)
        }.getOrDefault("—")
    }

    fun formatRadarClock(epochSeconds: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        runCatching {
            Instant.ofEpochSecond(epochSeconds).atZone(zone).format(clock)
        }.getOrDefault("—")

    fun formatRadarDateTime(epochSeconds: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        runCatching {
            val dt = Instant.ofEpochSecond(epochSeconds).atZone(zone)
            val month = shortMonths.getOrElse(dt.monthValue - 1) { "" }
            "${dt.dayOfMonth} $month ${dt.format(clock)}"
        }.getOrDefault("—")

    /**
     * Radar kare zamanı (epoch saniye) ile cihaz saati (epoch milisaniye) arasındaki
     * farkı okunaklı göreli etikete çevirir:
     *
     * - 1 dakikadan yakın geçmiş/gelecek: `"Şimdi"`
     * - geçmiş: `"-40 dk"`, `"-2 sa"`, `"-2 gün"`
     * - gelecek: `"+5 dk"`, `"+1 sa"`
     * - geçersiz veya taşma sınırındaki epoch değerleri: `"—"`
     *
     * Saf ve deterministiktir; cihaz saatine göre güncellenmesi UI'ın `now` değerine bağlıdır.
     */
    fun formatRadarRelative(frameEpochSeconds: Long, nowEpochMillis: Long): String {
        if (frameEpochSeconds <= 0L || nowEpochMillis <= 0L) return "—"
        val frameInstant = runCatching { Instant.ofEpochSecond(frameEpochSeconds) }.getOrNull()
            ?: return "—"
        val nowInstant = runCatching { Instant.ofEpochMilli(nowEpochMillis) }.getOrNull()
            ?: return "—"
        val duration = runCatching { Duration.between(frameInstant, nowInstant) }.getOrNull()
            ?: return "—"
        val isFuture = duration.isNegative
        val absSeconds = if (isFuture) {
            val negativeSeconds = duration.seconds
            if (negativeSeconds == Long.MIN_VALUE) {
                Long.MAX_VALUE
            } else {
                // Negatif Duration normalize edilirken nanos pozitif kalır; tam saniye
                // kısmı bir eksik temsil edilebilir.
                val whole = -negativeSeconds
                if (duration.nano != 0) whole - 1 else whole
            }
        } else {
            duration.seconds
        }
        if (absSeconds < RELATIVE_NOW_WINDOW_SECONDS) return "Şimdi"
        val prefix = if (isFuture) "+" else "-"
        return when {
            absSeconds < SECONDS_PER_HOUR -> "$prefix${absSeconds / SECONDS_PER_MINUTE} dk"
            absSeconds < SECONDS_PER_DAY -> "$prefix${absSeconds / SECONDS_PER_HOUR} sa"
            else -> "$prefix${absSeconds / SECONDS_PER_DAY} gün"
        }
    }

    fun weekdayName(isoDate: String?): String {
        val date = runCatching { LocalDate.parse(isoDate ?: "") }.getOrNull() ?: return "—"
        return when (date.dayOfWeek.value) {
            1 -> "Pazartesi"
            2 -> "Salı"
            3 -> "Çarşamba"
            4 -> "Perşembe"
            5 -> "Cuma"
            6 -> "Cumartesi"
            else -> "Pazar"
        }
    }

    fun dayOfMonth(isoDate: String?): String {
        val date = runCatching { LocalDate.parse(isoDate ?: "") }.getOrNull() ?: return ""
        return date.dayOfMonth.toString()
    }

    private const val RELATIVE_NOW_WINDOW_SECONDS = 60L
    private const val SECONDS_PER_MINUTE = 60L
    private const val SECONDS_PER_HOUR = 3_600L
    private const val SECONDS_PER_DAY = 86_400L
}
