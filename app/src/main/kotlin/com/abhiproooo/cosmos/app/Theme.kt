package com.abhiproooo.cosmos.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val CosmosColors = darkColorScheme(
    primary = Color(0xFF4772B3),
    onPrimary = Color(0xFFF2F5FA),
    background = Color(0xFF1D1D1D),
    onBackground = Color(0xFFE6E6E6),
    surface = Color(0xFF1F1F1F),
    onSurface = Color(0xFFE6E6E6),
    surfaceVariant = Color(0xFF3C3C3C),
    onSurfaceVariant = Color(0xFFA8A8A8),
)

@Composable
fun CosmosTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = CosmosColors, content = content)
}
