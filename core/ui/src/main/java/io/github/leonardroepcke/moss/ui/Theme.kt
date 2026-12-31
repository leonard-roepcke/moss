package io.github.leonardroepcke.moss.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.leonardroepcke.moss.ui.R

data class MossColors(
    val dark: Boolean,
    val background: Color,
    val surface: Color,
    val surfaceMuted: Color,
    val ink: Color,
    val muted: Color,
    val line: Color,
    val lineStrong: Color,
    val accent: Color,
    val onAccent: Color,
    val danger: Color,
    val success: Color,
    val warning: Color,
    val info: Color,
    val highlight: Color,
    val backdrop: Color,
) {
    val accentSoft: Color get() = lerp(surface, accent, if (dark) 0.22f else 0.16f)

    fun account(index: Int): Color = accountColors[index.mod(accountColors.size)].let { if (dark) lerp(it, Color.White, 0.35f) else it }
}

private val day = MossColors(
    dark = false,
    background = Color(0xFFF3EFE6),
    surface = Color(0xFFFFFDF8),
    surfaceMuted = Color(0xFFEBE6DA),
    ink = Color(0xFF2F3A1F),
    muted = Color(0xFF62664F),
    line = Color(0xFFDDD5C3),
    lineStrong = Color(0xFF928669),
    accent = Color(0xFF5A6B3A),
    onAccent = Color(0xFFFFFDF8),
    danger = Color(0xFFB4452F),
    success = Color(0xFF3F7D3A),
    warning = Color(0xFF9A6110),
    info = Color(0xFF33687A),
    highlight = Color(0x66E6B45A),
    backdrop = Color(0x731E2014),
)

private val night = MossColors(
    dark = true,
    background = Color(0xFF1A1B26),
    surface = Color(0xFF24283B),
    surfaceMuted = Color(0xFF1F2231),
    ink = Color(0xFFC0CAF5),
    muted = Color(0xFF8B93BD),
    line = Color(0xFF343A5A),
    lineStrong = Color(0xFF6C739C),
    accent = Color(0xFFA3B57E),
    onAccent = Color(0xFF1A1B26),
    danger = Color(0xFFF7768E),
    success = Color(0xFF9ECE6A),
    warning = Color(0xFFE0AF68),
    info = Color(0xFF7DCFFF),
    highlight = Color(0x52A3B57E),
    backdrop = Color(0x990A0B12),
)

private val accountColors = listOf(0xFF5A6B3A, 0xFF33687A, 0xFFB4452F, 0xFF9A6110, 0xFF7A5C8E, 0xFF3F7D3A, 0xFF4F6DB0, 0xFFA8527A)
    .map { Color(it) }

object Space {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 24.dp
    val xxl = 32.dp
}

object Radius {
    val xs = 6.dp
    val sm = 10.dp
    val md = 14.dp
    val lg = 20.dp
}

@OptIn(ExperimentalTextApi::class)
private fun outfit(weight: FontWeight) =
    Font(R.font.outfit, weight, variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)))

private val outfitFamily = FontFamily(
    outfit(FontWeight.Normal),
    outfit(FontWeight.Medium),
    outfit(FontWeight.SemiBold),
    outfit(FontWeight.Bold),
)

private fun text(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) = TextStyle(
    fontFamily = outfitFamily,
    fontSize = size.sp,
    lineHeight = line.sp,
    fontWeight = weight,
    fontFeatureSettings = "tnum",
)

private val mossType = Typography(
    displayLarge = text(52, 58, FontWeight.SemiBold),
    displayMedium = text(42, 48, FontWeight.SemiBold),
    displaySmall = text(34, 40, FontWeight.SemiBold),
    headlineLarge = text(30, 34, FontWeight.SemiBold),
    headlineMedium = text(26, 30, FontWeight.SemiBold),
    headlineSmall = text(22, 26, FontWeight.SemiBold),
    titleLarge = text(20, 25, FontWeight.SemiBold),
    titleMedium = text(16, 22, FontWeight.SemiBold),
    titleSmall = text(14, 20, FontWeight.SemiBold),
    bodyLarge = text(16, 24),
    bodyMedium = text(15, 22),
    bodySmall = text(13, 18),
    labelLarge = text(15, 20, FontWeight.Medium),
    labelMedium = text(13, 16, FontWeight.Medium),
    labelSmall = text(11, 14, FontWeight.Medium),
)

private val mossShapes = Shapes(
    extraSmall = RoundedCornerShape(Radius.xs),
    small = RoundedCornerShape(Radius.sm),
    medium = RoundedCornerShape(Radius.md),
    large = RoundedCornerShape(Radius.lg),
    extraLarge = RoundedCornerShape(Radius.lg),
)

private val LocalMoss = staticCompositionLocalOf { day }

object Moss {
    val colors: MossColors
        @Composable @ReadOnlyComposable
        get() = LocalMoss.current
    val type: Typography
        @Composable @ReadOnlyComposable
        get() = MaterialTheme.typography
}

private fun MossColors.toScheme(): ColorScheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
    primary = accent,
    onPrimary = onAccent,
    primaryContainer = accentSoft,
    onPrimaryContainer = ink,
    secondary = accent,
    onSecondary = onAccent,
    secondaryContainer = accentSoft,
    onSecondaryContainer = ink,
    tertiary = accent,
    onTertiary = onAccent,
    tertiaryContainer = accentSoft,
    onTertiaryContainer = ink,
    background = background,
    onBackground = ink,
    surface = surface,
    onSurface = ink,
    surfaceVariant = surfaceMuted,
    onSurfaceVariant = muted,
    surfaceTint = Color.Transparent,
    surfaceBright = surface,
    surfaceDim = surfaceMuted,
    surfaceContainerLowest = surface,
    surfaceContainerLow = surface,
    surfaceContainer = surface,
    surfaceContainerHigh = surface,
    surfaceContainerHighest = surfaceMuted,
    inverseSurface = ink,
    inverseOnSurface = background,
    inversePrimary = if (dark) Color(0xFF5A6B3A) else Color(0xFFA3B57E),
    error = danger,
    onError = onAccent,
    outline = lineStrong,
    outlineVariant = line,
    scrim = backdrop.copy(alpha = 1f),
)

@Composable
fun MossTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val colors = if (dark) night else day
    CompositionLocalProvider(LocalMoss provides colors) {
        MaterialTheme(colorScheme = colors.toScheme(), typography = mossType, shapes = mossShapes, content = content)
    }
}
