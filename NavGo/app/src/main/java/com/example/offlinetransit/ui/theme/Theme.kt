package com.example.offlinetransit.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

enum class ThemeMode { LIGHT, DARK, SYSTEM }

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFF087F83),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD1EFEB),
    onPrimaryContainer = Color(0xFF063F43),
    secondary = Color(0xFFB77928),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFF5E4C9),
    onSecondaryContainer = Color(0xFF4D3210),
    tertiary = Color(0xFF365C78),
    background = Color(0xFFF2F5F6),
    onBackground = Color(0xFF17242B),
    surface = Color(0xFFFCFDFD),
    onSurface = Color(0xFF17242B),
    surfaceVariant = Color(0xFFE4EBED),
    onSurfaceVariant = Color(0xFF52636A),
    outline = Color(0xFF9BAEB2)
)

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFF55C8C0),
    onPrimary = Color(0xFF002F30),
    primaryContainer = Color(0xFF075B5C),
    onPrimaryContainer = Color(0xFFD0F5F0),
    secondary = Color(0xFFE0B36F),
    onSecondary = Color(0xFF38230A),
    secondaryContainer = Color(0xFF5A411F),
    onSecondaryContainer = Color(0xFFFFE7C1),
    tertiary = Color(0xFF91B9D8),
    background = Color(0xFF0C1722),
    onBackground = Color(0xFFE7EFF2),
    surface = Color(0xFF142331),
    onSurface = Color(0xFFE7EFF2),
    surfaceVariant = Color(0xFF253746),
    onSurfaceVariant = Color(0xFFB4C4CB),
    outline = Color(0xFF536B78)
)

@Composable
fun NavGoTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val darkTheme = when (themeMode) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    MaterialTheme(colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme, content = content)
}
