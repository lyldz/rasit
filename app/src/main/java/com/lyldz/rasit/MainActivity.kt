package com.lyldz.rasit

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.lyldz.rasit.alerts.NotificationDeepLink
import com.lyldz.rasit.alerts.NotificationDestination
import com.lyldz.rasit.data.Updater
import com.lyldz.rasit.di.AppContainer
import com.lyldz.rasit.ui.CitiesViewModel
import com.lyldz.rasit.ui.CitiesViewModelFactory
import com.lyldz.rasit.ui.HomeViewModel
import com.lyldz.rasit.ui.HomeViewModelFactory
import com.lyldz.rasit.ui.RadarViewModel
import com.lyldz.rasit.ui.RadarViewModelFactory
import com.lyldz.rasit.ui.RasitApp
import com.lyldz.rasit.ui.SettingsViewModel
import com.lyldz.rasit.ui.SettingsViewModelFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val container: AppContainer
        get() = (application as RasitApplication).container

    private val homeViewModel: HomeViewModel by viewModels { HomeViewModelFactory(container) }
    private val radarViewModel: RadarViewModel by viewModels { RadarViewModelFactory(container) }
    private val citiesViewModel: CitiesViewModel by viewModels { CitiesViewModelFactory(container) }
    private val settingsViewModel: SettingsViewModel by viewModels { SettingsViewModelFactory(container) }

    /** Bildirimden gelen ve iskelet görününce uygulanacak yönlendirme isteği. */
    private val pendingNotification = MutableStateFlow<NotificationDestination?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        restorePendingNotification(savedInstanceState)
        consumeNotificationIntent(intent)
        enableEdgeToEdge()
        setContent {
            val pendingDestination by pendingNotification.collectAsStateWithLifecycle()
            RasitApp(
                homeViewModel = homeViewModel,
                radarViewModel = radarViewModel,
                citiesViewModel = citiesViewModel,
                settingsViewModel = settingsViewModel,
                pendingNotification = pendingDestination,
                onNotificationConsumed = { pendingNotification.value = null }
            )
        }
        // APK kurulum intenti Android katmanı gerektirdiği için Activity/UI katmanında başlatılır.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                settingsViewModel.installRequest.collect { request ->
                    if (request == null) return@collect
                    val launched = runCatching {
                        Updater.install(this@MainActivity, request.apkFile)
                    }.isSuccess
                    if (launched) {
                        settingsViewModel.onInstallLaunched(request.id)
                    } else {
                        settingsViewModel.onInstallLaunchFailed(request.id)
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeNotificationIntent(intent)
    }

    /**
     * Bildirim intent'inden hedefi okur ve ekstraları temizler. Ekstralar kaldırıldığı için
     * konfigürasyon değişimi (ör. döndürme) aynı yönlendirmeyi tekrar tetiklemez.
     */
    private fun consumeNotificationIntent(intent: Intent?) {
        val target = intent ?: return
        val destination = NotificationDeepLink.consumeExtras(
            read = { key -> target.getStringExtra(key) },
            remove = { key -> target.removeExtra(key) }
        ) ?: return
        pendingNotification.value = destination
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        val pending = pendingNotification.value
        if (pending == null) {
            outState.remove(NotificationDeepLink.EXTRA_TARGET_TAB)
            outState.remove(NotificationDeepLink.EXTRA_CITY_ID)
        } else {
            outState.putString(NotificationDeepLink.EXTRA_TARGET_TAB, pending.tab.name)
            val cityKey = pending.cityKey
            if (cityKey == null) {
                outState.remove(NotificationDeepLink.EXTRA_CITY_ID)
            } else {
                outState.putString(NotificationDeepLink.EXTRA_CITY_ID, cityKey)
            }
        }
    }

    /**
     * Tüketilmiş ama iskelet hazır olmadan uygulanmamış bildirim hedefini yeniden oluşturma
     * sonrasında geri yükler. Yeni bir intent varsa [consumeNotificationIntent] onu ezer.
     */
    private fun restorePendingNotification(savedInstanceState: Bundle?) {
        val state = savedInstanceState ?: return
        val destination = NotificationDeepLink.parse(
            state.getString(NotificationDeepLink.EXTRA_TARGET_TAB),
            state.getString(NotificationDeepLink.EXTRA_CITY_ID)
        ) ?: return
        pendingNotification.value = destination
    }

    override fun onResume() {
        super.onResume()
        // UpdateSection LazyColumn içinde dispose olabildiği için kurulum/izin dönüşü burada ele alınır.
        settingsViewModel.onUpdateResume()
        homeViewModel.refreshIfStale()
    }
}
