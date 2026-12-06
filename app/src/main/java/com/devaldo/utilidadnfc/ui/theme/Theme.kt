package com.devaldo.utilidadnfc.ui.theme

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private val DarkColorScheme = darkColorScheme(
    primary = HueBlue80,
    onPrimary = HueBlueContainerDark,
    primaryContainer = HueBlueContainerDark,
    onPrimaryContainer = HueBlue80,

    secondary = HueAmber80,
    onSecondary = HueAmberContainerDark,
    secondaryContainer = HueAmberContainerDark,
    onSecondaryContainer = HueAmber80,

    tertiary = HueTeal80,
    onTertiary = Color(0xFF00382F),
    tertiaryContainer = Color(0xFF005045),
    onTertiaryContainer = HueTeal80,

    background = HueSurfaceDark,
    onBackground = HueOnSurfaceDark,
    surface = HueSurfaceDark,
    onSurface = HueOnSurfaceDark,
    surfaceVariant = HueSurfaceVariantDark,
    onSurfaceVariant = Color(0xFFC7C5D0),

    outline = HueOutlineDark,
    error = HueErrorDark,
    onError = HueErrorContainerDark,
    errorContainer = HueErrorContainerDark,
    onErrorContainer = HueErrorDark
)

private val LightColorScheme = lightColorScheme(
    primary = HueBlue,
    onPrimary = Color.White,
    primaryContainer = HueBlueLight,
    onPrimaryContainer = HueBlueDark,

    secondary = HueAmber,
    onSecondary = Color.White,
    secondaryContainer = HueAmberLight,
    onSecondaryContainer = Color(0xFF4A2F00),

    tertiary = HueTeal,
    onTertiary = Color.White,
    tertiaryContainer = HueTealLight,
    onTertiaryContainer = Color(0xFF00332B),

    background = HueSurface,
    onBackground = HueOnSurface,
    surface = HueSurface,
    onSurface = HueOnSurface,
    surfaceVariant = HueSurfaceVariant,
    onSurfaceVariant = Color(0xFF46464F),

    outline = HueOutline
)

@Composable
fun UtilidadNFCTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    // Paleta fija de marca: se desactiva el color dinamico para mantener
    // una identidad visual consistente con Philips Hue.
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            window.statusBarColor = colorScheme.background.toArgb()
            window.navigationBarColor = colorScheme.background.toArgb()
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !darkTheme
                isAppearanceLightNavigationBars = !darkTheme
            }
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
