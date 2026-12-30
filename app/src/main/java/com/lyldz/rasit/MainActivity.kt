package com.lyldz.rasit

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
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
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val container: AppContainer
        get() = (application as RasitApplication).container

    private val homeViewModel: HomeViewModel by viewModels { HomeViewModelFactory(container) }
    private val radarViewModel: RadarViewModel by viewModels { RadarViewModelFactory(container) }
    private val citiesViewModel: CitiesViewModel by viewModels { CitiesViewModelFactory(container) }
    private val settingsViewModel: SettingsViewModel by viewModels { SettingsViewModelFactory(container) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            RasitApp(
                homeViewModel = homeViewModel,
                radarViewModel = radarViewModel,
                citiesViewModel = citiesViewModel,
                settingsViewModel = settingsViewModel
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

    override fun onResume() {
        super.onResume()
        // UpdateSection LazyColumn içinde dispose olabildiği için kurulum/izin dönüşü burada ele alınır.
        settingsViewModel.onUpdateResume()
        homeViewModel.refreshIfStale()
    }
}
