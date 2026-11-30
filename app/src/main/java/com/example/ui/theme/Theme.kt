package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val VoicePilotDarkScheme = darkColorScheme(
    primary = ElectricCobaltBright,
    onPrimary = Color(0xFF04122B),
    primaryContainer = CobaltContainerDark,
    onPrimaryContainer = OnCobaltDark,
    secondary = SignalMintBright,
    onSecondary = Color(0xFF02261C),
    secondaryContainer = MintContainerDark,
    onSecondaryContainer = Color(0xFFA7F3D0),
    tertiary = ListeningCoral,
    onTertiary = Color.White,
    tertiaryContainer = ListeningCoralContainer,
    onTertiaryContainer = Color(0xFFFECACA),
    background = ObsidianBg,
    onBackground = SlateInkLight,
    surface = ObsidianSurface,
    onSurface = SlateInkLight,
    surfaceVariant = ObsidianSurfaceElevated,
    onSurfaceVariant = SlateMutedLight,
    outline = ObsidianOutline,
    outlineVariant = Color(0xFF1D2C52)
)

private val VoicePilotLightScheme = lightColorScheme(
    primary = DeepCobaltLight,
    onPrimary = Color.White,
    primaryContainer = CobaltContainerLight,
    onPrimaryContainer = Color(0xFF0F296B),
    secondary = MintLight,
    onSecondary = Color.White,
    secondaryContainer = MintContainerLight,
    onSecondaryContainer = Color(0xFF064E3B),
    tertiary = ListeningCoral,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFE4DE),
    onTertiaryContainer = Color(0xFF7F1D1D),
    background = DaylightBg,
    onBackground = InkDark,
    surface = DaylightSurface,
    onSurface = InkDark,
    surfaceVariant = DaylightSurfaceVariant,
    onSurfaceVariant = InkMutedDark,
    outline = DaylightOutline,
    outlineVariant = Color(0xFFDCE5F7)
)

@Composable
fun VoicePilotTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) VoicePilotDarkScheme else VoicePilotLightScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = VoicePilotTypography,
        content = content
    )
}
