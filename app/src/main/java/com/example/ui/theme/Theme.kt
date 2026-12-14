package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFF5DA3FF),
    onPrimary = Color(0xFF042654),
    primaryContainer = Color(0xFF0F3D82),
    onPrimaryContainer = Color(0xFFDCEBFF),
    secondary = HubSkyBlue,
    onSecondary = Color(0xFF042538),
    secondaryContainer = Color(0xFF0B3B59),
    onSecondaryContainer = Color(0xFFCFF1FF),
    background = HubDarkBackground,
    onBackground = HubDarkTextPrimary,
    surface = HubDarkSurface,
    onSurface = HubDarkTextPrimary,
    surfaceVariant = HubDarkSurfaceVariant,
    onSurfaceVariant = HubDarkTextSecondary,
    error = Color(0xFFFB7185),
    outline = Color(0xFF334155)
)

private val LightColorScheme = lightColorScheme(
    primary = HubRoyalBlue,
    onPrimary = Color.White,
    primaryContainer = HubSoftBlueContainer,
    onPrimaryContainer = HubOnSoftBlueContainer,
    secondary = HubSkyBlue,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE0F2FE),
    onSecondaryContainer = Color(0xFF0C4A6E),
    background = HubLightBackground,
    onBackground = HubLightTextPrimary,
    surface = HubLightSurface,
    onSurface = HubLightTextPrimary,
    surfaceVariant = HubLightSurfaceVariant,
    onSurfaceVariant = HubLightTextSecondary,
    error = HubAlertRed,
    outline = Color(0xFFCBD5E1)
)

@Composable
fun KothaHubTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
