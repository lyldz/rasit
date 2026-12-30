package com.lyldz.rasit

import com.lyldz.rasit.alerts.RainProbabilitySource
import com.lyldz.rasit.alerts.RainSignal
import com.lyldz.rasit.alerts.RainSignalSource
import com.lyldz.rasit.radar.RadarContextPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RadarContextPolicyTest {

    private val now = 1_800_000_000_000L

    private fun signal(
        isRainExpected: Boolean = false,
        isStale: Boolean = false,
        probability: Int? = null,
        startTime: String? = null,
        totalMm: Double? = null,
        rainType: String = "yağmur"
    ) = RainSignal(
        cityName = "İstanbul",
        source = RainSignalSource.MINUTELY_15,
        resolutionMinutes = 15,
        fetchedAt = 1_800_000_000_000L,
        ageMs = 0L,
        isStale = isStale,
        windowStartTime = "2026-12-29T08:30",
        windowEndTime = "2026-12-29T10:30",
        probabilityPercent = probability,
        probabilitySource = probability?.let { RainProbabilitySource.MINUTELY_15 },
        totalPrecipitationMm = totalMm,
        startTime = startTime,
        startEpochSec = null,
        weatherCode = if (isRainExpected) 61 else 3,
        rainType = rainType,
        thresholdPercent = 50,
        meetsThreshold = probability?.let { it >= 50 },
        isRainExpected = isRainExpected
    )

    @Test
    fun missingOrStaleSignal_hidesContextLine() {
        assertNull(RadarContextPolicy.rainSummary(null, now))
        assertNull(RadarContextPolicy.rainSummary(signal(isStale = true), now))
    }

    @Test
    fun noRainExpected_showsReassuringForecastContextLine() {
        val summary = RadarContextPolicy.rainSummary(signal(isRainExpected = false), now)
        assertEquals("Tahmin: Önümüzdeki 2 saatte yağış beklenmiyor", summary)
        assertTrue(summary!!.startsWith("Tahmin: "))
    }

    @Test
    fun rainExpected_withDetails_startsWithTahminAndIncludesTimeProbabilityAndAmount() {
        val summary = RadarContextPolicy.rainSummary(
            signal(
                isRainExpected = true,
                probability = 80,
                startTime = "2026-12-29T09:15",
                totalMm = 1.2,
                rainType = "yağmur"
            ),
            now
        )
        assertEquals(
            "Tahmin: 09:15 civarı yağmur · %80 · 1,2 mm",
            summary
        )
        assertTrue(summary!!.startsWith("Tahmin: "))
    }

    @Test
    fun rainExpected_withoutStartTimeOrProbability_doesNotInventData() {
        val summary = RadarContextPolicy.rainSummary(
            signal(
                isRainExpected = true,
                probability = null,
                startTime = null,
                totalMm = null,
                rainType = "yağış"
            ),
            now
        )
        assertEquals("Tahmin: Önümüzdeki 2 saatte yağış bekleniyor", summary)
        assertFalse(summary!!.contains("%"))
        assertFalse(summary.contains("—"))

        val withAmountOnly = RadarContextPolicy.rainSummary(
            signal(
                isRainExpected = true,
                probability = null,
                startTime = "2026-12-29T09:15",
                totalMm = 2.5,
                rainType = "sağanak"
            ),
            now
        )
        assertEquals("Tahmin: 09:15 civarı sağanak · 2,5 mm", withAmountOnly)
        assertFalse(withAmountOnly!!.contains("%"))
    }

    @Test
    fun sufficientlyOldSignal_isHiddenEvenIfStaleFlagWasComputedEarlier() {
        val freshFlag = signal(isRainExpected = false, isStale = false)
        val oneHourMs = 60L * 60L * 1000L
        assertNull(RadarContextPolicy.rainSummary(freshFlag, freshFlag.fetchedAt + oneHourMs + 1L))
        assertEquals(
            "Tahmin: Önümüzdeki 2 saatte yağış beklenmiyor",
            RadarContextPolicy.rainSummary(freshFlag, freshFlag.fetchedAt + oneHourMs)
        )
    }
}
