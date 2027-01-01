package com.lyldz.rasit

import com.lyldz.rasit.data.location.LastKnownCandidate
import com.lyldz.rasit.data.location.LocationProviderPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocationProviderPolicyTest {

    private val now = 1_800_000_000_000L

    private fun candidate(
        provider: String,
        timeMs: Long = now,
        accuracyMeters: Float? = 15f,
        latitude: Double = 41.0,
        longitude: Double = 29.0
    ) = LastKnownCandidate(
        provider = provider,
        timeMs = timeMs,
        accuracyMeters = accuracyMeters,
        latitude = latitude,
        longitude = longitude
    )

    @Test
    fun selectBestLastKnown_freshInaccurateNetworkNeverBeatsRecentAccurateGps() {
        val recentGps = candidate("gps", timeMs = now - 2L * 60_000L, accuracyMeters = 15f)
        val freshNetwork = candidate("network", timeMs = now, accuracyMeters = 1500f)

        assertEquals(
            "gps",
            LocationProviderPolicy.selectBestLastKnown(listOf(freshNetwork, recentGps), now)?.provider
        )
        assertEquals(
            "gps",
            LocationProviderPolicy.selectBestLastKnown(listOf(recentGps, freshNetwork), now)?.provider
        )
    }

    @Test
    fun shouldUseLastKnownImmediately_requiresRecentAndGoodAccuracy() {
        val inaccurateRecentNetwork = candidate("network", timeMs = now, accuracyMeters = 1500f)
        assertFalse(
            LocationProviderPolicy.shouldUseLastKnownImmediately(inaccurateRecentNetwork, now)
        )

        val accurateRecentGps = candidate("gps", timeMs = now - 2L * 60_000L, accuracyMeters = 15f)
        assertTrue(LocationProviderPolicy.shouldUseLastKnownImmediately(accurateRecentGps, now))

        assertTrue(
            LocationProviderPolicy.shouldUseLastKnownImmediately(
                candidate("gps", timeMs = now, accuracyMeters = LocationProviderPolicy.GOOD_ACCURACY_METERS),
                now
            )
        )
        assertFalse(
            LocationProviderPolicy.shouldUseLastKnownImmediately(
                candidate("gps", timeMs = now, accuracyMeters = LocationProviderPolicy.GOOD_ACCURACY_METERS + 1f),
                now
            )
        )
        assertFalse(
            LocationProviderPolicy.shouldUseLastKnownImmediately(
                candidate("gps", timeMs = now - LocationProviderPolicy.RECENT_LOCATION_MS - 1L, accuracyMeters = 15f),
                now
            )
        )
        assertFalse(LocationProviderPolicy.shouldUseLastKnownImmediately(null, now))
    }

    @Test
    fun invalidCoordinatesAndNonPositiveNonFiniteAccuracyAreHandledSafely() {
        val invalidOnly = listOf(
            candidate("gps", latitude = Double.NaN, longitude = 29.0),
            candidate("gps", latitude = 95.0, longitude = 29.0),
            candidate("gps", latitude = 41.0, longitude = Double.POSITIVE_INFINITY)
        )
        assertNull(LocationProviderPolicy.selectBestLastKnown(invalidOnly, now))
        assertFalse(
            LocationProviderPolicy.shouldUseLastKnownImmediately(invalidOnly.first(), now)
        )

        val invalidButFresh = candidate("gps", accuracyMeters = 5f, latitude = Double.NaN)
        val valid = candidate("network", accuracyMeters = 1500f)
        assertEquals(
            valid,
            LocationProviderPolicy.selectBestLastKnown(listOf(invalidButFresh, valid), now)
        )

        for (badAccuracy in listOf(null, 0f, -5f, Float.NaN, Float.POSITIVE_INFINITY)) {
            val bad = candidate("gps", accuracyMeters = badAccuracy)
            assertFalse(LocationProviderPolicy.shouldUseLastKnownImmediately(bad, now))
            val selected = LocationProviderPolicy.selectBestLastKnown(listOf(bad), now)
            assertNull("Doğruluk normalize edilmeliydi: $badAccuracy", selected?.accuracyMeters)
        }

        // Taze zayıf/kötü doğruluk katmanında bilinen doğruluk bilinmeyene tercih edilir.
        val unknown = candidate("fused", accuracyMeters = null)
        val poor = candidate("network", accuracyMeters = 1500f)
        assertEquals(
            "network",
            LocationProviderPolicy.selectBestLastKnown(listOf(unknown, poor), now)?.provider
        )
    }

    @Test
    fun futureTimestampBeyondGraceWindowDoesNotOverrideRecentAccurateFix() {
        val recentGps = candidate("gps", timeMs = now - 2L * 60_000L, accuracyMeters = 15f)
        val farFutureNetwork = candidate("network", timeMs = now + 2L * 60_000L, accuracyMeters = 5f)
        assertEquals(
            "gps",
            LocationProviderPolicy.selectBestLastKnown(listOf(farFutureNetwork, recentGps), now)?.provider
        )
        assertFalse(
            LocationProviderPolicy.shouldUseLastKnownImmediately(farFutureNetwork, now)
        )

        // 60 sn gelecek toleransı içi taze sayılır; dışı bayat.
        assertTrue(
            LocationProviderPolicy.shouldUseLastKnownImmediately(
                candidate("gps", timeMs = now + 60_000L, accuracyMeters = 15f),
                now
            )
        )
        assertFalse(
            LocationProviderPolicy.shouldUseLastKnownImmediately(
                candidate("gps", timeMs = now + 60_001L, accuracyMeters = 15f),
                now
            )
        )
    }

    @Test
    fun selectFallbackLocation_prefersFreshGoodFixButRejectsFreshInaccurateOne() {
        val recentGps = candidate("gps", timeMs = now - 2L * 60_000L, accuracyMeters = 15f)
        val freshInaccurateNetwork = candidate("network", timeMs = now, accuracyMeters = 1500f)
        assertEquals(
            "gps",
            LocationProviderPolicy.selectFallbackLocation(
                fresh = freshInaccurateNetwork,
                lastKnown = recentGps,
                nowMs = now
            )?.provider
        )

        val freshGoodFused = candidate("fused", timeMs = now, accuracyMeters = 20f)
        val staleGps = candidate("gps", timeMs = now - 10L * 60_000L, accuracyMeters = 15f)
        assertEquals(
            "fused",
            LocationProviderPolicy.selectFallbackLocation(
                fresh = freshGoodFused,
                lastKnown = staleGps,
                nowMs = now
            )?.provider
        )

        val inaccurateLastKnown = candidate("network", timeMs = now, accuracyMeters = 1500f)
        assertEquals(
            "fused",
            LocationProviderPolicy.selectFallbackLocation(
                fresh = freshGoodFused,
                lastKnown = inaccurateLastKnown,
                nowMs = now
            )?.provider
        )
        assertNull(LocationProviderPolicy.selectFallbackLocation(null, null, now))
    }
}
