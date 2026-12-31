package com.lyldz.rasit

import android.Manifest
import android.app.NotificationManager
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings as AndroidSettings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import com.github.takahirom.roborazzi.captureRoboImage
import com.lyldz.rasit.data.model.ThemeMode
import com.lyldz.rasit.ui.screens.OnboardingFlow
import com.lyldz.rasit.ui.screens.OnboardingScreen
import com.lyldz.rasit.ui.theme.LocalRasitPalette
import com.lyldz.rasit.ui.theme.RasitTheme
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant
import java.util.Locale
import java.util.TimeZone

/**
 * KVM'siz deterministik Compose ekran görüntüsü testleri: onboarding'in dört sayfası,
 * açık "Arduaz & Taş" ve saf OLED koyu tema, izin sayfasının "Verildi" durumu ve
 * %200 font taşma kontrolü. Roborazzi golden dosyaları `app/src/test/screenshots/`
 * altında tutulur (`recordRoborazziDebug` ile üretilir, `verifyRoborazziDebug` ile
 * doğrulanır). Bu testler gerçek cihaz doğrulamasının yerine geçmez.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    sdk = [36],
    qualifiers = "tr-rTR-w411dp-h915dp-xxhdpi",
    fontScale = 1.0f,
    application = android.app.Application::class
)
class OnboardingScreenshotTest {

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
    fun welcomeLight_matchesGolden() {
        captureOnboarding(ThemeMode.LIGHT, OnboardingFlow.PAGE_WELCOME, "src/test/screenshots/onboarding_welcome_light.png")
    }

    @Test
    fun welcomeDark_matchesGolden() {
        captureOnboarding(ThemeMode.DARK, OnboardingFlow.PAGE_WELCOME, "src/test/screenshots/onboarding_welcome_dark.png")
    }

    @Test
    fun dayLight_matchesGolden() {
        captureOnboarding(ThemeMode.LIGHT, OnboardingFlow.PAGE_DAY, "src/test/screenshots/onboarding_day_light.png")
    }

    @Test
    fun radarLight_matchesGolden() {
        captureOnboarding(ThemeMode.LIGHT, OnboardingFlow.PAGE_RADAR, "src/test/screenshots/onboarding_radar_light.png")
    }

    @Test
    fun permissionsLight_matchesGolden() {
        captureOnboarding(
            ThemeMode.LIGHT,
            OnboardingFlow.PAGE_PERMISSIONS,
            "src/test/screenshots/onboarding_permissions_light.png"
        )
    }

    @Test
    fun permissionsDark_matchesGolden() {
        captureOnboarding(
            ThemeMode.DARK,
            OnboardingFlow.PAGE_PERMISSIONS,
            "src/test/screenshots/onboarding_permissions_dark.png"
        )
    }

    @Test
    fun permissionsGrantedLight_matchesGolden() {
        // Üç izin de verilmiş: satırlar "Verildi" + "Ayarları aç" göstermeli.
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app).grantPermissions(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.POST_NOTIFICATIONS
        )
        shadowOf(app.getSystemService(NotificationManager::class.java)).setNotificationsEnabled(true)
        shadowOf(app.getSystemService(PowerManager::class.java))
            .setIgnoringBatteryOptimizations(app.packageName, true)
        captureOnboarding(
            ThemeMode.LIGHT,
            OnboardingFlow.PAGE_PERMISSIONS,
            "src/test/screenshots/onboarding_permissions_granted_light.png"
        )
    }

    @Test
    @Config(fontScale = 2.0f, qualifiers = "tr-rTR-w411dp-h915dp-xxhdpi")
    fun welcomeFont200Light_matchesGolden() {
        captureOnboarding(
            ThemeMode.LIGHT,
            OnboardingFlow.PAGE_WELCOME,
            "src/test/screenshots/onboarding_welcome_font200_light.png"
        )
    }

    @Test
    @Config(fontScale = 2.0f, qualifiers = "tr-rTR-w411dp-h915dp-xxhdpi")
    fun permissionsFont200Light_matchesGolden() {
        captureOnboarding(
            ThemeMode.LIGHT,
            OnboardingFlow.PAGE_PERMISSIONS,
            "src/test/screenshots/onboarding_permissions_font200_light.png"
        )
    }

    @Test
    @Config(fontScale = 2.0f, qualifiers = "tr-rTR-w411dp-h915dp-xxhdpi")
    fun radarFont200Dark_matchesGolden() {
        captureOnboarding(
            ThemeMode.DARK,
            OnboardingFlow.PAGE_RADAR,
            "src/test/screenshots/onboarding_radar_font200_dark.png"
        )
    }

    private fun captureOnboarding(themeMode: ThemeMode, page: Int, goldenPath: String) {
        captureRoboImage(goldenPath) {
            RasitTheme(themeMode = themeMode) {
                val palette = LocalRasitPalette.current
                Box(modifier = Modifier.fillMaxSize().background(palette.background)) {
                    OnboardingScreen(
                        onFinish = {},
                        onUseLocation = {},
                        initialPage = page
                    )
                }
            }
        }
    }

    private companion object {
        val FIXED_NOW_MS: Long = Instant.parse("2026-12-31T01:20:00Z").toEpochMilli()
    }
}
