@file:OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)

package com.lyldz.rasit

import androidx.lifecycle.viewModelScope
import com.lyldz.rasit.ui.CitiesViewModel
import com.lyldz.rasit.ui.CitiesViewModelFactory
import com.lyldz.rasit.ui.HomeViewModel
import com.lyldz.rasit.ui.HomeViewModelFactory
import com.lyldz.rasit.ui.RadarViewModel
import com.lyldz.rasit.ui.RadarViewModelFactory
import com.lyldz.rasit.ui.ServerTestUiState
import com.lyldz.rasit.ui.SettingsViewModel
import com.lyldz.rasit.ui.SettingsViewModelFactory
import com.lyldz.rasit.ui.UpdateUiState
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.advanceUntilIdle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewModelFactoryTest {

    @Test
    fun screenFactories_createViewModelsFromContainerBoundaries() = vmTest {
        val deps = TestContainer()
        val home: HomeViewModel = HomeViewModelFactory(deps.container).create(HomeViewModel::class.java)
        val radar: RadarViewModel = RadarViewModelFactory(deps.container).create(RadarViewModel::class.java)
        val cities: CitiesViewModel = CitiesViewModelFactory(deps.container).create(CitiesViewModel::class.java)
        val settings: SettingsViewModel = SettingsViewModelFactory(deps.container).create(SettingsViewModel::class.java)
        try {
            advanceUntilIdle()
            assertTrue(home.initialized.value)
            assertNull(home.home.value.city)
            assertNull(radar.city.value)
            assertTrue(radar.radar.value.frames.isEmpty())
            assertTrue(cities.cities.value.isEmpty())
            assertEquals(UpdateUiState.Idle, settings.updateState.value)
            assertNull(settings.installRequest.value)
            assertTrue(settings.settingsLoaded.value)
            assertEquals(ServerTestUiState.Idle, settings.serverTestState.value)
        } finally {
            home.viewModelScope.cancel()
            radar.viewModelScope.cancel()
            cities.viewModelScope.cancel()
            settings.viewModelScope.cancel()
        }
    }
}
