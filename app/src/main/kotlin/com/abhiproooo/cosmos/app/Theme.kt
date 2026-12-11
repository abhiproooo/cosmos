package com.abhiproooo.cosmos.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val CosmosColors = darkColorScheme(
    primary = Color(0xFF7AA2F7),
    onPrimary = Color(0xFF0B0D12),
    background = Color(0xFF101114),
    onBackground = Color(0xFFE6E8EE),
    surface = Color(0xFF181A20),
    onSurface = Color(0xFFE6E8EE),
    surfaceVariant = Color(0xFF22252E),
    onSurfaceVariant = Color(0xFF9AA3B2),
)

@Composable
fun CosmosTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = CosmosColors, content = content)
}
