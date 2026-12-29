package com.lyldz.rasit.data.model

import java.net.URI

enum class ThemeMode(val label: String) {
    SYSTEM("Sistem"),
    LIGHT("Açık"),
    DARK("OLED Koyu")
}

enum class TempUnit(val label: String, val symbol: String) {
    CELSIUS("°C", "°C"),
    FAHRENHEIT("°F", "°F")
}

enum class WindUnit(val label: String) {
    KMH("km/s"),
    MS("m/s")
}

enum class ForecastModel(val label: String, val detail: String, val apiValue: String) {
    AUTO("Otomatik", "best_match", "best_match"),
    ECMWF("ECMWF", "ecmwf_ifs025", "ecmwf_ifs025"),
    ICON("ICON", "icon_global", "icon_global")
}

enum class ServerPreset(val label: String) {
    OWN("Kendi Sunucu"),
    OPEN_METEO("Open-Meteo"),
    CUSTOM("Özel")
}

object ServerDefaults {
    const val OWN_BASE_URL = "https://vds8.tail2f7d7.ts.net:8445"
    const val OPEN_METEO_FORECAST_URL = "https://api.open-meteo.com"
    const val OPEN_METEO_AIR_URL = "https://air-quality-api.open-meteo.com"
    const val GEOCODING_URL = "https://geocoding-api.open-meteo.com/v1/search"
    const val OPEN_METEO_HOST = "api.open-meteo.com"
    const val OPEN_METEO_AIR_HOST = "air-quality-api.open-meteo.com"
}

data class Settings(
    val theme: ThemeMode = ThemeMode.SYSTEM,
    val tempUnit: TempUnit = TempUnit.CELSIUS,
    val windUnit: WindUnit = WindUnit.KMH,
    val model: ForecastModel = ForecastModel.AUTO,
    val serverPreset: ServerPreset = ServerPreset.OPEN_METEO,
    val customServerUrl: String = "",
    val geoEnabled: Boolean = true,
    val customGeocodingUrl: String = "",
    val notificationsEnabled: Boolean = true,
    val liveNotificationEnabled: Boolean = true,
    val rainThresholdPercent: Int = 50,
    val severeWeatherEnabled: Boolean = true
) {
    fun forecastBaseUrl(): String = when (serverPreset) {
        ServerPreset.OWN -> ServerDefaults.OWN_BASE_URL
        ServerPreset.OPEN_METEO -> ServerDefaults.OPEN_METEO_FORECAST_URL
        ServerPreset.CUSTOM -> normalizeCustomServerUrl(customServerUrl)
    }

    fun airQualityBaseUrl(): String = when (serverPreset) {
        ServerPreset.OWN -> ServerDefaults.OWN_BASE_URL
        ServerPreset.OPEN_METEO -> ServerDefaults.OPEN_METEO_AIR_URL
        ServerPreset.CUSTOM -> {
            val base = normalizeCustomServerUrl(customServerUrl)
            val uri = runCatching { URI(base) }.getOrNull()
            if (uri?.host?.equals(ServerDefaults.OPEN_METEO_HOST, ignoreCase = true) == true) {
                val path = uri.path?.trimEnd('/').orEmpty()
                buildString {
                    append("https://").append(ServerDefaults.OPEN_METEO_AIR_HOST)
                    if (uri.port != -1) append(':').append(uri.port)
                    append(path)
                }
            } else {
                base
            }
        }
    }

    fun geocodingEndpoint(): String {
        val custom = customGeocodingUrl.trim().trimEnd('/')
        if (custom.isEmpty()) return ServerDefaults.GEOCODING_URL
        return if (custom.endsWith("/search")) custom else "$custom/v1/search"
    }

    fun customServerValidationError(): String? {
        if (serverPreset != ServerPreset.CUSTOM) return null
        return validateHttpsUrl(customServerUrl, "Sunucu adresi girin.")
    }

    fun customGeocodingValidationError(): String? {
        if (!geoEnabled || customGeocodingUrl.isBlank()) return null
        return validateHttpsUrl(customGeocodingUrl, "Geocoding adresi girin.")
    }

    companion object {
        fun normalizeCustomServerUrl(raw: String): String = raw.trim().trimEnd('/')

        fun validateHttpsUrl(raw: String, blankMessage: String): String? {
            val value = raw.trim()
            if (value.isEmpty()) return blankMessage
            return try {
                val uri = URI(value)
                when {
                    !uri.scheme.equals("https", ignoreCase = true) || uri.host.isNullOrBlank() ->
                        "Adres https:// ile başlamalıdır."
                    uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null ->
                        "Adres kullanıcı bilgisi, sorgu veya parça içeremez."
                    uri.port != -1 && uri.port !in 1..65535 ->
                        "Geçerli bir port girin."
                    else -> null
                }
            } catch (_: Exception) {
                "Geçerli bir adres girin."
            }
        }
    }
}
