/* SPDX-License-Identifier: MIT
 * Copyright (c) 2026 MTR - Multi Trace Route contributors.
 */
package cy.ionescu.mtr.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val LightColors = lightColorScheme(
    primary = Color(0xFF007F73),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDDF4EC),
    onPrimaryContainer = Color(0xFF075347),
    secondary = Color(0xFF4E6971),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE3EFF2),
    onSecondaryContainer = Color(0xFF29494F),
    tertiary = Color(0xFF8C600E),
    tertiaryContainer = Color(0xFFFFEFCF),
    onTertiaryContainer = Color(0xFF624300),
    background = Color(0xFFF4F7F8),
    onBackground = Color(0xFF172B31),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF172B31),
    surfaceVariant = Color(0xFFEBF0F1),
    onSurfaceVariant = Color(0xFF596D73),
    outline = Color(0xFFB9C9CE),
    outlineVariant = Color(0xFFDBE4E6),
    error = Color(0xFFB63C36),
    onError = Color.White,
    errorContainer = Color(0xFFFFE9E6),
    onErrorContainer = Color(0xFF782922),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF6BD7C5),
    onPrimary = Color(0xFF003D35),
    primaryContainer = Color(0xFF183E38),
    onPrimaryContainer = Color(0xFFA5EEDD),
    secondary = Color(0xFFADC9D0),
    onSecondary = Color(0xFF173A42),
    secondaryContainer = Color(0xFF273E45),
    onSecondaryContainer = Color(0xFFD2E8ED),
    tertiary = Color(0xFFF1C374),
    tertiaryContainer = Color(0xFF49391B),
    onTertiaryContainer = Color(0xFFFFDEA3),
    background = Color(0xFF101A1D),
    onBackground = Color(0xFFE4ECEF),
    surface = Color(0xFF19272C),
    onSurface = Color(0xFFE4ECEF),
    surfaceVariant = Color(0xFF24363B),
    onSurfaceVariant = Color(0xFFA5B7BD),
    outline = Color(0xFF687D83),
    outlineVariant = Color(0xFF33474E),
    error = Color(0xFFFFABA1),
    onError = Color(0xFF651D18),
    errorContainer = Color(0xFF472B2A),
    onErrorContainer = Color(0xFFFFC9C2),
)

private val MtrTypography = Typography(
    headlineLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 32.sp, lineHeight = 38.sp, letterSpacing = (-0.8).sp),
    headlineSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 23.sp, lineHeight = 30.sp, letterSpacing = (-0.3).sp),
    titleLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 27.sp),
    titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 23.sp),
    bodyLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 14.sp, lineHeight = 21.sp),
    bodySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 12.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 17.sp),
)

@Composable
fun MtrTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors,
        typography = MtrTypography,
        shapes = Shapes(
            extraSmall = RoundedCornerShape(6.dp),
            small = RoundedCornerShape(10.dp),
            medium = RoundedCornerShape(16.dp),
            large = RoundedCornerShape(22.dp),
            extraLarge = RoundedCornerShape(28.dp),
        ),
        content = content,
    )
}
