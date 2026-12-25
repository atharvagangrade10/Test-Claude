package com.shloka.reminder

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.sp

val Night = Color(0xFF0B2230)
val Marigold = Color(0xFFF2B632)

private val Light = lightColorScheme(
    primary = Color(0xFF0E5468), onPrimary = Color.White,
    primaryContainer = Color(0xFFCDE7EF), onPrimaryContainer = Color(0xFF06303D),
    secondary = Color(0xFF7A5600), onSecondary = Color.White,
    secondaryContainer = Color(0xFFFCE3A8), onSecondaryContainer = Color(0xFF3D2B00),
    tertiaryContainer = Color(0xFFFCE3A8), onTertiaryContainer = Color(0xFF3D2B00),
    background = Color(0xFFF7FAFB), onBackground = Color(0xFF14232A),
    surface = Color(0xFFF7FAFB), onSurface = Color(0xFF14232A),
    surfaceVariant = Color(0xFFE1EAED), onSurfaceVariant = Color(0xFF465A62),
    surfaceContainer = Color(0xFFEBF1F3), surfaceContainerLow = Color.White,
    surfaceContainerHigh = Color(0xFFE4ECEF), surfaceContainerHighest = Color(0xFFDDE7EA),
    outline = Color(0xFF74878F), outlineVariant = Color(0xFFC6D3D8),
)

private val Dark = darkColorScheme(
    primary = Color(0xFF8CCFE2), onPrimary = Color(0xFF06303D),
    primaryContainer = Color(0xFF144A5B), onPrimaryContainer = Color(0xFFCDE7EF),
    secondary = Marigold, onSecondary = Color(0xFF3D2B00),
    secondaryContainer = Color(0xFF5A4100), onSecondaryContainer = Color(0xFFFCE3A8),
    tertiaryContainer = Color(0xFF5A4100), onTertiaryContainer = Color(0xFFFCE3A8),
    background = Night, onBackground = Color(0xFFE3ECEF),
    surface = Night, onSurface = Color(0xFFE3ECEF),
    surfaceVariant = Color(0xFF23404E), onSurfaceVariant = Color(0xFFAFC2CA),
    surfaceContainer = Color(0xFF122D3C), surfaceContainerLow = Color(0xFF102A38),
    surfaceContainerHigh = Color(0xFF193746), surfaceContainerHighest = Color(0xFF21414F),
    outline = Color(0xFF7F959E), outlineVariant = Color(0xFF2F4C5A),
)

@Composable
fun ShlokaTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = if (dark) Dark else Light, content = content)

// Devanagari stacks marks above and below the line, so it needs generous line height.
val SanskritStyle = TextStyle(fontFamily = FontFamily.Serif, fontSize = 22.sp, lineHeight = 36.sp)
val TransliterationStyle = TextStyle(
    fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic, fontSize = 17.sp, lineHeight = 27.sp,
)
val TranslationStyle = TextStyle(fontSize = 17.sp, lineHeight = 26.sp)
