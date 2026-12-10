package com.phonewheel.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.phonewheel.app.R
import com.phonewheel.app.input.ThemeMode

val InterFontFamily = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold),
    Font(R.font.inter_bold, FontWeight.Bold),
)

@Immutable
data class WheelColors(
    val background: Color,
    val surface: Color,
    val surfaceTonal: Color,
    val surfacePressed: Color,
    val accent: Color,
    val accentTint: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val isDark: Boolean,
)

private val DarkWheelColors = WheelColors(
    background = Color(0xFF000000),
    surface = Color(0xFF0D0D10),
    surfaceTonal = Color(0xFF18181D),
    surfacePressed = Color(0xFF24242C),
    accent = Color(0xFF3B82F6),
    accentTint = Color(0x383B82F6),
    textPrimary = Color(0xFFF4F4F5),
    textSecondary = Color(0xFFA1A1AA),
    isDark = true,
)

private val LightWheelColors = WheelColors(
    background = Color(0xFFF4F4F5),
    surface = Color(0xFFFFFFFF),
    surfaceTonal = Color(0xFFE4E4E7),
    surfacePressed = Color(0xFFD4D4D8),
    accent = Color(0xFF2563EB),
    accentTint = Color(0x242563EB),
    textPrimary = Color(0xFF09090B),
    textSecondary = Color(0xFF52525B),
    isDark = false,
)

val LocalWheelColors = staticCompositionLocalOf { DarkWheelColors }

object WheelPalette {
    val Background: Color
        @Composable @ReadOnlyComposable get() = LocalWheelColors.current.background
    val Surface: Color
        @Composable @ReadOnlyComposable get() = LocalWheelColors.current.surface
    val SurfaceTonal: Color
        @Composable @ReadOnlyComposable get() = LocalWheelColors.current.surfaceTonal
    val SurfacePressed: Color
        @Composable @ReadOnlyComposable get() = LocalWheelColors.current.surfacePressed
    val Accent: Color
        @Composable @ReadOnlyComposable get() = LocalWheelColors.current.accent
    val AccentTint: Color
        @Composable @ReadOnlyComposable get() = LocalWheelColors.current.accentTint
    val TextPrimary: Color
        @Composable @ReadOnlyComposable get() = LocalWheelColors.current.textPrimary
    val TextSecondary: Color
        @Composable @ReadOnlyComposable get() = LocalWheelColors.current.textSecondary
}

private val DarkScheme = darkColorScheme(
    primary = DarkWheelColors.accent,
    onPrimary = Color(0xFFFFFFFF),
    secondary = DarkWheelColors.accent,
    onSecondary = Color(0xFFFFFFFF),
    background = DarkWheelColors.background,
    surface = DarkWheelColors.surface,
    surfaceVariant = DarkWheelColors.surfaceTonal,
    onBackground = DarkWheelColors.textPrimary,
    onSurface = DarkWheelColors.textPrimary,
    onSurfaceVariant = DarkWheelColors.textSecondary,
)

private val LightScheme = lightColorScheme(
    primary = LightWheelColors.accent,
    onPrimary = Color(0xFFFFFFFF),
    secondary = LightWheelColors.accent,
    onSecondary = Color(0xFFFFFFFF),
    background = LightWheelColors.background,
    surface = LightWheelColors.surface,
    surfaceVariant = LightWheelColors.surfaceTonal,
    onBackground = LightWheelColors.textPrimary,
    onSurface = LightWheelColors.textPrimary,
    onSurfaceVariant = LightWheelColors.textSecondary,
)

private val WheelTypography = Typography(
    headlineSmall = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
    ),
    titleLarge = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 18.sp,
        lineHeight = 24.sp,
    ),
    titleSmall = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = InterFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
)

@Composable
fun PhoneWheelTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit,
) {
    val isDark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }
    val wheelColors = if (isDark) DarkWheelColors else LightWheelColors
    val colorScheme = if (isDark) DarkScheme else LightScheme

    CompositionLocalProvider(LocalWheelColors provides wheelColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = WheelTypography,
            content = content,
        )
    }
}
