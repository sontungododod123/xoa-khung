package com.xoakhung.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xoakhung.app.R
import com.xoakhung.app.ThemeMode

private val Light = lightColorScheme(
    primary = Color(0xFFB9552F), onPrimary = Color.White,
    primaryContainer = Color(0xFFF4E2D8), onPrimaryContainer = Color(0xFF6B2E15),
    secondary = Color(0xFF66645C), onSecondary = Color.White,
    secondaryContainer = Color(0xFFF0EEE6), onSecondaryContainer = Color(0xFF1F1E1D),
    background = Color(0xFFFAF9F5), onBackground = Color(0xFF1F1E1D),
    surfaceContainerHighest = Color(0xFFE9E6DB),
    surface = Color(0xFFFFFFFF), onSurface = Color(0xFF1F1E1D),
    surfaceVariant = Color(0xFFF0EEE6), onSurfaceVariant = Color(0xFF66645C),
    outline = Color(0xFFC9C5B8), outlineVariant = Color(0xFFE5E2D8),
    error = Color(0xFFA8322A), onError = Color.White,
    inverseSurface = Color(0xFF30302E), inverseOnSurface = Color(0xFFF5F4EF), inversePrimary = Color(0xFFF0A588),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFDC805F), onPrimary = Color(0xFF2B1108),
    primaryContainer = Color(0xFF4A2D21), onPrimaryContainer = Color(0xFFF6D5C6),
    secondary = Color(0xFFB8B5AA), onSecondary = Color(0xFF262624),
    secondaryContainer = Color(0xFF3A3A37), onSecondaryContainer = Color(0xFFF5F4EF),
    background = Color(0xFF262624), onBackground = Color(0xFFF5F4EF),
    surfaceContainerHighest = Color(0xFF45443F),
    surface = Color(0xFF30302E), onSurface = Color(0xFFF5F4EF),
    surfaceVariant = Color(0xFF3A3A37), onSurfaceVariant = Color(0xFFB8B5AA),
    outline = Color(0xFF66645C), outlineVariant = Color(0xFF45443F),
    error = Color(0xFFF0958C), onError = Color(0xFF3B0E0A),
    inverseSurface = Color(0xFFF0EEE6), inverseOnSurface = Color(0xFF262624), inversePrimary = Color(0xFFA6431F),
)

@OptIn(ExperimentalTextApi::class)
private val Serif = FontFamily(
    Font(
        R.font.newsreader, FontWeight.Medium,
        variationSettings = FontVariation.Settings(FontVariation.weight(460), FontVariation.Setting("opsz", 48f)),
    ),
)

private val Sans = FontFamily(
    Font(R.font.bvp_regular, FontWeight.Normal),
    Font(R.font.bvp_medium, FontWeight.Medium),
    Font(R.font.bvp_semibold, FontWeight.SemiBold),
)

private fun serif(size: Int, line: Int) =
    TextStyle(fontFamily = Serif, fontWeight = FontWeight.Medium, fontSize = size.sp, lineHeight = line.sp, letterSpacing = (-0.3).sp)

private fun sans(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) =
    TextStyle(fontFamily = Sans, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp)

private val Type = Typography(
    displaySmall = serif(36, 42).copy(lineBreak = LineBreak.Heading),
    headlineMedium = serif(29, 35).copy(lineBreak = LineBreak.Heading),
    titleLarge = serif(23, 29),
    titleMedium = sans(16, 23, FontWeight.SemiBold),
    titleSmall = sans(14, 20, FontWeight.SemiBold),
    bodyLarge = sans(16, 24),
    bodyMedium = sans(14, 21),
    bodySmall = sans(12, 18),
    labelLarge = sans(15, 20, FontWeight.Medium),
    labelMedium = sans(13, 18, FontWeight.Medium),
    labelSmall = sans(11, 15, FontWeight.Medium),
)

/** Điện thoại xoay ngang: quá thấp để xếp chồng, phải chia hai cột. */
@Composable
fun isShort() = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() } < 480.dp

@Composable
fun isDark(mode: ThemeMode) = when (mode) {
    ThemeMode.System -> isSystemInDarkTheme()
    ThemeMode.Light -> false
    ThemeMode.Dark -> true
}

@Composable
fun AppTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isDark(mode)) Dark else Light, typography = Type, content = content)
}
