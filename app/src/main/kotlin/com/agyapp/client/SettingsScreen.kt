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
import androidx.compose.animation.core.FastOutSlowInEasing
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
import androidx.compose.foundation.layout.widthIn
import com.itos.coui.icon.Icon
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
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
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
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
import com.itos.coui.icons.CouiIcons
import com.itos.coui.layout.Divider
import com.itos.coui.layout.Footer
import com.itos.coui.layout.Group
import com.itos.coui.layout.Item
import com.itos.coui.layout.Scaffold
import com.itos.coui.menu.ProvideCouiMenuBackdrop
import com.itos.coui.scroll.rememberCouiOverscrollEffect
import com.itos.coui.segmentbutton.SegmentedControl
import com.itos.coui.slider.Slider
import com.itos.coui.switch.Switch
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.textfield.UnderlinedTextField
import com.itos.coui.theme.CouiTheme
import com.itos.coui.topappbar.CouiTopAppBarDefaults
import com.itos.coui.topappbar.LargeTopAppBar
import com.itos.coui.topappbar.TopAppBar
import com.itos.coui.topappbar.TopAppBarButton
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

internal enum class SettingsPage(val title: String, val depth: Int = 1) {
    Home("设置", depth = 0),
    Appearance("外观与主题"),
    Workspace("工作区"),
    Extensions("扩展"),
    Tools("工具与开关"),
    PluginMarket("插件市场"),
    Mcp("MCP 服务"),
    Cron("定时任务"),
    Memory("长期记忆库"),
    MemoryEditor("编辑记忆文件", depth = 2),
    MemoryAdd("新增记忆", depth = 2),
    Personas("角色与提示词预设"),
    Permissions("权限与安全"),
    Backends("AI 后端"),
    Runtime("运行环境与备份"),
    LinuxEnv("Linux 环境"),
    DiagnosticLogs("诊断日志", depth = 2),
    CliChangelog("CLI 更新日志", depth = 2),
    AddPersona("新增自定义角色", depth = 2),
    AddMcp("添加 MCP 服务", depth = 2),
    AddWorkspace("添加自定义工作区", depth = 2),
    Advanced("高级"),
    Flows("录制脚本"),
    PromptTemplates("输入模板"),
    OpenAiCompat("模型提供商"),
    CustomProviderEditor("自定义提供商", depth = 2),
    UsageStats("用量统计"),
    Subagents("子代理"),
    About("关于应用"),
}

@Composable
internal fun SettingsScreen(
    s: AgySession,
    initialPage: SettingsPage = SettingsPage.Home,
    onClose: () -> Unit,
) {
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
        var pageStack by remember(initialPage) { mutableStateOf(listOf(initialPage)) }
        val page = pageStack.lastOrNull() ?: SettingsPage.Home
        // 每页自己的滚动位置：返回/再次进入时恢复，不再跳回顶部
        val pageListStates = remember { mutableStateMapOf<SettingsPage, LazyListState>() }
        var navForward by remember { mutableStateOf(true) }
        // 对话框开关统一收进 SettingsDialogState，渲染搬到 SettingsDialogs.kt
        val dlg = remember { SettingsDialogState() }
        var editingCustomProvider by remember { mutableStateOf<ProviderDef?>(null) }
        LaunchedEffect(Unit) { s.refreshServerSessionCount() }

        val navigateTo: (SettingsPage) -> Unit = { target ->
            if (target != page) {
                navForward = true
                pageStack = pageStack + target
            }
        }

        BackHandler(enabled = true) {
            if (pageStack.size <= 1) onClose()
            else {
                navForward = false
                pageStack = pageStack.dropLast(1)
            }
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
            if (pageStack.size <= 1) onClose()
            else {
                navForward = false
                pageStack = pageStack.dropLast(1)
            }
        }

        val openLogs: () -> Unit = {
            navigateTo(SettingsPage.DiagnosticLogs)
        }

        val themeLabel = when (s.themeMode) {
            1 -> "深色"
            2 -> "浅色"
            else -> "跟随系统"
        }

        // 版本号启动时从缓存先填，后台再刷新；实在拿不到就显示「未知」，不再一直停在「读取中…」
        val cleanVer = remember(s.version) {
            val lines = s.version.lines().map { it.trim() }.filter {
                it.isNotEmpty() && !it.startsWith("ERROR:") && !it.contains("logging before")
            }
            lines.lastOrNull()?.take(28)
                ?: ctx.getSharedPreferences("agy", 0).getString("cli_version", "")?.takeIf { it.isNotBlank() }
                ?: "未知"
        }

        val batteryOk by rememberBatteryWhitelisted()
        val overlayOk by rememberOverlayGranted()
        val policy by rememberBackgroundPolicy()
        val healthChecks = listOf(
            s.a11yReady,
            overlayOk,
            batteryOk,
            s.suReady,
            s.bridgePort > 0,
            s.runtimeReady,
        )
        val healthOkCount = healthChecks.count { it } + if (hasXiaomiPowerPolicy && policy == BackgroundPolicy.ALLOWED) 1 else 0

        // COUI 大标题折叠：设置页用 LargeTopAppBar + 滚动连接，滚动时大标题收为小标题，
        // 正文顶部不再被 30sp 固定标题压住（此前用固定 TopAppBar 的 52dp 高度 + 30sp 标题导致遮挡）
        val appBarScroll = CouiTopAppBarDefaults.exitUntilCollapsedScrollBehavior()
        ProvideCouiMenuBackdrop(isolateContent = false) { backdropMod ->
        Scaffold(
            modifier = backdropMod,
            topBar = {
                LargeTopAppBar(
                    useCouiBlur = true,
                    scrollBehavior = appBarScroll,
                    title = { ScreenTitle(text = page.title) },
                    navigationIcon = {
                        if (Build.VERSION.SDK_INT >= 34) {
                            TopAppBarButton(onClick = navigateBack) {
                                Icon(
                                    imageVector = CouiIcons.Outlined.Back,
                                    contentDescription = "返回",
                                    tint = Color.Unspecified,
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
                                    tint = Color.Unspecified,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                    },
                )
            },
        ) { pad ->
            // AnimatedContent 默认会按内容尺寸测量，过渡期间可能把子节点放到无界高度下，
            // 里面是 LazyColumn（SettingsLazyList）就会崩在 checkScrollableContainerConstraints。
            // 显式 fillMaxSize 给它一个有界约束，同时让页面撑满。
            androidx.compose.runtime.CompositionLocalProvider(
                LocalSettingsTopBarScroll provides Modifier.nestedScroll(appBarScroll.nestedScrollConnection),
                LocalSettingsPageListStates provides pageListStates,
            ) {
            AnimatedContent(
                targetState = page,
                modifier = Modifier.fillMaxSize(),
                transitionSpec = {
                    val enteringSubPage = navForward
                    // COUI 视差导航转场：前进新页在上层(z=1)滑入，返回旧页在上层滑出(新页 z=-1)
                    if (enteringSubPage) {
                        val spec = tween<androidx.compose.ui.unit.IntOffset>(
                            CouiMotion.FORWARD_MS, easing = CouiMotion.ForwardEasing,
                        )
                        val fade = tween<Float>(CouiMotion.FORWARD_MS, easing = CouiMotion.ForwardEasing)
                        androidx.compose.animation.ContentTransform(
                            targetContentEnter = slideInHorizontally(spec) { it },
                            initialContentExit = slideOutHorizontally(spec) { -it / 4 } + fadeOut(fade, targetAlpha = 0.85f),
                            targetContentZIndex = 1f,
                        )
                    } else {
                        val spec = tween<androidx.compose.ui.unit.IntOffset>(
                            CouiMotion.BACK_MS, easing = CouiMotion.BackEasing,
                        )
                        val fade = tween<Float>(CouiMotion.BACK_MS, easing = CouiMotion.BackEasing)
                        androidx.compose.animation.ContentTransform(
                            targetContentEnter = slideInHorizontally(spec) { -it / 4 } + fadeIn(fade, initialAlpha = 0.85f),
                            initialContentExit = slideOutHorizontally(spec) { it },
                            targetContentZIndex = -1f,
                        )
                    }
                },
                label = "settings_page",
            ) { currentPage ->
                androidx.compose.runtime.CompositionLocalProvider(
                    LocalSettingsPageKey provides currentPage,
                ) {
                Box(Modifier.fillMaxSize().background(cs.background)) {
                when (currentPage) {
                    SettingsPage.Home -> HomePanel(
                        s = s, ctx = ctx, pad = pad, dlg = dlg,
                        themeLabel = themeLabel, cleanVer = cleanVer, healthOkCount = healthOkCount,
                        openLogs = openLogs,
                        onImportSessions = { importLauncher.launch("application/json") },
                        onNavigate = { navigateTo(it) },
                    )

                    SettingsPage.Appearance -> AppearancePanel(
                        s = s, ctx = ctx, pad = pad, dlg = dlg,
                        themeLabel = themeLabel, cleanVer = cleanVer, healthOkCount = healthOkCount,
                        openLogs = openLogs,
                        onImportSessions = { importLauncher.launch("application/json") },
                        onNavigate = { navigateTo(it) },
                    )

                    SettingsPage.Workspace -> WorkspacePanel(
                        s = s, ctx = ctx, pad = pad, dlg = dlg,
                        themeLabel = themeLabel, cleanVer = cleanVer, healthOkCount = healthOkCount,
                        openLogs = openLogs,
                        onImportSessions = { importLauncher.launch("application/json") },
                        onNavigate = { navigateTo(it) },
                    )

                    SettingsPage.Tools -> ToolsPanel(s = s, pad = pad, onBack = { navigateBack() })

                    SettingsPage.PluginMarket -> PluginMarketPanel(s = s, pad = pad)

                    SettingsPage.Extensions -> ExtensionsPanel(
                        s = s, ctx = ctx, pad = pad, dlg = dlg,
                        themeLabel = themeLabel, cleanVer = cleanVer, healthOkCount = healthOkCount,
                        openLogs = openLogs,
                        onImportSessions = { importLauncher.launch("application/json") },
                        onNavigate = { navigateTo(it) },
                    )

                    SettingsPage.Mcp -> McpPanel(
                        s = s, ctx = ctx, pad = pad, dlg = dlg,
                        themeLabel = themeLabel, cleanVer = cleanVer, healthOkCount = healthOkCount,
                        openLogs = openLogs,
                        onImportSessions = { importLauncher.launch("application/json") },
                        onNavigate = { navigateTo(it) },
                    )

                    SettingsPage.PromptTemplates -> PromptTemplatesPanel(
                        ctx = ctx,
                        pad = pad,
                    )

                    SettingsPage.Cron -> CronPanel(
                        s = s, ctx = ctx, pad = pad, dlg = dlg,
                        themeLabel = themeLabel, cleanVer = cleanVer, healthOkCount = healthOkCount,
                        openLogs = openLogs,
                        onImportSessions = { importLauncher.launch("application/json") },
                        onNavigate = { navigateTo(it) },
                    )

                    SettingsPage.Memory -> MemoryPanel(
                        s = s, ctx = ctx, pad = pad, dlg = dlg,
                        themeLabel = themeLabel, cleanVer = cleanVer, healthOkCount = healthOkCount,
                        openLogs = openLogs,
                        onImportSessions = { importLauncher.launch("application/json") },
                        onNavigate = { navigateTo(it) },
                    )

                    SettingsPage.MemoryEditor -> MemoryFileEditorScreen(
                        s = s,
                        pad = pad,
                        onDone = { navigateBack() },
                    )

                    SettingsPage.MemoryAdd -> MemoryAddScreen(
                        s = s,
                        pad = pad,
                        onDone = { navigateBack() },
                    )

                    SettingsPage.DiagnosticLogs -> DiagnosticLogsScreen(s = s, pad = pad)

                    SettingsPage.CliChangelog -> CliChangelogScreen(s = s, pad = pad)

                    SettingsPage.AddPersona -> AddPersonaScreen(
                        s = s,
                        pad = pad,
                        onDone = { navigateBack() },
                    )

                    SettingsPage.AddMcp -> AddMcpScreen(
                        s = s,
                        pad = pad,
                        onDone = { navigateBack() },
                    )

                    SettingsPage.AddWorkspace -> AddWorkspaceScreen(
                        s = s,
                        pad = pad,
                        onDone = { navigateBack() },
                    )

                    SettingsPage.Personas -> PersonasPanel(
                        s = s, ctx = ctx, pad = pad, dlg = dlg,
                        themeLabel = themeLabel, cleanVer = cleanVer, healthOkCount = healthOkCount,
                        openLogs = openLogs,
                        onImportSessions = { importLauncher.launch("application/json") },
                        onNavigate = { navigateTo(it) },
                    )

                    SettingsPage.Permissions -> PermissionsPanel(
                        policy = policy,
                        s = s, ctx = ctx, pad = pad, dlg = dlg,
                        themeLabel = themeLabel, cleanVer = cleanVer, healthOkCount = healthOkCount,
                        openLogs = openLogs,
                        onImportSessions = { importLauncher.launch("application/json") },
                        onNavigate = { navigateTo(it) },
                    )

                    SettingsPage.LinuxEnv -> LinuxEnvSettingsPanel(pad)
                    SettingsPage.Runtime -> RuntimePanel(
                        s = s, ctx = ctx, pad = pad, dlg = dlg,
                        themeLabel = themeLabel, cleanVer = cleanVer, healthOkCount = healthOkCount,
                        openLogs = openLogs,
                        onImportSessions = { importLauncher.launch("application/json") },
                        onNavigate = { navigateTo(it) },
                    )

                    SettingsPage.Advanced -> AdvancedPanel(
                        s = s, ctx = ctx, pad = pad, dlg = dlg,
                        openLogs = openLogs,
                        onNavigate = { navigateTo(it) },
                    )

                    SettingsPage.Flows -> FlowsPanel(s = s, pad = pad)

                    SettingsPage.Backends -> BackendsPanel(s = s, pad = pad, onNavigate = { navigateTo(it) })

                    SettingsPage.OpenAiCompat -> OpenAiCompatPanel(
                        s = s,
                        pad = pad,
                        onDone = { navigateBack() },
                        onOpenCustomEditor = { target ->
                            editingCustomProvider = target
                            navigateTo(SettingsPage.CustomProviderEditor)
                        },
                    )

                    SettingsPage.CustomProviderEditor -> CustomProviderEditorPanel(
                        s = s,
                        pad = pad,
                        initial = editingCustomProvider,
                        onSaved = {
                            editingCustomProvider = null
                            navigateBack()
                        },
                        onBack = {
                            editingCustomProvider = null
                            navigateBack()
                        },
                    )

                    SettingsPage.UsageStats -> UsageStatsPanel(pad = pad)

                    SettingsPage.Subagents -> SubagentSettingsPanel(pad = pad)

                    SettingsPage.About -> AboutPanel(s = s, pad = pad)
                }
                }
                }
            }
            }

            SettingsDialogHost(s = s, ctx = ctx, state = dlg)
        }
        }
    }
}

@Composable
internal fun SettingsLazyList(
    pad: PaddingValues,
    content: LazyListScope.() -> Unit,
) {
    val overscroll = rememberCouiOverscrollEffect()
    // 大标题折叠连接：内容滚动时顶栏跟着收放
    val nested = LocalSettingsTopBarScroll.current
    val states = LocalSettingsPageListStates.current
    val pageKey = LocalSettingsPageKey.current
    val state = if (states != null && pageKey != null) {
        states.getOrPut(pageKey) { LazyListState() }
    } else remember { LazyListState() }
    LazyColumn(
        modifier = Modifier.fillMaxSize().then(nested),
        state = state,
        overscrollEffect = overscroll,
        contentPadding = PaddingValues(
            top = pad.calculateTopPadding() + 4.dp,
            bottom = pad.calculateBottomPadding() + 28.dp,
        ),
        content = content,
    )
}

/** 设置页顶栏的折叠滚动连接；没有时（独立页面）为空 Modifier。 */
internal val LocalSettingsTopBarScroll = androidx.compose.runtime.compositionLocalOf<Modifier> { Modifier }

/** 当前正在组合的 SettingsPage（AnimatedContent 内下发），供 SettingsLazyList 按页取滚动状态。 */
internal val LocalSettingsPageKey = androidx.compose.runtime.compositionLocalOf<SettingsPage?> { null }

/** 每个 SettingsPage 一份 LazyListState 的缓存表（由 SettingsScreen 下发）。 */
internal val LocalSettingsPageListStates =
    androidx.compose.runtime.compositionLocalOf<MutableMap<SettingsPage, LazyListState>?> { null }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PermissionHealthCard(s: AgySession, ctx: android.content.Context, policy: BackgroundPolicy) {
    val cs = CouiTheme.colorScheme
    val errColor = CouiDestructive
    val overlayOk by rememberOverlayGranted()
    val batteryOk by rememberBatteryWhitelisted()
    val checks = listOfNotNull(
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
        Triple("电池白名单", batteryOk) { openBatteryPolicy(ctx, batteryOk) },
        if (hasXiaomiPowerPolicy) Triple("后台无限制", policy == BackgroundPolicy.ALLOWED) {
            openBackgroundPolicy(ctx)
        } else null,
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
        Footer(text = "点击未就绪项可跳转到对应系统设置。")
    }
}

@Composable
internal fun SettingIconBadge(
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
                    modifier = Modifier.widthIn(max = 180.dp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (showArrow) {
                    Spacer(Modifier.width(4.dp))
                    Icon(
                        imageVector = CouiIcons.Outlined.Next,
                        contentDescription = null,
                        tint = Color.Unspecified,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        },
        onClick = onClick,
    )
}

@Composable
internal fun McpDialog(onCancel: () -> Unit, onConfirm: (String, String) -> Unit) {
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
internal fun WorkspaceDialog(onCancel: () -> Unit, onConfirm: (String, String) -> Unit) {
    val ctx0 = androidx.compose.ui.platform.LocalContext.current
    var label by remember { mutableStateOf("") }
    var host by remember { mutableStateOf(DefaultWorkspaces.root(ctx0)) }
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
internal fun DialogField(value: String, onValueChange: (String) -> Unit, placeholder: String) {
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
