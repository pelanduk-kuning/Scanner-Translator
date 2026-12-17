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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

val LocalIsDarkTheme = staticCompositionLocalOf { false }

private val DarkColorScheme = darkColorScheme(
    primary = StudioIndigoLight,
    onPrimary = StudioIndigoDeep,
    primaryContainer = StudioIndigoDarkContainer,
    onPrimaryContainer = StudioIndigoContainer,
    secondary = StudioTealLight,
    onSecondary = StudioOnTealContainer,
    secondaryContainer = Color(0xFF115E59),
    onSecondaryContainer = StudioTealContainer,
    tertiary = StudioEmeraldLight,
    onTertiary = StudioOnEmeraldContainer,
    tertiaryContainer = Color(0xFF065F46),
    onTertiaryContainer = StudioEmeraldContainer,
    error = Color(0xFFFCA5A5),
    onError = Color(0xFF7F1D1D),
    errorContainer = StudioOnRoseContainer,
    onErrorContainer = StudioRoseContainer,
    background = StudioDarkBg,
    onBackground = StudioDarkTextPrimary,
    surface = StudioDarkSurface,
    onSurface = StudioDarkTextPrimary,
    surfaceVariant = StudioDarkSurfaceVariant,
    onSurfaceVariant = StudioDarkTextSecondary,
    outline = StudioDarkOutline,
    outlineVariant = Color(0xFF1E293B)
)

private val LightColorScheme = lightColorScheme(
    primary = StudioIndigo,
    onPrimary = Color.White,
    primaryContainer = StudioIndigoContainer,
    onPrimaryContainer = StudioOnIndigoContainer,
    secondary = StudioTeal,
    onSecondary = Color.White,
    secondaryContainer = StudioTealContainer,
    onSecondaryContainer = StudioOnTealContainer,
    tertiary = StudioEmerald,
    onTertiary = Color.White,
    tertiaryContainer = StudioEmeraldContainer,
    onTertiaryContainer = StudioOnEmeraldContainer,
    error = StudioRose,
    onError = Color.White,
    errorContainer = StudioRoseContainer,
    onErrorContainer = StudioOnRoseContainer,
    background = StudioSlateBg,
    onBackground = StudioTextPrimary,
    surface = StudioSurface,
    onSurface = StudioTextPrimary,
    surfaceVariant = StudioSurfaceVariant,
    onSurfaceVariant = StudioTextSecondary,
    outline = StudioOutline,
    outlineVariant = StudioSurfaceContainer
)

val StudioShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun PdfTranslatorTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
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

    CompositionLocalProvider(LocalIsDarkTheme provides darkTheme) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = StudioTypography,
            shapes = StudioShapes,
            content = content
        )
    }
}
