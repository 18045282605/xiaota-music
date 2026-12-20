package com.xiaota.ui.design

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.tween

/**
 * 动效 token，取自方案 §6.7。
 * 所有转场都必须可打断：从当前视觉状态续走，不排队等待。
 */
object MotionSpec {
    const val press: Int = 100
    const val pressScaleDown: Int = 60
    const val pressRelease: Int = 90
    const val iconToggle: Int = 150
    const val local: Int = 220
    const val screen: Int = 350
    const val dialogEnter: Int = 200
    const val dialogExit: Int = 240
    const val pageTransition: Int = 260
    const val coverDissolve: Int = 450
    const val breathing: Int = 950
    const val longPressThreshold: Int = 350

    /** 标准曲线 cubic-bezier(.40, 0, .20, 1)。 */
    val standard: Easing = CubicBezierEasing(0.40f, 0f, 0.20f, 1f)

    /** 减速入场 cubic-bezier(0, 0, .40, 1)。 */
    val decelerate: Easing = CubicBezierEasing(0f, 0f, 0.40f, 1f)

    /** 跟手弹簧，仅用于可打断交互（如队列拖动）。 */
    val gestureSpring: SpringSpec<Float> = SpringSpec(
        dampingRatio = 0.92f,
        stiffness = 520f,
    )

    /** 阻尼系数：t = 1 − exp(−k·dt)，k = 10，不按帧率写死 lerp。 */
    const val dampingK: Float = 10f

    fun <T> standardTween(durationMillis: Int = local): TweenSpec<T> =
        tween(durationMillis = durationMillis, easing = standard)

    fun <T> decelerateTween(durationMillis: Int = screen): TweenSpec<T> =
        tween(durationMillis = durationMillis, easing = decelerate)

    /**
     * 行车态重动效归零：滚动定位、面板切换等在行车时瞬时完成；
     * 驻车保持原节奏。横滑切换（HorizontalPager / 横滑手势）行车态直接不启用，不靠时长兜。
     */
    fun effectiveDuration(baseMillis: Int, driving: Boolean): Int =
        if (driving) 0 else baseMillis

    /** 行车态约束：动画幅度 ≤5°、角速度 ≤60°/s，关呼吸/模糊/3D。 */
    object Driving {
        const val maxAngleDeg: Float = 5f
        const val maxAngularVelocityDegPerSec: Float = 60f
        const val reduceMotion: Boolean = true
        const val disableBreathing: Boolean = true
        const val disableBlur: Boolean = true
        const val disableHorizontalSwipe: Boolean = true
    }
}
