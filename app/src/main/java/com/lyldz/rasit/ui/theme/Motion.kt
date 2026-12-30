package com.lyldz.rasit.ui.theme

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer

/** GPU dostu, 300 ms altı basma geri bildirimi. Hareket azaltma açıksa anlık olur. */
@Composable
fun Modifier.pressScale(
    interactionSource: MutableInteractionSource,
    reducedMotion: Boolean = LocalReducedMotion.current,
    pressedScale: Float = 0.97f
): Modifier {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && !reducedMotion) pressedScale else 1f,
        animationSpec = if (reducedMotion) {
            snap()
        } else {
            spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow)
        },
        label = "pressScale"
    )
    return this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/** Grafik seçim işaretçisi hareket süresi (300 ms sınırının altında). */
const val CHART_SELECTION_DURATION_MS = 180

/**
 * Grafik üzerindeki seçim konumunu (saat indeksi veya işaretçi koordinatı) GPU dostu
 * biçimde yumuşatır. [LocalReducedMotion] açıkken geçiş anlık (`snap`) olur.
 */
@Composable
fun rememberChartSelection(
    target: Float,
    reducedMotion: Boolean = LocalReducedMotion.current,
    durationMillis: Int = CHART_SELECTION_DURATION_MS
): Float {
    val value by animateFloatAsState(
        targetValue = target,
        animationSpec = if (reducedMotion) {
            snap()
        } else {
            tween(
                durationMillis = durationMillis.coerceIn(1, 299),
                easing = FastOutSlowInEasing
            )
        },
        label = "chartSelection"
    )
    return value
}
