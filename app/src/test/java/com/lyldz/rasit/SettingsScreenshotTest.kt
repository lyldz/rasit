package com.lyldz.rasit

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import com.github.takahirom.roborazzi.captureRoboImage
import com.lyldz.rasit.data.model.ServerPreset
import com.lyldz.rasit.data.model.Settings
import com.lyldz.rasit.data.model.ThemeMode
import com.lyldz.rasit.ui.screens.SettingsScreen
import com.lyldz.rasit.ui.theme.LocalRasitPalette
import com.lyldz.rasit.ui.theme.RasitTheme
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Ayarlar ekranının "Veri sunucusu" bölümü için deterministik Roborazzi golden'ları:
 *
 * - Kayıtlı adres varken CUSTOM seçili ve "Gelişmiş" kapalı: sade tek satır özet + "Düzenle".
 * - "Gelişmiş"/düzenleme açık: giriş kutusu, kaydet/test düğmeleri ve etkin adres görünür.
 * - Kayıtlı adres yokken CUSTOM seçili: bölüm boş özetle kalmaz, otomatik açık gelir.
 *
 * Yüksek görünüm (1800 dp) bölümün tamamını tek karede gösterir; gerçek cihaz yüksekliği
 * değildir ve gerçek cihaz doğrulamasının yerine geçmez.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    sdk = [36],
    qualifiers = "tr-rTR-w411dp-h1800dp-xxhdpi",
    fontScale = 1.0f,
    application = android.app.Application::class
)
class SettingsScreenshotTest : HomeGoldenTestBase() {

    @Test
    fun customServerSaved_collapsed_matchesGolden() {
        captureSettings(
            settings = customSettings(url = "https://sunucu.tailnet.ts.net:8445"),
            goldenPath = "src/test/screenshots/settings_custom_collapsed_light.png"
        )
    }

    @Test
    fun customServerSaved_editExpanded_matchesGolden() {
        captureSettings(
            settings = customSettings(url = "https://sunucu.tailnet.ts.net:8445"),
            goldenPath = "src/test/screenshots/settings_custom_expanded_light.png",
            initialExpanded = true
        )
    }

    @Test
    fun customServerWithoutSavedUrl_autoExpands_matchesGolden() {
        captureSettings(
            settings = customSettings(url = ""),
            goldenPath = "src/test/screenshots/settings_custom_empty_light.png"
        )
    }

    private fun customSettings(url: String): Settings = Settings(
        theme = ThemeMode.LIGHT,
        serverPreset = ServerPreset.CUSTOM,
        customServerUrl = url
    )

    private fun captureSettings(
        settings: Settings,
        goldenPath: String,
        initialExpanded: Boolean? = null
    ) {
        captureRoboImage(goldenPath) {
            RasitTheme(themeMode = ThemeMode.LIGHT) {
                val palette = LocalRasitPalette.current
                Box(modifier = Modifier.fillMaxSize().background(palette.background)) {
                    SettingsScreen(
                        settings = settings,
                        onUpdate = {},
                        initialServerEditorExpanded = initialExpanded
                    )
                }
            }
        }
    }
}
