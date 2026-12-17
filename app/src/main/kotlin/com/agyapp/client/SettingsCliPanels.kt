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
import androidx.compose.runtime.mutableStateListOf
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
import androidx.compose.ui.text.style.TextOverflow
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
        footer = "修改项目 ID 或 Remote Agent 后需重启会话生效",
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

}

/**
 * 插件管理子页（COUI 原生 Group + Item + InputDialog）。
 */
@Composable
fun PluginManagerPanel(s: AgySession) {
    val ctx = LocalContext.current
    val cs = CouiTheme.colorScheme
    val scope = rememberCoroutineScope()
    var entries by remember { mutableStateOf<List<PluginEntry>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var statusMsg by remember { mutableStateOf<String?>(null) }
    var showInstallDialog by remember { mutableStateOf(false) }
    var uninstallTarget by remember { mutableStateOf<String?>(null) }

    fun reload() {
        loading = true
        scope.launch {
            val parsed = withContext(Dispatchers.IO) { parsePluginLines(s.pluginList()) }
            entries = parsed
            loading = false
        }
    }

    LaunchedEffect(Unit) { reload() }

    // B：从本地 zip 装插件——选文件 → 复制进 files/plugins/inbox → 调 plugin install
    val zipPicker = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.GetContent(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        statusMsg = "正在安装…"
        val name = runCatching {
            ctx.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull() ?: "plugin.zip"
        val bytes = runCatching { ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
        if (bytes == null) {
            statusMsg = "读取文件失败"
        } else {
            s.installPluginZip(name, { bytes }) { msg -> statusMsg = msg; reload() }
        }
    }

    Group(
        title = "插件操作",
        footer = statusMsg,
    ) {
        Item(
            title = { Text(text = "安装插件", kind = CouiTextKind.ItemTitle, color = cs.accent) },
            summary = { Text(text = "输入插件名，或从本地 zip 包安装", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant) },
            onClick = { showInstallDialog = true },
        )
        Divider()
        Item(
            title = { Text(text = "从文件安装（.zip）", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
            summary = { Text(text = "选本地插件包，交给运行时校验并安装", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant) },
            onClick = { zipPicker.launch("application/zip") },
        )
        Divider()
        Item(
            title = { Text(text = "刷新插件列表", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
            onClick = { reload() },
        )
        Divider()
        Item(
            title = { Text(text = "修复插件网络", kind = CouiTextKind.ItemTitle, color = cs.accent) },
            summary = { Text(text = "给已装插件的二进制打 resolv.conf 补丁并重写 DNS（登录报错时点一下）", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant) },
            onClick = {
                statusMsg = "正在修复…"
                kotlin.concurrent.thread {
                    val (dns, n) = runCatching {
                        val ctx = AppCtx.get()
                        val d = if (ctx != null) PluginNet.writeResolvConf(ctx) else ""
                        val cnt = if (ctx != null) PluginNet.patchAllInstalled(ctx) else 0
                        d to cnt
                    }.getOrDefault("" to 0)
                    val dnsLine = dns.lineSequence().firstOrNull { it.startsWith("nameserver") }?.removePrefix("nameserver ")?.trim().orEmpty()
                    statusMsg = "已修复 $n 个二进制；DNS=${dnsLine.ifBlank { "默认" }}"
                }
            },
        )
    }

    Spacer(Modifier.height(12.dp))

    Group(title = "已安装插件（${entries.size}）", footer = if (entries.isNotEmpty()) "开关直接映射运行时的 enable / disable" else null) {
        when {
            loading -> Item(title = { Text(text = "正在加载插件列表…", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant) })
            entries.isEmpty() -> Item(title = { Text(text = "暂无已安装插件", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant) })
            else -> entries.forEachIndexed { idx, plugin ->
                if (idx > 0) Divider()
                Item(
                    title = {
                        Text(
                            text = plugin.displayName,
                            kind = CouiTextKind.ItemTitle,
                            color = cs.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    summary = {
                        val meta = listOfNotNull(
                            plugin.version.takeIf { it.isNotBlank() }?.let { "v$it" },
                            plugin.source.takeIf { it.isNotBlank() },
                            plugin.description.takeIf { it.isNotBlank() },
                        ).joinToString(" · ")
                        Text(
                            text = meta.ifBlank { "来源未知" },
                            kind = CouiTextKind.ItemSummary,
                            color = cs.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    trailing = {
                        Button(
                            text = "卸载",
                            style = CouiButtonStyle.Secondary,
                            onClick = { uninstallTarget = plugin.name },
                        )
                    },
                    onClick = {
                        scope.launch {
                            val (ok, msg) = withContext(Dispatchers.IO) { s.pluginAction("disable", plugin.name) }
                            statusMsg = if (ok) "已停用 ${plugin.name}" else "停用失败：$msg"
                            reload()
                        }
                    },
                )
            }
        }
    }

    if (showInstallDialog) {
        val state = rememberTextFieldState("")
        var isZip by remember { mutableStateOf(false) }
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
 *
 * 数据不是来自 `antigravity agents`（实测该命令不输出内容、还会让界面一直转圈），
 * 而是直接扫描 CLI 的 agents/<name>.md 定义（见 [SubagentStore]）。
 */
@Composable
fun AgentsListPanel(s: AgySession) {
    val ctx = LocalContext.current
    val cs = CouiTheme.colorScheme
    var agents by remember { mutableStateOf<List<SubagentDef>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var refreshNonce by remember { mutableStateOf(0) }
    var creating by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<SubagentDef?>(null) }
    var importable by remember { mutableStateOf<List<SubagentDef>>(emptyList()) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(refreshNonce) {
        loading = true
        loadError = null
        val r = withContext(Dispatchers.IO) {
            runCatching {
                val host = s.workspaces.getOrNull(s.workIndex)?.host
                SubagentStore.list(ctx, host)
            }
        }
        loading = false
        r.onSuccess { agents = it }
        r.onFailure { loadError = it.message ?: "读取失败" }
    }

    Group(
        title = "当前子代理",
        footer = if (s.selectedAgent.isNotBlank()) "新会话生效" else null,
    ) {
        Item(
            title = {
                Text(
                    text = s.selectedAgent.ifBlank { "默认主代理" },
                    kind = CouiTextKind.ItemTitle,
                    color = cs.onSurface,
                )
            },
            summary = {
                Text(
                    text = if (s.selectedAgent.isBlank()) {
                        "未指定子代理，新会话将使用内置主代理"
                    } else {
                        "已指定子代理，切换后将在新会话中生效"
                    },
                    kind = CouiTextKind.ItemSummary,
                    color = cs.onSurfaceVariant,
                )
            },
            trailing = {
                if (s.selectedAgent.isNotBlank()) {
                    Button(
                        text = "恢复默认",
                        style = CouiButtonStyle.Secondary,
                        onClick = {
                            s.updateCliSettings(selectedAgent = "")
                            Toast.makeText(ctx, "已恢复默认主代理，新会话生效", Toast.LENGTH_SHORT).show()
                        },
                    )
                }
            },
        )
    }

    Spacer(Modifier.height(12.dp))

    Group(
        title = "可用子代理（${agents.size}）",
        headerActions = {
            Button(
                text = if (loading) "读取中…" else "刷新",
                style = CouiButtonStyle.Secondary,
                enabled = !loading,
                onClick = { refreshNonce++ },
            )
        },
        footer = loadError?.let { "读取失败：$it（点右上角刷新重试）" },
    ) {
        when {
            loading -> Item(
                title = { Text(text = "正在读取子代理列表…", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant) },
            )
            agents.isEmpty() -> Item(
                title = { Text(text = "暂无自定义子代理", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
                summary = {
                    Text(
                        text = "还没有可用的自定义子代理，对话将默认使用内置主代理。可以点下方「新建子代理」创建一个。",
                        kind = CouiTextKind.ItemSummary,
                        color = cs.onSurfaceVariant,
                    )
                },
                onClick = { creating = true },
            )
            else -> agents.forEachIndexed { idx, def ->
                if (idx > 0) Divider()
                val active = s.selectedAgent == def.name
                Item(
                    title = {
                        Text(
                            text = if (active) "✓ ${def.name}" else def.name,
                            kind = CouiTextKind.ItemTitle,
                            color = cs.onSurface,
                        )
                    },
                    summary = if (def.description.isNotBlank() || def.tools.isNotEmpty()) {
                        {
                            Column {
                                if (def.description.isNotBlank()) {
                                    Text(text = def.description, kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant)
                                }
                                if (def.tools.isNotEmpty()) {
                                    Text(
                                        text = "工具：${def.tools.joinToString(" · ")}",
                                        kind = CouiTextKind.GroupFooter,
                                        color = cs.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    } else null,
                    trailing = {
                        if (active) {
                            Text(text = "当前", kind = CouiTextKind.ItemValue, color = cs.accent)
                        }
                    },
                    onClick = {
                        s.updateCliSettings(selectedAgent = def.name)
                        Toast.makeText(ctx, "已设为子代理：${def.name}（新会话生效）", Toast.LENGTH_SHORT).show()
                    },
                )
            }
        }
        if (agents.isNotEmpty()) {
            Divider()
            Item(
                title = { Text(text = "移除子代理…", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
                onClick = { deleting = agents.firstOrNull() },
            )
        }
    }

    Spacer(Modifier.height(12.dp))

    Group(title = "管理与导入") {
        Item(
            title = { Text(text = "新建子代理", kind = CouiTextKind.ItemTitle, color = cs.accent) },
            summary = { Text(text = "填写名称、描述、工具与系统提示词，保存为 agents/<name>.md", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant) },
            onClick = { creating = true },
        )
        Divider()
        Item(
            title = { Text(text = "从 Claude Code 导入", kind = CouiTextKind.ItemTitle, color = cs.accent) },
            summary = {
                Text(
                    text = if (importable.isEmpty()) "扫描 ~/.claude/agents/*.md（暂时没有找到）"
                    else "发现 ${importable.size} 个子代理，点击导入",
                    kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant,
                )
            },
            onClick = {
                scope.launch {
                    val found = withContext(Dispatchers.IO) { SubagentStore.importableFromClaude() }
                    importable = found
                    if (found.isEmpty()) {
                        Toast.makeText(ctx, "没有找到 ~/.claude/agents/*.md", Toast.LENGTH_SHORT).show()
                    } else {
                        var ok = 0
                        withContext(Dispatchers.IO) {
                            found.forEach { d ->
                                if (SubagentStore.save(d.name, d.description, SubagentStore.mapClaudeTools(d.tools), d.body)) ok++
                            }
                        }
                        Toast.makeText(ctx, "已导入 $ok 个子代理", Toast.LENGTH_SHORT).show()
                        refreshNonce++
                    }
                }
            },
        )
    }

    if (creating) {
        AddSubagentDialog(
            onDismiss = { creating = false },
            onSave = { name, desc, tools, body ->
                scope.launch {
                    val ok = withContext(Dispatchers.IO) { SubagentStore.save(name, desc, tools, body) }
                    creating = false
                    Toast.makeText(ctx, if (ok) "已保存子代理：$name" else "保存失败", Toast.LENGTH_SHORT).show()
                    if (ok) refreshNonce++
                }
            },
        )
    }

    deleting?.let { target ->
        Dialog(
            onDismissRequest = { deleting = null },
            title = "移除子代理",
            dismissAction = CouiDialogAction("取消", onClick = { deleting = null }),
            confirmAction = CouiDialogAction(
                text = "移除",
                style = CouiButtonStyle.Primary,
                onClick = {
                    val d = target
                    deleting = null
                    scope.launch {
                        if (d != null) withContext(Dispatchers.IO) { SubagentStore.delete(d) }
                        if (s.selectedAgent == d?.name) s.updateCliSettings(selectedAgent = "")
                        Toast.makeText(ctx, "已移除 ${d?.name ?: ""}", Toast.LENGTH_SHORT).show()
                        refreshNonce++
                    }
                },
            ),
        ) {
            Text(
                text = "确定删除子代理「${target.name}」的定义文件吗？删除后需要重新创建才能使用。",
                kind = CouiTextKind.ItemSummary,
                color = cs.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
        }
    }
}

/** 新建子代理的 COUI 对话框：名称、描述、工具多选、系统提示词。 */
@Composable
private fun AddSubagentDialog(
    onDismiss: () -> Unit,
    onSave: (name: String, desc: String, tools: List<String>, body: String) -> Unit,
) {
    val cs = CouiTheme.colorScheme
    var name by remember { mutableStateOf("") }
    var desc by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    val tools = remember { mutableStateListOf<String>() }
    val allTools = remember { SubagentStore.allTools() }

    Dialog(
        onDismissRequest = onDismiss,
        title = "新建子代理",
        dismissAction = CouiDialogAction("取消", onClick = onDismiss),
        confirmAction = CouiDialogAction(
            text = "保存",
            style = CouiButtonStyle.Primary,
            enabled = name.isNotBlank(),
            onClick = { onSave(name.trim(), desc.trim(), tools.toList(), body) },
        ),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 420.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            com.itos.coui.textfield.TextField(value = name, onValueChange = { name = it }, placeholder = "名称（如 code-reviewer）")
            com.itos.coui.textfield.TextField(value = desc, onValueChange = { desc = it }, placeholder = "描述（什么时候用这个子代理）")
            Text(text = "可用工具（可多选）", kind = CouiTextKind.ItemTitle, color = cs.onSurface)
            allTools.forEach { t ->
                Item(
                    title = { Text(text = t, kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
                    trailing = {
                        Switch(
                            checked = tools.contains(t),
                            onCheckedChange = { on -> if (on) tools.add(t) else tools.remove(t) },
                        )
                    },
                    onClick = { if (tools.contains(t)) tools.remove(t) else tools.add(t) },
                )
            }
            com.itos.coui.textfield.TextField(
                value = body,
                onValueChange = { body = it },
                placeholder = "系统提示词（这个子代理的角色与做事方式）",
                modifier = Modifier.fillMaxWidth().height(120.dp),
            )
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
