package com.example.offlinetransit

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val TealPrimary = Color(0xFF00897B)
val TealDark = Color(0xFF005B4F)
val TealLight = Color(0xFF4EBAAA)
val OrangeSecondary = Color(0xFFFB8C00)
val OrangeContainer = Color(0xFFFFE0B2)
private val LightColors = lightColorScheme(
    primary = TealPrimary,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFB2DFDB),
    onPrimaryContainer = TealDark,
    secondary = OrangeSecondary,
    onSecondary = Color.White,
    secondaryContainer = OrangeContainer,
    background = Color(0xFFF4F8F8),
    surface = Color.White
)

private val DarkColors = darkColorScheme(
    primary = TealLight,
    onPrimary = Color.Black,
    primaryContainer = TealDark,
    onPrimaryContainer = Color.White,
    secondary = OrangeSecondary,
    onSecondary = Color.Black,
    background = Color(0xFF0F1514),
    surface = Color(0xFF182221)
)

enum class ThemeMode { LIGHT, DARK, SYSTEM }

@Composable
fun NavGoTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val darkTheme = when (themeMode) {
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content
    )
}