package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val LightColorScheme = lightColorScheme(
    primary = DeepOceanTeal,
    onPrimary = OnDeepOceanTeal,
    primaryContainer = TealMistContainer,
    onPrimaryContainer = OnTealMistContainer,
    secondary = TerracottaCoral,
    onSecondary = OnTerracottaCoral,
    secondaryContainer = WarmApricotContainer,
    onSecondaryContainer = OnWarmApricotContainer,
    tertiary = GoldenAmber,
    onTertiary = OnGoldenAmber,
    tertiaryContainer = SunlitSandContainer,
    onTertiaryContainer = OnSunlitSandContainer,
    background = ParchmentBackground,
    onBackground = EspressoInk,
    surface = WarmSandSurface,
    onSurface = EspressoInk,
    surfaceVariant = WarmSandSurface,
    onSurfaceVariant = MutedSlateText,
    surfaceContainerLowest = CrispCardSurface,
    surfaceContainerLow = ParchmentBackground,
    surfaceContainer = WarmSandSurface,
    outline = SoftStoneOutline,
    outlineVariant = SoftStoneOutline
)

private val DarkColorScheme = darkColorScheme(
    primary = NightTealPrimary,
    onPrimary = OnNightTeal,
    primaryContainer = NightTealContainer,
    onPrimaryContainer = OnNightTealContainer,
    secondary = NightCoralSecondary,
    onSecondary = OnNightCoral,
    secondaryContainer = NightCoralContainer,
    onSecondaryContainer = OnNightCoralContainer,
    tertiary = NightAmberTertiary,
    onTertiary = OnNightAmber,
    tertiaryContainer = NightAmberContainer,
    onTertiaryContainer = OnNightAmberContainer,
    background = NightAtlasBackground,
    onBackground = NightInk,
    surface = NightAtlasSurface,
    onSurface = NightInk,
    surfaceVariant = NightAtlasCard,
    onSurfaceVariant = NightMutedInk,
    surfaceContainerLowest = NightAtlasCard,
    surfaceContainerLow = NightAtlasSurface,
    surfaceContainer = NightAtlasCard,
    outline = NightOutline,
    outlineVariant = NightOutline
)

private val TRVLGuideShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun TRVLGuideTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = TRVLGuideTypography,
        shapes = TRVLGuideShapes,
        content = content
    )
}
