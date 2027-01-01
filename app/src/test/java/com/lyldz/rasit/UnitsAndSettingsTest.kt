package com.lyldz.rasit

import com.lyldz.rasit.data.geocoding.GeocodingParser
import com.lyldz.rasit.data.local.serverPresetOrDefault
import com.lyldz.rasit.data.model.ForecastModel
import com.lyldz.rasit.data.model.ServerDefaults
import com.lyldz.rasit.data.model.ServerPreset
import com.lyldz.rasit.data.model.Settings
import com.lyldz.rasit.data.model.TempUnit
import com.lyldz.rasit.data.model.WeatherError
import com.lyldz.rasit.data.model.WeatherException
import com.lyldz.rasit.data.model.WindUnit
import com.lyldz.rasit.util.TimeFormat
import com.lyldz.rasit.util.Units
import com.lyldz.rasit.util.WeatherCodes
import com.lyldz.rasit.util.WeatherGlyphKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.Instant

class UnitsAndSettingsTest {

    @Test
    fun temperatureConversionAndFormatting() {
        assertEquals(32.0, Units.convertTemp(0.0, TempUnit.FAHRENHEIT), 0.001)
        assertEquals(212.0, Units.convertTemp(100.0, TempUnit.FAHRENHEIT), 0.001)
        assertEquals(-40.0, Units.convertTemp(-40.0, TempUnit.FAHRENHEIT), 0.001)
        assertEquals(7.0, Units.convertTemp(7.0, TempUnit.CELSIUS), 0.001)

        assertEquals("7°", Units.formatTemp(7.0, TempUnit.CELSIUS))
        assertEquals("45°", Units.formatTemp(7.0, TempUnit.FAHRENHEIT))
        assertEquals("-2°", Units.formatTemp(-2.4, TempUnit.CELSIUS))
        assertEquals("0°", Units.formatTemp(-0.2, TempUnit.CELSIUS))
        assertEquals("—", Units.formatTemp(null, TempUnit.CELSIUS))
        assertEquals("5° / 10°", Units.formatTempRange(5.0, 10.0, TempUnit.CELSIUS))
    }

    @Test
    fun windPrecipAndOtherFormatters() {
        assertEquals("10 km/sa", Units.formatWind(10.0, WindUnit.KMH))
        assertEquals("2,8 m/s", Units.formatWind(10.0, WindUnit.MS))
        assertEquals("—", Units.formatWind(null, WindUnit.KMH))
        assertEquals("0,6 mm", Units.formatPrecip(0.6))
        assertEquals("0,0 mm", Units.formatPrecip(0.0))
        assertEquals("—", Units.formatPrecip(null))
        assertEquals("%86", Units.formatHumidity(86))
        assertEquals("1017 hPa", Units.formatPressure(1017.3))
        assertEquals("2,2", Units.formatUv(2.2))
        assertEquals("—", Units.formatNumber(Double.NaN, 1))
        assertEquals("12,5", Units.formatNumber(12.5, 1))
        assertEquals("%70", Units.formatPercentage(70))
        assertEquals("9 sa 15 dk", Units.formatDayLength(555))
        assertEquals("2 sa", Units.formatDayLength(120))
        assertEquals("45 dk", Units.formatDayLength(45))
        assertEquals("—", Units.formatDayLength(0))
        assertEquals("—", Units.formatDayLength(null))
    }

    @Test
    fun aqiAndUvCategories() {
        assertEquals("Veri yok", Units.aqiCategory(null))
        assertEquals("İyi", Units.aqiCategory(15))
        assertEquals("Makul", Units.aqiCategory(30))
        assertEquals("Orta", Units.aqiCategory(50))
        assertEquals("Kötü", Units.aqiCategory(70))
        assertEquals("Çok kötü", Units.aqiCategory(90))
        assertEquals("Aşırı kötü", Units.aqiCategory(120))

        assertEquals("Düşük", Units.uvCategory(1.0))
        assertEquals("Orta", Units.uvCategory(4.0))
        assertEquals("Yüksek", Units.uvCategory(7.0))
        assertEquals("Çok yüksek", Units.uvCategory(9.0))
        assertEquals("Aşırı", Units.uvCategory(12.0))
    }

    @Test
    fun weatherCodesDescriptionsGlyphsAndSeverity() {
        assertEquals("Açık", WeatherCodes.describe(0))
        assertEquals("Parçalı bulutlu", WeatherCodes.describe(2))
        assertEquals("Hafif yağmurlu", WeatherCodes.describe(61))
        assertEquals("Gök gürültülü fırtına", WeatherCodes.describe(95))
        assertEquals("Bilinmiyor", WeatherCodes.describe(1234))
        assertEquals("Bilinmiyor", WeatherCodes.describe(null))

        assertEquals(WeatherGlyphKind.CLEAR_DAY, WeatherCodes.glyph(0, true))
        assertEquals(WeatherGlyphKind.CLEAR_NIGHT, WeatherCodes.glyph(0, false))
        assertEquals(WeatherGlyphKind.RAIN, WeatherCodes.glyph(61, true))
        assertEquals(WeatherGlyphKind.SNOW, WeatherCodes.glyph(75, true))
        assertEquals(WeatherGlyphKind.THUNDER, WeatherCodes.glyph(95, true))

        assertTrue(WeatherCodes.isSevere(95))
        assertTrue(WeatherCodes.isSevere(99))
        assertTrue(WeatherCodes.isSevere(65))
        assertTrue(WeatherCodes.isSevere(82))
        assertTrue(WeatherCodes.isSevere(86))
        assertEquals(false, WeatherCodes.isSevere(61))
        assertEquals(false, WeatherCodes.isSevere(0))
        assertEquals(false, WeatherCodes.isSevere(null))
    }

    @Test
    fun timeFormatting() {
        assertEquals("08:28", TimeFormat.formatClock("2026-12-29T08:28"))
        assertEquals("—", TimeFormat.formatClock(null))
        assertEquals("29 Ara", TimeFormat.formatShortDate("2026-12-29"))
        assertEquals("1 Oca", TimeFormat.formatShortDate("2027-01-01"))
        assertEquals("Bugün", TimeFormat.dayLabel(0, "2026-12-29"))
        assertEquals("Yarın", TimeFormat.dayLabel(1, "2026-12-30"))
        assertEquals("Perşembe", TimeFormat.dayLabel(2, "2026-12-31"))
        assertEquals("Cuma", TimeFormat.dayLabel(3, "2027-01-01"))

        val epoch = Instant.parse("2026-12-29T05:42:00Z").toEpochMilli()
        assertEquals("08:42", TimeFormat.formatLocalClock(epoch, 10800))
        val midnight = Instant.parse("2026-12-29T00:00:00Z").toEpochMilli()
        assertEquals("18:00", TimeFormat.formatLocalClock(midnight, 99_999_999))
        assertEquals("06:00", TimeFormat.formatLocalClock(midnight, -99_999_999))
        assertEquals("06:00", TimeFormat.formatLocalClock(midnight, Int.MIN_VALUE))
    }

    @Test
    fun defaultSettingsUseOpenMeteo() {
        val defaults = Settings()
        assertEquals(ServerPreset.OPEN_METEO, defaults.serverPreset)
        assertEquals(ServerDefaults.OPEN_METEO_FORECAST_URL, defaults.forecastBaseUrl())
        assertEquals(ServerDefaults.OPEN_METEO_AIR_URL, defaults.airQualityBaseUrl())
        assertEquals("https://api.open-meteo.com", defaults.forecastBaseUrl())
        assertEquals("https://air-quality-api.open-meteo.com", defaults.airQualityBaseUrl())
    }

    @Test
    fun settingsUrlsAndValidation() {
        val public = Settings(serverPreset = ServerPreset.OPEN_METEO)
        assertEquals("https://api.open-meteo.com", public.forecastBaseUrl())
        assertEquals("https://air-quality-api.open-meteo.com", public.airQualityBaseUrl())

        val custom = Settings(
            serverPreset = ServerPreset.CUSTOM,
            customServerUrl = "https://ornek.example.com/api/"
        )
        assertEquals("https://ornek.example.com/api", custom.forecastBaseUrl())
        assertEquals("https://ornek.example.com/api", custom.airQualityBaseUrl())
        assertNull(custom.customServerValidationError())

        val customPublic = Settings(
            serverPreset = ServerPreset.CUSTOM,
            customServerUrl = "https://api.open-meteo.com/"
        )
        assertEquals("https://api.open-meteo.com", customPublic.forecastBaseUrl())
        assertEquals("https://air-quality-api.open-meteo.com", customPublic.airQualityBaseUrl())

        val evilPath = Settings(
            serverPreset = ServerPreset.CUSTOM,
            customServerUrl = "https://evil.example/api.open-meteo.com"
        )
        assertEquals("https://evil.example/api.open-meteo.com", evilPath.forecastBaseUrl())
        assertEquals("https://evil.example/api.open-meteo.com", evilPath.airQualityBaseUrl())

        val proxied = Settings(
            serverPreset = ServerPreset.CUSTOM,
            customServerUrl = "https://api.open-meteo.com/proxy/"
        )
        assertEquals("https://api.open-meteo.com/proxy", proxied.forecastBaseUrl())
        assertEquals("https://air-quality-api.open-meteo.com/proxy", proxied.airQualityBaseUrl())

        assertEquals("Sunucu adresi girin.", Settings.validateHttpsUrl("  ", "Sunucu adresi girin."))
        assertEquals("Adres https:// ile başlamalıdır.", Settings.validateHttpsUrl("http://ornek.com", "x"))
        assertEquals("Geçerli bir adres girin.", Settings.validateHttpsUrl("bozuk adres", "x"))
        assertEquals(
            "Adres kullanıcı bilgisi, sorgu veya parça içeremez.",
            Settings.validateHttpsUrl("https://user:pass@ornek.com", "x")
        )
        assertEquals(
            "Adres kullanıcı bilgisi, sorgu veya parça içeremez.",
            Settings.validateHttpsUrl("https://ornek.com?x=1", "x")
        )
        assertEquals(
            "Adres kullanıcı bilgisi, sorgu veya parça içeremez.",
            Settings.validateHttpsUrl("https://ornek.com#x", "x")
        )
        assertEquals("Geçerli bir port girin.", Settings.validateHttpsUrl("https://ornek.com:99999", "x"))
        assertEquals("Geçerli bir port girin.", Settings.validateHttpsUrl("https://ornek.com:0", "x"))
        assertNull(Settings.validateHttpsUrl("https://ornek.com:8445", "x"))
        assertNull(Settings.validateHttpsUrl("HTTPS://ornek.com", "x"))

        val invalid = Settings(serverPreset = ServerPreset.CUSTOM, customServerUrl = "")
        assertEquals("Sunucu adresi girin.", invalid.customServerValidationError())

        assertEquals(ServerDefaults.GEOCODING_URL, public.geocodingEndpoint())
        assertEquals(
            "https://geo.example.com/v1/search",
            Settings(geoEnabled = true, customGeocodingUrl = "https://geo.example.com/").geocodingEndpoint()
        )
        assertEquals(
            "https://geo.example.com/v1/search",
            Settings(geoEnabled = true, customGeocodingUrl = "https://geo.example.com/v1/search").geocodingEndpoint()
        )
        assertEquals("best_match", ForecastModel.AUTO.apiValue)
        assertEquals("ecmwf_ifs025", ForecastModel.ECMWF.apiValue)
        assertEquals("icon_global", ForecastModel.ICON.apiValue)
    }

    @Test
    fun legacyOwnServerPresetFallsBackToOpenMeteo() {
        assertEquals(ServerPreset.OPEN_METEO, serverPresetOrDefault("OWN"))
        assertEquals(ServerPreset.OPEN_METEO, serverPresetOrDefault(null))
        assertEquals(ServerPreset.OPEN_METEO, serverPresetOrDefault("BILINMEYEN"))
        assertEquals(ServerPreset.CUSTOM, serverPresetOrDefault("CUSTOM"))
        assertEquals(ServerPreset.OPEN_METEO, serverPresetOrDefault("OPEN_METEO"))
        // Eski "OWN" değeri bilinmeyen ön ayar olarak genel Open-Meteo'ya düşer; "Kendi Sunucu" CUSTOM'dır.
        assertEquals("Kendi Sunucu", ServerPreset.CUSTOM.label)
        assertEquals("Open-Meteo", ServerPreset.OPEN_METEO.label)
    }

    @Test
    fun customServerPlaceholder_isNeutralTailnetExample() {
        assertEquals("https://sunucu.tailnet.ts.net:8445", ServerDefaults.CUSTOM_SERVER_PLACEHOLDER)
        assertTrue(ServerDefaults.CUSTOM_SERVER_PLACEHOLDER.startsWith("https://"))
        assertTrue(ServerDefaults.CUSTOM_SERVER_PLACEHOLDER.endsWith(":8445"))
        // Örnek adres gerçek bir dağıtımı işaret etmez; kullanıcı kendi adresini girer.
        assertFalse(ServerDefaults.CUSTOM_SERVER_PLACEHOLDER == ServerDefaults.OPEN_METEO_FORECAST_URL)
    }

    @Test
    fun customServerTimeoutProfile_differsFromPublicDefaults() {
        val custom = Settings(
            serverPreset = ServerPreset.CUSTOM,
            customServerUrl = "https://ornek.tailnet.ts.net:8445"
        )
        assertEquals(10_000, custom.forecastConnectTimeoutMs())
        assertEquals(120_000, custom.forecastReadTimeoutMs())

        val public = Settings()
        assertEquals(20_000, public.forecastConnectTimeoutMs())
        assertEquals(30_000, public.forecastReadTimeoutMs())

        // Adres henüz boş/geçersiz olsa bile CUSTOM ön ayarı uzun soğuk-başlatma profilini kullanır.
        val customNoUrl = Settings(serverPreset = ServerPreset.CUSTOM, customServerUrl = "")
        assertEquals(10_000, customNoUrl.forecastConnectTimeoutMs())
        assertEquals(120_000, customNoUrl.forecastReadTimeoutMs())
    }

    @Test
    fun geocodingEndpoints_customFirstThenPublicFallback() {
        val public = ServerDefaults.GEOCODING_URL
        val customBase = "https://geo.example.com"
        val customEndpoint = "$customBase/v1/search"

        // Özel adres yok → yalnız genel Open-Meteo.
        assertEquals(listOf(public), Settings().geocodingEndpoints())
        assertEquals(listOf(public), Settings(customGeocodingUrl = "   ").geocodingEndpoints())

        // Özel adres dolu + fallback açık (varsayılan) → özel, sonra genel.
        assertEquals(
            listOf(customEndpoint, public),
            Settings(customGeocodingUrl = "$customBase/").geocodingEndpoints()
        )
        assertEquals(
            listOf(customEndpoint, public),
            Settings(customGeocodingUrl = customBase).geocodingEndpoints()
        )
        // Zaten /v1/search ile biten adres iki kez eklenmez.
        assertEquals(
            listOf(customEndpoint, public),
            Settings(customGeocodingUrl = customEndpoint).geocodingEndpoints()
        )

        // Fallback kapalı → yalnız kendi sunucu.
        assertEquals(
            listOf(customEndpoint),
            Settings(customGeocodingUrl = customBase, geoPublicFallback = false).geocodingEndpoints()
        )
        // Özel adres yokken fallback kapalı olsa bile aranacak tek uç genel Open-Meteo'dur.
        assertEquals(
            listOf(public),
            Settings(geoPublicFallback = false).geocodingEndpoints()
        )
        // Özel adres genel adresin kendisiyse liste tekilleştirilir.
        assertEquals(
            listOf(public),
            Settings(customGeocodingUrl = public).geocodingEndpoints()
        )
        assertEquals(
            listOf(public),
            Settings(customGeocodingUrl = public, geoPublicFallback = false).geocodingEndpoints()
        )
    }

    @Test
    fun geocodingEndpoint_staysBackwardCompatibleWithFirstEndpoint() {
        val custom = "https://geo.example.com/v1/search"
        assertEquals(
            custom,
            Settings(customGeocodingUrl = "https://geo.example.com", geoPublicFallback = false).geocodingEndpoint()
        )
        assertEquals(custom, Settings(customGeocodingUrl = "https://geo.example.com/").geocodingEndpoint())
        assertEquals(ServerDefaults.GEOCODING_URL, Settings().geocodingEndpoint())
        assertEquals(ServerDefaults.GEOCODING_URL, Settings(geoPublicFallback = false).geocodingEndpoint())
        // Eski varsayılan: özel adres yokken ve fallback açıkken ilk uç genel Open-Meteo'dur.
        assertEquals(
            "https://geo.example.com/v1/search",
            Settings(geoEnabled = true, customGeocodingUrl = "https://geo.example.com/").geocodingEndpoint()
        )
    }

    @Test
    fun geocodingSourceLabel_matchesEffectiveEndpoints() {
        assertEquals("Yalnız genel Open-Meteo", Settings().geocodingSourceLabel())
        assertEquals("Yalnız genel Open-Meteo", Settings(geoPublicFallback = false).geocodingSourceLabel())
        assertEquals(
            "Yalnız genel Open-Meteo",
            Settings(customGeocodingUrl = ServerDefaults.GEOCODING_URL).geocodingSourceLabel()
        )
        assertEquals(
            "Kendi sunucu → Genel Open-Meteo",
            Settings(customGeocodingUrl = "https://geo.example.com").geocodingSourceLabel()
        )
        assertEquals(
            "Yalnız kendi sunucu",
            Settings(customGeocodingUrl = "https://geo.example.com", geoPublicFallback = false)
                .geocodingSourceLabel()
        )
    }

    @Test
    fun customGeocodingValidation_usesPlainLanguageAndSkipsWhenDisabled() {
        assertEquals(
            "Adres https:// ile başlamalıdır.",
            Settings(customGeocodingUrl = "http://geo.example.com").customGeocodingValidationError()
        )
        assertNull(Settings(customGeocodingUrl = "https://geo.example.com").customGeocodingValidationError())
        assertNull(Settings(customGeocodingUrl = "   ").customGeocodingValidationError())
        assertNull(
            Settings(customGeocodingUrl = "http://geo.example.com", geoEnabled = false)
                .customGeocodingValidationError()
        )
    }

    @Test
    fun geocodingParser_parsesResultsAndRejectsInvalidJson() {
        val json = """
            {
              "results": [
                {
                  "id": 323786,
                  "name": "Ankara",
                  "latitude": 39.91987,
                  "longitude": 32.85427,
                  "country": "Türkiye Cumhuriyeti",
                  "admin1": "Ankara"
                },
                {
                  "id": 2643743,
                  "name": "Londra",
                  "latitude": 51.50853,
                  "longitude": -0.12574,
                  "country": "Birleşik Krallık",
                  "admin1": "England"
                },
                {
                  "name": "Eksik",
                  "latitude": 1.0
                }
              ]
            }
        """.trimIndent()
        val cities = GeocodingParser.parse(json)
        assertEquals(2, cities.size)
        val ankara = cities[0]
        assertEquals("geo:323786", ankara.id)
        assertEquals("Ankara", ankara.name)
        assertEquals("Türkiye Cumhuriyeti", ankara.country)
        assertEquals(39.91987, ankara.latitude, 0.0001)
        val london = cities[1]
        assertEquals("Londra", london.name)
        assertEquals("England, Birleşik Krallık", london.region)
        assertEquals("geo:2643743", london.id)
        assertTrue(GeocodingParser.parse("{}").isEmpty())

        try {
            GeocodingParser.parse("bozuk")
            fail("Parse hatası bekleniyordu")
        } catch (e: WeatherException) {
            assertEquals(WeatherError.Parse, e.error)
        }
        assertNotNull(Settings().toString())
    }
}
