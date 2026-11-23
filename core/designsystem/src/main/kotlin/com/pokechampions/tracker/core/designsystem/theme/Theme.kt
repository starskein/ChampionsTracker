package com.pokechampions.tracker.core.designsystem.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

val PokeYellow = Color(0xFFFFCB05)
val PokeBlue = Color(0xFF3D7DCA)
val PokeRed = Color(0xFFE3350D)
val StatusWinGreen = Color(0xFF34C759)
val StatusLoseRed = Color(0xFFFF3B30)
val StatusNeutralGray = Color(0xFF8E8E93)

private val DarkColors = darkColorScheme(
    primary = PokeYellow,
    secondary = PokeBlue,
    tertiary = PokeRed,
)

private val LightColors = lightColorScheme(
    primary = PokeBlue,
    secondary = PokeYellow,
    tertiary = PokeRed,
)

@Composable
fun PokeChampionsTrackerTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColors
        else -> LightColors
    }

    MaterialTheme(colorScheme = colorScheme, content = content)
}
