package com.agyapp.client

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.itos.coui.icons.CouiIcons

/** 模型品牌归类：按模型 id / 家族名判断用哪个品牌图标。 */
internal enum class ModelBrand { Gemini, Claude, Gpt, Orchestrator, Auto, Other }

internal fun modelBrand(id: String): ModelBrand {
    val low = id.lowercase().trim()
    if (low.isEmpty()) return ModelBrand.Auto
    return when {
        "orchestrator" in low -> ModelBrand.Orchestrator
        "gemini" in low || "neon" in low || "carbon" in low || "hydrogen" in low -> ModelBrand.Gemini
        "claude" in low || "opus" in low || "sonnet" in low || "haiku" in low -> ModelBrand.Claude
        "gpt" in low || "o3" in low || "o4" in low || "codex" in low -> ModelBrand.Gpt
        else -> ModelBrand.Other
    }
}

/**
 * 模型品牌图标：Gemini 四角星（蓝紫渐变）、Claude 橙色星芒、GPT 六瓣结、Orchestrator 流程节点。
 * 全部用 Canvas 画（COUI 图标库里没有品牌图标），尺寸跟随 [size]。
 */
@Composable
internal fun ModelBrandIcon(
    modelId: String,
    modifier: Modifier = Modifier,
    size: Dp = 20.dp,
) {
    val brand = modelBrand(modelId)
    val box = modifier.size(size)
    when (brand) {
        ModelBrand.Gemini -> GeminiStar(box)
        ModelBrand.Claude -> ClaudeBurst(box)
        ModelBrand.Gpt -> GptKnot(box)
        ModelBrand.Orchestrator -> OrchestratorMark(box)
        ModelBrand.Auto -> Icon(
            imageVector = CouiIcons.Filled.WandSpark,
            contentDescription = null,
            tint = Color(0xFF7C6CFF),
            modifier = box,
        )
        ModelBrand.Other -> OtherMark(box)
    }
}

@Composable
private fun GeminiStar(modifier: Modifier) {
    Canvas(modifier) {
        val w = this.size.width
        val h = this.size.height
        val path = Path().apply {
            moveTo(w * 0.5f, 0f)
            cubicTo(w * 0.56f, h * 0.36f, w * 0.64f, h * 0.44f, w, h * 0.5f)
            cubicTo(w * 0.64f, h * 0.56f, w * 0.56f, h * 0.64f, w * 0.5f, h)
            cubicTo(w * 0.44f, h * 0.64f, w * 0.36f, h * 0.56f, 0f, h * 0.5f)
            cubicTo(w * 0.36f, h * 0.44f, w * 0.44f, h * 0.36f, w * 0.5f, 0f)
            close()
        }
        drawPath(
            path = path,
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFF4285F4), Color(0xFF9B72CB), Color(0xFFD96570)),
                start = Offset(0f, 0f),
                end = Offset(w, h),
            ),
        )
    }
}

@Composable
private fun ClaudeBurst(modifier: Modifier) {
    Canvas(modifier) {
        val c = center
        val r = this.size.minDimension / 2f
        val color = Color(0xFFD97757)
        val rays = 10
        for (i in 0 until rays) {
            val angle = Math.toRadians((-90.0 + i * (360.0 / rays)))
            val len = if (i % 2 == 0) r * 0.96f else r * 0.66f
            val start = Offset(
                c.x + (kotlin.math.cos(angle) * r * 0.16f).toFloat(),
                c.y + (kotlin.math.sin(angle) * r * 0.16f).toFloat(),
            )
            val end = Offset(
                c.x + (kotlin.math.cos(angle) * len).toFloat(),
                c.y + (kotlin.math.sin(angle) * len).toFloat(),
            )
            drawLine(color, start, end, strokeWidth = r * 0.26f, cap = StrokeCap.Round)
        }
    }
}

@Composable
private fun GptKnot(modifier: Modifier) {
    Canvas(modifier) {
        val c = center
        val d = this.size.minDimension
        val color = Color(0xFF10A37F)
        val rx = d * 0.36f
        val ry = d * 0.17f
        for (i in 0 until 6) {
            rotate(degrees = i * 60f, pivot = c) {
                drawOval(
                    color = color,
                    topLeft = Offset(c.x - rx, c.y - ry),
                    size = Size(rx * 2, ry * 2),
                    style = Stroke(width = d * 0.10f),
                )
            }
        }
    }
}

@Composable
private fun OrchestratorMark(modifier: Modifier) {
    Canvas(modifier) {
        val w = this.size.width
        val h = this.size.height
        val color = Color(0xFF7C6CFF)
        val node = w * 0.18f
        val top = Offset(w * 0.5f, h * 0.2f)
        val left = Offset(w * 0.22f, h * 0.78f)
        val right = Offset(w * 0.78f, h * 0.78f)
        val stroke = Stroke(width = w * 0.085f, cap = StrokeCap.Round)
        drawLine(color, top, left, strokeWidth = w * 0.085f, cap = StrokeCap.Round)
        drawLine(color, top, right, strokeWidth = w * 0.085f, cap = StrokeCap.Round)
        drawCircle(color, radius = node, center = top)
        drawCircle(color, radius = node * 0.85f, center = left)
        drawCircle(color, radius = node * 0.85f, center = right)
    }
}

@Composable
private fun OtherMark(modifier: Modifier) {
    Canvas(modifier) {
        val c = center
        val r = this.size.minDimension * 0.36f
        val color = Color(0xFF8A8A8E)
        drawCircle(color, radius = r, center = c, style = Stroke(width = r * 0.35f))
        drawCircle(color, radius = r * 0.3f, center = c)
    }
}
