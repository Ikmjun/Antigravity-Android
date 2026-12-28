package com.agyapp.client

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.itos.coui.button.Button
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.Dialog
import com.itos.coui.shape.CouiShape
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme
import kotlinx.coroutines.delay

/** 聊天页当前会话的子代理活动区：轮询 [SubagentTracker]，可单独停止、点开看结果摘要。 */
@Composable
internal fun SubagentActivityPanel(sessionId: String?) {
    var items by remember { mutableStateOf<List<SubagentActivity>>(emptyList()) }
    var detail by remember { mutableStateOf<SubagentActivity?>(null) }
    var expandedId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(sessionId) {
        // #180 切换会话时重置展开/弹窗状态，避免把上一个会话的子代理带过来
        expandedId = null
        detail = null
        if (sessionId.isNullOrBlank()) {
            items = emptyList()
            return@LaunchedEffect
        }
        // #177 无 LocalLifecycleOwner 可用，保留 while(true) 轮询；随 LaunchedEffect 离开组合自动取消
        while (true) {
            val next = SubagentTracker.snapshot().filter { it.parentSessionId == sessionId }
            if (next != items) items = next
            delay(if (next.any { it.status == "running" }) 400 else 1500)
        }
    }
    if (items.isNotEmpty()) {
        val cs = CouiTheme.colorScheme
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .padding(bottom = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items.forEach { act ->
                // #181 整行不再 clickable，避免拦截「停止」按钮点击；内容列自身点击打开详情
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(CouiShape(14.dp, 3f))
                        .background(cs.card)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val dot = when (act.status) {
                        "running" -> cs.accent
                        "done" -> cs.accent
                        "failed" -> CouiDestructive
                        else -> cs.onSurfaceVariant
                    }
                    Box(
                        Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(dot),
                    )
                    Column(Modifier.weight(1f).clickable { detail = act }) {
                        val tags = buildString {
                            if (act.readonly) append(" · 只读")
                            if (act.fork) append(" · 继承")
                        }
                        Text(
                            text = "${act.description} · ${act.id}$tags",
                            kind = CouiTextKind.ItemTitle,
                            color = cs.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val line = when (act.status) {
                            "running" -> "运行中 · 第 ${act.rounds} 轮"
                            "done" -> "完成 · ${act.resultChars} 字"
                            "failed" -> "失败：${act.error.ifBlank { act.resultPreview }}"
                            else -> "已停止"
                        }
                        Text(
                            text = line,
                            kind = CouiTextKind.ItemSummary,
                            color = if (act.status == "failed") CouiDestructive else cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (expandedId == act.id) {
                            val body = act.resultPreview.ifBlank {
                                if (act.error.isNotBlank()) act.error else "(暂无结果摘要)"
                            }
                            Text(
                                text = body,
                                kind = CouiTextKind.ItemSummary,
                                color = cs.onSurface,
                                // #179 展开区限制行数，避免长结果把面板撑满
                                maxLines = 12,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 6.dp),
                            )
                            Text(
                                text = "收起",
                                kind = CouiTextKind.ItemSummary,
                                color = cs.accent,
                                modifier = Modifier
                                    .padding(top = 2.dp)
                                    .clickable { expandedId = null },
                            )
                        } else if (act.status != "running") {
                            Text(
                                text = "展开结果",
                                kind = CouiTextKind.ItemSummary,
                                color = cs.accent,
                                modifier = Modifier
                                    .padding(top = 2.dp)
                                    .clickable { expandedId = if (expandedId == act.id) null else act.id },
                            )
                        }
                    }
                    if (act.status == "running") {
                        Button(
                            text = "停止",
                            style = CouiButtonStyle.Secondary,
                            onClick = { SubagentTracker.requestCancel(act.parentSessionId, act.id) },
                        )
                    }
                }
            }
        }
    }
    detail?.let { act ->
        val cs = CouiTheme.colorScheme
        Dialog(
            onDismissRequest = { detail = null },
            title = "子代理：${act.id}",
            confirmAction = CouiDialogAction("关闭", onClick = { detail = null }),
        ) {
            val body = buildString {
                appendLine("任务：${act.description}")
                appendLine("状态：${when (act.status) {
                    "running" -> "运行中（第 ${act.rounds} 轮）"
                    "done" -> "完成（${act.resultChars} 字）"
                    "failed" -> "失败"
                    else -> "已停止"
                }}")
                if (act.error.isNotBlank()) appendLine("错误：${act.error}")
                if (act.resultPreview.isNotBlank()) {
                    appendLine("结果摘要：")
                    append(act.resultPreview)
                }
            }.trim()
            Text(
                text = body,
                kind = CouiTextKind.ItemSummary,
                color = cs.onSurface,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
        }
    }
}
