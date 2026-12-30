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
import com.itos.coui.icon.Icon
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
import androidx.compose.runtime.rememberUpdatedState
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
import com.agyapp.client.scheduler.ScheduledTaskStore
import com.itos.coui.button.Button
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.CouiSingleChoiceItem
import com.itos.coui.dialog.Dialog
import com.itos.coui.dialog.InputDialog
import com.itos.coui.dialog.SingleChoiceDialog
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
import com.itos.coui.button.CouiButtonColors


/** 设置页首页/外观/工作区面板。从 SettingsScreen 的 SettingsPage 分支整段搬出来，布局未改动。 */

/** 设置页「Home」面板 */
/**
 * 运行时环境：Root / 免 Root 切换。
 * Root：/data/local/tmp + su，全功能（跑原生二进制、装插件、改系统）。
 * 免 Root：App 私有沙箱 + 不调 su，文件/账号/插件管理可用；执行 agent 二进制需 Shizuku。
 */
@Composable
private fun RuntimeModeCard(s: AgySession) {
    val cs = CouiTheme.colorScheme
    val ctx = LocalContext.current
    var rootMode by remember { mutableStateOf(RuntimeEnv.rootMode) }
    var pendingMode by remember { mutableStateOf<Boolean?>(null) }
    var switching by remember { mutableStateOf(false) }

    fun applyMode(target: Boolean) {
        if (switching) return
        switching = true
        Thread {
            // 切换前先把当前环境的账号搬到目标环境，否则切过去就是「未登录」
            val moved = runCatching { AccountSync.syncBeforeSwitch(ctx, target) }.getOrDefault(0)
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                RuntimeEnv.setRootMode(ctx, target)
                rootMode = target
                switching = false
                s.client?.stop(); s.client = null
                s.refreshRuntime()
                s.refreshAccounts()
                val where = if (target) "Root 环境" else "免 Root 环境"
                val msg = when {
                    moved > 0 -> "已切到$where，同步了 $moved 个账号"
                    AccountSync.countTargetAccounts() > 0 -> "已切到$where"
                    else -> "已切到$where（尚无账号，需登录一次）"
                }
                android.widget.Toast.makeText(ctx, msg, android.widget.Toast.LENGTH_SHORT).show()
            }
        }.start()
    }

    Group(
        title = "运行时环境",
        footer = if (rootMode) null else "免 Root 环境执行 agent 需 Shizuku 保持运行",
    ) {
        // 开关行：COUI 规范用 Switch 放在 trailing，而不是整行点击
        Item(
            title = {
                Text(
                    text = if (rootMode) "Root 环境" else "免 Root 环境",
                    kind = CouiTextKind.ItemTitle,
                    color = cs.onSurface,
                )
            },
            summary = {
                Text(
                    text = if (rootMode)
                        "当前落点 root · 数据在 /data/local/tmp，命令以 root 执行"
                    else
                        "当前落点沙箱 · 数据在应用沙箱，不调用 su",
                    kind = CouiTextKind.ItemSummary,
                    color = cs.onSurfaceVariant,
                )
            },
            trailing = {
                com.itos.coui.switch.Switch(
                    checked = rootMode,
                    onCheckedChange = { pendingMode = it },
                    enabled = !switching,
                )
            },
        )


        if (!rootMode) {
            Divider()
            Item(
                title = {
                    Text(
                        text = if (ShizukuShell.state == 2) "Shizuku" else "Shizuku 未就绪",
                        kind = CouiTextKind.ItemTitle,
                        color = cs.onSurface,
                    )
                },
                summary = {
                    Text(
                        text = ShizukuShell.statusText,
                        kind = CouiTextKind.ItemSummary,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                trailing = {
                    if (ShizukuShell.state == 2) {
                        Text(text = "已授权", kind = CouiTextKind.ItemValue, color = cs.accent)
                    } else {
                        Text(text = "去授权", kind = CouiTextKind.ItemValue, color = cs.accent)
                    }
                },
                onClick = {
                    if (ShizukuShell.state != 2) ShizukuShell.requestPermission()
                    ShizukuShell.refresh()
                },
                enabled = ShizukuShell.state != 2,
            )

            if (ShizukuShell.state == 2) {
                Divider()
                var probe by remember { mutableStateOf<String?>(null) }
                var running by remember { mutableStateOf(false) }
                Item(
                    title = {
                        Text(
                            text = if (running) "自检中…" else "自检",
                            kind = CouiTextKind.ItemTitle,
                            color = cs.onSurface,
                        )
                    },
                    summary = {
                        Text(
                            text = probe ?: "用 Shizuku 执行 id 与二进制，验证链路",
                            kind = CouiTextKind.ItemSummary,
                            color = if (probe != null) cs.accent else cs.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    onClick = {
                        if (!running) {
                            running = true
                            Thread {
                                val r = runCatching {
                                    val p = ShizukuShell.exec(
                                        "id -u; echo /; ${RuntimeEnv.nativeBin()} --version 2>&1 | head -1",
                                    )
                                    val out = p.inputStream.bufferedReader().readText().trim()
                                    p.waitFor()
                                    out.replace('\n', ' ')
                                }.getOrElse { "失败：${it.message}" }
                                android.os.Handler(android.os.Looper.getMainLooper()).post {
                                    probe = r.take(120)
                                    running = false
                                }
                            }.start()
                        }
                    },
                    enabled = !running,
                )
            }
        }
    }

    pendingMode?.let { target ->
        Dialog(
            onDismissRequest = { if (!switching) pendingMode = null },
            title = "切换运行时环境",
            message = if (target) "将切换到 Root 环境：会停止当前会话连接，并把账号数据同步到 /data/local/tmp。"
            else "将切换到免 Root 环境：会停止当前会话连接，并把账号数据同步到应用沙箱。",
            dismissAction = CouiDialogAction("取消", onClick = { if (!switching) pendingMode = null }),
            confirmAction = CouiDialogAction(
                text = "切换",
                style = CouiButtonStyle.Primary,
                enabled = !switching,
                onClick = {
                    pendingMode = null
                    applyMode(target)
                },
            ),
        )
    }
}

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
    var searchQuery by remember { mutableStateOf("") }
    var searchExpanded by remember { mutableStateOf(false) }
    val searchActive = searchExpanded || searchQuery.isNotBlank()
    if (searchActive) {
        // 搜索激活时，返回键先收起搜索，而不是直接退出设置
        BackHandler {
            searchExpanded = false
            searchQuery = ""
        }
    }
    val toolCount = remember(s.sessions) { s.sessions.sumOf { sess -> sess.turns.sumOf { t -> t.tools.size } } }
    val subagentCount = SubagentTracker.snapshot().size
    val navTo by rememberUpdatedState(onNavigate)
    val latestOpenLogs by rememberUpdatedState(openLogs)
    val searchEntries = remember(
        toolCount, subagentCount, s.memories.size, s.mcpServers.size, s.proxyUrl,
        s.virtualDisplayMode, healthOkCount, s.backendId, s.activePersonaId, s.savedFlows.size,
    ) {
        listOf(
            SettingsSearchEntry("外观与主题", "设置 · 通用", "主题、字号与界面缩放", "主题 深色 浅色 外观 字体 字号 缩放", { navTo(SettingsPage.Appearance) }),
            SettingsSearchEntry("工作区", "设置 · 通用", "切换或管理自定义工作区", "工作区 目录 路径 workspace", { navTo(SettingsPage.Workspace) }),
            SettingsSearchEntry("网络代理", "设置 · 通用", if (s.proxyUrl.isBlank()) "未配置" else "已配置", "代理 网络 proxy http https", { dlg.editProxy = true }),
            SettingsSearchEntry("高级", "设置 · 通用", "分屏、录制脚本、Bridge、超级岛、账号工具", "高级 控机 bridge 录制 脚本 超级岛 日志 分屏", { navTo(SettingsPage.Advanced) }),
            SettingsSearchEntry("录制脚本", "设置 · 高级", if (s.savedFlows.isEmpty()) "暂无" else "${s.savedFlows.size} 条", "录制 脚本 flow 自动化 回放", { navTo(SettingsPage.Flows) }),
            SettingsSearchEntry("角色预设", "设置 · 对话与记忆", s.currentPersona().name, "角色 persona 人设 提示词", { navTo(SettingsPage.Personas) }),
            SettingsSearchEntry("长期记忆库", "设置 · 对话与记忆", "${s.memories.size} 条", "记忆 memory 长期", { navTo(SettingsPage.Memory) }),
            SettingsSearchEntry("编辑记忆文件", "设置 · 对话与记忆", "全屏编辑 MEMORY.md", "记忆 编辑 memory 文件 原文", { navTo(SettingsPage.MemoryEditor) }),
            SettingsSearchEntry("新增记忆", "设置 · 对话与记忆", "快速追加一条核心记忆", "记忆 新增 添加 memory 条目", { navTo(SettingsPage.MemoryAdd) }),
            SettingsSearchEntry("输入模板", "设置 · 对话与记忆", "${PromptTemplateStore.load(ctx).size} 个", "输入 模板 prompt 快捷", { navTo(SettingsPage.PromptTemplates) }),
            SettingsSearchEntry("工具与开关", "设置 · 扩展与任务", if (toolCount == 0) "暂无调用记录" else "已调用 $toolCount 次", "工具 tools 调用 统计", { navTo(SettingsPage.Tools) }),
            SettingsSearchEntry("扩展", "设置 · 扩展与任务", "Skill、插件与市场", "扩展 skill 插件 市场 plugin", { navTo(SettingsPage.Extensions) }),
            SettingsSearchEntry("插件市场", "设置 · 扩展与任务", "浏览可安装的插件", "插件 市场 plugin market 安装", { navTo(SettingsPage.PluginMarket) }),
            SettingsSearchEntry("MCP 服务", "设置 · 扩展与任务", if (s.mcpServers.isEmpty()) "未配置" else "${s.mcpServers.size} 项", "mcp 服务 服务器", { navTo(SettingsPage.Mcp) }),
            SettingsSearchEntry("定时任务", "设置 · 扩展与任务", "定时或周期执行的任务", "定时 任务 计划 cron 定时任务", { navTo(SettingsPage.Cron) }),
            SettingsSearchEntry("AI 后端", "设置 · 扩展与任务", Backends.active(ctx).label, "后端 backend codex claude gemini opencode acp 模型", { navTo(SettingsPage.Backends) }),
            SettingsSearchEntry("模型提供商", "设置 · 扩展与任务", "OpenAI 兼容接口", "openai 兼容 模型提供商 provider 接口", { navTo(SettingsPage.OpenAiCompat) }),
            SettingsSearchEntry("子代理", "设置 · 扩展与任务", if (subagentCount == 0) "查看" else "$subagentCount 条记录", "子代理 subagent 任务 活动 记录", { navTo(SettingsPage.Subagents) }),
            SettingsSearchEntry("后台虚拟屏执行", "设置 · 控机与虚拟屏", if (s.virtualDisplayMode) "已允许" else "未允许", "虚拟屏 后台 控机 vdisplay", { navTo(SettingsPage.Permissions) }),
            SettingsSearchEntry("权限与安全", "设置 · 权限与安全", "$healthOkCount/$healthTotal 就绪", "后台保活 省电策略 无限制 权限 安全 审批 模式 无障碍 悬浮窗 电池 白名单 权限模式", { navTo(SettingsPage.Permissions) }),
            SettingsSearchEntry("模型编排（双模型）", "设置 · 权限与安全", "规划模型 + 执行模型", "模型 编排 orchestrator 规划 执行", { dlg.editOrchestrator = true }),
            SettingsSearchEntry("运行环境与备份", "设置 · 运行环境与关于", "版本、更新运行时、备份与还原", "版本 更新 重装 运行时 备份 还原 linux", { navTo(SettingsPage.Runtime) }),
            SettingsSearchEntry("Linux 独立环境", "设置 · 运行环境与关于", "Ubuntu 容器工具链", "linux ubuntu 容器 node python ffmpeg", { navTo(SettingsPage.LinuxEnv) }),
            SettingsSearchEntry("关于应用", "设置 · 运行环境与关于", "版本、更新检查与开源许可", "关于 版本 更新 许可 致谢", { navTo(SettingsPage.About) }),
            SettingsSearchEntry("用量统计", "设置 · 运行环境与关于", "近 7 天调用次数与耗时", "用量 统计 预算 tokens usage", { navTo(SettingsPage.UsageStats) }),
            SettingsSearchEntry("CLI 更新日志", "设置 · 运行环境与关于", "查看运行时更新记录", "cli 更新 日志 changelog", { navTo(SettingsPage.CliChangelog) }),
            SettingsSearchEntry("诊断与崩溃日志", "设置 · 高级", "查看近期运行日志", "日志 崩溃 诊断 log", { latestOpenLogs() }),
            SettingsSearchEntry("清理服务端会话", "设置 · 权限与安全", "删除服务端保存的会话记录", "清理 服务端 会话", { dlg.pendingCleanServer = true }),
        )
    }

    SettingsLazyList(pad) {
        item {
            SettingsSearchField(
                query = searchQuery,
                onQueryChange = { searchQuery = it },
                expanded = searchExpanded,
                onExpandedChange = { expanded ->
                    searchExpanded = expanded
                    if (!expanded) searchQuery = ""
                },
            )
        }
        if (searchActive) {
            item {
                SettingsSearchResults(query = searchQuery, entries = searchEntries) { hit ->
                    searchQuery = ""
                    searchExpanded = false
                    hit.action()
                }
            }
        }
        if (!searchActive) {
        item {
            RuntimeModeCard(s = s)
        }
        item {
            AccountStatusAndPingCard(
                s = s,
                onAddAccount = {
                    // 先弹登录窗再发起，否则用户看不到任何反馈（PTY 拿链接要十几秒）。
                    dlg.showLoginDialog = true
                    s.addNewAccount()
                },
                onRequestDeleteAccount = { acc ->
                    dlg.deleteAccountTarget = acc
                },
            )
        }
        item {
            Group(
                title = "对话与记忆",
                footer = "角色设定仅在新会话首轮生效；长期记忆核心区每轮都会注入",
            ) {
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
                SettingItem(
                    title = "输入模板",
                    value = "${PromptTemplateStore.load(ctx).size} 个",
                    valueColor = cs.onSurfaceVariant,
                    icon = CouiIcons.Outlined.Pen,
                    showArrow = true,
                    onClick = { onNavigate(SettingsPage.PromptTemplates) },
                )
                Divider()
                val keepImgState = androidx.compose.runtime.remember {
                    androidx.compose.runtime.mutableStateOf(keepRecentImagesEnabled(ctx))
                }
                val toggleKeepImg: (Boolean) -> Unit = { v ->
                    keepImgState.value = v
                    chatPrefs(ctx).edit().putBoolean("keep_recent_images", v).apply()
                }
                Item(
                    title = { Text(text = "历史消息保留图片", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
                    summary = {
                        Text(
                            text = if (keepImgState.value)
                                "追问旧图时随历史重发最近 2 条图片（多耗视觉 token，适用于 OpenAI 兼容协议）"
                            else "历史仅发文字，图片仅本轮发送（更省 token）",
                            kind = CouiTextKind.ItemSummary,
                            color = cs.onSurfaceVariant,
                        )
                    },
                    trailing = {
                        Switch(checked = keepImgState.value, onCheckedChange = toggleKeepImg)
                    },
                    onClick = { toggleKeepImg(!keepImgState.value) },
                )
            }
        }

        item {
            val mcpMissing = s.mcpServers.isEmpty()
            val pluginMissing = s.pluginCount.isBlank() || s.pluginCount == "未安装"
            Group(
                title = "扩展与任务",
                headerActions = {
                    if (mcpMissing || pluginMissing) {
                        GroupStatusDot(cs.onSurfaceVariant.copy(alpha = 0.5f))
                    }
                },
            ) {
                SettingItem(
                    title = "工具与开关",
                    value = if (toolCount == 0) "暂无调用记录" else "已调用 $toolCount 次",
                    valueColor = cs.onSurfaceVariant,
                    icon = CouiIcons.Filled.ShieldCheck,
                    showArrow = true,
                    onClick = { onNavigate(SettingsPage.Tools) },
                )
                Divider()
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
                    icon = CouiIcons.Filled.CloudData,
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
                    value = ScheduledTaskStore.load(ctx).size.let { if (it == 0) "未配置" else "$it 项" },
                    valueColor = cs.onSurfaceVariant,
                    icon = CouiIcons.Filled.Bell,
                    showArrow = true,
                    // 一律进定时任务页：以前任务为空时这里弹的是旧的「Cron 表达式 | 指令」输入框，
                    // 既不是列表页也建不出新体系的任务，等于这个功能没有入口。
                    onClick = { onNavigate(SettingsPage.Cron) },
                )

                Divider()
                SettingItem(
                    title = "AI 后端",
                    value = Backends.active(ctx).label,
                    valueColor = if (s.backendId != Backends.DEFAULT_ID) cs.accent else cs.onSurfaceVariant,
                    icon = CouiIcons.Filled.SettingDetail,
                    showArrow = true,
                    onClick = { onNavigate(SettingsPage.Backends) },
                )
                Divider()
                val subCount = SubagentTracker.snapshot().size
                SettingItem(
                    title = "子代理",
                    value = if (subCount == 0) "查看" else "$subCount 条记录",
                    valueColor = cs.onSurfaceVariant,
                    icon = CouiIcons.Filled.Users,
                    showArrow = true,
                    onClick = { onNavigate(SettingsPage.Subagents) },
                )
            }
        }

        item {
            Group(title = "控机与虚拟屏") {
                Item(
                    icon = { SettingIconBadge(CouiIcons.Outlined.Photo) },
                    iconSize = 24.dp,
                    title = { Text(text = "后台虚拟屏执行", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
                    summary = {
                        Text(
                            text = if (s.virtualDisplayMode)
                                "已允许：仅在需要时创建虚拟屏"
                            else "在后台虚拟屏执行界面操作，不打断前台",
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
                SettingItem(
                    title = "高级",
                    value = "分屏 · 录制脚本 · Bridge",
                    valueColor = cs.onSurfaceVariant,
                    icon = CouiIcons.Filled.GridSliders,
                    showArrow = true,
                    onClick = { onNavigate(SettingsPage.Advanced) },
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
            val healthOk = healthOkCount >= healthTotal
            Group(
                title = "权限与安全",
                headerActions = {
                    GroupStatusDot(if (healthOk) ThemeTokens.success(CouiTheme.isDark) else ThemeTokens.warning(CouiTheme.isDark))
                },
            ) {
                SettingItem(
                    title = "权限健康与安全策略",
                    value = "$healthOkCount/$healthTotal 就绪",
                    valueColor = if (healthOk) cs.onSurfaceVariant else cs.accent,
                    icon = CouiIcons.Filled.ShieldUser,
                    showArrow = true,
                    onClick = { onNavigate(SettingsPage.Permissions) },
                )
            }
        }

        item {
            Group(title = "运行环境与关于", footer = "本地运行 · 当前版本 $cleanVer") {
                SettingItem(
                    title = "运行环境与备份更新",
                    value = cleanVer,
                    valueColor = cs.onSurfaceVariant,
                    icon = CouiIcons.Outlined.Setting,
                    showArrow = true,
                    onClick = { onNavigate(SettingsPage.Runtime) },
                )
                Divider()
                val latestVer = AppUpdateCheck.latest(ctx)
                val curAppVer = remember(ctx) { appVersion(ctx) }
                val hasNewVer = latestVer.isNotBlank() && compareVersion(latestVer, curAppVer) > 0
                SettingItem(
                    title = "关于应用",
                    value = if (hasNewVer) "发现新版本 $latestVer" else "版本 / 更新 / 许可",
                    valueColor = if (hasNewVer) cs.accent else cs.onSurfaceVariant,
                    icon = CouiIcons.Outlined.Info,
                    showArrow = true,
                    onClick = { onNavigate(SettingsPage.About) },
                )
            }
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
                                            text = "界面缩放",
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
                        item {
                            Group(title = "对话输入") {
                                Item(
                                    title = { Text(text = "Enter 键发送", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
                                    summary = {
                                        Text(
                                            text = if (AppPrefs.enterToSend) "按 Enter 直接发送，Shift+Enter 换行" else "Enter 换行，用右侧按钮发送",
                                            kind = CouiTextKind.ItemSummary,
                                            color = cs.onSurfaceVariant,
                                        )
                                    },
                                    trailing = {
                                        Switch(
                                            checked = AppPrefs.enterToSend,
                                            onCheckedChange = { AppPrefs.updateEnterToSend(ctx, it) },
                                        )
                                    },
                                    onClick = { AppPrefs.updateEnterToSend(ctx, !AppPrefs.enterToSend) },
                                )
                            }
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
                            Group(
                                title = "全部工作区（${s.workspaces.size} 个）",
                                footer = "点击任意一项切换当前工作区；切换后会重建会话连接，新会话使用所选工作区",
                            ) {
                                s.workspaces.forEachIndexed { idx, w ->
                                    if (idx > 0) Divider()
                                    val current = w.host == s.work.host
                                    val builtin = w.host in s.builtinHosts
                                    Item(
                                        title = {
                                            Text(
                                                text = if (current) "✓ ${w.label}" else w.label,
                                                kind = CouiTextKind.ItemTitle,
                                                color = cs.onSurface,
                                            )
                                        },
                                        summary = {
                                            Text(
                                                text = w.host,
                                                kind = CouiTextKind.ItemSummary,
                                                color = cs.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        },
                                        trailing = {
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            ) {
                                                if (current) {
                                                    Text(text = "当前", kind = CouiTextKind.ItemValue, color = cs.accent)
                                                }
                                                if (!builtin) {
                                                    Button(
                                                        text = "删除",
                                                        style = CouiButtonStyle.Transparent,
                                                        colors = CouiButtonColors(
                                                            Color.Transparent,
                                                            CouiDestructive,
                                                            Color.Transparent,
                                                            CouiDestructive.copy(alpha = 0.4f),
                                                        ),
                                                        onClick = { dlg.pendingDeleteWorkspace = w.host },
                                                    )
                                                }
                                            }
                                        },
                                        onClick = {
                                            if (!current) {
                                                s.selectWorkspace(w.host)
                                                android.widget.Toast.makeText(
                                                    ctx,
                                                    "已切换到工作区：${w.label}",
                                                    android.widget.Toast.LENGTH_SHORT,
                                                ).show()
                                            }
                                        },
                                    )
                                }
                                Divider()
                                Item(
                                    title = { Text(text = "添加自定义工作区", kind = CouiTextKind.ItemTitle, color = cs.accent) },
                                    summary = { Text(text = "填写名称与设备上的绝对路径", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant) },
                                    trailing = { Text(text = "新增", kind = CouiTextKind.ItemValue, color = cs.accent) },
                                    onClick = { onNavigate(SettingsPage.AddWorkspace) },
                                )
                            }
                        }
                    }
}
