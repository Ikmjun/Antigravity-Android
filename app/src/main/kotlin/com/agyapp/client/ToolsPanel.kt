package com.agyapp.client

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.Dialog
import com.itos.coui.icons.CouiIcons
import com.itos.coui.layout.Group
import com.itos.coui.layout.Item
import com.itos.coui.scroll.rememberCouiOverscrollEffect
import com.itos.coui.shape.CouiShape
import com.itos.coui.switch.Switch
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A + C：工具面板。
 *
 * 上半部分是「用过什么」的统计（A），每一行右边直接挂开关（C）：
 * 关掉 = 审批层自动拒绝；打开「自动允许」= 以后不再弹审批框。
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

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        overscrollEffect = rememberCouiOverscrollEffect(),
        contentPadding = PaddingValues(
            top = pad.calculateTopPadding() + 4.dp,
            bottom = pad.calculateBottomPadding() + 28.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "approval_policy") {
            Group(title = "审批策略") {
                Item(
                    title = { Text(text = "自动批准工具调用", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
                    summary = {
                        Text(
                            text = if (s.autoApprove) "开启中：工具直接执行，不再弹窗确认（有风险）" else "每次工具调用前都会弹窗审批",
                            kind = CouiTextKind.ItemSummary,
                            color = if (s.autoApprove) ThemeTokens.warning(CouiTheme.isDark) else cs.onSurfaceVariant,
                        )
                    },
                    trailing = {
                        Switch(
                            checked = s.autoApprove,
                            onCheckedChange = { s.updateCliSettings(toolPermission = if (it) "always-proceed" else "request-review") },
                        )
                    },
                    onClick = {
                        s.updateCliSettings(toolPermission = if (s.autoApprove) "request-review" else "always-proceed")
                    },
                )
            }
        }

        item {
            Column(Modifier.padding(horizontal = 16.dp)) {
                Text(
                    text = "共 ${stats.size} 个工具 · 调用 $totalCalls 次",
                    kind = CouiTextKind.GroupTitle,
                    color = cs.onSurface,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = buildString {
                        append("失败 $totalFailed 次")
                        if (disabledCount > 0) append(" · 已禁用 $disabledCount 个")
                        if (blockedHits > 0) append(" · 已拦截 $blockedHits 次")
                    },
                    kind = CouiTextKind.GroupFooter,
                    color = cs.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "只统计历史会话里真实调用过的工具；没调用过的不在列表里。",
                    kind = CouiTextKind.GroupFooter,
                    color = cs.onSurfaceVariant.copy(alpha = 0.7f),
                )
            }
        }

        if (stats.isEmpty()) {
            item {
                Text(
                    text = "还没有工具调用记录。先让 agy 干点活，这里就会有数据。",
                    kind = CouiTextKind.ItemSummary,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }
        }

        items(stats, key = { it.name }) { stat ->
            val disabled = policy.isDisabled(stat.name)
            val auto = policy.isAutoAllowed(stat.name)
            Column(Modifier.padding(horizontal = 12.dp)) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(CouiShape(18.dp, 3f))
                        .background(cs.surface.copy(alpha = 0.55f)),
                ) {
                    Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = stat.name,
                                    kind = CouiTextKind.ItemTitle,
                                    color = if (disabled) cs.onSurfaceVariant else cs.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = buildString {
                                        append("${stat.calls} 次")
                                        if (stat.ok > 0) append(" · 成功 ${stat.ok}")
                                        if (stat.failed > 0) append(" · 失败 ${stat.failed}")
                                        if (stat.running > 0) append(" · 进行中 ${stat.running}")
                                    },
                                    kind = CouiTextKind.ItemSummary,
                                    color = cs.onSurfaceVariant,
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Switch(
                                checked = !disabled,
                                onCheckedChange = { policy.setDisabled(stat.name, !it) },
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = if (disabled) "已禁用 · 调用会被直接拒绝" else if (auto) "不弹审批，直接执行" else "走全局审批设置",
                                kind = CouiTextKind.GroupFooter,
                                color = if (disabled) CouiDestructive else cs.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            Box(
                                Modifier
                                    .clip(CouiShape(10.dp, 3f))
                                    .background(cs.accent.copy(alpha = if (auto) 0.18f else 0.06f))
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                                    .clickable { policy.setAutoAllowed(stat.name, !auto) },
                            ) {
                                Text(
                                    text = "免审批",
                                    kind = CouiTextKind.GroupFooter,
                                    color = if (auto) cs.accent else cs.onSurfaceVariant,
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Box(
                                Modifier
                                    .clip(CouiShape(10.dp, 3f))
                                    .background(cs.onSurface.copy(alpha = 0.06f))
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                                    .clickable { detail = stat },
                            ) {
                                Text(text = "明细", kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
                            }
                        }
                        if (stat.lastUsedAt > 0) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "最近使用 " + fmt.format(Date(stat.lastUsedAt)),
                                kind = CouiTextKind.GroupFooter,
                                color = cs.onSurfaceVariant.copy(alpha = 0.7f),
                            )
                        }
                    }
                }
            }
        }
    }

    detail?.let { stat ->
        Dialog(
            onDismissRequest = { detail = null },
            title = stat.name,
            dismissAction = CouiDialogAction("关闭", onClick = { detail = null }),
            confirmAction = CouiDialogAction("好的", style = CouiButtonStyle.Primary, onClick = { detail = null }),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = "成功 ${stat.ok} · 失败 ${stat.failed} · 共 ${stat.calls} 次",
                    kind = CouiTextKind.ItemSummary,
                    color = cs.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
                Text(text = "最近调用", kind = CouiTextKind.GroupTitle, color = cs.onSurface)
                stat.recent.forEach { src ->
                    Column(Modifier.padding(vertical = 4.dp)) {
                        Text(
                            text = fmt.format(Date(src.at)) + " · " + src.sessionTitle,
                            kind = CouiTextKind.GroupFooter,
                            color = cs.accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = src.snippet.ifBlank { "（该轮没有文字）" },
                            kind = CouiTextKind.ItemSummary,
                            color = cs.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
