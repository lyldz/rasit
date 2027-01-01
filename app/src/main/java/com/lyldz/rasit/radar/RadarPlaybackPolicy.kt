package com.lyldz.rasit.radar

import com.lyldz.rasit.data.model.RadarFrame
import com.lyldz.rasit.data.model.SavedCity
import com.lyldz.rasit.util.Coordinates
import kotlin.math.roundToInt

/** Harita üzerinde odaklanılacak geçerli konum. */
data class RadarFocusTarget(
    val latitude: Double,
    val longitude: Double
)

/**
 * Radar oynatma, zaman çizelgesi ve kare seçimi için saf (Compose'dan bağımsız) politikalar.
 *
 * Boş (`0` kare), tek (`1` kare) ve çok kareli durumlar burada güvenli biçimde ele alınır;
 * UI ve ViewModel aynı kuralları kullanır. Böylece sıfıra bölme, geçersiz `valueRange`
 * veya kare yenilenirken yanlış indekse düşme gibi durumlar oluşmaz.
 */
object RadarPlaybackPolicy {

    const val FOCUS_LOCATION_DESCRIPTION = "Konuma odaklan"
    const val TIMELINE_SLIDER_DESCRIPTION = "Radar zaman çizelgesi"
    const val EMPTY_OR_SINGLE_SLIDER_MIN = 0f
    const val EMPTY_OR_SINGLE_SLIDER_MAX = 1f
    const val FOCUS_ZOOM = 8.5
    const val MIN_MAP_ZOOM = 2.0
    const val MAX_MAP_ZOOM = 13.0
    const val FOCUS_ANIMATION_MS = 600

    /** Oynatma en az iki kare gerektirir. */
    fun canPlay(frameCount: Int): Boolean = frameCount > 1

    /** Seçili kareyi güvenli indeksle döner; boş listede çökmez. */
    fun selectedFrame(frames: List<RadarFrame>, selectedIndex: Int): RadarFrame? {
        if (frames.isEmpty()) return null
        return frames[selectedIndex.coerceIn(0, frames.lastIndex)]
    }

    /** Slider yalnızca iki ve daha fazla karede etkileşimli/aralıklıdır. */
    fun sliderRange(frameCount: Int): ClosedFloatingPointRange<Float>? =
        if (canPlay(frameCount)) {
            EMPTY_OR_SINGLE_SLIDER_MIN..(frameCount - 1).toFloat()
        } else {
            null
        }

    /**
     * `SliderState` için her zaman geçerli aralık. Tek/boş karede genişlik sıfır olan
     * `0f..0f` yerine güvenli `0f..1f` kullanılır; slider devre dışıdır.
     */
    fun sliderStateRange(frameCount: Int): ClosedFloatingPointRange<Float> =
        sliderRange(frameCount) ?: (EMPTY_OR_SINGLE_SLIDER_MIN..EMPTY_OR_SINGLE_SLIDER_MAX)

    fun sliderSteps(frameCount: Int): Int = (frameCount - 2).coerceAtLeast(0)

    fun sliderValue(selectedIndex: Int, frameCount: Int): Float {
        if (frameCount <= 1) return EMPTY_OR_SINGLE_SLIDER_MIN
        return selectedIndex.coerceIn(0, frameCount - 1).toFloat()
    }

    /** Slider değerini güvenli kare indeksine çevirir; NaN/sonsuz değerlerde 0 döner. */
    fun sliderIndex(value: Float, frameCount: Int): Int {
        if (frameCount <= 1) return 0
        if (!value.isFinite()) return 0
        return value.roundToInt().coerceIn(0, frameCount - 1)
    }

    /** Oynatma bir sonraki kareye sarar; tek/boş karede mevcut indeks korunur. */
    fun nextIndex(currentIndex: Int, frameCount: Int): Int {
        if (!canPlay(frameCount)) return currentIndex.coerceAtLeast(0)
        return (currentIndex.coerceIn(0, frameCount - 1) + 1) % frameCount
    }

    fun clampIndex(index: Int, frameCount: Int): Int =
        if (frameCount <= 0) 0 else index.coerceIn(0, frameCount - 1)

    fun frameCounter(selectedIndex: Int, frameCount: Int): String {
        if (frameCount <= 0) return "0/0"
        return "${clampIndex(selectedIndex, frameCount) + 1}/$frameCount"
    }

    /**
     * Yenileme sonrası seçili kareyi indeks yerine [RadarFrame.timeSeconds] ile eşler.
     * Aynı zaman yoksa en güncel (son) kareye düşer; boş manifestte 0 döner.
     */
    fun indexAfterRefresh(frames: List<RadarFrame>, previousTimeSeconds: Long?): Int {
        if (frames.isEmpty()) return 0
        if (previousTimeSeconds != null) {
            val matched = frames.indexOfFirst { it.timeSeconds == previousTimeSeconds }
            if (matched >= 0) return matched
        }
        return frames.lastIndex
    }

    /** Seçili şehrin koordinatı geçerliyse odak hedefini döner; yoksa null (buton gizli). */
    fun focusTarget(city: SavedCity?): RadarFocusTarget? {
        if (city == null || !Coordinates.isValid(city.latitude, city.longitude)) return null
        return RadarFocusTarget(city.latitude, city.longitude)
    }
}
