package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.data.UiThemePalette

val AppShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp)
)

@Composable
fun JavaEmulatorProTheme(
    isDarkTheme: Boolean = true,
    palette: UiThemePalette = UiThemePalette.NEON_PURPLE,
    content: @Composable () -> Unit
) {
    val primary = Color(palette.primaryHex)
    val secondary = Color(palette.secondaryHex)

    val colorScheme = if (isDarkTheme) {
        darkColorScheme(
            primary = primary,
            onPrimary = Color.White,
            primaryContainer = DeepViolet,
            onPrimaryContainer = Color.White,
            secondary = secondary,
            onSecondary = VoidBlack,
            secondaryContainer = CardElevatedDark,
            onSecondaryContainer = TextPrimaryDark,
            tertiary = ElectricLavender,
            onTertiary = Color.White,
            background = VoidBlack,
            onBackground = TextPrimaryDark,
            surface = ObsidianSurface,
            onSurface = TextPrimaryDark,
            surfaceVariant = CardDarkSurface,
            onSurfaceVariant = TextSecondaryDark,
            surfaceContainerLowest = VoidBlack,
            surfaceContainerLow = ObsidianSurface,
            surfaceContainer = CardDarkSurface,
            surfaceContainerHigh = CardElevatedDark,
            surfaceContainerHighest = Color(0xFF281C48),
            outline = CardBorderPurple,
            outlineVariant = CardBorderPurple.copy(alpha = 0.55f),
            error = CoralAlert,
            onError = Color.White
        )
    } else {
        lightColorScheme(
            primary = LightPrimary,
            onPrimary = Color.White,
            primaryContainer = LightCard,
            onPrimaryContainer = LightPrimary,
            secondary = primary,
            onSecondary = Color.White,
            tertiary = ArcadeMagenta,
            background = LightBg,
            onBackground = TextPrimaryLight,
            surface = LightSurface,
            onSurface = TextPrimaryLight,
            surfaceVariant = LightCard,
            onSurfaceVariant = TextSecondaryLight,
            outline = LightPrimary.copy(alpha = 0.55f),
            outlineVariant = LightPrimary.copy(alpha = 0.25f),
            error = CoralAlert,
            onError = Color.White
        )
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = AppTypography,
        shapes = AppShapes
    ) {
        CompositionLocalProvider(LocalContentColor provides colorScheme.onBackground) {
            content()
        }
    }
}
