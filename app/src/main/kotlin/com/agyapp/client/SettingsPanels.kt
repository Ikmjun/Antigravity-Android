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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import android.content.Context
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


/**
 * 设置页的各个面板（首页、外观、工作区、扩展、MCP、定时、记忆、人格、权限、运行时）。
 * 从 SettingsScreen 里按 SettingsPage 分支整段搬出来的，布局与原来逐行一致，
 * 目的是让 1900 行的单文件变成「入口 + 面板 + 对话框」三块。
 */
/** 设置页「Home」面板 */
@Composable
internal fun HomePanel(
    s: AgySession,
    ctx: Context,
    pad: PaddingValues,
    dlg: SettingsDialogState,
    themeLabel: String,
    cleanVer: String,
    healthOkCount: Int,
    openLogs: () -> Unit,
    onImportSessions: () -> Unit,
    onNavigate: (SettingsPage) -> Unit,
) {
    val cs = CouiTheme.colorScheme
    SettingsLazyList(pad) {
                        item {
                            AccountStatusAndPingCard(
                                s = s,
                                onAddAccount = {
                                    // 先弹登录窗再发起，否则用户看不到任何反馈（PTY 拿链接要十几秒）。
                                    dlg.showLoginDialog = true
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
                                    onClick = { dlg.pickModelDialog = true },
                                )
                                Divider()
                                SettingItem(
                                    title = "角色预设",
                                    value = s.currentPersona().name,
                                    valueColor = cs.onSurfaceVariant,
                                    icon = CouiIcons.Outlined.ListFilter,
                                    showArrow = true,
                                    onClick = { onNavigate(SettingsPage.Personas) },
                                )
                                Divider()
                                SettingItem(
                                    title = "长期记忆库",
                                    value = "${s.memories.size} 条",
                                    valueColor = cs.onSurfaceVariant,
                                    icon = CouiIcons.Outlined.LayoutSpliced,
                                    showArrow = true,
                                    onClick = { onNavigate(SettingsPage.Memory) },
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
                                        onNavigate(SettingsPage.Extensions)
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
                                        onNavigate(SettingsPage.Mcp)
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
                                            dlg.newCron = true
                                        } else {
                                            onNavigate(SettingsPage.Cron)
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
                                    onClick = { onNavigate(SettingsPage.Agents) },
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
                                        onClick = { dlg.pendingDeleteFlow = idx },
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
                                    onClick = { onNavigate(SettingsPage.Appearance) },
                                )
                                Divider()
                                SettingItem(
                                    title = "工作区与账号",
                                    value = s.work.label,
                                    valueColor = cs.onSurfaceVariant,
                                    icon = CouiIcons.Outlined.ListFilter,
                                    showArrow = true,
                                    onClick = { onNavigate(SettingsPage.Workspace) },
                                )
                                Divider()
                                SettingItem(
                                    title = "网络代理",
                                    value = if (s.proxyUrl.isBlank()) "未配置" else "已配置",
                                    valueColor = if (s.proxyUrl.isBlank()) cs.onSurfaceVariant else cs.accent,
                                    icon = CouiIcons.Outlined.CloudLink,
                                    showArrow = true,
                                    onClick = { dlg.editProxy = true },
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
                                    onClick = { onNavigate(SettingsPage.Permissions) },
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
                                    onClick = { onNavigate(SettingsPage.Runtime) },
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
}

/** 设置页「Appearance」面板 */
@Composable
internal fun AppearancePanel(
    s: AgySession,
    ctx: Context,
    pad: PaddingValues,
    dlg: SettingsDialogState,
    themeLabel: String,
    cleanVer: String,
    healthOkCount: Int,
    openLogs: () -> Unit,
    onImportSessions: () -> Unit,
    onNavigate: (SettingsPage) -> Unit,
) {
    val cs = CouiTheme.colorScheme
    SettingsLazyList(pad) {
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
}

/** 设置页「Workspace」面板 */
@Composable
internal fun WorkspacePanel(
    s: AgySession,
    ctx: Context,
    pad: PaddingValues,
    dlg: SettingsDialogState,
    themeLabel: String,
    cleanVer: String,
    healthOkCount: Int,
    openLogs: () -> Unit,
    onImportSessions: () -> Unit,
    onNavigate: (SettingsPage) -> Unit,
) {
    val cs = CouiTheme.colorScheme
    SettingsLazyList(pad) {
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
                                    onClick = { dlg.newWorkspace = true },
                                )
                                s.workspaces.drop(4).forEach { w ->
                                    Divider()
                                    SettingItem(
                                        title = "自定义 · ${w.label}",
                                        summary = w.host,
                                        value = "删除",
                                        valueColor = cs.accent,
                                        onClick = { dlg.pendingDeleteWorkspace = w.host },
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
                                        dlg.showLoginDialog = true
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
                                                    color = CouiDestructive,
                                                    modifier = Modifier.clickable { dlg.deleteAccountTarget = acc },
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
                                    onClick = { dlg.newAccount = true },
                                )
                            }
                        }
                    }
}

/** 设置页「Extensions」面板 */
@Composable
internal fun ExtensionsPanel(
    s: AgySession,
    ctx: Context,
    pad: PaddingValues,
    dlg: SettingsDialogState,
    themeLabel: String,
    cleanVer: String,
    healthOkCount: Int,
    openLogs: () -> Unit,
    onImportSessions: () -> Unit,
    onNavigate: (SettingsPage) -> Unit,
) {
    val cs = CouiTheme.colorScheme
    SettingsLazyList(pad) {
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
                                            valueColor = if (enabled) cs.onSurfaceVariant else CouiDestructive,
                                            onClick = { s.toggleSkill(name) },
                                        )
                                    }
                                }
                            }
                        }

                        item { PluginManagerPanel(s) }
                    }
}

/** 设置页「Mcp」面板 */
@Composable
internal fun McpPanel(
    s: AgySession,
    ctx: Context,
    pad: PaddingValues,
    dlg: SettingsDialogState,
    themeLabel: String,
    cleanVer: String,
    healthOkCount: Int,
    openLogs: () -> Unit,
    onImportSessions: () -> Unit,
    onNavigate: (SettingsPage) -> Unit,
) {
    val cs = CouiTheme.colorScheme
    SettingsLazyList(pad) {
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
                                        valueColor = CouiDestructive,
                                        onClick = { dlg.pendingDeleteMcp = mcp },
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
                                    onClick = { dlg.newMcp = true },
                                )
                            }
                        }
                    }
}

/** 设置页「Cron」面板 */
@Composable
internal fun CronPanel(
    s: AgySession,
    ctx: Context,
    pad: PaddingValues,
    dlg: SettingsDialogState,
    themeLabel: String,
    cleanVer: String,
    healthOkCount: Int,
    openLogs: () -> Unit,
    onImportSessions: () -> Unit,
    onNavigate: (SettingsPage) -> Unit,
) {
    val cs = CouiTheme.colorScheme
    SettingsLazyList(pad) {
                        item {
                            val fmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()) }
                            Group(title = "定时任务（${s.cronTasks.size}）") {
                                SettingItem(
                                    title = "添加定时任务",
                                    value = "新增",
                                    valueColor = cs.accent,
                                    onClick = { dlg.newCron = true },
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
                                        valueColor = CouiDestructive,
                                        onClick = { s.removeCronTask(task.id) },
                                    )
                                }
                            }
                        }
                        item {
                            CronHistoryCard()
                        }
                    }
}

/** 设置页「Memory」面板 */
@Composable
internal fun MemoryPanel(
    s: AgySession,
    ctx: Context,
    pad: PaddingValues,
    dlg: SettingsDialogState,
    themeLabel: String,
    cleanVer: String,
    healthOkCount: Int,
    openLogs: () -> Unit,
    onImportSessions: () -> Unit,
    onNavigate: (SettingsPage) -> Unit,
) {
    val cs = CouiTheme.colorScheme
    SettingsLazyList(pad) {
                        item {
                            Group(
                                title = "长期记忆库（${s.memories.size}）",
                                footer = "长期记忆会在每次对话中自动注入，帮助助手记住你的偏好与常用背景。",
                            ) {
                                SettingItem(
                                    title = "添加长期记忆",
                                    value = "新增",
                                    valueColor = cs.accent,
                                    onClick = { dlg.newMemory = true },
                                )
                                s.memories.forEach { mem ->
                                    Divider()
                                    SettingItem(
                                        title = mem.content,
                                        value = "删除",
                                        valueColor = CouiDestructive,
                                        onClick = { s.removeMemory(mem.id) },
                                    )
                                }
                            }
                        }
                    }
}

/** 设置页「Personas」面板 */
@Composable
internal fun PersonasPanel(
    s: AgySession,
    ctx: Context,
    pad: PaddingValues,
    dlg: SettingsDialogState,
    themeLabel: String,
    cleanVer: String,
    healthOkCount: Int,
    openLogs: () -> Unit,
    onImportSessions: () -> Unit,
    onNavigate: (SettingsPage) -> Unit,
) {
    val cs = CouiTheme.colorScheme
    SettingsLazyList(pad) {
                        item {
                            Group(
                                title = "角色与提示词预设（${s.personas.size}）",
                                footer = "选中的角色提示词会在新对话首轮自动注入，不影响聊天界面显示。",
                            ) {
                                SettingItem(
                                    title = "新增自定义角色",
                                    value = "新增",
                                    valueColor = cs.accent,
                                    onClick = { dlg.newPersona = true },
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
                                                        color = CouiDestructive,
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
}

/** 设置页「Permissions」面板 */
@Composable
internal fun PermissionsPanel(
    s: AgySession,
    ctx: Context,
    pad: PaddingValues,
    dlg: SettingsDialogState,
    themeLabel: String,
    cleanVer: String,
    healthOkCount: Int,
    openLogs: () -> Unit,
    onImportSessions: () -> Unit,
    onNavigate: (SettingsPage) -> Unit,
) {
    val cs = CouiTheme.colorScheme
    SettingsLazyList(pad) {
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
}

/** 设置页「Runtime」面板 */
@Composable
internal fun RuntimePanel(
    s: AgySession,
    ctx: Context,
    pad: PaddingValues,
    dlg: SettingsDialogState,
    themeLabel: String,
    cleanVer: String,
    healthOkCount: Int,
    openLogs: () -> Unit,
    onImportSessions: () -> Unit,
    onNavigate: (SettingsPage) -> Unit,
) {
    val cs = CouiTheme.colorScheme
    SettingsLazyList(pad) {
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
                                    onClick = { dlg.showChangelog = true },
                                )
                                Divider()
                                SettingItem(
                                    title = "Linux 独立环境",
                                    value = "管理",
                                    valueColor = cs.accent,
                                    onClick = { onNavigate(SettingsPage.LinuxEnv) },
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
                                    onClick = { dlg.editOrchestrator = true },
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
                                    onClick = { dlg.pendingCleanServer = true },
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
                                            onClick = { onImportSessions() },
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
}
