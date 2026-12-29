package com.lyldz.rasit.util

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
        val month = isoDate.substring(5, 7).toIntOrNull() ?: return "—"
        val day = isoDate.substring(8, 10).toIntOrNull() ?: return "—"
        if (month !in 1..12) return "—"
        return "$day ${shortMonths[month - 1]}"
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
        Instant.ofEpochSecond(epochSeconds).atZone(zone).format(clock)

    fun formatRadarDateTime(epochSeconds: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val dt = Instant.ofEpochSecond(epochSeconds).atZone(zone)
        val month = shortMonths.getOrElse(dt.monthValue - 1) { "" }
        return "${dt.dayOfMonth} $month ${dt.format(clock)}"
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
}
