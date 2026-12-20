package com.examos.core.design

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object ExamOsColors {
    val IndigoPrimary = Color(0xFF1D4ED8)
    val IndigoContainer = Color(0xFFDBEAFE)
    val SlateSecondary = Color(0xFF475569)
    val SlateContainer = Color(0xFFE2E8F0)
    val TealTertiary = Color(0xFF0F766E)
    val TealContainer = Color(0xFFCCFBF1)

    val VerifiedGreen = Color(0xFF15803D)
    val VerifiedGreenBg = Color(0xFFDCFCE7)
    val ReviewAmber = Color(0xFFB45309)
    val ReviewAmberBg = Color(0xFFFEF3C7)
    val ErrorRed = Color(0xFFB91C1C)
    val ErrorRedBg = Color(0xFFFEE2E2)
    val CandidateGrey = Color(0xFF4B5563)
    val CandidateGreyBg = Color(0xFFE5E7EB)

    // CBT Palette states
    val PaletteNotVisited = Color(0xFFE5E7EB)
    val PaletteNotVisitedText = Color(0xFF374151)
    val PaletteVisitedUnanswered = Color(0xFFEF4444)
    val PaletteAnswered = Color(0xFF16A34A)
    val PaletteMarked = Color(0xFF7C3AED)
    val PaletteAnsweredMarked = Color(0xFF2563EB)
}

private val LightColors = lightColorScheme(
    primary = ExamOsColors.IndigoPrimary,
    onPrimary = Color.White,
    primaryContainer = ExamOsColors.IndigoContainer,
    onPrimaryContainer = Color(0xFF1E3A8A),
    secondary = ExamOsColors.SlateSecondary,
    onSecondary = Color.White,
    secondaryContainer = ExamOsColors.SlateContainer,
    onSecondaryContainer = Color(0xFF0F172A),
    tertiary = ExamOsColors.TealTertiary,
    onTertiary = Color.White,
    tertiaryContainer = ExamOsColors.TealContainer,
    onTertiaryContainer = Color(0xFF134E4A),
    background = Color(0xFFF8FAFC),
    onBackground = Color(0xFF0F172A),
    surface = Color.White,
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFF1F5F9),
    onSurfaceVariant = Color(0xFF475569),
    outline = Color(0xFFCBD5E1)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF93C5FD),
    onPrimary = Color(0xFF1E3A8A),
    primaryContainer = Color(0xFF1D4ED8),
    onPrimaryContainer = Color(0xFFDBEAFE),
    secondary = Color(0xFFCBD5E1),
    onSecondary = Color(0xFF1E293B),
    secondaryContainer = Color(0xFF334155),
    onSecondaryContainer = Color(0xFFF1F5F9),
    tertiary = Color(0xFF5EEAD4),
    onTertiary = Color(0xFF134E4A),
    background = Color(0xFF0F172A),
    onBackground = Color(0xFFF8FAFC),
    surface = Color(0xFF1E293B),
    onSurface = Color(0xFFF8FAFC),
    surfaceVariant = Color(0xFF334155),
    onSurfaceVariant = Color(0xFFCBD5E1),
    outline = Color(0xFF475569)
)

private val ExamOsTypography = Typography(
    headlineMedium = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.Bold, lineHeight = 32.sp),
    headlineSmall = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold, lineHeight = 28.sp),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, lineHeight = 24.sp),
    bodyLarge = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Normal, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Normal, lineHeight = 20.sp),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, lineHeight = 16.sp)
)

@Composable
fun ExamOsTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = ExamOsTypography,
        content = content
    )
}
