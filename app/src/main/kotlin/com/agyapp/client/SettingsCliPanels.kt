package com.agyapp.client

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itos.coui.button.Button
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.Dialog
import com.itos.coui.dialog.InputDialog
import com.itos.coui.layout.Divider
import com.itos.coui.layout.Group
import com.itos.coui.layout.Item
import com.itos.coui.segmentbutton.SegmentedControl
import com.itos.coui.switch.Switch
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 运行环境：执行模式（COUI SegmentedControl）+ 高级 CLI 参数（COUI Group + Item + InputDialog）。
 */
@Composable
fun RuntimeModeAndAdvancedCard(s: AgySession) {
    val ctx = LocalContext.current
    val cs = CouiTheme.colorScheme
    val scope = rememberCoroutineScope()

    val modeKeys = listOf("auto", "accept-edits", "plan")
    val modeLabels = listOf("自动执行", "自动改文件", "只读规划")
    val currentIdx = modeKeys.indexOf(s.agentMode).coerceAtLeast(0)

    var showProjectDialog by remember { mutableStateOf(false) }
    var confirmInstall by remember { mutableStateOf(false) }
    var installRunning by remember { mutableStateOf(false) }
    var installOutput by remember { mutableStateOf<String?>(null) }

    Group(
        title = "执行模式",
        footer = "切换后写入 settings.json，新会话生效",
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(text = "Agent 模式", kind = CouiTextKind.ItemTitle, color = cs.onSurface)
                Text(text = modeLabels[currentIdx], kind = CouiTextKind.ItemValue, color = cs.onSurfaceVariant)
            }
            Spacer(Modifier.height(10.dp))
            SegmentedControl(
                modifier = Modifier.fillMaxWidth(),
                labels = modeLabels,
                selectedIndex = currentIdx,
                onSelected = { idx ->
                    val key = modeKeys[idx]
                    s.updateCliSettings(agentMode = key)
                    Toast.makeText(ctx, "已切换为「${modeLabels[idx]}」，新会话生效", Toast.LENGTH_SHORT).show()
                },
            )
        }
    }

    Spacer(Modifier.height(12.dp))

    Group(
        title = "高级 CLI 参数",
        footer = installOutput ?: "修改项目 ID 或 Remote Agent 后需重启会话生效",
    ) {
        Item(
            title = { Text(text = "Remote Agent", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
            summary = { Text(text = "使用远程代理运行会话（--remote-agent）", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant) },
            trailing = {
                Switch(
                    checked = s.remoteAgentEnabled,
                    onCheckedChange = {
                        s.updateCliSettings(remoteAgentEnabled = it)
                        Toast.makeText(ctx, "已保存，需重启会话生效", Toast.LENGTH_SHORT).show()
                    },
                )
            },
            onClick = {
                s.updateCliSettings(remoteAgentEnabled = !s.remoteAgentEnabled)
                Toast.makeText(ctx, "已保存，需重启会话生效", Toast.LENGTH_SHORT).show()
            },
        )
        Divider()
        Item(
            title = { Text(text = "项目 ID（--project）", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
            summary = { Text(text = s.projectId.ifBlank { "默认（留空）" }, kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant) },
            onClick = { showProjectDialog = true },
        )
        Divider()
        Item(
            title = { Text(text = if (installRunning) "正在初始化 CLI 环境…" else "初始化 CLI 环境", kind = CouiTextKind.ItemTitle, color = cs.accent) },
            summary = { Text(text = "执行 agy install，配置 CLI 环境路径", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant) },
            onClick = { if (!installRunning) confirmInstall = true },
        )
    }

    if (showProjectDialog) {
        val state = rememberTextFieldState(s.projectId)
        InputDialog(
            onDismissRequest = { showProjectDialog = false },
            title = "项目 ID（--project）",
            state = state,
            placeholder = "留空则使用默认项目",
            confirmAction = CouiDialogAction(
                text = "保存",
                style = CouiButtonStyle.Primary,
                onClick = {
                    s.updateCliSettings(projectId = state.text.toString())
                    showProjectDialog = false
                    Toast.makeText(ctx, "项目 ID 已保存，需重启会话生效", Toast.LENGTH_SHORT).show()
                },
            ),
            dismissAction = CouiDialogAction(text = "取消", onClick = { showProjectDialog = false }),
        )
    }

    if (confirmInstall) {
        Dialog(
            onDismissRequest = { confirmInstall = false },
            title = "初始化 CLI 环境",
            confirmAction = CouiDialogAction(
                text = "继续执行",
                style = CouiButtonStyle.Primary,
                onClick = {
                    confirmInstall = false
                    installRunning = true
                    scope.launch {
                        val (ok, out) = withContext(Dispatchers.IO) { s.runCliInstall() }
                        installOutput = if (ok) "成功：$out" else "失败：$out"
                        installRunning = false
                    }
                },
            ),
            dismissAction = CouiDialogAction(text = "取消", onClick = { confirmInstall = false }),
        ) {
            Text(
                text = "将执行 agy install，会修改 CLI 自身的环境与 shell 配置，是否继续？",
                kind = CouiTextKind.ItemSummary,
                color = cs.onSurfaceVariant,
            )
        }
    }
}

/**
 * 插件管理子页（COUI 原生 Group + Item + InputDialog）。
 */
@Composable
fun PluginManagerPanel(s: AgySession) {
    val ctx = LocalContext.current
    val cs = CouiTheme.colorScheme
    val scope = rememberCoroutineScope()
    var items by remember { mutableStateOf<List<String>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var statusMsg by remember { mutableStateOf<String?>(null) }
    var showInstallDialog by remember { mutableStateOf(false) }
    var uninstallTarget by remember { mutableStateOf<String?>(null) }

    fun reload() {
        loading = true
        scope.launch {
            items = withContext(Dispatchers.IO) { s.pluginList() }
            loading = false
        }
    }

    LaunchedEffect(Unit) { reload() }

    Group(
        title = "插件操作",
        footer = statusMsg,
    ) {
        Item(
            title = { Text(text = "安装插件", kind = CouiTextKind.ItemTitle, color = cs.accent) },
            summary = { Text(text = "输入插件名称执行 plugin install", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant) },
            onClick = { showInstallDialog = true },
        )
        Divider()
        Item(
            title = { Text(text = "刷新插件列表", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
            onClick = { reload() },
        )
    }

    Spacer(Modifier.height(12.dp))

    Group(title = "已安装插件（${items.size}）") {
        when {
            loading -> Item(title = { Text(text = "正在加载插件列表…", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant) })
            items.isEmpty() -> Item(title = { Text(text = "暂无已安装插件", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant) })
            else -> items.forEachIndexed { idx, raw ->
                if (idx > 0) Divider()
                val pluginName = raw.split(Regex("\\s+")).firstOrNull().orEmpty().ifBlank { raw }
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(text = raw, kind = CouiTextKind.ItemTitle, color = cs.onSurface)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            text = "启用",
                            style = CouiButtonStyle.Secondary,
                            onClick = {
                                scope.launch {
                                    val (ok, msg) = withContext(Dispatchers.IO) { s.pluginAction("enable", pluginName) }
                                    statusMsg = if (ok) "已启用 $pluginName" else "启用失败：$msg"
                                    reload()
                                }
                            },
                        )
                        Button(
                            text = "禁用",
                            style = CouiButtonStyle.Secondary,
                            onClick = {
                                scope.launch {
                                    val (ok, msg) = withContext(Dispatchers.IO) { s.pluginAction("disable", pluginName) }
                                    statusMsg = if (ok) "已禁用 $pluginName" else "禁用失败：$msg"
                                    reload()
                                }
                            },
                        )
                        Button(
                            text = "卸载",
                            style = CouiButtonStyle.Secondary,
                            onClick = { uninstallTarget = pluginName },
                        )
                    }
                }
            }
        }
    }

    if (showInstallDialog) {
        val state = rememberTextFieldState("")
        InputDialog(
            onDismissRequest = { showInstallDialog = false },
            title = "安装插件",
            state = state,
            placeholder = "输入插件名（如 plugin[@marketplace]）",
            confirmAction = CouiDialogAction(
                text = "安装",
                style = CouiButtonStyle.Primary,
                onClick = {
                    val target = state.text.toString().trim()
                    showInstallDialog = false
                    if (target.isNotEmpty()) {
                        loading = true
                        scope.launch {
                            val (ok, msg) = withContext(Dispatchers.IO) { s.pluginAction("install", target) }
                            statusMsg = if (ok) "安装成功：$msg" else "安装失败：$msg"
                            reload()
                        }
                    }
                },
            ),
            dismissAction = CouiDialogAction(text = "取消", onClick = { showInstallDialog = false }),
        )
    }

    uninstallTarget?.let { target ->
        Dialog(
            onDismissRequest = { uninstallTarget = null },
            title = "卸载插件",
            confirmAction = CouiDialogAction(
                text = "确认卸载",
                style = CouiButtonStyle.Primary,
                onClick = {
                    uninstallTarget = null
                    scope.launch {
                        val (ok, msg) = withContext(Dispatchers.IO) { s.pluginAction("uninstall", target) }
                        statusMsg = if (ok) "已卸载 $target" else "卸载失败：$msg"
                        Toast.makeText(ctx, statusMsg, Toast.LENGTH_SHORT).show()
                        reload()
                    }
                },
            ),
            dismissAction = CouiDialogAction(text = "取消", onClick = { uninstallTarget = null }),
        ) {
            Text(text = "确定卸载插件「$target」吗？", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant)
        }
    }
}

/**
 * 子代理列表子页（COUI 原生 Group + Item）。
 */
@Composable
fun AgentsListPanel(s: AgySession) {
    val ctx = LocalContext.current
    val cs = CouiTheme.colorScheme
    val clipboard = LocalClipboardManager.current
    var agents by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        agents = withContext(Dispatchers.IO) { s.agentsList() }
        loading = false
    }

    Group(title = "当前子代理") {
        Item(
            title = { Text(text = s.selectedAgent.ifBlank { "默认" }, kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
            summary = { Text(text = "点击下方列表可切换子代理（新会话生效）", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant) },
            trailing = {
                if (s.selectedAgent.isNotBlank()) {
                    Button(
                        text = "恢复默认",
                        style = CouiButtonStyle.Secondary,
                        onClick = {
                            s.updateCliSettings(selectedAgent = "")
                            Toast.makeText(ctx, "已恢复默认子代理，新会话生效", Toast.LENGTH_SHORT).show()
                        },
                    )
                }
            },
        )
    }

    Spacer(Modifier.height(12.dp))

    Group(title = "可用子代理（${agents.size}）") {
        when {
            loading -> Item(title = { Text(text = "正在读取子代理列表…", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant) })
            agents.isEmpty() -> Item(title = { Text(text = "当前 CLI 未返回可用子代理", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant) })
            else -> agents.forEachIndexed { idx, (name, desc) ->
                if (idx > 0) Divider()
                val active = s.selectedAgent == name
                Item(
                    title = { Text(text = name, kind = CouiTextKind.ItemTitle, color = if (active) cs.accent else cs.onSurface) },
                    summary = if (desc.isNotBlank()) {
                        { Text(text = desc, kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant) }
                    } else null,
                    trailing = {
                        Button(
                            text = "复制",
                            style = CouiButtonStyle.Secondary,
                            onClick = {
                                clipboard.setText(AnnotatedString(name))
                                Toast.makeText(ctx, "已复制 $name", Toast.LENGTH_SHORT).show()
                            },
                        )
                    },
                    onClick = {
                        s.updateCliSettings(selectedAgent = name)
                        Toast.makeText(ctx, "已设为子代理：$name（新会话生效）", Toast.LENGTH_SHORT).show()
                    },
                )
            }
        }
    }
}

/**
 * 更新日志弹窗（COUI 原生 Dialog）。
 */
@Composable
fun ChangelogDialog(s: AgySession, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val cs = CouiTheme.colorScheme
    val clipboard = LocalClipboardManager.current
    var text by remember { mutableStateOf("正在加载更新日志…") }

    LaunchedEffect(Unit) {
        text = withContext(Dispatchers.IO) { s.changelogText() }
    }

    Dialog(
        onDismissRequest = onDismiss,
        title = "CLI 更新日志",
        confirmAction = CouiDialogAction(
            text = "复制",
            style = CouiButtonStyle.Primary,
            onClick = {
                clipboard.setText(AnnotatedString(text))
                Toast.makeText(ctx, "已复制更新日志", Toast.LENGTH_SHORT).show()
            },
        ),
        dismissAction = CouiDialogAction(text = "关闭", onClick = onDismiss),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 420.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            androidx.compose.material3.Text(
                text = text,
                color = cs.onSurface,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.5.sp,
                lineHeight = 16.sp,
            )
        }
    }
}
