package com.agyapp.client

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.itos.coui.button.Button
import com.itos.coui.button.CouiButtonDefaults
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.Dialog
import com.itos.coui.layout.Divider
import com.itos.coui.layout.Group
import com.itos.coui.layout.Item
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 设置 → 用量统计：近 7 天调用次数 / 耗时 / 按后端·模型聚合。 */
@Composable
internal fun UsageStatsPanel(pad: PaddingValues) {
    val ctx = LocalContext.current
    val cs = CouiTheme.colorScheme
    var refresh by remember { mutableStateOf(0) }
    var confirmClear by remember { mutableStateOf(false) }

    val now = remember(refresh) { System.currentTimeMillis() }
    val records = remember(refresh) { UsageStats.list(ctx) }
    val since = now - 7 * 86_400_000L
    val recent = remember(refresh) { records.filter { it.ts >= since } }
    val summaries = remember(refresh) { UsageStats.summarize(records, since) }
    val totalElapsed = recent.sumOf { it.elapsedMs }
    val fmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }

    SettingsLazyList(pad) {
        item {
            Group(title = "近 7 天概览") {
                SettingItem(
                    title = "调用次数",
                    value = "${recent.size} 次",
                    valueColor = cs.onSurface,
                )
                Divider()
                SettingItem(
                    title = "总耗时",
                    value = formatUsageDuration(totalElapsed),
                    valueColor = cs.onSurface,
                )
            }
        }
        item {
            Group(title = "按后端 · 模型（近 7 天）") {
                if (summaries.isEmpty()) {
                    Item(
                        title = {
                            Text(
                                text = "还没有用量记录",
                                kind = CouiTextKind.ItemSummary,
                                color = cs.onSurfaceVariant,
                            )
                        },
                        trailing = {},
                    )
                } else {
                    summaries.forEachIndexed { idx, sm ->
                        if (idx > 0) Divider()
                        val label = listOf(
                            sm.backendLabel.ifBlank { sm.backendId },
                            sm.model.ifBlank { "未知模型" },
                        ).joinToString(" · ")
                        Item(
                            title = {
                                Text(
                                    text = label,
                                    kind = CouiTextKind.ItemTitle,
                                    color = cs.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            summary = {
                                Text(
                                    text = "${sm.count} 次 · 平均 ${formatUsageDuration(sm.avgElapsedMs)} · " +
                                        "回复 ${sm.totalReplyChars} 字 · 最近 ${fmt.format(Date(sm.lastTs))}",
                                    kind = CouiTextKind.ItemSummary,
                                    color = cs.onSurfaceVariant,
                                )
                            },
                            trailing = {},
                        )
                    }
                }
            }
        }
        item {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Button(
                    text = "清空记录",
                    onClick = { if (records.isNotEmpty()) confirmClear = true },
                    enabled = records.isNotEmpty(),
                    colors = CouiButtonDefaults.secondaryColors(CouiTheme.isDark).copy(content = CouiDestructive),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }

    if (confirmClear) {
        Dialog(
            onDismissRequest = { confirmClear = false },
            title = "清空用量记录",
            message = "将删除全部 ${records.size} 条用量记录，不可恢复。",
            dismissAction = CouiDialogAction("取消", onClick = { confirmClear = false }),
            confirmAction = dangerAction(text = "清空") {
                UsageStats.clear(ctx)
                confirmClear = false
                refresh++
            },
        )
    }
}

private fun formatUsageDuration(ms: Long): String {
    if (ms <= 0) return "0 秒"
    return when {
        ms < 1000 -> "<1 秒"
        ms < 60_000 -> String.format(Locale.US, "%.1f 秒", ms / 1000.0)
        else -> {
            val totalSec = ms / 1000
            val minutes = totalSec / 60
            val seconds = totalSec % 60
            if (minutes >= 60) "${minutes / 60} 小时 ${minutes % 60} 分" else "${minutes} 分 ${seconds} 秒"
        }
    }
}
