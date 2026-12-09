package com.agyapp.client
import com.itos.coui.shape.CouiShape

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.itos.coui.button.Button
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.CouiSingleChoiceItem
import com.itos.coui.dialog.Dialog
import com.itos.coui.dialog.InputDialog
import com.itos.coui.dialog.SingleChoiceDialog
import com.itos.coui.progressbar.ConicGlowProgressBar
import com.itos.coui.icons.CouiIcons
import com.itos.coui.layout.Divider
import com.itos.coui.layout.Group
import com.itos.coui.layout.Item
import com.itos.coui.layout.Scaffold
import com.itos.coui.scroll.rememberCouiOverscrollEffect
import com.itos.coui.segmentbutton.SegmentedControl
import com.itos.coui.slider.Slider
import com.itos.coui.switch.Switch
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.textfield.UnderlinedTextField
import com.itos.coui.theme.CouiTheme
import com.itos.coui.topappbar.TopAppBar
import com.itos.coui.topappbar.TopAppBarButton
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class SettingsPage(val title: String) {
    Home("设置"),
    Appearance("外观与主题"),
    Workspace("工作区与账号"),
    Extensions("扩展"),
    Mcp("MCP 服务"),
    Cron("定时任务"),
    Memory("长期记忆库"),
    Personas("角色与提示词预设"),
    Permissions("权限与安全"),
    Runtime("运行环境与备份"),
    LinuxEnv("Linux 环境"),
    Agents("子代理"),
}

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
        var page by remember { mutableStateOf(SettingsPage.Home) }
        var showChangelog by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { s.refreshServerSessionCount() }
        var newAccount by remember { mutableStateOf(false) }
        var deleteAccountTarget by remember { mutableStateOf<SavedAccount?>(null) }
        // 破坏性操作统一走二次确认（原来是点一下就删）
        var pendingDeleteFlow by remember { mutableStateOf<Int?>(null) }
        var pendingDeleteWorkspace by remember { mutableStateOf<String?>(null) }
        var pendingDeleteMcp by remember { mutableStateOf<String?>(null) }
        var pendingCleanServer by remember { mutableStateOf(false) }
        var showLoginDialog by remember { mutableStateOf(false) }
        var newMcp by remember { mutableStateOf(false) }
        var newWorkspace by remember { mutableStateOf(false) }
        var editProxy by remember { mutableStateOf(false) }
        var pickModelDialog by remember { mutableStateOf(false) }
        var editOrchestrator by remember { mutableStateOf(false) }
        var newMemory by remember { mutableStateOf(false) }
        var newPersona by remember { mutableStateOf(false) }
        var newCron by remember { mutableStateOf(false) }
        var logPreview by remember { mutableStateOf<String?>(null) }

        BackHandler(enabled = true) {
            if (page != SettingsPage.Home) page = SettingsPage.Home else onClose()
        }

        LaunchedEffect(Unit) {
            s.refreshRuntime()
            s.refreshAccounts()
            s.refreshExtras()
        }
        val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            uri?.let { s.importSessions(it) }
        }

        val navigateBack: () -> Unit = {
            if (page == SettingsPage.Home) onClose() else page = SettingsPage.Home
        }

        val openLogs: () -> Unit = {
            logPreview = "正在读取日志…"
            s.loadRecentLogs { logPreview = it.ifBlank { "暂无日志" } }
        }

        val themeLabel = when (s.themeMode) {
            1 -> "深色"
            2 -> "浅色"
            else -> "跟随系统"
        }

        val cleanVer = s.version
            .lines()
            .map { it.trim() }
            .lastOrNull { it.isNotEmpty() && !it.startsWith("ERROR:") && !it.contains("logging before") }
            ?.take(28)
            ?: "读取中…"

        val healthOkCount = listOf(
            s.a11yReady,
            AndroidSettings.canDrawOverlays(ctx),
            s.suReady,
            s.bridgePort > 0,
            s.runtimeReady,
        ).count { it }

        Scaffold(
            topBar = {
                TopAppBar(
                    useCouiBlur = true,
                    title = { ScreenTitle(text = page.title) },
                    navigationIcon = {
                        if (Build.VERSION.SDK_INT >= 34) {
                            TopAppBarButton(onClick = navigateBack) {
                                Icon(
                                    imageVector = CouiIcons.Outlined.Back,
                                    contentDescription = "返回",
                                    tint = cs.onSurface,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .clickable { navigateBack() },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = CouiIcons.Outlined.Back,
                                    contentDescription = "返回",
                                    tint = cs.onSurface,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    },
                )
            },
        ) { pad ->
            AnimatedContent(
                targetState = page,
                transitionSpec = {
                    val enteringSubPage = targetState != SettingsPage.Home
                    if (enteringSubPage) {
                        (slideInHorizontally(tween(220)) { it / 4 } + fadeIn(tween(220))) togetherWith
                            (slideOutHorizontally(tween(180)) { -it / 6 } + fadeOut(tween(180)))
                    } else {
                        (slideInHorizontally(tween(220)) { -it / 4 } + fadeIn(tween(220))) togetherWith
                            (slideOutHorizontally(tween(180)) { it / 6 } + fadeOut(tween(180)))
                    }
                },
                label = "settings_page",
            ) { currentPage ->
                when (currentPage) {
                    SettingsPage.Home -> SettingsLazyList(pad) {
                        item {
                            AccountStatusAndPingCard(
                                s = s,
                                onAddAccount = {
                                    // 先弹登录窗再发起，否则用户看不到任何反馈（PTY 拿链接要十几秒）。
                                    showLoginDialog = true
                                    s.addNewAccount()
                                },
                            )
                        }
                        item {
                            Group(
                                title = "对话与记忆",
                                footer = "角色与长期记忆仅在新会话首轮生效",
                            ) {
                                SettingItem(
                                    title = "当前模型",
                                    value = s.model.removePrefix("gemini-4-").removePrefix("gemini-"),
                                    valueColor = cs.accent,
                                    icon = CouiIcons.Outlined.WandSpark,
                                    showArrow = true,
                                    onClick = { pickModelDialog = true },
                                )
                                Divider()
                                SettingItem(
                                    title = "角色预设",
                                    value = s.currentPersona().name,
                                    valueColor = cs.onSurfaceVariant,
                                    icon = CouiIcons.Outlined.ListFilter,
                                    showArrow = true,
                                    onClick = { page = SettingsPage.Personas },
                                )
                                Divider()
                                SettingItem(
                                    title = "长期记忆库",
                                    value = "${s.memories.size} 条",
                                    valueColor = cs.onSurfaceVariant,
                                    icon = CouiIcons.Outlined.LayoutSpliced,
                                    showArrow = true,
                                    onClick = { page = SettingsPage.Memory },
                                )
                                Divider()
                                Item(
                                    icon = { SettingIconBadge(CouiIcons.Filled.ShieldCheck, tint = cs.accent) },
                                    iconSize = 24.dp,
                                    title = { Text(text = "自动批准工具", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
                                    summary = {
                                        Text(
                                            text = if (s.autoApprove) "工具直接执行" else "每次工具调用前弹窗审批",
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
                            }
                        }

                        item {
                            Group(title = "扩展与任务") {
                                SettingItem(
                                    title = "扩展",
                                    value = listOfNotNull(
                                        "${s.skillList.size} 个 Skill".takeIf { s.skillList.isNotEmpty() },
                                        s.pluginCount.ifBlank { null }?.let { "插件 $it" },
                                    ).joinToString(" · ").ifBlank { "未配置" },
                                    valueColor = cs.onSurfaceVariant,
                                    icon = CouiIcons.Outlined.WandSpark,
                                    showArrow = true,
                                    onClick = {
                                        s.refreshExtras()
                                        page = SettingsPage.Extensions
                                    },
                                )
                                Divider()
                                SettingItem(
                                    title = "MCP 服务",
                                    value = if (s.mcpServers.isEmpty()) "未配置" else "${s.mcpServers.size} 项",
                                    valueColor = cs.onSurfaceVariant,
                                    icon = CouiIcons.Outlined.CloudLink,
                                    showArrow = true,
                                    onClick = {
                                        // 统一进页面：列表 / 空态 / 添加入口都在页内，点一下不再直接弹窗
                                        s.refreshExtras()
                                        page = SettingsPage.Mcp
                                    },
                                )
                                Divider()
                                SettingItem(
                                    title = "定时任务",
                                    value = if (s.cronTasks.isEmpty()) "未配置" else "${s.cronTasks.size} 项",
                                    valueColor = cs.onSurfaceVariant,
                                    icon = CouiIcons.Outlined.Info,
                                    showArrow = s.cronTasks.isNotEmpty(),
                                    onClick = {
                                        if (s.cronTasks.isEmpty()) {
                                            newCron = true
                                        } else {
                                            page = SettingsPage.Cron
                                        }
                                    },
                                )

                                Divider()
                                SettingItem(
                                    title = "子代理",
                                    value = s.selectedAgent.ifBlank { "默认" },
                                    valueColor = if (s.selectedAgent.isNotBlank()) cs.accent else cs.onSurfaceVariant,
                                    icon = CouiIcons.Outlined.WandSpark,
                                    showArrow = true,
                                    onClick = { page = SettingsPage.Agents },
                                )
                            }
                        }

                        item {
                            Group(title = "控机与虚拟屏") {
                                Item(
                                    icon = { SettingIconBadge(CouiIcons.Outlined.Photo) },
                                    iconSize = 24.dp,
                                    title = { Text(text = "后台虚拟屏控机", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
                                    summary = {
                                        Text(
                                            text = if (s.virtualDisplayMode && s.virtualDisplayId > 0)
                                                "已启用 · 离屏 display #${s.virtualDisplayId}，不抢占主屏"
                                            else "在离屏 VirtualDisplay 中操作 App，不干扰前台",
                                            kind = CouiTextKind.ItemSummary,
                                            color = cs.onSurfaceVariant,
                                        )
                                    },
                                    trailing = {
                                        Switch(
                                            checked = s.virtualDisplayMode,
                                            onCheckedChange = { s.toggleVirtualDisplayMode() },
                                        )
                                    },
                                    onClick = { s.toggleVirtualDisplayMode() },
                                )
                                Divider()
                                Item(
                                    icon = { SettingIconBadge(CouiIcons.Outlined.LayoutSpliced) },
                                    iconSize = 24.dp,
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
                                    icon = { SettingIconBadge(CouiIcons.Outlined.Pen) },
                                    iconSize = 24.dp,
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
                                        onClick = { pendingDeleteFlow = idx },
                                    )
                                }
                                Divider()
                                SettingItem(
                                    title = "控机 Bridge",
                                    value = if (s.bridgePort > 0) "127.0.0.1:${s.bridgePort}" else "启动中…",
                                    valueColor = cs.onSurfaceVariant,
                                    icon = CouiIcons.Outlined.Send,
                                    onClick = { s.refreshRuntime() },
                                )
                            }
                        }

                        item {
                            Group(title = "通用") {
                                SettingItem(
                                    title = "外观与主题",
                                    value = themeLabel,
                                    valueColor = cs.onSurfaceVariant,
                                    icon = CouiIcons.Outlined.DarkLight,
                                    showArrow = true,
                                    onClick = { page = SettingsPage.Appearance },
                                )
                                Divider()
                                SettingItem(
                                    title = "工作区与账号",
                                    value = s.work.label,
                                    valueColor = cs.onSurfaceVariant,
                                    icon = CouiIcons.Outlined.ListFilter,
                                    showArrow = true,
                                    onClick = { page = SettingsPage.Workspace },
                                )
                                Divider()
                                SettingItem(
                                    title = "网络代理",
                                    value = if (s.proxyUrl.isBlank()) "未配置" else "已配置",
                                    valueColor = if (s.proxyUrl.isBlank()) cs.onSurfaceVariant else cs.accent,
                                    icon = CouiIcons.Outlined.CloudLink,
                                    showArrow = true,
                                    onClick = { editProxy = true },
                                )
                            }
                        }

                        item {
                            Group(title = "权限与安全") {
                                SettingItem(
                                    title = "权限健康与安全策略",
                                    value = "$healthOkCount/5 就绪",
                                    valueColor = if (healthOkCount == 5) cs.onSurfaceVariant else cs.accent,
                                    icon = CouiIcons.Filled.ShieldCheck,
                                    showArrow = true,
                                    onClick = { page = SettingsPage.Permissions },
                                )
                            }
                        }

                        item {
                            Group(title = "运行环境与关于") {
                                val envSummary = buildString {
                                    append(cleanVer)
                                    if (s.quota.isNotEmpty()) {
                                        append(" · ")
                                        append(s.quota)
                                    }
                                }
                                SettingItem(
                                    title = "运行环境与备份更新",
                                    value = envSummary,
                                    valueColor = cs.onSurfaceVariant,
                                    icon = CouiIcons.Outlined.Setting,
                                    showArrow = true,
                                    onClick = { page = SettingsPage.Runtime },
                                )

                                Divider()
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { s.setSuperIsland(!s.superIslandEnabled) }
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            text = "小米超级岛",
                                            kind = CouiTextKind.ItemTitle,
                                            color = cs.onSurface,
                                        )
                                        Text(
                                            text = "任务运行与审批状态实时显示在顶部超级岛",
                                            kind = CouiTextKind.ItemSummary,
                                            color = cs.onSurfaceVariant,
                                        )
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Switch(
                                        checked = s.superIslandEnabled,
                                        onCheckedChange = { s.setSuperIsland(it) },
                                    )
                                }
                                Divider()
                                SettingItem(
                                    title = "诊断与崩溃日志",
                                    value = "查看",
                                    valueColor = cs.accent,
                                    icon = CouiIcons.Outlined.Search,
                                    showArrow = true,
                                    onClick = openLogs,
                                )
                            }
                        }
                    }

                    SettingsPage.Appearance -> SettingsLazyList(pad) {
                        item {
                            Group(title = "外观与主题") {
                                if (Build.VERSION.SDK_INT >= 34) {
                                    val themeLabels = listOf("跟随系统", "浅色", "深色")
                                    val themeSelectedIndex = when (s.themeMode) {
                                        2 -> 1
                                        1 -> 2
                                        else -> 0
                                    }
                                    Column(
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 12.dp),
                                    ) {
                                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = "主题外观",
                                                kind = CouiTextKind.ItemTitle,
                                                color = cs.onSurface,
                                                modifier = Modifier.weight(1f),
                                            )
                                            Text(
                                                text = themeLabel,
                                                kind = CouiTextKind.ItemValue,
                                                color = cs.onSurfaceVariant,
                                            )
                                        }
                                        Spacer(Modifier.height(10.dp))
                                        SegmentedControl(
                                            modifier = Modifier.fillMaxWidth(),
                                            labels = themeLabels,
                                            selectedIndex = themeSelectedIndex,
                                            onSelected = { idx ->
                                                val targetMode = when (idx) {
                                                    1 -> 2
                                                    2 -> 1
                                                    else -> 0
                                                }
                                                var guard = 0
                                                while (s.themeMode != targetMode && guard++ < 3) {
                                                    s.cycleThemeMode()
                                                }
                                            },
                                        )
                                    }
                                } else {
                                    SettingItem(
                                        title = "主题外观",
                                        value = themeLabel,
                                        valueColor = cs.accent,
                                        onClick = { s.cycleThemeMode() },
                                    )
                                }
                                Divider()
                                val fontSteps = listOf(0.9f, 1.0f, 1.15f, 1.3f)
                                val fontLabels = listOf("小", "标准", "大", "特大")
                                val fontIdx = fontSteps.indexOfFirst { abs(it - s.fontScale) < 0.05f }
                                    .let { if (it < 0) 1 else it }
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                ) {
                                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = "正文字号",
                                            kind = CouiTextKind.ItemTitle,
                                            color = cs.onSurface,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Text(
                                            text = "${fontLabels[fontIdx]} (${(fontSteps[fontIdx] * 100).roundToInt()}%)",
                                            kind = CouiTextKind.ItemValue,
                                            color = cs.accent,
                                        )
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    Slider(
                                        modifier = Modifier.fillMaxWidth(),
                                        value = fontIdx.toFloat(),
                                        onValueChange = { raw ->
                                            val targetIdx = raw.roundToInt().coerceIn(0, fontSteps.lastIndex)
                                            val targetScale = fontSteps[targetIdx]
                                            var guard = 0
                                            while (abs(s.fontScale - targetScale) >= 0.05f && guard++ < fontSteps.size) {
                                                s.cycleFontScale()
                                            }
                                        },
                                        valueRange = 0f..fontSteps.lastIndex.toFloat(),
                                        steps = fontSteps.size - 2,
                                        showTickMarks = true,
                                    )
                                }
                            }
                        }
                        item {
                            FontSizeAndOledCard()
                        }
                    }

                    SettingsPage.Workspace -> SettingsLazyList(pad) {
                        item {
                            Group(title = "工作区") {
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
                                        onClick = { pendingDeleteWorkspace = w.host },
                                    )
                                }
                            }
                        }

                        item {
                            Group(title = "OAuth 账号管理") {
                                SettingItem(
                                    title = "OAuth 登录状态",
                                    value = when {
                                        s.oauthInProgress -> "登录中…"
                                        s.authReady -> "已登录（重新授权）"
                                        else -> "未登录（点此登录）"
                                    },
                                    valueColor = if (s.authReady) cs.onSurfaceVariant else cs.accent,
                                    onClick = {
                                        showLoginDialog = true
                                        if (!s.oauthInProgress) s.startOAuthLogin()
                                    },
                                )
                                Divider()
                                SettingItem(
                                    title = "从 FoldAgy 迁移凭据",
                                    value = "迁移（一次性）",
                                    valueColor = cs.accent,
                                    onClick = { s.importFoldAgyAuth() },
                                )
                                s.savedAccounts.forEach { acc ->
                                    val isCurrent = acc.id == s.activeAccountId
                                    val titleText = acc.displayName.ifBlank { acc.email.ifBlank { acc.id } }
                                    val emailText = acc.email.ifBlank { acc.id }
                                    Divider()
                                    Item(
                                        title = {
                                            Text(
                                                text = titleText,
                                                kind = CouiTextKind.ItemTitle,
                                                color = cs.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        },
                                        summary = {
                                            Text(
                                                text = emailText,
                                                kind = CouiTextKind.ItemSummary,
                                                color = cs.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        },
                                        trailing = {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                            ) {
                                                Text(
                                                    text = if (isCurrent) "当前" else "切换",
                                                    kind = CouiTextKind.ItemValue,
                                                    color = if (isCurrent) cs.accent else cs.onSurfaceVariant,
                                                )
                                                Text(
                                                    text = "删除",
                                                    kind = CouiTextKind.ItemValue,
                                                    color = MaterialTheme.colorScheme.error,
                                                    modifier = Modifier.clickable { deleteAccountTarget = acc },
                                                )
                                            }
                                        },
                                        onClick = { if (!isCurrent) s.switchAccount(acc.id) },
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
                    }

                    SettingsPage.Extensions -> SettingsLazyList(pad) {
                        item {
                            Group(
                                title = "内置 Skills（${s.skillList.size}）",
                                footer = "切换后会自动重连",
                            ) {
                                if (s.skillList.isEmpty()) {
                                    SettingItem(
                                        title = "暂无已加载 Skills",
                                        value = "刷新",
                                        valueColor = cs.accent,
                                        onClick = { s.refreshExtras() },
                                    )
                                } else {
                                    s.skillList.forEachIndexed { idx, (name, enabled) ->
                                        if (idx > 0) Divider(color = cs.outlineVariant.copy(alpha = 0.5f))
                                        SettingItem(
                                            title = name,
                                            value = if (enabled) "已启用" else "已禁用",
                                            valueColor = if (enabled) cs.onSurfaceVariant else MaterialTheme.colorScheme.error,
                                            onClick = { s.toggleSkill(name) },
                                        )
                                    }
                                }
                            }
                        }

                        item { PluginManagerPanel(s) }
                    }

                    SettingsPage.Mcp -> SettingsLazyList(pad) {
                        item {
                            Group(title = "MCP 服务") {
                                SettingItem(
                                    title = "MCP 服务状态",
                                    value = s.mcpCount.ifEmpty { "读取中…" },
                                    valueColor = cs.onSurfaceVariant,
                                    onClick = { s.refreshExtras() },
                                )
                                s.mcpServers.forEach { mcp ->
                                    Divider()
                                    SettingItem(
                                        title = "MCP · $mcp",
                                        value = "移除",
                                        valueColor = MaterialTheme.colorScheme.error,
                                        onClick = { pendingDeleteMcp = mcp },
                                    )
                                }
                                if (s.mcpServers.isEmpty()) {
                                    Divider()
                                    Column(
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 12.dp),
                                    ) {
                                        Text(
                                            text = "还没有配置 MCP 服务",
                                            kind = CouiTextKind.ItemTitle,
                                            color = cs.onSurface,
                                        )
                                        Text(
                                            text = "添加后可把外部工具或自建服务接入会话",
                                            kind = CouiTextKind.ItemSummary,
                                            color = cs.onSurfaceVariant,
                                        )
                                    }
                                }
                                Divider()
                                SettingItem(
                                    title = "添加 MCP 服务",
                                    value = "新增",
                                    valueColor = cs.accent,
                                    onClick = { newMcp = true },
                                )
                            }
                        }
                    }

                    SettingsPage.Cron -> SettingsLazyList(pad) {
                        item {
                            val fmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()) }
                            Group(title = "定时任务（${s.cronTasks.size}）") {
                                SettingItem(
                                    title = "添加定时任务",
                                    value = "新增",
                                    valueColor = cs.accent,
                                    onClick = { newCron = true },
                                )
                                s.cronTasks.forEach { task ->
                                    val nextMs = CronScheduler.nextTrigger(task.schedule)
                                    val nextText = if (nextMs != null) {
                                        "下次：${fmt.format(Date(nextMs))}"
                                    } else {
                                        "下次：--"
                                    }
                                    Divider()
                                    SettingItem(
                                        title = task.prompt,
                                        summary = "${task.schedule} · $nextText",
                                        value = "删除",
                                        valueColor = MaterialTheme.colorScheme.error,
                                        onClick = { s.removeCronTask(task.id) },
                                    )
                                }
                            }
                        }
                        item {
                            CronHistoryCard()
                        }
                    }

                    SettingsPage.Memory -> SettingsLazyList(pad) {
                        item {
                            Group(
                                title = "长期记忆库（${s.memories.size}）",
                                footer = "长期记忆会在每次对话中自动注入，帮助助手记住你的偏好与常用背景。",
                            ) {
                                SettingItem(
                                    title = "添加长期记忆",
                                    value = "新增",
                                    valueColor = cs.accent,
                                    onClick = { newMemory = true },
                                )
                                s.memories.forEach { mem ->
                                    Divider()
                                    SettingItem(
                                        title = mem.content,
                                        value = "删除",
                                        valueColor = MaterialTheme.colorScheme.error,
                                        onClick = { s.removeMemory(mem.id) },
                                    )
                                }
                            }
                        }
                    }

                    SettingsPage.Personas -> SettingsLazyList(pad) {
                        item {
                            Group(
                                title = "角色与提示词预设（${s.personas.size}）",
                                footer = "选中的角色提示词会在新对话首轮自动注入，不影响聊天界面显示。",
                            ) {
                                SettingItem(
                                    title = "新增自定义角色",
                                    value = "新增",
                                    valueColor = cs.accent,
                                    onClick = { newPersona = true },
                                )
                                s.personas.forEach { persona ->
                                    val selected = persona.id == s.activePersonaId
                                    Divider()
                                    Item(
                                        title = {
                                            Text(
                                                text = persona.name,
                                                kind = CouiTextKind.ItemTitle,
                                                color = if (selected) cs.accent else cs.onSurface,
                                            )
                                        },
                                        summary = {
                                            Text(
                                                text = persona.prompt.ifBlank { "不附加额外角色提示词" },
                                                kind = CouiTextKind.ItemSummary,
                                                color = cs.onSurfaceVariant,
                                            )
                                        },
                                        trailing = {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Text(
                                                    text = if (selected) "当前 ✓" else "选用",
                                                    kind = CouiTextKind.ItemValue,
                                                    color = if (selected) cs.accent else cs.onSurfaceVariant,
                                                )
                                                if (!persona.builtin) {
                                                    Spacer(Modifier.width(12.dp))
                                                    Text(
                                                        text = "删除",
                                                        kind = CouiTextKind.ItemValue,
                                                        color = MaterialTheme.colorScheme.error,
                                                        modifier = Modifier.clickable { s.removePersona(persona.id) },
                                                    )
                                                }
                                            }
                                        },
                                        onClick = { s.selectPersona(persona.id) },
                                    )
                                }
                            }
                        }
                    }

                    SettingsPage.Permissions -> SettingsLazyList(pad) {
                        item {
                            PermissionHealthCard(s = s, ctx = ctx)
                        }

                        item {
                            Group(title = "系统权限与保活") {
                                val a11yGranted by rememberA11yGranted()
                                SettingItem(
                                    title = "无障碍控机",
                                    value = if (a11yGranted) "已开启" else "未开启（去授权）",
                                    valueColor = if (a11yGranted) cs.onSurfaceVariant else cs.accent,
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
                                val overlayGranted by rememberOverlayGranted()
                                val cameraGranted by rememberPermissionGranted(android.Manifest.permission.CAMERA)
                                val localNetGranted by rememberPermissionGranted("android.permission.ACCESS_LOCAL_NETWORK")
                                SettingItem(
                                    title = "悬浮窗权限",
                                    value = if (overlayGranted) "已开启" else "未开启（去授权）",
                                    valueColor = if (overlayGranted) cs.onSurfaceVariant else cs.accent,
                                    onClick = {
                                        runCatching {
                                            ctx.startActivity(
                                                Intent(
                                                    AndroidSettings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                                    Uri.parse("package:" + ctx.packageName),
                                                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                            )
                                        }
                                    },
                                )
                                Divider()
                                SettingItem(
                                    title = "相机权限",
                                    value = if (cameraGranted) "已开启" else "未开启（去授权）",
                                    valueColor = if (cameraGranted) cs.onSurfaceVariant else cs.accent,
                                    onClick = {
                                        runCatching {
                                            ctx.startActivity(
                                                Intent(
                                                    AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                                    Uri.parse("package:" + ctx.packageName),
                                                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                            )
                                        }
                                    },
                                )
                                Divider()
                                SettingItem(
                                    title = "本地网络权限",
                                    value = if (localNetGranted) "已开启" else "未开启（去授权）",
                                    valueColor = if (localNetGranted) cs.onSurfaceVariant else cs.accent,
                                    onClick = {
                                        runCatching {
                                            ctx.startActivity(
                                                Intent(
                                                    AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                                    Uri.parse("package:" + ctx.packageName),
                                                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                            )
                                        }
                                    },
                                )
                                Divider()
                                val batteryWhitelisted by rememberBatteryWhitelisted()
                                SettingItem(
                                    title = "电池优化白名单",
                                    value = if (batteryWhitelisted) "已加入白名单" else "去设置",
                                    valueColor = if (batteryWhitelisted) cs.onSurfaceVariant else cs.accent,
                                    onClick = {
                                        runCatching {
                                            val intent = if (batteryWhitelisted) {
                                                Intent(AndroidSettings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                                            } else {
                                                Intent(
                                                    AndroidSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                                    Uri.parse("package:${ctx.packageName}"),
                                                )
                                            }
                                            ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                        }
                                    },
                                )
                            }
                        }

                        item {
                            Group(title = "CLI 安全策略") {
                                val permModes = listOf("request-review", "always-proceed", "proceed-in-sandbox", "strict")
                                val permLabels = listOf("审批", "自动", "沙箱", "严格")
                                val permLabel = when (s.toolPermission) {
                                    "always-proceed" -> "自动执行"
                                    "proceed-in-sandbox" -> "沙箱内自动"
                                    "strict" -> "只读严格"
                                    else -> "弹窗审批"
                                }
                                if (Build.VERSION.SDK_INT >= 34) {
                                    val permIndex = permModes.indexOf(s.toolPermission).let { if (it < 0) 0 else it }
                                    Column(
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 12.dp),
                                    ) {
                                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = "工具权限档位",
                                                kind = CouiTextKind.ItemTitle,
                                                color = cs.onSurface,
                                                modifier = Modifier.weight(1f),
                                            )
                                            Text(
                                                text = permLabel,
                                                kind = CouiTextKind.ItemValue,
                                                color = cs.onSurfaceVariant,
                                            )
                                        }
                                        Spacer(Modifier.height(10.dp))
                                        SegmentedControl(
                                            modifier = Modifier.fillMaxWidth(),
                                            labels = permLabels,
                                            selectedIndex = permIndex,
                                            onSelected = { idx ->
                                                s.updateCliSettings(toolPermission = permModes[idx])
                                            },
                                        )
                                    }
                                } else {
                                    SettingItem(
                                        title = "工具权限档位",
                                        value = "$permLabel（点此切换）",
                                        valueColor = cs.accent,
                                        onClick = {
                                            val next = permModes[(permModes.indexOf(s.toolPermission) + 1) % permModes.size]
                                            s.updateCliSettings(toolPermission = next)
                                        },
                                    )
                                }
                                Divider()
                                Item(
                                    title = { Text(text = "终端沙箱隔离", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
                                    summary = { Text(text = "限制终端命令在安全沙箱内运行", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant) },
                                    trailing = {
                                        Switch(
                                            checked = s.enableTerminalSandbox,
                                            onCheckedChange = { s.updateCliSettings(enableTerminalSandbox = it) },
                                        )
                                    },
                                    onClick = { s.updateCliSettings(enableTerminalSandbox = !s.enableTerminalSandbox) },
                                )
                                Divider()
                                Item(
                                    title = { Text(text = "允许访问工作区外", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
                                    summary = { Text(text = "放开当前工作区目录之外的文件读写", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant) },
                                    trailing = {
                                        Switch(
                                            checked = s.allowNonWorkspaceAccess,
                                            onCheckedChange = { s.updateCliSettings(allowNonWorkspaceAccess = it) },
                                        )
                                    },
                                    onClick = { s.updateCliSettings(allowNonWorkspaceAccess = !s.allowNonWorkspaceAccess) },
                                )
                            }
                        }
                        item {
                            SecurityAuditCard()
                            Spacer(Modifier.height(12.dp))
                            RecentErrorsCard()
                        }
                    }

                    SettingsPage.LinuxEnv -> LinuxEnvSettingsPanel(pad)
                    SettingsPage.Runtime -> SettingsLazyList(pad) {
                        item {
                            var compilingArt by remember { mutableStateOf(false) }
                            Group(title = "流畅度优化") {
                                SettingItem(
                                    title = "一键流畅度优化（ART 预编译）",
                                    summary = "提前编译本机机器码，提升冷启动与滑动帧率",
                                    value = if (compilingArt) "优化中…" else "立即优化",
                                    valueColor = cs.accent,
                                    onClick = {
                                        if (!compilingArt) {
                                            compilingArt = true
                                            Thread {
                                                val ok = runCatching {
                                                    val p = ProcessBuilder("su", "-c", "cmd package compile -m speed-profile -f ${ctx.packageName}").start()
                                                    try {
                                                        p.waitFor(60, java.util.concurrent.TimeUnit.SECONDS) && p.exitValue() == 0
                                                    } finally {
                                                        if (p.isAlive) p.destroyForcibly()
                                                    }
                                                }.getOrDefault(false)
                                                android.os.Handler(android.os.Looper.getMainLooper()).post {
                                                    compilingArt = false
                                                    android.widget.Toast.makeText(
                                                        ctx,
                                                        if (ok) "ART 预编译完成，流畅度已优化" else "预编译失败，请确认 Root 权限",
                                                        android.widget.Toast.LENGTH_SHORT,
                                                    ).show()
                                                }
                                            }.start()
                                        }
                                    },
                                )
                            }
                            Spacer(Modifier.height(14.dp))
                        }
                        item {
                            RuntimeModeAndAdvancedCard(s)
                        }
                        item {
                            // 版本 / 就绪状态 / ACP 合并成一行，点一行看 CLI 更新日志（原来三行信息 + 一个独立按钮）
                            Group(title = "运行环境") {
                                SettingItem(
                                    title = "agy",
                                    value = buildString {
                                        append(if (s.runtimeReady) "就绪" else "缺失")
                                        if (s.acpState.isNotBlank()) append(" · ").append(s.acpState)
                                        val ver = cleanVer.takeIf { it.isNotBlank() && !it.contains("读取中") }
                                        if (ver != null) append(" · ").append(ver)
                                    },
                                    valueColor = if (s.runtimeReady) cs.onSurfaceVariant else cs.accent,
                                    onClick = { showChangelog = true },
                                )
                                Divider()
                                SettingItem(
                                    title = "Linux 独立环境",
                                    value = "管理",
                                    valueColor = cs.accent,
                                    onClick = { page = SettingsPage.LinuxEnv },
                                )
                            }
                        }

                        item {
                            // 网络代理在「通用」页已有，这里只留编排
                            Group(title = "模型编排") {
                                val orchLabel = if (s.orchestratorPlanner.isBlank() && s.orchestratorExecutor.isBlank()) {
                                    "单模型默认"
                                } else {
                                    "${s.orchestratorPlanner.ifBlank { "-" }} / ${s.orchestratorExecutor.ifBlank { "-" }}"
                                }
                                SettingItem(
                                    title = "双模型编排",
                                    value = orchLabel,
                                    valueColor = cs.onSurfaceVariant,
                                    onClick = { editOrchestrator = true },
                                )
                            }
                        }

                        item {
                            // /compact 在输入框就能打，不再单独占一行
                            Group(title = "会话维护") {
                                SettingItem(
                                    title = "清理服务端会话",
                                    value = s.serverSessionCount?.let { "服务端 $it 条 · 清理" } ?: "清理",
                                    valueColor = cs.onSurfaceVariant,
                                    onClick = { pendingCleanServer = true },
                                )
                                Divider()
                                SettingItem(
                                    title = "诊断与崩溃日志",
                                    value = "查看",
                                    valueColor = cs.accent,
                                    onClick = openLogs,
                                )
                            }
                        }

                        item {
                            // 更新类操作收成两行四颗按钮；不再把 CLI 的原始 stderr 当 footer
                            Group(
                                title = "备份与更新",
                                footer = "运行时位于 /data/local/tmp/agy/bin/antigravity。",
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Button(
                                            modifier = Modifier.weight(1f),
                                            text = if (s.initializing) "处理中…" else "检查更新",
                                            onClick = { s.updateRuntime() },
                                            enabled = !s.initializing,
                                        )
                                        Button(
                                            modifier = Modifier.weight(1f),
                                            text = when {
                                                s.downloadProgress != null -> "下载 ${(s.downloadProgress!! * 100).toInt()}%"
                                                s.initializing -> "处理中…"
                                                else -> "重装运行时"
                                            },
                                            onClick = { s.downloadRuntime() },
                                            enabled = !s.initializing,
                                            style = CouiButtonStyle.Primary,
                                        )
                                    }
                                    // 下载/重装期间用 COUI 的锥光进度条给出确定进度，不再只靠按钮文字变
                                    if (s.initializing || s.downloadProgress != null) {
                                        ConicGlowProgressBar(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(40.dp),
                                            progress = (s.downloadProgress ?: 0f).coerceIn(0f, 1f),
                                            playing = true,
                                            onSeek = null,
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Button(
                                            modifier = Modifier.weight(1f),
                                            text = "导出会话",
                                            onClick = {
                                                s.exportSessions()
                                                android.widget.Toast.makeText(
                                                    ctx,
                                                    "正在导出到 Download…",
                                                    android.widget.Toast.LENGTH_SHORT,
                                                ).show()
                                            },
                                        )
                                        Button(
                                            modifier = Modifier.weight(1f),
                                            text = "导入会话",
                                            onClick = { importLauncher.launch("application/json") },
                                        )
                                    }
                                    // 上一版把整段 CLI stderr 当 footer 删掉后，这里就没反馈了：
                                    // 只回显短句结果（导出/更新/清理的状态），长日志不往设置页塞。
                                    val status = s.initLog.takeIf { it.isNotBlank() && it.length <= 120 }
                                    if (status != null) {
                                        Text(
                                            text = status,
                                            kind = CouiTextKind.GroupFooter,
                                            color = cs.onSurfaceVariant,
                                            modifier = Modifier.padding(top = 2.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                    SettingsPage.Agents -> SettingsLazyList(pad) {
                        item { AgentsListPanel(s) }
                    }
                }
            }

            if (showChangelog) {
                ChangelogDialog(s = s, onDismiss = { showChangelog = false })
            }

            if (pickModelDialog) {
                val choices = remember(s.models.toList(), s.model) {
                    (if (s.models.isNotEmpty()) s.models.toList() else listOf(s.model))
                        .filter { it.isNotBlank() }
                        .distinct()
                        .map { CouiSingleChoiceItem(it, it.removePrefix("gemini-4-").removePrefix("gemini-")) }
                }
                if (choices.isNotEmpty()) {
                    SingleChoiceDialog(
                        visible = true,
                        title = "选择模型",
                        items = choices,
                        selectedValue = s.model,
                        onItemSelected = { id ->
                            s.pickModel(id)
                            pickModelDialog = false
                        },
                        onDismissRequest = { pickModelDialog = false },
                    )
                }
            }

            if (s.showMigrateWarning) {
                Dialog(
                    onDismissRequest = { s.dismissMigrateWarning() },
                    title = "一次性迁移提醒",
                    message = "仅用于一次性迁移，之后不要与 FoldAgy 共用同一 token（refresh token 旋转会导致互踢或写坏 JSON）；确定后请让 FoldAgy 重新登录。",
                    confirmAction = CouiDialogAction(
                        text = "我知道了",
                        style = CouiButtonStyle.Primary,
                        onClick = { s.dismissMigrateWarning() },
                    ),
                )
            }

            if (editProxy) {
                val proxyState = rememberTextFieldState(s.proxyUrl)
                InputDialog(
                    state = proxyState,
                    onDismissRequest = { editProxy = false },
                    title = "设置代理地址",
                    placeholder = "例如 http://127.0.0.1:7890（留空关闭）",
                    dismissAction = CouiDialogAction("取消", onClick = { editProxy = false }),
                    confirmAction = CouiDialogAction(
                        text = "保存",
                        style = CouiButtonStyle.Primary,
                        onClick = {
                            s.updateCliSettings(proxyUrl = proxyState.text.toString().trim())
                            editProxy = false
                        },
                    ),
                )
            }

            if (editOrchestrator) {
                val orchState = rememberTextFieldState(
                    if (s.orchestratorPlanner.isNotBlank() || s.orchestratorExecutor.isNotBlank())
                        "${s.orchestratorPlanner},${s.orchestratorExecutor}" else "",
                )
                InputDialog(
                    state = orchState,
                    onDismissRequest = { editOrchestrator = false },
                    title = "双模型编排",
                    placeholder = "格式：规划模型,执行模型（留空恢复单模型）",
                    dismissAction = CouiDialogAction("取消", onClick = { editOrchestrator = false }),
                    confirmAction = CouiDialogAction(
                        text = "保存",
                        style = CouiButtonStyle.Primary,
                        onClick = {
                            val parts = orchState.text.toString().split(",").map { it.trim() }
                            s.updateCliSettings(
                                orchestratorPlanner = parts.getOrNull(0).orEmpty(),
                                orchestratorExecutor = parts.getOrNull(1).orEmpty(),
                            )
                            editOrchestrator = false
                        },
                    ),
                )
            }

            if (newMemory) {
                val memState = rememberTextFieldState()
                InputDialog(
                    state = memState,
                    onDismissRequest = { newMemory = false },
                    title = "新增长期记忆",
                    placeholder = "输入需要助手长期记住的偏好或背景",
                    dismissAction = CouiDialogAction("取消", onClick = { newMemory = false }),
                    confirmAction = CouiDialogAction(
                        text = "添加",
                        style = CouiButtonStyle.Primary,
                        onClick = {
                            val content = memState.text.toString().trim()
                            if (content.isNotEmpty()) s.addMemory(content)
                            newMemory = false
                        },
                    ),
                )
            }

            if (newCron) {
                val cronState = rememberTextFieldState("0 9 * * * | 总结今日待办")
                InputDialog(
                    state = cronState,
                    onDismissRequest = { newCron = false },
                    title = "新增定时任务",
                    placeholder = "格式：Cron表达式 | 任务指令",
                    dismissAction = CouiDialogAction("取消", onClick = { newCron = false }),
                    confirmAction = CouiDialogAction(
                        text = "添加",
                        style = CouiButtonStyle.Primary,
                        onClick = {
                            val raw = cronState.text.toString().trim()
                            val idx = raw.indexOf("|")
                            if (idx > 0) {
                                val sched = raw.substring(0, idx).trim()
                                val prompt = raw.substring(idx + 1).trim()
                                if (sched.isNotEmpty() && prompt.isNotEmpty()) s.addCronTask(sched, prompt)
                            }
                            newCron = false
                        },
                    ),
                )
            }

            logPreview?.let { text ->
                val clipLogs = androidx.compose.ui.platform.LocalClipboardManager.current
                Dialog(
                    onDismissRequest = { logPreview = null },
                    title = "诊断日志（最近 80 行）",
                    // 只能看不能带走，加一颗复制全部（贴给别人排查时用得上）
                    neutralAction = CouiDialogAction(
                        text = "复制全部",
                        onClick = {
                            clipLogs.setText(androidx.compose.ui.text.AnnotatedString(text))
                            android.widget.Toast.makeText(ctx, "日志已复制", android.widget.Toast.LENGTH_SHORT).show()
                        },
                    ),
                    confirmAction = CouiDialogAction("关闭", style = CouiButtonStyle.Primary, onClick = { logPreview = null }),
                ) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 360.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp, vertical = 8.dp),
                    ) {
                        androidx.compose.material3.Text(
                            text = text.take(6000),
                            color = cs.onSurface,
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                        )
                    }
                }
            }

            if (newPersona) {
                val personaState = rememberTextFieldState()
                InputDialog(
                    state = personaState,
                    onDismissRequest = { newPersona = false },
                    title = "新增自定义角色",
                    placeholder = "角色名 | 提示词",
                    dismissAction = CouiDialogAction("取消", onClick = { newPersona = false }),
                    confirmAction = CouiDialogAction(
                        text = "添加",
                        style = CouiButtonStyle.Primary,
                        onClick = {
                            val raw = personaState.text.toString().trim()
                            val sepIdx = raw.indexOf('|').let { if (it >= 0) it else raw.indexOf('｜') }
                            if (sepIdx > 0) {
                                val name = raw.substring(0, sepIdx).trim()
                                val prompt = raw.substring(sepIdx + 1).trim()
                                if (name.isNotEmpty() && prompt.isNotEmpty()) {
                                    s.addPersona(name, prompt)
                                }
                            }
                            newPersona = false
                        },
                    ),
                )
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

            if (showLoginDialog) {
                var codeText by remember { mutableStateOf("") }
                val clip = androidx.compose.ui.platform.LocalClipboardManager.current
                Dialog(
                    onDismissRequest = { showLoginDialog = false },
                    title = "Antigravity 登录",
                    dismissAction = CouiDialogAction("关闭", onClick = { showLoginDialog = false }),
                    confirmAction = CouiDialogAction(
                        text = "提交授权码",
                        style = CouiButtonStyle.Primary,
                        onClick = {
                            val code = codeText.trim()
                            if (code.isNotEmpty()) {
                                s.submitOAuthCode(code)
                                showLoginDialog = false
                            }
                        },
                    ),
                ) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            text = if (s.oauthUrl.isNotEmpty()) "打开登录页" else "正在获取登录链接…",
                            style = CouiButtonStyle.Primary,
                            enabled = s.oauthUrl.isNotEmpty(),
                            onClick = {
                                runCatching {
                                    ctx.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse(s.oauthUrl))
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier
                                    .weight(1f)
                                    .clip(CouiShape(12.dp, 3f))
                                    .background(cs.card)
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                            ) {
                                if (codeText.isEmpty()) {
                                    Text(
                                        text = "粘贴 Google 授权码",
                                        kind = CouiTextKind.ItemSummary,
                                        color = cs.onSurfaceVariant,
                                    )
                                }
                                BasicTextField(
                                    value = codeText,
                                    onValueChange = { codeText = it },
                                    singleLine = true,
                                    textStyle = androidx.compose.ui.text.TextStyle(color = cs.onSurface),
                                    cursorBrush = SolidColor(cs.accent),
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                            Button(
                                text = "粘贴",
                                onClick = {
                                    val pasted = runCatching { clip.getText()?.text.orEmpty() }.getOrDefault("")
                                    if (pasted.isNotBlank()) codeText = pasted.trim()
                                },
                            )
                        }
                        if (s.initLog.isNotBlank()) {
                            Text(
                                text = s.initLog,
                                kind = CouiTextKind.GroupFooter,
                                color = cs.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            pendingDeleteFlow?.let { idx ->
                val name = s.savedFlows.getOrNull(idx)?.first ?: "该脚本"
                Dialog(
                    onDismissRequest = { pendingDeleteFlow = null },
                    title = "删除录制脚本",
                    dismissAction = CouiDialogAction("取消", onClick = { pendingDeleteFlow = null }),
                    confirmAction = CouiDialogAction(
                        text = "删除",
                        style = CouiButtonStyle.Primary,
                        onClick = {
                            s.deleteSavedFlow(idx)
                            pendingDeleteFlow = null
                        },
                    ),
                ) {
                    Text(
                        text = "确定删除「$name」吗？删除后无法恢复。",
                        kind = CouiTextKind.ItemSummary,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                    )
                }
            }

            pendingDeleteWorkspace?.let { host ->
                Dialog(
                    onDismissRequest = { pendingDeleteWorkspace = null },
                    title = "删除自定义工作区",
                    dismissAction = CouiDialogAction("取消", onClick = { pendingDeleteWorkspace = null }),
                    confirmAction = CouiDialogAction(
                        text = "删除",
                        style = CouiButtonStyle.Primary,
                        onClick = {
                            s.removeWorkspace(host)
                            pendingDeleteWorkspace = null
                        },
                    ),
                ) {
                    Text(
                        text = "只从列表移除该工作区，磁盘上的文件不会删除。\n\n$host",
                        kind = CouiTextKind.ItemSummary,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                    )
                }
            }

            pendingDeleteMcp?.let { mcp ->
                Dialog(
                    onDismissRequest = { pendingDeleteMcp = null },
                    title = "移除 MCP 服务",
                    dismissAction = CouiDialogAction("取消", onClick = { pendingDeleteMcp = null }),
                    confirmAction = CouiDialogAction(
                        text = "移除",
                        style = CouiButtonStyle.Primary,
                        onClick = {
                            s.mcpRemove(mcp)
                            s.refreshExtras()
                            pendingDeleteMcp = null
                        },
                    ),
                ) {
                    Text(
                        text = "确定移除「$mcp」吗？",
                        kind = CouiTextKind.ItemSummary,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                    )
                }
            }

            if (pendingCleanServer) {
                Dialog(
                    onDismissRequest = { pendingCleanServer = false },
                    title = "清理服务端会话",
                    dismissAction = CouiDialogAction("取消", onClick = { pendingCleanServer = false }),
                    confirmAction = CouiDialogAction(
                        text = "清理",
                        style = CouiButtonStyle.Primary,
                        onClick = {
                            s.cleanServerSessions()
                            pendingCleanServer = false
                        },
                    ),
                ) {
                    Text(
                        text = "将删除服务端保存的会话记录（本机历史保留），确定继续？",
                        kind = CouiTextKind.ItemSummary,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                    )
                }
            }

            deleteAccountTarget?.let { acc ->
                val label = acc.email.ifBlank { acc.displayName.ifBlank { acc.id } }
                Dialog(
                    onDismissRequest = { deleteAccountTarget = null },
                    title = "删除已保存账号",
                    dismissAction = CouiDialogAction("取消", onClick = { deleteAccountTarget = null }),
                    confirmAction = CouiDialogAction(
                        text = "删除",
                        style = CouiButtonStyle.Primary,
                        onClick = {
                            s.removeAccount(acc.id)
                            deleteAccountTarget = null
                        },
                    ),
                ) {
                    Text(
                        text = "确定删除账号 $label 吗？若删除的是当前激活账号，登录状态将变为未登录。",
                        kind = CouiTextKind.ItemSummary,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsLazyList(
    pad: PaddingValues,
    content: LazyListScope.() -> Unit,
) {
    val overscroll = rememberCouiOverscrollEffect()
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        overscrollEffect = overscroll,
        contentPadding = PaddingValues(
            top = pad.calculateTopPadding() + 4.dp,
            bottom = pad.calculateBottomPadding() + 28.dp,
        ),
        content = content,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PermissionHealthCard(s: AgySession, ctx: android.content.Context) {
    val cs = CouiTheme.colorScheme
    val errColor = MaterialTheme.colorScheme.error
    val overlayOk by rememberOverlayGranted()
    val batteryOk by rememberBatteryWhitelisted()
    val checks = listOf(
        Triple("无障碍", s.a11yReady) {
            runCatching {
                ctx.startActivity(Intent(AndroidSettings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        },
        Triple("悬浮窗", overlayOk) {
            runCatching {
                ctx.startActivity(
                    Intent(AndroidSettings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        },
        Triple("电池白名单", batteryOk) {
            runCatching {
                val intent = if (batteryOk) {
                    Intent(AndroidSettings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                } else {
                    Intent(AndroidSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}"))
                }
                ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        },
        Triple("Root", s.suReady) { s.refreshRuntime() },
        Triple("Bridge", s.bridgePort > 0) { s.refreshRuntime() },
        Triple("运行时", s.runtimeReady) { s.refreshRuntime() },
    )
    val okCount = checks.count { it.second }
    val allOk = okCount == checks.size
    Group(title = "健康体检") {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (allOk) "全部能力已就绪" else "有 ${checks.size - okCount} 项待授权/未就绪",
                    kind = CouiTextKind.ItemTitle,
                    color = if (allOk) cs.accent else errColor,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "$okCount/${checks.size}",
                    kind = CouiTextKind.GroupFooter,
                    color = cs.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(10.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                checks.forEach { (label, ok, action) ->
                    val chipColor = if (ok) cs.accent else errColor
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .background(chipColor.copy(alpha = 0.12f), CouiShape(10.dp, 3f))
                            .clickable { action() }
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Icon(
                            imageVector = if (ok) CouiIcons.Filled.ShieldCheck else CouiIcons.Outlined.Info,
                            contentDescription = null,
                            tint = chipColor,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        androidx.compose.material3.Text(
                            text = label,
                            color = chipColor,
                            fontSize = 12.sp,
                            maxLines = 1,
                            softWrap = false,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingIconBadge(
    icon: ImageVector,
    tint: Color = CouiTheme.colorScheme.onSurfaceVariant,
) {
    Icon(
        imageVector = icon,
        contentDescription = null,
        tint = tint,
        modifier = Modifier.size(24.dp),
    )
}

@Composable
internal fun SettingItem(
    title: String,
    value: String,
    valueColor: Color,
    summary: String? = null,
    icon: ImageVector? = null,
    iconTint: Color = CouiTheme.colorScheme.onSurfaceVariant,
    showArrow: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val cs = CouiTheme.colorScheme
    Item(
        icon = icon?.let { vec -> { SettingIconBadge(vec, tint = iconTint) } },
        iconSize = 24.dp,
        title = {
            Text(
                text = title,
                kind = CouiTextKind.ItemTitle,
                color = cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        summary = summary?.let { s ->
            { Text(text = s, kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant) }
        },
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = value,
                    kind = CouiTextKind.ItemValue,
                    color = valueColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (showArrow) {
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        imageVector = CouiIcons.Outlined.Next,
                        contentDescription = null,
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        },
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
    // COUI 规范：弹窗内输入用 textfield.UnderlinedTextField（焦点展开下划线 + 清除按钮），
    // 不再自绘灰底圆角输入块
    UnderlinedTextField(
        modifier = Modifier.fillMaxWidth(),
        value = value,
        onValueChange = onValueChange,
        placeholder = placeholder,
        clearable = value.isNotEmpty(),
    )
}
