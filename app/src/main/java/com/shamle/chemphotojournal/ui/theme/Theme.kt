package com.shamle.chemphotojournal.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// A calm "lab notebook" palette: deep teal for structure, warm amber reserved for capture.
private val Teal10 = Color(0xFF00201E)
private val Teal20 = Color(0xFF003734)
private val Teal30 = Color(0xFF0A4F4B)
private val Teal40 = Color(0xFF0E5E5A)
private val Teal80 = Color(0xFF7FD5CC)
private val Teal90 = Color(0xFFB8F0E8)
private val Teal95 = Color(0xFFDDF7F2)

private val Slate40 = Color(0xFF4A6360)
private val Slate80 = Color(0xFFB1CCC8)
private val Slate90 = Color(0xFFCDE8E3)

private val Amber40 = Color(0xFF8A5100)
private val Amber80 = Color(0xFFFFB960)
private val Amber90 = Color(0xFFFFDDB8)
private val Amber10 = Color(0xFF2C1600)

private val LightColors = lightColorScheme(
    primary = Teal40, onPrimary = Color.White, primaryContainer = Teal90, onPrimaryContainer = Teal10,
    secondary = Slate40, onSecondary = Color.White, secondaryContainer = Slate90, onSecondaryContainer = Color(0xFF06201D),
    tertiary = Amber40, onTertiary = Color.White, tertiaryContainer = Amber90, onTertiaryContainer = Amber10,
    background = Color(0xFFF6FAF8), onBackground = Color(0xFF171D1C),
    surface = Color(0xFFF6FAF8), onSurface = Color(0xFF171D1C),
    surfaceVariant = Color(0xFFDAE5E2), onSurfaceVariant = Color(0xFF3F4947),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF0F5F3),
    surfaceContainer = Color(0xFFEAEFED), surfaceContainerHigh = Color(0xFFE4E9E7), surfaceContainerHighest = Color(0xFFDEE4E2),
    outline = Color(0xFF6F7977), outlineVariant = Color(0xFFBEC9C6),
    error = Color(0xFFBA1A1A),
)

private val DarkColors = darkColorScheme(
    primary = Teal80, onPrimary = Teal20, primaryContainer = Teal30, onPrimaryContainer = Teal90,
    secondary = Slate80, onSecondary = Color(0xFF1C3532), secondaryContainer = Color(0xFF334B48), onSecondaryContainer = Slate90,
    tertiary = Amber80, onTertiary = Color(0xFF4A2800), tertiaryContainer = Color(0xFF693C00), onTertiaryContainer = Amber90,
    background = Color(0xFF0F1514), onBackground = Color(0xFFDEE4E2),
    surface = Color(0xFF0F1514), onSurface = Color(0xFFDEE4E2),
    surfaceVariant = Color(0xFF3F4947), onSurfaceVariant = Color(0xFFBEC9C6),
    surfaceContainerLowest = Color(0xFF0A0F0E), surfaceContainerLow = Color(0xFF171D1C),
    surfaceContainer = Color(0xFF1B2120), surfaceContainerHigh = Color(0xFF252B2A), surfaceContainerHighest = Color(0xFF303635),
    outline = Color(0xFF889391), outlineVariant = Color(0xFF3F4947),
)

private val base = Typography()
private val AppTypography = Typography(
    displaySmall = base.displaySmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp),
    headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.25).sp),
    headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
    titleLarge = base.titleLarge.copy(fontWeight = FontWeight.SemiBold),
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    labelLarge = base.labelLarge.copy(fontWeight = FontWeight.SemiBold),
)

/** Monospace style for experiment codes so characters line up and read unambiguously. */
val CodeTextStyle = TextStyle(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold, letterSpacing = 0.5.sp)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun ChemPhotoJournalTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = AppTypography,
        shapes = AppShapes,
        content = content,
    )
}
