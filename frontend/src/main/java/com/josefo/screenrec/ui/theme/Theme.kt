package com.josefo.screenrec.ui.theme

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

private val DarkColors = darkColorScheme(
    primary = Color(0xFFFF6B76),
    onPrimary = Color(0xFF3E0007),
    primaryContainer = Color(0xFF6B1018),
    onPrimaryContainer = Color(0xFFFFDADB),
    secondary = Color(0xFF7BD8D0),
    onSecondary = Color(0xFF003733),
    secondaryContainer = Color(0xFF0E4F4A),
    onSecondaryContainer = Color(0xFFA0F2EA),
    background = Color(0xFF0F1216),
    onBackground = Color(0xFFE6E8EC),
    surface = Color(0xFF151A20),
    onSurface = Color(0xFFE6E8EC),
    surfaceVariant = Color(0xFF20262E),
    onSurfaceVariant = Color(0xFFB8C0CC),
    error = Color(0xFFFF8A80),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFFC62828),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDADB),
    onPrimaryContainer = Color(0xFF410008),
    secondary = Color(0xFF00796B),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFB2DFDB),
    onSecondaryContainer = Color(0xFF00201C),
    background = Color(0xFFF7F8FA),
    onBackground = Color(0xFF1A1C1E),
    surface = Color.White,
    onSurface = Color(0xFF1A1C1E),
    surfaceVariant = Color(0xFFEEF1F5),
    onSurfaceVariant = Color(0xFF44474E),
    error = Color(0xFFBA1A1A),
)

@Composable
fun ScreenRecTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val colors = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColors
        else -> LightColors
    }
    MaterialTheme(colorScheme = colors, content = content)
}
