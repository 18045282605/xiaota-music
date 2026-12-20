package com.xiaota.ui.design

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 颜色 token，取值来源 docs/AURORA-06_总体方案_v1.0.md §6.3。
 * M2.2 起默认 OLED 暗色：最底层（页面底 / 导航栏底）用真黑 #000000 省电，
 * 面板与浮层只靠极低明度抬亮做层级，不刷大面积主色；语义色只给数字/图标。
 */
object AuroraColors {
    // 明度层级：最底 → 浮层（OLED 默认：底真黑，面板逐级抬亮）
    val Deepest = Color(0xFF000000)
    val Page = Color(0xFF05080C)
    val Panel = Color(0xFF0E141C)
    val Overlay = Color(0xFF161F2B)
    val CardSolid = Color(0xFF0B0E13)
    val MainCard = Color(0xFF151820)
    val TranslucentCard = Color(0xE60C0F14)

    // 文字：白 100% / ≥72% / 辅助 60% / 单位刻度 40%
    val TextPrimary = Color(0xFFFFFFFF)
    val TextSecondary = Color(0xB8FFFFFF)
    val TextTertiary = Color(0x99FFFFFF)
    val TextDecoration = Color(0x66FFFFFF)

    // 分隔/内高光
    val Hairline = Color(0x1FFFFFFF)
    val HairlineStrong = Color(0x33FFFFFF)

    // 主色候选（默认低饱和青绿）；同屏只出现一处强调
    val Accent = Color(0xFF0FB9B1)
    val AccentPurple = Color(0xFF8B5CF6)
    val AccentBlue = Color(0xFF2F80ED)
    val AccentGold = Color(0xFFD9A21B)

    // 语义色
    val Success = Color(0xFF35C46A)
    val Warning = Color(0xFFFF7A1A)
    val Danger = Color(0xFFFF5A5F)
}

/** 圆角 token：卡片 24 / 面板 16 / 图片 12 / 输入 10 / 胶囊全圆。 */
object AuroraRadius {
    val card: Dp = 24.dp
    val panel: Dp = 16.dp
    val image: Dp = 12.dp
    val input: Dp = 10.dp

    val cardShape = RoundedCornerShape(card)
    val panelShape = RoundedCornerShape(panel)
    val imageShape = RoundedCornerShape(image)
    val inputShape = RoundedCornerShape(input)
}

/** 间距 token：4 / 8 / 12 / 16 / 24 / 32，8 vp 基准网格。 */
object AuroraSpacing {
    val xxs: Dp = 4.dp
    val xs: Dp = 8.dp
    val sm: Dp = 12.dp
    val md: Dp = 16.dp
    val lg: Dp = 24.dp
    val xl: Dp = 32.dp

    /** 栅格 gutter，方案 §6.2：16 vp = 32 px。 */
    val gutter: Dp = 16.dp
}

/**
 * 字号 token。方案 §6.2 给出的 44/34/26/22 px 是旧壳量测口径，
 * 在 2.6625 密度下直接除会偏小；这里按同一层级保留比例、按车机 70 cm 观看距离上调，
 * 全部用 sp（随系统字体缩放），不写死 px。
 * 参考换算：1 sp ≈ 2.66 px（density 2.6625）。
 */
object AuroraType {
    val display = TextStyle(
        fontSize = 32.sp,
        lineHeight = 40.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.2).sp,
    )
    val headline = TextStyle(
        fontSize = 24.sp,
        lineHeight = 30.sp,
        fontWeight = FontWeight.SemiBold,
    )
    val title = TextStyle(
        fontSize = 20.sp,
        lineHeight = 27.sp,
        fontWeight = FontWeight.Medium,
    )
    val body = TextStyle(
        fontSize = 16.sp,
        lineHeight = 24.sp,
        fontWeight = FontWeight.Normal,
    )
    val label = TextStyle(
        fontSize = 14.sp,
        lineHeight = 19.sp,
        fontWeight = FontWeight.Medium,
    )
    val caption = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.3.sp,
    )
}

/**
 * 车机尺寸换算。目标屏 2560×1440、density 2.6625（426 dpi）：
 * 状态栏 0–128 px、常规内容带 128–983 px、底部导航 1312–1440 px。
 * 布局只用这里换算出的 dp，不出现 px 常量。
 */
object CarMetrics {
    const val Density = 2.6625f
    const val ScreenWidthPx = 2560
    const val ScreenHeightPx = 1440
    const val StatusBarPx = 128
    const val ContentTopPx = 128
    const val ContentBottomPx = 983
    const val NavigationBarTopPx = 1312

    fun pxToDp(px: Int): Dp = (px / Density).dp

    /** ≈48.1 dp：系统状态栏，由 WindowInsets 实际避让。 */
    val statusBarHeight: Dp = pxToDp(StatusBarPx)

    /** ≈321.1 dp：2560×1440 下常规内容净高（方案 §6.2 安全横带）。 */
    val contentBandHeight: Dp = pxToDp(ContentBottomPx - ContentTopPx)

    /** ≈123.6 dp：内容带与底部导航之间的迷你播放条带。 */
    val miniPlayerBandHeight: Dp = pxToDp(NavigationBarTopPx - ContentBottomPx)

    /** ≈48.1 dp：系统底部导航栏，由 WindowInsets 实际避让。 */
    val navigationBarHeight: Dp = pxToDp(ScreenHeightPx - NavigationBarTopPx)

    /** 左右边距 32 vp = 64 px。 */
    val screenHorizontalPadding: Dp = 32.dp

    /** 左侧窄导航栏宽度。 */
    val navRailWidth: Dp = 88.dp

    /** 导航项热区（≥48 dp，远高于 115 px 推荐值）；5 项导航时仍可完整落在安全区内。 */
    val navRailItemSize: Dp = 56.dp

    /** 页面标题条高度。 */
    val topBarHeight: Dp = 56.dp

    /** 迷你播放条高度（封面 56 dp + 上下留白）。 */
    val miniPlayerHeight: Dp = 76.dp

    /** 播放页主控制热区（方案要求 ≥96 px ≈ 36 dp）。 */
    val primaryControlSize: Dp = 64.dp

    /** 普通可点控件最小热区。 */
    val touchTarget: Dp = 48.dp
}
