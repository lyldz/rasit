package com.lyldz.rasit.alerts

import com.lyldz.rasit.data.model.Forecast
import com.lyldz.rasit.data.model.Minutely15Point
import com.lyldz.rasit.data.model.Settings
import com.lyldz.rasit.data.model.TempUnit
import com.lyldz.rasit.data.weather.ForecastSelector
import com.lyldz.rasit.util.TimeFormat
import com.lyldz.rasit.util.Units
import com.lyldz.rasit.util.WeatherCodes
import com.lyldz.rasit.util.WeatherInsights
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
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
    val fromMinutely15: Boolean,
    /** Beklenen yağış türü ("yağmur", "kar", "sağanak"...). */
    val rainType: String = "yağmur",
    /**
     * `current.time` cihaz saatinden çok uzaksa (bkz. [LiveWeatherFormat.MAX_COUNTDOWN_SKEW_MINUTES])
     * geri sayım/saat güvenilir değildir ve gösterilmez.
     */
    val countdownSafe: Boolean = true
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

    /** Yağış bir saatten yakınsa kısa çip sıcaklık yerine sabit başlangıç saatini gösterir. */
    const val SHORT_COUNTDOWN_MAX_MINUTES = 60L

    /**
     * `current.time` ile cihaz saati arasındaki fark bu eşiği aşarsa veri geri sayım için
     * bayat sayılır: yağış saati/yüzdesi/geri sayım çubuğu gizlenir, sade
     * "Yağmur bekleniyor" veya sıcaklık moduna düşülür.
     */
    const val MAX_COUNTDOWN_SKEW_MINUTES = 90L

    private const val MINUTES_PER_HOUR = 60L
    private const val MINUTES_PER_DAY = 24L * 60L
    private const val MILLIS_PER_MINUTE = 60_000L
    private const val CURRENT_OBSERVATION_MINUTES = 15L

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

    /**
     * Eski göreli kısa geri sayım yardımcısı: "Şimdi", "20 dk", "1 sa", "1 gün" (≤ 7 karakter).
     * Bildirim içeriği artık donmaya açık dakika geri sayımı yerine sabit saati kullanır.
     */
    fun countdownShortText(minutesUntil: Long): String {
        if (minutesUntil <= 0L) return "Şimdi"
        val text = when {
            minutesUntil < MINUTES_PER_HOUR -> "$minutesUntil dk"
            minutesUntil < MINUTES_PER_DAY -> "${minutesUntil / MINUTES_PER_HOUR} sa"
            else -> "${minutesUntil / MINUTES_PER_DAY} gün"
        }
        return truncateShortText(text)
    }

    /** Eski içerik metni geri sayım yardımcısı: "20 dk", "1 sa", "2 sa 30 dk". */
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
     * `current.time` ile cihaz saati (`now`) arasındaki fark [MAX_COUNTDOWN_SKEW_MINUTES]
     * dakikayı aşmıyorsa geri sayım/saat güvenle gösterilebilir. Veri zamanı
     * çözümlenemiyorsa `false` döner. Cihaz saati sunucudan geride de ileride de olsa
     * eşik mutlak farka göre uygulanır; böylece geçmişe/geleceğe demirli geri sayım oluşmaz.
     */
    fun isCountdownSafe(forecast: Forecast, now: Long = System.currentTimeMillis()): Boolean {
        val anchorMs = anchorMillis(forecast, forecastOffset(forecast)) ?: return false
        return absElapsedMillis(now, anchorMs) <= MAX_COUNTDOWN_SKEW_MINUTES * MILLIS_PER_MINUTE
    }

    /**
     * Önümüzdeki 6 saat içindeki ilk yaklaşan yağışı bulur. Zaman türevleri (başlangıç saati,
     * kalan dakika) önbellekteki `current.time`'a değil **cihaz saatine ([now])** göre
     * hesaplanır; geçmişte kalan yağış noktaları (15 dakikalık ve saatlik başlangıç saatleri
     * dahil) pencere dışıdır. Önce geçerli `minutely_15`
     * nowcast noktalarına, yoksa saatlik seçime bakılır. `current.time` ile `now` arasındaki
     * fark [MAX_COUNTDOWN_SKEW_MINUTES]'ı aşarsa sonuçtaki [UpcomingRainInfo.countdownSafe]
     * `false` olur ve çağıranlar saati/geri sayımı gizlemelidir.
     */
    fun findUpcomingRain(
        forecast: Forecast,
        settings: Settings,
        now: Long = System.currentTimeMillis()
    ): UpcomingRainInfo? = searchUpcomingRain(forecast, settings, now).info

    private data class MinutelyRainCandidate(
        val time: LocalDateTime,
        val rawTime: String,
        val mm: Double?,
        val probability: Int?,
        val code: Int?
    )

    private data class RainSearch(
        val info: UpcomingRainInfo?,
        val countdownSafe: Boolean,
        val hasFutureData: Boolean,
        val ongoingRainType: String? = null
    )

    private fun searchUpcomingRain(forecast: Forecast, settings: Settings, now: Long): RainSearch {
        val offset = forecastOffset(forecast)
        val anchor = WeatherInsights.parseIsoDateTime(forecast.current.time)
        val nowLocal = runCatching {
            LocalDateTime.ofInstant(Instant.ofEpochMilli(now), offset)
        }.getOrNull()
        val anchorMs = anchorMillis(forecast, offset)
        val countdownSafe = anchorMs != null &&
            absElapsedMillis(now, anchorMs) <= MAX_COUNTDOWN_SKEW_MINUTES * MILLIS_PER_MINUTE
        if (anchor == null || nowLocal == null) {
            return RainSearch(info = null, countdownSafe = false, hasFutureData = false)
        }
        // 15 dakikalık nowcast: cihaz saatinin bulunduğu dakikadan itibaren 6 saatlik pencere.
        val nowMinute = nowLocal.truncatedTo(ChronoUnit.MINUTES)
        val referenceMinute = nowMinute
        val minutelyStart = if (nowMinute.isAfter(anchor)) nowMinute else anchor
        val minutelyEnd = minutelyStart.plusHours(RAIN_LOOKAHEAD_HOURS.toLong())
        // Saatlik fallback: içinde bulunulan saat dilimi dahil, cihaz saatinden 6 saat ileriye kadar.
        val anchorHour = anchor.truncatedTo(ChronoUnit.HOURS)
        val nowHour = nowLocal.truncatedTo(ChronoUnit.HOURS)
        val hourlyStart = if (nowHour.isAfter(anchorHour)) nowHour else anchorHour
        val hourlyEnd = hourlyStart.plusHours(RAIN_LOOKAHEAD_HOURS.toLong())
        val minutely = minutelyRain(
            forecast = forecast,
            settings = settings,
            windowStart = minutelyStart,
            windowEnd = minutelyEnd,
            reference = nowLocal,
            referenceMinute = referenceMinute,
            countdownSafe = countdownSafe
        )
        val hourly = hourlyRain(
            forecast = forecast,
            settings = settings,
            windowStart = hourlyStart,
            windowEnd = hourlyEnd,
            reference = nowLocal,
            referenceMinute = referenceMinute,
            countdownSafe = countdownSafe
        )
        val hasFutureData = minutelyHasCandidates(
            forecast,
            minutelyStart,
            minutelyEnd,
            referenceMinute
        ) || hourlyHasCandidates(forecast, hourlyStart, hourlyEnd, referenceMinute)
        val info = minutely ?: hourly
        val ongoingRainType = if (countdownSafe) {
            findOngoingRainType(forecast, settings, anchor, nowLocal, referenceMinute)
        } else {
            null
        }
        return RainSearch(
            info = info,
            countdownSafe = countdownSafe,
            hasFutureData = hasFutureData,
            ongoingRainType = ongoingRainType
        )
    }

    /**
     * Şu anda süren yağışın türünü bulur. Yalnız taze veride çağrılır; bayat veride geçmiş
     * saatlik/15 dakikalık aralıklar süren yağış kanıtı sayılmaz. Yalnız cihaz saatinden önce
     * başlamış (ve halen kapsayan) aralıklar süren yağış kanıtıdır; tam cihaz dakikasında
     * başlayan nokta yaklaşan yağış olarak kalır. `current.weatherCode` yalnız gözlem zamanı
     * (`anchor`) cihaz saatini kapsıyorsa kullanılır.
     */
    private fun findOngoingRainType(
        forecast: Forecast,
        settings: Settings,
        anchor: LocalDateTime,
        nowLocal: LocalDateTime,
        referenceMinute: LocalDateTime
    ): String? {
        val threshold = settings.rainThresholdPercent
        val currentCoversNow = !nowLocal.isBefore(anchor) &&
            nowLocal.isBefore(anchor.plusMinutes(CURRENT_OBSERVATION_MINUTES))

        // 1. Cihaz dakikasından önce başlamış ve hâlâ süren en ince taneli 15 dakikalık gözlem.
        val ongoingMinute = forecast.minutely15.orEmpty()
            .mapNotNull { point -> minutelyCandidate(point) }
            .firstOrNull { candidate ->
                candidate.time.isBefore(referenceMinute) &&
                    !nowLocal.isBefore(candidate.time) &&
                    nowLocal.isBefore(candidate.time.plusMinutes(15))
            }
        if (ongoingMinute != null) {
            return if (qualifiesMinutely(ongoingMinute, threshold)) {
                RainSignal.rainTypeFor(ongoingMinute.code)
            } else {
                null
            }
        }

        // 2. Cihaz dakikasından önce başlamış ve hâlâ süren saatlik aralık.
        val ongoingHour = ForecastSelector.next24Hours(forecast).firstOrNull { hour ->
            val time = WeatherInsights.parseIsoDateTime(hour.time) ?: return@firstOrNull false
            time.isBefore(referenceMinute) &&
                !nowLocal.isBefore(time) &&
                nowLocal.isBefore(time.plusHours(1))
        }
        if (ongoingHour != null) {
            if (RainSignal.qualifies(ongoingHour, threshold)) {
                return RainSignal.rainTypeFor(ongoingHour.weatherCode)
            }
            if (!currentCoversNow) return null
        }

        // 3. Yalnız gözlem zamanı cihaz saatini kapsıyorsa mevcut hava koduna güven.
        val currentCode = forecast.current.weatherCode
        if (currentCoversNow && RainSignal.isRainWeatherCode(currentCode)) {
            return RainSignal.rainTypeFor(currentCode)
        }
        return null
    }

    private fun minutelyCandidate(point: Minutely15Point): MinutelyRainCandidate? {
        val clean = point.sanitized() ?: return null
        val time = WeatherInsights.parseIsoDateTime(clean.time) ?: return null
        val mm = clean.precipitationMm?.takeIf { it.isFinite() && it >= 0.0 }
        val probability = clean.precipitationProbability?.takeIf { it in 0..100 }
        val code = clean.weatherCode?.takeIf { it in 0..99 }
        if (mm == null && probability == null && code == null) return null
        return MinutelyRainCandidate(
            time = time,
            rawTime = clean.time,
            mm = mm,
            probability = probability,
            code = code
        )
    }

    private fun minutelyRain(
        forecast: Forecast,
        settings: Settings,
        windowStart: LocalDateTime,
        windowEnd: LocalDateTime,
        reference: LocalDateTime,
        referenceMinute: LocalDateTime,
        countdownSafe: Boolean
    ): UpcomingRainInfo? {
        val minutely = forecast.minutely15 ?: return null
        if (minutely.isEmpty()) return null
        val threshold = settings.rainThresholdPercent
        val candidates = minutely.mapNotNull { point ->
            val candidate = minutelyCandidate(point) ?: return@mapNotNull null
            val time = candidate.time
            if (time.isBefore(referenceMinute) ||
                time.isBefore(windowStart) ||
                !time.isBefore(windowEnd)
            ) return@mapNotNull null
            candidate
        }
        val rainPoints = candidates.filter { qualifiesMinutely(it, threshold) }
        val first = rainPoints.minByOrNull { it.time } ?: return null
        val minutesUntil = runCatching {
            Duration.between(reference, first.time).toMinutes().coerceAtLeast(0L)
        }.getOrNull()
        return UpcomingRainInfo(
            startTime = first.rawTime,
            clock = TimeFormat.formatClock(first.rawTime),
            minutesUntil = minutesUntil,
            probability = rainPoints.mapNotNull { it.probability }.maxOrNull(),
            fromMinutely15 = true,
            rainType = RainSignal.rainTypeFor(first.code),
            countdownSafe = countdownSafe
        )
    }

    private fun minutelyHasCandidates(
        forecast: Forecast,
        windowStart: LocalDateTime,
        windowEnd: LocalDateTime,
        referenceMinute: LocalDateTime
    ): Boolean {
        val minutely = forecast.minutely15 ?: return false
        return minutely.any { point ->
            val clean = point.sanitized() ?: return@any false
            val time = WeatherInsights.parseIsoDateTime(clean.time) ?: return@any false
            !time.isBefore(referenceMinute) && !time.isBefore(windowStart) && time.isBefore(windowEnd)
        }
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
        windowStart: LocalDateTime,
        windowEnd: LocalDateTime,
        reference: LocalDateTime,
        referenceMinute: LocalDateTime,
        countdownSafe: Boolean
    ): UpcomingRainInfo? {
        val upcoming = ForecastSelector.next24Hours(forecast)
            .filter { hour ->
                val time = WeatherInsights.parseIsoDateTime(hour.time) ?: return@filter false
                !time.isBefore(referenceMinute) &&
                    !time.isBefore(windowStart) &&
                    time.isBefore(windowEnd)
            }
        val rainHour = upcoming
            .filter { RainSignal.qualifies(it, settings.rainThresholdPercent) }
            .maxByOrNull { RainSignal.effectiveProbability(it) }
            ?: return null
        val start = WeatherInsights.parseIsoDateTime(rainHour.time)
        val minutesUntil = start?.let {
            runCatching {
                Duration.between(reference, it).toMinutes().coerceAtLeast(0L)
            }.getOrNull()
        }
        // Yüzde yalnız gerçek `precipitation_probability` alanından gelir; mm'den türetilmez.
        val probability = rainHour.precipitationProbability?.takeIf { it in 0..100 }
        return UpcomingRainInfo(
            startTime = rainHour.time,
            clock = TimeFormat.formatClock(rainHour.time),
            minutesUntil = minutesUntil,
            probability = probability,
            fromMinutely15 = false,
            rainType = RainSignal.rainTypeFor(rainHour.weatherCode),
            countdownSafe = countdownSafe
        )
    }

    private fun hourlyHasCandidates(
        forecast: Forecast,
        windowStart: LocalDateTime,
        windowEnd: LocalDateTime,
        referenceMinute: LocalDateTime
    ): Boolean = ForecastSelector.next24Hours(forecast).any { hour ->
        val time = WeatherInsights.parseIsoDateTime(hour.time) ?: return@any false
        !time.isBefore(referenceMinute) && !time.isBefore(windowStart) && time.isBefore(windowEnd)
    }

    /** Bayat/veri zamanı güvenilmezken kullanılan sade yağış bekleme etiketi. */
    private fun pendingRainLabel(rainType: String): String =
        if (rainType == "kar") "Kar bekleniyor" else "Yağmur bekleniyor"

    /** Taze veride süren (başlangıcı geçmişte kalmış) yağış için etiket. */
    private fun ongoingRainLabel(rainType: String): String =
        if (rainType == "kar") "Kar sürüyor" else "Yağış sürüyor"

    fun build(
        forecast: Forecast,
        cityName: String,
        settings: Settings,
        now: Long = System.currentTimeMillis()
    ): LiveWeatherContent {
        val current = forecast.current
        val search = searchUpcomingRain(forecast, settings, now)
        val upcomingRain = search.info
        val ongoingLabel = search.ongoingRainType?.let { ongoingRainLabel(it) }
        // Yağış hâlâ sürüyorsa süren yağış etiketi, geri sayım/saatten önce gelir.
        val showOngoing = ongoingLabel != null && search.countdownSafe
        // Geri sayım/saat ve yüzde yalnız veri zamanı cihaz saatiyle uyumluysa gösterilir.
        val showCountdown = !showOngoing && upcomingRain != null && search.countdownSafe
        val rainClock = upcomingRain?.clock?.takeIf { showCountdown }
        val rainProbability = upcomingRain?.probability?.takeIf { showCountdown }
        val pendingLabel = upcomingRain?.takeIf { !search.countdownSafe }?.let { pendingRainLabel(it.rainType) }
        val rainUnknown = upcomingRain == null && !search.countdownSafe && !search.hasFutureData

        val condition = WeatherCodes.describe(current.weatherCode)
        val title = when {
            rainClock != null -> "$cityName · $condition · Yağış $rainClock"
            pendingLabel != null -> "$cityName · $condition · $pendingLabel"
            ongoingLabel != null -> "$cityName · $condition · $ongoingLabel"
            rainUnknown -> "$cityName · $condition"
            else -> "$cityName · $condition · Yağış yok"
        }

        val today = ForecastSelector.today(forecast)
        val text = buildString {
            append("Hissedilen ").append(Units.formatTemp(current.apparentTemperatureC, settings.tempUnit))
            if (today?.tempMaxC != null && today.tempMinC != null) {
                append(" · En yüksek ").append(Units.formatTemp(today.tempMaxC, settings.tempUnit))
                append(" / En düşük ").append(Units.formatTemp(today.tempMinC, settings.tempUnit))
            }
            if (rainClock != null) {
                append(" · Yağış ").append(rainClock)
                if (rainProbability != null) append(" · %").append(rainProbability)
            } else if (pendingLabel != null) {
                append(" · ").append(pendingLabel)
            } else if (ongoingLabel != null) {
                append(" · ").append(ongoingLabel)
            }
        }

        // Kısa çip her durumda ≤ 7 karakterdir; yağış güvenilir ve 60 dk içindeyse
        // donmaya açık dakika yerine sabit başlangıç saati ("14:30") gösterilir.
        val rainEta = upcomingRain?.minutesUntil?.takeIf { showCountdown }
        val shortCritical = if (
            rainEta != null &&
            rainEta <= SHORT_COUNTDOWN_MAX_MINUTES &&
            rainClock != null
        ) {
            rainClock
        } else {
            shortText(current.temperatureC, settings.tempUnit)
        }.let { truncateShortText(it) }

        val rainProgress = if (showCountdown && rainEta != null) {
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
            // Bayat/geçmiş veride çubuk yanlışlıkla geri sayım moduna düşmez.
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

    private fun forecastOffset(forecast: Forecast): ZoneOffset =
        runCatching {
            ZoneOffset.ofTotalSeconds(forecast.utcOffsetSeconds.coerceIn(-18 * 3600, 18 * 3600))
        }.getOrDefault(ZoneOffset.UTC)

    private fun anchorMillis(forecast: Forecast, offset: ZoneOffset): Long? {
        val anchor = WeatherInsights.parseIsoDateTime(forecast.current.time) ?: return null
        return runCatching { anchor.toEpochSecond(offset) * 1000L }.getOrNull()
    }

    /** Taşmayan mutlak fark: aşırı uç değerlerde `Long.MAX_VALUE` döner. */
    private fun absElapsedMillis(a: Long, b: Long): Long {
        val diff = runCatching { Math.subtractExact(a, b) }.getOrElse {
            if (a >= b) Long.MAX_VALUE else Long.MIN_VALUE
        }
        if (diff == Long.MIN_VALUE) return Long.MAX_VALUE
        return if (diff < 0L) -diff else diff
    }
}
