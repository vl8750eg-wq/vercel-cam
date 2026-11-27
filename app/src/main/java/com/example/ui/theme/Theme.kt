package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.model.ThemeMode

private val StudioDarkColorScheme = darkColorScheme(
    primary = SignalRed,
    onPrimary = OnStudioSurface,
    primaryContainer = SignalRedDark,
    onPrimaryContainer = OnStudioSurface,
    secondary = EmeraldLink,
    onSecondary = ObsidianBackground,
    secondaryContainer = EmeraldLinkDark,
    onSecondaryContainer = EmeraldLink,
    tertiary = AmberSignal,
    onTertiary = ObsidianBackground,
    tertiaryContainer = AmberSignalDark,
    onTertiaryContainer = AmberSignal,
    background = ObsidianBackground,
    onBackground = OnStudioSurface,
    surface = StudioSurface,
    onSurface = OnStudioSurface,
    surfaceVariant = StudioSurfaceElevated,
    onSurfaceVariant = OnStudioMuted,
    outline = SlateOutline,
    outlineVariant = SlateOutline
)

private val StudioLightColorScheme = lightColorScheme(
    primary = SignalRedLight,
    onPrimary = Color.White,
    primaryContainer = SignalRedContainerLight,
    onPrimaryContainer = SignalRedLight,
    secondary = EmeraldLinkLight,
    onSecondary = Color.White,
    secondaryContainer = EmeraldLinkContainerLight,
    onSecondaryContainer = EmeraldLinkLight,
    tertiary = AmberSignalLight,
    onTertiary = Color.White,
    tertiaryContainer = AmberSignalContainerLight,
    onTertiaryContainer = AmberSignalLight,
    background = LightBackground,
    onBackground = OnLightSurface,
    surface = LightSurface,
    onSurface = OnLightSurface,
    surfaceVariant = LightSurfaceElevated,
    onSurfaceVariant = OnLightMuted,
    outline = LightOutline,
    outlineVariant = LightOutline
)

private val StudioShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp)
)

@Composable
fun NoteCastTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val isDark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }

    MaterialTheme(
        colorScheme = if (isDark) StudioDarkColorScheme else StudioLightColorScheme,
        typography = StudioTypography,
        shapes = StudioShapes,
        content = content
    )
}
