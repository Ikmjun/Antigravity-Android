package com.agyapp.client

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.ui.unit.IntOffset

/**
 * COUI 动效规范的本机镜像。
 *
 * 这些数值不是我随手调的，全部对应 COUI-Kit 里的实现，改这里之前先回去看那边：
 * - 页面前进：300ms + FastOutSlowInEasing（`navigation3/BackTransitions.kt` 的 ANIMATION_DURATION）
 * - 页面返回：300ms + easeOutCubic `1-(1-t)³`（同文件的 BACK_CLOSE_ANIMATION_DURATION 与 backCloseEasing）
 * - 浮层缩放显隐：alpha response 0.2、scale response 0.35 / bounce 0.35、隐藏缩放 0.8
 *   （`motion/CouiScaleVisibility.kt` 的 AlphaResponse / ScaleResponse / ScaleBounce / HiddenScale）
 * - 面板位移：response 0.4（`sheet/CouiSheetMotion.kt` 拖拽回落分支）
 *
 * COUI 用 DynamicAnimation 的 response/bounce 描述弹簧，Compose 用 stiffness/dampingRatio，换算是：
 *   stiffness = (2π / response)² ，dampingRatio = 1 - bounce
 * 所以 response 0.35 就是 stiffness 322.2728，这也是之前展开动画用的那个值。
 */
internal object CouiMotion {
    /** 前进转场时长，毫秒 */
    const val FORWARD_MS = 300

    /** 返回退出转场时长，毫秒 */
    const val BACK_MS = 300

    /** 前进用标准缓动 */
    val ForwardEasing: Easing = FastOutSlowInEasing

    /** 返回用 COUI 的 easeOutCubic：起步快、收尾稳，符合「退出要利落」 */
    val BackEasing: Easing = Easing { fraction ->
        val remaining = 1f - fraction.coerceIn(0f, 1f)
        1f - remaining * remaining * remaining
    }

    /** 缩放显隐的隐藏态缩放 */
    const val HIDDEN_SCALE = 0.8f

    /** alpha response 0.2 → stiffness (2π/0.2)² */
    private const val ALPHA_STIFFNESS = 986.96044f

    /** scale response 0.35 → stiffness (2π/0.35)² */
    private const val SCALE_STIFFNESS = 322.2728f

    /** 面板位移 response 0.4 → stiffness (2π/0.4)² */
    private const val SHEET_STIFFNESS = 246.74011f

    /** 淡入淡出：无回弹 */
    val AlphaSpring = spring<Float>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = ALPHA_STIFFNESS,
    )

    /** 缩放：按 COUI bounce 0.35 → damping 0.65 */
    val ScaleSpring = spring<Float>(
        dampingRatio = 0.65f,
        stiffness = SCALE_STIFFNESS,
    )

    /** 抽屉 / 底部面板位移：无回弹 */
    val SheetSpring = spring<Float>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = SHEET_STIFFNESS,
    )

    /** 卡片/折叠区高度变化：丝滑无回弹 */
    val ContentSizeSpring = spring<androidx.compose.ui.unit.IntSize>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = 380f,
    )

    /** 图标/箭头旋转弹簧 */
    val IconRotateSpring = spring<Float>(
        dampingRatio = 0.85f,
        stiffness = 460f,
    )

    /** COUI 标准视差导航转场（对应 COUI-Kit navigation3/BackTransitions.kt）。 */
    fun navTransform(forward: Boolean): ContentTransform {
        return if (forward) {
            val spec = tween<IntOffset>(FORWARD_MS, easing = ForwardEasing)
            val fade = tween<Float>(FORWARD_MS, easing = ForwardEasing)
            ContentTransform(
                targetContentEnter = slideInHorizontally(spec) { it },
                initialContentExit = slideOutHorizontally(spec) { -it / 4 } + fadeOut(fade, targetAlpha = 0.85f),
                targetContentZIndex = 1f,
            )
        } else {
            val spec = tween<IntOffset>(BACK_MS, easing = BackEasing)
            val fade = tween<Float>(BACK_MS, easing = BackEasing)
            ContentTransform(
                targetContentEnter = slideInHorizontally(spec) { -it / 4 } + fadeIn(fade, initialAlpha = 0.85f),
                initialContentExit = slideOutHorizontally(spec) { it },
                targetContentZIndex = -1f,
            )
        }
    }

    /** COUI 标准浮层/子页覆盖转场：全屏从右滑入（前进）/ 向右滑出（返回）。 */
    fun overlayNavTransform(entering: Boolean): ContentTransform {
        return if (entering) {
            val spec = tween<IntOffset>(FORWARD_MS, easing = ForwardEasing)
            ContentTransform(
                targetContentEnter = slideInHorizontally(spec) { it },
                initialContentExit = fadeOut(tween(1, easing = ForwardEasing)),
                targetContentZIndex = 1f,
            )
        } else {
            val spec = tween<IntOffset>(BACK_MS, easing = BackEasing)
            ContentTransform(
                targetContentEnter = fadeIn(tween(1, easing = BackEasing)),
                initialContentExit = slideOutHorizontally(spec) { it },
                targetContentZIndex = -1f,
            )
        }
    }

    /** COUI 标准缩放显隐切换（对应 motion/CouiScaleVisibility.kt）。 */
    fun scaleMorphTransform(hiddenScale: Float = HIDDEN_SCALE): ContentTransform =
        (fadeIn(AlphaSpring) + scaleIn(initialScale = hiddenScale, animationSpec = ScaleSpring)) togetherWith
            (fadeOut(AlphaSpring) + scaleOut(targetScale = hiddenScale, animationSpec = ScaleSpring))
}
