package com.eta.agy

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.itos.coui.button.Button
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.Dialog
import com.itos.coui.dialog.InputDialog
import com.itos.coui.layout.Divider
import com.itos.coui.layout.Group
import com.itos.coui.layout.Item
import com.itos.coui.layout.Scaffold
import com.itos.coui.switch.Switch
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme
import com.itos.coui.topappbar.TopAppBar

@Composable
fun SettingsScreen(s: AgySession, onClose: () -> Unit) {
    val dark = s.resolveDarkTheme(isSystemInDarkTheme())
    val view = LocalView.current
    SideEffect {
        val window = (view.context as? Activity)?.window ?: return@SideEffect
        val ctrl = WindowCompat.getInsetsController(window, view)
        ctrl.isAppearanceLightStatusBars = !dark
        ctrl.isAppearanceLightNavigationBars = !dark
    }
    CouiTheme(darkTheme = dark) {
        val cs = CouiTheme.colorScheme
        val ctx = LocalContext.current
        var newAccount by remember { mutableStateOf(false) }
        var newMcp by remember { mutableStateOf(false) }
        var newWorkspace by remember { mutableStateOf(false) }

        LaunchedEffect(Unit) {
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
            LazyColumn(
                modifier = Modifier.padding(pad),
                contentPadding = PaddingValues(bottom = 28.dp),
            ) {
                item {
                    Group(title = "控机与权限") {
                        SettingItem(
                            title = "无障碍控机",
                            value = if (s.a11yReady) "已开启" else "未开启（去授权）",
                            valueColor = if (s.a11yReady) cs.onSurfaceVariant else cs.accent,
                            onClick = {
                                runCatching {
                                    ctx.startActivity(
                                        Intent(AndroidSettings.ACTION_ACCESSIBILITY_SETTINGS)
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                    )
                                }
                            },
                        )
                        Divider()
                        SettingItem(
                            title = "悬浮窗权限",
                            value = if (AndroidSettings.canDrawOverlays(ctx)) "已开启" else "未开启（去授权）",
                            valueColor = if (AndroidSettings.canDrawOverlays(ctx)) cs.onSurfaceVariant else cs.accent,
                            onClick = {
                                runCatching {
                                    ctx.startActivity(
                                        Intent(AndroidSettings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + ctx.packageName))
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                    )
                                }
                            },
                        )
                        Divider()
                        SettingItem(
                            title = "控机 Bridge",
                            value = if (s.bridgePort > 0) "127.0.0.1:${s.bridgePort}" else "启动中…",
                            valueColor = cs.onSurfaceVariant,
                            onClick = { s.refreshRuntime() },
                        )
                        Divider()
                        Item(
                            title = { Text(text = "宽屏自动分屏", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
                            summary = { Text(text = "折叠屏内屏打开应用时自动分屏到右侧", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant) },
                            trailing = {
                                Switch(
                                    checked = s.splitMode,
                                    onCheckedChange = { s.toggleSplitMode() },
                                )
                            },
                            onClick = { s.toggleSplitMode() },
                        )
                        Divider()
                        Item(
                            title = { Text(text = "自动批准工具", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
                            summary = {
                                Text(
                                    text = if (s.autoApprove) "工具直接执行（仍受金融安全红线拦截）" else "每次工具调用前弹窗审批",
                                    kind = CouiTextKind.ItemSummary,
                                    color = cs.onSurfaceVariant,
                                )
                            },
                            trailing = {
                                Switch(
                                    checked = s.autoApprove,
                                    onCheckedChange = { s.autoApprove = it },
                                )
                            },
                            onClick = { s.autoApprove = !s.autoApprove },
                        )
                        Divider()
                        Item(
                            title = { Text(text = "操作录制（flow 脚本）", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
                            summary = {
                                Text(
                                    text = if (s.recordingFlow) "正在录制点击步骤，切回关闭即保存" else "手动点一遍流程，自动生成可复用控机脚本",
                                    kind = CouiTextKind.ItemSummary,
                                    color = cs.onSurfaceVariant,
                                )
                            },
                            trailing = {
                                Switch(
                                    checked = s.recordingFlow,
                                    onCheckedChange = { s.toggleRecording() },
                                )
                            },
                            onClick = { s.toggleRecording() },
                        )
                        s.savedFlows.forEachIndexed { idx, (title, _) ->
                            Divider()
                            SettingItem(
                                title = "脚本 · $title",
                                value = "删除",
                                valueColor = cs.accent,
                                onClick = { s.deleteSavedFlow(idx) },
                            )
                        }
                    }
                }

                item {
                    Group(title = "外观") {
                        val themeLabel = when (s.themeMode) {
                            1 -> "深色"
                            2 -> "浅色"
                            else -> "跟随系统"
                        }
                        SettingItem(
                            title = "主题外观",
                            value = themeLabel,
                            valueColor = cs.accent,
                            onClick = { s.cycleThemeMode() },
                        )
                        Divider()
                        val fontLabel = when {
                            s.fontScale < 0.95f -> "小"
                            s.fontScale > 1.2f -> "特大"
                            s.fontScale > 1.05f -> "大"
                            else -> "标准"
                        }
                        SettingItem(
                            title = "正文字号",
                            value = fontLabel,
                            valueColor = cs.accent,
                            onClick = { s.cycleFontScale() },
                        )
                    }
                }

                item {
                    Group(title = "工作区与账号") {
                        SettingItem(
                            title = "当前工作区",
                            summary = s.work.host,
                            value = s.work.label,
                            valueColor = cs.accent,
                            onClick = { s.nextWorkspace() },
                        )
                        Divider()
                        SettingItem(
                            title = "添加自定义工作区",
                            value = "新增",
                            valueColor = cs.accent,
                            onClick = { newWorkspace = true },
                        )
                        s.workspaces.drop(4).forEach { w ->
                            Divider()
                            SettingItem(
                                title = "自定义 · ${w.label}",
                                summary = w.host,
                                value = "删除",
                                valueColor = cs.accent,
                                onClick = { s.removeWorkspace(w.host) },
                            )
                        }
                        Divider()
                        SettingItem(
                            title = "OAuth 登录状态",
                            value = if (s.authReady) "已登录（重新授权）" else "未登录（点此登录）",
                            valueColor = if (s.authReady) cs.onSurfaceVariant else cs.accent,
                            onClick = { s.startOAuthLogin() },
                        )
                        s.accounts.forEach { name ->
                            Divider()
                            SettingItem(
                                title = "账号 · $name",
                                value = if (name == s.account) "当前" else "切换",
                                valueColor = if (name == s.account) cs.accent else cs.onSurfaceVariant,
                                onClick = { s.switchAccount(name) },
                            )
                        }
                        Divider()
                        SettingItem(
                            title = "保存当前凭据为账号",
                            value = "另存",
                            valueColor = cs.accent,
                            onClick = { newAccount = true },
                        )
                    }
                }

                item {
                    Group(title = "运行环境") {
                        SettingItem(
                            title = "运行时",
                            value = if (s.runtimeReady) "就绪" else "缺失",
                            valueColor = if (s.runtimeReady) cs.onSurfaceVariant else cs.accent,
                        )
                        Divider()
                        SettingItem(
                            title = "Root 授权",
                            value = if (s.suReady) "su 可用" else "未找到 su",
                            valueColor = if (s.suReady) cs.onSurfaceVariant else cs.accent,
                        )
                        Divider()
                        SettingItem(
                            title = "ACP 通道",
                            value = s.acpState,
                            valueColor = if (s.acpState == "已连接") cs.accent else cs.onSurfaceVariant,
                        )
                        Divider()
                        SettingItem("当前模型", s.model, cs.onSurfaceVariant)
                        Divider()
                        SettingItem("agy 版本", s.version.ifEmpty { "读取中…" }, cs.onSurfaceVariant)
                        Divider()
                        SettingItem("额度", s.quota.ifEmpty { "读取中…" }, cs.onSurfaceVariant)
                    }
                }

                item {
                    Group(title = "扩展与会话维护") {
                        SettingItem(
                            title = "MCP 服务",
                            value = s.mcpCount.ifEmpty { "读取中…" },
                            valueColor = cs.onSurfaceVariant,
                            onClick = { s.refreshExtras() },
                        )
                        s.mcpServers.forEach { mcp ->
                            Divider()
                            SettingItem(
                                title = "MCP · $mcp",
                                value = "移除",
                                valueColor = cs.accent,
                                onClick = { s.mcpRemove(mcp); s.refreshExtras() },
                            )
                        }
                        Divider()
                        SettingItem(
                            title = "添加 MCP 服务",
                            value = "新增",
                            valueColor = cs.accent,
                            onClick = { newMcp = true },
                        )
                        Divider()
                        SettingItem(
                            title = "插件",
                            value = s.pluginCount.ifEmpty { "读取中…" },
                            valueColor = cs.onSurfaceVariant,
                            onClick = { s.refreshExtras() },
                        )
                        Divider()
                        SettingItem(
                            title = "压缩当前会话",
                            value = "/compact",
                            valueColor = cs.onSurfaceVariant,
                            onClick = { s.compactCurrent() },
                        )
                        Divider()
                        SettingItem(
                            title = "清理服务端会话",
                            value = "清理",
                            valueColor = cs.onSurfaceVariant,
                            onClick = { s.cleanServerSessions() },
                        )
                    }
                }

                item {
                    Group(
                        title = "备份与更新",
                        footer = if (s.initLog.isNotEmpty()) s.initLog else "原生 android_arm64 运行时位于 /data/local/tmp/agy/bin/antigravity。",
                    ) {
                        Column(Modifier.fillMaxWidth().padding(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Button(
                                    text = if (s.initializing) "处理中…" else "下载/重装运行时",
                                    onClick = { s.downloadRuntime() },
                                    enabled = !s.initializing,
                                    style = CouiButtonStyle.Primary,
                                )
                                Spacer(Modifier.width(10.dp))
                                Button(
                                    text = if (s.initializing) "处理中…" else "检查更新",
                                    onClick = { s.updateRuntime() },
                                    enabled = !s.initializing,
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            Row {
                                Button(text = "导出会话", onClick = { s.exportSessions() })
                                Spacer(Modifier.width(10.dp))
                                Button(text = "导入会话", onClick = { importLauncher.launch("application/json") })
                                Spacer(Modifier.width(10.dp))
                                Button(text = "新对话", onClick = { s.newSession(); onClose() })
                            }
                        }
                    }
                }
            }

            if (newAccount) {
                val accState = rememberTextFieldState()
                InputDialog(
                    state = accState,
                    onDismissRequest = { newAccount = false },
                    title = "另存当前凭据为账号",
                    placeholder = "输入账号备注名",
                    dismissAction = CouiDialogAction("取消", onClick = { newAccount = false }),
                    confirmAction = CouiDialogAction(
                        text = "保存",
                        style = CouiButtonStyle.Primary,
                        onClick = {
                            val name = accState.text.toString().trim()
                            if (name.isNotEmpty()) s.saveAsAccount(name)
                            newAccount = false
                        },
                    ),
                )
            }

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
        }
    }
}

@Composable
private fun SettingItem(
    title: String,
    value: String,
    valueColor: Color,
    summary: String? = null,
    onClick: (() -> Unit)? = null,
) {
    val cs = CouiTheme.colorScheme
    Item(
        title = { Text(text = title, kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
        summary = summary?.let { s ->
            { Text(text = s, kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant) }
        },
        trailing = { Text(text = value, kind = CouiTextKind.ItemValue, color = valueColor) },
        onClick = onClick,
    )
}

@Composable
private fun McpDialog(onCancel: () -> Unit, onConfirm: (String, String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    Dialog(
        onDismissRequest = onCancel,
        title = "添加 MCP 服务",
        dismissAction = CouiDialogAction("取消", onClick = onCancel),
        confirmAction = CouiDialogAction(
            text = "添加",
            style = CouiButtonStyle.Primary,
            onClick = {
                if (name.isNotBlank() && url.isNotBlank()) onConfirm(name.trim(), url.trim()) else onCancel()
            },
        ),
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp)) {
            DialogField(value = name, onValueChange = { name = it }, placeholder = "名称")
            Spacer(Modifier.height(10.dp))
            DialogField(value = url, onValueChange = { url = it }, placeholder = "https://… 或 stdio 命令")
        }
    }
}

@Composable
private fun WorkspaceDialog(onCancel: () -> Unit, onConfirm: (String, String) -> Unit) {
    var label by remember { mutableStateOf("") }
    var host by remember { mutableStateOf("/data/local/tmp/eta/") }
    Dialog(
        onDismissRequest = onCancel,
        title = "添加自定义工作区",
        dismissAction = CouiDialogAction("取消", onClick = onCancel),
        confirmAction = CouiDialogAction(
            text = "添加",
            style = CouiButtonStyle.Primary,
            onClick = {
                if (label.isNotBlank() && host.isNotBlank()) onConfirm(label.trim(), host.trim()) else onCancel()
            },
        ),
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp)) {
            DialogField(value = label, onValueChange = { label = it }, placeholder = "显示名称")
            Spacer(Modifier.height(10.dp))
            DialogField(value = host, onValueChange = { host = it }, placeholder = "绝对路径，例如 /sdcard/Download")
        }
    }
}

@Composable
private fun DialogField(value: String, onValueChange: (String) -> Unit, placeholder: String) {
    val cs = CouiTheme.colorScheme
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = TextStyle(fontSize = 15.sp, color = cs.onSurface),
        cursorBrush = SolidColor(cs.accent),
        modifier = Modifier
            .fillMaxWidth()
            .background(cs.surface.copy(alpha = 0.65f), RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        decorationBox = { inner ->
            if (value.isEmpty()) Text(text = placeholder, kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
            inner()
        },
    )
}
