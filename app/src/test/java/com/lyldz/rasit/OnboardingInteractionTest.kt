package com.lyldz.rasit

import android.Manifest
import android.os.SystemClock
import android.provider.Settings as AndroidSettings
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.platform.ComposeView
import com.lyldz.rasit.data.model.ThemeMode
import com.lyldz.rasit.ui.screens.OnboardingFlow
import com.lyldz.rasit.ui.screens.OnboardingScreen
import com.lyldz.rasit.ui.theme.RasitTheme
import com.lyldz.rasit.util.OnboardingPermissions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowLooper
import java.util.concurrent.TimeUnit

/**
 * Onboarding etkileşim testi: gerçek Compose ağacına dokunma olayları ve sistem geri
 * tuşu gönderilir.
 *
 * Doğrulananlar:
 * - "Devam" → sonraki sayfa; "Atla" → `onFinish` (izin istemeden, `onUseLocation` yok).
 * - Sistem geri tuşu → önceki sayfa; ilk sayfada geri → uygulamadan çıkmaz, akış bitmez.
 * - Son sayfada "Atla" yoktur; "Başla" → `onFinish`; izin yoksa `onUseLocation` çağrılmaz.
 * - Konum izni (Ayarlar'dan dönüşü simüle eden ON_RESUME) verildiğinde "Başla" konumu
 *   bir kez kullanır.
 *
 * Compose UI test bağımlılığı projede yok; bu yüzden `captureRoboImage` yerine
 * Robolectric `ComponentActivity` + `MotionEvent` ile gerçek tıklama hedefleri kullanılır.
 * Koordinatlar üretim yerleşiminden türetilir: üst sağdaki "Atla" (48 dp hedef) ve
 * alttaki tam genişlik ana buton ("Devam"/"Başla"). Robolectric'de sistem çubukları
 * yoksa inset 0'dır; varsa `rootWindowInsets` değerleri hesaba katılır.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
// Not: SDK 34 (Android 14) bilerek seçildi: Roborazzi'nin SDK 36 composable yakalama
// testlerinden sonra aynı sandbox'ta Compose çerçeve saatî (frame clock) duraklamış
// kalabiliyor ve LaunchedEffect/pager coroutine'leri ilerlemiyor. Farklı SDK ayrı bir
// Robolectric sandbox'ı açar; etkileşim testleri temiz ortamda koşar. Üretim minSdk 31,
// izin mantığı API 33+ ve altı için ayrıca birim testleriyle kapsanır.
@Config(
    sdk = [34],
    qualifiers = "tr-rTR-w411dp-h915dp-xxhdpi",
    fontScale = 1.0f,
    application = android.app.Application::class
)
class OnboardingInteractionTest {

    @Before
    fun setUp() {
        // Başka test sınıfları (Roborazzi composable yakalaması) Choreographer'ı duraklatmış
        // bırakabilir; Compose'un LaunchedEffect/frame döngüsü için varsayılana dön.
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

    @Test
    fun devamAdvancesPage_backReturnsToPreviousPage_atlaFinishesWithoutLocationUse() {
        val harness = launch(initialPage = OnboardingFlow.PAGE_WELCOME)
        harness.idle()
        harness.awaitPage(OnboardingFlow.PAGE_WELCOME)
        assertEquals(listOf(OnboardingFlow.PAGE_WELCOME), harness.pages)
        assertEquals(0, harness.finished)
        assertTrue(harness.onUseLocationCalls.isEmpty())

        // "Devam" → sayfa 1.
        harness.tapPrimary()
        harness.awaitPage(1)
        assertEquals(1, harness.pages.last())
        assertEquals(0, harness.finished)
        assertTrue(harness.onUseLocationCalls.isEmpty())

        // Sistem geri tuşu → sayfa 0 (akış bitmez, uygulama kapanmaz).
        harness.pressBack()
        harness.awaitPage(0)
        assertEquals(0, harness.pages.last())
        assertEquals(0, harness.finished)
        assertFalse(harness.activity.isFinishing)

        // İlk sayfada geri: hedef yok; sayfa 0'da kalır, uygulama kapanmaz, onFinish yok.
        harness.pressBack()
        harness.idle()
        assertEquals(0, harness.pages.last())
        assertEquals(0, harness.finished)
        assertFalse(harness.activity.isFinishing)

        // Tekrar "Devam" → sayfa 1; "Atla" görünür ve akışı bitirir (izin istemeden).
        harness.tapPrimary()
        harness.awaitPage(1)
        assertEquals(1, harness.pages.last())
        harness.tapSkip()
        assertEquals(1, harness.finished)
        assertTrue(harness.onUseLocationCalls.isEmpty())
    }

    @Test
    fun lastPage_hasNoSkip_baslaFinishes_andDoesNotUseLocationWithoutPermission() {
        val harness = launch(initialPage = OnboardingFlow.PAGE_PERMISSIONS)
        harness.idle()
        harness.awaitPage(OnboardingFlow.PAGE_PERMISSIONS)
        assertEquals(listOf(OnboardingFlow.PAGE_PERMISSIONS), harness.pages)

        // Son sayfada "Atla" yok: sağ üstteki eski konumuna dokunmak bir şey yapmaz.
        harness.tapSkip()
        assertEquals(0, harness.finished)
        assertEquals(listOf(OnboardingFlow.PAGE_PERMISSIONS), harness.pages)

        // "Başla" → onFinish; konum izni yoksa onUseLocation çağrılmaz.
        harness.tapPrimary()
        assertEquals(1, harness.finished)
        assertTrue(harness.onUseLocationCalls.isEmpty())
    }

    @Test
    fun permissionsPage_locationRowAction_requestsFineAndCoarse_thenBaslaUsesLocationOnce() {
        val harness = launch(initialPage = OnboardingFlow.PAGE_PERMISSIONS)
        harness.idle()
        assertTrue(harness.onUseLocationCalls.isEmpty())

        // Konum satırındaki "İzin ver" düğmesi (ilk kart, sol alt; 48 dp hedef) → gerçek
        // RequestMultiplePermissions başlatılır (Robolectric sistem diyaloğu göstermez,
        // isteği kaydeder).
        harness.tapLocationAction()
        val request = shadowOf(harness.activity).lastRequestedPermission
        assertTrue("Konum izni istenmedi", request != null)
        val requested = request!!.requestedPermissions.toList()
        assertTrue(requested.contains(Manifest.permission.ACCESS_FINE_LOCATION))
        assertTrue(requested.contains(Manifest.permission.ACCESS_COARSE_LOCATION))
        assertTrue(harness.onUseLocationCalls.isEmpty())

        // Kullanıcı sistem diyaloğunda/Ayarlar'da izni vermiş gibi: izni ver ve
        // ON_RESUME tazelemesini tetikle; satır "Verildi" + "Ayarları aç" olur.
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app).grantPermissions(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        harness.resume()
        assertTrue(OnboardingPermissions.isLocationGranted(app))
        // ON_RESUME yalnız durumu tazeler; kullanıcı "Başla" demeden konum kullanılmaz.
        assertTrue(harness.onUseLocationCalls.isEmpty())

        harness.tapPrimary()
        assertEquals(1, harness.finished)
        assertEquals(1, harness.onUseLocationCalls.size)
        // İkinci tıklama (ekran kapanıyor kabul edilir) yeni bir konum isteği üretmez.
        harness.tapPrimary()
        assertEquals(1, harness.onUseLocationCalls.size)
    }

    @Test
    fun lastPage_permissionAlreadyGrantedWithoutTouchingRow_baslaDoesNotUseLocation() {
        // "Tanıtımı yeniden gör" senaryosu: izin zaten verilmiş; kullanıcı konum satırına
        // dokunmadan "Başla" derse seçili şehir istemeden değiştirilmez.
        val app = RuntimeEnvironment.getApplication()
        shadowOf(app).grantPermissions(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        val harness = launch(initialPage = OnboardingFlow.PAGE_PERMISSIONS)
        harness.idle()
        assertTrue(harness.onUseLocationCalls.isEmpty())

        harness.tapPrimary()
        assertEquals(1, harness.finished)
        assertTrue(harness.onUseLocationCalls.isEmpty())
    }

    // ---- Test düzeneği -------------------------------------------------------------

    private class Harness(
        val activity: ComponentActivity,
        private val controller: ActivityController<ComponentActivity>,
        private val composeView: View,
        val pages: MutableList<Int>,
        val onUseLocationCalls: MutableList<Int>,
        val finishedCounter: IntArray
    ) {
        val finished: Int get() = finishedCounter[0]
        val locationUsed: Int get() = onUseLocationCalls.size

        private val density: Float get() = composeView.resources.displayMetrics.density
        private val insetsTop: Int
            get() = composeView.rootWindowInsets?.getInsets(WindowInsets.Type.statusBars())?.top ?: 0
        private val insetsBottom: Int
            get() = composeView.rootWindowInsets?.getInsets(WindowInsets.Type.navigationBars())?.bottom ?: 0

        /** Üst sağdaki "Atla" düğmesinin merkezi (yerel px). */
        private fun skipPoint(): Pair<Float, Float> =
            (composeView.width - 33f * density) to (insetsTop + 24f * density)

        /** Alttaki tam genişlik ana butonun ("Devam"/"Başla") merkezi (yerel px). */
        private fun primaryPoint(): Pair<Float, Float> =
            (composeView.width / 2f) to (composeView.height - insetsBottom - 36f * density)

        /**
         * İzin sayfasındaki konum satırının "İzin ver"/"Ayarları aç" düğmesi: 411×915 dp
         * yerleşiminde x 84–166 dp, y 340–387 dp (golden'dan ölçüldü); merkez (125, 363.5) dp.
         * Üst inset varsa içerik aşağı kayar.
         */
        private fun locationActionPoint(): Pair<Float, Float> =
            (125f * density) to (insetsTop + 363.5f * density)

        fun tapSkip() = tap(skipPoint().first, skipPoint().second)

        fun tapPrimary() = tap(primaryPoint().first, primaryPoint().second)

        fun tapLocationAction() = tap(locationActionPoint().first, locationActionPoint().second)

        /**
         * `onPageChanged` bir `LaunchedEffect` içinden gelir; frame/looper zamanlamasına
         * bağlı olarak hemen tetiklenmeyebilir. Sayfanın beklenen değere ulaşmasını
         * (en fazla ~2 sn sanal süre) bekler; testi zamanlamaya karşı dayanıklı kılar.
         */
        fun awaitPage(expected: Int) {
            repeat(80) {
                if (pages.lastOrNull() == expected) return
                idle()
            }
        }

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

        fun pressBack() {
            activity.onBackPressedDispatcher.onBackPressed()
            idle()
        }

        /** Aktiviteyi duraklatıp yeniden başlatır: Ayarlar/sistem ekranından dönüş. */
        fun resume() {
            controller.pause()
            controller.resume()
            idle()
        }

        fun idle() {
            Robolectric.flushForegroundThreadScheduler()
            repeat(4) {
                ShadowChoreographer.setPaused(false)
                ShadowLooper.idleMainLooper()
                ShadowLooper.idleMainLooper(50, TimeUnit.MILLISECONDS)
            }
        }
    }

    private fun launch(initialPage: Int): Harness {
        val finishedCounter = intArrayOf(0)
        val pages = mutableListOf<Int>()
        val onUseLocationCalls = mutableListOf<Int>()
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        val activity = controller.get()
        activity.setContent {
            RasitTheme(themeMode = ThemeMode.LIGHT) {
                OnboardingScreen(
                    onFinish = { finishedCounter[0]++ },
                    onUseLocation = { onUseLocationCalls.add(1) },
                    initialPage = initialPage,
                    onPageChanged = { pages.add(it) }
                )
            }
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
        return Harness(activity, controller, composeView, pages, onUseLocationCalls, finishedCounter)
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
}
