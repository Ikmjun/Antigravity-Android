package com.agyapp.client

import android.widget.Toast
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import com.itos.coui.icon.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.Dialog
import com.itos.coui.icons.CouiIcons
import com.itos.coui.layout.Divider
import com.itos.coui.layout.Group
import com.itos.coui.layout.Item
import com.itos.coui.shape.CouiShape
import com.itos.coui.switch.Switch
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.backdrop.rememberCouiBackdrop
import com.itos.coui.menu.ProvideCouiMenuBackdrop
import com.itos.coui.search.SearchBar
import com.itos.coui.search.rememberCouiSearchBarState
import com.itos.coui.theme.CouiTheme
import com.itos.coui.textfield.TextField as CouiTextField
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 分组标题右侧的状态点。 */
@Composable
internal fun GroupStatusDot(color: Color) {
    Box(
        Modifier
            .size(8.dp)
            .clip(CircleShape)
            .background(color),
    )
}

/**
 * 「高级」二级页：把低频设置（分屏 / 录制 / Bridge / 超级岛 / 日志 / 账号工具）从首页收进来。
 */
@Composable
internal fun AdvancedPanel(
    s: AgySession,
    ctx: android.content.Context,
    pad: PaddingValues,
    dlg: SettingsDialogState,
    openLogs: () -> Unit,
    onNavigate: (SettingsPage) -> Unit,
) {
    val cs = CouiTheme.colorScheme
    val errorCount = remember { runCatching { ErrorLogStore.load().size }.getOrDefault(0) }
    val onToggleRecord: () -> Unit = {
        if (!s.recordingFlow && !s.a11yReady) {
            Toast.makeText(ctx, "请先在「权限」中开启无障碍服务后再录制操作", Toast.LENGTH_SHORT).show()
        } else {
            s.toggleRecording()
        }
    }
    SettingsLazyList(pad) {
        item {
            Group(title = "控机") {
                Item(
                    title = { Text(text = "宽屏自动分屏", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
                    summary = { Text(text = "折叠屏展开时自动分屏到右侧", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant) },
                    trailing = {
                        Switch(checked = s.splitMode, onCheckedChange = { s.toggleSplitMode() })
                    },
                    onClick = { s.toggleSplitMode() },
                )
                Divider()
                Item(
                    title = { Text(text = "操作录制", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
                    summary = {
                        Text(
                            text = when {
                                s.recordingFlow -> "正在录制点击步骤，关闭即保存"
                                !s.a11yReady -> "需先开启无障碍服务"
                                else -> "手动完成一遍流程，生成可复用的控机脚本"
                            },
                            kind = CouiTextKind.ItemSummary,
                            color = if (s.recordingFlow) cs.accent else cs.onSurfaceVariant,
                        )
                    },
                    trailing = {
                        Switch(checked = s.recordingFlow, onCheckedChange = { onToggleRecord() })
                    },
                    onClick = onToggleRecord,
                )
                Divider()
                SettingItem(
                    title = "录制脚本管理",
                    value = if (s.savedFlows.isEmpty()) "暂无" else "${s.savedFlows.size} 条",
                    valueColor = if (s.savedFlows.isEmpty()) cs.onSurfaceVariant else cs.accent,
                    summary = "查看步骤、试跑、改名、排序与删除",
                    showArrow = true,
                    onClick = { onNavigate(SettingsPage.Flows) },
                )
                Divider()
                SettingItem(
                    title = "控机 Bridge",
                    value = if (s.bridgePort > 0) ":${s.bridgePort}" else "未启动",
                    valueColor = if (s.bridgePort > 0) cs.accent else cs.onSurfaceVariant,
                    summary = "phone-ctl 本机通信端口，点一下刷新状态",
                    onClick = {
                        s.refreshRuntime()
                        val msg = if (s.bridgePort > 0) "Bridge 运行中 · 127.0.0.1:${s.bridgePort}" else "Bridge 未启动，正在刷新状态"
                        Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
                    },
                )
            }
        }
        item {
            Group(title = "系统") {
                Item(
                    title = { Text(text = "小米超级岛", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
                    summary = { Text(text = "在顶部超级岛显示任务与审批状态", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant) },
                    trailing = {
                        Switch(checked = s.superIslandEnabled, onCheckedChange = { s.setSuperIsland(it) })
                    },
                    onClick = { s.setSuperIsland(!s.superIslandEnabled) },
                )
                Divider()
                SettingItem(
                    title = "诊断与崩溃日志",
                    summary = "查看最近的运行日志与崩溃记录",
                    value = if (errorCount > 0) "$errorCount 条记录" else "正常",
                    valueColor = if (errorCount > 0) cs.accent else cs.onSurfaceVariant,
                    icon = CouiIcons.Outlined.Info,
                    showArrow = true,
                    onClick = openLogs,
                )
            }
        }
        item {
            AccountToolsCard(s)
        }
    }
}

/** 账号工具：检测 Google OAuth 网络连通性（低频操作，收在「高级」页）。 */
@Composable
internal fun AccountToolsCard(s: AgySession) {
    val cs = CouiTheme.colorScheme
    val scope = rememberCoroutineScope()
    var pinging by remember { mutableStateOf(false) }
    var pingResult by remember { mutableStateOf<String?>(null) }
    Group(title = "账号工具", footer = "检测连通性只测试到 Google OAuth 的网络，不改变登录状态") {
        Item(
            title = { Text(text = "检测 OAuth 连通性", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
            summary = {
                Text(
                    text = if (pinging) "正在检测连通性…" else (pingResult ?: "测试与 Google OAuth 的网络连通性"),
                    kind = CouiTextKind.ItemSummary,
                    color = if (pingResult != null) cs.accent else cs.onSurfaceVariant,
                )
            },
            onClick = {
                if (!pinging) {
                    pinging = true
                    scope.launch {
                        val startedAt = System.currentTimeMillis()
                        val proxyTag = if (s.proxyUrl.isNotBlank()) "走代理" else "直连"
                        val (ok, msg) = withContext(Dispatchers.IO) {
                            AccountVault.testConnectivity(s.proxyUrl)
                        }
                        val elapsedMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(1L)
                        pingResult = "${if (ok) "连通正常" else "连接失败"} · ${elapsedMs} ms · $proxyTag · $msg"
                        pinging = false
                    }
                }
            },
        )
    }
}

/** 录制脚本（flow）管理：预览步骤、试跑、改名、排序、删除。 */
@Composable
internal fun FlowsPanel(
    s: AgySession,
    pad: PaddingValues,
) {
    val cs = CouiTheme.colorScheme
    val ctx = LocalContext.current
    var expanded by remember { mutableStateOf<Set<String>>(emptySet()) }
    var renameTarget by remember { mutableStateOf<String?>(null) }
    var renameText by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<String?>(null) }
    var running by remember { mutableStateOf<String?>(null) }
    var runOutput by remember { mutableStateOf<String?>(null) }

    fun stepsOf(cmd: String): List<String> {
        val body = cmd.substringAfter("flow \"", cmd).trim().removeSuffix("\"")
        return body.split(" -> ").map { it.trim() }.filter { it.isNotEmpty() }
    }

    SettingsLazyList(pad) {
        item {
            Group(
                title = "录制脚本（${s.savedFlows.size} 条）",
                footer = "点脚本展开步骤；试跑会直接在手机上按步骤操作当前界面",
            ) {
                if (s.savedFlows.isEmpty()) {
                    Item(
                        title = {
                            Text(
                                text = "还没有录制脚本",
                                kind = CouiTextKind.ItemSummary,
                                color = cs.onSurfaceVariant,
                            )
                        },
                    )
                } else {
                    s.savedFlows.forEachIndexed { idx, (title, cmd) ->
                        if (idx > 0) Divider()
                        val steps = remember(cmd) { stepsOf(cmd) }
                        val open = title in expanded
                        Item(
                            title = {
                                Text(
                                    text = title,
                                    kind = CouiTextKind.ItemTitle,
                                    color = cs.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            summary = {
                                Text(
                                    text = "${steps.size} 步 · ${steps.take(3).joinToString(" → ")}",
                                    kind = CouiTextKind.ItemSummary,
                                    color = cs.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            trailing = {
                                Text(
                                    text = if (open) "收起" else "展开",
                                    kind = CouiTextKind.ItemValue,
                                    color = cs.accent,
                                )
                            },
                            onClick = { expanded = if (open) expanded - title else expanded + title },
                        )
                        if (open) {
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                steps.forEachIndexed { i, step ->
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = "${i + 1}",
                                            kind = CouiTextKind.GroupFooter,
                                            color = cs.onSurfaceVariant,
                                            modifier = Modifier.width(20.dp),
                                        )
                                        Text(
                                            text = step,
                                            kind = CouiTextKind.ItemSummary,
                                            color = cs.onSurface,
                                        )
                                    }
                                }
                                Spacer(Modifier.height(4.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    FlowChip(
                                        text = if (running == title) "执行中…" else "试跑",
                                        tint = if (running == title) cs.onSurfaceVariant else cs.accent,
                                        onClick = {
                                            if (running == null) {
                                                running = title
                                                runOutput = null
                                                s.runSavedFlow(idx) { ok, msg ->
                                                    running = null
                                                    runOutput = msg
                                                    android.widget.Toast.makeText(
                                                        ctx,
                                                        if (ok) "试跑完成" else "试跑失败",
                                                        android.widget.Toast.LENGTH_SHORT,
                                                    ).show()
                                                }
                                            }
                                        },
                                    )
                                    FlowChip(text = "改名", onClick = {
                                        renameTarget = title
                                        renameText = title
                                    })
                                    if (idx > 0) FlowChip(text = "上移", onClick = {
                                        s.moveFlow(idx, idx - 1)
                                    })
                                    if (idx < s.savedFlows.lastIndex) FlowChip(text = "下移", onClick = {
                                        s.moveFlow(idx, idx + 1)
                                    })
                                    FlowChip(
                                        text = "删除",
                                        tint = ThemeTokens.danger(CouiTheme.isDark),
                                        onClick = { deleteTarget = title },
                                    )
                                }
                                if (runOutput != null) {
                                    Text(
                                        text = runOutput!!,
                                        kind = CouiTextKind.GroupFooter,
                                        color = cs.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    renameTarget?.let { name ->
        Dialog(
            onDismissRequest = { renameTarget = null },
            title = "重命名脚本",
            dismissAction = CouiDialogAction("取消", onClick = { renameTarget = null }),
            confirmAction = CouiDialogAction(
                text = "保存",
                style = CouiButtonStyle.Primary,
                onClick = {
                    val idx = s.savedFlows.indexOfFirst { it.first == name }
                    if (idx >= 0) s.renameFlow(idx, renameText)
                    renameTarget = null
                },
            ),
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp)) {
                DialogField(value = renameText, onValueChange = { renameText = it }, placeholder = "脚本名称")
            }
        }
    }

    deleteTarget?.let { name ->
        val idx = s.savedFlows.indexOfFirst { it.first == name }
        Dialog(
            onDismissRequest = { deleteTarget = null },
            title = "删除脚本",
            message = "确定删除「$name」吗？删除后无法恢复。",
            dismissAction = CouiDialogAction("取消", onClick = { deleteTarget = null }),
            confirmAction = dangerAction(text = "删除") {
                if (idx >= 0) s.deleteSavedFlow(idx)
                expanded = expanded - name
                deleteTarget = null
            },
        )
    }
}

/** 小号文字胶囊（脚本行内操作）。 */
@Composable
private fun FlowChip(
    text: String,
    tint: Color = CouiTheme.colorScheme.accent,
    onClick: () -> Unit,
) {
    val cs = CouiTheme.colorScheme
    Text(
        text = text,
        kind = CouiTextKind.GroupFooter,
        color = tint,
        modifier = Modifier
            .clip(CouiShape(10.dp, 3f))
            .background(cs.onSurface.copy(alpha = 0.06f))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    )
}

/** 账号最近使用时间的可读文案。 */
internal fun formatLastUsed(ts: Long): String {
    if (ts <= 0L) return "未使用过"
    val diff = System.currentTimeMillis() - ts
    return when {
        diff < 60_000L -> "刚刚使用"
        diff < 3600_000L -> "${diff / 60_000L} 分钟前使用"
        diff < 24 * 3600_000L -> "${diff / 3600_000L} 小时前使用"
        diff < 30L * 24 * 3600_000L -> "${diff / (24 * 3600_000L)} 天前使用"
        else -> SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date(ts)) + " 使用"
    }
}


/** 设置搜索条目。 */
internal data class SettingsSearchEntry(
    val title: String,
    val section: String,
    val summary: String = "",
    val keywords: String = "",
    val action: () -> Unit,
)

/** 设置页搜索框：COUI SearchBar（与会话抽屉同款，展开后带取消胶囊）。 */
@Composable
internal fun SettingsSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
) {
    val state = rememberCouiSearchBarState(expanded)
    val backdrop = rememberCouiBackdrop()
    ProvideCouiMenuBackdrop(backdrop) {
        SearchBar(
            modifier = Modifier.fillMaxWidth(),
            state = state,
            query = query,
            onQueryChange = onQueryChange,
            onExpandedChange = onExpandedChange,
            placeholder = "搜索设置项",
            cancelText = "取消",
            clearDescription = "清空搜索",
            backdrop = backdrop,
        )
    }
}

/** 弹窗内的 COUI 分组列容器（只提供布局，间距交给 Group）。 */
@Composable
internal fun SettingsDialogBody(content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth(), content = content)
}

/** 搜索结果列表：按标题与关键词做不区分大小写的包含匹配。 */
@Composable
internal fun SettingsSearchResults(
    query: String,
    entries: List<SettingsSearchEntry>,
    onPick: (SettingsSearchEntry) -> Unit,
) {
    val cs = CouiTheme.colorScheme
    val q = query.trim()
    if (q.isEmpty()) {
        // 搜索框刚展开、还没输入：给一行提示即可，不显示「没有匹配」
        Group(title = "搜索设置") {
            Item(
                title = {
                    Text(
                        text = "输入关键词搜索设置项",
                        kind = CouiTextKind.ItemSummary,
                        color = cs.onSurfaceVariant,
                    )
                },
            )
        }
        return
    }
    val hits = entries.filter {
        it.title.contains(q, ignoreCase = true) ||
            it.keywords.contains(q, ignoreCase = true) ||
            it.summary.contains(q, ignoreCase = true)
    }
    Group(
        title = if (hits.isEmpty()) "没有匹配的设置项" else "搜索结果（${hits.size}）",
        footer = if (hits.isEmpty()) "换个关键词试试，例如 额度、代理、模型、权限" else null,
    ) {
        if (hits.isNotEmpty()) {
            hits.forEachIndexed { i, hit ->
                if (i > 0) Divider()
                Item(
                    title = {
                        Text(
                            text = hit.title,
                            kind = CouiTextKind.ItemTitle,
                            color = cs.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    summary = {
                        Text(
                            text = if (hit.summary.isNotBlank()) "${hit.section} · ${hit.summary}" else hit.section,
                            kind = CouiTextKind.ItemSummary,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    trailing = {
                        Icon(
                            imageVector = CouiIcons.Outlined.Next,
                            contentDescription = null,
                            tint = cs.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    onClick = { onPick(hit) },
                )
            }
        }
    }
}
