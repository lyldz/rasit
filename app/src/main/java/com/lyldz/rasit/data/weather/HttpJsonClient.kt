package com.lyldz.rasit.data.weather

import com.lyldz.rasit.BuildConfig
import com.lyldz.rasit.data.model.WeatherError
import com.lyldz.rasit.data.model.WeatherException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.UnknownHostException

class HttpJsonClient(
    private val connectTimeoutMs: Int = 20_000,
    private val readTimeoutMs: Int = 30_000
) {
    suspend fun get(url: String): String = withContext(Dispatchers.IO) {
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "Rasit/${BuildConfig.VERSION_NAME} (Android)")
            }
            val code = connection.responseCode
            if (code !in 200..299) {
                throw WeatherException(WeatherError.Server(code))
            }
            connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (e: WeatherException) {
            throw e
        } catch (_: UnknownHostException) {
            throw WeatherException(WeatherError.Network)
        } catch (_: IOException) {
            throw WeatherException(WeatherError.Network)
        } finally {
            connection?.disconnect()
        }
    }
}
