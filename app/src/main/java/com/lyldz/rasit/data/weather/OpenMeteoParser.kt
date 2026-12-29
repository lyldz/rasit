package com.lyldz.rasit.data.weather

import com.lyldz.rasit.data.model.AirQuality
import com.lyldz.rasit.data.model.CurrentWeather
import com.lyldz.rasit.data.model.DailyPoint
import com.lyldz.rasit.data.model.Forecast
import com.lyldz.rasit.data.model.HourlyPoint
import com.lyldz.rasit.data.model.RadarFrame
import com.lyldz.rasit.data.model.WeatherError
import com.lyldz.rasit.data.model.WeatherException
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI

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
                time = currentObj.optString("time", ""),
                temperatureC = currentObj.requireDouble("temperature_2m"),
                apparentTemperatureC = currentObj.optDoubleOrNull("apparent_temperature")
                    ?: currentObj.requireDouble("temperature_2m"),
                humidityPercent = currentObj.optIntOrNull("relative_humidity_2m"),
                precipitationMm = currentObj.optDoubleOrNull("precipitation") ?: 0.0,
                weatherCode = currentObj.optIntOrNull("weather_code") ?: 0,
                cloudCoverPercent = currentObj.optIntOrNull("cloud_cover"),
                pressureHpa = currentObj.optDoubleOrNull("pressure_msl"),
                windSpeedKmh = currentObj.optDoubleOrNull("wind_speed_10m") ?: 0.0,
                windGustsKmh = currentObj.optDoubleOrNull("wind_gusts_10m"),
                windDirectionDeg = currentObj.optIntOrNull("wind_direction_10m"),
                isDay = currentObj.optIntOrNull("is_day")?.let { it == 1 } ?: true,
                dewPointC = currentObj.optDoubleOrNull("dew_point_2m")
            )
            return Forecast(
                timezone = root.optString("timezone", "Europe/Istanbul"),
                utcOffsetSeconds = root.optInt("utc_offset_seconds", 0),
                fetchedAt = fetchedAt,
                latitude = root.optDouble("latitude", 0.0).takeUnless { it.isNaN() } ?: 0.0,
                longitude = root.optDouble("longitude", 0.0).takeUnless { it.isNaN() } ?: 0.0,
                current = current,
                hourly = parseHourly(root.optJSONObject("hourly")),
                daily = parseDaily(root.optJSONObject("daily"))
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
                time = current.optString("time", ""),
                europeanAqi = current.optIntOrNull("european_aqi"),
                pm25 = current.optDoubleOrNull("pm2_5"),
                pm10 = current.optDoubleOrNull("pm10"),
                ozone = current.optDoubleOrNull("ozone"),
                nitrogenDioxide = current.optDoubleOrNull("nitrogen_dioxide"),
                alderPollen = current.optDoubleOrNull("alder_pollen"),
                birchPollen = current.optDoubleOrNull("birch_pollen"),
                grassPollen = current.optDoubleOrNull("grass_pollen"),
                mugwortPollen = current.optDoubleOrNull("mugwort_pollen"),
                olivePollen = current.optDoubleOrNull("olive_pollen"),
                ragweedPollen = current.optDoubleOrNull("ragweed_pollen")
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
        val probs = hourly.optJSONArray("precipitation_probability")
        val precips = hourly.optJSONArray("precipitation")
        val codes = hourly.optJSONArray("weather_code")
        val uvs = hourly.optJSONArray("uv_index")
        val humidity = hourly.optJSONArray("relative_humidity_2m")
        val winds = hourly.optJSONArray("wind_speed_10m")
        val gusts = hourly.optJSONArray("wind_gusts_10m")
        val dayFlags = hourly.optJSONArray("is_day")
        val result = ArrayList<HourlyPoint>(times.length())
        for (i in 0 until times.length()) {
            val time = times.optString(i, "")
            if (time.isBlank()) continue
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
                    isDay = dayFlags.intAt(i)?.let { it == 1 } ?: true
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
            val date = dates.optString(i, "")
            if (date.isBlank()) continue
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

    private fun JSONObject.requireDouble(key: String): Double =
        optDoubleOrNull(key) ?: throw WeatherException(WeatherError.Parse)

    private fun JSONObject.optDoubleOrNull(key: String): Double? {
        if (!has(key) || isNull(key)) return null
        val value = optDouble(key, Double.NaN)
        return if (value.isNaN()) null else value
    }

    private fun JSONObject.optIntOrNull(key: String): Int? {
        if (!has(key) || isNull(key)) return null
        val value = optInt(key, Int.MIN_VALUE)
        return if (value == Int.MIN_VALUE) null else value
    }

    private fun JSONArray?.doubleAt(index: Int): Double? {
        val array = this ?: return null
        if (index >= array.length() || array.isNull(index)) return null
        val value = array.optDouble(index, Double.NaN)
        return if (value.isNaN()) null else value
    }

    private fun JSONArray?.intAt(index: Int): Int? {
        val array = this ?: return null
        if (index >= array.length() || array.isNull(index)) return null
        val value = array.optInt(index, Int.MIN_VALUE)
        return if (value == Int.MIN_VALUE) null else value
    }

    private fun JSONArray?.stringAt(index: Int): String? {
        val array = this ?: return null
        if (index >= array.length() || array.isNull(index)) return null
        return array.optString(index).takeIf { it.isNotBlank() }
    }
}

object ForecastSelector {
    fun currentHourIso(forecast: Forecast): String {
        val time = forecast.current.time
        return if (time.length >= 13) time.substring(0, 13) + ":00" else time
    }

    /** Mevcut saatten başlayarak en fazla 24 saatlik dilim. */
    fun next24Hours(forecast: Forecast): List<HourlyPoint> {
        if (forecast.hourly.isEmpty()) return emptyList()
        val start = currentHourIso(forecast)
        val index = forecast.hourly.indexOfFirst { it.time >= start }
        val from = if (index < 0) 0 else index
        return forecast.hourly.drop(from).take(24)
    }

    fun currentHour(forecast: Forecast): HourlyPoint? = next24Hours(forecast).firstOrNull()

    fun today(forecast: Forecast): DailyPoint? = forecast.daily.firstOrNull()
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
        val rawHost = root.optString("host", "").trim()
        val host = if (rawHost.isBlank()) DEFAULT_HOST
        else normalizeHost(rawHost) ?: throw WeatherException(WeatherError.Parse)
        val generated = root.optLong("generated", 0L)
        val past = root.optJSONObject("radar")?.optJSONArray("past") ?: return emptyList()
        val frames = ArrayList<RadarFrame>(past.length())
        for (i in 0 until past.length()) {
            val item = past.optJSONObject(i) ?: continue
            val time = item.optLong("time", 0L)
            val path = item.optString("path", "")
            if (time <= 0L || !RADAR_PATH.matches(path)) continue
            if (generated > 0L && generated - time > TWO_HOURS_SECONDS + WINDOW_TOLERANCE_SECONDS) continue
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
