package com.lyldz.rasit.data.geocoding

import com.lyldz.rasit.data.model.GeocodingDataSource
import com.lyldz.rasit.data.model.SavedCity
import com.lyldz.rasit.data.model.WeatherError
import com.lyldz.rasit.data.model.WeatherException
import com.lyldz.rasit.data.weather.HttpJsonClient
import com.lyldz.rasit.util.Coordinates
import com.lyldz.rasit.util.optStrictDoubleOrNull
import com.lyldz.rasit.util.optStrictLongOrNull
import com.lyldz.rasit.util.optStrictStringOrNull
import org.json.JSONObject
import java.net.URLEncoder

object GeocodingParser {
    fun parse(json: String): List<SavedCity> {
        val root = try {
            JSONObject(json)
        } catch (_: Exception) {
            throw WeatherException(WeatherError.Parse)
        }
        if (root.optBoolean("error", false)) {
            throw WeatherException(WeatherError.Server(400))
        }
        val results = root.optJSONArray("results") ?: return emptyList()
        val cities = ArrayList<SavedCity>(results.length())
        for (i in 0 until results.length()) {
            val item = results.optJSONObject(i) ?: continue
            val name = item.optStrictStringOrNull("name")?.trim().orEmpty()
            if (name.isEmpty()) continue
            val latitude = item.optStrictDoubleOrNull("latitude") ?: continue
            val longitude = item.optStrictDoubleOrNull("longitude") ?: continue
            if (!Coordinates.isValid(latitude, longitude)) continue
            val admin1 = item.optStrictStringOrNull("admin1")?.trim().orEmpty()
            val country = item.optStrictStringOrNull("country")?.trim().orEmpty()
            val id = item.optStrictLongOrNull("id")?.takeIf { it > 0L }?.toString()
                ?: "${latitude}_${longitude}"
            val regionParts = buildList {
                if (admin1.isNotEmpty() && admin1 != name) add(admin1)
                if (country.isNotEmpty() && country != name) add(country)
            }
            cities.add(
                SavedCity(
                    id = "geo:$id",
                    name = name,
                    region = regionParts.joinToString(", "),
                    country = country.ifEmpty { admin1.ifEmpty { "—" } },
                    latitude = latitude,
                    longitude = longitude
                )
            )
        }
        return cities
    }
}

class OpenMeteoGeocodingDataSource(
    private val endpointProvider: () -> String,
    private val http: HttpJsonClient = HttpJsonClient()
) : GeocodingDataSource {

    override suspend fun search(query: String, count: Int): List<SavedCity> {
        val trimmed = query.trim()
        if (trimmed.length < 2) return emptyList()
        val encoded = URLEncoder.encode(trimmed, "UTF-8")
        val endpoint = endpointProvider().trimEnd('/')
        val url = "$endpoint?name=$encoded&count=$count&language=tr&format=json"
        val body = http.get(url)
        return GeocodingParser.parse(body)
    }
}
