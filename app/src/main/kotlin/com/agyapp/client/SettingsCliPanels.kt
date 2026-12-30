package com.agyapp.client

import android.widget.Toast
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.graphics.Color
import com.itos.coui.button.CouiButtonColors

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
    var repairing by remember { mutableStateOf(false) }
    var busyPlugin by remember { mutableStateOf<String?>(null) }
    var statusMsg by remember { mutableStateOf<String?>(null) }
    var showInstallDialog by remember { mutableStateOf(false) }
    var pendingZipInstall by remember { mutableStateOf<Pair<String, ByteArray>?>(null) }
    var detailTarget by remember { mutableStateOf<PluginEntry?>(null) }
    var uninstallTarget by remember { mutableStateOf<String?>(null) }
    var authPlugin by remember { mutableStateOf<String?>(null) }
    val authVisible = remember { mutableStateOf(false) }

    fun toast(msg: String) {
        Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
    }

    fun reload(showToast: Boolean = false) {
        loading = true
        scope.launch {
            val parsed = withContext(Dispatchers.IO) { parsePluginLines(s.pluginList()) }
            entries = parsed
            loading = false
            // 同步更新详情弹窗里的状态，避免启用/停用后弹窗显示旧值
            detailTarget = detailTarget?.let { cur -> parsed.firstOrNull { it.name == cur.name } }
            if (showToast) toast("已刷新：共 ${parsed.size} 个插件")
        }
    }

    fun togglePlugin(plugin: PluginEntry, enable: Boolean) {
        if (busyPlugin != null) return
        busyPlugin = plugin.name
        val action = if (enable) "enable" else "disable"
        scope.launch {
            val (ok, msg) = withContext(Dispatchers.IO) { s.pluginAction(action, plugin.name) }
            busyPlugin = null
            if (ok) {
                toast(if (enable) "已启用 ${plugin.displayName}" else "已停用 ${plugin.displayName}")
            } else {
                val label = if (enable) "启用" else "停用"
                statusMsg = "${label}失败：$msg"
                toast("${label}失败：$msg")
            }
            reload()
        }
    }

    fun repairNetwork(singlePlugin: String? = null) {
        if (repairing) return
        repairing = true
        statusMsg = if (singlePlugin == null) "正在修复插件网络…" else "正在修复 $singlePlugin 网络…"
        scope.launch {
            val resultText = withContext(Dispatchers.IO) {
                runCatching {
                    val appCtx = AppCtx.get() ?: ctx.applicationContext
                    val dns = PluginNet.writeResolvConf(appCtx)
                    val dnsLine = dns.lineSequence()
                        .firstOrNull { it.startsWith("nameserver") }
                        ?.removePrefix("nameserver ")
                        ?.trim()
                        .orEmpty()
                        .ifBlank { "默认" }
                    if (singlePlugin != null) {
                        val patched = PluginNet.patchPlugin(appCtx, singlePlugin)
                        PluginHealthCheck.invalidate(singlePlugin)
                        if (patched) "已修补 $singlePlugin 网络路径；DNS=$dnsLine"
                        else "DNS 已重写（$dnsLine），二进制无需改动"
                    } else {
                        val n = PluginNet.patchAllInstalled(appCtx)
                        "已修复 $n 个二进制；DNS=$dnsLine"
                    }
                }.getOrElse { "修复失败：${it.message}" }
            }
            repairing = false
            statusMsg = resultText
            toast(resultText)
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
            toast("读取文件失败")
        } else {
            pendingZipInstall = name to bytes
        }
    }

    Group(
        title = "插件操作",
        footer = statusMsg,
    ) {
        Item(
            title = { Text(text = "按名称安装", kind = CouiTextKind.ItemTitle, color = cs.accent) },
            summary = { Text(text = "输入插件名（如 plugin@marketplace）", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant) },
            onClick = { showInstallDialog = true },
        )
        Divider()
        Item(
            title = { Text(text = "从本地安装（.zip）", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
            summary = { Text(text = "选择本地插件包，由运行时校验后安装", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant) },
            onClick = { zipPicker.launch("application/zip") },
        )
        Divider()
        Item(
            title = {
                Text(
                    text = if (repairing) "正在修复插件网络…" else "修复插件网络",
                    kind = CouiTextKind.ItemTitle,
                    color = if (repairing) cs.onSurfaceVariant else cs.accent,
                )
            },
            summary = { Text(text = "修补插件二进制的 resolv.conf 并重写 DNS（登录报错时使用）", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant) },
            onClick = { if (!repairing) repairNetwork() },
        )
    }

    Spacer(Modifier.height(12.dp))

    val enabledCount = entries.count { it.enabled }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = if (entries.isEmpty()) "已安装插件（0）" else "已安装插件（$enabledCount / ${entries.size} 已启用）",
            kind = CouiTextKind.GroupTitle,
            color = cs.onSurfaceVariant,
        )
        Text(
            text = if (loading) "刷新中…" else "刷新",
            kind = CouiTextKind.ItemValue,
            color = if (loading) cs.onSurfaceVariant else cs.accent,
            modifier = Modifier.clickable(enabled = !loading) { reload(showToast = true) },
        )
    }
    Group(
        footer = if (entries.isNotEmpty()) "开关控制启用/停用；点击插件查看详情、授权或卸载" else null,
    ) {
        when {
            loading && entries.isEmpty() -> Item(title = { Text(text = "正在加载插件列表…", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant) })
            entries.isEmpty() -> Item(title = { Text(text = "暂无已安装插件", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant) })
            else -> entries.forEachIndexed { idx, plugin ->
                if (idx > 0) Divider()
                val isBusy = busyPlugin == plugin.name
                val meta = listOfNotNull(
                    if (!plugin.enabled) "已停用" else null,
                    plugin.version.takeIf { it.isNotBlank() }?.let { "v$it" },
                    plugin.source.takeIf { it.isNotBlank() },
                    plugin.description.takeIf { it.isNotBlank() },
                ).joinToString(" · ")
                Item(
                    title = {
                        Text(
                            text = plugin.displayName,
                            kind = CouiTextKind.ItemTitle,
                            color = if (plugin.enabled) cs.onSurface else cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    summary = {
                        Text(
                            text = meta.ifBlank { "来源未知" },
                            kind = CouiTextKind.ItemSummary,
                            color = if (plugin.enabled) cs.onSurfaceVariant else CouiDestructive,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    trailing = {
                        Switch(
                            checked = plugin.enabled,
                            enabled = !isBusy,
                            onCheckedChange = { checked -> togglePlugin(plugin, checked) },
                        )
                    },
                    onClick = { detailTarget = plugin },
                )
            }
        }
    }

    if (showInstallDialog) {
        val state = rememberTextFieldState("")
        InputDialog(
            onDismissRequest = { showInstallDialog = false },
            title = "按名称安装插件",
            state = state,
            placeholder = "输入插件名（如 plugin@marketplace）",
            confirmAction = CouiDialogAction(
                text = "安装",
                style = CouiButtonStyle.Primary,
                onClick = {
                    val target = state.text.toString().trim()
                    showInstallDialog = false
                    if (target.isNotEmpty()) {
                        loading = true
                        statusMsg = "正在安装 $target…"
                        scope.launch {
                            val (ok, msg) = withContext(Dispatchers.IO) { s.pluginAction("install", target) }
                            val result = if (ok) "安装成功：$msg" else "安装失败：$msg"
                            statusMsg = result
                            toast(result)
                            reload()
                        }
                    }
                },
            ),
            dismissAction = CouiDialogAction(text = "取消", onClick = { showInstallDialog = false }),
        )
    }

    detailTarget?.let { plugin ->
        val isRemote = remember(plugin.name) { McpPluginBridge.isRemoteMcp(plugin.name) }
        val isBusy = busyPlugin == plugin.name
        Dialog(
            onDismissRequest = { detailTarget = null },
            title = plugin.displayName,
            confirmAction = CouiDialogAction(
                text = "关闭",
                style = CouiButtonStyle.Primary,
                onClick = { detailTarget = null },
            ),
        ) {
            SettingsDialogBody {
                Group(title = "插件信息") {
                    Item(
                        title = { Text(text = plugin.name, kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
                        summary = {
                            val info = listOfNotNull(
                                plugin.version.takeIf { it.isNotBlank() }?.let { "版本 v$it" },
                                plugin.source.takeIf { it.isNotBlank() }?.let { "来源 $it" },
                                plugin.description.takeIf { it.isNotBlank() },
                            ).joinToString(" · ")
                            Text(
                                text = info.ifBlank { "无额外元数据" },
                                kind = CouiTextKind.ItemSummary,
                                color = cs.onSurfaceVariant,
                            )
                        },
                    )
                }
                Group(title = "管理") {
                    Item(
                        title = { Text(text = "启用此插件", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
                        summary = {
                            Text(
                                text = if (plugin.enabled) "已启用，新会话可用" else "已停用，点击开关重新启用",
                                kind = CouiTextKind.ItemSummary,
                                color = if (plugin.enabled) cs.onSurfaceVariant else CouiDestructive,
                            )
                        },
                        trailing = {
                            Switch(
                                checked = plugin.enabled,
                                enabled = !isBusy,
                                onCheckedChange = { checked -> togglePlugin(plugin, checked) },
                            )
                        },
                        onClick = { if (!isBusy) togglePlugin(plugin, !plugin.enabled) },
                    )
                    Divider()
                    Item(
                        title = { Text(text = "授权与登录状态", kind = CouiTextKind.ItemTitle, color = cs.accent) },
                        summary = {
                            Text(
                                text = if (isRemote) "远程 MCP 插件，首次在对话中调用时会自动发起登录"
                                else "打开授权弹层，查看状态或执行 OAuth 登录",
                                kind = CouiTextKind.ItemSummary,
                                color = cs.onSurfaceVariant,
                            )
                        },
                        onClick = {
                            if (isRemote) {
                                toast("${plugin.displayName} 已接入，首次在对话中调用时会自动登录")
                            } else {
                                detailTarget = null
                                authPlugin = plugin.name
                                authVisible.value = true
                            }
                        },
                    )
                    Divider()
                    Item(
                        title = {
                            Text(
                                text = if (repairing) "正在修复网络…" else "修复此插件网络",
                                kind = CouiTextKind.ItemTitle,
                                color = if (repairing) cs.onSurfaceVariant else cs.onSurface,
                            )
                        },
                        summary = { Text(text = "仅修补该插件的 resolv.conf 与 DNS 配置", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant) },
                        onClick = { if (!repairing) repairNetwork(plugin.name) },
                    )
                    Divider()
                    Item(
                        title = { Text(text = "卸载插件", kind = CouiTextKind.ItemTitle, color = CouiDestructive) },
                        summary = { Text(text = "从运行时移除此插件", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant) },
                        onClick = {
                            val name = plugin.name
                            detailTarget = null
                            uninstallTarget = name
                        },
                    )
                }
            }
        }
    }

    uninstallTarget?.let { target ->
        Dialog(
            onDismissRequest = { uninstallTarget = null },
            title = "卸载插件",
            confirmAction = dangerAction(text = "确认卸载") {
                uninstallTarget = null
                scope.launch {
                    val (ok, msg) = withContext(Dispatchers.IO) { s.pluginAction("uninstall", target) }
                    val result = if (ok) "已卸载 $target" else "卸载失败：$msg"
                    statusMsg = result
                    toast(result)
                    reload()
                }
            },
            dismissAction = CouiDialogAction(text = "取消", onClick = { uninstallTarget = null }),
        ) {
            Text(text = "确定卸载插件「$target」吗？", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant)
        }
    }

    pendingZipInstall?.let { (zipName, zipBytes) ->
        Dialog(
            onDismissRequest = { pendingZipInstall = null },
            title = "安全确认",
            confirmAction = CouiDialogAction(
                text = "继续安装",
                style = CouiButtonStyle.Primary,
                onClick = {
                    pendingZipInstall = null
                    statusMsg = "正在安装 $zipName…"
                    s.installPluginZip(zipName, { zipBytes }) { msg ->
                        statusMsg = msg
                        toast(msg)
                        reload()
                    }
                },
            ),
            dismissAction = CouiDialogAction(text = "取消", onClick = { pendingZipInstall = null }),
        ) {
            Text(
                text = "即将安装本地插件包「$zipName」（${zipBytes.size / 1024} KB）。\n请仅安装你信任来源的插件，不明插件可能包含可执行脚本或读取工作区文件。",
                kind = CouiTextKind.ItemSummary,
                color = cs.onSurfaceVariant,
            )
        }
    }

    authPlugin?.let { name ->
        PluginAuthSheet(
            pluginName = name,
            proxyUrl = s.proxyUrl,
            visibleState = authVisible,
            onDismiss = { authVisible.value = false; reload() },
            onFinished = { msg -> toast(msg); reload() },
        )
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
