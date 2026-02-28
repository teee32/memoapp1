package com.spacesniffer.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import com.google.accompanist.systemuicontroller.rememberSystemUiController

private val LightScheme = lightColorScheme(
    primary = Primary,
    onPrimary = TextPrimary,
    primaryContainer = Primary.copy(alpha = 0.2f),
    onPrimaryContainer = TextPrimary,
    surface = Surface,
    onSurface = TextPrimary,
    background = Surface,
    onBackground = TextPrimary,
    surfaceVariant = SurfaceCard,
    onSurfaceVariant = TextSecondary,
    outline = Divider,
    outlineVariant = Divider.copy(alpha = 0.5f)
)

@Composable
fun SpaceSnifferTheme(content: @Composable () -> Unit) {
    val systemUiController = rememberSystemUiController()
    
    SideEffect {
        systemUiController.setSystemBarsColor(
            color = Color.Transparent,
            darkIcons = true
        )
    }

    MaterialTheme(
        colorScheme = LightScheme,
        typography = AppTypography,
        shapes = Shapes,
        content = content
    )
}
