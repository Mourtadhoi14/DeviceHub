package dev.devicehub.core.designsystem.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import dev.devicehub.domain.model.ThemeMode

private val DarkScheme = darkColorScheme(
    primary = DeviceHubColors.ElectricBlue,
    onPrimary = Color.White,
    primaryContainer = DeviceHubColors.ElectricBlueDark,
    onPrimaryContainer = Color.White,
    secondary = DeviceHubColors.Cyan,
    onSecondary = Color(0xFF04222A),
    secondaryContainer = Color(0xFF0B3A45),
    onSecondaryContainer = DeviceHubColors.CyanSoft,
    tertiary = DeviceHubColors.Purple,
    background = DeviceHubColors.Night,
    onBackground = DeviceHubColors.TextNight,
    surface = DeviceHubColors.SurfaceNight,
    onSurface = DeviceHubColors.TextNight,
    surfaceVariant = DeviceHubColors.SurfaceNightHigh,
    onSurfaceVariant = DeviceHubColors.MutedNight,
    outline = DeviceHubColors.OutlineNight,
    outlineVariant = DeviceHubColors.OutlineNight,
    error = DeviceHubColors.Danger,
    onError = Color(0xFF2A0707),
    errorContainer = Color(0xFF3D1414),
    onErrorContainer = DeviceHubColors.Danger,
)

private val LightScheme = lightColorScheme(
    primary = DeviceHubColors.ElectricBlueDark,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCE6FF),
    onPrimaryContainer = Color(0xFF0A2A66),
    secondary = Color(0xFF0E7490),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFCFFAFE),
    onSecondaryContainer = Color(0xFF083344),
    tertiary = Color(0xFF6D28D9),
    background = DeviceHubColors.Cloud,
    onBackground = DeviceHubColors.TextLight,
    surface = DeviceHubColors.SurfaceLight,
    onSurface = DeviceHubColors.TextLight,
    surfaceVariant = DeviceHubColors.SurfaceLightHigh,
    onSurfaceVariant = DeviceHubColors.MutedLight,
    outline = DeviceHubColors.OutlineLight,
    outlineVariant = DeviceHubColors.OutlineLight,
    error = Color(0xFFB91C1C),
    onError = Color.White,
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF7F1D1D),
)

val DeviceHubShapes = Shapes(
    extraSmall = androidx.compose.foundation.shape.RoundedCornerShape(8.dp),
    small = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
    medium = androidx.compose.foundation.shape.RoundedCornerShape(18.dp),
    large = androidx.compose.foundation.shape.RoundedCornerShape(24.dp),
    extraLarge = androidx.compose.foundation.shape.RoundedCornerShape(30.dp),
)

/** Extra semantic colors that Material 3 does not model. */
@Immutable
data class DeviceHubSemanticColors(
    val success: Color,
    val warning: Color,
    val danger: Color,
    val accent: Color,
    val muted: Color,
    val glow: Color,
)

val LocalSemanticColors = staticCompositionLocalOf {
    DeviceHubSemanticColors(
        success = DeviceHubColors.Success,
        warning = DeviceHubColors.Warning,
        danger = DeviceHubColors.Danger,
        accent = DeviceHubColors.Cyan,
        muted = DeviceHubColors.MutedNight,
        glow = DeviceHubColors.ElectricBlue,
    )
}

object DeviceHubTheme {
    val semantic: DeviceHubSemanticColors
        @Composable get() = LocalSemanticColors.current
}

@Composable
fun DeviceHubTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit,
) {
    val dark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }
    val scheme = if (dark) DarkScheme else LightScheme
    val semantic = if (dark) {
        DeviceHubSemanticColors(
            success = DeviceHubColors.Success,
            warning = DeviceHubColors.Warning,
            danger = DeviceHubColors.Danger,
            accent = DeviceHubColors.Cyan,
            muted = DeviceHubColors.MutedNight,
            glow = DeviceHubColors.ElectricBlue,
        )
    } else {
        DeviceHubSemanticColors(
            success = Color(0xFF047857),
            warning = Color(0xFFB45309),
            danger = Color(0xFFB91C1C),
            accent = Color(0xFF0E7490),
            muted = DeviceHubColors.MutedLight,
            glow = DeviceHubColors.ElectricBlueDark,
        )
    }
    CompositionLocalProvider(LocalSemanticColors provides semantic) {
        MaterialTheme(
            colorScheme = scheme,
            typography = DeviceHubTypography,
            shapes = DeviceHubShapes,
            content = content,
        )
    }
}
