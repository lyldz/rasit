package com.lyldz.rasit

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import com.lyldz.rasit.alerts.AlertKind
import com.lyldz.rasit.alerts.AlertRecord
import com.lyldz.rasit.alerts.AlertState
import com.lyldz.rasit.alerts.DataStoreAlertStateStore
import com.lyldz.rasit.alerts.WeatherAlertEvaluator
import com.lyldz.rasit.alerts.decodeCityAlertRecords
import com.lyldz.rasit.alerts.encodeCityAlertRecords
import com.lyldz.rasit.data.UpdateInfo
import com.lyldz.rasit.data.Updater
import com.lyldz.rasit.data.cache.CacheFreshness
import com.lyldz.rasit.data.cache.WeatherCacheCodec
import com.lyldz.rasit.data.cache.DataStoreWeatherCacheStore
import com.lyldz.rasit.data.cities.TurkeyCity
import com.lyldz.rasit.data.geocoding.GeocodingParser
import com.lyldz.rasit.data.local.CityCodec
import com.lyldz.rasit.data.local.PrefKeys
import com.lyldz.rasit.data.local.toSettings
import com.lyldz.rasit.data.location.LocationProviderPolicy
import com.lyldz.rasit.data.model.AirQuality
import com.lyldz.rasit.data.model.CachedWeather
import com.lyldz.rasit.data.model.CurrentWeather
import com.lyldz.rasit.data.model.DailyPoint
import com.lyldz.rasit.data.model.Forecast
import com.lyldz.rasit.data.model.HourlyPoint
import com.lyldz.rasit.data.model.SavedCity
import com.lyldz.rasit.data.model.Settings
import com.lyldz.rasit.data.model.TempUnit
import com.lyldz.rasit.data.model.WeatherDataSource
import com.lyldz.rasit.data.model.WeatherError
import com.lyldz.rasit.data.model.WeatherException
import com.lyldz.rasit.data.model.WindUnit
import com.lyldz.rasit.data.repository.DefaultWeatherRepository
import com.lyldz.rasit.data.weather.ForecastSelector
import com.lyldz.rasit.data.weather.OpenMeteoParser
import com.lyldz.rasit.data.weather.OpenMeteoWeatherDataSource
import com.lyldz.rasit.util.Coordinates
import com.lyldz.rasit.util.TimeFormat
import com.lyldz.rasit.util.Units
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap

class TearIntegrityTest {

    // ------------------------------------------------------------------ Pass 1: formatting

    @Test
    fun units_nonFiniteAndLargeValuesAndNegativeZero() {
        assertEquals("—", Units.formatTemp(Double.POSITIVE_INFINITY, TempUnit.CELSIUS))
        assertEquals("—", Units.formatTemp(Double.NEGATIVE_INFINITY, TempUnit.CELSIUS))
        assertEquals("—", Units.formatTemp(Double.NaN, TempUnit.CELSIUS))
        assertEquals("10000000000000000000°", Units.formatTemp(1e19, TempUnit.CELSIUS))
        assertEquals("—", Units.formatWind(Double.POSITIVE_INFINITY, WindUnit.KMH))
        assertEquals("—", Units.formatWindNumber(Double.NEGATIVE_INFINITY, WindUnit.MS))
        assertEquals("—", Units.formatPrecip(Double.POSITIVE_INFINITY))
        assertEquals("—", Units.formatPressure(Double.NEGATIVE_INFINITY))
        assertEquals("—", Units.formatUv(Double.POSITIVE_INFINITY))
        assertEquals("—", Units.formatConcentration(Double.POSITIVE_INFINITY))
        assertEquals("—", Units.formatPollen(Double.NEGATIVE_INFINITY))

        assertEquals("0", Units.formatNumber(-0.0, 0))
        assertEquals("0,0", Units.formatNumber(-0.0, 1))
        assertEquals("0", Units.formatNumber(-0.4, 0))
        assertEquals("0 km/sa", Units.formatWind(-0.0, WindUnit.KMH))
        assertEquals("0,0 mm", Units.formatPrecip(-0.0))
        assertEquals("0 hPa", Units.formatPressure(-0.0))
        assertEquals("0,0", Units.formatUv(-0.0))
        assertEquals("0,0 µg/m³", Units.formatConcentration(-0.0))
        assertEquals("0 tane/m³", Units.formatPollen(-0.0))
        assertEquals("0°", Units.formatTemp(-0.2, TempUnit.CELSIUS))

        assertEquals("Veri yok", Units.uvCategory(Double.NaN))
        assertEquals("Veri yok", Units.uvCategory(Double.POSITIVE_INFINITY))
        assertEquals("Veri yok", Units.uvCategory(Double.NEGATIVE_INFINITY))
    }

    @Test
    fun units_temperatureRoundingMatchesFormatNumber() {
        assertEquals("-1°", Units.formatTemp(-0.5, TempUnit.CELSIUS))
        assertEquals("-3°", Units.formatTemp(-2.5, TempUnit.CELSIUS))
        assertEquals("3°", Units.formatTemp(2.5, TempUnit.CELSIUS))
        for (half in -10..10) {
            val value = half + 0.5
            assertEquals("${Units.formatNumber(value, 0)}°", Units.formatTemp(value, TempUnit.CELSIUS))
        }
    }

    @Test
    fun timeFormat_shortDateCalendarValidationAndRadarEpochExtremes() {
        assertEquals("—", TimeFormat.formatShortDate("2025-01-00"))
        assertEquals("—", TimeFormat.formatShortDate("2026-02-30"))
        assertEquals("—", TimeFormat.formatShortDate("2026-12-32"))
        assertEquals("29 Ara", TimeFormat.formatShortDate("2026-12-29"))
        assertEquals("1 Oca", TimeFormat.formatShortDate("2027-01-01"))

        val utc = ZoneId.of("UTC")
        assertEquals("—", TimeFormat.formatRadarClock(Long.MIN_VALUE, utc))
        assertEquals("—", TimeFormat.formatRadarDateTime(Long.MAX_VALUE, utc))
        assertEquals("—", TimeFormat.formatRadarClock(Long.MAX_VALUE, utc))
    }

    // ------------------------------------------------------------------ Pass 2: selectors / cache / coords

    private fun hourly(time: String, temp: Double = 5.0, code: Int = 3) = HourlyPoint(
        time = time,
        temperatureC = temp,
        precipitationProbability = 70,
        precipitationMm = 1.0,
        weatherCode = code,
        uvIndex = 0.5,
        humidityPercent = 60,
        windSpeedKmh = 5.0,
        windGustsKmh = 8.0,
        isDay = true
    )

    private fun daily(date: String, max: Double = 10.0, min: Double = 2.0) = DailyPoint(
        date = date,
        weatherCode = 2,
        tempMaxC = max,
        tempMinC = min,
        precipitationSumMm = 0.0,
        precipitationProbabilityMax = 10,
        sunrise = "${date}T08:28",
        sunset = "${date}T17:43",
        uvIndexMax = 2.0,
        windMaxKmh = 10.0,
        windGustsMaxKmh = 15.0
    )

    private fun forecast(
        currentTime: String = "2026-12-29T08:30",
        hourly: List<HourlyPoint> = emptyList(),
        daily: List<DailyPoint> = emptyList(),
        temp: Double = 7.0
    ) = Forecast(
        timezone = "Europe/Istanbul",
        utcOffsetSeconds = 10800,
        fetchedAt = 1234L,
        latitude = 41.0,
        longitude = 29.0,
        current = CurrentWeather(
            time = currentTime,
            temperatureC = temp,
            apparentTemperatureC = temp - 1,
            humidityPercent = 60,
            precipitationMm = 0.0,
            weatherCode = 2,
            cloudCoverPercent = 30,
            pressureHpa = 1015.0,
            windSpeedKmh = 5.0,
            windGustsKmh = 8.0,
            windDirectionDeg = 90,
            isDay = true,
            dewPointC = temp - 3
        ),
        hourly = hourly,
        daily = daily
    )

    @Test
    fun forecastSelector_rejectsStaleHoursAndMatchesTodayDate() {
        val stale = forecast(
            currentTime = "2026-12-31T01:30",
            hourly = listOf(hourly("2026-12-31T00:00"))
        )
        assertTrue(ForecastSelector.next24Hours(stale).isEmpty())

        val mixed = forecast(
            currentTime = "2026-12-31T01:30",
            hourly = listOf(
                hourly("2026-12-31T00:00"),
                hourly("2026-12-31T01:00"),
                hourly("2026-12-31T02:00")
            )
        )
        assertEquals(
            listOf("2026-12-31T01:00", "2026-12-31T02:00"),
            ForecastSelector.next24Hours(mixed).map { it.time }
        )

        val todayForecast = forecast(
            currentTime = "2026-12-15T08:30",
            daily = listOf(daily("2026-12-14", 14.0, 4.0), daily("2026-12-15", 15.0, 5.0))
        )
        assertEquals("2026-12-15", ForecastSelector.today(todayForecast)?.date)
        assertEquals(15.0, ForecastSelector.today(todayForecast)!!.tempMaxC!!, 0.0)

        val miss = forecast(
            currentTime = "2026-12-16T08:30",
            daily = listOf(daily("2026-12-14"), daily("2026-12-15"))
        )
        assertNull(ForecastSelector.today(miss))
    }

    @Test
    fun cacheFreshnessAndAlertCooldownSaturateLongOverflow() {
        assertEquals(Long.MAX_VALUE, CacheFreshness.ageMs(Long.MIN_VALUE, 0L))
        assertEquals(0L, CacheFreshness.ageMs(0L, Long.MIN_VALUE))
        assertFalse(CacheFreshness.isFresh(Long.MIN_VALUE, 0L, 0L))
        assertTrue(CacheFreshness.isStale(Long.MIN_VALUE, 0L, 3_600_000L))

        val f = forecast(
            currentTime = "2026-12-29T08:30",
            hourly = listOf(hourly("2026-12-29T09:00"))
        )
        val alerts = WeatherAlertEvaluator.evaluate(
            forecast = f,
            settings = Settings(notificationsEnabled = true, severeWeatherEnabled = false),
            state = AlertState(lastRainAt = Long.MIN_VALUE),
            now = 0L,
            cityName = "İstanbul"
        )
        assertTrue(alerts.any { it.kind == AlertKind.RAIN })
    }

    @Test
    fun alertStateStore_persistsPerCityRecordsAndLegacyKeysStillLoad() = runBlocking {
        val now = 1_800_000_000_000L
        val base = forecast(
            currentTime = "2026-12-29T08:30",
            hourly = listOf(hourly("2026-12-29T09:00"))
        )
        val settings = Settings(rainThresholdPercent = 50)

        // Şehir bazlı kayıt diske yazılıp geri okunur; cooldown aynı şehirde korunur.
        val store = DataStoreAlertStateStore(InMemoryPrefsDataStore())
        val alerts = WeatherAlertEvaluator.evaluate(base, settings, AlertState(), now, "İstanbul", "tr:34")
        assertEquals(1, alerts.count { it.kind == AlertKind.RAIN })
        val advanced = WeatherAlertEvaluator.advanceState(AlertState(), alerts, now)
        store.save(advanced)

        val loaded = store.load()
        assertEquals(now, loaded.lastRainAt)
        assertEquals("rain:tr:34:2026-12-29T09", loaded.lastRainSignature)
        assertEquals("rain:tr:34:2026-12-29T09", loaded.rainByCity["tr:34"]?.signature)
        assertEquals(now, loaded.rainByCity["tr:34"]?.at)
        assertTrue(loaded.severeByCity.isEmpty())

        assertTrue(
            WeatherAlertEvaluator.evaluate(base, settings, loaded, now + 1000L, "İstanbul", "tr:34").isEmpty()
        )
        assertEquals(
            1,
            WeatherAlertEvaluator.evaluate(base, settings, loaded, now + 1000L, "Ankara", "tr:06")
                .count { it.kind == AlertKind.RAIN }
        )

        // Eski sürümden kalan yalnız ALERT_LAST_* kayıtları da okunur (şehir bilgisi yok).
        val legacyPrefs = InMemoryPrefsDataStore()
        legacyPrefs.updateData {
            preferencesOf(
                PrefKeys.ALERT_LAST_RAIN_AT to (now - 4L * 60L * 60L * 1000L).toString(),
                PrefKeys.ALERT_LAST_RAIN_SIG to "rain:2026-12-29T09"
            )
        }
        val legacyLoaded = DataStoreAlertStateStore(legacyPrefs).load()
        assertEquals(now - 4L * 60L * 60L * 1000L, legacyLoaded.lastRainAt)
        assertEquals("rain:2026-12-29T09", legacyLoaded.lastRainSignature)
        assertTrue(legacyLoaded.rainByCity.isEmpty())
        // Eski biçim aynı olay imzası (olay anahtarı) geriye uyumlu susturulur.
        assertTrue(
            WeatherAlertEvaluator.evaluate(base, settings, legacyLoaded, now, "İstanbul").none { it.kind == AlertKind.RAIN }
        )
    }

    @Test
    fun alertStateCodec_roundTripsAndSkipsCorruptEntries() {
        val records = mapOf(
            "tr:34" to AlertRecord(at = 1_800_000_000_000L, signature = "rain:tr:34:2026-12-29T09"),
            "İstanbul" to AlertRecord(at = 42L, signature = null),
            "Ankara" to AlertRecord(at = 0L, signature = "severe:Ankara:2026-12-29T10")
        )
        val encoded = encodeCityAlertRecords(records)
        assertEquals(records, decodeCityAlertRecords(encoded))
        assertEquals("", encodeCityAlertRecords(emptyMap()))
        assertEquals(emptyMap<String, AlertRecord>(), decodeCityAlertRecords(null))
        assertEquals(emptyMap<String, AlertRecord>(), decodeCityAlertRecords("   "))
        // Bozuk/eksik parçalar atlanır; geçerli kayıtlar korunur.
        val mixed = "$encoded;bozuk;%.%%.5;abc.def.xyz;onlytwo.1"
        val decoded = decodeCityAlertRecords(mixed)
        assertEquals(records, decoded)
    }

    @Test
    fun coordinates_areValidatedAndStrictPrimitivesRejected() {
        assertFalse(Coordinates.isValid(-200.0, -200.0))
        assertFalse(Coordinates.isValid(Double.NaN, 29.0))
        assertFalse(Coordinates.isValid(41.0, Double.POSITIVE_INFINITY))
        assertTrue(Coordinates.isValid(41.0, 29.0))

        assertTrue(
            GeocodingParser.parse(
                """{"results":[{"id":1,"name":"X","latitude":-200,"longitude":-200}]}"""
            ).isEmpty()
        )
        assertTrue(
            GeocodingParser.parse(
                """{"results":[{"id":1,"name":"X","latitude":"41.5","longitude":29}]}"""
            ).isEmpty()
        )
        assertTrue(CityCodec.decode("""[{"id":"a","name":"A","lat":-200,"lon":-200}]""").isEmpty())
        assertTrue(CityCodec.decode("""[{"id":"a","name":"A","lat":"41.5","lon":29}]""").isEmpty())
        assertTrue(CityCodec.decode("""[{"id":null,"name":null,"lat":41,"lon":29}]""").isEmpty())

        val source = OpenMeteoWeatherDataSource(Settings())
        try {
            source.buildForecastUrl(Double.NaN, 29.0)
            fail("Geçersiz koordinat URL üretmemeliydi")
        } catch (_: IllegalArgumentException) {
            // beklenen
        }
        assertEquals(
            TurkeyCity("tr:6", "Ankara", "Ankara", "il", 39.93, 32.85).id,
            "tr:6"
        )
    }

    // ------------------------------------------------------------------ Pass 3: JSON / codecs / updater

    @Test
    fun parser_strictTypesNonFiniteNullAndIntMin() {
        val badTemp = """{"current":{"time":"2026-12-29T08:30","temperature_2m":"7.5","weather_code":61}}"""
        try {
            OpenMeteoParser.parseForecast(badTemp, 1L)
            fail("Sayısal string sıcaklık reddedilmeliydi")
        } catch (e: WeatherException) {
            assertEquals(WeatherError.Parse, e.error)
        }

        val badNonFinite = """{"current":{"time":"2026-12-29T08:30","temperature_2m":1e999,"weather_code":61}}"""
        try {
            OpenMeteoParser.parseForecast(badNonFinite, 1L)
            fail("Sonlu olmayan sayı reddedilmeliydi")
        } catch (e: WeatherException) {
            assertEquals(WeatherError.Parse, e.error)
        }

        val mixed = OpenMeteoParser.parseForecast(
            """{
              "timezone": null,
              "current": {"time": null, "temperature_2m": 7, "relative_humidity_2m": "86",
                          "weather_code": -2147483648, "is_day": "0"},
              "hourly": {"time": ["2026-12-29T08:00"], "temperature_2m": [7],
                         "weather_code": ["61"], "is_day": ["0"]}
            }""".trimIndent(),
            1L
        )
        assertEquals("Europe/Istanbul", mixed.timezone)
        assertEquals("", mixed.current.time)
        assertNull(mixed.current.humidityPercent)
        assertEquals(Int.MIN_VALUE, mixed.current.weatherCode)
        assertNull(mixed.hourly[0].weatherCode)
        assertTrue(mixed.hourly[0].isDay)

        val greedyNight = OpenMeteoParser.parseForecast(
            """{"current":{"time":"t","temperature_2m":7,"weather_code":-2147483648,
                 "is_day":0},"hourly":{"time":["2026-12-29T08:00"],"temperature_2m":[7],
                 "weather_code":[-2147483648],"is_day":[0]}}""".trimIndent(),
            1L
        )
        assertEquals(Int.MIN_VALUE, greedyNight.current.weatherCode)
        assertEquals(Int.MIN_VALUE, greedyNight.hourly[0].weatherCode)
        assertFalse(greedyNight.current.isDay)
        assertFalse(greedyNight.hourly[0].isDay)
    }

    private fun sampleCached(temp: Double = 7.0, weatherCode: Int = 61): CachedWeather =
        CachedWeather(
            forecast = forecast(temp = temp).copy(
                current = forecast(temp = temp).current.copy(weatherCode = weatherCode),
                hourly = listOf(hourly("2026-12-29T08:00", temp, weatherCode)),
                daily = listOf(daily("2026-12-29"))
            ),
            airQuality = AirQuality(
                time = "2026-12-29T08:00",
                europeanAqi = Int.MIN_VALUE,
                pm25 = 1.0, pm10 = 2.0, ozone = 3.0, nitrogenDioxide = 4.0,
                alderPollen = 0.0, birchPollen = null, grassPollen = 0.0,
                mugwortPollen = 0.0, olivePollen = 0.0, ragweedPollen = 0.0
            ),
            fetchedAt = 1234L
        )

    @Test
    fun cacheCodec_strictTypesPreservesIntMinAndRejectsNonFinite() {
        val cached = sampleCached(weatherCode = Int.MIN_VALUE)
        val encoded = WeatherCacheCodec.encode(cached)
        val decoded = WeatherCacheCodec.decode(encoded)
        assertNotNull(decoded)
        assertEquals(Int.MIN_VALUE, decoded!!.airQuality!!.europeanAqi)
        assertEquals(Int.MIN_VALUE, decoded.forecast.current.weatherCode)

        val strictRaw = """{"v":1,"fetchedAt":"123","forecast":{"timezone":null,"utcOffsetSeconds":10800,
            "fetchedAt":456,"latitude":41,"longitude":29,"current":{"time":null,"temperatureC":7,
            "apparentTemperatureC":7,"humidityPercent":"86","weatherCode":0,"windSpeedKmh":0,"isDay":true},
            "hourly":[],"daily":[]}}""".trimIndent()
        val strict = WeatherCacheCodec.decode(strictRaw)
        assertNotNull(strict)
        assertEquals(456L, strict!!.fetchedAt)
        assertNull(strict.forecast.current.humidityPercent)
        assertEquals("", strict.forecast.current.time)
        assertEquals("Europe/Istanbul", strict.forecast.timezone)

        val nonFinite = sampleCached().copy(
            forecast = sampleCached().forecast.copy(
                current = sampleCached().forecast.current.copy(temperatureC = Double.POSITIVE_INFINITY)
            )
        )
        try {
            WeatherCacheCodec.encode(nonFinite)
            fail("Sonlu olmayan değer kodlanmamalıydı")
        } catch (_: IllegalArgumentException) {
            // beklenen
        }
        assertNull(
            WeatherCacheCodec.decode(
                """{"forecast":{"current":{"temperatureC":1e999,"windSpeedKmh":0,"weatherCode":0}}}"""
            )
        )
        assertEquals(95, preferencesOf(intPreferencesKey("settings_rain_threshold") to 999).toSettings().rainThresholdPercent)
        assertEquals(50, preferencesOf(stringPreferencesKey("settings_rain_threshold") to "75").toSettings().rainThresholdPercent)
        assertEquals("SYSTEM", preferencesOf(intPreferencesKey("settings_theme") to 42).toSettings().theme.name)
    }

    @Test
    fun updater_strictReleaseJsonOverflowSafeVersionsAndTrustedUrlTraversal() {
        val releases = Updater.parseReleases(
            """[
              {"tag_name":null,"body":null,"assets":[{"name":"app-release.apk",
                "browser_download_url":"https://github.com/lyldz/rasit/releases/download/v1/app-release.apk","size":10}]},
              {"tag_name":123,"body":"x","assets":[{"name":"app-release.apk",
                "browser_download_url":"https://github.com/lyldz/rasit/releases/download/v1/app-release.apk","size":10}]},
              {"tag_name":"v1","body":123,"assets":[{"name":"app-release.apk",
                "browser_download_url":"https://github.com/lyldz/rasit/releases/download/v1/app-release.apk","size":10}]}
            ]""".trimIndent()
        )
        assertEquals(1, releases.size)
        assertEquals("v1", releases[0].version)
        assertEquals("", releases[0].notes)

        assertTrue(Updater.isNewer("0.0.2147483648", "0.0.1"))
        assertTrue(Updater.isNewer("9999999999.0.0", "2147483647.0.0"))
        val selected = Updater.selectUpdate(
            listOf(
                UpdateInfo("0.0.0", "https://github.com/lyldz/rasit/releases/download/v1/app-release.apk", "", 1),
                UpdateInfo("2147483648.0.0", "https://github.com/lyldz/rasit/releases/download/v1/app-release.apk", "", 1)
            )
        )
        assertEquals("2147483648.0.0", selected?.version)

        val trusted = "https://github.com/lyldz/rasit/releases/download/v1/app-release.apk"
        assertTrue(Updater.isTrustedUrl(trusted))
        assertFalse(Updater.isTrustedUrl("https://github.com/lyldz/rasit/releases/download/../evil.apk"))
        assertFalse(Updater.isTrustedUrl("https://github.com/lyldz/rasit/releases/download/v1/%2e%2e"))
        assertFalse(
            Updater.isTrustedUrl(
                "https://github.com/lyldz/rasit/releases/download/v1/..%2f..%2fother%2freleases%2fdownload%2fv2%2fevil.apk"
            )
        )
        assertFalse(
            Updater.isTrustedUrl(
                "https://github.com/lyldz/rasit/releases/download/v1/app-release.apk%2F..%2Fother"
            )
        )
    }

    // ------------------------------------------------------------------ Pass 4: repository / races

    private class InMemoryPrefsDataStore : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        private val mutex = Mutex()
        override val data: Flow<Preferences> = state
        override suspend fun updateData(
            transform: suspend (Preferences) -> Preferences
        ): Preferences = mutex.withLock {
            val next = transform(state.value)
            state.value = next
            next
        }
    }

    private class WriteFailingDataStore : DataStore<Preferences> {
        override val data: Flow<Preferences> = flowOf(emptyPreferences())
        override suspend fun updateData(
            transform: suspend (Preferences) -> Preferences
        ): Preferences = throw CorruptionException("bozuk cache", null)
    }

    private inner class GatedSource(
        private val marker: Int,
        private val started: CompletableDeferred<Unit>,
        private val gate: CompletableDeferred<Unit>
    ) : WeatherDataSource {
        override suspend fun fetchForecast(latitude: Double, longitude: Double): Forecast {
            started.complete(Unit)
            gate.await()
            val base = forecast(temp = marker.toDouble())
            return base
        }

        override suspend fun fetchAirQuality(latitude: Double, longitude: Double): AirQuality =
            throw WeatherException(WeatherError.Network)
    }

    @Test
    fun repository_cacheWriteFailureDoesNotMaskSuccessfulFetch() = runBlocking {
        val store = DataStoreWeatherCacheStore(WriteFailingDataStore())
        val repository = DefaultWeatherRepository(store) { _ ->
            object : WeatherDataSource {
                override suspend fun fetchForecast(latitude: Double, longitude: Double): Forecast =
                    forecast(temp = 7.0)

                override suspend fun fetchAirQuality(latitude: Double, longitude: Double): AirQuality =
                    throw WeatherException(WeatherError.Network)
            }
        }
        val city = SavedCity("c1", "A", "R", "T", 41.0, 29.0)
        val outcome = repository.refresh(city, Settings(customServerUrl = "https://m1.example"))
        assertNull(outcome.error)
        assertEquals(7.0, outcome.cached!!.forecast.current.temperatureC, 0.0)
    }

    @Test
    fun repository_concurrentRefreshLetsLatestStartedGenerationWin() = runBlocking {
        val gates = mapOf(1 to CompletableDeferred<Unit>(), 2 to CompletableDeferred<Unit>())
        val started = mapOf(1 to CompletableDeferred<Unit>(), 2 to CompletableDeferred<Unit>())
        val store = DataStoreWeatherCacheStore(InMemoryPrefsDataStore())
        val repository = DefaultWeatherRepository(store) { settings ->
            val marker = Regex("m(\\d+)").find(settings.customServerUrl)!!.groupValues[1].toInt()
            GatedSource(marker, started.getValue(marker), gates.getValue(marker))
        }
        val city = SavedCity("c1", "A", "R", "T", 41.0, 29.0)
        val outcomes = ConcurrentHashMap<Int, Any>()
        val job1 = launch(Dispatchers.Default) {
            outcomes[1] = repository.refresh(city, Settings(customServerUrl = "https://m1.example"))
        }
        withTimeout(5_000) { started.getValue(1).await() }
        val job2 = launch(Dispatchers.Default) {
            outcomes[2] = repository.refresh(city, Settings(customServerUrl = "https://m2.example"))
        }
        withTimeout(5_000) { started.getValue(2).await() }
        gates.getValue(2).complete(Unit)
        withTimeout(5_000) { job2.join() }
        gates.getValue(1).complete(Unit)
        withTimeout(5_000) { job1.join() }
        val cached = repository.loadCached("c1")
        assertEquals(2.0, cached!!.forecast.current.temperatureC, 0.0)
        assertEquals(setOf(1, 2), outcomes.keys)
    }

    @Test
    fun dataStoreWeatherCacheStore_saveLoadRemoveRoundTripKeepsLegacyKeyFormat() = runBlocking {
        val dataStore = InMemoryPrefsDataStore()
        val store = DataStoreWeatherCacheStore(dataStore)
        val cached = sampleCached()

        assertNull(store.load("tr:34"))
        store.save("tr:34", cached)
        assertEquals(cached, store.load("tr:34"))
        // Eski sürümle aynı sanitize anahtarı (`weather_tr_34`) geriye uyumlu kalır.
        assertNotNull(dataStore.data.first()[stringPreferencesKey("weather_tr_34")])

        store.remove("tr:34")
        assertNull(store.load("tr:34"))
        // Olmayan anahtarı kaldırmak hata vermez.
        store.remove("tr:34")
    }

    @Test
    fun locationPolicy_prefersFusedAndGpsBeforeNetworkAndSharesBudget() {
        // P2-13: taze konumda NETWORK tek başına denenmez; FUSED → GPS → NETWORK önceliği.
        assertEquals(
            listOf("fused", "gps", "network"),
            LocationProviderPolicy.FRESH_PROVIDER_PRIORITY
        )
        assertEquals(
            listOf("fused", "gps", "network", "passive"),
            LocationProviderPolicy.LAST_KNOWN_PROVIDER_PRIORITY
        )
        assertEquals(
            listOf("fused", "gps", "network"),
            LocationProviderPolicy.enabledFreshProviders { true }
        )
        assertEquals(
            listOf("gps", "network"),
            LocationProviderPolicy.enabledFreshProviders { it != "fused" }
        )
        // Yalnız NETWORK açıksa bile liste ağ sağlayıcısıyla sınırlı kalır (fallback yine son bilinen).
        assertEquals(
            listOf("network"),
            LocationProviderPolicy.enabledFreshProviders { it == "network" }
        )
        assertTrue(LocationProviderPolicy.enabledFreshProviders { false }.isEmpty())

        // 10 sn toplam bütçe sağlayıcılara paylaştırılır; hiçbir dilim kalan süreyi aşmaz.
        assertEquals(3_333L, LocationProviderPolicy.sliceTimeoutMs(10_000L, 3))
        assertEquals(5_000L, LocationProviderPolicy.sliceTimeoutMs(10_000L, 2))
        assertEquals(10_000L, LocationProviderPolicy.sliceTimeoutMs(10_000L, 1))
        assertEquals(1_000L, LocationProviderPolicy.sliceTimeoutMs(1_000L, 3))
        assertEquals(0L, LocationProviderPolicy.sliceTimeoutMs(0L, 2))
        assertEquals(10_000L, LocationProviderPolicy.LOCATION_TIMEOUT_MS)
        assertEquals(5L * 60L * 1000L, LocationProviderPolicy.RECENT_LOCATION_MS)
    }
}
