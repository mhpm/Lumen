package com.lumen.downloader.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object Lumen {
    val Bg = Color(0xFF0B0B12)
    val Surface = Color(0xFF14141F)
    val SurfaceHigh = Color(0xFF1C1C2A)
    val Stroke = Color(0xFF26263A)
    val Violet = Color(0xFF8B6CFF)
    val Pink = Color(0xFFFF5C8A)
    val Mint = Color(0xFF3DDC97)
    val Amber = Color(0xFFFFB547)
    val Danger = Color(0xFFFF5470)
    val TextHigh = Color(0xFFF4F3FA)
    val TextMid = Color(0xFFA9A8BE)
    val TextLow = Color(0xFF6E6D85)

    val Accent = Brush.linearGradient(listOf(Violet, Pink))
    val AccentSoft = Brush.linearGradient(listOf(Violet.copy(alpha = 0.22f), Pink.copy(alpha = 0.16f)))
    val Glow = Brush.radialGradient(listOf(Violet.copy(alpha = 0.35f), Color.Transparent))
}

private val colors = darkColorScheme(
    primary = Lumen.Violet,
    onPrimary = Color.White,
    secondary = Lumen.Pink,
    onSecondary = Color.White,
    background = Lumen.Bg,
    onBackground = Lumen.TextHigh,
    surface = Lumen.Surface,
    onSurface = Lumen.TextHigh,
    surfaceVariant = Lumen.SurfaceHigh,
    onSurfaceVariant = Lumen.TextMid,
    surfaceContainer = Lumen.Surface,
    surfaceContainerHigh = Lumen.SurfaceHigh,
    surfaceContainerLow = Lumen.Surface,
    outline = Lumen.Stroke,
    outlineVariant = Lumen.Stroke,
    error = Lumen.Danger,
)

private val type = Typography(
    headlineLarge = TextStyle(fontSize = 30.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
    headlineSmall = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
    titleSmall = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium),
)

private val shapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(26.dp),
)

@Composable
fun LumenTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colors, typography = type, shapes = shapes, content = content)
}
