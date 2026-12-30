package com.lyldz.rasit.data.cities

import android.content.Context
import com.lyldz.rasit.data.model.SavedCity
import com.lyldz.rasit.util.Coordinates
import com.lyldz.rasit.util.optStrictDoubleOrNull
import com.lyldz.rasit.util.optStrictStringOrNull
import org.json.JSONArray
import java.text.Normalizer
import java.util.Locale
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class TurkeyCity(
    val id: String,
    val name: String,
    val province: String,
    val type: String,
    val latitude: Double,
    val longitude: Double
) {
    val isProvince: Boolean get() = type == "il"

    fun toSavedCity(): SavedCity = SavedCity(
        id = id,
        name = name,
        region = if (isProvince) "Türkiye" else "$province, Türkiye",
        country = "Türkiye",
        latitude = latitude,
        longitude = longitude
    )
}

/** Yerleşik şehir kataloğu sınırı; testlerde sahte uygulama ile değiştirilebilir. */
interface CityCatalog {
    val cities: List<TurkeyCity>

    fun search(query: String, limit: Int = 12): List<TurkeyCity>

    fun nearest(latitude: Double, longitude: Double): TurkeyCity?
}

object CitySearch {
    private val turkishMap = mapOf(
        'ç' to 'c', 'Ç' to 'c',
        'ğ' to 'g', 'Ğ' to 'g',
        'ı' to 'i', 'I' to 'i',
        'İ' to 'i', 'i' to 'i',
        'ö' to 'o', 'Ö' to 'o',
        'ş' to 's', 'Ş' to 's',
        'ü' to 'u', 'Ü' to 'u',
        'â' to 'a', 'Â' to 'a',
        'î' to 'i', 'Î' to 'i',
        'û' to 'u', 'Û' to 'u'
    )

    /** Türkçe karakterleri sadeleştirip küçük harfe indirger: "İSTANBUL" → "istanbul", "Gümüşhane" → "gumushane". */
    fun normalize(input: String): String {
        val mapped = buildString(input.length) {
            for (ch in input) {
                append(turkishMap[ch] ?: ch)
            }
        }
        val decomposed = Normalizer.normalize(mapped, Normalizer.Form.NFD)
        val stripped = buildString(decomposed.length) {
            for (ch in decomposed) {
                if (Character.getType(ch) != Character.NON_SPACING_MARK.toInt()) append(ch)
            }
        }
        return stripped.lowercase(Locale.ROOT).replace(Regex("\\s+"), " ").trim()
    }

    fun search(cities: List<TurkeyCity>, query: String, limit: Int = 12): List<TurkeyCity> {
        val q = normalize(query)
        if (q.isEmpty()) return emptyList()
        val queryTokens = q.split(' ')
        return cities.mapNotNull { city ->
            val score = score(q, queryTokens, city)
            if (score == null) null else city to score
        }.sortedWith(
            compareBy<Pair<TurkeyCity, Int>>(
                { it.second },
                { if (it.first.isProvince) 0 else 1 },
                { it.first.name.length },
                { normalize(it.first.name) }
            )
        ).take(limit).map { it.first }
    }

    private fun score(query: String, tokens: List<String>, city: TurkeyCity): Int? {
        val name = normalize(city.name)
        val province = normalize(city.province)
        return when {
            name == query && city.isProvince -> 0
            name == query -> 1
            province == query && !city.isProvince -> 18
            name.startsWith(query) -> 10
            name.split(' ').any { it.startsWith(query) } -> 12
            name.contains(query) -> 20
            normalize("$name $province").contains(query) -> 30
            tokens.all { token -> token in name || token in province } -> 35
            else -> null
        }
    }
}

object TurkeyCityCodec {
    fun parse(json: String): List<TurkeyCity> {
        return try {
            val array = JSONArray(json)
            val result = ArrayList<TurkeyCity>(array.length())
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val id = item.optStrictStringOrNull("id")
                val name = item.optStrictStringOrNull("name")
                if (id.isNullOrBlank() || name.isNullOrBlank()) continue
                result.add(
                    TurkeyCity(
                        id = id,
                        name = name,
                        province = item.optStrictStringOrNull("province") ?: name,
                        type = item.optStrictStringOrNull("type") ?: "il",
                        latitude = item.optStrictDoubleOrNull("lat") ?: 0.0,
                        longitude = item.optStrictDoubleOrNull("lon") ?: 0.0
                    )
                )
            }
            result
        } catch (_: Exception) {
            emptyList()
        }
    }
}

class TurkeyCities(context: Context) : CityCatalog {
    private val appContext = context.applicationContext

    override val cities: List<TurkeyCity> by lazy { load() }

    private fun load(): List<TurkeyCity> {
        return try {
            val json = appContext.assets.open("tr_cities.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
            TurkeyCityCodec.parse(json)
        } catch (_: Exception) {
            emptyList()
        }
    }

    override fun search(query: String, limit: Int): List<TurkeyCity> = CitySearch.search(cities, query, limit)

    override fun nearest(latitude: Double, longitude: Double): TurkeyCity? {
        if (cities.isEmpty() || !Coordinates.isValid(latitude, longitude)) return null
        return cities
            .mapNotNull { city ->
                val distance = haversineKm(latitude, longitude, city.latitude, city.longitude)
                if (distance.isFinite()) city to distance else null
            }
            .minByOrNull { it.second }
            ?.first
    }

    private fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) + cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
        return 2 * r * asin(min(1.0, sqrt(a)))
    }
}
