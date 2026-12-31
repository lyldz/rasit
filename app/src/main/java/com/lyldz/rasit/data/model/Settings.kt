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
    KMH("km/sa"),
    MS("m/s")
}

enum class ForecastModel(val label: String, val detail: String, val apiValue: String) {
    AUTO("Otomatik", "best_match", "best_match"),
    ECMWF("ECMWF", "ecmwf_ifs025", "ecmwf_ifs025"),
    ICON("ICON", "icon_global", "icon_global")
}

enum class ServerPreset(val label: String) {
    OPEN_METEO("Open-Meteo"),
    CUSTOM("Kendi Sunucu")
}

object ServerDefaults {
    const val OPEN_METEO_FORECAST_URL = "https://api.open-meteo.com"
    const val OPEN_METEO_AIR_URL = "https://air-quality-api.open-meteo.com"
    const val GEOCODING_URL = "https://geocoding-api.open-meteo.com/v1/search"
    const val OPEN_METEO_HOST = "api.open-meteo.com"
    const val OPEN_METEO_AIR_HOST = "air-quality-api.open-meteo.com"

    /**
     * Kendi sunucu adresi alanının örnek metni. Gerçek bir sunucu adresi değildir;
     * kullanıcı kendi Tailscale/HTTPS adresini girer.
     */
    const val CUSTOM_SERVER_PLACEHOLDER = "https://makine.tailnet.ts.net:8445"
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
    /**
     * Kendi sunucu için özel geocoding adresi girildiğinde bile yabancı şehir
     * aramasının genel Open-Meteo Geocoding'e düşmesine izin verir. Varsayılan `true`:
     * kullanıcı "yalnız kendi sunucum" demek isterse Ayarlar'dan kapatabilir.
     */
    val geoPublicFallback: Boolean = true,
    val notificationsEnabled: Boolean = true,
    val liveNotificationEnabled: Boolean = true,
    val rainThresholdPercent: Int = 50,
    val severeWeatherEnabled: Boolean = true,
    /** İlk açılış karşılama/izin akışı tamamlandı mı? Eski kurulumlarda `false` → bir kez gösterilir. */
    val onboardingCompleted: Boolean = false
) {
    fun forecastBaseUrl(): String = when (serverPreset) {
        ServerPreset.OPEN_METEO -> ServerDefaults.OPEN_METEO_FORECAST_URL
        ServerPreset.CUSTOM -> normalizeCustomServerUrl(customServerUrl)
    }

    fun airQualityBaseUrl(): String = when (serverPreset) {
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

    /**
     * Yabancı şehir aramasında sırayla denenecek uç noktalar.
     *
     * - Özel adres girildiyse normalize edilmiş hâli (`…/v1/search`) ilk sıradadır.
     * - Genel Open-Meteo uç noktası; özel adres yoksa her zaman, varsa yalnız
     *   [geoPublicFallback] açıkken (ve özel adres zaten genel adres değilken) eklenir.
     *
     * Böylece kendi sunucusunda `/v1/search` olmasa bile yurt dışı arama çalışmaya devam
     * eder; kullanıcı "yalnız kendi sunucum" derse genel uç nokta hiç çağrılmaz.
     */
    fun geocodingEndpoints(): List<String> = buildList {
        val custom = normalizedCustomGeocodingEndpoint()
        if (custom != null) add(custom)
        if ((geoPublicFallback || custom == null) && custom != ServerDefaults.GEOCODING_URL) {
            add(ServerDefaults.GEOCODING_URL)
        }
    }

    /** Geriye uyumlu tek uç nokta erişimi: sıralı listenin ilki (ya da genel adres). */
    fun geocodingEndpoint(): String =
        geocodingEndpoints().firstOrNull() ?: ServerDefaults.GEOCODING_URL

    /**
     * Şehir aramasında fiilen kullanılan kaynağın kısa, kullanıcıya dönük etiketi.
     * Ayarlar ekranı bunu "Etkin kaynak" satırında gösterir.
     */
    fun geocodingSourceLabel(): String {
        val custom = normalizedCustomGeocodingEndpoint()
        return when {
            custom == null || custom == ServerDefaults.GEOCODING_URL -> "Yalnız genel Open-Meteo"
            geoPublicFallback -> "Kendi sunucu → Genel Open-Meteo"
            else -> "Yalnız kendi sunucu"
        }
    }

    /** Özel şehir arama adresini `…/v1/search` uç noktasına normalize eder; boşsa null. */
    private fun normalizedCustomGeocodingEndpoint(): String? {
        val custom = customGeocodingUrl.trim().trimEnd('/')
        if (custom.isEmpty()) return null
        return if (custom.endsWith("/search")) custom else "$custom/v1/search"
    }

    fun customServerValidationError(): String? {
        if (serverPreset != ServerPreset.CUSTOM) return null
        return validateHttpsUrl(customServerUrl, "Sunucu adresi girin.")
    }

    fun customGeocodingValidationError(): String? {
        if (!geoEnabled || customGeocodingUrl.isBlank()) return null
        return validateHttpsUrl(customGeocodingUrl, "Şehir arama adresi girin.")
    }

    /**
     * Kendi sunucu (Tailscale/soğuk Open-Meteo) ilk yanıtı 1–2 dakikaya varabildiği için
     * özel sunucuda daha uzun okuma zaman aşımı kullanılır; genel Open-Meteo varsayılanı korunur.
     */
    fun forecastConnectTimeoutMs(): Int =
        if (serverPreset == ServerPreset.CUSTOM) 10_000 else 20_000

    fun forecastReadTimeoutMs(): Int =
        if (serverPreset == ServerPreset.CUSTOM) 120_000 else 30_000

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
