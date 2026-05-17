package com.snakesan.protocolhydration

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// --- COLORS ---
val ProtocolBg = Color(0xFF050505)
val NeonCyan = Color(0xFF00F3FF)
val NeonPink = Color(0xFFFF0055)
val NeonGreen = Color(0xFF00FF41) // Hydration Primary Key

@Composable
fun NeonTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = NeonGreen,
            secondary = NeonCyan,
            tertiary = NeonPink,
            background = ProtocolBg,
            surface = ProtocolBg
        ),
        content = content
    )
}
