package com.lyldz.rasit

import android.app.Activity
import android.app.Application
import com.lyldz.rasit.data.geocoding.OpenMeteoGeocodingDataSource
import com.lyldz.rasit.data.model.ForecastModel
import com.lyldz.rasit.data.model.ServerDefaults
import com.lyldz.rasit.data.model.ServerPreset
import com.lyldz.rasit.data.model.Settings
import com.lyldz.rasit.data.weather.DefaultServerProbe
import com.lyldz.rasit.di.ActivityForegroundState
import com.lyldz.rasit.di.StartedActivityCounter
import com.lyldz.rasit.di.defaultGeocodingDataSourceFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class AppContainerTest {

    @Test
    fun appContainer_exposesInjectedRepositoryAndServiceBoundaries() {
        val deps = TestContainer()
        val container = deps.container

        assertSame(deps.settings, container.settingsRepository)
        assertSame(deps.cities, container.cityRepository)
        assertSame(deps.alerts, container.alertStateStore)
        assertSame(deps.cacheStore, container.weatherCacheStore)
        assertSame(deps.weather, container.weatherRepository)
        assertSame(deps.catalog, container.cityCatalog)
        assertSame(deps.radar, container.radarTileSource)
        assertSame(deps.location, container.locationProvider)
        assertSame(deps.notifications, container.notificationHelper)
        assertSame(deps.widgets, container.widgetUpdater)
        assertSame(deps.updater, container.updaterService)
        assertSame(deps.foreground, container.foregroundState)
    }

    @Test
    fun appContainer_forwardsSettingsToGeocodingFactory() {
        val deps = TestContainer()
        val seen = mutableListOf<Settings>()
        val source = FakeGeocodingDataSource(listOf(testCity("geo:1", "Londra")))
        deps.geocodingFactory = { settings ->
            seen += settings
            source
        }
        val settings = Settings(
            model = ForecastModel.ECMWF,
            customGeocodingUrl = "https://geo.example.com/"
        )

        assertSame(source, deps.container.geocodingDataSourceFactory(settings))
        assertEquals(listOf(settings), seen)
    }

    @Test
    fun appContainer_exposesDefaultServerProbe() {
        val deps = TestContainer()
        assertTrue(deps.container.serverProbe is DefaultServerProbe)
    }

    @Test
    fun defaultGeocodingFactory_providesOrderedEndpointsFromSettings() {
        val factory = defaultGeocodingDataSourceFactory()
        val customBase = "https://geo.example.com"
        val customEndpoint = "$customBase/v1/search"

        val customWithFallback = Settings(
            serverPreset = ServerPreset.CUSTOM,
            customServerUrl = "https://ornek.tailnet.ts.net:8445",
            customGeocodingUrl = customBase
        )
        val fallbackSource = factory(customWithFallback) as OpenMeteoGeocodingDataSource
        assertEquals(
            listOf(customEndpoint, ServerDefaults.GEOCODING_URL),
            fallbackSource.configuredEndpoints()
        )

        // "Yalnız kendi sunucum": genel Open-Meteo uç noktası hiç listeye girmez.
        val ownOnly = factory(customWithFallback.copy(geoPublicFallback = false))
            as OpenMeteoGeocodingDataSource
        assertEquals(listOf(customEndpoint), ownOnly.configuredEndpoints())

        // Özel şehir arama adresi yok → yalnız genel Open-Meteo.
        val publicSource = factory(Settings()) as OpenMeteoGeocodingDataSource
        assertEquals(listOf(ServerDefaults.GEOCODING_URL), publicSource.configuredEndpoints())
    }

    @Test
    fun startedActivityCounter_modelsVisibilityAsStartedMinusStopped() {
        val counter = StartedActivityCounter()
        assertFalse(counter.isForeground.value)

        counter.onActivityStarted()
        assertTrue(counter.isForeground.value)

        // İkinci Activity (ör. çoklu pencere) sayacı artırır; görünürlük korunur.
        counter.onActivityStarted()
        assertTrue(counter.isForeground.value)

        counter.onActivityStopped()
        assertTrue(counter.isForeground.value)

        counter.onActivityStopped()
        assertFalse(counter.isForeground.value)

        // Eşleşmeyen ek stop sayacı negatife düşürmez.
        counter.onActivityStopped()
        assertFalse(counter.isForeground.value)

        counter.onActivityStarted()
        assertTrue(counter.isForeground.value)
        counter.onActivityStopped()
        assertFalse(counter.isForeground.value)
    }

    @Test
    fun activityForegroundState_wiresLifecycleCallbacksToVisibilityStateFlow() {
        var callbacks: Application.ActivityLifecycleCallbacks? = null
        val app = object : Application() {
            override fun registerActivityLifecycleCallbacks(callback: Application.ActivityLifecycleCallbacks) {
                callbacks = callback
            }
        }
        val state = ActivityForegroundState(app)
        assertFalse(state.isForeground.value)
        val registered = callbacks
        assertTrue(registered != null)

        val activity = Activity()
        registered!!.onActivityStarted(activity)
        assertTrue(state.isForeground.value)
        registered.onActivityStopped(activity)
        assertFalse(state.isForeground.value)
    }
}
