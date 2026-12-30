package com.lyldz.rasit.alerts

import com.lyldz.rasit.data.cache.CacheFreshness
import com.lyldz.rasit.data.model.AirQuality
import com.lyldz.rasit.data.model.Forecast
import com.lyldz.rasit.data.model.Settings
import com.lyldz.rasit.data.weather.ForecastSelector
import com.lyldz.rasit.util.TimeFormat
import com.lyldz.rasit.util.Units
import com.lyldz.rasit.util.WeatherCodes
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

enum class AlertKind { RAIN, SEVERE }

data class WeatherAlert(
    val kind: AlertKind,
    val title: String,
    val body: String,
    val signature: String
)

data class AlertState(
    val lastRainAt: Long = 0L,
    val lastRainSignature: String? = null,
    val lastSevereAt: Long = 0L,
    val lastSevereSignature: String? = null
)

enum class WeatherBannerKind { STORM, RAIN, FROST, BAD_AQI, HIGH_UV }

enum class WeatherBannerIcon { STORM, RAIN, FROST, AIR_QUALITY, UV }

enum class BannerLevel(val severity: Int) {
    INFO(1),
    MODERATE(2),
    HIGH(3),
    CRITICAL(4)
}

/** Şeride dokununca gidilecek hedef sekme/detay ipucu. */
enum class BannerDestination(val hint: String) {
    ALERTS("Uyarılar"),
    RADAR("Radar"),
    HOURLY_FORECAST("Saatlik tahmin"),
    AIR_QUALITY("Hava kalitesi"),
    UV_INDEX("UV indeksi")
}

data class StormSignal(
    val weatherCode: Int,
    val time: String?,
    val startEpochSec: Long?,
    val isStale: Boolean
)

data class FrostSignal(
    val minTemperatureC: Double,
    val time: String?,
    val startEpochSec: Long?,
    val isStale: Boolean
)

data class AirQualitySignal(
    val europeanAqi: Int,
    val time: String?,
    val isStale: Boolean
)

data class UvSignal(
    val uvIndex: Double,
    val time: String?,
    val startEpochSec: Long?,
    val isStale: Boolean
)

/** Bir şehir/şimdiki zaman için hesaplanmış tüm ortak hava sinyalleri. */
data class WeatherSignals(
    val cityName: String,
    val now: Long,
    val fetchedAt: Long,
    val ageMs: Long,
    val isStale: Boolean,
    val rain: RainSignal? = null,
    val storm: StormSignal? = null,
    val frost: FrostSignal? = null,
    val airQuality: AirQualitySignal? = null,
    val uv: UvSignal? = null
)

/**
 * UI'ın eşik hesaplamadan doğrudan gösterdiği tek satırlık şerit sinyali.
 */
data class WeatherBannerSignal(
    val kind: WeatherBannerKind,
    val icon: WeatherBannerIcon,
    val level: BannerLevel,
    val priority: Int,
    val text: String,
    val accessibilityText: String,
    val destination: BannerDestination,
    val startTime: String? = null,
    val startEpochSec: Long? = null,
    val isStale: Boolean = false
)

data class BannerDecision(
    val primary: WeatherBannerSignal,
    val ranked: List<WeatherBannerSignal>
) {
    val kind: WeatherBannerKind get() = primary.kind
    val icon: WeatherBannerIcon get() = primary.icon
    val level: BannerLevel get() = primary.level
    val text: String get() = primary.text
    val accessibilityText: String get() = primary.accessibilityText
    val destination: BannerDestination get() = primary.destination
    val startTime: String? get() = primary.startTime
}

data class AlertEvaluation(
    val alerts: List<WeatherAlert>,
    val banner: BannerDecision?
)

/**
 * Yağmur olasılığı ve şiddetli hava eşiklerini değerlendirir.
 * Aynı olay ve bekleme süresi içinde tekrar bildirim üretmez (spam koruması).
 */
object WeatherAlertEvaluator {
    const val RAIN_COOLDOWN_MS: Long = 3L * 60L * 60L * 1000L
    const val SEVERE_COOLDOWN_MS: Long = 6L * 60L * 60L * 1000L
    const val RAIN_LOOKAHEAD_HOURS: Int = 6
    const val SEVERE_LOOKAHEAD_HOURS: Int = 12
    const val HEAVY_PRECIP_MM: Double = 10.0
    const val HIGH_GUST_KMH: Double = 55.0
    const val FROST_THRESHOLD_C: Double = 2.0
    const val BAD_AQI_THRESHOLD: Int = 60
    const val HIGH_UV_THRESHOLD: Double = 6.0
    const val AQI_MAX_AGE_HOURS: Long = 3L

    private enum class SevereKind(val priority: Int) {
        THUNDERSTORM(5),
        FREEZING_RAIN(4),
        HEAVY_SNOW(4),
        HEAVY_RAIN(4),
        WIND(2)
    }

    private data class SevereCandidate(
        val kind: SevereKind,
        val time: String,
        val precipitationMm: Double,
        val windGustsKmh: Double
    )

    private val SEVERE_COMPARATOR = compareBy<SevereCandidate> { it.kind.priority }
        .thenBy { it.precipitationMm }
        .thenBy { it.windGustsKmh }

    private val BANNER_COMPARATOR = compareByDescending<WeatherBannerSignal> { it.level.severity }
        .thenByDescending { it.priority }
        .thenBy { it.startEpochSec ?: Long.MAX_VALUE }

    fun evaluate(
        forecast: Forecast,
        settings: Settings,
        state: AlertState,
        now: Long,
        cityName: String
    ): List<WeatherAlert> {
        if (!settings.notificationsEnabled) return emptyList()
        val upcoming = ForecastSelector.next24Hours(forecast)
        val alerts = ArrayList<WeatherAlert>(2)

        val rainWindow = upcoming.take(RAIN_LOOKAHEAD_HOURS)
        val rainPeak = rainWindow
            .filter { RainSignal.qualifies(it, settings.rainThresholdPercent) }
            .maxByOrNull { RainSignal.effectiveProbability(it) }
        val peakProbability = rainPeak?.let { RainSignal.effectiveProbability(it) } ?: 0
        if (rainPeak != null) {
            val signature = "rain:${rainPeak.time.take(13)}"
            val cooldownPassed = CacheFreshness.ageMs(state.lastRainAt, now) >= RAIN_COOLDOWN_MS
            if (signature != state.lastRainSignature && cooldownPassed) {
                val peakMm = rainPeak.precipitationMm ?: 0.0
                val peakPrecipText = Units.formatPrecip(peakMm)
                val body = buildString {
                    append("Önümüzdeki $RAIN_LOOKAHEAD_HOURS saatte yağış olasılığı %$peakProbability")
                    if (peakMm > 0.0 && peakPrecipText != "0,0 mm") {
                        append(", beklenen yağış $peakPrecipText")
                    }
                    append(".")
                }
                alerts.add(
                    WeatherAlert(
                        kind = AlertKind.RAIN,
                        title = "Yağış uyarısı: $cityName",
                        body = body,
                        signature = signature
                    )
                )
            }
        }

        if (settings.severeWeatherEnabled) {
            val severeWindow = upcoming.take(SEVERE_LOOKAHEAD_HOURS)
            val candidates = buildList {
                severeCandidate(
                    time = forecast.current.time,
                    code = forecast.current.weatherCode,
                    precipitationMm = forecast.current.precipitationMm,
                    windGustsKmh = forecast.current.windGustsKmh ?: 0.0
                )?.let(::add)
                severeWindow.forEach { hour ->
                    severeCandidate(
                        time = hour.time,
                        code = hour.weatherCode,
                        precipitationMm = hour.precipitationMm ?: 0.0,
                        windGustsKmh = hour.windGustsKmh ?: 0.0
                    )?.let(::add)
                }
            }
            val worst = candidates.maxWithOrNull(SEVERE_COMPARATOR)
            if (worst != null) {
                val signature = "severe:${worst.time.take(13)}"
                val cooldownPassed = CacheFreshness.ageMs(state.lastSevereAt, now) >= SEVERE_COOLDOWN_MS
                if (signature != state.lastSevereSignature && cooldownPassed) {
                    alerts.add(
                        WeatherAlert(
                            kind = AlertKind.SEVERE,
                            title = "Şiddetli hava uyarısı: $cityName",
                            body = "$cityName için önümüzdeki $SEVERE_LOOKAHEAD_HOURS saatte ${severeDetail(worst)}",
                            signature = signature
                        )
                    )
                }
            }
        }
        return alerts
    }

    private fun severeCandidate(
        time: String,
        code: Int?,
        precipitationMm: Double,
        windGustsKmh: Double
    ): SevereCandidate? {
        val kind = when {
            WeatherCodes.isThunderstorm(code) -> SevereKind.THUNDERSTORM
            WeatherCodes.isFreezingRain(code) -> SevereKind.FREEZING_RAIN
            WeatherCodes.isHeavySnow(code) -> SevereKind.HEAVY_SNOW
            WeatherCodes.isHeavyRain(code) || precipitationMm >= HEAVY_PRECIP_MM -> SevereKind.HEAVY_RAIN
            windGustsKmh >= HIGH_GUST_KMH -> SevereKind.WIND
            else -> return null
        }
        return SevereCandidate(kind, time, precipitationMm, windGustsKmh)
    }

    private fun severeDetail(candidate: SevereCandidate): String = when (candidate.kind) {
        SevereKind.THUNDERSTORM -> "gök gürültülü fırtına bekleniyor."
        SevereKind.FREEZING_RAIN -> "donan yağmur bekleniyor."
        SevereKind.HEAVY_SNOW -> "yoğun kar yağışı bekleniyor."
        SevereKind.HEAVY_RAIN -> {
            if (candidate.precipitationMm > 0.0) {
                "kuvvetli yağış bekleniyor (${Units.formatPrecip(candidate.precipitationMm)})."
            } else {
                "kuvvetli yağış bekleniyor."
            }
        }
        SevereKind.WIND -> "kuvvetli rüzgâr hamlesi bekleniyor."
    }

    fun advanceState(state: AlertState, alerts: List<WeatherAlert>, now: Long): AlertState {
        var next = state
        for (alert in alerts) {
            next = when (alert.kind) {
                AlertKind.RAIN -> next.copy(lastRainAt = now, lastRainSignature = alert.signature)
                AlertKind.SEVERE -> next.copy(lastSevereAt = now, lastSevereSignature = alert.signature)
            }
        }
        return next
    }

    /**
     * Bildirimleri ve ekran şeridi kararını aynı sinyal kümesinden üretir.
     * Mevcut bildirim/cooldown davranışı [evaluate] üzerinden korunur.
     */
    fun evaluateAll(
        forecast: Forecast,
        airQuality: AirQuality?,
        settings: Settings,
        state: AlertState,
        now: Long,
        cityName: String
    ): AlertEvaluation {
        val signals = collectSignals(forecast, airQuality, settings, now, cityName)
        val alerts = evaluate(forecast, settings, state, now, cityName)
        return AlertEvaluation(alerts, bannerDecision(signals, settings))
    }

    /** Şehir için tüm ortak sinyalleri bir kez hesaplar. */
    fun collectSignals(
        forecast: Forecast,
        airQuality: AirQuality?,
        settings: Settings,
        now: Long,
        cityName: String
    ): WeatherSignals {
        val ageMs = CacheFreshness.ageMs(forecast.fetchedAt, now)
        val stale = CacheFreshness.isStale(forecast.fetchedAt, now)
        val anchor = parseLocalTime(forecast.current.time)
        val offset = forecast.utcOffsetSeconds
        return WeatherSignals(
            cityName = cityName,
            now = now,
            fetchedAt = forecast.fetchedAt,
            ageMs = ageMs,
            isStale = stale,
            rain = RainSignal.compute(forecast, settings, now, cityName),
            storm = detectStorm(forecast, stale, offset),
            frost = detectFrost(forecast, stale, offset),
            airQuality = detectAirQuality(airQuality, anchor, stale),
            uv = detectUv(forecast, stale, offset)
        )
    }

    /**
     * Öncelik sırası: fırtına → yakın yağış → don/kırağı → kötü AQI → yüksek UV.
     * Bayat veya verisi eksik sinyaller elenir; hiçbir koşul yoksa `null` döner.
     * Bildirim tercihleri (notificationsEnabled/severeWeatherEnabled) şeridi gizlemez;
     * yağış eşiği [signals] hesaplanırken `settings.rainThresholdPercent` ile uygulanır.
     */
    fun bannerDecision(signals: WeatherSignals, settings: Settings): BannerDecision? {
        val candidates = buildList {
            signals.storm?.takeIf { !it.isStale }?.let { add(stormBanner(it)) }
            signals.rain?.takeIf { !it.isStale && it.isRainExpected }?.let { add(rainBanner(it)) }
            signals.frost?.takeIf { !it.isStale }?.let { add(frostBanner(it, settings)) }
            signals.airQuality?.takeIf { !it.isStale }?.let { add(airQualityBanner(it)) }
            signals.uv?.takeIf { !it.isStale }?.let { add(uvBanner(it)) }
        }.filter { !it.isStale }
        if (candidates.isEmpty()) return null
        val ranked = candidates.sortedWith(BANNER_COMPARATOR)
        return BannerDecision(primary = ranked.first(), ranked = ranked)
    }

    /** Kolaylık: sinyalleri hesaplayıp şerit kararını döner. */
    fun bannerDecision(
        forecast: Forecast,
        airQuality: AirQuality?,
        settings: Settings,
        now: Long,
        cityName: String
    ): BannerDecision? = bannerDecision(
        collectSignals(forecast, airQuality, settings, now, cityName),
        settings
    )

    private fun detectStorm(
        forecast: Forecast,
        forecastStale: Boolean,
        offsetSeconds: Int
    ): StormSignal? {
        val current = forecast.current
        if (WeatherCodes.isThunderstorm(current.weatherCode)) {
            val time = current.time.takeIf { it.isNotBlank() }
            return StormSignal(
                weatherCode = current.weatherCode,
                time = time,
                startEpochSec = epochSec(parseLocalTime(time), offsetSeconds),
                isStale = forecastStale
            )
        }
        val storm = ForecastSelector.next24Hours(forecast)
            .take(SEVERE_LOOKAHEAD_HOURS)
            .firstOrNull { WeatherCodes.isThunderstorm(it.weatherCode) }
            ?: return null
        val time = storm.time.takeIf { it.isNotBlank() }
        return StormSignal(
            weatherCode = storm.weatherCode ?: return null,
            time = time,
            startEpochSec = epochSec(parseLocalTime(time), offsetSeconds),
            isStale = forecastStale
        )
    }

    private data class TempCandidate(val temperatureC: Double, val time: String?)

    private fun detectFrost(
        forecast: Forecast,
        forecastStale: Boolean,
        offsetSeconds: Int
    ): FrostSignal? {
        val candidates = ArrayList<TempCandidate>(4)
        forecast.current.temperatureC
            .takeIf { it.isFinite() }
            ?.let { candidates.add(TempCandidate(it, forecast.current.time.takeIf(String::isNotBlank))) }
        ForecastSelector.next24Hours(forecast).forEach { hour ->
            hour.temperatureC?.takeIf { it.isFinite() }?.let {
                candidates.add(TempCandidate(it, hour.time.takeIf(String::isNotBlank)))
            }
        }
        ForecastSelector.today(forecast)?.let { day ->
            day.tempMinC?.takeIf { it.isFinite() }?.let {
                candidates.add(TempCandidate(it, "${day.date}T00:00"))
            }
        }
        val coldest = candidates.minByOrNull { it.temperatureC } ?: return null
        if (coldest.temperatureC > FROST_THRESHOLD_C) return null
        return FrostSignal(
            minTemperatureC = coldest.temperatureC,
            time = coldest.time,
            startEpochSec = epochSec(parseLocalTime(coldest.time), offsetSeconds),
            isStale = forecastStale
        )
    }

    private fun detectAirQuality(
        airQuality: AirQuality?,
        anchor: LocalDateTime?,
        forecastStale: Boolean
    ): AirQualitySignal? {
        val aqi = airQuality?.europeanAqi ?: return null
        if (aqi <= BAD_AQI_THRESHOLD) return null
        val time = airQuality.time.takeIf { it.isNotBlank() }
        val signalTime = parseLocalTime(time)
        val timeStale = if (signalTime != null && anchor != null) {
            Duration.between(signalTime, anchor).toMinutes() > AQI_MAX_AGE_HOURS * 60L
        } else {
            false
        }
        return AirQualitySignal(
            europeanAqi = aqi,
            time = time,
            isStale = forecastStale || timeStale
        )
    }

    private data class UvCandidate(val uvIndex: Double, val time: String?)

    private fun detectUv(
        forecast: Forecast,
        forecastStale: Boolean,
        offsetSeconds: Int
    ): UvSignal? {
        val hourlyPeak = ForecastSelector.next24Hours(forecast)
            .mapNotNull { hour ->
                val uv = hour.uvIndex?.takeIf { it.isFinite() && it >= 0.0 }
                    ?: return@mapNotNull null
                UvCandidate(uv, hour.time.takeIf(String::isNotBlank))
            }
            .maxByOrNull { it.uvIndex }
        val dailyPeak = ForecastSelector.today(forecast)?.let { day ->
            day.uvIndexMax?.takeIf { it.isFinite() && it >= 0.0 }?.let {
                UvCandidate(it, "${day.date}T12:00")
            }
        }
        val peak = listOfNotNull(hourlyPeak, dailyPeak).maxByOrNull { it.uvIndex } ?: return null
        if (peak.uvIndex < HIGH_UV_THRESHOLD) return null
        return UvSignal(
            uvIndex = peak.uvIndex,
            time = peak.time,
            startEpochSec = epochSec(parseLocalTime(peak.time), offsetSeconds),
            isStale = forecastStale
        )
    }

    private fun stormBanner(signal: StormSignal): WeatherBannerSignal {
        val clock = clockOrNull(signal.time)
        val accessibility = buildString {
            append("Yakın zamanda gök gürültülü fırtına bekleniyor.")
            if (clock != null) append(" Başlangıç ").append(clock).append(".")
            append(" Güvenli bir yerde kalın.")
        }
        return WeatherBannerSignal(
            kind = WeatherBannerKind.STORM,
            icon = WeatherBannerIcon.STORM,
            level = BannerLevel.CRITICAL,
            priority = 50,
            text = "Yakında fırtına",
            accessibilityText = accessibility,
            destination = BannerDestination.ALERTS,
            startTime = signal.time,
            startEpochSec = signal.startEpochSec,
            isStale = signal.isStale
        )
    }

    private fun rainBanner(signal: RainSignal): WeatherBannerSignal {
        val hourlySource = signal.usesHourlyFallback
        val text = if (hourlySource) "Yakında yağış · saatlik" else "Yakında yağış"
        val accessibility = buildString {
            append("Önümüzdeki 2 saat içinde ").append(signal.rainType).append(" bekleniyor.")
            clockOrNull(signal.startTime)?.let { append(" Başlangıç ").append(it).append(".") }
            signal.probabilityPercent?.let { probability ->
                append(" Olasılık %").append(probability)
                if (signal.probabilitySource == RainProbabilitySource.HOURLY) {
                    append(" (saatlik tahmin)")
                }
                append(".")
            }
            signal.totalPrecipitationMm?.takeIf { it > 0.0 }?.let { mm ->
                append(" Beklenen yağış ").append(Units.formatPrecip(mm)).append(".")
            }
            if (hourlySource) append(" Veri saatlik tahminden geliyor.")
        }
        return WeatherBannerSignal(
            kind = WeatherBannerKind.RAIN,
            icon = WeatherBannerIcon.RAIN,
            level = BannerLevel.HIGH,
            priority = 40,
            text = text,
            accessibilityText = accessibility,
            destination = BannerDestination.RADAR,
            startTime = signal.startTime,
            startEpochSec = signal.startEpochSec,
            isStale = signal.isStale
        )
    }

    private fun frostBanner(signal: FrostSignal, settings: Settings): WeatherBannerSignal {
        val tempText = Units.formatTemp(signal.minTemperatureC, settings.tempUnit)
        return WeatherBannerSignal(
            kind = WeatherBannerKind.FROST,
            icon = WeatherBannerIcon.FROST,
            level = BannerLevel.MODERATE,
            priority = 30,
            text = "Don/kırağı riski",
            accessibilityText = "En düşük sıcaklık $tempText; don ve kırağı riski var. " +
                "Bitkileri ve dışarıdaki su hatlarını koruyun.",
            destination = BannerDestination.HOURLY_FORECAST,
            startTime = signal.time,
            startEpochSec = signal.startEpochSec,
            isStale = signal.isStale
        )
    }

    private fun airQualityBanner(signal: AirQualitySignal): WeatherBannerSignal {
        val category = Units.aqiCategory(signal.europeanAqi)
        return WeatherBannerSignal(
            kind = WeatherBannerKind.BAD_AQI,
            icon = WeatherBannerIcon.AIR_QUALITY,
            level = BannerLevel.MODERATE,
            priority = 20,
            text = "Hava kalitesi: $category",
            accessibilityText = "Hava kalitesi indeksi ${signal.europeanAqi} ($category). " +
                "Dışarıda uzun süre kalmayın.",
            destination = BannerDestination.AIR_QUALITY,
            startTime = signal.time,
            startEpochSec = null,
            isStale = signal.isStale
        )
    }

    private fun uvBanner(signal: UvSignal): WeatherBannerSignal {
        val category = Units.uvCategory(signal.uvIndex)
        return WeatherBannerSignal(
            kind = WeatherBannerKind.HIGH_UV,
            icon = WeatherBannerIcon.UV,
            level = BannerLevel.MODERATE,
            priority = 10,
            text = "Yüksek UV",
            accessibilityText = "UV indeksi ${Units.formatUv(signal.uvIndex)} ($category). " +
                "Güneşten korunun.",
            destination = BannerDestination.UV_INDEX,
            startTime = signal.time,
            startEpochSec = signal.startEpochSec,
            isStale = signal.isStale
        )
    }

    private fun parseLocalTime(raw: String?): LocalDateTime? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            LocalDateTime.parse(raw.trim(), DateTimeFormatter.ISO_LOCAL_DATE_TIME)
        }.getOrNull()
    }

    private fun epochSec(time: LocalDateTime?, offsetSeconds: Int): Long? {
        if (time == null) return null
        return runCatching {
            val offset = ZoneOffset.ofTotalSeconds(offsetSeconds.coerceIn(-18 * 3600, 18 * 3600))
            time.toEpochSecond(offset)
        }.getOrNull()
    }

    private fun clockOrNull(raw: String?): String? {
        if (parseLocalTime(raw) == null) return null
        return TimeFormat.formatClock(raw)
    }
}
