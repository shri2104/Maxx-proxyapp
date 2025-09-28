package com.example.maxx.ktfiles

import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = md_theme_light_primary,
    onPrimary = md_theme_light_onPrimary,

    // Add more color mappings as needed
)

private val DarkColors = darkColorScheme(
    primary = md_theme_dark_primary,
    onPrimary = md_theme_dark_onPrimary,
    // Add more color mappings as needed
)

@Composable
fun MaxxTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColors else LightColors

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography(), // customize if needed
        content = content
    )
}
object CustomColors {
    val lightBackground = Color(0xFFF5F6F7)
    val lightCard = Color(0xFFFFFFFF)
    val lightEditButtonBackground = Color.Black
    val lightEditButtonIcon = Color.White

    val darkBackground = Color(0xFF121212)
    val darkCard = Color(0xFF1E1E1E)
    val darkEditButtonBackground = Color.White
    val darkEditButtonIcon = Color.Black

    fun backgroundColor(isDarkMode: Boolean): Color {
        return if (isDarkMode) darkBackground else lightBackground
    }

    fun cardColor(isDarkMode: Boolean): Color {
        return if (isDarkMode) darkCard else lightCard
    }

    fun editButtonBackground(isDarkMode: Boolean): Color {
        return if (isDarkMode) darkEditButtonBackground else lightEditButtonBackground
    }

    fun editButtonIcon(isDarkMode: Boolean): Color {
        return if (isDarkMode) darkEditButtonIcon else lightEditButtonIcon
    }
}


