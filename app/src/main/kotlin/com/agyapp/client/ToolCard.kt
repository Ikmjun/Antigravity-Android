package com.agyapp.client
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

import android.view.Surface
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itos.coui.shape.CouiShape
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme


internal fun toolBadge(name: String, accent: Color, muted: Color): Pair<String, Color> {
    val low = name.lowercase()
    return when {
        "exec" in low || "cmd" in low || "shell" in low || "bash" in low || "terminal" in low || "command" in low || "终端" in low ->
            "\$_" to accent
        "file" in low || "read" in low || "write" in low || "edit" in low || "grep" in low || "find" in low ->
            "文" to accent
        "phone" in low || "screen" in low || "tap" in low || "click" in low || "open" in low || "swipe" in low ->
            "屏" to accent
        "search" in low || "web" in low || "fetch" in low || "http" in low ->
            "搜" to accent
        else ->
            "工" to muted
    }
}

/** 时间轴式工具调用节点（Eta 风格）：左侧细竖线串联彩色状态点，点击展开详情与输出。 */
@Composable
internal fun ToolCard(call: ToolCall, onImageClick: (String) -> Unit, onCopy: (String) -> Unit, onToggle: () -> Unit) {
    val cs = CouiTheme.colorScheme
    val expanded = call.expanded
    val status = when {
        call.running -> "运行中"
        call.failed -> "失败"
        else -> "完成"
    }
    val dotAlpha = if (call.running) {
        rememberInfiniteTransition(label = "toolDot").animateFloat(
            initialValue = 0.3f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(650), RepeatMode.Reverse),
            label = "alpha",
        ).value
    } else 1f
    val errColor = MaterialTheme.colorScheme.error
    val dotColor = when {
        call.failed -> errColor
        call.running -> cs.accent
        else -> cs.onSurfaceVariant
    }

    Row(
        Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .clickable { onToggle() }
            .padding(vertical = 4.dp),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.width(18.dp).fillMaxHeight(),
        ) {
            Spacer(Modifier.height(5.dp))
            Box(
                Modifier
                    .size(8.dp)
                    .graphicsLayer { alpha = dotAlpha }
                    .clip(CircleShape)
                    .background(dotColor),
            )
            Spacer(Modifier.height(4.dp))
            Box(
                Modifier
                    .width(1.5.dp)
                    .weight(1f)
                    .background(cs.outlineVariant.copy(alpha = 0.5f)),
            )
        }
        Spacer(Modifier.width(8.dp))
        Column(
            Modifier
                .weight(1f)
                .then(
                    if (!call.running) Modifier.animateContentSize(spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow))
                    else Modifier,
                )
                .padding(bottom = 4.dp),
        ) {
            val (badgeLabel, badgeColor) = remember(call.name, cs.accent, cs.onSurfaceVariant) {
                toolBadge(call.name, cs.accent, cs.onSurfaceVariant)
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .clip(CouiShape(6.dp, 3f))
                        .background(badgeColor.copy(alpha = 0.16f))
                        .border(0.7.dp, badgeColor.copy(alpha = 0.42f), CouiShape(6.dp, 3f))
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                ) {
                    androidx.compose.material3.Text(
                        text = badgeLabel,
                        color = badgeColor,
                        fontSize = 10.sp,
                        lineHeight = 12.sp,
                    )
                }
                Spacer(Modifier.width(6.dp))
                Text(text = call.name, kind = CouiTextKind.ItemSummary, color = cs.onSurface)
                Spacer(Modifier.width(6.dp))
                Text(
                    text = status,
                    kind = CouiTextKind.GroupFooter,
                    color = if (call.failed || call.running) dotColor else cs.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = if (expanded) "⌄" else "›",
                    kind = CouiTextKind.GroupFooter,
                    color = cs.onSurfaceVariant,
                )
            }
            if (call.detail.isNotEmpty()) {
                Text(
                    text = call.detail,
                    kind = CouiTextKind.GroupFooter,
                    color = cs.onSurfaceVariant,
                    maxLines = if (expanded) 8 else 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (call.imagePath != null) {
                Thumb(call.imagePath) { onImageClick(call.imagePath) }
            }
            if (expanded && (call.detail.isNotEmpty() || call.output.isNotBlank())) {
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (call.detail.isNotEmpty()) {
                        Text(
                            text = "复制命令",
                            kind = CouiTextKind.GroupFooter,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.clickable { onCopy(call.detail) },
                        )
                    }
                    if (call.output.isNotBlank()) {
                        Text(
                            text = "复制输出",
                            kind = CouiTextKind.GroupFooter,
                            color = cs.accent,
                            modifier = Modifier.clickable { onCopy(call.output) },
                        )
                    }
                }
            }
            if (call.output.isNotBlank() && (expanded || call.failed)) {
                Spacer(Modifier.height(4.dp))
                val lines = call.output.trim().lines()
                val shown = if (expanded) lines.take(24) else lines.take(3)
                Text(
                    text = shown.joinToString("\n"),
                    kind = CouiTextKind.GroupFooter,
                    color = if (call.failed) errColor else cs.onSurfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(CouiShape(10.dp, 3f))
                        .background(cs.card.copy(alpha = 0.75f))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }
    }
}


