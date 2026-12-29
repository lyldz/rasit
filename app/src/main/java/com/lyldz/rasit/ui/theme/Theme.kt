package com.lyldz.rasit.ui.theme

import android.app.Activity
import android.provider.Settings as AndroidSettings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.lyldz.rasit.data.model.ThemeMode

@Immutable
data class RasitPalette(
    val background: Color,
    val surface: Color,
    val border: Color,
    val text: Color,
    val muted: Color,
    val accent: Color,
    val warn: Color,
    val isDark: Boolean
)

val LightPalette = RasitPalette(
    background = Color(0xFFF5F4EF),
    surface = Color(0xFFECEAE2),
    border = Color(0xFFD7D3C8),
    text = Color(0xFF17191C),
    muted = Color(0xFF535A61),
    accent = Color(0xFF285875),
    warn = Color(0xFF9A4D0D),
    isDark = false
)

val DarkPalette = RasitPalette(
    background = Color(0xFF000000),
    surface = Color(0xFF101214),
    border = Color(0xFF23272B),
    text = Color(0xFFECEBE6),
    muted = Color(0xFF98A1A8),
    accent = Color(0xFF6BA4C8),
    warn = Color(0xFFE59B4C),
    isDark = true
)

val LocalRasitPalette = staticCompositionLocalOf { LightPalette }
val LocalReducedMotion = compositionLocalOf { false }

fun TextStyle.tnum(): TextStyle = copy(fontFeatureSettings = "tnum")

private fun lightScheme(p: RasitPalette): ColorScheme = lightColorScheme(
    primary = p.accent,
    onPrimary = Color.White,
    primaryContainer = p.accent,
    onPrimaryContainer = Color.White,
    secondary = p.muted,
    onSecondary = Color.White,
    secondaryContainer = p.surface,
    onSecondaryContainer = p.text,
    tertiary = p.warn,
    onTertiary = Color.White,
    tertiaryContainer = p.surface,
    onTertiaryContainer = p.warn,
    background = p.background,
    onBackground = p.text,
    surface = p.background,
    onSurface = p.text,
    surfaceVariant = p.surface,
    onSurfaceVariant = p.muted,
    surfaceTint = p.accent,
    inverseSurface = p.text,
    inverseOnSurface = p.background,
    inversePrimary = p.accent,
    outline = p.border,
    outlineVariant = p.border,
    surfaceBright = p.background,
    surfaceDim = p.surface,
    surfaceContainerLowest = p.background,
    surfaceContainerLow = p.background,
    surfaceContainer = p.surface,
    surfaceContainerHigh = p.surface,
    surfaceContainerHighest = p.surface,
    error = p.warn,
    onError = Color.White,
    errorContainer = p.surface,
    onErrorContainer = p.warn,
    scrim = Color(0xFF000000)
)

private fun darkScheme(p: RasitPalette): ColorScheme = darkColorScheme(
    primary = p.accent,
    onPrimary = Color(0xFF06131C),
    primaryContainer = p.accent,
    onPrimaryContainer = Color(0xFF06131C),
    secondary = p.muted,
    onSecondary = Color(0xFF0B0E10),
    secondaryContainer = p.surface,
    onSecondaryContainer = p.text,
    tertiary = p.warn,
    onTertiary = Color(0xFF1A0E02),
    tertiaryContainer = p.surface,
    onTertiaryContainer = p.warn,
    background = p.background,
    onBackground = p.text,
    surface = p.background,
    onSurface = p.text,
    surfaceVariant = p.surface,
    onSurfaceVariant = p.muted,
    surfaceTint = p.accent,
    inverseSurface = p.text,
    inverseOnSurface = p.background,
    inversePrimary = p.accent,
    outline = p.border,
    outlineVariant = p.border,
    surfaceBright = p.surface,
    surfaceDim = p.background,
    surfaceContainerLowest = p.background,
    surfaceContainerLow = p.background,
    surfaceContainer = p.surface,
    surfaceContainerHigh = p.surface,
    surfaceContainerHighest = p.surface,
    error = p.warn,
    onError = Color(0xFF1A0E02),
    errorContainer = p.surface,
    onErrorContainer = p.warn,
    scrim = Color(0xFF000000)
)

private val RasitTypography: Typography = Typography().let { base ->
    base.copy(
        displayLarge = base.displayLarge.copy(
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.Medium,
            fontSize = 76.sp,
            lineHeight = 80.sp
        ),
        headlineMedium = base.headlineMedium.copy(
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.Medium,
            fontSize = 28.sp,
            lineHeight = 34.sp
        ),
        titleLarge = base.titleLarge.copy(
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.SemiBold,
            fontSize = 20.sp,
            lineHeight = 26.sp
        ),
        titleMedium = base.titleMedium.copy(
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.SemiBold,
            fontSize = 16.sp,
            lineHeight = 22.sp
        ),
        bodyLarge = base.bodyLarge.copy(fontFamily = FontFamily.SansSerif, fontSize = 16.sp, lineHeight = 24.sp),
        bodyMedium = base.bodyMedium.copy(fontFamily = FontFamily.SansSerif, fontSize = 14.sp, lineHeight = 20.sp),
        bodySmall = base.bodySmall.copy(fontFamily = FontFamily.SansSerif, fontSize = 13.sp, lineHeight = 18.sp),
        labelLarge = base.labelLarge.copy(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 14.sp),
        labelMedium = base.labelMedium.copy(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 12.sp),
        labelSmall = base.labelSmall.copy(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 11.sp)
    )
}

private val RasitShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    return remember {
        val scale = runCatching {
            AndroidSettings.Global.getFloat(context.contentResolver, AndroidSettings.Global.ANIMATOR_DURATION_SCALE, 1f)
        }.getOrDefault(1f)
        scale == 0f
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun RasitTheme(
    themeMode: ThemeMode,
    content: @Composable () -> Unit
) {
    val dark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val palette = if (dark) DarkPalette else LightPalette
    val colorScheme = if (dark) darkScheme(palette) else lightScheme(palette)
    val reducedMotion = rememberReducedMotion()

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !dark
            controller.isAppearanceLightNavigationBars = !dark
        }
    }

    CompositionLocalProvider(
        LocalRasitPalette provides palette,
        LocalReducedMotion provides reducedMotion
    ) {
        MaterialExpressiveTheme(
            colorScheme = colorScheme,
            motionScheme = MotionScheme.standard(),
            typography = RasitTypography,
            shapes = RasitShapes,
            content = content
        )
    }
}

@Composable
fun rasitColors(): RasitPalette = LocalRasitPalette.current

@Composable
fun rasitTypography(): Typography = MaterialTheme.typography
