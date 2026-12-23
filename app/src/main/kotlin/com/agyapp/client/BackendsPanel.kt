package com.agyapp.client

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itos.coui.button.Button
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.Dialog
import com.itos.coui.dialog.LoadingDialog
import com.itos.coui.icon.Icon
import com.itos.coui.icons.CouiIcons
import com.itos.coui.layout.Divider
import com.itos.coui.layout.Group
import com.itos.coui.layout.Item
import com.itos.coui.shape.CouiShape
import com.itos.coui.switch.Switch
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.textfield.TextField
import com.itos.coui.theme.CouiTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 「AI 后端」页：选择当前使用的 ACP 后端（agy 内置，另有 Codex / Claude Code / Gemini CLI /
 * OpenCode / Qwen / Pi 预设），并支持添加自定义 ACP 命令。
 *
 * 每行：品牌色 2 字母徽标 · 名称（+「使用中」徽章）· 一句状态；
 * 右侧只放一两个短动作（登录/凭据、使用、安装）。文案都压到一行内，不换行挤行。
 */
@Composable
internal fun BackendsPanel(s: AgySession, pad: PaddingValues, onNavigate: (SettingsPage) -> Unit = {}) {
    val ctx = LocalContext.current
    val cs = CouiTheme.colorScheme
    val isDark = CouiTheme.isDark
    var refresh by remember { mutableStateOf(0) }
    var confirmReinstall by remember { mutableStateOf(false) }
    var specs by remember { mutableStateOf(Backends.allSpecs(ctx)) }
    var installed by remember { mutableStateOf<Map<String, Boolean>>(emptyMap()) }
    var showForm by remember { mutableStateOf(false) }
    var newLabel by remember { mutableStateOf("") }
    var newCommand by remember { mutableStateOf("") }
    var newArgs by remember { mutableStateOf("") }
    var newViaLinux by remember { mutableStateOf(true) }
    var installing by remember { mutableStateOf<String?>(null) }
    /** 安装过程中 npm 的最新一行输出（显示在「正在安装…」后面）。 */
    var installProgress by remember { mutableStateOf("") }
    /** 点「未安装」的后端行时：装完自动切过去（点安装按钮则不切）。 */
    var useAfterInstall by remember { mutableStateOf<String?>(null) }
    var installMsg by remember { mutableStateOf("") }
    /** null = 还在检测登录态（避免一进页面先把「已登录」闪成「未登录」）。 */
    var loggedIn by remember { mutableStateOf<Set<String>?>(null) }
    /** 正在打开登录/凭据弹窗的后端（null = 无）。 */
    var loginTarget by remember { mutableStateOf<BackendSpec?>(null) }
    /** 自定义 OpenAI 兼容后端的本地表单状态。 */
    val openAiCfg = remember { Backends.openAiConfig(ctx) }
    var baseUrl by remember { mutableStateOf(openAiCfg.baseUrl) }
    var apiKey by remember { mutableStateOf(openAiCfg.apiKey) }
    var modelName by remember { mutableStateOf(openAiCfg.model) }
    /** 自定义 OpenAI 兼容表单是否展开（默认折叠）。 */
    var openAiExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(refresh, s.backendId) {
        specs = Backends.allSpecs(ctx)
        installed = withContext(Dispatchers.IO) {
            Backends.allSpecs(ctx).associate { it.id to Backends.probe(ctx, it) }
        }
        loggedIn = null
        loggedIn = withContext(Dispatchers.IO) {
            Backends.allSpecs(ctx).filter { Backends.isLoggedIn(ctx, it) }.map { it.id }.toSet()
        }
    }

    // 运行时更新完成后（版本已追平）把「发现新版本」改成「已是最新」
    LaunchedEffect(s.version, s.runtimeUpdateResult) {
        val cur = s.runtimeUpdateResult
        if (cur is RuntimeUpdateResult.Available && s.version.isNotBlank() &&
            compareVersion(cur.latest, s.version.trim()) <= 0
        ) {
            s.runtimeUpdateResult = RuntimeUpdateResult.UpToDate(cur.latest)
        }
    }

    SettingsLazyList(pad) {
        item {
            Group(title = "Antigravity CLI 运行时") {
                SettingItem(
                    title = "检查运行时更新",
                    value = if (s.updateChecking) "检查中…" else "检查更新",
                    valueColor = cs.accent,
                    onClick = { if (!s.updateChecking && !s.initializing) s.checkRuntimeUpdate() },
                )
                if (s.initializing || s.downloadProgress != null) {
                    Divider()
                    SettingItem(
                        title = "运行时更新中",
                        value = s.initLog.ifBlank { "处理中…" },
                        valueColor = cs.accent,
                    )
                }
                s.runtimeUpdateResult?.let { st ->
                    Divider()
                    when (st) {
                        is RuntimeUpdateResult.UpToDate -> SettingItem(
                            title = "运行时版本 ${s.version.ifBlank { "未知" }}",
                            value = "已是最新（${st.latest}）",
                            valueColor = cs.onSurfaceVariant,
                        )
                        is RuntimeUpdateResult.Available -> {
                            SettingItem(
                                title = "发现运行时新版本 ${st.latest}",
                                value = "更新",
                                valueColor = cs.accent,
                                summary = "重新下载并覆盖运行时（约 33 MB），保留登录态；会弹出二次确认",
                                showArrow = true,
                                onClick = { if (!s.initializing) confirmReinstall = true },
                            )
                            Divider()
                            SettingItem(
                                title = "查看更新日志",
                                value = "",
                                valueColor = cs.onSurfaceVariant,
                                showArrow = true,
                                onClick = { onNavigate(SettingsPage.CliChangelog) },
                            )
                        }
                        is RuntimeUpdateResult.Failed -> SettingItem(
                            title = "运行时检查失败",
                            value = "失败",
                            valueColor = CouiDestructive,
                            summary = st.reason,
                        )
                    }
                }
                Divider()
                SettingItem(
                    title = "更新日志",
                    value = "CLI 版本记录",
                    valueColor = cs.onSurfaceVariant,
                    summary = "查看 agy CLI 各版本的更新说明",
                    showArrow = true,
                    onClick = { onNavigate(SettingsPage.CliChangelog) },
                )
            }
        }

        item {
            Group(
                title = "自定义 OpenAI 兼容",
                footer = "直接调用 Base URL 的 /chat/completions（流式），不需要安装 CLI 或 Linux 环境；API Key 只保存在本机。",
            ) {
                val statusLine = if (openAiCfg.configured || baseUrl.isNotBlank() || modelName.isNotBlank()) {
                    "已填写：${modelName.ifBlank { baseUrl }}"
                } else {
                    "未配置 · 填 Base URL / API Key / 模型名"
                }
                Item(
                    title = {
                        Text(
                            text = if (openAiExpanded) "收起配置" else "展开配置",
                            kind = CouiTextKind.ItemTitle,
                            color = cs.accent,
                        )
                    },
                    summary = {
                        Text(
                            text = (if (s.backendId == Backends.OPENAI_ID) "使用中 · " else "") + statusLine,
                            kind = CouiTextKind.ItemSummary,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    trailing = {
                        Icon(
                            imageVector = CouiIcons.Outlined.Next,
                            contentDescription = if (openAiExpanded) "收起" else "展开",
                            tint = cs.onSurfaceVariant,
                            modifier = Modifier
                                .size(20.dp)
                                .graphicsLayer { rotationZ = if (openAiExpanded) -90f else 90f },
                        )
                    },
                    onClick = { openAiExpanded = !openAiExpanded },
                )
                if (openAiExpanded) {
                    Divider()
                    Column(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    TextField(
                        value = baseUrl,
                        onValueChange = { baseUrl = it },
                        title = "Base URL",
                        placeholder = "https://api.openai.com/v1",
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TextField(
                        value = apiKey,
                        onValueChange = { apiKey = it },
                        title = "API Key",
                        placeholder = "sk-...",
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TextField(
                        value = modelName,
                        onValueChange = { modelName = it },
                        title = "模型名",
                        placeholder = "gpt-4o-mini / deepseek-chat …",
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (s.backendId == Backends.OPENAI_ID) {
                        Text(text = "当前正在使用 OpenAI 兼容后端", kind = CouiTextKind.GroupFooter, color = cs.accent)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(
                            text = "保存",
                            style = CouiButtonStyle.Secondary,
                            modifier = Modifier.weight(1f),
                            enabled = baseUrl.isNotBlank(),
                            onClick = {
                                Backends.saveOpenAiConfig(
                                    ctx,
                                    OpenAiConfig(baseUrl.trim(), apiKey.trim(), modelName.trim()),
                                )
                                Toast.makeText(ctx, "已保存 OpenAI 兼容配置", Toast.LENGTH_SHORT).show()
                            },
                        )
                        Button(
                            text = if (s.backendId == Backends.OPENAI_ID) "使用中" else "保存并使用",
                            style = CouiButtonStyle.Primary,
                            modifier = Modifier.weight(1f),
                            enabled = baseUrl.trim().isNotEmpty() && apiKey.trim().isNotEmpty() && modelName.trim().isNotEmpty(),
                            onClick = {
                                Backends.saveOpenAiConfig(
                                    ctx,
                                    OpenAiConfig(baseUrl.trim(), apiKey.trim(), modelName.trim()),
                                )
                                s.switchBackend(Backends.OPENAI_ID)
                                Toast.makeText(ctx, "已切换到 OpenAI 兼容", Toast.LENGTH_SHORT).show()
                            },
                        )
                    }
                    }
                }
            }
        }

        item {
            Group(
                title = "预设后端",
                footer = "预设后端运行在 agy 的独立 Linux 环境里，按需安装、不内置进安装包；每个后端有各自独立的 HOME，登录态互不影响。切换后新对话用新后端，旧会话会以新后端重新开上下文。",
            ) {
                if (installMsg.isNotEmpty()) {
                    Item(
                        title = { Text(text = installMsg, kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant) },
                        trailing = {},
                        onClick = { installMsg = "" },
                    )
                    Divider()
                }
                specs.filter { it.builtin && it.id != Backends.OPENAI_ID }.forEachIndexed { i, spec ->                    if (i > 0) Divider()
                    BackendRow(
                        spec = spec,
                        active = spec.id == s.backendId,
                        ok = installed[spec.id],
                        loggedIn = loggedIn?.contains(spec.id) == true,
                        loginChecking = loggedIn == null,
                        installing = installing == spec.id,
                        installProgress = if (installing == spec.id) installProgress else "",
                        isDark = isDark,
                        onInstall = { useAfter ->
                            if (installing == null) {
                                val packages = spec.npmPackages
                                if (packages != null) {
                                    useAfterInstall = if (useAfter) spec.id else null
                                    installing = spec.id
                                    installProgress = ""
                                    installMsg = ""
                                    Backends.linuxNpmInstall(
                                        packages, spec.id,
                                        onProgress = { line -> s.main.post { if (installing == spec.id) installProgress = line } },
                                    ) { success, output ->
                                        s.main.post {
                                            installing = null
                                            refresh++
                                            val shouldUse = useAfterInstall == spec.id
                                            useAfterInstall = null
                                            if (success) {
                                                if (shouldUse) {
                                                    s.switchBackend(spec.id)
                                                    Toast.makeText(ctx, "已安装并切换到 ${spec.label}", Toast.LENGTH_SHORT).show()
                                                } else {
                                                    installMsg = "${spec.label} 安装完成"
                                                }
                                            } else {
                                                installMsg = "${spec.label} 安装失败：${output.takeLast(160)}"
                                            }
                                        }
                                    }
                                }
                            }
                        },
                        onLogin = { loginTarget = spec },
                        onUse = {
                            s.switchBackend(spec.id)
                            Toast.makeText(ctx, "已切换到 ${spec.label}", Toast.LENGTH_SHORT).show()
                        },
                    )
                }
            }
        }

        item {
            Group(title = "自定义 ACP 后端", footer = "命令需兼容 ACP（stdio JSON-RPC），例如 codex-acp、claude-code-acp。") {
                val custom = specs.filter { !it.builtin }
                custom.forEachIndexed { i, spec ->
                    if (i > 0) Divider()
                    Item(
                        icon = { BackendBadge(spec.id, spec.label, active = spec.id == s.backendId) },
                        title = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = spec.label,
                                    kind = CouiTextKind.ItemTitle,
                                    color = cs.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                if (spec.id == s.backendId) {
                                    Box(Modifier.padding(start = 8.dp)) { ActiveBadge(cs.accent) }
                                }
                            }
                        },
                        summary = {
                            Text(
                                text = (if (spec.viaLinux) "Linux 环境 · " else "") +
                                    listOf(spec.command, spec.args.joinToString(" ")).filter { it.isNotBlank() }.joinToString(" "),
                                kind = CouiTextKind.ItemSummary,
                                color = cs.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        trailing = {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (spec.id != s.backendId) {
                                    Button(text = "使用", style = CouiButtonStyle.Secondary, onClick = { s.switchBackend(spec.id) })
                                }
                                Button(
                                    text = "删除",
                                    style = CouiButtonStyle.Transparent,
                                    onClick = {
                                        Backends.removeCustomSpec(ctx, spec.id)
                                        if (s.backendId == spec.id) s.switchBackend(Backends.DEFAULT_ID)
                                        refresh += 1
                                    },
                                )
                            }
                        },
                    )
                }
                if (custom.isNotEmpty()) Divider()
                Item(
                    title = {
                        Text(
                            text = if (showForm) "收起表单" else "添加自定义后端",
                            kind = CouiTextKind.ItemTitle,
                            color = cs.accent,
                        )
                    },
                    trailing = {},
                    onClick = { showForm = !showForm },
                )
            }
        }

        if (showForm) {
            item {
                Group(title = "添加自定义 ACP 后端") {
                    Column(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        TextField(
                            value = newLabel,
                            onValueChange = { newLabel = it },
                            title = "名称",
                            placeholder = "例如 codex-acp",
                            modifier = Modifier.fillMaxWidth(),
                        )
                        TextField(
                            value = newCommand,
                            onValueChange = { newCommand = it },
                            title = "启动命令",
                            placeholder = "codex-acp 或 /data/local/tmp/agy/bin/xxx",
                            modifier = Modifier.fillMaxWidth(),
                        )
                        TextField(
                            value = newArgs,
                            onValueChange = { newArgs = it },
                            title = "参数（空格分隔）",
                            placeholder = "例如 --acp",
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(text = "在 Linux 环境中运行", kind = CouiTextKind.ItemTitle, color = cs.onSurface)
                                Text(
                                    text = if (newViaLinux) "在 agy 独立 Linux 环境里执行（node/npm 装的 ACP 适配器选这个）"
                                    else "直接在 Android 上执行",
                                    kind = CouiTextKind.ItemSummary,
                                    color = cs.onSurfaceVariant,
                                )
                            }
                            Switch(checked = newViaLinux, onCheckedChange = { newViaLinux = it })
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Button(
                                text = "取消",
                                style = CouiButtonStyle.Secondary,
                                modifier = Modifier.weight(1f),
                                onClick = { showForm = false },
                            )
                            Button(
                                text = "添加",
                                style = CouiButtonStyle.Primary,
                                enabled = newLabel.trim().isNotEmpty() && newCommand.trim().isNotEmpty(),
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    val args = newArgs.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
                                    val added = Backends.addCustomSpec(ctx, newLabel, newCommand, args, viaLinux = newViaLinux)
                                    if (added != null) {
                                        Toast.makeText(ctx, "已添加：${added.label}", Toast.LENGTH_SHORT).show()
                                    }
                                    newLabel = ""; newCommand = ""; newArgs = ""
                                    showForm = false
                                    refresh += 1
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    if (confirmReinstall) {
        Dialog(
            onDismissRequest = { confirmReinstall = false },
            title = "重装运行时",
            dismissAction = CouiDialogAction("取消", onClick = { confirmReinstall = false }),
            confirmAction = CouiDialogAction(
                text = "重装",
                style = CouiButtonStyle.Primary,
                onClick = {
                    confirmReinstall = false
                    s.downloadRuntime()
                },
            ),
        ) {
            Text(
                text = "将重新下载并覆盖 /data/local/tmp/agy 里的运行时（安装包约 33 MB，解压后约 242 MB），" +
                    "不会删除登录态。确定继续？",
                kind = CouiTextKind.ItemSummary,
                color = cs.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
        }
    }

    val installingLabel = specs.firstOrNull { it.id == installing }?.label ?: "后端"
    LoadingDialog(
        visible = installing != null,
        message = if (installProgress.isBlank()) "正在安装 $installingLabel…"
        else "正在安装：${installProgress.take(24)}",
    )

    loginTarget?.let { spec ->
        BackendLoginDialog(s, spec) {
            loginTarget = null
            refresh += 1
        }
    }
}

/** 一行预设后端：徽标 + 名称（+使用中）+ 状态圆点说明 + 右侧短动作。 */
@Composable
private fun BackendRow(
    spec: BackendSpec,
    active: Boolean,
    ok: Boolean?,
    loggedIn: Boolean,
    loginChecking: Boolean,
    installing: Boolean,
    installProgress: String,
    isDark: Boolean,
    onInstall: (useAfter: Boolean) -> Unit,
    onLogin: () -> Unit,
    onUse: () -> Unit,
) {
    val cs = CouiTheme.colorScheme
    val isAgy = spec.id == Backends.DEFAULT_ID
    val needsLogin = !loggedIn && Backends.supportsLogin(spec) && spec.id != "opencode"
    val status = when {
        installing -> if (installProgress.isBlank()) "正在安装…" else "正在安装… $installProgress"
        isAgy -> "内置运行时"
        ok == null || (ok && loginChecking) -> "检测中…"
        ok == false -> "未安装"
        loggedIn -> "已登录"
        spec.id == "opencode" -> "免登录可用"
        needsLogin -> "未登录"
        else -> "已就绪"
    }
    val dotColor = when {
        installing || ok == null || (ok && loginChecking) -> cs.onSurfaceVariant.copy(alpha = 0.4f)
        ok == false -> cs.outlineVariant
        needsLogin -> ThemeTokens.warning(isDark)
        else -> ThemeTokens.success(isDark)
    }
    Item(
        icon = { BackendBadge(spec.id, spec.label, active = active) },
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = spec.label,
                    kind = CouiTextKind.ItemTitle,
                    color = if (active) cs.accent else cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (active) {
                    Box(Modifier.padding(start = 8.dp)) { ActiveBadge(cs.accent) }
                }
            }
        },
        summary = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(dotColor))
                Text(
                    text = status,
                    kind = CouiTextKind.ItemSummary,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                val packages = spec.npmPackages
                if (packages != null && ok == false) {
                    Button(
                        text = if (installing) "安装中" else "安装",
                        enabled = !installing,
                        style = CouiButtonStyle.Secondary,
                        onClick = { onInstall(false) },
                    )
                } else {
                    if (ok != null && Backends.supportsLogin(spec)) {
                        Text(
                            text = when {
                                spec.id == "opencode" -> if (loggedIn) "凭据" else "配置"
                                loggedIn -> "凭据"
                                else -> "登录"
                            },
                            kind = CouiTextKind.ItemValue,
                            color = cs.accent,
                            maxLines = 1,
                            modifier = Modifier
                                .clip(CouiShape(10.dp, 3f))
                                .clickable { onLogin() }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                        )
                    }
                    if (!active) {
                        Button(text = "使用", style = CouiButtonStyle.Secondary, onClick = onUse)
                    }
                }
            }
        },
        onClick = {
            when {
                active || installing -> Unit
                ok == true || spec.npmPackages == null -> onUse()
                // 点未安装的后端 = 直接安装，装完自动切过去（少一步「先点安装再点使用」）
                ok == false -> onInstall(true)
            }
        },
    )
}

/** 品牌色 2 字母徽标：替代通用图标，不同后端一眼分得清。 */
@Composable
private fun BackendBadge(id: String, label: String, active: Boolean) {
    val (brand, monogram) = backendBrand(id, label)
    val alpha = if (active) 0.20f else 0.12f
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(CouiShape(11.dp, 3f))
            .background(brand.copy(alpha = alpha)),
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.material3.Text(
            text = monogram,
            color = brand,
            fontSize = 12.sp,
            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            letterSpacing = 0.sp,
        )
    }
}

/** 「使用中」小徽章（accent 半透明胶囊）。 */
@Composable
private fun ActiveBadge(accent: Color) {
    Box(
        modifier = Modifier
            .clip(CouiShape(6.dp, 3f))
            .background(accent.copy(alpha = 0.14f))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(text = "使用中", kind = CouiTextKind.GroupFooter, color = accent, maxLines = 1)
    }
}

/** 后端 → (品牌色, 2 字母缩写)。 */
private fun backendBrand(id: String, label: String): Pair<Color, String> = when (id) {
    "agy" -> 0xFF4F8CFF.toInt().let { Color(it) } to "AG"
    "codex" -> Color(0xFF10A37F) to "CX"
    "claude" -> Color(0xFFD97757) to "CL"
    "gemini" -> Color(0xFF4C8DF6) to "GE"
    "opencode" -> Color(0xFF8B93A1) to "OC"
    "qwen" -> Color(0xFF8B5CF6) to "QW"
    "pi" -> Color(0xFF2FA36B) to "PI"
    else -> Color(0xFF64748B) to label.take(2).uppercase()
}
