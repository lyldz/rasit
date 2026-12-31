package com.lyldz.rasit

import android.os.SystemClock
import android.provider.Settings as AndroidSettings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.lyldz.rasit.data.model.ThemeMode
import com.lyldz.rasit.ui.RasitBottomBar
import com.lyldz.rasit.ui.RasitRail
import com.lyldz.rasit.ui.Tab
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
import java.util.Locale
import java.util.TimeZone

/**
 * Alt gezinme çubuğu ve geniş ekran rayı: seçili öğede `surface` kapsül + 3 dp `accent`
 * gösterge çubuğu, açık/OLED koyu tema ve %200 fontta iki satıra saran etiketler.
 * `RasitApp` içindeki bu iki composable doğrudan (tema içinde) golden'a alınır; böylece
 * 3 dp gösterge ve taşma güvenliği görsel olarak doğrulanır.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    sdk = [36],
    qualifiers = "tr-rTR-w411dp-h150dp-xxhdpi",
    fontScale = 1.0f,
    application = android.app.Application::class
)
class OnboardingNavBarTest {

    private lateinit var originalLocale: Locale
    private lateinit var originalTimeZone: TimeZone

    @Before
    fun setUp() {
        originalLocale = Locale.getDefault()
        originalTimeZone = TimeZone.getDefault()
        Locale.setDefault(Locale.forLanguageTag("tr-TR"))
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Istanbul"))
        SystemClock.setCurrentTimeMillis(FIXED_NOW_MS)
        val app = RuntimeEnvironment.getApplication()
        listOf(
            AndroidSettings.Global.ANIMATOR_DURATION_SCALE,
            AndroidSettings.Global.TRANSITION_ANIMATION_SCALE,
            AndroidSettings.Global.WINDOW_ANIMATION_SCALE
        ).forEach { key ->
            AndroidSettings.Global.putFloat(app.contentResolver, key, 0f)
        }
    }

    @After
    fun tearDown() {
        Locale.setDefault(originalLocale)
        TimeZone.setDefault(originalTimeZone)
    }

    @Test
    fun bottomBarLight_homeSelected_matchesGolden() {
        captureBottomBar(ThemeMode.LIGHT, Tab.HOME, "src/test/screenshots/onboarding_navbar_light.png")
    }

    @Test
    fun bottomBarDark_homeSelected_matchesGolden() {
        captureBottomBar(ThemeMode.DARK, Tab.HOME, "src/test/screenshots/onboarding_navbar_dark.png")
    }

    @Test
    @Config(fontScale = 2.0f, qualifiers = "tr-rTR-w411dp-h190dp-xxhdpi")
    fun bottomBarFont200Light_homeSelected_matchesGolden() {
        captureBottomBar(
            ThemeMode.LIGHT,
            Tab.HOME,
            "src/test/screenshots/onboarding_navbar_font200_light.png"
        )
    }

    @Test
    @Config(fontScale = 2.0f, qualifiers = "tr-rTR-w411dp-h190dp-xxhdpi")
    fun bottomBarFont200Dark_citiesSelected_matchesGolden() {
        captureBottomBar(
            ThemeMode.DARK,
            Tab.CITIES,
            "src/test/screenshots/onboarding_navbar_font200_dark.png"
        )
    }

    @Test
    @Config(qualifiers = "tr-rTR-w411dp-h480dp-xxhdpi")
    fun railLight_radarSelected_matchesGolden() {
        captureRail(ThemeMode.LIGHT, Tab.RADAR, "src/test/screenshots/onboarding_rail_light.png")
    }

    @Test
    @Config(fontScale = 2.0f, qualifiers = "tr-rTR-w411dp-h640dp-xxhdpi")
    fun railFont200Light_homeSelected_matchesGolden() {
        captureRail(
            ThemeMode.LIGHT,
            Tab.HOME,
            "src/test/screenshots/onboarding_rail_font200_light.png"
        )
    }

    private fun captureBottomBar(themeMode: ThemeMode, selected: Tab, goldenPath: String) {
        captureRoboImage(goldenPath) {
            RasitTheme(themeMode = themeMode) {
                val palette = LocalRasitPalette.current
                Box(modifier = Modifier.fillMaxSize().background(palette.background)) {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.Bottom
                    ) {
                        RasitBottomBar(selected = selected, onSelect = {})
                    }
                }
            }
        }
    }

    private fun captureRail(themeMode: ThemeMode, selected: Tab, goldenPath: String) {
        captureRoboImage(goldenPath) {
            RasitTheme(themeMode = themeMode) {
                val palette = LocalRasitPalette.current
                Box(modifier = Modifier.fillMaxSize().background(palette.background)) {
                    Row(modifier = Modifier.fillMaxSize()) {
                        RasitRail(selected = selected, onSelect = {})
                        Box(
                            modifier = Modifier
                                .width(1.dp)
                                .fillMaxHeight()
                                .background(palette.border)
                        )
                    }
                }
            }
        }
    }

    private companion object {
        val FIXED_NOW_MS: Long = Instant.parse("2026-12-31T01:20:00Z").toEpochMilli()
    }
}
