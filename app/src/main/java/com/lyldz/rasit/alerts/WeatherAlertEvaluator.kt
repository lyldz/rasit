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
    val signature: String,
    /** Uyarının ait olduğu şehir anahtarı (id varsa id, yoksa ad); şehir bazlı cooldown için. */
    val cityKey: String? = null
)

/** Bir şehrin son uyarı kaydı: aynı olay imzası ve bildirim zamanı. */
data class AlertRecord(
    val at: Long = 0L,
    val signature: String? = null
)

/**
 * Uyarı bekleme durumu. [rainByCity]/[severeByCity] şehir bazlı cooldown ve imza
 * korumasını tutar; üst düzey `last*` alanları eski sürüm/geriye uyum ve son bildirim
 * özeti için güncellenmeye devam eder.
 */
data class AlertState(
    val lastRainAt: Long = 0L,
    val lastRainSignature: String? = null,
    val lastSevereAt: Long = 0L,
    val lastSevereSignature: String? = null,
    val rainByCity: Map<String, AlertRecord> = emptyMap(),
    val severeByCity: Map<String, AlertRecord> = emptyMap()
)

enum class WeatherBannerKind { STORM, RAIN, FROST, BAD_AQI, POLLEN, HIGH_UV }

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

/** Belirgin eşiği aşan tek bir polen türü (ad + tane/m³). */
data class PollenReading(
    val name: String,
    val value: Double
)

data class PollenSignal(
    /** Eşiği aşan türler, değere göre azalan sırada. */
    val readings: List<PollenReading>,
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
    val pollen: PollenSignal? = null,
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
 *
 * - Yağış uyarısı ekran şeridiyle aynı ortak [RainSignal] üzerinden üretilir (minutely_15
 *   öncelikli, saatlik fallback); yüzde asla mm'den türetilmez.
 * - Aynı şehirde aynı olay ve bekleme süresi içinde tekrar bildirim üretilmez (spam koruması).
 *   İmza ve cooldown şehir bazlıdır; farklı şehirler birbirini susturmaz.
 */
object WeatherAlertEvaluator {
    const val RAIN_COOLDOWN_MS: Long = 3L * 60L * 60L * 1000L
    const val SEVERE_COOLDOWN_MS: Long = 6L * 60L * 60L * 1000L

    /** Eski 6 saatlik yağış penceresi sabiti (geriye uyum); yağış uyarıları [RainSignal] 2 saatlik penceresini kullanır. */
    const val RAIN_LOOKAHEAD_HOURS: Int = 6
    const val SEVERE_LOOKAHEAD_HOURS: Int = 12
    const val HEAVY_PRECIP_MM: Double = 10.0
    const val HIGH_GUST_KMH: Double = 55.0
    const val FROST_THRESHOLD_C: Double = 2.0
    const val BAD_AQI_THRESHOLD: Int = 60
    const val HIGH_UV_THRESHOLD: Double = 6.0
    const val AQI_MAX_AGE_HOURS: Long = 3L

    /** Çimen, huş ve ambrosya için belirgin polen eşiği (tane/m³). */
    const val HIGH_POLLEN_THRESHOLD: Double = 20.0

    /** Kızılağaç, pelin ve zeytin için belirgin polen eşiği (tane/m³). */
    const val POLLEN_THRESHOLD: Double = 10.0

    /** Yağış uyarısı penceresi (RainSignal 2 saatlik pencere). */
    const val RAIN_WINDOW_HOURS: Int = 2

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
        cityName: String,
        cityId: String? = null
    ): List<WeatherAlert> {
        if (!settings.notificationsEnabled) return emptyList()
        val key = cityKey(cityId, cityName)
        val alerts = ArrayList<WeatherAlert>(2)

        // Yağış uyarısı ekran şeridiyle aynı ortak sinyalden gelir: minutely_15 öncelikli,
        // yoksa saatlik fallback. Yüzde asla mm'den türetilmez; yoksa "olasılık" yazılmaz.
        val rainSignal = RainSignal.compute(forecast, settings, now, cityName)
        if (rainSignal != null && rainSignal.isRainExpected) {
            val eventKey = (rainSignal.startTime ?: rainSignal.windowStartTime).take(13)
            val signature = "rain:$key:$eventKey"
            val record = recordFor(state, rain = true, key = key)
            if (!isSuppressed(record, signature, eventKey, now, RAIN_COOLDOWN_MS)) {
                alerts.add(
                    WeatherAlert(
                        kind = AlertKind.RAIN,
                        title = "Yağış uyarısı: $cityName",
                        body = rainAlertBody(rainSignal),
                        signature = signature,
                        cityKey = key
                    )
                )
            }
        }

        if (settings.severeWeatherEnabled) {
            val upcoming = ForecastSelector.next24Hours(forecast)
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
                val eventKey = worst.time.take(13)
                val signature = "severe:$key:$eventKey"
                val record = recordFor(state, rain = false, key = key)
                if (!isSuppressed(record, signature, eventKey, now, SEVERE_COOLDOWN_MS)) {
                    alerts.add(
                        WeatherAlert(
                            kind = AlertKind.SEVERE,
                            title = "Şiddetli hava uyarısı: $cityName",
                            body = severeBody(cityName, worst),
                            signature = signature,
                            cityKey = key
                        )
                    )
                }
            }
        }
        return alerts
    }

    /** Şehir anahtarı: kayıtlı şehirde kararlı `cityId`, yoksa şehir adı. */
    private fun cityKey(cityId: String?, cityName: String): String =
        cityId?.trim()?.takeIf { it.isNotEmpty() }
            ?: cityName.trim().takeIf { it.isNotEmpty() }
            ?: "bilinmeyen"

    /**
     * Şehrin son uyarı kaydını döner. Eski sürümden kalan tek kayıt (şehir bilgisi yok)
     * yalnız hiç şehir bazlı kayıt yokken uygulanır; böylece yükseltme sonrası bir kez
     * spam koruması korunur, sonra şehirler birbirini susturmaz.
     */
    private fun recordFor(state: AlertState, rain: Boolean, key: String): AlertRecord? {
        val map = if (rain) state.rainByCity else state.severeByCity
        map[key]?.let { return it }
        if (state.rainByCity.isEmpty() && state.severeByCity.isEmpty()) {
            val at = if (rain) state.lastRainAt else state.lastSevereAt
            val signature = if (rain) state.lastRainSignature else state.lastSevereSignature
            if (at > 0L || signature != null) return AlertRecord(at, signature)
        }
        return null
    }

    /**
     * Aynı olay imzası (şehir dahil) veya şehrin kendi bekleme süresi dolmadıysa uyarıyı susturur.
     * Eski imza biçimi (`tür:olay`) yalnız olay anahtarı üzerinden eşleştirilir.
     */
    private fun isSuppressed(
        record: AlertRecord?,
        signature: String,
        eventKey: String,
        now: Long,
        cooldownMs: Long
    ): Boolean {
        if (record == null) return false
        val stored = record.signature
        val sameEvent = stored == signature ||
            (stored != null && eventKeyOfSignature(stored) == eventKey)
        if (sameEvent) return true
        return CacheFreshness.ageMs(record.at, now) < cooldownMs
    }

    private fun eventKeyOfSignature(signature: String): String = signature.substringAfterLast(':')

    /** `tür:şehir:olay` biçimindeki yeni imzadan şehir anahtarını çıkarır; eski biçimde `null`. */
    private fun cityKeyOfSignature(signature: String): String? {
        val body = signature.substringAfter(':', missingDelimiterValue = "")
        if (!body.contains(':')) return null
        return body.substringBeforeLast(':').takeIf { it.isNotBlank() }
    }

    /** Eşik altı / 0 mm için `null` döner; böylece bildirimde "0,0 mm" görünmez. */
    private fun formatAlertPrecip(mm: Double?): String? {
        if (mm == null || !mm.isFinite() || mm <= 0.0) return null
        val text = Units.formatPrecip(mm)
        if (text == "0,0 mm" || text == "—") return null
        return text
    }

    /**
     * Yağış uyarısı gövdesi: 2 saatlik pencere özeti, başlangıç saati, en yoğun an/şiddet
     * ve yalnız gerçek olasılık alanı varsa yüzde. Saatlik fallback açıkça belirtilir.
     */
    private fun rainAlertBody(signal: RainSignal): String {
        // Zamanlama minutely_15'ten geliyorsa "saatlik tahmine göre" denmez; yalnız
        // olasılık saatlikten geldiyse yüzdenin yanında kaynak belirtilir.
        val hourlyTiming = signal.source == RainSignalSource.HOURLY
        val hourlyProbability = signal.probabilitySource == RainProbabilitySource.HOURLY
        val startClock = clockOrNull(signal.startTime)
        val peakClock = clockOrNull(signal.peakTime)
        val peakType = signal.peakWeatherCode?.let { RainSignal.rainTypeFor(it) }
        val mainType = signal.rainType.takeIf { it != "yağış" } ?: peakType ?: "yağış"
        val peakTypeDiffers = peakType != null && peakType != mainType && peakType != "yağış"
        val peakMmText = formatAlertPrecip(signal.peakPrecipitationMm)
        return buildString {
            if (hourlyTiming) append("Saatlik tahmine göre önümüzdeki ") else append("Önümüzdeki ")
            append(RAIN_WINDOW_HOURS).append(" saatte ")
            append(mainType).append(" bekleniyor")
            if (startClock != null) {
                if (hourlyTiming) {
                    append(" (başlangıç ").append(startClock).append(")")
                } else {
                    append(" (").append(startClock).append(" civarı başlıyor)")
                }
            }
            append(".")
            if (peakClock != null && (peakMmText != null || peakTypeDiffers)) {
                append(" En yoğun ").append(if (hourlyTiming) "saat " else "15 dakika ").append(peakClock)
                val details = listOfNotNull(peakType.takeIf { peakTypeDiffers }, peakMmText)
                if (details.isNotEmpty()) append(": ").append(details.joinToString(", "))
                append(".")
            } else if (peakMmText != null) {
                append(" En yoğun ").append(if (hourlyTiming) "saatte" else "15 dakikada")
                append(" ").append(peakMmText).append(".")
            }
            signal.probabilityPercent?.let { probability ->
                append(" Olasılık %").append(probability)
                if (!hourlyTiming && hourlyProbability) {
                    append(" (saatlik tahmin)")
                }
                append(".")
            }
        }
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

    private fun severeBody(cityName: String, candidate: SevereCandidate): String {
        val clock = clockOrNull(candidate.time)
        return buildString {
            append(cityName).append(" için önümüzdeki ").append(SEVERE_LOOKAHEAD_HOURS).append(" saatte ")
            append(severeDetail(candidate))
            if (clock != null) append(" En yoğun an ").append(clock).append(" civarı.")
        }
    }

    private fun severeDetail(candidate: SevereCandidate): String = when (candidate.kind) {
        SevereKind.THUNDERSTORM -> "gök gürültülü fırtına bekleniyor."
        SevereKind.FREEZING_RAIN -> "donan yağmur bekleniyor."
        SevereKind.HEAVY_SNOW -> "yoğun kar yağışı bekleniyor."
        SevereKind.HEAVY_RAIN -> {
            val mmText = formatAlertPrecip(candidate.precipitationMm)
            if (mmText != null) "kuvvetli yağış bekleniyor ($mmText)." else "kuvvetli yağış bekleniyor."
        }
        SevereKind.WIND -> "kuvvetli rüzgâr hamlesi bekleniyor."
    }

    fun advanceState(state: AlertState, alerts: List<WeatherAlert>, now: Long): AlertState {
        var next = state
        for (alert in alerts) {
            val key = alert.cityKey ?: cityKeyOfSignature(alert.signature)
            val record = AlertRecord(at = now, signature = alert.signature)
            next = when (alert.kind) {
                AlertKind.RAIN -> next.copy(
                    lastRainAt = now,
                    lastRainSignature = alert.signature,
                    rainByCity = if (key != null) next.rainByCity + (key to record) else next.rainByCity
                )
                AlertKind.SEVERE -> next.copy(
                    lastSevereAt = now,
                    lastSevereSignature = alert.signature,
                    severeByCity = if (key != null) next.severeByCity + (key to record) else next.severeByCity
                )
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
        cityName: String,
        cityId: String? = null
    ): AlertEvaluation {
        val signals = collectSignals(forecast, airQuality, settings, now, cityName)
        val alerts = evaluate(forecast, settings, state, now, cityName, cityId)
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
            pollen = detectPollen(airQuality, anchor, stale),
            uv = detectUv(forecast, stale, offset)
        )
    }

    /**
     * Öncelik sırası: fırtına → yakın yağış → don/kırağı → kötü AQI → belirgin polen → yüksek UV.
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
            signals.pollen?.takeIf { !it.isStale }?.let { add(pollenBanner(it)) }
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
        return AirQualitySignal(
            europeanAqi = aqi,
            time = time,
            isStale = forecastStale || isAirQualityTimeStale(airQuality, anchor)
        )
    }

    /** Hava kalitesi zamanı `current.time`'a göre [AQI_MAX_AGE_HOURS] saatten eski mi? */
    private fun isAirQualityTimeStale(airQuality: AirQuality, anchor: LocalDateTime?): Boolean {
        val signalTime = parseLocalTime(airQuality.time.takeIf { it.isNotBlank() })
        return if (signalTime != null && anchor != null) {
            Duration.between(signalTime, anchor).toMinutes() > AQI_MAX_AGE_HOURS * 60L
        } else {
            false
        }
    }

    /**
     * Belirgin polen: çimen/huş/ambrosya ≥ [HIGH_POLLEN_THRESHOLD], diğer türler
     * ≥ [POLLEN_THRESHOLD] tane/m³ ise sinyal üretir. AQI düşük olsa da çalışır;
     * AQI verisi gibi bayat/yaşlıysa [PollenSignal.isStale] ile elenir.
     */
    private fun detectPollen(
        airQuality: AirQuality?,
        anchor: LocalDateTime?,
        forecastStale: Boolean
    ): PollenSignal? {
        if (airQuality == null) return null
        val readings = buildList {
            fun consider(name: String, value: Double?, threshold: Double) {
                if (value != null && value.isFinite() && value >= threshold) {
                    add(PollenReading(name, value))
                }
            }
            consider("Kızılağaç", airQuality.alderPollen, POLLEN_THRESHOLD)
            consider("Huş", airQuality.birchPollen, HIGH_POLLEN_THRESHOLD)
            consider("Çimen", airQuality.grassPollen, HIGH_POLLEN_THRESHOLD)
            consider("Pelin", airQuality.mugwortPollen, POLLEN_THRESHOLD)
            consider("Zeytin", airQuality.olivePollen, POLLEN_THRESHOLD)
            consider("Ambrosya", airQuality.ragweedPollen, HIGH_POLLEN_THRESHOLD)
        }.sortedWith(compareByDescending<PollenReading> { it.value }.thenBy { it.name })
        if (readings.isEmpty()) return null
        return PollenSignal(
            readings = readings,
            time = airQuality.time.takeIf { it.isNotBlank() },
            isStale = forecastStale || isAirQualityTimeStale(airQuality, anchor)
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

    private fun pollenBanner(signal: PollenSignal): WeatherBannerSignal {
        // En yüksek 3 tür yeterli; erişilebilirlik metni tek cümlede kalsın.
        val top = signal.readings.take(3)
        val summary = top.joinToString(", ") { "${it.name} ${Units.formatNumber(it.value, 0)}" } +
            " tane/m³"
        return WeatherBannerSignal(
            kind = WeatherBannerKind.POLLEN,
            icon = WeatherBannerIcon.AIR_QUALITY,
            level = BannerLevel.MODERATE,
            priority = 15,
            text = "Polen yüksek",
            accessibilityText = "Polen seviyesi yüksek: $summary. " +
                "Hassas bireyler dışarıda dikkatli olsun.",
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
