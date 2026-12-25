package com.agyapp.client

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.itos.coui.button.Button
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.Dialog
import com.itos.coui.layout.Divider
import com.itos.coui.layout.Group
import com.itos.coui.layout.Item
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 设置 → 子代理：全部会话的子代理活动记录（最近 100 条），可查看结果摘要、停止运行中的任务、清空已完成记录。 */
@Composable
internal fun SubagentSettingsPanel(pad: PaddingValues) {
    val ctx = LocalContext.current
    val cs = CouiTheme.colorScheme
    var list by remember { mutableStateOf<List<SubagentActivity>>(emptyList()) }
    var detail by remember { mutableStateOf<SubagentActivity?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    val fmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }

    LaunchedEffect(Unit) {
        SubagentTracker.attach(ctx)
        while (true) {
            list = SubagentTracker.snapshot().sortedByDescending { it.startedAt }
            delay(800)
        }
    }

    SettingsLazyList(pad) {
        item {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(
                    text = "模型在对话中调用 subagent 工具时会在这里留下记录（最近 100 条）。",
                    kind = CouiTextKind.GroupFooter,
                    color = cs.onSurfaceVariant,
                )
            }
        }
        if (list.isEmpty()) {
            item {
                Group(title = "还没有子代理记录") {
                    SettingItem(
                        title = "在对话里让模型用 subagent 工具派发子任务后，这里会显示结果",
                        value = "",
                        valueColor = cs.onSurfaceVariant,
                    )
                }
            }
        } else {
            item {
                Group(title = "子代理记录（${list.size}）") {
                    list.forEachIndexed { idx, a ->
                        if (idx > 0) Divider()
                        val statusText = when (a.status) {
                            "running" -> "运行中 · 第 ${a.rounds} 轮"
                            "done" -> "完成 · ${a.resultChars} 字"
                            "failed" -> "失败"
                            "cancelled" -> "已取消"
                            else -> a.status
                        }
                        val statusColor = when (a.status) {
                            "running" -> cs.accent
                            "failed" -> CouiDestructive
                            else -> cs.onSurfaceVariant
                        }
                        val titleText = (a.description.ifBlank { a.id }) + "  ·  ${a.id}"
                        val tags = buildString {
                            if (a.readonly) append("只读 ")
                            if (a.fork) append("继承 ")
                        }
                        val summaryText = listOf(
                            a.parentSessionId.take(8),
                            fmt.format(Date(a.startedAt)),
                        ).joinToString(" · ") + (if (tags.isNotBlank()) " · $tags" else "")
                        Item(
                            title = {
                                Text(
                                    text = titleText,
                                    kind = CouiTextKind.ItemTitle,
                                    color = cs.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            summary = {
                                Text(
                                    text = summaryText,
                                    kind = CouiTextKind.ItemSummary,
                                    color = cs.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            trailing = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = statusText,
                                        kind = CouiTextKind.ItemValue,
                                        color = statusColor,
                                        maxLines = 1,
                                    )
                                    if (a.status == "running") {
                                        Button(
                                            text = "停止",
                                            style = CouiButtonStyle.Secondary,
                                            onClick = { SubagentTracker.requestCancel(a.parentSessionId, a.id) },
                                        )
                                    }
                                }
                            },
                            onClick = { detail = a },
                        )
                    }
                }
            }
        }
        item {
            val finishedCount = list.count { it.status != "running" }
            Group {
                SettingItem(
                    title = "清空已完成记录",
                    value = if (finishedCount == 0) "无可清空" else "$finishedCount 条",
                    valueColor = if (finishedCount == 0) cs.onSurfaceVariant else CouiDestructive,
                    onClick = { if (finishedCount > 0) confirmClear = true },
                )
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }

    detail?.let { act ->
        Dialog(
            onDismissRequest = { detail = null },
            title = act.description.ifBlank { act.id },
            confirmAction = CouiDialogAction("关闭", onClick = { detail = null }),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 8.dp),
            ) {
                Text(
                    text = act.resultPreview.ifBlank {
                        if (act.error.isNotBlank()) act.error else "(无结果摘要)"
                    },
                    kind = CouiTextKind.ItemSummary,
                    color = cs.onSurface,
                )
            }
        }
    }

    if (confirmClear) {
        Dialog(
            onDismissRequest = { confirmClear = false },
            title = "清空已完成记录",
            message = "将删除全部已结束的子代理记录（运行中的保留），不可恢复。",
            dismissAction = CouiDialogAction("取消", onClick = { confirmClear = false }),
            confirmAction = dangerAction(text = "清空") {
                SubagentTracker.clearAllFinished()
                confirmClear = false
                list = SubagentTracker.snapshot().sortedByDescending { it.startedAt }
            },
        )
    }
}
