package com.agyapp.client

import android.graphics.BlendMode
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.blur.BlurRadiusSpec
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import com.itos.coui.backdrop.CouiBackdrop
import com.itos.coui.backdrop.CouiBackdropEffectScope
import com.itos.coui.backdrop.drawCouiBackdrop
import kotlin.math.abs
import kotlin.math.ceil

/**
 * 底栏渐进模糊（与 COUI 顶栏 `TopAppBarSurface` 的渐进模糊同一套原理，方向相反：
 * 最强在底部、向上渐清）。
 *
 * COUI 只公开了顶部锚定的 `drawCouiGradientBackdrop`，底部栏需要反向渐变，这里用 COUI 公开的
 * `Modifier.drawCouiBackdrop` + 自绘 RuntimeShader 半径遮罩实现；采样与坐标换算仍走 COUI 的
 * `CouiBackdrop.draw`，不翻转图层、不做镜像变换。
 */
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
internal fun Modifier.bottomProgressiveBackdrop(
    backdrop: CouiBackdrop,
    fadeHeightPx: Float,
    referenceBlurRadiusPx: Float,
): Modifier {
    val density = LocalDensity.current
    val state = remember(density, fadeHeightPx, referenceBlurRadiusPx) {
        BottomProgressiveState(fadeHeightPx, referenceBlurRadiusPx)
    }
    return drawCouiBackdrop(
        backdrop = backdrop,
        shape = { RectangleShape },
        effects = { state.configure(this, density) },
    )
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class BottomProgressiveState(
    private val fadeHeightPx: Float,
    private val referenceBlurRadiusPx: Float,
) {
    private val kernelRadius = ceil((referenceBlurRadiusPx * SIGMA_SCALE + 0.5f) * 3f / BLUR_OFFSET_PX).toInt()
    private val paddingPx = kernelRadius * BLUR_OFFSET_PX + 1f

    private val radiusMask = RuntimeShader(
        """
        uniform float gradientTop;
        uniform float gradientHeight;
        half4 main(float2 coord) {
            float position = clamp((coord.y - gradientTop) / gradientHeight, 0.0, 1.0);
            float ratio = smoothstep(0.0, 1.0, position);
            return half4(0.0, 0.0, 0.0, ratio);
        }
        """.trimIndent(),
    )

    private val normalizeEffect = RenderEffect.createRuntimeShaderEffect(
        RuntimeShader(
            """
            uniform shader child;
            half4 main(float2 coord) {
                float4 c = child.eval(coord);
                if (c.a <= 0.0) return half4(0.0);
                return half4(float4(c.rgb / c.a, 1.0));
            }
            """.trimIndent(),
        ),
        "child",
    )
    private val identityEffect = RenderEffect.createOffsetEffect(0f, 0f)

    private var lastLayerSize: Size? = null
    private var lastDensity: Float? = null
    private var blur: android.graphics.RenderEffect? = null

    fun configure(scope: CouiBackdropEffectScope, density: Density) {
        val width = scope.size.width
        val height = scope.size.height
        if (width <= 0f || height <= 0f) return
        scope.padding = paddingPx
        val layerSize = Size(width + 2f * paddingPx, height + 2f * paddingPx)
        val geometryChanged = lastLayerSize?.let { abs(it.width - layerSize.width) > 0.5f || abs(it.height - layerSize.height) > 0.5f } != false ||
            lastDensity?.let { abs(it - density.density) > 0.001f } != false
        if (geometryChanged) {
            val gradientHeight = fadeHeightPx.coerceAtMost(height).coerceAtLeast(1f)
            radiusMask.setFloatUniform("gradientTop", paddingPx + height - gradientHeight)
            radiusMask.setFloatUniform("gradientHeight", gradientHeight)
            val radiusSpec = BlurRadiusSpec.shader(with(density) { referenceBlurRadiusPx.toDp() }) { radiusMask }
            val rawBlur = radiusSpec.createRenderEffect(layerSize, density).asAndroidRenderEffect()
            val normalized = RenderEffect.createChainEffect(normalizeEffect, rawBlur)
            blur = RenderEffect.createBlendModeEffect(normalized, identityEffect, BlendMode.DST_IN)
            lastLayerSize = layerSize
            lastDensity = density.density
        }
        scope.renderEffect = blur?.asComposeRenderEffect()
    }

    private companion object {
        const val BLUR_OFFSET_PX = 2f
        const val SIGMA_SCALE = 0.57735f
    }
}
