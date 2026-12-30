package com.lyldz.rasit

import android.os.SystemClock
import android.provider.Settings as AndroidSettings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import com.github.takahirom.roborazzi.captureRoboImage
import com.lyldz.rasit.data.model.AirQuality
import com.lyldz.rasit.data.model.CachedWeather
import com.lyldz.rasit.data.model.CurrentWeather
import com.lyldz.rasit.data.model.DailyPoint
import com.lyldz.rasit.data.model.Forecast
import com.lyldz.rasit.data.model.HourlyPoint
import com.lyldz.rasit.data.model.Minutely15Point
import com.lyldz.rasit.data.model.SavedCity
import com.lyldz.rasit.data.model.Settings
import com.lyldz.rasit.data.model.ThemeMode
import com.lyldz.rasit.ui.HomeState
import com.lyldz.rasit.ui.screens.HomeScreen
import com.lyldz.rasit.ui.theme.LocalRasitPalette
import com.lyldz.rasit.ui.theme.RasitTheme
import org.junit.After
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
class HomeScreenshotTest {

    private lateinit var originalLocale: Locale
    private lateinit var originalTimeZone: TimeZone

    private val city = SavedCity(
        id = "tr:34",
        name = "İstanbul",
        region = "İstanbul, Türkiye",
        country = "Türkiye",
        latitude = 41.0138,
        longitude = 28.9497
    )

    @Before
    fun setUp() {
        originalLocale = Locale.getDefault()
        originalTimeZone = TimeZone.getDefault()
        Locale.setDefault(Locale.forLanguageTag("tr-TR"))
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Istanbul"))
        SystemClock.setCurrentTimeMillis(FIXED_NOW_MS)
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
    fun tearDown() {
        Locale.setDefault(originalLocale)
        TimeZone.setDefault(originalTimeZone)
    }

    @Test
    fun homeLightTheme_matchesGolden() {
        captureHome(ThemeMode.LIGHT, "src/test/screenshots/home_light.png")
    }

    @Test
    fun homeDarkTheme_matchesGolden() {
        captureHome(ThemeMode.DARK, "src/test/screenshots/home_dark.png")
    }

    private fun captureHome(themeMode: ThemeMode, goldenPath: String) {
        val settings = Settings(
            theme = themeMode,
            tempUnit = com.lyldz.rasit.data.model.TempUnit.CELSIUS,
            windUnit = com.lyldz.rasit.data.model.WindUnit.KMH
        )
        val cached = fixedCachedWeather()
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
                        nowMillis = FIXED_NOW_MS
                    )
                }
            }
        }
    }

    private fun fixedCachedWeather(): CachedWeather {
        val forecast = Forecast(
            timezone = "Europe/Istanbul",
            utcOffsetSeconds = 10_800,
            fetchedAt = FIXED_FETCHED_AT,
            latitude = city.latitude,
            longitude = city.longitude,
            current = CurrentWeather(
                time = "2026-12-29T12:30",
                temperatureC = 7.4,
                apparentTemperatureC = 5.2,
                humidityPercent = 86,
                precipitationMm = 0.4,
                weatherCode = 61,
                cloudCoverPercent = 98,
                pressureHpa = 1017.3,
                windSpeedKmh = 8.2,
                windGustsKmh = 16.2,
                windDirectionDeg = 247,
                isDay = true,
                dewPointC = 4.8
            ),
            hourly = fixedHourly(),
            daily = fixedDaily(),
            minutely15 = fixedMinutely()
        )
        return CachedWeather(
            forecast = forecast,
            airQuality = AirQuality(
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
            ),
            fetchedAt = FIXED_FETCHED_AT,
            airQualityFailed = false
        )
    }

    private fun fixedHourly(): List<HourlyPoint> {
        val start = LocalDate.of(2026, 12, 29).atTime(12, 0)
        val temps = listOf(
            7.4, 7.8, 8.0, 7.6, 7.0, 6.4, 5.9, 5.5,
            5.1, 4.8, 4.6, 4.5, 4.4, 4.3, 4.2, 4.1,
            4.0, 4.0, 4.1, 4.4, 5.2, 6.1, 7.0, 7.8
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
                temperatureC = temps[index],
                precipitationProbability = probabilities[index],
                precipitationMm = precip[index],
                weatherCode = codes[index],
                uvIndex = uvs[index],
                humidityPercent = 86 - (index % 5),
                windSpeedKmh = 6.0 + (index % 4) * 0.8,
                windGustsKmh = 14.0 + (index % 5) * 1.5,
                isDay = hour in 8..17,
                pressureHpa = 1017.3 - (index % 4) * 0.3,
                apparentTemperatureC = temps[index] - 2.0
            )
        }
    }

    private fun fixedDaily(): List<DailyPoint> {
        val start = LocalDate.of(2026, 12, 29)
        val maxTemps = listOf(9.8, 10.4, 11.2, 10.6, 9.4, 8.8, 9.6, 11.0, 12.1, 11.4)
        val minTemps = listOf(5.1, 4.8, 5.6, 5.2, 4.4, 3.9, 4.2, 5.0, 5.8, 5.4)
        val codes = listOf(61, 3, 2, 2, 3, 61, 61, 2, 0, 2)
        val probabilities = listOf(75, 35, 25, 20, 30, 60, 55, 25, 10, 20)
        return (0 until 10).map { index ->
            val date = start.plusDays(index.toLong())
            DailyPoint(
                date = date.toString(),
                weatherCode = codes[index],
                tempMaxC = maxTemps[index],
                tempMinC = minTemps[index],
                precipitationSumMm = listOf(3.2, 0.6, 0.2, 0.0, 0.4, 2.4, 1.8, 0.2, 0.0, 0.1)[index],
                precipitationProbabilityMax = probabilities[index],
                sunrise = "${date}T08:28",
                sunset = "${date}T17:43",
                uvIndexMax = listOf(2.2, 2.3, 2.4, 2.3, 2.1, 2.0, 2.1, 2.3, 2.5, 2.4)[index],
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

    private companion object {
        val FIXED_NOW_MS: Long = Instant.parse("2026-12-29T09:30:00Z").toEpochMilli()
        val FIXED_FETCHED_AT: Long = Instant.parse("2026-12-29T09:20:00Z").toEpochMilli()
    }
}
