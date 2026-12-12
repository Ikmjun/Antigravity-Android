package com.agyapp.client

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.Settings as AndroidSettings
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.itos.coui.button.Button
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.Dialog
import com.itos.coui.dialog.InputDialog
import com.itos.coui.icons.CouiIcons
import com.itos.coui.layout.Divider
import com.itos.coui.layout.Group
import com.itos.coui.layout.Item
import com.itos.coui.layout.Scaffold
import com.itos.coui.scroll.rememberCouiOverscrollEffect
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.textfield.UnderlinedTextField
import com.itos.coui.theme.CouiTheme
import com.itos.coui.topappbar.TopAppBar

/**
 * 新手首次启动引导页：严格遵循 COUI-Kit 规范（HomeTitle + Group + Item + Divider + Button + CouiIcons）。
 */
@Composable
fun OnboardingScreen(
    s: AgySession,
    onFinish: () -> Unit,
) {
    val dark = s.resolveDarkTheme(isSystemInDarkTheme())
    val view = LocalView.current
    SideEffect {
        val window = (view.context as? Activity)?.window ?: return@SideEffect
        val ctrl = WindowCompat.getInsetsController(window, view)
        ctrl.isAppearanceLightStatusBars = !dark
        ctrl.isAppearanceLightNavigationBars = !dark
    }

    LaunchedEffect(Unit) {
        s.refreshRuntime()
    }

    CouiTheme(darkTheme = dark) {
        val cs = CouiTheme.colorScheme
        val ctx = LocalContext.current
        val errColor = CouiDestructive
        val overlayOk by rememberOverlayGranted()
        var linuxOk by remember { mutableStateOf(isAgyLinuxInstalled()) }
        val overscroll = rememberCouiOverscrollEffect()
        var editProxy by remember { mutableStateOf(false) }
        var showLoginDialog by remember { mutableStateOf(false) }
        var showDownloadDialog by remember { mutableStateOf(false) }
        val lifecycleOwner = LocalLifecycleOwner.current
        DisposableEffect(lifecycleOwner) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    // overlayOk 由 rememberOverlayGranted() 在 ON_RESUME 自动刷新
                    s.refreshRuntime()
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
        }

        Scaffold(
            topBar = {
                TopAppBar(
                    useCouiBlur = true,
                    title = { ScreenTitle(text = "初始化引导") },
                )
            },
        ) { pad ->
            Box(Modifier.fillMaxSize()) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                overscrollEffect = overscroll,
                contentPadding = PaddingValues(
                    top = pad.calculateTopPadding() + 12.dp,
                    bottom = pad.calculateBottomPadding() + 148.dp,
                ),
            ) {
                item {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp)) {
                        Text(
                            text = "欢迎使用 agy",
                            kind = CouiTextKind.HomeTitle,
                            color = cs.onSurface,
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "运行在手机本体的 AI 控机与效率助手。按下面三步完成初始化即可开箱使用。",
                            kind = CouiTextKind.ItemSummary,
                            color = cs.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                }

                item {
                    Group(
                        title = "第一步 · 环境与权限准备",
                        footer = "若 Root 显示未就绪，请先在 KernelSU 中为 agy 授予 Root 权限，再点下方刷新。",
                    ) {
                        OnboardingStatusRow(
                            title = "Root 授权",
                            summary = "用于启动本机内核、虚拟屏与控机脚本",
                            ready = s.suReady,
                            readyText = "已就绪",
                            pendingText = "待授权",
                            errColor = errColor,
                            onClick = { s.refreshRuntime() },
                        )
                        Divider()
                        OnboardingStatusRow(
                            title = "无障碍控机服务",
                            summary = "用于读取界面控件并精准执行点击与输入",
                            ready = s.a11yReady,
                            readyText = "已开启",
                            pendingText = "去开启",
                            errColor = errColor,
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
                        OnboardingStatusRow(
                            title = "悬浮窗权限",
                            summary = "控机切到其他应用时显示进度与快捷审批",
                            ready = overlayOk,
                            readyText = "已开启",
                            pendingText = "去开启",
                            errColor = errColor,
                            onClick = {
                                runCatching {
                                    ctx.startActivity(
                                        Intent(
                                            AndroidSettings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                            Uri.parse("package:${ctx.packageName}"),
                                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                    )
                                }
                            },
                        )
                        Divider()
                        OnboardingStatusRow(
                            title = "Linux 独立环境",
                            summary = "Ubuntu 24.04 ARM64（Node / FFmpeg / Python，按需启动零驻留）",
                            ready = linuxOk,
                            readyText = "已就绪",
                            pendingText = "未安装",
                            errColor = errColor,
                            onClick = { linuxOk = isAgyLinuxInstalled() },
                        )
                        Divider()
                        OnboardingActionRow(
                            title = "电池优化白名单",
                            summary = "防止长任务或定时任务在后台被系统清理",
                            actionText = "去设置",
                            onClick = {
                                runCatching {
                                    ctx.startActivity(
                                        Intent(
                                            AndroidSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                            Uri.parse("package:${ctx.packageName}"),
                                        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                    )
                                }
                            },
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                }

                item {
                    val persistHint = "运行时与登录态保存在 /data/local/tmp/agy，清除应用数据不会删除；需要重置可在此重新下载或切换账号。"
                    Group(
                        title = "第二步 · 运行时与账号登录",
                        footer = if (s.initLog.isNotEmpty()) "${s.initLog}\n$persistHint" else persistHint,
                    ) {
                        OnboardingActionRow(
                            title = "网络代理（可选）",
                            summary = if (s.proxyUrl.isBlank()) "直连可跳过；如需代理请填写 HTTP/HTTPS 地址" else s.proxyUrl,
                            actionText = if (s.proxyUrl.isBlank()) "配置" else "修改",
                            onClick = { editProxy = true },
                        )
                        Divider()
                        OnboardingStatusRow(
                            title = "原生运行时",
                            summary = when {
                                s.downloadProgress != null && s.initLog.startsWith("下载 ") -> "正在${s.initLog}"
                                s.downloadProgress != null -> "正在下载 ${(s.downloadProgress!! * 100).toInt()}%"
                                else -> "自动下载 android_arm64 内核，无需配置 Termux"
                            },
                            ready = s.runtimeReady,
                            readyText = "已就绪",
                            pendingText = when {
                                s.downloadProgress != null -> "下载中…"
                                s.initializing -> "处理中…"
                                else -> "一键下载"
                            },
                            errColor = errColor,
                            allowClickWhenReady = true,
                            onClick = { if (!s.initializing) showDownloadDialog = true },
                        )
                        Divider()
                        OnboardingStatusRow(
                            title = "OAuth 账号登录",
                            summary = "登录后即可调用大模型与同步会话",
                            ready = s.authReady,
                            readyText = "已登录",
                            pendingText = if (s.oauthInProgress) "登录中…" else "去登录",
                            errColor = errColor,
                            onClick = {
                                showLoginDialog = true
                                if (!s.oauthInProgress) s.startOAuthLogin()
                            },
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                }

                item {
                    Group(
                        title = "第三步 · 常用操控速览",
                        footer = "随时可在「设置」中开启后台虚拟屏控机、管理角色预设与长期记忆。",
                    ) {
                        Item(
                            title = {
                                Text(
                                    text = "左上角抽屉 · 会话与设置",
                                    kind = CouiTextKind.ItemTitle,
                                    color = cs.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            summary = {
                                Text(
                                    text = "切换历史会话、搜索正文，底部进入全部设置",
                                    kind = CouiTextKind.ItemSummary,
                                    color = cs.onSurfaceVariant,
                                )
                            },
                            icon = {
                                Icon(
                                    imageVector = CouiIcons.Outlined.ListFilter,
                                    contentDescription = null,
                                    tint = cs.accent,
                                    modifier = Modifier.size(22.dp),
                                )
                            },
                        )
                        Divider()
                        Item(
                            title = {
                                Text(
                                    text = "右上角菜单 · 终端与浏览器",
                                    kind = CouiTextKind.ItemTitle,
                                    color = cs.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            summary = {
                                Text(
                                    text = "一键新建对话，或直接打开内置 Root 终端与浏览器",
                                    kind = CouiTextKind.ItemSummary,
                                    color = cs.onSurfaceVariant,
                                )
                            },
                            icon = {
                                Icon(
                                    imageVector = CouiIcons.Outlined.More,
                                    contentDescription = null,
                                    tint = cs.accent,
                                    modifier = Modifier.size(22.dp),
                                )
                            },
                        )
                        Divider()
                        Item(
                            title = {
                                Text(
                                    text = "底栏输入 · 截屏即问与切模型",
                                    kind = CouiTextKind.ItemTitle,
                                    color = cs.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            summary = {
                                Text(
                                    text = "点 + 可选图、拍照或截屏即问，点模型名切换思考档位",
                                    kind = CouiTextKind.ItemSummary,
                                    color = cs.onSurfaceVariant,
                                )
                            },
                            icon = {
                                Icon(
                                    imageVector = CouiIcons.Outlined.Add,
                                    contentDescription = null,
                                    tint = cs.accent,
                                    modifier = Modifier.size(22.dp),
                                )
                            },
                        )
                    }
                }
            }

            if (showDownloadDialog) {
                Dialog(
                    onDismissRequest = { showDownloadDialog = false },
                    title = if (s.runtimeReady) "重新下载原生运行时" else "下载原生运行时",
                    dismissAction = CouiDialogAction("取消", onClick = { showDownloadDialog = false }),
                    confirmAction = CouiDialogAction(
                        text = if (s.runtimeReady) "重新下载" else "立即下载",
                        style = CouiButtonStyle.Primary,
                        onClick = {
                            showDownloadDialog = false
                            if (!s.initializing) s.downloadRuntime()
                        },
                    ),
                ) {
                    Text(
                        text = if (s.runtimeReady) {
                            "检测到 /data/local/tmp/agy 中已有可用运行时（卸载或清除应用数据不会删除该目录）。是否重新下载并覆盖？（安装包约 33 MB，解压后约 242 MB）"
                        } else {
                            "即将下载 android_arm64 原生运行时到 /data/local/tmp/agy（安装包约 33 MB，解压后约 242 MB），支持断点续传。是否立即下载？"
                        },
                        kind = CouiTextKind.ItemSummary,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                    )
                }
            }

            if (showLoginDialog) {
                val codeState = rememberTextFieldState()
                val clip = androidx.compose.ui.platform.LocalClipboardManager.current
                Dialog(
                    onDismissRequest = { showLoginDialog = false },
                    title = "Antigravity 登录",
                    dismissAction = CouiDialogAction("关闭", onClick = { showLoginDialog = false }),
                    confirmAction = CouiDialogAction(
                        text = if (s.oauthSubmitting) "登录中…" else "提交授权码",
                        style = CouiButtonStyle.Primary,
                        enabled = !s.oauthSubmitting,
                        onClick = {
                            val code = codeState.text.toString().trim()
                            // 不关弹窗：保持打开、显示转圈，成功后自动收起
                            if (code.isNotEmpty()) s.submitOAuthCode(code)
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
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                text = "粘贴授权码",
                                onClick = {
                                    val txt = clip.getText()?.text?.trim().orEmpty()
                                    if (txt.isNotEmpty()) {
                                        codeState.edit { replace(0, length, txt) }
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            )
                            Button(
                                text = "迁移（一次性）",
                                onClick = {
                                    s.importFoldAgyAuth()
                                    showLoginDialog = false
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                        UnderlinedTextField(
                            modifier = Modifier.fillMaxWidth(),
                            state = codeState,
                            placeholder = "授权码输入框（可选）",
                        )
                        if (s.oauthSubmitting) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                androidx.compose.material3.CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 1.6.dp,
                                    color = CouiTheme.colorScheme.accent,
                                )
                                Text(
                                    text = "正在登录，请稍候…",
                                    kind = CouiTextKind.GroupFooter,
                                    color = CouiTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        } else if (s.oauthResult.isNotBlank()) {
                            Text(
                                text = s.oauthResult,
                                kind = CouiTextKind.GroupFooter,
                                color = if (s.oauthResult == "登录成功") {
                                    CouiTheme.colorScheme.accent
                                } else {
                                    CouiTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        } else if (s.initLog.isNotEmpty()) {
                            Text(
                                text = s.initLog,
                                kind = CouiTextKind.GroupFooter,
                                color = cs.onSurfaceVariant,
                            )
                        }
                    }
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
                    title = "设置网络代理",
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

            // 悬浮底部操作栏（带底部渐变遮罩，列表可穿透滑动）
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                cs.background.copy(alpha = 0.85f),
                                cs.background,
                            ),
                        ),
                    )
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    text = "开始使用 agy",
                    style = CouiButtonStyle.Primary,
                    onClick = onFinish,
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    text = "刷新环境与权限状态",
                    onClick = {
                        // overlayOk 由 rememberOverlayGranted() 在 ON_RESUME 自动刷新
                        s.refreshRuntime()
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            }
        }
    }
}

@Composable
private fun OnboardingStatusRow(
    title: String,
    summary: String,
    ready: Boolean,
    readyText: String,
    pendingText: String,
    errColor: androidx.compose.ui.graphics.Color,
    allowClickWhenReady: Boolean = false,
    onClick: () -> Unit,
) {
    val cs = CouiTheme.colorScheme
    Item(
        title = {
            Text(
                text = title,
                kind = CouiTextKind.ItemTitle,
                color = cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        summary = {
            Text(
                text = summary,
                kind = CouiTextKind.ItemSummary,
                color = cs.onSurfaceVariant,
            )
        },
        icon = {
            Icon(
                imageVector = if (ready) CouiIcons.Filled.ShieldCheck else CouiIcons.Outlined.Info,
                contentDescription = null,
                tint = if (ready) cs.accent else errColor,
                modifier = Modifier.size(22.dp),
            )
        },
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = if (ready) readyText else pendingText,
                    kind = CouiTextKind.ItemValue,
                    color = if (ready) cs.accent else errColor,
                    maxLines = 1,
                )
                if (!ready) {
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
        onClick = if (ready && !allowClickWhenReady) null else onClick,
    )
}

@Composable
private fun OnboardingActionRow(
    title: String,
    summary: String,
    actionText: String,
    onClick: () -> Unit,
) {
    val cs = CouiTheme.colorScheme
    Item(
        title = {
            Text(
                text = title,
                kind = CouiTextKind.ItemTitle,
                color = cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        summary = {
            Text(
                text = summary,
                kind = CouiTextKind.ItemSummary,
                color = cs.onSurfaceVariant,
            )
        },
        icon = {
            Icon(
                imageVector = CouiIcons.Outlined.Setting,
                contentDescription = null,
                tint = cs.accent,
                modifier = Modifier.size(22.dp),
            )
        },
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = actionText,
                    kind = CouiTextKind.ItemValue,
                    color = cs.accent,
                    maxLines = 1,
                )
                Spacer(Modifier.width(4.dp))
                Icon(
                    imageVector = CouiIcons.Outlined.Next,
                    contentDescription = null,
                    tint = Color.Unspecified,
                    modifier = Modifier.size(16.dp),
                )
            }
        },
        onClick = onClick,
    )
}
