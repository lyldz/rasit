package com.lyldz.rasit

import com.lyldz.rasit.data.model.DailyPoint
import com.lyldz.rasit.util.ChartMath
import com.lyldz.rasit.util.DailyRangeScale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ChartMathTest {

    private fun day(date: String, min: Double?, max: Double?) = DailyPoint(
        date = date,
        weatherCode = 2,
        tempMaxC = max,
        tempMinC = min,
        precipitationSumMm = 0.0,
        precipitationProbabilityMax = 0,
        sunrise = null,
        sunset = null,
        uvIndexMax = null,
        windMaxKmh = null,
        windGustsMaxKmh = null
    )

    @Test
    fun dailyRangeScale_usesOnlyValidPairsFromVisibleDays() {
        assertNull(ChartMath.dailyRangeScale(emptyList()))
        assertNull(
            ChartMath.dailyRangeScale(
                listOf(
                    day("2026-12-29", null, 10.0),
                    day("2026-12-30", 5.0, null),
                    day("2026-12-31", 15.0, 12.0),
                    day("2027-01-01", Double.NaN, 9.0),
                    day("2027-01-02", 4.0, Double.POSITIVE_INFINITY)
                )
            )
        )

        val days = listOf(
            day("2026-12-29", 5.0, 10.0),
            day("2026-12-30", null, 30.0),
            day("2026-12-31", 15.0, 12.0),
            day("2027-01-01", 2.0, 8.0)
        ) + (1..7).map { index -> day("2027-01-0${index + 1}", -50.0, 50.0) }

        // Varsayılan görünür pencere en fazla 10 gündür; ilk 10 günün geçerli çiftleri:
        // 5..10, 2..8, (-50..50) x6 (11. gün -50..50 dışarıda kalır).
        val scale = ChartMath.dailyRangeScale(days)
        assertNotNull(scale)
        assertEquals(-50.0, scale!!.minC, 0.001)
        assertEquals(50.0, scale.maxC, 0.001)

        val firstTenScale = ChartMath.dailyRangeScale(days, maxDays = 4)
        assertNotNull(firstTenScale)
        assertEquals(2.0, firstTenScale!!.minC, 0.001)
        assertEquals(10.0, firstTenScale.maxC, 0.001)
        assertNull(ChartMath.dailyRangeScale(days, maxDays = 0))
    }

    @Test
    fun dailyRangePosition_placesValidPairsAndLeavesInvalidEmpty() {
        val scale = DailyRangeScale(minC = 2.0, maxC = 10.0)

        val full = ChartMath.dailyRangePosition(day("2026-12-29", 2.0, 10.0), scale)
        assertNotNull(full)
        assertEquals(0f, full!!.startFraction, 0.0001f)
        assertEquals(1f, full.endFraction, 0.0001f)
        assertFalse(full.isZeroRange)

        val mid = ChartMath.dailyRangePosition(day("2026-12-29", 5.0, 8.0), scale)!!
        assertEquals(0.375f, mid.startFraction, 0.0001f)
        assertEquals(0.75f, mid.endFraction, 0.0001f)
        assertFalse(mid.isZeroRange)

        assertNull(ChartMath.dailyRangePosition(day("2026-12-29", null, 6.0), scale))
        assertNull(ChartMath.dailyRangePosition(day("2026-12-29", 6.0, null), scale))
        assertNull(ChartMath.dailyRangePosition(day("2026-12-29", 9.0, 3.0), scale))
        assertNull(ChartMath.dailyRangePosition(day("2026-12-29", Double.NaN, 6.0), scale))
        assertNull(ChartMath.dailyRangePosition(day("2026-12-29", 3.0, 6.0), null))

        // Ölçek dışına taşan ama geçerli çiftler 0f..1f aralığına sıkıştırılır.
        val clampedLow = ChartMath.dailyRangePosition(day("2026-12-29", -100.0, 5.0), scale)!!
        assertEquals(0f, clampedLow.startFraction, 0.0001f)
        assertEquals(0.375f, clampedLow.endFraction, 0.0001f)
        val clampedHigh = ChartMath.dailyRangePosition(day("2026-12-29", 9.0, 100.0), scale)!!
        assertEquals(0.875f, clampedHigh.startFraction, 0.0001f)
        assertEquals(1f, clampedHigh.endFraction, 0.0001f)
        val beyond = ChartMath.dailyRangePosition(day("2026-12-29", 100.0, 200.0), scale)!!
        assertEquals(1f, beyond.startFraction, 0.0001f)
        assertEquals(1f, beyond.endFraction, 0.0001f)
        assertFalse(beyond.isZeroRange)
    }

    @Test
    fun dailyRangePosition_handlesZeroRangeAndAllEqualScale() {
        val scale = DailyRangeScale(minC = 2.0, maxC = 10.0)
        val single = ChartMath.dailyRangePosition(day("2026-12-29", 6.0, 6.0), scale)!!
        assertTrue(single.isZeroRange)
        assertEquals(0.5f, single.startFraction, 0.0001f)
        assertEquals(0.5f, single.endFraction, 0.0001f)

        val equalDays = listOf(
            day("2026-12-29", 3.0, 3.0),
            day("2026-12-30", 3.0, 3.0)
        )
        val equalScale = ChartMath.dailyRangeScale(equalDays)!!
        assertEquals(3.0, equalScale.minC, 0.0)
        assertEquals(3.0, equalScale.maxC, 0.0)
        val equalPosition = ChartMath.dailyRangePosition(equalDays[0], equalScale)!!
        assertTrue(equalPosition.isZeroRange)
        assertEquals(0.5f, equalPosition.startFraction, 0.0001f)
        assertEquals(0.5f, equalPosition.endFraction, 0.0001f)
    }

    @Test
    fun dailyRangePosition_clampsExtremeTemperatureDifferencesSafely() {
        val scale = DailyRangeScale(minC = -1e308, maxC = 1e308)
        val position = ChartMath.dailyRangePosition(day("2026-12-29", -5e307, 5e307), scale)!!
        assertTrue(position.startFraction in 0f..1f)
        assertTrue(position.endFraction in 0f..1f)
        assertTrue(position.startFraction.isFinite())
        assertTrue(position.endFraction.isFinite())
        assertTrue(position.startFraction <= position.endFraction)
        assertEquals(0.25f, position.startFraction, 0.001f)
        assertEquals(0.75f, position.endFraction, 0.001f)
    }

    @Test
    fun hourlyGeometry_curveBarsAndMarkerShareSameSlotAxis() {
        val count = 24
        val width = 240f
        val slot = width / count
        for (index in 0 until count) {
            val center = ChartMath.hourlySlotCenter(index.toFloat(), count, width)
            assertEquals((index + 0.5f) * slot, center, 0.0001f)
            // Saat merkezinin altına düşen dokunma aynı indekse eşlenir.
            assertEquals(index, ChartMath.nearestHourIndex(center, count, width))
        }
        // Komşu indekslerin ortak sınırı bir sonraki saate aittir.
        assertEquals(0, ChartMath.nearestHourIndex(9.99f, count, width))
        assertEquals(1, ChartMath.nearestHourIndex(10.01f, count, width))
        assertEquals(0, ChartMath.nearestHourIndex(-50f, count, width))
        assertEquals(count - 1, ChartMath.nearestHourIndex(width + 50f, count, width))
        assertEquals(0, ChartMath.nearestHourIndex(Float.NaN, count, width))
        assertEquals(0, ChartMath.nearestHourIndex(5f, 0, width))
        assertEquals(0, ChartMath.nearestHourIndex(5f, count, 0f))

        // Ondalıklı (animasyonlu) işaretçi konumu komşu saat merkezleri arasındadır.
        val between = ChartMath.hourlySlotCenter(1.5f, count, width)
        assertEquals(
            (ChartMath.hourlySlotCenter(1f, count, width) + ChartMath.hourlySlotCenter(2f, count, width)) / 2f,
            between,
            0.0001f
        )
        // Sınır dışı indeksler ilk/son saat merkezine kilitlenir (işaretçi tuval dışına çıkmaz).
        assertEquals(
            ChartMath.hourlySlotCenter(0f, count, width),
            ChartMath.hourlySlotCenter(-5f, count, width),
            0.0001f
        )
        assertEquals(
            ChartMath.hourlySlotCenter((count - 1).toFloat(), count, width),
            ChartMath.hourlySlotCenter(999f, count, width),
            0.0001f
        )
        // Tek saatlik veride merkez, tuvalin ortasıdır.
        assertEquals(width / 2f, ChartMath.hourlySlotCenter(0f, 1, width), 0.0001f)
    }

    @Test
    fun valueFractionAndYPosition_clampSafely() {
        assertEquals(0f, ChartMath.valueFraction(0.0, 0.0, 10.0), 0.0001f)
        assertEquals(1f, ChartMath.valueFraction(10.0, 0.0, 10.0), 0.0001f)
        assertEquals(0.5f, ChartMath.valueFraction(5.0, 0.0, 10.0), 0.0001f)
        assertEquals(0f, ChartMath.valueFraction(-50.0, 0.0, 10.0), 0.0001f)
        assertEquals(1f, ChartMath.valueFraction(50.0, 0.0, 10.0), 0.0001f)
        assertEquals(0.5f, ChartMath.valueFraction(Double.NaN, 0.0, 10.0), 0.0001f)
        assertEquals(0.5f, ChartMath.valueFraction(null, 0.0, 10.0), 0.0001f)
        assertEquals(0.5f, ChartMath.valueFraction(5.0, 5.0, 5.0), 0.0001f)

        assertEquals(0f, ChartMath.valueToY(10.0, 0.0, 10.0, top = 0f, bottom = 100f), 0.0001f)
        assertEquals(100f, ChartMath.valueToY(0.0, 0.0, 10.0, top = 0f, bottom = 100f), 0.0001f)
        assertEquals(50f, ChartMath.valueToY(5.0, 0.0, 10.0, top = 0f, bottom = 100f), 0.0001f)
        assertTrue(ChartMath.valueToY(-999.0, 0.0, 10.0, top = 0f, bottom = 100f) in 0f..100f)
    }
}
