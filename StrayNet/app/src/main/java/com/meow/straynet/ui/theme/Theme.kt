package com.meow.straynet.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val ShieldTeal = Color(0xFF5BC0BE)
val DeepNavy = Color(0xFF0B132B)
val AlertRed = Color(0xFFE53935)
val WarningAmber = Color(0xFFFFB300)
val SafeGreen = Color(0xFF2E7D32)

private val LightColors = lightColorScheme(
    primary = ShieldTeal,
    secondary = DeepNavy,
    error = AlertRed,
)

private val DarkColors = darkColorScheme(
    primary = ShieldTeal,
    secondary = ShieldTeal,
    error = AlertRed,
)

/** Pure-black OLED palette forced on in <20% Survival Mode (spec section 7.2): contrast > 15:1. */
private val SurvivalColors = darkColorScheme(
    primary = Color(0xFFFFFFFF),
    onPrimary = Color(0xFF000000),
    background = Color(0xFF000000),
    onBackground = Color(0xFFFFFFFF),
    surface = Color(0xFF000000),
    onSurface = Color(0xFFFFFFFF),
    error = Color(0xFFFF5252),
)

@Composable
fun StrayNetTheme(
    survivalMode: Boolean = false,
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colors = when {
        survivalMode -> SurvivalColors
        darkTheme -> DarkColors
        else -> LightColors
    }
    MaterialTheme(colorScheme = colors, content = content)
}
