package com.jackderganove.drift.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.lerp
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jackderganove.drift.data.ThemeMode

/** Drift palette (see CLAUDE.md → Designsprache). */
object DriftColors {
    val Background = Color(0xFF1A1B26)
    val Surface = Color(0xFF24283B)
    val SurfaceHigh = Color(0xFF2F3549)
    val Accent = Color(0xFF7AA2F7)
    val Text = Color(0xFFC0CAF5)
    val TextMuted = Color(0xFF787C99)
    val Error = Color(0xFFF7768E)
    val Success = Color(0xFF9ECE6A)
    val Purple = Color(0xFFBB9AF7)

    // Light variant (Tokyo Night Day)
    val LightBackground = Color(0xFFE1E2E7)
    val LightSurface = Color(0xFFD0D5E3)
    val LightSurfaceHigh = Color(0xFFC4C8DA)
    val LightAccent = Color(0xFF2E7DE9)
    val LightText = Color(0xFF3760BF)
    val LightTextMuted = Color(0xFF6172B0)
}

private val DarkScheme = darkColorScheme(
    primary = DriftColors.Accent,
    onPrimary = DriftColors.Background,
    primaryContainer = DriftColors.SurfaceHigh,
    onPrimaryContainer = DriftColors.Text,
    secondary = DriftColors.Purple,
    onSecondary = DriftColors.Background,
    background = DriftColors.Background,
    onBackground = DriftColors.Text,
    surface = DriftColors.Background,
    onSurface = DriftColors.Text,
    surfaceVariant = DriftColors.Surface,
    onSurfaceVariant = DriftColors.TextMuted,
    surfaceContainerLowest = DriftColors.Background,
    surfaceContainerLow = DriftColors.Surface,
    surfaceContainer = DriftColors.Surface,
    surfaceContainerHigh = DriftColors.SurfaceHigh,
    surfaceContainerHighest = DriftColors.SurfaceHigh,
    outline = DriftColors.TextMuted,
    outlineVariant = DriftColors.SurfaceHigh,
    error = DriftColors.Error,
    onError = DriftColors.Background,
    inverseSurface = DriftColors.Text,
    inverseOnSurface = DriftColors.Background,
    inversePrimary = DriftColors.LightAccent,
)

private val LightScheme = lightColorScheme(
    primary = DriftColors.LightAccent,
    onPrimary = Color.White,
    primaryContainer = DriftColors.LightSurfaceHigh,
    onPrimaryContainer = DriftColors.LightText,
    secondary = Color(0xFF9854F1),
    background = DriftColors.LightBackground,
    onBackground = DriftColors.LightText,
    surface = DriftColors.LightBackground,
    onSurface = DriftColors.LightText,
    surfaceVariant = DriftColors.LightSurface,
    onSurfaceVariant = DriftColors.LightTextMuted,
    surfaceContainerLowest = DriftColors.LightBackground,
    surfaceContainerLow = DriftColors.LightSurface,
    surfaceContainer = DriftColors.LightSurface,
    surfaceContainerHigh = DriftColors.LightSurfaceHigh,
    surfaceContainerHighest = DriftColors.LightSurfaceHigh,
    outline = DriftColors.LightTextMuted,
    outlineVariant = DriftColors.LightSurfaceHigh,
    error = Color(0xFFF52A65),
)

private val DriftShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

private val DriftTypography = Typography().run {
    copy(
        titleLarge = titleLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
        titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold),
        bodyLarge = bodyLarge.copy(fontSize = 16.sp, lineHeight = 22.sp),
        labelLarge = labelLarge.copy(fontWeight = FontWeight.Medium),
    )
}

val TitleSmallMuted: TextStyle @Composable get() = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
fun isDarkTheme(mode: ThemeMode): Boolean = when (mode) {
    ThemeMode.DARK -> true
    ThemeMode.LIGHT -> false
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
}

/**
 * [accentHex] = colour of the active space; it replaces the primary colour (animated), so switching
 * spaces recolours the app. With Material You the wallpaper colours win.
 */
@Composable
fun DriftTheme(themeMode: ThemeMode, materialYou: Boolean, accentHex: String? = null, content: @Composable () -> Unit) {
    val dark = isDarkTheme(themeMode)
    val context = LocalContext.current
    val base: ColorScheme = when {
        materialYou && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> DarkScheme
        else -> LightScheme
    }
    val accent = accentHex?.takeUnless { materialYou && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S }
        ?.let { runCatching { Color(android.graphics.Color.parseColor(it)) }.getOrNull() }
        ?.let { if (dark) it else lerp(it, Color.Black, 0.25f) } // keep contrast on light backgrounds
    val primary by animateColorAsState(accent ?: base.primary, animationSpec = tween(450), label = "accent")
    val scheme = base.copy(primary = primary)
    MaterialTheme(colorScheme = scheme, shapes = DriftShapes, typography = DriftTypography) {
        // Text outside of a Surface would otherwise default to black
        CompositionLocalProvider(LocalContentColor provides scheme.onBackground, content = content)
    }
}
