package com.lyldz.rasit.data.cache

import com.lyldz.rasit.data.model.AirQuality
import com.lyldz.rasit.data.model.CachedWeather
import com.lyldz.rasit.data.model.CurrentWeather
import com.lyldz.rasit.data.model.DailyPoint
import com.lyldz.rasit.data.model.Forecast
import com.lyldz.rasit.data.model.HourlyPoint
import com.lyldz.rasit.data.model.Minutely15Point
import com.lyldz.rasit.util.optStrictBooleanOrNull
import com.lyldz.rasit.util.optStrictDoubleOrNull
import com.lyldz.rasit.util.optStrictIntOrNull
import com.lyldz.rasit.util.optStrictLongOrNull
import com.lyldz.rasit.util.optStringOrNull
import org.json.JSONArray
import org.json.JSONObject

/** Önbellekteki hava durumu anlık görüntüsünün JSON kodlaması. */
object WeatherCacheCodec {
    /**
     * Güncel önbellek şeması sürümü.
     * - v1: `minutely_15` / `past_days=1` öncesi şema (geriye uyumlu okunur).
     * - v2: `minutely_15` yalnız `current.time`'dan ilerisi, en fazla 48 saat (192 nokta)
     *   olarak saklanır; `daily` dün + 10 gün olabilir.
     */
    const val VERSION = 2

    /** Kabul edilen en düşük sürüm; `v` alanı olmayan eski kayıtlar v1 sayılır. */
    private const val MIN_SUPPORTED_VERSION = 1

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
            // Bilinmeyen/gelecek sürüm güvenle reddedilir; `v` yoksa geriye uyumlu olarak v1 kabul edilir.
            if (root.has("v")) {
                val version = root.optStrictIntOrNull("v") ?: return null
                if (version < MIN_SUPPORTED_VERSION || version > VERSION) return null
            }
            val forecastObj = root.optJSONObject("forecast") ?: return null
            val forecast = decodeForecast(forecastObj) ?: return null
            val air = root.optJSONObject("airQuality")?.let { decodeAirQuality(it) }
            CachedWeather(
                forecast = forecast,
                airQuality = air,
                fetchedAt = root.optStrictLongOrNull("fetchedAt") ?: forecast.fetchedAt,
                airQualityFailed = root.optStrictBooleanOrNull("airQualityFailed") ?: false
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun encodeForecast(f: Forecast): JSONObject = JSONObject().apply {
        put("timezone", f.timezone)
        put("utcOffsetSeconds", f.utcOffsetSeconds)
        put("fetchedAt", f.fetchedAt)
        putFinite("latitude", f.latitude)
        putFinite("longitude", f.longitude)
        put("current", JSONObject().apply {
            put("time", f.current.time)
            putFinite("temperatureC", f.current.temperatureC)
            putFinite("apparentTemperatureC", f.current.apparentTemperatureC)
            putN("humidityPercent", f.current.humidityPercent)
            putFinite("precipitationMm", f.current.precipitationMm)
            put("weatherCode", f.current.weatherCode)
            putN("cloudCoverPercent", f.current.cloudCoverPercent)
            putFinite("pressureHpa", f.current.pressureHpa)
            putFinite("windSpeedKmh", f.current.windSpeedKmh)
            putFinite("windGustsKmh", f.current.windGustsKmh)
            putN("windDirectionDeg", f.current.windDirectionDeg)
            put("isDay", f.current.isDay)
            putFinite("dewPointC", f.current.dewPointC)
        })
        put("hourly", JSONArray().apply {
            f.hourly.forEach { h ->
                put(JSONObject().apply {
                    put("time", h.time)
                    putFinite("temperatureC", h.temperatureC)
                    putN("precipitationProbability", h.precipitationProbability)
                    putFinite("precipitationMm", h.precipitationMm)
                    putN("weatherCode", h.weatherCode)
                    putFinite("uvIndex", h.uvIndex)
                    putN("humidityPercent", h.humidityPercent)
                    putFinite("windSpeedKmh", h.windSpeedKmh)
                    putFinite("windGustsKmh", h.windGustsKmh)
                    put("isDay", h.isDay)
                    putFinite("pressureHpa", h.pressureHpa)
                    putFinite("apparentTemperatureC", h.apparentTemperatureC)
                })
            }
        })
        put("daily", JSONArray().apply {
            f.daily.forEach { d ->
                put(JSONObject().apply {
                    put("date", d.date)
                    putN("weatherCode", d.weatherCode)
                    putFinite("tempMaxC", d.tempMaxC)
                    putFinite("tempMinC", d.tempMinC)
                    putFinite("precipitationSumMm", d.precipitationSumMm)
                    putN("precipitationProbabilityMax", d.precipitationProbabilityMax)
                    putN("sunrise", d.sunrise)
                    putN("sunset", d.sunset)
                    putFinite("uvIndexMax", d.uvIndexMax)
                    putFinite("windMaxKmh", d.windMaxKmh)
                    putFinite("windGustsMaxKmh", d.windGustsMaxKmh)
                })
            }
        })
        f.minutely15?.let { points ->
            put("minutely_15", JSONArray().apply {
                points.forEach { p ->
                    put(JSONObject().apply {
                        put("time", p.time)
                        putFinite("precipitationMm", p.precipitationMm)
                        putN("precipitationProbability", p.precipitationProbability)
                        putN("weatherCode", p.weatherCode)
                    })
                }
            })
        }
    }

    private fun decodeForecast(o: JSONObject): Forecast? {
        val c = o.optJSONObject("current") ?: return null
        val current = CurrentWeather(
            time = c.optStringOrNull("time") ?: "",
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
            isDay = c.optStrictBooleanOrNull("isDay") ?: true,
            dewPointC = c.dbl("dewPointC")
        )
        val hourly = ArrayList<HourlyPoint>()
        o.optJSONArray("hourly")?.let { array ->
            for (i in 0 until array.length()) {
                val h = array.optJSONObject(i) ?: continue
                val time = h.optStringOrNull("time").orEmpty()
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
                        isDay = h.optStrictBooleanOrNull("isDay") ?: true,
                        pressureHpa = h.dbl("pressureHpa"),
                        apparentTemperatureC = h.dbl("apparentTemperatureC")
                    )
                )
            }
        }
        val daily = ArrayList<DailyPoint>()
        o.optJSONArray("daily")?.let { array ->
            for (i in 0 until array.length()) {
                val d = array.optJSONObject(i) ?: continue
                val date = d.optStringOrNull("date").orEmpty()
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
            timezone = o.optStringOrNull("timezone") ?: "Europe/Istanbul",
            utcOffsetSeconds = o.optStrictIntOrNull("utcOffsetSeconds") ?: 0,
            fetchedAt = o.optStrictLongOrNull("fetchedAt") ?: 0L,
            latitude = o.optStrictDoubleOrNull("latitude") ?: 0.0,
            longitude = o.optStrictDoubleOrNull("longitude") ?: 0.0,
            current = current,
            hourly = hourly,
            daily = daily,
            minutely15 = decodeMinutely15(o, current.time)
        )
    }

    /**
     * `minutely_15` anahtarı yoksa/eski önbellekse `null` ("veri yok") döner; anahtar
     * varsa bozuk değerler nokta bazında temizlenir. Sıfır yağışlı geçerli noktalar korunur.
     * Eski/şişkin önbelleklerde liste `current.time`'dan itibaren en fazla 48 saat
     * ([Minutely15Point.MAX_STORED_POINTS] nokta) ile kırpılır; yeni kayıtlar zaten kırpılmıştır.
     */
    private fun decodeMinutely15(o: JSONObject, currentTime: String): List<Minutely15Point>? {
        if (!o.has("minutely_15") || o.isNull("minutely_15")) return null
        val array = o.optJSONArray("minutely_15") ?: return null
        val result = ArrayList<Minutely15Point>(array.length())
        for (i in 0 until array.length()) {
            val p = array.optJSONObject(i) ?: continue
            val time = p.optStringOrNull("time")?.trim()?.takeIf { it.isNotBlank() } ?: continue
            val point = Minutely15Point(
                time = time,
                precipitationMm = p.dbl("precipitationMm"),
                precipitationProbability = p.intv("precipitationProbability"),
                weatherCode = p.intv("weatherCode")
            ).sanitized() ?: continue
            result.add(point)
        }
        return Minutely15Point.trimFrom(result, currentTime)
    }

    private fun encodeAirQuality(a: AirQuality): JSONObject = JSONObject().apply {
        put("time", a.time)
        putN("europeanAqi", a.europeanAqi)
        putFinite("pm25", a.pm25)
        putFinite("pm10", a.pm10)
        putFinite("ozone", a.ozone)
        putFinite("nitrogenDioxide", a.nitrogenDioxide)
        putFinite("alderPollen", a.alderPollen)
        putFinite("birchPollen", a.birchPollen)
        putFinite("grassPollen", a.grassPollen)
        putFinite("mugwortPollen", a.mugwortPollen)
        putFinite("olivePollen", a.olivePollen)
        putFinite("ragweedPollen", a.ragweedPollen)
    }

    private fun decodeAirQuality(o: JSONObject): AirQuality = AirQuality(
        time = o.optStringOrNull("time") ?: "",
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

    private fun JSONObject.putFinite(key: String, value: Double?) {
        if (value != null && !value.isFinite()) {
            throw IllegalArgumentException("Sonlu olmayan değer kodlanamaz: $key")
        }
        putN(key, value)
    }

    private fun JSONObject.dbl(key: String): Double? = optStrictDoubleOrNull(key)

    private fun JSONObject.intv(key: String): Int? = optStrictIntOrNull(key)

    private fun JSONObject.str(key: String): String? =
        optStringOrNull(key)?.takeIf { it.isNotEmpty() }
}
