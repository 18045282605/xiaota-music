package com.xiaota.ui.design

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val AuroraColorScheme = darkColorScheme(
    primary = AuroraColors.Accent,
    onPrimary = AuroraColors.Deepest,
    primaryContainer = AuroraColors.Accent.copy(alpha = 0.18f),
    onPrimaryContainer = AuroraColors.TextPrimary,
    secondary = AuroraColors.AccentBlue,
    onSecondary = AuroraColors.TextPrimary,
    tertiary = AuroraColors.AccentGold,
    background = AuroraColors.Page,
    onBackground = AuroraColors.TextPrimary,
    surface = AuroraColors.Panel,
    onSurface = AuroraColors.TextPrimary,
    surfaceVariant = AuroraColors.Overlay,
    onSurfaceVariant = AuroraColors.TextSecondary,
    surfaceContainer = AuroraColors.CardSolid,
    outline = AuroraColors.Hairline,
    outlineVariant = AuroraColors.Hairline,
    error = AuroraColors.Warning,
    onError = AuroraColors.Deepest,
    scrim = AuroraColors.Deepest,
)

private val AuroraShapes = Shapes(
    extraSmall = RoundedCornerShape(AuroraRadius.input),
    small = RoundedCornerShape(AuroraRadius.input),
    medium = RoundedCornerShape(AuroraRadius.panel),
    large = RoundedCornerShape(AuroraRadius.card),
    extraLarge = RoundedCornerShape(32.dp),
)

private val AuroraTypography = Typography(
    displayLarge = AuroraType.display,
    displayMedium = AuroraType.display,
    displaySmall = AuroraType.headline,
    headlineLarge = AuroraType.headline,
    headlineMedium = AuroraType.headline,
    headlineSmall = AuroraType.title,
    titleLarge = AuroraType.title,
    titleMedium = AuroraType.body,
    titleSmall = AuroraType.label,
    bodyLarge = AuroraType.body,
    bodyMedium = AuroraType.body,
    bodySmall = AuroraType.label,
    labelLarge = AuroraType.label,
    labelMedium = AuroraType.label,
    labelSmall = AuroraType.caption,
)

/**
 * AURORA-06 主题：深色单主题（车机不跟随系统亮色），
 * 颜色/圆角/字号全部走自建 token，不直接用 Material 默认色板。
 */
@Composable
fun AuroraTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = AuroraColorScheme,
        shapes = AuroraShapes,
        typography = AuroraTypography,
        content = content,
    )
}
