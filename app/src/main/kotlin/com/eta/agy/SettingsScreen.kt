package com.eta.agy

import android.content.Intent
import android.net.Uri
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.itos.coui.button.Button
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.layout.Scaffold
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.shape.RoundedCornerShape
import com.itos.coui.theme.CouiTheme
import com.itos.coui.topappbar.TopAppBar

@Composable
fun SettingsScreen(s: AgySession, onClose: () -> Unit) {
    CouiTheme {
        val cs = CouiTheme.colorScheme
        val ctx = LocalContext.current
        var newAccount by remember { mutableStateOf<String?>(null) }
        var newMcp by remember { mutableStateOf(false) }
        var newWorkspace by remember { mutableStateOf(false) }
        androidx.compose.runtime.LaunchedEffect(Unit) {
            s.refreshRuntime()
            s.refreshAccounts()
            s.refreshExtras()
        }
        val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            uri?.let { s.importSessions(it) }
        }
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(text = "设置", kind = CouiTextKind.TopBar) },
                    navigationIcon = {
                        Text(
                            text = "返回",
                            kind = CouiTextKind.ItemValue,
                            color = cs.accent,
                            modifier = Modifier.clickable { onClose() },
                        )
                    },
                )
            },
        ) { pad ->
            if (newMcp) {
                McpDialog(
                    onCancel = { newMcp = false },
                    onConfirm = { name, url -> s.mcpAdd(name, url); newMcp = false },
                )
            }
            if (newWorkspace) {
                WorkspaceDialog(
                    onCancel = { newWorkspace = false },
                    onConfirm = { label, host -> s.addWorkspace(label, host); newWorkspace = false },
                )
            }
            newAccount?.let { initial ->
                AccountDialog(
                    initial = initial,
                    onCancel = { newAccount = null },
                    onConfirm = { name -> s.saveAsAccount(name); newAccount = null },
                )
            }
            LazyColumn(Modifier.padding(pad), contentPadding = PaddingValues(vertical = 8.dp)) {
                item {
                    SettingRow(
                        "运行时",
                        if (s.runtimeReady) "就绪 · /data/local/tmp/agy/rt" else "缺失",
                        if (s.runtimeReady) cs.onSurface else cs.accent,
                    )
                }
                item {
                    SettingRow(
                        "Root 授权",
                        if (s.suReady) "su 可用" else "未找到 su",
                        if (s.suReady) cs.onSurface else cs.accent,
                    )
                }
                item {
                    SettingRow("工作区", s.work.label, cs.onSurface) { s.nextWorkspace() }
                }
                item {
                    SettingRow("添加工作区", "自定义目录路径", cs.accent) { newWorkspace = true }
                }
                item {
                    SettingRow(
                        "宽屏自动分屏",
                        if (s.splitMode) "开启（左对话 / 右目标）" else "关闭（全屏）",
                        if (s.splitMode) cs.accent else cs.onSurfaceVariant,
                    ) { s.toggleSplitMode() }
                }
                items(s.accounts) { name ->
                    SettingRow(
                        "账号 · " + name,
                        if (name == s.account) "当前" else "点击切换",
                        if (name == s.account) cs.accent else cs.onSurfaceVariant,
                    ) { s.switchAccount(name) }
                }
                item {
                    SettingRow(
                        "悬浮窗",
                        if (AndroidSettings.canDrawOverlays(ctx)) "已开启" else "未开启（点击去授权）",
                        cs.onSurfaceVariant,
                    ) {
                        runCatching {
                            ctx.startActivity(
                                Intent(AndroidSettings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + ctx.packageName))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                    }
                }
                item {
                    SettingRow(
                        "无障碍控机",
                        if (s.a11yReady) "已开启" else "未开启（点击去授权）",
                        if (s.a11yReady) cs.onSurface else cs.accent,
                    ) {
                        runCatching {
                            ctx.startActivity(
                                Intent(AndroidSettings.ACTION_ACCESSIBILITY_SETTINGS)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                    }
                }
                item {
                    SettingRow(
                        "控机 Bridge",
                        if (s.bridgePort > 0) "127.0.0.1:${s.bridgePort}" else "启动中…",
                        if (s.bridgePort > 0) cs.onSurface else cs.onSurfaceVariant,
                    ) { s.refreshRuntime() }
                }
                item {
                    SettingRow(
                        "权限档位",
                        if (s.autoApprove) "执行（工具直接跑）" else "只读（先出计划）",
                        if (s.autoApprove) cs.accent else cs.onSurface,
                    ) { s.autoApprove = !s.autoApprove }
                }
                item { SettingRow("模型", s.model, cs.onSurfaceVariant) }
                item { SettingRow("agy 版本", s.version.ifEmpty { "读取中…" }, cs.onSurfaceVariant) }
                item {
                    SettingRow(
                        "ACP 通道",
                        s.acpState,
                        if (s.acpState == "已连接") cs.onSurface else cs.onSurfaceVariant,
                    )
                }
                item { SettingRow("额度", s.quota.ifEmpty { "读取中…" }, cs.onSurfaceVariant) }
                items(s.mcpServers) { mcp ->
                    SettingRow("MCP · " + mcp, "点击移除", cs.onSurfaceVariant) {
                        s.mcpRemove(mcp); s.refreshExtras()
                    }
                }
                item {
                    SettingRow("添加 MCP 服务", "点一下填名称与地址", cs.accent) { newMcp = true }
                }
                item {
                    SettingRow(
                        "MCP 服务",
                        s.mcpCount.ifEmpty { "读取中…" },
                        cs.onSurfaceVariant,
                    ) { s.refreshExtras() }
                }
                item {
                    SettingRow(
                        "插件",
                        s.pluginCount.ifEmpty { "读取中…" },
                        cs.onSurfaceVariant,
                    ) { s.refreshExtras() }
                }
                item {
                    SettingRow("压缩当前会话", "点一下让 agy 压缩上下文", cs.onSurfaceVariant) { s.compactCurrent() }
                }
                item {
                    SettingRow("清理服务端会话", "关掉不属于本机的会话", cs.onSurfaceVariant) { s.cleanServerSessions() }
                }

                item {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Button(
                                text = if (s.initializing) "正在重建…" else "重新初始化运行时",
                                onClick = { s.initRuntime() },
                                enabled = !s.initializing,
                                style = CouiButtonStyle.Primary,
                            )
                            Spacer(Modifier.width(12.dp))
                            Button(text = "新对话", onClick = { s.newSession() })
                        }
                        Spacer(Modifier.height(8.dp))
                        Row {
                            Button(text = "导出", onClick = { s.exportSessions() })
                            Spacer(Modifier.width(10.dp))
                            Button(text = "导入", onClick = { importLauncher.launch("application/json") })
                            Spacer(Modifier.width(10.dp))
                            Button(
                                text = if (s.initializing) "处理中…" else "检查更新",
                                onClick = { s.updateRuntime() },
                                enabled = !s.initializing,
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Button(text = "保存当前凭据为账号…", onClick = { newAccount = "" })
                        Spacer(Modifier.height(8.dp))
                        Button(
                            text = "下载最新运行时",
                            onClick = { s.downloadRuntime() },
                            enabled = !s.initializing,
                        )
                        if (s.initLog.isNotEmpty()) {
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = s.initLog,
                                kind = CouiTextKind.GroupFooter,
                                color = cs.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "运行时是自带的 agy + glibc + bash，约 310 MB；重建会用同盘的硬链接快照，" +
                                "不额外占空间。换机后需要先恢复 /data/local/tmp/agy/vendor。",
                            kind = CouiTextKind.GroupFooter,
                            color = cs.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingRow(
    title: String,
    value: String,
    valueColor: Color,
    onClick: (() -> Unit)? = null,
) {
    val cs = CouiTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .let { if (onClick != null) it.clickable { onClick() } else it }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = title, kind = CouiTextKind.ItemTitle, color = cs.onSurface)
        Spacer(Modifier.weight(1f))
        Text(text = value, kind = CouiTextKind.ItemValue, color = valueColor)
    }
}

@Composable
private fun AccountDialog(initial: String, onCancel: () -> Unit, onConfirm: (String) -> Unit) {
    val cs = CouiTheme.colorScheme
    var value by remember { mutableStateOf(initial) }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(text = "把当前凭据另存为一个账号", kind = CouiTextKind.ItemTitle, color = cs.onSurface)
        Spacer(Modifier.height(8.dp))
        BasicTextField(
            value = value,
            onValueChange = { value = it },
            singleLine = true,
            textStyle = TextStyle(fontSize = 15.sp, color = cs.onSurface),
            cursorBrush = SolidColor(cs.accent),
            modifier = Modifier
                .fillMaxWidth()
                .background(cs.surface.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp),
        )
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth()) {
            Spacer(Modifier.weight(1f))
            Button(text = "取消", onClick = onCancel)
            Spacer(Modifier.width(10.dp))
            Button(
                text = "保存",
                onClick = { if (value.isNotBlank()) onConfirm(value.trim()) else onCancel() },
                style = CouiButtonStyle.Primary,
            )
        }
    }
}

@Composable
private fun McpDialog(onCancel: () -> Unit, onConfirm: (String, String) -> Unit) {
    val cs = CouiTheme.colorScheme
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(text = "添加 MCP 服务", kind = CouiTextKind.ItemTitle, color = cs.onSurface)
        Spacer(Modifier.height(8.dp))
        BasicTextField(
            value = name,
            onValueChange = { name = it },
            singleLine = true,
            textStyle = TextStyle(fontSize = 15.sp, color = cs.onSurface),
            cursorBrush = SolidColor(cs.accent),
            modifier = Modifier
                .fillMaxWidth()
                .background(cs.surface.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            decorationBox = { inner ->
                if (name.isEmpty()) Text(text = "名称", kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
                inner()
            },
        )
        Spacer(Modifier.height(8.dp))
        BasicTextField(
            value = url,
            onValueChange = { url = it },
            singleLine = true,
            textStyle = TextStyle(fontSize = 15.sp, color = cs.onSurface),
            cursorBrush = SolidColor(cs.accent),
            modifier = Modifier
                .fillMaxWidth()
                .background(cs.surface.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            decorationBox = { inner ->
                if (url.isEmpty()) Text(text = "https://… 或 stdio 命令", kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
                inner()
            },
        )
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth()) {
            Spacer(Modifier.weight(1f))
            Button(text = "取消", onClick = onCancel)
            Spacer(Modifier.width(10.dp))
            Button(
                text = "添加",
                onClick = {
                    if (name.isNotBlank() && url.isNotBlank()) onConfirm(name.trim(), url.trim()) else onCancel()
                },
                style = CouiButtonStyle.Primary,
            )
        }
    }
}

@Composable
private fun WorkspaceDialog(onCancel: () -> Unit, onConfirm: (String, String) -> Unit) {
    val cs = CouiTheme.colorScheme
    var label by remember { mutableStateOf("") }
    var host by remember { mutableStateOf("/data/local/tmp/eta/") }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(text = "添加自定义工作区", kind = CouiTextKind.ItemTitle, color = cs.onSurface)
        Spacer(Modifier.height(8.dp))
        BasicTextField(
            value = label,
            onValueChange = { label = it },
            singleLine = true,
            textStyle = TextStyle(fontSize = 15.sp, color = cs.onSurface),
            cursorBrush = SolidColor(cs.accent),
            modifier = Modifier
                .fillMaxWidth()
                .background(cs.surface.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            decorationBox = { inner ->
                if (label.isEmpty()) Text(text = "显示名称", kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
                inner()
            },
        )
        Spacer(Modifier.height(8.dp))
        BasicTextField(
            value = host,
            onValueChange = { host = it },
            singleLine = true,
            textStyle = TextStyle(fontSize = 15.sp, color = cs.onSurface),
            cursorBrush = SolidColor(cs.accent),
            modifier = Modifier
                .fillMaxWidth()
                .background(cs.surface.copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            decorationBox = { inner ->
                if (host.isEmpty()) Text(text = "绝对路径，例如 /sdcard/Download", kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
                inner()
            },
        )
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth()) {
            Spacer(Modifier.weight(1f))
            Button(text = "取消", onClick = onCancel)
            Spacer(Modifier.width(10.dp))
            Button(
                text = "添加",
                onClick = {
                    if (label.isNotBlank() && host.isNotBlank()) onConfirm(label.trim(), host.trim()) else onCancel()
                },
                style = CouiButtonStyle.Primary,
            )
        }
    }
}
