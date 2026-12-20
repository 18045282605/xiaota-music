package com.xiaota.ui.design

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.border
import androidx.compose.foundation.background

/**
 * 玻璃档位：驻车 / 行车 / 关。
 * 方案 §6.3：驻车 12 dp 模糊 + 1 px 白 12% 内高光；行车无模糊、纯明度分层；性能不达标直接关。
 */
enum class GlassLevel {
    Parking,
    Driving,
    Off,
}

@Immutable
data class GlassSpec(
    val fill: Color,
    val topHighlight: Color,
    val border: Color,
    val ambientGlow: Color,
    val blurRadius: Dp,
)

/**
 * v0 近似：API 31 没有 Android 13 的折射/背景采样 API，这里用
 * 「半透明实底 + 纵向高光 + 1 px 内描边 + 局部模糊光晕」叠出玻璃观感。
 * 真机性能不达标时应由调用方直接传 [GlassLevel.Off]，不做模糊半径动画。
 * [driving] 为 true（行车态）时无论档位如何都强制无模糊、无光晕（[MotionSpec.Driving.disableBlur]）。
 */
fun glassSpec(level: GlassLevel, driving: Boolean = false): GlassSpec {
    val base = when (level) {
        GlassLevel.Parking -> GlassSpec(
            fill = AuroraColors.Panel.copy(alpha = 0.58f),
            topHighlight = Color.White.copy(alpha = 0.10f),
            border = Color.White.copy(alpha = 0.10f),
            ambientGlow = AuroraColors.Accent.copy(alpha = 0.04f),
            blurRadius = 12.dp,
        )

        GlassLevel.Driving -> GlassSpec(
            fill = AuroraColors.Panel.copy(alpha = 0.92f),
            topHighlight = Color.White.copy(alpha = 0.05f),
            border = Color.White.copy(alpha = 0.08f),
            ambientGlow = Color.Transparent,
            blurRadius = 0.dp,
        )

        GlassLevel.Off -> GlassSpec(
            fill = AuroraColors.CardSolid,
            topHighlight = Color.Transparent,
            border = Color.White.copy(alpha = 0.06f),
            ambientGlow = Color.Transparent,
            blurRadius = 0.dp,
        )
    }
    return if (driving) base.copy(ambientGlow = Color.Transparent, blurRadius = 0.dp) else base
}

/**
 * 玻璃容器。只做材质，不承载交互（点击由内容自己声明，避免整块误触）。
 */
@Composable
fun GlassSurface(
    modifier: Modifier = Modifier,
    level: GlassLevel = GlassLevel.Parking,
    shape: Shape = AuroraRadius.cardShape,
    contentPadding: PaddingValues = PaddingValues(AuroraSpacing.lg),
    driving: Boolean = false,
    content: @Composable BoxScope.() -> Unit,
) {
    val spec = remember(level, driving) { glassSpec(level, driving) }

    Box(modifier = modifier.clip(shape)) {
        // 实底：保证深色场景下文字对比度不低于层级要求
        Box(Modifier.matchParentSize().background(spec.fill))

        // 驻车档的近似模糊：只模糊一层光晕，不模糊实时背景，开销可控
        if (spec.blurRadius > 0.dp) {
            Box(
                Modifier
                    .matchParentSize()
                    .blur(spec.blurRadius)
                    .background(
                        Brush.radialGradient(
                            colors = listOf(spec.ambientGlow, Color.Transparent),
                        )
                    )
            )
        }

        // 顶部 1 px 内高光（柱状渐变模拟，避免整块发灰）
        Box(
            Modifier
                .matchParentSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(spec.topHighlight, Color.Transparent),
                        startY = 0f,
                        endY = 240f,
                    )
                )
        )

        Box(Modifier.matchParentSize().border(1.dp, spec.border, shape))

        Box(Modifier.padding(contentPadding), content = content)
    }
}
