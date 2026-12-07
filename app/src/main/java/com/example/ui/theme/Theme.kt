package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val LightColorScheme = lightColorScheme(
    primary = InkPrimaryLight,
    onPrimary = OnInkLight,
    primaryContainer = UberBlueContainer,
    onPrimaryContainer = UberBlue,
    secondary = MobilityEmerald,
    onSecondary = OnInkLight,
    secondaryContainer = MobilityEmeraldContainer,
    onSecondaryContainer = MobilityEmerald,
    tertiary = UberBlue,
    onTertiary = OnInkLight,
    tertiaryContainer = MobilityAmberContainer,
    onTertiaryContainer = MobilityAmber,
    error = MobilityRed,
    errorContainer = MobilityRedContainer,
    onErrorContainer = MobilityRed,
    background = MobilityBgLight,
    onBackground = TextPrimaryLight,
    surface = MobilitySurfaceLight,
    onSurface = TextPrimaryLight,
    surfaceVariant = MobilityContainerLight,
    onSurfaceVariant = TextSecondaryLight,
    surfaceContainerLowest = MobilitySurfaceLight,
    surfaceContainerLow = MobilityBgLight,
    surfaceContainer = MobilityContainerLight,
    surfaceContainerHigh = MobilityContainerHighLight,
    outline = MobilityBorderLight,
    outlineVariant = MobilityContainerLight
)

private val DarkColorScheme = darkColorScheme(
    primary = InkPrimaryDark,
    onPrimary = OnInkDark,
    primaryContainer = UberBlueContainerDark,
    onPrimaryContainer = UberBlueDark,
    secondary = MobilityEmeraldDark,
    onSecondary = OnInkDark,
    secondaryContainer = MobilityEmeraldContainerDark,
    onSecondaryContainer = MobilityEmeraldDark,
    tertiary = UberBlueDark,
    onTertiary = OnInkDark,
    tertiaryContainer = MobilityAmberContainerDark,
    onTertiaryContainer = MobilityAmberDark,
    error = MobilityRedDark,
    errorContainer = MobilityRedContainerDark,
    onErrorContainer = MobilityRedDark,
    background = MobilityBgDark,
    onBackground = TextPrimaryDark,
    surface = MobilitySurfaceDark,
    onSurface = TextPrimaryDark,
    surfaceVariant = MobilityContainerDark,
    onSurfaceVariant = TextSecondaryDark,
    surfaceContainerLowest = MobilityBgDark,
    surfaceContainerLow = MobilitySurfaceDark,
    surfaceContainer = MobilityContainerDark,
    surfaceContainerHigh = MobilityContainerHighDark,
    outline = MobilityBorderDark,
    outlineVariant = MobilityContainerDark
)

val RotaGridShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun RotaGridTheme(
    darkTheme: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    MaterialTheme(
        colorScheme = colorScheme,
        typography = RotaGridTypography,
        shapes = RotaGridShapes,
        content = content
    )
}
