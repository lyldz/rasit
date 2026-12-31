package com.lyldz.rasit.data.weather

import com.lyldz.rasit.data.model.AirQuality
import com.lyldz.rasit.data.model.CitySummary
import com.lyldz.rasit.data.model.CurrentWeather
import com.lyldz.rasit.data.model.DailyPoint
import com.lyldz.rasit.data.model.Forecast
import com.lyldz.rasit.data.model.HourlyPoint
import com.lyldz.rasit.data.model.Minutely15Point
import com.lyldz.rasit.data.model.RadarFrame
import com.lyldz.rasit.data.model.WeatherError
import com.lyldz.rasit.data.model.WeatherException
import com.lyldz.rasit.util.optStrictDoubleOrNull
import com.lyldz.rasit.util.optStrictIntOrNull
import com.lyldz.rasit.util.optStrictLongOrNull
import com.lyldz.rasit.util.optStringOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Open-Meteo `/v1/forecast`, `/v1/air-quality` ve RainViewer yanıtlarını
 * Android'den bağımsız, saf Kotlin/org.json ile ayrıştırır.
 */
object OpenMeteoParser {

    fun parseForecast(json: String, fetchedAt: Long): Forecast {
        try {
            val root = JSONObject(json)
            if (root.optBoolean("error", false)) {
                throw WeatherException(WeatherError.Server(400))
            }
            val currentObj = root.optJSONObject("current") ?: throw WeatherException(WeatherError.Parse)
            val current = CurrentWeather(
                time = currentObj.optStringOrNull("time") ?: "",
                temperatureC = currentObj.requireDouble("temperature_2m"),
                apparentTemperatureC = currentObj.doubleOrNull("apparent_temperature")
                    ?: currentObj.requireDouble("temperature_2m"),
                humidityPercent = currentObj.intOrNull("relative_humidity_2m"),
                precipitationMm = currentObj.doubleOrNull("precipitation") ?: 0.0,
                weatherCode = currentObj.intOrNull("weather_code") ?: 0,
                cloudCoverPercent = currentObj.intOrNull("cloud_cover"),
                pressureHpa = currentObj.doubleOrNull("pressure_msl"),
                windSpeedKmh = currentObj.doubleOrNull("wind_speed_10m") ?: 0.0,
                windGustsKmh = currentObj.doubleOrNull("wind_gusts_10m"),
                windDirectionDeg = currentObj.intOrNull("wind_direction_10m"),
                isDay = currentObj.intOrNull("is_day")?.let { it == 1 } ?: true,
                dewPointC = currentObj.doubleOrNull("dew_point_2m")
            )
            return Forecast(
                timezone = root.optStringOrNull("timezone") ?: "Europe/Istanbul",
                utcOffsetSeconds = root.optStrictIntOrNull("utc_offset_seconds") ?: 0,
                fetchedAt = fetchedAt,
                latitude = root.optStrictDoubleOrNull("latitude") ?: 0.0,
                longitude = root.optStrictDoubleOrNull("longitude") ?: 0.0,
                current = current,
                hourly = parseHourly(root.optJSONObject("hourly")),
                daily = parseDaily(root.optJSONObject("daily")),
                minutely15 = parseMinutely15(root.optJSONObject("minutely_15"), current.time)
            )
        } catch (e: WeatherException) {
            throw e
        } catch (_: Exception) {
            throw WeatherException(WeatherError.Parse)
        }
    }

    fun parseAirQuality(json: String): AirQuality {
        try {
            val root = JSONObject(json)
            if (root.optBoolean("error", false)) {
                throw WeatherException(WeatherError.Server(400))
            }
            val current = root.optJSONObject("current") ?: throw WeatherException(WeatherError.Parse)
            return AirQuality(
                time = current.optStringOrNull("time") ?: "",
                europeanAqi = current.intOrNull("european_aqi"),
                pm25 = current.doubleOrNull("pm2_5"),
                pm10 = current.doubleOrNull("pm10"),
                ozone = current.doubleOrNull("ozone"),
                nitrogenDioxide = current.doubleOrNull("nitrogen_dioxide"),
                alderPollen = current.doubleOrNull("alder_pollen"),
                birchPollen = current.doubleOrNull("birch_pollen"),
                grassPollen = current.doubleOrNull("grass_pollen"),
                mugwortPollen = current.doubleOrNull("mugwort_pollen"),
                olivePollen = current.doubleOrNull("olive_pollen"),
                ragweedPollen = current.doubleOrNull("ragweed_pollen")
            )
        } catch (e: WeatherException) {
            throw e
        } catch (_: Exception) {
            throw WeatherException(WeatherError.Parse)
        }
    }

    private fun parseHourly(hourly: JSONObject?): List<HourlyPoint> {
        if (hourly == null) return emptyList()
        val times = hourly.optJSONArray("time") ?: return emptyList()
        val temps = hourly.optJSONArray("temperature_2m")
        val apparents = hourly.optJSONArray("apparent_temperature")
        val probs = hourly.optJSONArray("precipitation_probability")
        val precips = hourly.optJSONArray("precipitation")
        val codes = hourly.optJSONArray("weather_code")
        val uvs = hourly.optJSONArray("uv_index")
        val humidity = hourly.optJSONArray("relative_humidity_2m")
        val winds = hourly.optJSONArray("wind_speed_10m")
        val gusts = hourly.optJSONArray("wind_gusts_10m")
        val dayFlags = hourly.optJSONArray("is_day")
        val pressures = hourly.optJSONArray("pressure_msl")
        val result = ArrayList<HourlyPoint>(times.length())
        for (i in 0 until times.length()) {
            val time = times.optStringOrNull(i)?.takeIf { it.isNotBlank() } ?: continue
            val temperature = temps.doubleAt(i)
            val weatherCode = codes.intAt(i)
            // Kısmi model yanıtlarında (ör. ICON kuyruğu) yalnız olasılık/is_day kalan
            // saatleri tahmin satırı olarak gösterme.
            if (temperature == null && weatherCode == null) continue
            result.add(
                HourlyPoint(
                    time = time,
                    temperatureC = temperature,
                    precipitationProbability = probs.intAt(i),
                    precipitationMm = precips.doubleAt(i),
                    weatherCode = weatherCode,
                    uvIndex = uvs.doubleAt(i),
                    humidityPercent = humidity.intAt(i),
                    windSpeedKmh = winds.doubleAt(i),
                    windGustsKmh = gusts.doubleAt(i),
                    isDay = dayFlags.intAt(i)?.let { it == 1 } ?: true,
                    pressureHpa = pressures.doubleAt(i),
                    apparentTemperatureC = apparents.doubleAt(i)
                )
            )
        }
        return result
    }

    private fun parseDaily(daily: JSONObject?): List<DailyPoint> {
        if (daily == null) return emptyList()
        val dates = daily.optJSONArray("time") ?: return emptyList()
        val codes = daily.optJSONArray("weather_code")
        val maxTemps = daily.optJSONArray("temperature_2m_max")
        val minTemps = daily.optJSONArray("temperature_2m_min")
        val precipSums = daily.optJSONArray("precipitation_sum")
        val precipProbs = daily.optJSONArray("precipitation_probability_max")
        val sunrises = daily.optJSONArray("sunrise")
        val sunsets = daily.optJSONArray("sunset")
        val uvMax = daily.optJSONArray("uv_index_max")
        val windMax = daily.optJSONArray("wind_speed_10m_max")
        val gustMax = daily.optJSONArray("wind_gusts_10m_max")
        val result = ArrayList<DailyPoint>(dates.length())
        for (i in 0 until dates.length()) {
            val date = dates.optStringOrNull(i)?.takeIf { it.isNotBlank() } ?: continue
            val weatherCode = codes.intAt(i)
            val maxTemp = maxTemps.doubleAt(i)
            val minTemp = minTemps.doubleAt(i)
            // Modelin kapsamadığı kuyruk günleri (tarih ve gün doğumu dolu olsa bile
            // sıcaklık/hava kodu boş) "Bilinmiyor / — / —" satırına dönüşmesin.
            if (maxTemp == null && minTemp == null && weatherCode == null) continue
            result.add(
                DailyPoint(
                    date = date,
                    weatherCode = weatherCode,
                    tempMaxC = maxTemp,
                    tempMinC = minTemp,
                    precipitationSumMm = precipSums.doubleAt(i),
                    precipitationProbabilityMax = precipProbs.intAt(i),
                    sunrise = sunrises.stringAt(i),
                    sunset = sunsets.stringAt(i),
                    uvIndexMax = uvMax.doubleAt(i),
                    windMaxKmh = windMax.doubleAt(i),
                    windGustsMaxKmh = gustMax.doubleAt(i)
                )
            )
        }
        return result
    }

    /**
     * `minutely_15` bloğunu güvenli ayrıştırır. Blok yoksa/bozuksa `null` döner (veri yok);
     * blok varsa kısa dizi, null, non-finite veya aralık dışı değerler nokta bazında temizlenir
     * ve saatlik/günlük tahmini asla etkilemez.
     *
     * `past_days=1` yanıtı dün 00:00'dan başlayabildiği için [anchorTime] (`current.time`)
     * öncesindeki geçmiş noktalar atılır ve yalnız ilk
     * [Minutely15Point.MAX_STORED_POINTS] (48 saat) nokta saklanır; böylece önbellek/CPU
     * 1056 noktalı yanıtlarla şişmez. Tüketiciler zaten `current.time`'dan ileriye bakıyordu.
     */
    private fun parseMinutely15(minutely: JSONObject?, anchorTime: String?): List<Minutely15Point>? {
        if (minutely == null) return null
        return try {
            val times = minutely.optJSONArray("time") ?: return null
            val precips = minutely.optJSONArray("precipitation")
            val probs = minutely.optJSONArray("precipitation_probability")
            val codes = minutely.optJSONArray("weather_code")
            val anchor = anchorTime?.trim()?.takeIf { it.isNotBlank() }?.let(::parseLocalDateTime)
            val result = ArrayList<Minutely15Point>(minOf(times.length(), Minutely15Point.MAX_STORED_POINTS))
            for (i in 0 until times.length()) {
                if (result.size >= Minutely15Point.MAX_STORED_POINTS) break
                val rawTime = times.optStringOrNull(i)?.trim()?.takeIf { it.isNotBlank() } ?: continue
                if (anchor != null) {
                    // Geçmiş noktalar (past_days=1) hiçbir tüketici tarafından kullanılmaz.
                    val time = parseLocalDateTime(rawTime) ?: continue
                    if (time.isBefore(anchor)) continue
                }
                val mm = precips.doubleAt(i)?.takeIf { it >= 0.0 }
                val probability = probs.intAt(i)?.takeIf { it in 0..100 }
                val code = codes.intAt(i)?.takeIf { it in 0..99 }
                val point = Minutely15Point(
                    time = rawTime,
                    precipitationMm = mm,
                    precipitationProbability = probability,
                    weatherCode = code
                ).sanitized() ?: continue
                result.add(point)
            }
            result
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Şehirler listesi batch yanıtını (`/v1/forecast` çoklu koordinat) sıra bazlı
     * [CitySummary] listesine çevirir.
     *
     * - Yanıt JSON dizisi ya da (tek şehirde) tekil nesne olabilir.
     * - İstenen sırayla eşlenir; eksik/nesne olmayan öğe `null` olur.
     * - Alan bazında eksik/geçersiz değerler `null`'a indirgenir; öğe yine döner.
     * - `error:true` → [WeatherError.Server] (400); bozuk JSON → [WeatherError.Parse].
     * - `current.time`/`daily.time` tarih doğrulaması yapılmaz; sıra ve uzunluk esastır.
     */
    fun parseCitySummaries(json: String, fetchedAt: Long, expectedCount: Int): List<CitySummary?> {
        if (expectedCount <= 0) return emptyList()
        try {
            val trimmed = json.trimStart()
            if (trimmed.startsWith("[")) {
                val array = try {
                    JSONArray(json)
                } catch (_: Exception) {
                    throw WeatherException(WeatherError.Parse)
                }
                return List(expectedCount) { index ->
                    if (index >= array.length()) {
                        null
                    } else {
                        parseCitySummaryItem(array.optJSONObject(index), fetchedAt)
                    }
                }
            }
            val root = try {
                JSONObject(json)
            } catch (_: Exception) {
                throw WeatherException(WeatherError.Parse)
            }
            if (root.optBoolean("error", false)) {
                throw WeatherException(WeatherError.Server(400))
            }
            // Tekil nesne yalnız tek şehir için güvenle eşlenebilir; birden fazla şehir
            // istendiğinde sunucu dizi döndürmeliydi (sıra eşlemesi güvenli değil).
            if (expectedCount != 1) throw WeatherException(WeatherError.Parse)
            return listOf(parseCitySummaryItem(root, fetchedAt))
        } catch (e: WeatherException) {
            throw e
        } catch (_: Exception) {
            throw WeatherException(WeatherError.Parse)
        }
    }

    private fun parseCitySummaryItem(item: JSONObject?, fetchedAt: Long): CitySummary? {
        if (item == null) return null
        if (item.optBoolean("error", false)) {
            throw WeatherException(WeatherError.Server(400))
        }
        val current = item.optJSONObject("current")
        val daily = item.optJSONObject("daily")
        val weatherCode = current?.optStrictIntOrNull("weather_code")?.takeIf { it in 0..99 }
        val isDay = when (current?.optStrictIntOrNull("is_day")) {
            0 -> false
            1 -> true
            else -> true
        }
        return CitySummary(
            temperatureC = current?.optStrictDoubleOrNull("temperature_2m"),
            weatherCode = weatherCode,
            isDay = isDay,
            tempMaxC = daily?.optJSONArray("temperature_2m_max")?.optStrictDoubleOrNull(0),
            tempMinC = daily?.optJSONArray("temperature_2m_min")?.optStrictDoubleOrNull(0),
            precipitationProbabilityMax = daily
                ?.optJSONArray("precipitation_probability_max")
                ?.optStrictIntOrNull(0)
                ?.takeIf { it in 0..100 },
            fetchedAt = fetchedAt
        )
    }

    private fun parseLocalDateTime(raw: String): LocalDateTime? = runCatching {
        LocalDateTime.parse(raw.trim(), DateTimeFormatter.ISO_LOCAL_DATE_TIME)
    }.getOrNull()

    private fun JSONObject.requireDouble(key: String): Double =
        doubleOrNull(key) ?: throw WeatherException(WeatherError.Parse)

    private fun JSONObject.doubleOrNull(key: String): Double? = optStrictDoubleOrNull(key)

    private fun JSONObject.intOrNull(key: String): Int? = optStrictIntOrNull(key)

    private fun JSONArray?.doubleAt(index: Int): Double? = this?.optStrictDoubleOrNull(index)

    private fun JSONArray?.intAt(index: Int): Int? = this?.optStrictIntOrNull(index)

    private fun JSONArray?.stringAt(index: Int): String? =
        this?.optStringOrNull(index)?.takeIf { it.isNotBlank() }
}

object ForecastSelector {
    fun currentHourIso(forecast: Forecast): String {
        val time = forecast.current.time
        return if (time.length >= 13) time.substring(0, 13) + ":00" else time
    }

    /** Mevcut saatten başlayarak en fazla 24 saatlik dilim; geçmiş saatler gelecek sayılmaz. */
    fun next24Hours(forecast: Forecast): List<HourlyPoint> {
        if (forecast.hourly.isEmpty()) return emptyList()
        val start = currentHourIso(forecast)
        if (start.isBlank()) return emptyList()
        val index = forecast.hourly.indexOfFirst { it.time >= start }
        if (index < 0) return emptyList()
        return forecast.hourly.drop(index).take(24)
    }

    fun currentHour(forecast: Forecast): HourlyPoint? = next24Hours(forecast).firstOrNull()

    fun today(forecast: Forecast): DailyPoint? {
        val currentDate = forecast.current.time.take(10)
        if (currentDate.isBlank()) return forecast.daily.firstOrNull()
        return forecast.daily.firstOrNull { it.date == currentDate }
            ?: forecast.daily.firstOrNull { it.date >= currentDate }
    }

    /**
     * Bugünden (dahil) itibaren en fazla [limit] gün. `past_days=1` ile gelen dünkü
     * günü listeden çıkarır; gün etiketleri ("Bugün"/"Yarın") böylece doğru kalır.
     */
    fun upcomingDays(forecast: Forecast, limit: Int = 10): List<DailyPoint> {
        if (limit <= 0) return emptyList()
        val currentDate = forecast.current.time.take(10)
        if (currentDate.isBlank()) return forecast.daily.take(limit)
        return forecast.daily.filter { it.date >= currentDate }.take(limit)
    }

    /**
     * Bugünden bir önceki takvim günü ("dün"). Eski önbelleklerde veya veri yoksa `null`
     * döner; daha eski bir güne düşülmez ("Dün yoksa gizli" davranışı).
     */
    fun yesterday(forecast: Forecast): DailyPoint? {
        val currentDate = forecast.current.time.take(10)
        if (currentDate.isBlank()) return null
        val yesterday = runCatching { LocalDate.parse(currentDate).minusDays(1).toString() }.getOrNull()
            ?: return null
        return forecast.daily.firstOrNull { it.date == yesterday }
    }
}

object RainViewerParser {
    private const val TWO_HOURS_SECONDS = 2L * 60 * 60
    private const val WINDOW_TOLERANCE_SECONDS = 15L * 60
    private const val DEFAULT_HOST = "https://tilecache.rainviewer.com"
    private val ALLOWED_HOSTS = setOf("tilecache.rainviewer.com")
    private val RADAR_PATH = Regex("^/v2/radar/[A-Za-z0-9_-]+$")

    private fun normalizeHost(raw: String): String? = runCatching {
        val uri = URI(raw.trim().trimEnd('/'))
        val schemeOk = uri.scheme.equals("https", ignoreCase = true)
        val host = uri.host?.lowercase()
        val hostOk = host in ALLOWED_HOSTS
        val portOk = uri.port == -1 || uri.port == 443
        val clean = uri.rawUserInfo == null &&
            uri.rawQuery == null &&
            uri.rawFragment == null &&
            (uri.rawPath.isNullOrEmpty() || uri.rawPath == "/")
        if (schemeOk && hostOk && portOk && clean) "https://$host" else null
    }.getOrNull()

    fun parse(
        json: String,
        maxZoom: Int = 7,
        colorScheme: Int = 2,
        tileSize: Int = 256,
        options: String = "1_1"
    ): List<RadarFrame> {
        val root = try {
            JSONObject(json)
        } catch (_: Exception) {
            throw WeatherException(WeatherError.Parse)
        }
        val rawHost = root.optStringOrNull("host")?.trim().orEmpty()
        val host = if (rawHost.isBlank()) DEFAULT_HOST
        else normalizeHost(rawHost) ?: throw WeatherException(WeatherError.Parse)
        val generated = root.optStrictLongOrNull("generated") ?: 0L
        val past = root.optJSONObject("radar")?.optJSONArray("past") ?: return emptyList()
        val frames = ArrayList<RadarFrame>(past.length())
        for (i in 0 until past.length()) {
            val item = past.optJSONObject(i) ?: continue
            val time = item.optStrictLongOrNull("time") ?: 0L
            val path = item.optStringOrNull("path").orEmpty()
            if (time <= 0L || !RADAR_PATH.matches(path)) continue
            if (runCatching { Instant.ofEpochSecond(time) }.isFailure) continue
            if (generated > 0L) {
                if (time - generated > WINDOW_TOLERANCE_SECONDS) continue
                if (generated - time > TWO_HOURS_SECONDS + WINDOW_TOLERANCE_SECONDS) continue
            }
            frames.add(
                RadarFrame(
                    timeSeconds = time,
                    path = path,
                    host = host,
                    size = tileSize,
                    color = colorScheme,
                    options = options,
                    maxZoom = maxZoom.coerceIn(1, 7)
                )
            )
        }
        frames.sortBy { it.timeSeconds }
        return frames
    }
}
