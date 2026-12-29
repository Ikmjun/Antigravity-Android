package com.agyapp.client

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import com.itos.coui.icon.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import com.itos.coui.icons.CouiIcons
import com.itos.coui.shape.CouiShape
import com.itos.coui.theme.CouiTheme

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

/** 根据模型 id 匹配内置提供商矢量图标资源（用于 OpenRouter / 硅基流动等聚合商下的国产与第三方模型）。 */
internal fun modelProviderIconRes(id: String): Int {
    val low = id.lowercase().trim()
    return when {
        "deepseek" in low -> R.drawable.ic_provider_deepseek
        "qwen" in low || "qwq" in low -> R.drawable.ic_provider_dashscope
        "kimi" in low || "moonshot" in low -> R.drawable.ic_provider_kimi
        "mimo" in low -> R.drawable.ic_provider_mimo
        "minimax" in low || "abab" in low -> R.drawable.ic_provider_minimax
        "step-" in low || "stepfun" in low || low == "step" -> R.drawable.ic_provider_stepfun
        "grok" in low || "xai" in low -> R.drawable.ic_provider_xai
        "doubao" in low -> R.drawable.ic_provider_volcengine
        "glm" in low || "chatglm" in low -> R.drawable.ic_provider_zhipu
        "hunyuan" in low -> R.drawable.ic_provider_tencent
        "ernie" in low -> R.drawable.ic_provider_qianfan
        else -> 0
    }
}

/** 提供商迷你图标（用于顶栏胶囊和模型选择器列表，自动适配深浅色）。 */
@Composable
internal fun ProviderMiniIcon(
    provider: ProviderDef,
    modifier: Modifier = Modifier,
    size: Dp = 14.dp,
) {
    val dark = CouiTheme.colorScheme.background.luminance() < 0.5f
    val brand = Color(provider.badgeColor.toInt())
    val tint = if (brand.luminance() < 0.3f) (if (dark) Color.White else brand) else brand
    if (provider.iconRes != 0) {
        Image(
            painter = painterResource(provider.iconRes),
            contentDescription = provider.name,
            modifier = modifier.size(size),
            colorFilter = ColorFilter.tint(tint),
        )
    } else {
        Box(
            modifier = modifier
                .size(size)
                .clip(CouiShape((size.value * 0.3f).dp, 3f))
                .background(tint),
            contentAlignment = Alignment.Center,
        ) {
            BasicText(
                text = provider.badge.ifBlank { provider.name.take(1) }.take(1),
                style = TextStyle(
                    color = Color.White,
                    fontSize = (size.value * 0.6f).sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                modifier = Modifier.wrapContentSize(Alignment.Center),
            )
        }
    }
}

/* ─────── 官方品牌标志路径（来自 simple-icons / Wikimedia Commons，保留原版轮廓） ─────── */

/** Google Gemini 官方四角星（simple-icons: googlegemini，24×24）。 */
private const val GEMINI_PATH =
    "M11.04 19.32Q12 21.51 12 24q0-2.49.93-4.68.96-2.19 2.58-3.81t3.81-2.55Q21.51 12 24 12q-2.49 0-4.68-.93a12.3 12.3 0 0 1-3.81-2.58 12.3 12.3 0 0 1-2.58-3.81Q12 2.49 12 0q0 2.49-.96 4.68-.93 2.19-2.55 3.81a12.3 12.3 0 0 1-3.81 2.58Q2.49 12 0 12q2.49 0 4.68.96 2.19.93 3.81 2.55t2.55 3.81"

/** Claude（Anthropic）官方星芒标志（simple-icons: claude，24×24）。 */
private const val CLAUDE_PATH =
    "m4.7144 15.9555 4.7174-2.6471.079-.2307-.079-.1275h-.2307l-.7893-.0486-2.6956-.0729-2.3375-.0971-2.2646-.1214-.5707-.1215-.5343-.7042.0546-.3522.4797-.3218.686.0608 1.5179.1032 2.2767.1578 1.6514.0972 2.4468.255h.3886l.0546-.1579-.1336-.0971-.1032-.0972L6.973 9.8356l-2.55-1.6879-1.3356-.9714-.7225-.4918-.3643-.4614-.1578-1.0078.6557-.7225.8803.0607.2246.0607.8925.686 1.9064 1.4754 2.4893 1.8336.3643.3035.1457-.1032.0182-.0728-.164-.2733-1.3539-2.4467-1.445-2.4893-.6435-1.032-.17-.6194c-.0607-.255-.1032-.4674-.1032-.7285L6.287.1335 6.6997 0l.9957.1336.419.3642.6192 1.4147 1.0018 2.2282 1.5543 3.0296.4553.8985.2429.8318.091.255h.1579v-.1457l.1275-1.706.2368-2.0947.2307-2.6957.0789-.7589.3764-.9107.7468-.4918.5828.2793.4797.686-.0668.4433-.2853 1.8517-.5586 2.9021-.3643 1.9429h.2125l.2429-.2429.9835-1.3053 1.6514-2.0643.7286-.8196.85-.9046.5464-.4311h1.0321l.759 1.1293-.34 1.1657-1.0625 1.3478-.8804 1.1414-1.2628 1.7-.7893 1.36.0729.1093.1882-.0183 2.8535-.607 1.5421-.2794 1.8396-.3157.8318.3886.091.3946-.3278.8075-1.967.4857-2.3072.4614-3.4364.8136-.0425.0304.0486.0607 1.5482.1457.6618.0364h1.621l3.0175.2247.7892.522.4736.6376-.079.4857-1.2142.6193-1.6393-.3886-3.825-.9107-1.3113-.3279h-.1822v.1093l1.0929 1.0686 2.0035 1.8092 2.5075 2.3314.1275.5768-.3218.4554-.34-.0486-2.2039-1.6575-.85-.7468-1.9246-1.621h-.1275v.17l.4432.6496 2.3436 3.5214.1214 1.0807-.17.3521-.6071.2125-.6679-.1214-1.3721-1.9246L14.38 17.959l-1.1414-1.9428-.1397.079-.674 7.2552-.3156.3703-.7286.2793-.6071-.4614-.3218-.7468.3218-1.4753.3886-1.9246.3157-1.53.2853-1.9004.17-.6314-.0121-.0425-.1397.0182-1.4328 1.9672-2.1796 2.9446-1.7243 1.8456-.4128.164-.7164-.3704.0667-.6618.4008-.5889 2.386-3.0357 1.4389-1.882.929-1.0868-.0062-.1579h-.0546l-6.3385 4.1164-1.1293.1457-.4857-.4554.0608-.7467.2307-.2429 1.9064-1.3114Z"

/** OpenAI 花结标志的一段（Wikimedia Commons: ChatGPT_logo.svg，2406×2406 坐标系），绕中心旋转 6 次即得完整标志。 */
private const val OPENAI_SEGMENT =
    "M1107.3 299.1c-197.999 0-373.9 127.3-435.2 315.3L650 743.5v427.9c0 21.4 11 40.4 29.4 51.4l344.5 198.515V833.3h.1v-27.9L1372.7 604c33.715-19.52 70.44-32.857 108.47-39.828L1447.6 450.3C1361 353.5 1237.1 298.5 1107.3 299.1zm0 117.5-.6.6c79.699 0 156.3 27.5 217.6 78.4-2.5 1.2-7.4 4.3-11 6.1L952.8 709.3c-18.4 10.4-29.4 30-29.4 51.4V1248l-155.1-89.4V755.8c-.1-187.099 151.601-338.9 339-339.2z"

private const val GEMINI_BLUE = 0xFF4285F4
private const val GEMINI_PURPLE = 0xFF9B72CB
private const val GEMINI_PINK = 0xFFD96570
private const val CLAUDE_ORANGE = 0xFFD97757
private const val OPENAI_GREEN = 0xFF10A37F

/**
 * 模型品牌图标：使用官方标志轮廓。
 * - Gemini：官方四角星 + 蓝紫粉渐变
 * - Claude：官方星芒 + 品牌橙
 * - GPT：OpenAI 官方花结（6 段旋转）
 * - Orchestrator：流程节点（非品牌，自绘）
 * - 自动：COUI WandSpark
 */
@Composable
internal fun ModelBrandIcon(
    modelId: String,
    modifier: Modifier = Modifier,
    size: Dp = 20.dp,
    fallbackProvider: ProviderDef? = null,
) {
    val brand = modelBrand(modelId)
    val box = modifier.size(size)
    when (brand) {
        ModelBrand.Gemini -> GeminiLogo(box)
        ModelBrand.Claude -> ClaudeLogo(box)
        ModelBrand.Gpt -> OpenAiLogo(box)
        ModelBrand.Orchestrator -> OrchestratorMark(box)
        ModelBrand.Auto -> Icon(
            imageVector = CouiIcons.Filled.WandSpark,
            contentDescription = null,
            tint = Color(0xFF7C6CFF),
            modifier = box,
        )
        ModelBrand.Other -> {
            val iconRes = modelProviderIconRes(modelId)
            when {
                iconRes != 0 -> {
                    val dark = CouiTheme.colorScheme.background.luminance() < 0.5f
                    val tint = when (iconRes) {
                        R.drawable.ic_provider_deepseek -> Color(0xFF4D6BFE)
                        R.drawable.ic_provider_dashscope -> Color(0xFF615CED)
                        R.drawable.ic_provider_minimax -> Color(0xFFE5484D)
                        R.drawable.ic_provider_volcengine -> Color(0xFF3370FF)
                        R.drawable.ic_provider_tencent -> Color(0xFF2B5FF0)
                        R.drawable.ic_provider_qianfan -> Color(0xFF2468F2)
                        else -> if (dark) Color.White else Color(0xFF1F1F1F)
                    }
                    Image(
                        painter = painterResource(iconRes),
                        contentDescription = null,
                        modifier = box,
                        colorFilter = ColorFilter.tint(tint),
                    )
                }
                fallbackProvider != null -> ProviderMiniIcon(fallbackProvider, modifier = modifier, size = size)
                else -> OtherMark(box)
            }
        }
    }
}

@Composable
private fun GeminiLogo(modifier: Modifier) {
    val path = remember { PathParser().parsePathString(GEMINI_PATH).toPath() }
    Canvas(modifier) {
        val w = this.size.width
        val h = this.size.height
        // 官方 24×24 视图放到任意边长
        scale(w / 24f, h / 24f, pivot = Offset.Zero) {
            drawPath(
                path = path,
                brush = Brush.linearGradient(
                    colors = listOf(Color(GEMINI_BLUE), Color(GEMINI_PURPLE), Color(GEMINI_PINK)),
                    start = Offset(0f, 0f),
                    end = Offset(24f, 24f),
                ),
            )
        }
    }
}

@Composable
private fun ClaudeLogo(modifier: Modifier) {
    val path = remember { PathParser().parsePathString(CLAUDE_PATH).toPath() }
    Canvas(modifier) {
        scale(this.size.width / 24f, this.size.height / 24f, pivot = Offset.Zero) {
            drawPath(path, color = Color(CLAUDE_ORANGE))
        }
    }
}

@Composable
private fun OpenAiLogo(modifier: Modifier) {
    val segment = remember { PathParser().parsePathString(OPENAI_SEGMENT).toPath() }
    Canvas(modifier) {
        val s = this.size.width / 2406f
        withTransform({
            scale(s, s, pivot = Offset.Zero)
        }) {
            val pivot = Offset(1203f, 1203f)
            for (i in 0 until 6) {
                rotate(i * 60f, pivot = pivot) {
                    drawPath(segment, color = Color(OPENAI_GREEN))
                }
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
