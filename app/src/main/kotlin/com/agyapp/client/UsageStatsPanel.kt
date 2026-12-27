package com.agyapp.client

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.itos.coui.button.Button
import com.itos.coui.button.CouiButtonDefaults
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.Dialog
import com.itos.coui.layout.Divider
import com.itos.coui.layout.Group
import com.itos.coui.layout.Item
import com.itos.coui.shape.CouiShape
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.textfield.TextField
import com.itos.coui.theme.CouiTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.delay

/** 设置 → 用量统计：近 7 天调用次数 / 耗时 / 按后端·模型聚合 / 每日柱状图 / 预算告警。 */
@Composable
internal fun UsageStatsPanel(pad: PaddingValues) {
    val ctx = LocalContext.current
    val cs = CouiTheme.colorScheme
    var refresh by remember { mutableStateOf(0) }
    var confirmClear by remember { mutableStateOf(false) }
    var showBudget by remember { mutableStateOf(false) }
    var budgetText by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000)
            refresh++
        }
    }
    val now = remember(refresh) { System.currentTimeMillis() }
    val records = remember(refresh) { UsageStats.list(ctx) }
    val since = now - 7 * 86_400_000L
    val recent = remember(refresh) { records.filter { it.ts >= since } }
    val summaries = remember(refresh) { UsageStats.summarize(records, since) }
    val totalElapsed = recent.sumOf { it.elapsedMs }
    val totalTokens = recent.sumOf { if (it.totalTokens > 0) it.totalTokens else it.promptTokens + it.completionTokens }
    val byDay = remember(refresh) { UsageStats.byDay(ctx, 7) }
    val todayCount = remember(refresh) { UsageStats.todayCount(ctx) }
    val budget = remember(refresh) { UsageStats.usageBudget(ctx) }
    val fmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }
    val maxDay = remember(byDay) { byDay.maxOfOrNull { it.second } ?: 0 }

    SettingsLazyList(pad) {
        if (budget > 0 && todayCount >= budget) {
            item {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text(
                        text = "今日已达预算 $budget 条（今日 $todayCount 条）",
                        kind = CouiTextKind.ItemSummary,
                        color = CouiDestructive,
                    )
                }
            }
        }
        item {
            Group(title = "每日调用次数（近 7 天）") {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Row(
                        Modifier.fillMaxWidth().height(96.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Bottom,
                    ) {
                        byDay.forEachIndexed { idx, (day, count) ->
                            val barH = if (maxDay <= 0) 2f else (64f * count / maxDay).coerceAtLeast(2f)
                            val isToday = idx == byDay.lastIndex
                            Column(
                                Modifier.weight(1f).height(96.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Bottom,
                            ) {
                                Text(
                                    text = if (count > 0) "$count" else "",
                                    kind = CouiTextKind.GroupFooter,
                                    color = cs.onSurfaceVariant,
                                    maxLines = 1,
                                )
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(barH.dp)
                                        .clip(CouiShape(4.dp, 3f))
                                        .background(if (isToday) cs.accent else cs.accent.copy(alpha = 0.5f)),
                                )
                                Text(
                                    text = day.takeLast(5),
                                    kind = CouiTextKind.GroupFooter,
                                    color = cs.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }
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
                Divider()
                SettingItem(
                    title = "Token 用量",
                    value = if (totalTokens > 0) "$totalTokens tokens" else "0",
                    valueColor = cs.onSurface,
                )
                Divider()
                SettingItem(
                    title = "用量预算告警",
                    value = if (budget > 0) "$budget 条/天" else "关闭",
                    valueColor = cs.onSurface,
                    summary = "今日已调用 $todayCount 次，点击设置每日条数上限",
                    showArrow = true,
                    onClick = {
                        budgetText = if (budget > 0) budget.toString() else ""
                        showBudget = true
                    },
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
                                        "回复 ${sm.totalReplyChars} 字" +
                                        (if (sm.totalTokens > 0) " · ${sm.totalTokens} tokens" else "") +
                                        " · 最近 ${fmt.format(Date(sm.lastTs))}",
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

    if (showBudget) {
        Dialog(
            onDismissRequest = { showBudget = false },
            title = "用量预算告警",
            dismissAction = CouiDialogAction("取消", onClick = { showBudget = false }),
            confirmAction = CouiDialogAction(
                text = "保存",
                style = CouiButtonStyle.Primary,
                enabled = budgetText.trim().toIntOrNull() != null,
                onClick = {
                    val n = budgetText.trim().toIntOrNull()
                    if (n != null) {
                        UsageStats.setUsageBudget(ctx, n.coerceAtLeast(0))
                        showBudget = false
                        refresh++
                    }
                },
            ),
        ) {
            Column(
                Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "每日调用条数上限，今日调用数达到上限时在页面顶部显示红字提示；填 0 关闭告警。",
                    kind = CouiTextKind.GroupFooter,
                    color = cs.onSurfaceVariant,
                )
                TextField(
                    value = budgetText,
                    onValueChange = { budgetText = it.filter(Char::isDigit).take(6) },
                    title = "每日上限（0 = 关闭）",
                    placeholder = "例如 100",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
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
