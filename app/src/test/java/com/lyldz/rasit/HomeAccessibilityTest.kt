package com.lyldz.rasit

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import com.github.takahirom.roborazzi.captureRoboImage
import com.lyldz.rasit.data.model.ServerPreset
import com.lyldz.rasit.data.model.Settings
import com.lyldz.rasit.data.model.ThemeMode
import com.lyldz.rasit.data.model.WeatherError
import com.lyldz.rasit.ui.HomeState
import com.lyldz.rasit.ui.screens.HomeScreen
import com.lyldz.rasit.ui.theme.LocalRasitPalette
import com.lyldz.rasit.ui.theme.RasitTheme
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * %200 font + 360×800 dp erişilebilirlik golden'ları (P1-03):
 *
 * - `home_light_font200.png`: hero sayısı "7°" tek satırda autoSize ile sığar, ikon 72 dp,
 *   meta atomları ("Hissedilen 5°", "En yüksek 10°", "En düşük 5°", "Düne göre 2° daha
 *   sıcak") kendi içinde kırılmadan satırlara sarar, şerit metni 2 satıra açılır, bölüm
 *   başlıkları ve AQI kartı taşmaz.
 * - `home_error_font200.png`: önbellek yok + kendi sunucu zaman aşımı → ErrorState'te
 *   "Tekrar dene" + "Ayarlar" butonları FlowRow ile alt satıra sarar (taşma yok); kendi
 *   sunucu hatasında Ayarlar butonu görünür.
 *
 * Bu golden'lar gerçek cihaz doğrulamasının yerine geçmez; taşma/kırpılma görsel olarak
 * (OCR + piksel) kontrol edilmiştir.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    sdk = [36],
    qualifiers = "tr-rTR-w360dp-h800dp-xxhdpi",
    fontScale = 2.0f,
    application = android.app.Application::class
)
class HomeAccessibilityTest : HomeGoldenTestBase() {

    @Test
    fun homeLightFont200_matchesGolden() {
        val cached = HomeTestFixtures.cached()
        val city = HomeTestFixtures.istanbul
        captureRoboImage("src/test/screenshots/home_light_font200.png") {
            RasitTheme(themeMode = ThemeMode.LIGHT) {
                val palette = LocalRasitPalette.current
                Box(modifier = Modifier.fillMaxSize().background(palette.background)) {
                    HomeScreen(
                        state = HomeState(city = city, cached = cached),
                        settings = HomeTestFixtures.settings(ThemeMode.LIGHT),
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

    @Test
    fun homeErrorFont200_customServerTimeout_wrapsButtons() {
        val city = HomeTestFixtures.istanbul
        val customSettings = Settings(
            theme = ThemeMode.LIGHT,
            serverPreset = ServerPreset.CUSTOM,
            customServerUrl = "https://makine.tailnet.ts.net:8445"
        )
        captureRoboImage("src/test/screenshots/home_error_font200.png") {
            RasitTheme(themeMode = ThemeMode.LIGHT) {
                val palette = LocalRasitPalette.current
                Box(modifier = Modifier.fillMaxSize().background(palette.background)) {
                    HomeScreen(
                        state = HomeState(
                            city = city,
                            cached = null,
                            isLoading = false,
                            isRefreshing = false,
                            error = WeatherError.Timeout
                        ),
                        settings = customSettings,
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
