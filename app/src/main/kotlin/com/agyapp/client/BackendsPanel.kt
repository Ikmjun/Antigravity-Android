package com.agyapp.client

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itos.coui.button.Button
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.Dialog
import com.itos.coui.icons.CouiIcons
import com.itos.coui.layout.Divider
import com.itos.coui.layout.Group
import com.itos.coui.layout.Item
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 「AI 后端」页：选择当前使用的 ACP 后端（agy 内置，另有 Codex / Claude Code / Gemini CLI /
 * OpenCode / Qwen / Pi 预设），并支持添加自定义 ACP 命令。
 *
 * 参考 dsh-go：后端 = 命令 + 参数 + 独立 HOME；切换后旧 ACP 进程停掉，新对话用新后端。
 */
@Composable
internal fun BackendsPanel(s: AgySession, pad: PaddingValues) {
    val ctx = LocalContext.current
    val cs = CouiTheme.colorScheme
    var refresh by remember { mutableStateOf(0) }
    var specs by remember { mutableStateOf(Backends.allSpecs(ctx)) }
    var installed by remember { mutableStateOf<Map<String, Boolean>>(emptyMap()) }

    var showForm by remember { mutableStateOf(false) }
    var newLabel by remember { mutableStateOf("") }
    var newCommand by remember { mutableStateOf("") }
    var newArgs by remember { mutableStateOf("") }
    var newViaLinux by remember { mutableStateOf(false) }
    var installing by remember { mutableStateOf<String?>(null) }
    var installMsg by remember { mutableStateOf("") }
    var loggedIn by remember { mutableStateOf<Set<String>>(emptySet()) }
    var keySpec by remember { mutableStateOf<BackendSpec?>(null) }
    var loginSpec by remember { mutableStateOf<BackendSpec?>(null) }
    var loginLines by remember { mutableStateOf<List<String>>(emptyList()) }
    var loginUrl by remember { mutableStateOf<String?>(null) }
    var loginDone by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(refresh, s.backendId) {
        specs = Backends.allSpecs(ctx)
        installed = withContext(Dispatchers.IO) {
            Backends.allSpecs(ctx).associate { it.id to Backends.probe(ctx, it) }
        }
        loggedIn = withContext(Dispatchers.IO) {
            Backends.allSpecs(ctx).filter { Backends.isLoggedIn(ctx, it) }.map { it.id }.toSet()
        }
    }

    SettingsLazyList(pad) {
        item {
            Group(
                title = "当前后端",
                footer = "Qwen 和 Pi 安装时会按需在各自 HOME 内安装 Node 22。所有后端都走 ACP 协议。切换后新对话用新后端；旧会话再用时会以新后端重新开上下文。",
            ) {
                if (installMsg.isNotEmpty()) {
                    Item(
                        title = { Text(text = installMsg, kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant) },
                        trailing = {},
                        onClick = { installMsg = "" },
                    )
                    Divider()
                }
                specs.forEachIndexed { i, spec ->
                    if (i > 0) Divider()
                    val active = spec.id == s.backendId
                    val ok = installed[spec.id] ?: false
                    val runner = if (spec.viaLinux) "Linux 环境 · " else ""
                    val status = when {
                        spec.id == Backends.DEFAULT_ID -> "内置运行时"
                        spec.id !in installed -> "正在检测…"
                        ok -> runner + "已找到命令" + if (spec.id in loggedIn) " · 已配置凭据" else
                            if (Backends.supportsLogin(spec)) " · 未登录" else ""
                        else -> runner + "未找到命令：${spec.command}"
                    }
                    Item(
                        title = {
                            Text(
                                text = spec.label,
                                kind = CouiTextKind.ItemTitle,
                                color = if (active) cs.accent else cs.onSurface,
                            )
                        },
                        summary = {
                            Text(
                                text = if (installing == spec.id) "正在 Linux 环境安装…" else status,
                                kind = CouiTextKind.ItemSummary,
                                color = cs.onSurfaceVariant,
                            )
                        },
                        trailing = {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                val packages = spec.npmPackages
                                if (packages != null && installed[spec.id] == false) {
                                    Button(
                                        text = if (installing == spec.id) "安装中" else "安装适配器",
                                        enabled = installing == null,
                                        style = CouiButtonStyle.Secondary,
                                        onClick = {
                                            installing = spec.id
                                            installMsg = ""
                                            Backends.linuxNpmInstall(packages, spec.id) { success, output ->
                                                s.main.post {
                                                    installing = null
                                                    refresh++
                                                    installMsg = if (success) "${spec.label} 安装命令已完成，请查看后端检测结果。"
                                                        else "${spec.label} 安装失败，请检查 Linux 环境、npm 和网络。\n$output"
                                                }
                                            }
                                        },
                                    )
                                } else if (ok && Backends.supportsLogin(spec)) {
                                    Button(
                                        text = if (spec.id in loggedIn) "重新登录" else "登录",
                                        style = CouiButtonStyle.Secondary,
                                        onClick = {
                                            keySpec = spec
                                        },
                                    )
                                }
                                if (active) {
                                    Text(text = "当前", kind = CouiTextKind.ItemValue, color = cs.accent)
                                } else if (ok || packages == null) {
                                    Button(
                                        text = "使用",
                                        style = CouiButtonStyle.Secondary,
                                        onClick = {
                                            s.switchBackend(spec.id)
                                            Toast.makeText(ctx, "已切换后端：${spec.label}", Toast.LENGTH_SHORT).show()
                                        },
                                    )
                                }
                            }
                        },
                        onClick = {
                            if (!active && (ok || spec.npmPackages == null)) {
                                s.switchBackend(spec.id)
                                Toast.makeText(ctx, "已切换后端：${spec.label}", Toast.LENGTH_SHORT).show()
                            }
                        },
                    )
                }
            }
        }

        item {
            Group(title = "自定义 ACP 后端", footer = "命令需要是 ACP 兼容的 CLI（stdio JSON-RPC），例如 codex-acp、claude-code-acp。") {
                val custom = specs.filter { !it.builtin }
                custom.forEachIndexed { i, spec ->
                    if (i > 0) Divider()
                    Item(
                        title = { Text(text = spec.label, kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
                        summary = {
                            Text(
                                text = (if (spec.viaLinux) "Linux 环境 · " else "") +
                                    listOf(spec.command, spec.args.joinToString(" ")).filter { it.isNotBlank() }.joinToString(" "),
                                kind = CouiTextKind.ItemSummary,
                                color = cs.onSurfaceVariant,
                            )
                        },
                        trailing = {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (spec.id == s.backendId) {
                                    Text(text = "当前", kind = CouiTextKind.ItemValue, color = cs.accent)
                                } else {
                                    Button(
                                        text = "使用",
                                        style = CouiButtonStyle.Secondary,
                                        onClick = { s.switchBackend(spec.id) },
                                    )
                                }
                                Button(
                                    text = "删除",
                                    style = CouiButtonStyle.Secondary,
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
                if (custom.isEmpty()) {
                    Item(
                        title = { Text(text = "还没有自定义后端", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant) },
                        trailing = {},
                    )
                }
                Divider()
                Item(
                    title = { Text(text = if (showForm) "收起表单" else "添加自定义后端", kind = CouiTextKind.ItemTitle, color = cs.accent) },
                    trailing = {},
                    onClick = { showForm = !showForm },
                )
            }
        }

        if (showForm) {
            item {
                Group(title = "名称") {
                    FieldBox(newLabel, "例如：codex-acp", cs, singleLine = true) { newLabel = it }
                }
            }
            item {
                Group(title = "启动命令", footer = "命令名或绝对路径；PATH 里找不到时会报未找到。") {
                    FieldBox(newCommand, "例如：codex-acp 或 /data/local/tmp/agy/bin/codex-acp", cs, singleLine = true, mono = true) {
                        newCommand = it
                    }
                }
            }
            item {
                Group(title = "参数（空格分隔）") {
                    FieldBox(newArgs, "例如：--experimental-acp", cs, singleLine = true, mono = true) { newArgs = it }
                }
            }
            item {
                Group(title = "运行环境") {
                    Item(
                        title = { Text(text = "在 Linux 环境中运行", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
                        summary = {
                            Text(
                                text = if (newViaLinux) "命令在 agy 独立 Linux 环境（Ubuntu 24.04）里执行（node/npm 装的 ACP 适配器选这个）"
                                else "命令直接在 Android 上执行",
                                kind = CouiTextKind.ItemSummary,
                                color = cs.onSurfaceVariant,
                            )
                        },
                        trailing = {
                            com.itos.coui.switch.Switch(checked = newViaLinux, onCheckedChange = { newViaLinux = it })
                        },
                    )
                }
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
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

        item {
            Group(title = "提示") {
                Item(
                    title = {
                        Text(
                            text = "Codex / Claude Code / Gemini 等预设跑在 agy 自己的独立 Linux 环境（设置 → Linux 独立环境，Ubuntu 24.04 ARM64）里，按需下载不内置进安装包；需要用 node/npm 在 Linux 环境里装对应 ACP 适配器（codex-acp / claude-code-acp）并登录。各后端 HOME 独立（Linux 内 /root/.agyapp-backends/<id>），登录态互不影响。",
                            kind = CouiTextKind.ItemSummary,
                            color = cs.onSurfaceVariant,
                        )
                    },
                    trailing = {},
                )
            }
        }
    }

    keySpec?.let { spec ->
        var key by remember { mutableStateOf("") }
        var saving by remember { mutableStateOf(false) }
        var failed by remember { mutableStateOf(false) }
        val getOpenAiKey = spec.id == "codex" && key.isBlank()
        LaunchedEffect(saving) {
            if (!saving) return@LaunchedEffect
            val input = key.trim()
            key = ""
            val saved = withContext(Dispatchers.IO) {
                runCatching { Backends.saveKey(ctx, spec, input) }.getOrDefault(false)
            }
            saving = false
            failed = !saved
            if (saved) {
                keySpec = null
                refresh++
                Toast.makeText(ctx, "密钥已保存，重启后端后生效", Toast.LENGTH_LONG).show()
            }
        }
        Dialog(
            title = "登录 ${spec.label}",
            onDismissRequest = { if (!saving) keySpec = null },
            confirmAction = CouiDialogAction(
                text = when {
                    saving -> "保存中…"
                    getOpenAiKey -> "获取 API Key"
                    else -> "用 API Key 登录"
                },
                style = CouiButtonStyle.Primary,
                onClick = {
                    if (!saving) {
                        if (getOpenAiKey) {
                            val url = "https://platform.openai.com/api-keys"
                            runCatching {
                                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                            }.onFailure {
                                Toast.makeText(ctx, "无法打开浏览器，请手动访问 $url", Toast.LENGTH_LONG).show()
                            }
                        } else {
                            saving = true
                        }
                    }
                },
            ),
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                Text(
                    text = if (failed) "保存失败，请检查密钥、Linux 环境和后端命令。"
                        else if (spec.id == "claude") "Anthropic API Key 将保存在 Claude 独立 HOME，优先于原有登录。API 单独计费，保存时不验证密钥。"
                        else "已有 OpenAI API Key 可直接粘贴。也可以点「获取 API Key」，在网页创建后返回这里粘贴。密钥保存在 Codex 独立 HOME，API 单独计费，保存时不验证密钥。",
                    kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant,
                )
                if (!saving) {
                    FieldBox(key, "API Key", cs, secret = true) { key = it; failed = false }
                    if (spec.id == "codex") Button(text = "使用浏览器登录", style = CouiButtonStyle.Secondary, onClick = {
                        keySpec = null
                        loginSpec = spec
                        loginLines = emptyList()
                        loginUrl = null
                        loginDone = null
                        val p = Backends.startLogin(
                            ctx, spec,
                            onLine = { line ->
                                s.main.post {
                                    loginLines = (loginLines + line).takeLast(30)
                                    Regex("https://\\S+").find(line)?.value?.let { loginUrl = it }
                                }
                            },
                            onExit = { code ->
                                s.main.post {
                                    loginDone = if (code == 0) "登录成功" else "登录未完成（退出码 $code）"
                                    refresh += 1
                                }
                            },
                        )
                        if (p == null) loginDone = "无法启动登录进程"
                    })
                }
            }
        }
    }

    loginSpec?.let { spec ->
        Dialog(
            onDismissRequest = {
                loginSpec = null
                // 关掉弹窗时结束还在等回调的 codex login 进程（1455 端口随之释放）
                Backends.stopLogin()
            },
            title = "登录 ${spec.label}",
            confirmAction = CouiDialogAction(
                text = if (loginUrl != null) "打开登录页" else "关闭",
                style = CouiButtonStyle.Primary,
                onClick = {
                    val u = loginUrl
                    if (u != null) {
                        runCatching {
                            ctx.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(u))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                    } else {
                        loginSpec = null
                        Backends.stopLogin()
                    }
                },
            ),
        ) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = loginDone ?: "在 agy 独立 Linux 环境里运行 codex login，完成后会自动写入登录态。",
                    kind = CouiTextKind.ItemSummary,
                    color = if (loginDone == "登录成功") cs.accent else cs.onSurfaceVariant,
                )
                if (loginUrl != null) {
                    Text(
                        text = "点下方「打开登录页」在浏览器完成授权，完成后回到这里即可。",
                        kind = CouiTextKind.GroupFooter,
                        color = cs.onSurfaceVariant,
                    )
                }
                if (loginLines.isNotEmpty()) {
                    Text(
                        text = loginLines.joinToString("\n"),
                        kind = CouiTextKind.GroupFooter,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth().heightIn(max = 180.dp).verticalScroll(rememberScrollState()),
                    )
                }
            }
        }
    }
}

@Composable
private fun FieldBox(
    value: String,
    placeholder: String,
    cs: com.itos.coui.theme.CouiColorScheme,
    singleLine: Boolean = true,
    mono: Boolean = false,
    secret: Boolean = false,
    onValueChange: (String) -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) {
        if (value.isEmpty()) {
            Text(text = placeholder, kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant)
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = singleLine,
            visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = if (secret) KeyboardOptions(keyboardType = KeyboardType.Password) else KeyboardOptions.Default,
            textStyle = TextStyle(
                color = cs.onSurface,
                fontSize = if (mono) 14.sp else 15.sp,
                fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default,
            ),
            cursorBrush = SolidColor(cs.accent),
            modifier = Modifier.fillMaxWidth().heightIn(min = 24.dp),
        )
    }
}
