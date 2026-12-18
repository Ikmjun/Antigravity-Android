package com.agyapp.client

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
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
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.Dialog
import com.itos.coui.layout.Divider
import com.itos.coui.layout.Group
import com.itos.coui.layout.Item
import com.itos.coui.switch.Switch
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 工具面板：COUI Group / Item 列表。
 *
 * 每个工具一行：名称、调用统计、当前审批策略，右侧开关控制启用/禁用；
 * 点一行打开详情，在详情里切换「免审批」并查看最近调用。
 *
 * 工具清单来源是会话历史里真实出现过的 tool_call —— agyapp 拿不到运行时的
 * 完整工具表（ACP 没有这个接口），所以没被调用过的工具不会出现在这里。
 */
@Composable
internal fun ToolsPanel(
    s: AgySession,
    pad: PaddingValues,
    onBack: () -> Unit,
) {
    val cs = CouiTheme.colorScheme
    val ctx = LocalContext.current
    val policy = remember(ctx) { ToolPolicyStore.get(ctx) }
    val stats = remember(s.sessions.size, s.sessions.map { it.updatedAt }) {
        ToolUsageStats.compute(s.sessions)
    }
    var detail by remember { mutableStateOf<ToolStat?>(null) }

    val totalCalls = stats.sumOf { it.calls }
    val totalFailed = stats.sumOf { it.failed }
    val disabledCount = policy.disabled.size
    val blockedHits = s.blockedToolHits.values.sum()
    val fmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }

    SettingsLazyList(pad) {
        item {
            Group(
                title = "工具调用",
                footer = "仅统计历史会话中实际调用过的工具。",
            ) {
                Item(
                    title = {
                        Text(
                            text = "共 ${stats.size} 个工具 · 调用 $totalCalls 次",
                            kind = CouiTextKind.ItemTitle,
                            color = cs.onSurface,
                        )
                    },
                    summary = {
                        Text(
                            text = buildString {
                                append("失败 $totalFailed 次")
                                if (disabledCount > 0) append(" · 已禁用 $disabledCount 个")
                                if (blockedHits > 0) append(" · 已拦截 $blockedHits 次")
                            },
                            kind = CouiTextKind.ItemSummary,
                            color = cs.onSurfaceVariant,
                        )
                    },
                )
            }
        }

        item {
            Group(title = "工具列表（${stats.size}）") {
                if (stats.isEmpty()) {
                    Item(
                        title = {
                            Text(
                                text = "暂无调用记录",
                                kind = CouiTextKind.ItemTitle,
                                color = cs.onSurface,
                            )
                        },
                        summary = {
                            Text(
                                text = "发起一次对话后，这里会显示统计。",
                                kind = CouiTextKind.ItemSummary,
                                color = cs.onSurfaceVariant,
                            )
                        },
                    )
                } else {
                    stats.forEachIndexed { index, stat ->
                        if (index > 0) Divider()
                        val disabled = policy.isDisabled(stat.name)
                        val auto = policy.isAutoAllowed(stat.name)
                        val displayName = toolDisplayName(stat.name)
                        Item(
                            title = {
                                Text(
                                    text = displayName,
                                    kind = CouiTextKind.ItemTitle,
                                    color = if (disabled) cs.onSurfaceVariant else cs.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            summary = {
                                Column {
                                    Text(
                                        text = buildString {
                                            if (displayName != stat.name) append(stat.name).append(" · ")
                                            append("${stat.calls} 次")
                                            if (stat.ok > 0) append(" · 成功 ${stat.ok}")
                                            if (stat.failed > 0) append(" · 失败 ${stat.failed}")
                                            if (stat.running > 0) append(" · 进行中 ${stat.running}")
                                        },
                                        kind = CouiTextKind.ItemSummary,
                                        color = cs.onSurfaceVariant,
                                    )
                                    Text(
                                        text = when {
                                            disabled -> "已禁用：调用将被拒绝"
                                            auto -> "免审批，直接执行"
                                            else -> "遵循全局权限设置"
                                        } + if (stat.lastUsedAt > 0) " · 最近 ${fmt.format(Date(stat.lastUsedAt))}" else "",
                                        kind = CouiTextKind.GroupFooter,
                                        color = if (disabled) CouiDestructive else cs.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            },
                            trailing = {
                                Switch(
                                    checked = !disabled,
                                    onCheckedChange = { policy.setDisabled(stat.name, !it) },
                                )
                            },
                            onClick = { detail = stat },
                        )
                    }
                }
            }
        }
    }

    detail?.let { stat ->
        val disabled = policy.isDisabled(stat.name)
        val auto = policy.isAutoAllowed(stat.name)
        Dialog(
            onDismissRequest = { detail = null },
            title = toolDisplayName(stat.name),
            confirmAction = CouiDialogAction("关闭", style = CouiButtonStyle.Primary, onClick = { detail = null }),
        ) {
            SettingsDialogBody {
                Group(title = "调用统计") {
                    Item(
                        title = {
                            Text(
                                text = stat.name,
                                kind = CouiTextKind.ItemTitle,
                                color = cs.onSurface,
                            )
                        },
                        summary = {
                            Text(
                                text = "成功 ${stat.ok} · 失败 ${stat.failed} · 共 ${stat.calls} 次",
                                kind = CouiTextKind.ItemSummary,
                                color = cs.onSurfaceVariant,
                            )
                        },
                    )
                }
                Group(title = "审批策略") {
                    Item(
                        title = { Text(text = "启用此工具", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
                        summary = {
                            Text(
                                text = if (disabled) "已禁用：调用会被直接拒绝" else "启用中",
                                kind = CouiTextKind.ItemSummary,
                                color = cs.onSurfaceVariant,
                            )
                        },
                        trailing = {
                            Switch(
                                checked = !disabled,
                                onCheckedChange = { policy.setDisabled(stat.name, !it) },
                            )
                        },
                        onClick = { policy.setDisabled(stat.name, !disabled) },
                    )
                    Divider()
                    Item(
                        title = { Text(text = "免审批", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
                        summary = {
                            Text(
                                text = if (auto) "调用时不再弹窗确认" else "调用时按全局权限设置处理",
                                kind = CouiTextKind.ItemSummary,
                                color = cs.onSurfaceVariant,
                            )
                        },
                        trailing = {
                            Switch(
                                checked = auto,
                                onCheckedChange = { policy.setAutoAllowed(stat.name, it) },
                            )
                        },
                        onClick = { policy.setAutoAllowed(stat.name, !auto) },
                    )
                }
                Group(title = "最近调用") {
                    if (stat.recent.isEmpty()) {
                        Item(
                            title = {
                                Text(
                                    text = "暂无最近调用记录",
                                    kind = CouiTextKind.ItemSummary,
                                    color = cs.onSurfaceVariant,
                                )
                            },
                        )
                    } else {
                        stat.recent.forEachIndexed { i, src ->
                            if (i > 0) Divider()
                            Item(
                                title = {
                                    Text(
                                        text = fmt.format(Date(src.at)) + " · " + src.sessionTitle,
                                        kind = CouiTextKind.ItemTitle,
                                        color = cs.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                summary = {
                                    Text(
                                        text = src.snippet.ifBlank { "（该轮没有文字）" },
                                        kind = CouiTextKind.ItemSummary,
                                        color = cs.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}
