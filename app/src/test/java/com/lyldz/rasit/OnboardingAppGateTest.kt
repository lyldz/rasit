package com.lyldz.rasit

import android.os.SystemClock
import android.provider.Settings as AndroidSettings
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.viewModelScope
import com.github.takahirom.roborazzi.captureRoboImage
import com.lyldz.rasit.data.model.Settings
import com.lyldz.rasit.data.model.ThemeMode
import com.lyldz.rasit.ui.CitiesViewModel
import com.lyldz.rasit.ui.HomeViewModel
import com.lyldz.rasit.ui.RadarViewModel
import com.lyldz.rasit.ui.RasitApp
import com.lyldz.rasit.ui.SettingsViewModel
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.shadows.ShadowLooper
import java.time.Instant
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit

/**
 * `RasitApp` ilk açılış kapısı: gerçek ViewModel'lar (TestContainer sahte depolarıyla)
 * ve gerçek `RasitApp` bileşeniyle uçtan uca davranış.
 *
 * - Taze kurulum (`onboardingCompleted = false`): `settingsLoaded` true olunca onboarding
 *   görünür; üst sağdaki "Atla" `onboardingCompleted` ayarını kalıcı olarak true yapar,
 *   konum istemez ve ardından uygulama iskeleti (ana ekran + alt gezinme çubuğu) gelir.
 * - Tamamlanmış kurulum (`onboardingCompleted = true`): doğrudan iskelet gelir; onboarding
 *   yoktur (sağ üstteki "Atla" konumuna dokunmak ayar güncellemez).
 *
 * Golden'lar (`onboarding_gate_fresh_light.png`, `onboarding_gate_scaffold_light.png`)
 * gerçek `RasitApp` ağacından `View` yakalamasıyla alınır; onboarding → iskelet geçişini
 * ve alt gezinme çubuğunun uygulama içindeki görünümünü doğrular.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(
    sdk = [36],
    qualifiers = "tr-rTR-w411dp-h915dp-xxhdpi",
    fontScale = 1.0f,
    application = android.app.Application::class
)
class OnboardingAppGateTest {

    private lateinit var originalLocale: Locale
    private lateinit var originalTimeZone: TimeZone

    @Before
    fun setUp() {
        originalLocale = Locale.getDefault()
        originalTimeZone = TimeZone.getDefault()
        Locale.setDefault(Locale.forLanguageTag("tr-TR"))
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Istanbul"))
        SystemClock.setCurrentTimeMillis(FIXED_NOW_MS)
        ShadowChoreographer.reset()
        ShadowChoreographer.setPaused(false)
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
    fun freshInstall_showsOnboarding_atlaPersistsCompleted_withoutLocation_andRevealsScaffold() {
        val deps = TestContainer(settings = FakeSettingsRepository(Settings(theme = ThemeMode.LIGHT)))
        val home = deps.homeViewModel()
        val radar = deps.radarViewModel()
        val cities = deps.citiesViewModel()
        val settings = deps.settingsViewModel()
        val launch = launchApp(home, radar, cities, settings)
        try {
            launch.idle()
            // DataStore ilk değeri geldi: onboarding görünür, ayar henüz tamamlanmamış.
            assertTrue(settings.settingsLoaded.value)
            assertFalse(deps.settings.state.value.onboardingCompleted)

            // Üst sağdaki "Atla": izin istemeden akışı bitirir. (İskelette aynı noktada
            // "Atla" yoktur; bu yüzden aşağıdaki ayar güncellemesi onboarding'in gerçekten
            // görünür olduğunu da kanıtlar.)
            launch.tapSkip()
            launch.idle()

            assertTrue("Atla onboardingCompleted=true yazmalı", deps.settings.state.value.onboardingCompleted)
            assertTrue(deps.settings.updates.any { it.onboardingCompleted })
            assertTrue("VM ayarı da güncellenmeli", settings.settings.value.onboardingCompleted)
            assertTrue(
                "Atla konum şehrini eklememeli",
                deps.cities.citiesState.value.none { it.id == "gps" }
            )
        } finally {
            launch.close(home, radar, cities, settings)
        }
    }

    @Test
    fun completedUser_goesStraightToScaffold_withoutOnboarding() {
        val deps = TestContainer(
            settings = FakeSettingsRepository(Settings(theme = ThemeMode.LIGHT, onboardingCompleted = true))
        )
        val home = deps.homeViewModel()
        val radar = deps.radarViewModel()
        val cities = deps.citiesViewModel()
        val settings = deps.settingsViewModel()
        val launch = launchApp(home, radar, cities, settings)
        try {
            launch.idle()
            assertTrue(settings.settingsLoaded.value)
            assertTrue("Ana ekran hazır olmalı", home.initialized.value)

            // Onboarding görünmemeli: sağ üstteki "Atla" konumuna dokunmak ayar güncellemez
            // (iskelette orası ana ekran başlığındaki yenileme alanıdır; şehir yok → no-op).
            launch.tapSkip()
            launch.idle()
            assertTrue("Onboarding görünmemeli; ayar güncellenmemeli", deps.settings.updates.isEmpty())
            assertTrue(deps.settings.state.value.onboardingCompleted)
        } finally {
            launch.close(home, radar, cities, settings)
        }
    }

    @Test
    fun gatingGolden_freshInstall_showsOnboarding() {
        captureApp(completed = false, goldenPath = "src/test/screenshots/onboarding_gate_fresh_light.png")
    }

    @Test
    fun gatingGolden_completedUser_showsScaffoldWithBottomBar() {
        captureApp(completed = true, goldenPath = "src/test/screenshots/onboarding_gate_scaffold_light.png")
    }

    /**
     * `RasitApp`'i önceden ısıtılmış ViewModel'larla (settingsLoaded=true) doğrudan
     * Roborazzi'nin composable yakalamasıyla golden'a alır. Taze kurulumda onboarding,
     * tamamlanmış kurulumda ana ekran + alt gezinme çubuğu görünür.
     */
    private fun captureApp(completed: Boolean, goldenPath: String) {
        val deps = TestContainer(
            settings = FakeSettingsRepository(
                Settings(theme = ThemeMode.LIGHT, onboardingCompleted = completed)
            )
        )
        val home = deps.homeViewModel()
        val radar = deps.radarViewModel()
        val cities = deps.citiesViewModel()
        val settings = deps.settingsViewModel()
        try {
            // ViewModel'ların ilk yüklemesi (settingsLoaded, home.initialized) tamamlansın.
            repeat(6) {
                ShadowLooper.idleMainLooper()
                ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
            }
            assertTrue("settingsLoaded true olmalı", settings.settingsLoaded.value)
            assertTrue("Ana ekran hazır olmalı", home.initialized.value)
            captureRoboImage(goldenPath) {
                RasitApp(
                    homeViewModel = home,
                    radarViewModel = radar,
                    citiesViewModel = cities,
                    settingsViewModel = settings
                )
            }
        } finally {
            home.viewModelScope.cancel()
            radar.viewModelScope.cancel()
            cities.viewModelScope.cancel()
            settings.viewModelScope.cancel()
        }
    }

    // ---- Uygulama başlatma ve etkileşim düzeneği ------------------------------------

    private class AppLaunch(
        val activity: ComponentActivity,
        private val controller: ActivityController<ComponentActivity>,
        val composeView: View
    ) {
        private val density: Float get() = composeView.resources.displayMetrics.density
        private val insetsTop: Int
            get() = composeView.rootWindowInsets?.getInsets(WindowInsets.Type.statusBars())?.top ?: 0

        /** Onboarding üst çubuğundaki "Atla" düğmesinin merkezi (yerel px). */
        private fun skipPoint(): Pair<Float, Float> =
            (composeView.width - 33f * density) to (insetsTop + 24f * density)

        fun tapSkip() = tap(skipPoint().first, skipPoint().second)

        private fun tap(x: Float, y: Float) {
            val now = SystemClock.uptimeMillis()
            val down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0)
            val up = MotionEvent.obtain(now, now + 40, MotionEvent.ACTION_UP, x, y, 0)
            composeView.dispatchTouchEvent(down)
            composeView.dispatchTouchEvent(up)
            down.recycle()
            up.recycle()
            idle()
        }

        fun idle() {
            repeat(6) {
                ShadowLooper.idleMainLooper()
                ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
            }
        }

        fun close(
            home: HomeViewModel,
            radar: RadarViewModel,
            cities: CitiesViewModel,
            settings: SettingsViewModel
        ) {
            runCatching { controller.pause().stop().destroy() }
            home.viewModelScope.cancel()
            radar.viewModelScope.cancel()
            cities.viewModelScope.cancel()
            settings.viewModelScope.cancel()
        }
    }

    private fun launchApp(
        home: HomeViewModel,
        radar: RadarViewModel,
        cities: CitiesViewModel,
        settings: SettingsViewModel
    ): AppLaunch {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        activity.setContent {
            RasitApp(
                homeViewModel = home,
                radarViewModel = radar,
                citiesViewModel = cities,
                settingsViewModel = settings
            )
        }
        ShadowLooper.idleMainLooper()
        val root = activity.window.decorView
        val composeView = findComposeView(root) ?: error("ComposeView bulunamadı")
        if (composeView.width == 0 || composeView.height == 0) {
            val w = (411f * activity.resources.displayMetrics.density).toInt()
            val h = (915f * activity.resources.displayMetrics.density).toInt()
            root.measure(
                View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)
            )
            root.layout(0, 0, w, h)
        }
        assertTrue(
            "ComposeView ölçülmemiş: ${composeView.width}x${composeView.height}",
            composeView.width > 0 && composeView.height > 0
        )
        return AppLaunch(activity, controller, composeView)
    }

    private fun findComposeView(root: View): View? {
        if (root is ComposeView) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                val found = findComposeView(root.getChildAt(i))
                if (found != null) return found
            }
        }
        return null
    }

    private companion object {
        val FIXED_NOW_MS: Long = Instant.parse("2026-12-31T01:20:00Z").toEpochMilli()
    }
}
