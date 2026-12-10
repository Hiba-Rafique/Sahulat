package com.example.sahulat.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFFA9F1CB),
    onPrimary = Color(0xFF003824),
    background = Color(0xFF101C17),
    onBackground = Color(0xFFF0F8F3),
    surface = Color(0xFF172720),
    onSurface = Color(0xFFF0F8F3),
    surfaceVariant = Color(0xFF20392D),
    onSurfaceVariant = Color(0xFFD3E9DD),
)

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFF005C42),
    onPrimary = Color.White,
    background = Color(0xFFF3F8F5),
    onBackground = Color(0xFF132D22),
    surface = Color.White,
    onSurface = Color(0xFF132D22),
    surfaceVariant = Color(0xFFE2F5EA),
    onSurfaceVariant = Color(0xFF214637),
)

@Composable
fun SahulatTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme,
        typography = Typography,
        content = content
    )
}
