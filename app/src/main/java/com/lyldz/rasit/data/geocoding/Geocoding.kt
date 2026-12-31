package com.lyldz.rasit.data.geocoding

import com.lyldz.rasit.data.model.GeocodingDataSource
import com.lyldz.rasit.data.model.SavedCity
import com.lyldz.rasit.data.model.WeatherError
import com.lyldz.rasit.data.model.WeatherException
import com.lyldz.rasit.data.weather.HttpJsonClient
import com.lyldz.rasit.data.weather.HttpOfflineException
import com.lyldz.rasit.data.weather.HttpRateLimitException
import com.lyldz.rasit.data.weather.HttpTimeoutException
import com.lyldz.rasit.data.weather.HttpTlsException
import com.lyldz.rasit.util.Coordinates
import com.lyldz.rasit.util.optStrictDoubleOrNull
import com.lyldz.rasit.util.optStrictLongOrNull
import com.lyldz.rasit.util.optStrictStringOrNull
import kotlinx.coroutines.CancellationException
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

/**
 * Open-Meteo uyumlu şehir arama kaynağı.
 *
 * [endpointsProvider] sırayla denenecek uç noktaları verir (bkz. `Settings.geocodingEndpoints`):
 * kendi sunucu (`customGeocodingUrl`) varsa ilk sırada, genel Open-Meteo ise fallback
 * açıksa ya da özel adres yoksa sırada. Kendi Open-Meteo sunucusunda `/v1/search` olmadığı
 * için 404, 429, ağ/zaman aşımı veya bozuk yanıt durumunda sıradaki uç nokta denenir;
 * hepsi başarısız olursa son hata [WeatherException] olarak fırlatılır.
 *
 * Sözleşme: 2 karakterden kısa sorgu ağ isteği yapmadan boş liste döner. Uç nokta listesi
 * boşsa "sonuç yok" demek yanıltıcı olacağından [WeatherError.InvalidServer] fırlatılır.
 */
class OpenMeteoGeocodingDataSource(
    private val endpointsProvider: () -> List<String>,
    private val http: HttpJsonClient = HttpJsonClient()
) : GeocodingDataSource {

    /** Sırayla denenecek normalize edilmiş uç noktalar (AppContainer/test gözlemi için). */
    internal fun configuredEndpoints(): List<String> = normalizeEndpoints(endpointsProvider())

    override suspend fun search(query: String, count: Int): List<SavedCity> {
        val trimmed = query.trim()
        if (trimmed.length < 2) return emptyList()
        val endpoints = configuredEndpoints()
        if (endpoints.isEmpty()) {
            throw WeatherException(WeatherError.InvalidServer)
        }
        val encoded = URLEncoder.encode(trimmed, "UTF-8")
        var lastError: Exception? = null
        for (endpoint in endpoints) {
            val url = "$endpoint?name=$encoded&count=$count&language=tr&format=json"
            try {
                val body = http.get(url)
                return GeocodingParser.parse(body)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // 404 / 429 / ağ / zaman aşımı / TLS / bozuk yanıt: sıradaki uç noktaya geç.
                lastError = e
            }
        }
        throw lastError.toWeatherException()
    }

    private fun Exception?.toWeatherException(): WeatherException = when (this) {
        is WeatherException -> this
        is HttpRateLimitException -> WeatherException(WeatherError.Server(429, responseBody))
        is HttpTimeoutException -> WeatherException(WeatherError.Timeout)
        is HttpOfflineException -> WeatherException(WeatherError.Network)
        is HttpTlsException -> WeatherException(WeatherError.Network)
        else -> WeatherException(WeatherError.Network)
    }
}

/** Uç noktayı `…/v1/search` biçimine normalize eder; boşsa null. Zaten `/search` ile biten korunur. */
private fun normalizeGeocodingEndpoint(raw: String): String? {
    val value = raw.trim().trimEnd('/')
    if (value.isEmpty()) return null
    return if (value.endsWith("/search")) value else "$value/v1/search"
}

private fun normalizeEndpoints(raw: List<String>): List<String> =
    raw.mapNotNull(::normalizeGeocodingEndpoint).distinct()
