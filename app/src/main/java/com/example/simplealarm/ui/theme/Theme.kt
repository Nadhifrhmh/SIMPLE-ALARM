package com.example.simplealarm.ui.theme

import android.content.Context
import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

@Immutable
data class ChronoPalette(
    val canvas: Color,
    val panel: Color,
    val panelElevated: Color,
    val recessed: Color,
    val hairline: Color,
    val inkPrimary: Color,
    val inkSecondary: Color,
    val inkMuted: Color,
    val accent: Color,
    val accentSoft: Color,
    val onAccent: Color,
    val readyGreen: Color,
    val warnAmber: Color,
    val isDark: Boolean
)

val DarkChronoPalette = ChronoPalette(
    canvas = Color(0xFF0D0E10),
    panel = Color(0xFF15171B),
    panelElevated = Color(0xFF1C1F25),
    recessed = Color(0xFF0F1114),
    hairline = Color(0xFF262A32),
    inkPrimary = Color(0xFFF4F2EC),
    inkSecondary = Color(0xFF9BA1AC),
    inkMuted = Color(0xFF646A75),
    accent = Color(0xFFFF4D1A),
    accentSoft = Color(0x26FF4D1A),
    onAccent = Color(0xFFFFFFFF),
    readyGreen = Color(0xFF2EC27E),
    warnAmber = Color(0xFFE5A50A),
    isDark = true
)

val LightChronoPalette = ChronoPalette(
    canvas = Color(0xFFF3F0E8),
    panel = Color(0xFFFFFFFF),
    panelElevated = Color(0xFFFAF8F3),
    recessed = Color(0xFFE8E4D9),
    hairline = Color(0xFFDDD8CC),
    inkPrimary = Color(0xFF14161A),
    inkSecondary = Color(0xFF5D626E),
    inkMuted = Color(0xFF6E7380),
    accent = Color(0xFFE64212),
    accentSoft = Color(0x1EE64212),
    onAccent = Color(0xFFFFFFFF),
    readyGreen = Color(0xFF1D9A60),
    warnAmber = Color(0xFFC28200),
    isDark = false
)

val LocalChronoPalette = staticCompositionLocalOf { DarkChronoPalette }
val LocalReducedMotion = staticCompositionLocalOf { false }

private val ChronoTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Light,
        fontSize = 68.sp,
        lineHeight = 72.sp,
        letterSpacing = (-2.5).sp,
        fontFeatureSettings = "tnum"
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.4).sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        letterSpacing = 0.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 1.2.sp,
        fontFeatureSettings = "tnum"
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Normal,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.6.sp,
        fontFeatureSettings = "tnum"
    )
)

fun isReducedMotionEnabled(context: Context): Boolean {
    return runCatching {
        val scale = Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f
        )
        scale == 0f
    }.getOrDefault(false)
}

private val DarkMaterialColorScheme = darkColorScheme(
    primary = DarkChronoPalette.accent,
    onPrimary = DarkChronoPalette.onAccent,
    background = DarkChronoPalette.canvas,
    onBackground = DarkChronoPalette.inkPrimary,
    surface = DarkChronoPalette.panel,
    onSurface = DarkChronoPalette.inkPrimary,
    surfaceVariant = DarkChronoPalette.panelElevated,
    onSurfaceVariant = DarkChronoPalette.inkSecondary,
    outline = DarkChronoPalette.hairline,
    error = DarkChronoPalette.accent,
    onError = DarkChronoPalette.onAccent
)

private val LightMaterialColorScheme = lightColorScheme(
    primary = LightChronoPalette.accent,
    onPrimary = LightChronoPalette.onAccent,
    background = LightChronoPalette.canvas,
    onBackground = LightChronoPalette.inkPrimary,
    surface = LightChronoPalette.panel,
    onSurface = LightChronoPalette.inkPrimary,
    surfaceVariant = LightChronoPalette.panelElevated,
    onSurfaceVariant = LightChronoPalette.inkSecondary,
    outline = LightChronoPalette.hairline,
    error = LightChronoPalette.accent,
    onError = LightChronoPalette.onAccent
)

@Composable
fun SimpleAlarmTheme(
    forceDark: Boolean = false,
    content: @Composable () -> Unit
) {
    val useDark = forceDark || isSystemInDarkTheme()
    val palette = if (useDark) DarkChronoPalette else LightChronoPalette
    val colorScheme = if (useDark) DarkMaterialColorScheme else LightMaterialColorScheme
    val context = LocalContext.current
    val reducedMotion = remember(context) { isReducedMotionEnabled(context) }

    CompositionLocalProvider(
        LocalChronoPalette provides palette,
        LocalReducedMotion provides reducedMotion
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = ChronoTypography,
            content = content
        )
    }
}
