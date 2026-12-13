package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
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
    primary = CraftyOrangeDark,
    onPrimary = OnCraftyOrangeDark,
    primaryContainer = CraftyOrangeContainerDark,
    onPrimaryContainer = OnCraftyOrangeContainerDark,
    secondary = CraftyIndigoDark,
    onSecondary = OnCraftyIndigoDark,
    secondaryContainer = CraftyIndigoContainerDark,
    onSecondaryContainer = OnCraftyIndigoContainerDark,
    tertiary = CraftyTealDark,
    onTertiary = OnCraftyTealDark,
    tertiaryContainer = CraftyTealContainerDark,
    onTertiaryContainer = OnCraftyTealContainerDark,
    background = BackgroundDark,
    onBackground = OnBackgroundDark,
    surface = SurfaceDark,
    onSurface = OnSurfaceDark,
    surfaceVariant = SurfaceVariantDark,
    onSurfaceVariant = OnSurfaceVariantDark,
    surfaceContainerLow = SurfaceContainerLowDark,
    surfaceContainer = SurfaceContainerDark,
    surfaceContainerHigh = SurfaceContainerHighDark,
    outline = OutlineDark,
    outlineVariant = OutlineVariantDark,
    error = ErrorDark,
    onError = OnErrorDark,
    errorContainer = ErrorContainerDark,
    onErrorContainer = OnErrorContainerDark,
)

private val CraftyLightColorScheme = lightColorScheme(
    primary = CraftyOrangeLight,
    onPrimary = OnCraftyOrangeLight,
    primaryContainer = CraftyOrangeContainerLight,
    onPrimaryContainer = OnCraftyOrangeContainerLight,
    secondary = CraftyIndigoLight,
    onSecondary = OnCraftyIndigoLight,
    secondaryContainer = CraftyIndigoContainerLight,
    onSecondaryContainer = OnCraftyIndigoContainerLight,
    tertiary = CraftyTealLight,
    onTertiary = OnCraftyTealLight,
    tertiaryContainer = CraftyTealContainerLight,
    onTertiaryContainer = OnCraftyTealContainerLight,
    background = BackgroundLight,
    onBackground = OnBackgroundLight,
    surface = SurfaceLight,
    onSurface = OnSurfaceLight,
    surfaceVariant = SurfaceVariantLight,
    onSurfaceVariant = OnSurfaceVariantLight,
    surfaceContainerLow = SurfaceContainerLowLight,
    surfaceContainer = SurfaceContainerLight,
    surfaceContainerHigh = SurfaceContainerHighLight,
    outline = OutlineLight,
    outlineVariant = OutlineVariantLight,
    error = ErrorLight,
    onError = OnErrorLight,
    errorContainer = ErrorContainerLight,
    onErrorContainer = OnErrorContainerLight,
)

val CraftyShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun CraftyTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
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
