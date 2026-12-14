package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

private val CraftyDarkColorScheme = darkColorScheme(
    primary = HudCyanDark,
    onPrimary = OnHudCyanDark,
    primaryContainer = HudCyanContainerDark,
    onPrimaryContainer = OnHudCyanContainerDark,
    secondary = HudBlueSecondaryDark,
    onSecondary = OnHudBlueSecondaryDark,
    secondaryContainer = HudBlueSecondaryContainerDark,
    onSecondaryContainer = OnHudBlueSecondaryContainerDark,
    tertiary = HudTealTertiaryDark,
    onTertiary = OnHudTealTertiaryDark,
    tertiaryContainer = HudTealTertiaryContainerDark,
    onTertiaryContainer = OnHudTealTertiaryContainerDark,
    background = BackgroundHudDark,
    onBackground = OnBackgroundHudDark,
    surface = SurfaceHudDark,
    onSurface = OnSurfaceHudDark,
    surfaceVariant = SurfaceVariantHudDark,
    onSurfaceVariant = OnSurfaceVariantHudDark,
    surfaceContainerLow = SurfaceContainerLowHudDark,
    surfaceContainer = SurfaceContainerHudDark,
    surfaceContainerHigh = SurfaceContainerHighHudDark,
    outline = OutlineHudDark,
    outlineVariant = OutlineVariantHudDark,
    error = ErrorHudDark,
    onError = OnErrorHudDark,
    errorContainer = ErrorContainerHudDark,
    onErrorContainer = OnErrorContainerHudDark,
)

private val CraftyLightColorScheme = lightColorScheme(
    primary = HudCyanLight,
    onPrimary = OnHudCyanLight,
    primaryContainer = HudCyanContainerLight,
    onPrimaryContainer = OnHudCyanContainerLight,
    secondary = HudBlueSecondaryLight,
    onSecondary = OnHudBlueSecondaryLight,
    secondaryContainer = HudBlueSecondaryContainerLight,
    onSecondaryContainer = OnHudBlueSecondaryContainerLight,
    tertiary = HudTealTertiaryLight,
    onTertiary = OnHudTealTertiaryLight,
    tertiaryContainer = HudTealTertiaryContainerLight,
    onTertiaryContainer = OnHudTealTertiaryContainerLight,
    background = BackgroundHudLight,
    onBackground = OnBackgroundHudLight,
    surface = SurfaceHudLight,
    onSurface = OnSurfaceHudLight,
    surfaceVariant = SurfaceVariantHudLight,
    onSurfaceVariant = OnSurfaceVariantHudLight,
    surfaceContainerLow = SurfaceContainerLowHudLight,
    surfaceContainer = SurfaceContainerHudLight,
    surfaceContainerHigh = SurfaceContainerHighHudLight,
    outline = OutlineHudLight,
    outlineVariant = OutlineVariantHudLight,
    error = ErrorHudLight,
    onError = OnErrorHudLight,
    errorContainer = ErrorContainerHudLight,
    onErrorContainer = OnErrorContainerHudLight,
)

val CraftyShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun CraftyTheme(
    darkTheme: Boolean = true,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> CraftyDarkColorScheme
        else -> CraftyLightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = CraftyTypography,
        shapes = CraftyShapes,
        content = content
    )
}
