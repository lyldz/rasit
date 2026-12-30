package com.lyldz.rasit

import com.lyldz.rasit.radar.RadarMemoryPolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RadarMemoryPolicyTest {

    @Test
    fun uiHidden_isNotForwardedToMapView() {
        // Uygulama her arka plana alındığında gelen 20 değeri karo boşaltmayı tetiklememeli.
        assertFalse(RadarMemoryPolicy.shouldForwardLowMemory(RadarMemoryPolicy.TRIM_MEMORY_UI_HIDDEN))
        assertFalse(RadarMemoryPolicy.shouldForwardLowMemory(20))
    }

    @Test
    fun runningLowCriticalAndBackground_areForwarded() {
        assertTrue(RadarMemoryPolicy.shouldForwardLowMemory(RadarMemoryPolicy.TRIM_MEMORY_RUNNING_LOW))
        assertTrue(RadarMemoryPolicy.shouldForwardLowMemory(RadarMemoryPolicy.TRIM_MEMORY_RUNNING_CRITICAL))
        assertTrue(RadarMemoryPolicy.shouldForwardLowMemory(RadarMemoryPolicy.TRIM_MEMORY_BACKGROUND))
        assertTrue(RadarMemoryPolicy.shouldForwardLowMemory(60))
        assertTrue(RadarMemoryPolicy.shouldForwardLowMemory(80))
        assertTrue(RadarMemoryPolicy.shouldForwardLowMemory(120))
    }

    @Test
    fun unrelatedAndUnknownLevels_areNotForwarded() {
        assertFalse(RadarMemoryPolicy.shouldForwardLowMemory(0))
        assertFalse(RadarMemoryPolicy.shouldForwardLowMemory(RadarMemoryPolicy.TRIM_MEMORY_RUNNING_MODERATE))
        assertFalse(RadarMemoryPolicy.shouldForwardLowMemory(19))
        assertFalse(RadarMemoryPolicy.shouldForwardLowMemory(21))
        assertFalse(RadarMemoryPolicy.shouldForwardLowMemory(39))
    }
}
