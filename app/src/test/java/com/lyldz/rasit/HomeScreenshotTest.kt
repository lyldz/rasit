package com.lyldz.rasit

import android.os.SystemClock
import android.provider.Settings as AndroidSettings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.lyldz.rasit.alerts.WeatherAlertEvaluator
import com.lyldz.rasit.data.model.AirQuality
import com.lyldz.rasit.data.model.CachedWeather
import com.lyldz.rasit.data.model.CurrentWeather
import com.lyldz.rasit.data.model.DailyPoint
import com.lyldz.rasit.data.model.Forecast
import com.lyldz.rasit.data.model.HourlyPoint
import com.lyldz.rasit.data.model.Minutely15Point
import com.lyldz.rasit.data.model.SavedCity
import com.lyldz.rasit.data.model.Settings
import com.lyldz.rasit.data.model.TempUnit
import com.lyldz.rasit.data.model.ThemeMode
import com.lyldz.rasit.data.model.WeatherError
import com.lyldz.rasit.data.model.WindUnit
import com.lyldz.rasit.ui.HomeState
import com.lyldz.rasit.ui.components.AirQualitySheetContent
import com.lyldz.rasit.ui.components.WeatherAlertsSheetContent
import com.lyldz.rasit.ui.screens.HomeScreen
import com.lyldz.rasit.ui.theme.LocalRasitPalette
import com.lyldz.rasit.ui.theme.RasitTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant
import java.time.LocalDate
import java.util.Locale
import java.util.TimeZone

/**
 * Ana ekranın ortak deterministik fixture'ı (v0.2.0).
 *
 * `current.time = 2026-12-29T12:30`, `now = 09:30Z`, `fetchedAt = 09:20Z` (taze);
 * `minutely_15` 12:45'te yağışlı → şerit "Yakında yağış · 12:45"; `daily` 28 Ara (dün) +
 * 29 Ara (bugün) ... ile gelir → "Düne göre 2° daha sıcak" ve Günlük 10 satır.
 */
internal object HomeTestFixtures {
    val NOW_MS: Long = Instant.parse("2026-12-29T09:30:00Z").toEpochMilli()
    val FETCHED_AT: Long = Instant.parse("2026-12-29T09:20:00Z").toEpochMilli()

    val istanbul = SavedCity(
        id = "tr:34",
        name = "İstanbul",
        region = "İstanbul, Türkiye",
        country = "Türkiye",
        latitude = 41.0138,
        longitude = 28.9497
    )

    val ankara = SavedCity(
        id = "tr:06",
        name = "Ankara",
        region = "Ankara, Türkiye",
        country = "Türkiye",
        latitude = 39.9334,
        longitude = 32.8597
    )

    fun settings(themeMode: ThemeMode = ThemeMode.LIGHT): Settings = Settings(
        theme = themeMode,
        tempUnit = TempUnit.CELSIUS,
        windUnit = WindUnit.KMH
    )

    fun cached(
        city: SavedCity = istanbul,
        fetchedAt: Long = FETCHED_AT,
        temperatureC: Double = 7.4,
        airQuality: AirQuality? = defaultAirQuality()
    ): CachedWeather {
        val forecast = Forecast(
            timezone = "Europe/Istanbul",
            utcOffsetSeconds = 10_800,
            fetchedAt = fetchedAt,
            latitude = city.latitude,
            longitude = city.longitude,
            current = CurrentWeather(
                time = "2026-12-29T12:30",
                temperatureC = temperatureC,
                apparentTemperatureC = temperatureC - 2.2,
                humidityPercent = 86,
                precipitationMm = 0.4,
                weatherCode = 61,
                cloudCoverPercent = 98,
                pressureHpa = 1017.3,
                windSpeedKmh = 8.2,
                windGustsKmh = 16.2,
                windDirectionDeg = 247,
                isDay = true,
                dewPointC = temperatureC - 2.6
            ),
            hourly = fixedHourly(temperatureC),
            daily = fixedDaily(temperatureC),
            minutely15 = fixedMinutely()
        )
        return CachedWeather(
            forecast = forecast,
            airQuality = airQuality,
            fetchedAt = fetchedAt,
            airQualityFailed = false
        )
    }

    /** 2 saat önce alınmış bayat önbellek: `current.time` 10:30, `fetchedAt` 07:30Z (10:30 yerel). */
    val STALE_FETCHED_AT: Long = Instant.parse("2026-12-29T07:30:00Z").toEpochMilli()

    fun staleCached(): CachedWeather {
        val base = cached(fetchedAt = STALE_FETCHED_AT)
        val forecast = base.forecast
        fun shiftHour(iso: String, deltaHours: Long): String {
            val dt = java.time.LocalDateTime.parse(iso).plusHours(deltaHours)
            return dt.toString().take(16)
        }
        return base.copy(
            forecast = forecast.copy(
                fetchedAt = STALE_FETCHED_AT,
                current = forecast.current.copy(time = "2026-12-29T10:30"),
                hourly = forecast.hourly.map { it.copy(time = shiftHour(it.time, -2)) },
                minutely15 = forecast.minutely15?.map { it.copy(time = shiftHour(it.time, -2)) }
            )
        )
    }

    fun defaultAirQuality(): AirQuality = AirQuality(
        time = "2026-12-29T12:00",
        europeanAqi = 46,
        pm25 = 20.6,
        pm10 = 28.5,
        ozone = 23.0,
        nitrogenDioxide = 34.7,
        alderPollen = 0.0,
        birchPollen = 2.5,
        grassPollen = null,
        mugwortPollen = 0.0,
        olivePollen = 0.0,
        ragweedPollen = 0.0
    )

    private fun fixedHourly(temperatureC: Double): List<HourlyPoint> {
        val start = LocalDate.of(2026, 12, 29).atTime(12, 0)
        val temps = listOf(
            0.0, 0.4, 0.6, 0.2, -0.4, -1.0, -1.5, -1.9,
            -2.3, -2.6, -2.8, -2.9, -3.0, -3.1, -3.2, -3.3,
            -3.4, -3.4, -3.3, -3.0, -2.2, -1.3, -0.4, 0.4
        )
        val codes = listOf(
            61, 61, 61, 61, 61, 61, 3, 3,
            3, 3, 2, 2, 2, 2, 2, 2,
            2, 2, 2, 2, 3, 61, 61, 3
        )
        val probabilities = listOf(
            70, 60, 50, 40, 30, 25, 20, 15,
            10, 10, 10, 10, 10, 10, 10, 10,
            10, 10, 10, 15, 25, 45, 55, 35
        )
        val precip = listOf(
            0.3, 0.4, 0.2, 0.1, 0.1, 0.0, 0.0, 0.0,
            0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0,
            0.0, 0.0, 0.0, 0.0, 0.0, 0.2, 0.3, 0.1
        )
        val uvs = listOf(
            0.4, 0.2, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0,
            0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0,
            0.0, 0.0, 0.0, 0.0, 0.1, 0.4, 0.7, 0.9
        )
        return (0 until 24).map { index ->
            val time = start.plusHours(index.toLong())
            val hour = time.hour
            HourlyPoint(
                time = "${time.toLocalDate()}T${hour.toString().padStart(2, '0')}:00",
                temperatureC = temperatureC + temps[index],
                precipitationProbability = probabilities[index],
                precipitationMm = precip[index],
                weatherCode = codes[index],
                uvIndex = uvs[index],
                humidityPercent = 86 - (index % 5),
                windSpeedKmh = 6.0 + (index % 4) * 0.8,
                windGustsKmh = 14.0 + (index % 5) * 1.5,
                isDay = hour in 8..17,
                pressureHpa = 1017.3 - (index % 4) * 0.3,
                apparentTemperatureC = temperatureC + temps[index] - 2.0
            )
        }
    }

    /**
     * `past_days=1` düzenli 11 günlük seri: 28 Ara (dün, en yüksek 7,6°) + 29 Ara (bugün,
     * 9,8°) ... Günlük bölümü bugünden itibaren 10 satır gösterir; hero "Düne göre 2° daha
     * sıcak" atomunu üretir.
     */
    private fun fixedDaily(temperatureC: Double): List<DailyPoint> {
        val start = LocalDate.of(2026, 12, 28)
        val delta = temperatureC - 7.4
        val maxTemps = listOf(7.6, 9.8, 10.4, 11.2, 10.6, 9.4, 8.8, 9.6, 11.0, 12.1, 11.4)
        val minTemps = listOf(3.9, 5.1, 4.8, 5.6, 5.2, 4.4, 3.9, 4.2, 5.0, 5.8, 5.4)
        val codes = listOf(3, 61, 3, 2, 2, 3, 61, 61, 2, 0, 2)
        val probabilities = listOf(35, 75, 35, 25, 20, 30, 60, 55, 25, 10, 20)
        return (0 until 11).map { index ->
            val date = start.plusDays(index.toLong())
            DailyPoint(
                date = date.toString(),
                weatherCode = codes[index],
                tempMaxC = maxTemps[index] + delta,
                tempMinC = minTemps[index] + delta,
                precipitationSumMm = listOf(0.6, 3.2, 0.6, 0.2, 0.0, 0.4, 2.4, 1.8, 0.2, 0.0, 0.1)[index],
                precipitationProbabilityMax = probabilities[index],
                sunrise = "${date}T08:28",
                sunset = "${date}T17:43",
                uvIndexMax = listOf(2.1, 2.2, 2.3, 2.4, 2.3, 2.1, 2.0, 2.1, 2.3, 2.5, 2.4)[index],
                windMaxKmh = 13.8,
                windGustsMaxKmh = 26.3
            )
        }
    }

    private fun fixedMinutely(): List<Minutely15Point> = listOf(
        Minutely15Point("2026-12-29T12:45", 0.8, 75, 61),
        Minutely15Point("2026-12-29T13:00", 0.6, 65, 61),
        Minutely15Point("2026-12-29T13:15", 0.2, 45, 61),
        Minutely15Point("2026-12-29T13:30", 0.0, 20, 3)
    )
}

/** Robolectric/Roborazzi ortak kurulumu: sabit saat, dil, saat dilimi, animasyonlar kapalı. */
abstract class HomeGoldenTestBase {
    private lateinit var originalLocale: Locale
    private lateinit var originalTimeZone: TimeZone

    @Before
    fun setUpEnvironment() {
        originalLocale = Locale.getDefault()
        originalTimeZone = TimeZone.getDefault()
        Locale.setDefault(Locale.forLanguageTag("tr-TR"))
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Istanbul"))
        SystemClock.setCurrentTimeMillis(HomeTestFixtures.NOW_MS)
        val app = RuntimeEnvironment.getApplication()
        AndroidSettings.Global.putFloat(
            app.contentResolver,
            AndroidSettings.Global.ANIMATOR_DURATION_SCALE,
            0f
        )
        AndroidSettings.Global.putFloat(
            app.contentResolver,
            AndroidSettings.Global.TRANSITION_ANIMATION_SCALE,
            0f
        )
        AndroidSettings.Global.putFloat(
            app.contentResolver,
            AndroidSettings.Global.WINDOW_ANIMATION_SCALE,
            0f
        )
    }

    @After
    fun tearDownEnvironment() {
        Locale.setDefault(originalLocale)
        TimeZone.setDefault(originalTimeZone)
    }
}

/**
 * KVM'siz deterministik Compose ekran görüntüsü testleri.
 *
 * Saat, saat dilimi, dil, ekran boyutu, font ölçeği, sahte veri ve animasyonlar sabitlenir;
 * açık tema ve saf OLED koyu tema Ana Sayfa görüntüleri Roborazzi golden dosyalarıyla
 * karşılaştırılır. Bu testler gerçek cihaz doğrulamasının yerine geçmez.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    sdk = [36],
    qualifiers = "tr-rTR-w411dp-h915dp-xxhdpi",
    fontScale = 1.0f,
    application = android.app.Application::class
)
class HomeScreenshotTest : HomeGoldenTestBase() {

    @Test
    fun homeLightTheme_matchesGolden() {
        captureHome(ThemeMode.LIGHT, "src/test/screenshots/home_light.png")
    }

    @Test
    fun homeDarkTheme_matchesGolden() {
        captureHome(ThemeMode.DARK, "src/test/screenshots/home_dark.png")
    }

    private fun captureHome(themeMode: ThemeMode, goldenPath: String) {
        val settings = HomeTestFixtures.settings(themeMode)
        val cached = HomeTestFixtures.cached()
        val city = HomeTestFixtures.istanbul
        captureRoboImage(goldenPath) {
            RasitTheme(themeMode = themeMode) {
                val palette = LocalRasitPalette.current
                Box(modifier = Modifier.fillMaxSize().background(palette.background)) {
                    HomeScreen(
                        state = HomeState(
                            city = city,
                            cached = cached,
                            isLoading = false,
                            isRefreshing = false,
                            error = null
                        ),
                        settings = settings,
                        cities = listOf(city),
                        selectedCityId = city.id,
                        onRefresh = {},
                        onSelectCity = {},
                        onOpenCities = {},
                        onOpenSettings = {},
                        initialized = true,
                        wideContent = false,
                        nowMillis = HomeTestFixtures.NOW_MS
                    )
                }
            }
        }
    }
}

/**
 * 360×800 (küçük ekran) golden'ı: Hero + şerit + Saatlik'in tamamı (şerit, eğri, eksen,
 * okuma) ilk ekranda görünür; Günlük başlığı da fold sınırında görünür.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    sdk = [36],
    qualifiers = "tr-rTR-w360dp-h800dp-xxhdpi",
    fontScale = 1.0f,
    application = android.app.Application::class
)
class HomeCompactScreenshotTest : HomeGoldenTestBase() {

    @Test
    fun homeLight360x800_matchesGolden() {
        val settings = HomeTestFixtures.settings(ThemeMode.LIGHT)
        val cached = HomeTestFixtures.cached()
        val city = HomeTestFixtures.istanbul
        captureRoboImage("src/test/screenshots/home_light_360x800.png") {
            RasitTheme(themeMode = ThemeMode.LIGHT) {
                val palette = LocalRasitPalette.current
                Box(modifier = Modifier.fillMaxSize().background(palette.background)) {
                    HomeScreen(
                        state = HomeState(city = city, cached = cached),
                        settings = settings,
                        cities = listOf(city),
                        selectedCityId = city.id,
                        onRefresh = {},
                        onSelectCity = {},
                        onOpenCities = {},
                        onOpenSettings = {},
                        initialized = true,
                        wideContent = false,
                        nowMillis = HomeTestFixtures.NOW_MS
                    )
                }
            }
        }
    }
}

/**
 * Çoklu şehir pager golden'ları (#12 Home): iki şehirli listede başlık altında nokta
 * göstergesi görünür (1 şehirli golden'da görünmez); seçili şehir ikinci sayfa olduğunda
 * `initialPage` doğru sayfayı ve aktif pill'i gösterir.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    sdk = [36],
    qualifiers = "tr-rTR-w411dp-h915dp-xxhdpi",
    fontScale = 1.0f,
    application = android.app.Application::class
)
class HomePagerScreenshotTest : HomeGoldenTestBase() {

    @Test
    fun homePager_firstCitySelected_showsIndicator() {
        val settings = HomeTestFixtures.settings(ThemeMode.LIGHT)
        val first = HomeTestFixtures.istanbul
        val second = HomeTestFixtures.ankara
        capturePager(
            goldenPath = "src/test/screenshots/home_pager_light.png",
            settings = settings,
            selected = first,
            selectedCached = HomeTestFixtures.cached(city = first),
            other = second
        )
    }

    @Test
    fun homePager_secondCitySelected_startsOnSecondPage() {
        val settings = HomeTestFixtures.settings(ThemeMode.LIGHT)
        val first = HomeTestFixtures.istanbul
        val second = HomeTestFixtures.ankara
        capturePager(
            goldenPath = "src/test/screenshots/home_pager_second_light.png",
            settings = settings,
            selected = second,
            selectedCached = HomeTestFixtures.cached(city = second, temperatureC = 4.2),
            other = first
        )
    }

    private fun capturePager(
        goldenPath: String,
        settings: Settings,
        selected: SavedCity,
        selectedCached: CachedWeather,
        other: SavedCity
    ) {
        captureRoboImage(goldenPath) {
            RasitTheme(themeMode = ThemeMode.LIGHT) {
                val palette = LocalRasitPalette.current
                Box(modifier = Modifier.fillMaxSize().background(palette.background)) {
                    HomeScreen(
                        state = HomeState(
                            city = selected,
                            cached = selectedCached,
                            isLoading = false,
                            isRefreshing = false,
                            error = null
                        ),
                        settings = settings,
                        cities = listOf(HomeTestFixtures.istanbul, HomeTestFixtures.ankara),
                        selectedCityId = selected.id,
                        onRefresh = {},
                        onSelectCity = {},
                        onOpenCities = {},
                        onOpenSettings = {},
                        initialized = true,
                        wideContent = false,
                        nowMillis = HomeTestFixtures.NOW_MS,
                        cityCaches = mapOf(other.id to HomeTestFixtures.cached(city = other))
                    )
                }
            }
        }
    }
}

/**
 * Tam sayfa (uzun görünüm) golden'ı: 411 dp genişlikte 2200 dp yükseklikte tüm hiyerarşi
 * tek karede doğrulanır. Amaç, katlanma altında kalan bölümlerin sırasını ve içeriğini
 * (Günlük kalanı → Rasat metrikleri + Gün Işığı → AQI/polen kompakt kartı → künye) OCR ve
 * renk analiziyle kontrol etmektir; gerçek cihaz yüksekliği değildir.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    sdk = [36],
    qualifiers = "tr-rTR-w411dp-h2200dp-xxhdpi",
    fontScale = 1.0f,
    application = android.app.Application::class
)
class HomeFullScreenshotTest : HomeGoldenTestBase() {

    @Test
    fun homeFullPage_light_matchesGolden() {
        val settings = HomeTestFixtures.settings(ThemeMode.LIGHT)
        val cached = HomeTestFixtures.cached()
        val city = HomeTestFixtures.istanbul
        captureRoboImage("src/test/screenshots/home_full_light.png") {
            RasitTheme(themeMode = ThemeMode.LIGHT) {
                val palette = LocalRasitPalette.current
                Box(modifier = Modifier.fillMaxSize().background(palette.background)) {
                    HomeScreen(
                        state = HomeState(city = city, cached = cached),
                        settings = settings,
                        cities = listOf(city),
                        selectedCityId = city.id,
                        onRefresh = {},
                        onSelectCity = {},
                        onOpenCities = {},
                        onOpenSettings = {},
                        initialized = true,
                        wideContent = false,
                        nowMillis = HomeTestFixtures.NOW_MS
                    )
                }
            }
        }
    }
}

/**
 * Sheet içerik golden'ları: `ModalBottomSheet` kendi penceresini açtığı için Roborazzi
 * karesine girmeyebilir; bu yüzden [AirQualitySheetContent] ve [WeatherAlertsSheetContent]
 * doğrudan sheet zemini üzerinde render edilir. Amaç #11 (kirletici + polen + zaman +
 * kaynak) ve #9 (öncelik sırası + hedef aksiyonlar) içeriklerini OCR ile doğrulamaktır.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    sdk = [36],
    qualifiers = "tr-rTR-w411dp-h915dp-xxhdpi",
    fontScale = 1.0f,
    application = android.app.Application::class
)
class HomeSheetScreenshotTest : HomeGoldenTestBase() {

    @Test
    fun aqiSheet_light_matchesGolden() {
        val air = HomeTestFixtures.defaultAirQuality().copy(
            alderPollen = 1.0,
            birchPollen = 2.5,
            grassPollen = 12.4,
            mugwortPollen = 0.0,
            olivePollen = 0.0,
            ragweedPollen = 0.0
        )
        captureRoboImage("src/test/screenshots/aqi_sheet_light.png") {
            RasitTheme(themeMode = ThemeMode.LIGHT) {
                val palette = LocalRasitPalette.current
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(palette.background)
                        .padding(top = 12.dp)
                ) {
                    AirQualitySheetContent(air = air, onDismiss = {})
                }
            }
        }
    }

    @Test
    fun alertsSheet_light_matchesGolden() {
        val cached = HomeTestFixtures.cached()
        val city = HomeTestFixtures.istanbul
        val settings = HomeTestFixtures.settings(ThemeMode.LIGHT)
        // Yağış (HIGH) + kötü AQI (MODERATE, 68): uyarılar sheet'inde iki sıralı sinyal ve
        // farklı hedef aksiyonlar ("Radar'da gör", "Hava kalitesi") görünür.
        val decision = WeatherAlertEvaluator.bannerDecision(
            forecast = cached.forecast,
            airQuality = cached.airQuality?.copy(europeanAqi = 68),
            settings = settings,
            now = HomeTestFixtures.NOW_MS,
            cityName = city.name
        ) ?: error("Fixture en az bir şerit sinyali üretmeli")
        assertEquals(2, decision.ranked.size)
        captureRoboImage("src/test/screenshots/alerts_sheet_light.png") {
            RasitTheme(themeMode = ThemeMode.LIGHT) {
                val palette = LocalRasitPalette.current
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(palette.background)
                        .padding(top = 12.dp)
                ) {
                    WeatherAlertsSheetContent(decision = decision, onAction = {}, onDismiss = {})
                }
            }
        }
    }
}

/**
 * Geniş düzen (≥1000 dp) golden'ı: sol sütun Hero → şerit → Saatlik → Günlük; sağ sütun
 * Rasat (metrikler + gün ışığı) → AQI kartı → künye sırasını korur.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    sdk = [36],
    qualifiers = "tr-rTR-w1200dp-h900dp-xxhdpi",
    fontScale = 1.0f,
    application = android.app.Application::class
)
class HomeWideScreenshotTest : HomeGoldenTestBase() {

    @Test
    fun homeWide_light_matchesGolden() {
        val settings = HomeTestFixtures.settings(ThemeMode.LIGHT)
        val cached = HomeTestFixtures.cached()
        val city = HomeTestFixtures.istanbul
        captureRoboImage("src/test/screenshots/home_wide_light.png") {
            RasitTheme(themeMode = ThemeMode.LIGHT) {
                val palette = LocalRasitPalette.current
                Box(modifier = Modifier.fillMaxSize().background(palette.background)) {
                    HomeScreen(
                        state = HomeState(city = city, cached = cached),
                        settings = settings,
                        cities = listOf(city),
                        selectedCityId = city.id,
                        onRefresh = {},
                        onSelectCity = {},
                        onOpenCities = {},
                        onOpenSettings = {},
                        initialized = true,
                        wideContent = true,
                        nowMillis = HomeTestFixtures.NOW_MS
                    )
                }
            }
        }
    }
}

/**
 * Bayat önbellek golden'ı: 2 saat eski veri + ağ hatası → üstte `InlineErrorBanner`,
 * hero'da "Önbellek · 10:30" (warn), şerit gizli (bayat sinyal), Rasıt Notu eski davranışı
 * korur; saatlik liste canlı saate (12:30) göre hizalanır → ilk hücre "Şimdi" 12:00.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    sdk = [36],
    qualifiers = "tr-rTR-w411dp-h915dp-xxhdpi",
    fontScale = 1.0f,
    application = android.app.Application::class
)
class HomeStaleScreenshotTest : HomeGoldenTestBase() {

    @Test
    fun homeStaleCache_light_matchesGolden() {
        val settings = HomeTestFixtures.settings(ThemeMode.LIGHT)
        val cached = HomeTestFixtures.staleCached()
        val city = HomeTestFixtures.istanbul
        captureRoboImage("src/test/screenshots/home_stale_light.png") {
            RasitTheme(themeMode = ThemeMode.LIGHT) {
                val palette = LocalRasitPalette.current
                Box(modifier = Modifier.fillMaxSize().background(palette.background)) {
                    HomeScreen(
                        state = HomeState(
                            city = city,
                            cached = cached,
                            isLoading = false,
                            isRefreshing = false,
                            error = WeatherError.Network
                        ),
                        settings = settings,
                        cities = listOf(city),
                        selectedCityId = city.id,
                        onRefresh = {},
                        onSelectCity = {},
                        onOpenCities = {},
                        onOpenSettings = {},
                        initialized = true,
                        wideContent = false,
                        nowMillis = HomeTestFixtures.NOW_MS
                    )
                }
            }
        }
    }
}
