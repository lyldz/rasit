package com.lyldz.rasit.data.cache

import com.lyldz.rasit.data.model.AirQuality
import com.lyldz.rasit.data.model.CachedWeather
import com.lyldz.rasit.data.model.CurrentWeather
import com.lyldz.rasit.data.model.DailyPoint
import com.lyldz.rasit.data.model.Forecast
import com.lyldz.rasit.data.model.HourlyPoint
import org.json.JSONArray
import org.json.JSONObject

/** Önbellekteki hava durumu anlık görüntüsünün JSON kodlaması. */
object WeatherCacheCodec {
    private const val VERSION = 1

    fun encode(cached: CachedWeather): String {
        val root = JSONObject()
        root.put("v", VERSION)
        root.put("fetchedAt", cached.fetchedAt)
        root.put("airQualityFailed", cached.airQualityFailed)
        root.put("forecast", encodeForecast(cached.forecast))
        cached.airQuality?.let { root.put("airQuality", encodeAirQuality(it)) }
        return root.toString()
    }

    fun decode(raw: String?): CachedWeather? {
        if (raw.isNullOrBlank()) return null
        return try {
            val root = JSONObject(raw)
            val forecastObj = root.optJSONObject("forecast") ?: return null
            val forecast = decodeForecast(forecastObj) ?: return null
            val air = root.optJSONObject("airQuality")?.let { decodeAirQuality(it) }
            CachedWeather(
                forecast = forecast,
                airQuality = air,
                fetchedAt = root.optLong("fetchedAt", forecast.fetchedAt),
                airQualityFailed = root.optBoolean("airQualityFailed", false)
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun encodeForecast(f: Forecast): JSONObject = JSONObject().apply {
        put("timezone", f.timezone)
        put("utcOffsetSeconds", f.utcOffsetSeconds)
        put("fetchedAt", f.fetchedAt)
        put("latitude", f.latitude)
        put("longitude", f.longitude)
        put("current", JSONObject().apply {
            put("time", f.current.time)
            put("temperatureC", f.current.temperatureC)
            put("apparentTemperatureC", f.current.apparentTemperatureC)
            putN("humidityPercent", f.current.humidityPercent)
            put("precipitationMm", f.current.precipitationMm)
            put("weatherCode", f.current.weatherCode)
            putN("cloudCoverPercent", f.current.cloudCoverPercent)
            putN("pressureHpa", f.current.pressureHpa)
            put("windSpeedKmh", f.current.windSpeedKmh)
            putN("windGustsKmh", f.current.windGustsKmh)
            putN("windDirectionDeg", f.current.windDirectionDeg)
            put("isDay", f.current.isDay)
            putN("dewPointC", f.current.dewPointC)
        })
        put("hourly", JSONArray().apply {
            f.hourly.forEach { h ->
                put(JSONObject().apply {
                    put("time", h.time)
                    putN("temperatureC", h.temperatureC)
                    putN("precipitationProbability", h.precipitationProbability)
                    putN("precipitationMm", h.precipitationMm)
                    putN("weatherCode", h.weatherCode)
                    putN("uvIndex", h.uvIndex)
                    putN("humidityPercent", h.humidityPercent)
                    putN("windSpeedKmh", h.windSpeedKmh)
                    putN("windGustsKmh", h.windGustsKmh)
                    put("isDay", h.isDay)
                })
            }
        })
        put("daily", JSONArray().apply {
            f.daily.forEach { d ->
                put(JSONObject().apply {
                    put("date", d.date)
                    putN("weatherCode", d.weatherCode)
                    putN("tempMaxC", d.tempMaxC)
                    putN("tempMinC", d.tempMinC)
                    putN("precipitationSumMm", d.precipitationSumMm)
                    putN("precipitationProbabilityMax", d.precipitationProbabilityMax)
                    putN("sunrise", d.sunrise)
                    putN("sunset", d.sunset)
                    putN("uvIndexMax", d.uvIndexMax)
                    putN("windMaxKmh", d.windMaxKmh)
                    putN("windGustsMaxKmh", d.windGustsMaxKmh)
                })
            }
        })
    }

    private fun decodeForecast(o: JSONObject): Forecast? {
        val c = o.optJSONObject("current") ?: return null
        val current = CurrentWeather(
            time = c.optString("time", ""),
            temperatureC = c.dbl("temperatureC") ?: return null,
            apparentTemperatureC = c.dbl("apparentTemperatureC") ?: c.dbl("temperatureC") ?: return null,
            humidityPercent = c.intv("humidityPercent"),
            precipitationMm = c.dbl("precipitationMm") ?: 0.0,
            weatherCode = c.intv("weatherCode") ?: 0,
            cloudCoverPercent = c.intv("cloudCoverPercent"),
            pressureHpa = c.dbl("pressureHpa"),
            windSpeedKmh = c.dbl("windSpeedKmh") ?: 0.0,
            windGustsKmh = c.dbl("windGustsKmh"),
            windDirectionDeg = c.intv("windDirectionDeg"),
            isDay = c.optBoolean("isDay", true),
            dewPointC = c.dbl("dewPointC")
        )
        val hourly = ArrayList<HourlyPoint>()
        o.optJSONArray("hourly")?.let { array ->
            for (i in 0 until array.length()) {
                val h = array.optJSONObject(i) ?: continue
                val time = h.optString("time", "")
                if (time.isBlank()) continue
                hourly.add(
                    HourlyPoint(
                        time = time,
                        temperatureC = h.dbl("temperatureC"),
                        precipitationProbability = h.intv("precipitationProbability"),
                        precipitationMm = h.dbl("precipitationMm"),
                        weatherCode = h.intv("weatherCode"),
                        uvIndex = h.dbl("uvIndex"),
                        humidityPercent = h.intv("humidityPercent"),
                        windSpeedKmh = h.dbl("windSpeedKmh"),
                        windGustsKmh = h.dbl("windGustsKmh"),
                        isDay = h.optBoolean("isDay", true)
                    )
                )
            }
        }
        val daily = ArrayList<DailyPoint>()
        o.optJSONArray("daily")?.let { array ->
            for (i in 0 until array.length()) {
                val d = array.optJSONObject(i) ?: continue
                val date = d.optString("date", "")
                if (date.isBlank()) continue
                daily.add(
                    DailyPoint(
                        date = date,
                        weatherCode = d.intv("weatherCode"),
                        tempMaxC = d.dbl("tempMaxC"),
                        tempMinC = d.dbl("tempMinC"),
                        precipitationSumMm = d.dbl("precipitationSumMm"),
                        precipitationProbabilityMax = d.intv("precipitationProbabilityMax"),
                        sunrise = d.str("sunrise"),
                        sunset = d.str("sunset"),
                        uvIndexMax = d.dbl("uvIndexMax"),
                        windMaxKmh = d.dbl("windMaxKmh"),
                        windGustsMaxKmh = d.dbl("windGustsMaxKmh")
                    )
                )
            }
        }
        return Forecast(
            timezone = o.optString("timezone", "Europe/Istanbul"),
            utcOffsetSeconds = o.optInt("utcOffsetSeconds", 0),
            fetchedAt = o.optLong("fetchedAt", 0L),
            latitude = o.optDouble("latitude", 0.0),
            longitude = o.optDouble("longitude", 0.0),
            current = current,
            hourly = hourly,
            daily = daily
        )
    }

    private fun encodeAirQuality(a: AirQuality): JSONObject = JSONObject().apply {
        put("time", a.time)
        putN("europeanAqi", a.europeanAqi)
        putN("pm25", a.pm25)
        putN("pm10", a.pm10)
        putN("ozone", a.ozone)
        putN("nitrogenDioxide", a.nitrogenDioxide)
        putN("alderPollen", a.alderPollen)
        putN("birchPollen", a.birchPollen)
        putN("grassPollen", a.grassPollen)
        putN("mugwortPollen", a.mugwortPollen)
        putN("olivePollen", a.olivePollen)
        putN("ragweedPollen", a.ragweedPollen)
    }

    private fun decodeAirQuality(o: JSONObject): AirQuality = AirQuality(
        time = o.optString("time", ""),
        europeanAqi = o.intv("europeanAqi"),
        pm25 = o.dbl("pm25"),
        pm10 = o.dbl("pm10"),
        ozone = o.dbl("ozone"),
        nitrogenDioxide = o.dbl("nitrogenDioxide"),
        alderPollen = o.dbl("alderPollen"),
        birchPollen = o.dbl("birchPollen"),
        grassPollen = o.dbl("grassPollen"),
        mugwortPollen = o.dbl("mugwortPollen"),
        olivePollen = o.dbl("olivePollen"),
        ragweedPollen = o.dbl("ragweedPollen")
    )

    private fun JSONObject.putN(key: String, value: Any?) {
        put(key, value ?: JSONObject.NULL)
    }

    private fun JSONObject.dbl(key: String): Double? {
        if (!has(key) || isNull(key)) return null
        val value = optDouble(key, Double.NaN)
        return if (value.isNaN()) null else value
    }

    private fun JSONObject.intv(key: String): Int? {
        if (!has(key) || isNull(key)) return null
        val value = optInt(key, Int.MIN_VALUE)
        return if (value == Int.MIN_VALUE) null else value
    }

    private fun JSONObject.str(key: String): String? {
        if (!has(key) || isNull(key)) return null
        return optString(key).takeIf { it.isNotEmpty() }
    }
}
