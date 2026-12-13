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

    fun applyMode(target: Boolean) {
        // 切换前先把当前环境的账号搬到目标环境，否则切过去就是「未登录」
        val moved = runCatching { AccountSync.syncBeforeSwitch(ctx, target) }.getOrDefault(0)
        RuntimeEnv.setRootMode(ctx, target)
        rootMode = target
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
                        "数据在 /data/local/tmp，命令以 root 执行"
                    else
                        "数据在应用沙箱，不调用 su",
                    kind = CouiTextKind.ItemSummary,
                    color = cs.onSurfaceVariant,
                )
            },
            trailing = {
                com.itos.coui.switch.Switch(
                    checked = rootMode,
                    onCheckedChange = { applyMode(it) },
                )
            },
        )

        Divider()
        Item(
            title = { Text(text = "当前落点", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
            trailing = {
                Text(
                    text = if (rootMode) "root" else "沙箱",
                    kind = CouiTextKind.ItemValue,
                    color = cs.onSurfaceVariant,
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
                                probe = r.take(120)
                                running = false
                            }.start()
                        }
                    },
                    enabled = !running,
                )
            }
        }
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
    SettingsLazyList(pad) {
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
                                val toolCount = s.sessions.sumOf { sess -> sess.turns.sumOf { t -> t.tools.size } }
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
                                Divider()
                                val ossSheet = remember { mutableStateOf(false) }
                                SettingItem(
                                    title = "开源许可",
                                    value = "${OssLicenses.components.size} 项",
                                    valueColor = cs.onSurfaceVariant,
                                    icon = CouiIcons.Outlined.Info,
                                    showArrow = true,
                                    onClick = { ossSheet.value = true },
                                )
                                OssLicensesSheet(visible = ossSheet)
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
                            Group(
                                title = "OAuth 账号管理",
                                // 凭证过期时在组底部说明原因，避免只看到一句「未登录」不知为何
                                footer = when (s.credentialState) {
                                    CredentialState.Expired, CredentialState.Corrupt ->
                                        "${s.credentialEmail.ifBlank { "当前账号" }} 的登录凭据已失效。" +
                                            "Google 的访问令牌只有 1 小时有效期，到期后需要连上 Google 自动续期；" +
                                            "续期失败通常是网络无法访问 Google 服务器，请检查网络或代理后重新登录。"
                                    else -> null
                                },
                            ) {
                                SettingItem(
                                    title = "OAuth 登录状态",
                                    value = when {
                                        s.oauthInProgress -> "登录中…"
                                        // 过期/损坏用红字点明，不再笼统地说「未登录」
                                        s.credentialState == CredentialState.Expired -> "登录已过期"
                                        s.credentialState == CredentialState.Corrupt -> "凭证损坏"
                                        s.authReady -> "已登录（重新授权）"
                                        else -> "未登录（点此登录）"
                                    },
                                    valueColor = when {
                                        s.authReady -> cs.onSurfaceVariant
                                        s.credentialState == CredentialState.Expired ||
                                            s.credentialState == CredentialState.Corrupt -> CouiDestructive
                                        else -> cs.accent
                                    },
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
