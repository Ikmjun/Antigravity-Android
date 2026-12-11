package com.agyapp.client

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.itos.coui.button.Button
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.Dialog
import com.itos.coui.dialog.InputDialog
import com.itos.coui.icons.CouiIcons
import com.itos.coui.sheet.BottomSheet
import com.itos.coui.sheet.CouiSheetButton
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 插件授权（OAuth）。
 *
 * 电脑端是「点一下 → 浏览器登录 → 自动回调 127.0.0.1」。
 * 手机上照搬不通：127.0.0.1 的回调在 App 进程里，CLI 是另一个进程，而且很多插件
 * 起的是各自随机端口。所以这里改成：
 *   1. 后台跑 `<cli> auth login`，抓出它打印的授权 URL
 *   2. 把 URL 交给系统浏览器打开（或复制给用户）
 *   3. 用户登录后浏览器会跳到 127.0.0.1:xxxx/?code=... —— 页面打不开是正常的
 *   4. 用户把地址栏整条链接（或 code）粘回来，写进 CLI 的 stdin
 *
 * 这样手机上没有电脑也能完成授权，只是最后一步要手动粘一次。
 */
internal object PluginAuth {

    private val AUTH_SUBCOMMANDS = listOf("auth login", "login", "auth")

    /**
     * 插件里带的 CLI 可执行文件路径，找不到返回 null。
     * 注意目录是 `antigravity-cli/bin`（不是 `antigravity/bin`）；老版本写在后者，一起兜住。
     */
    fun cliPath(pluginName: String): String? {
        val candidates = listOf(
            "$HOME_DIR/.gemini/antigravity-cli/bin/$pluginName",
            "$HOME_DIR/.gemini/antigravity/bin/$pluginName",
            "$HOME_DIR/.gemini/config/plugins/$pluginName/skills/$pluginName/scripts/$pluginName",
        )
        return candidates.firstOrNull { java.io.File(it).exists() }
    }

    /**
     * 启动 `auth login` 并抓授权 URL。
     * 返回 (process, url)；拿不到 URL 时 process 为 null。
     */
    fun startLogin(pluginName: String): Pair<Process?, String?> {
        val cli = cliPath(pluginName) ?: return null to null
        val env = "HOME=$HOME_DIR ANTIGRAVITY_APP_DATA_DIR=$HOME_DIR/.gemini/antigravity " +
            "PATH=$HOME_DIR/.gemini/antigravity-cli/bin:$HOME_DIR/.gemini/antigravity/bin:/system/bin"
        for (sub in AUTH_SUBCOMMANDS) {
            val proc = runCatching {
                ProcessBuilder("su", "-c", "$env $cli $sub")
                    .redirectErrorStream(true)
                    .start()
            }.getOrNull() ?: continue

            val url = readUrl(proc, 8000L)
            if (url != null) return proc to url
            runCatching { proc.destroy() }
        }
        return null to null
    }

    /** 从 stdout 里扫出第一段 https URL；扫不到返回 null。 */
    private fun readUrl(proc: Process, timeoutMs: Long): String? {
        val deadline = System.currentTimeMillis() + timeoutMs
        val buf = StringBuilder()
        val reader = proc.inputStream.bufferedReader()
        while (System.currentTimeMillis() < deadline) {
            if (reader.ready()) {
                val line = reader.readLine() ?: break
                buf.append(line).append('\n')
                Regex("https://[^\\s\"']+").find(line)?.let { return it.value }
            } else {
                Thread.sleep(120)
            }
        }
        Regex("https://[^\\s\"']+").find(buf.toString())?.let { return it.value }
        return null
    }

    /** 把用户粘贴的授权码/重定向地址写回 CLI，等它结束。 */
    suspend fun submitCode(proc: Process, codeOrUrl: String): String = withContext(Dispatchers.IO) {
        runCatching {
            proc.outputStream.bufferedWriter().use { w ->
                w.write(codeOrUrl.trim())
                w.newLine()
                w.flush()
            }
            val done = proc.waitFor(30, java.util.concurrent.TimeUnit.SECONDS)
            val out = runCatching {
                proc.inputStream.bufferedReader().readText()
            }.getOrDefault("")
            val clean = out.lines()
                .filterNot { it.startsWith("ERROR: logging before google.Init") }
                .filter { it.isNotBlank() }
                .takeLast(6)
                .joinToString("\n")
            when {
                !done -> "提交后 CLI 没在 30 秒内结束，可能授权码无效"
                proc.exitValue() == 0 -> "授权成功" + if (clean.isNotEmpty()) "\n$clean" else ""
                else -> "授权失败（退出码 ${proc.exitValue()}）" + if (clean.isNotEmpty()) "\n$clean" else ""
            }
        }.getOrElse { "提交失败：${it.message}" }
    }

    /** 当前授权状态（同步读，别在主线程调）。 */
    fun status(pluginName: String): String {
        val cli = cliPath(pluginName) ?: return "找不到该插件的 CLI"
        val env = "HOME=$HOME_DIR ANTIGRAVITY_APP_DATA_DIR=$HOME_DIR/.gemini/antigravity " +
            "PATH=$HOME_DIR/.gemini/antigravity-cli/bin:$HOME_DIR/.gemini/antigravity/bin:/system/bin"
        return runCatching {
            val p = ProcessBuilder("su", "-c", "$env timeout 15 $cli auth status")
                .redirectErrorStream(true).start()
            p.waitFor(20, java.util.concurrent.TimeUnit.SECONDS)
            p.inputStream.bufferedReader().readText()
                .lines()
                .filterNot { it.startsWith("ERROR: logging before google.Init") }
                .filter { it.isNotBlank() }
                .joinToString("\n")
                .take(300)
        }.getOrElse { "读取状态失败：${it.message}" }
    }
}

/** 授权弹层：显示授权链接 + 粘贴回调的输入框。 */
@Composable
internal fun PluginAuthSheet(
    pluginName: String,
    visibleState: androidx.compose.runtime.MutableState<Boolean>,
    onDismiss: () -> Unit,
    onFinished: (String) -> Unit,
) {
    if (!visibleState.value) return
    val cs = CouiTheme.colorScheme
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    var loading by remember(pluginName) { mutableStateOf(true) }
    var url by remember(pluginName) { mutableStateOf<String?>(null) }
    var proc by remember(pluginName) { mutableStateOf<Process?>(null) }
    var err by remember(pluginName) { mutableStateOf<String?>(null) }
    var result by remember(pluginName) { mutableStateOf<String?>(null) }
    var submitting by remember(pluginName) { mutableStateOf(false) }
    var statusText by remember(pluginName) { mutableStateOf<String?>(null) }
    val codeState = rememberTextFieldState("")

    LaunchedEffect(pluginName) {
        loading = true
        err = null
        result = null
        statusText = withContext(Dispatchers.IO) { PluginAuth.status(pluginName) }
        val (p, u) = withContext(Dispatchers.IO) { PluginAuth.startLogin(pluginName) }
        loading = false
        if (u == null) {
            err = "这个插件没有可用的授权命令，或它不需要登录"
            runCatching { p?.destroy() }
        } else {
            proc = p
            url = u
        }
    }

    // 关闭时把没走完的进程收掉，别留僵尸
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { runCatching { proc?.destroy() } }
    }

    BottomSheet(
        visible = visibleState,
        onDismissRequest = onDismiss,
        showDragHandle = true,
        material = null,
        leadingButton = CouiSheetButton(label = "关闭", onClick = onDismiss),
        titleContent = { Text(text = "登录 $pluginName", kind = CouiTextKind.SheetTitle) },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 520.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (statusText != null) {
                Text(
                    text = "当前状态：" + statusText!!.replace('\n', ' '),
                    kind = CouiTextKind.GroupFooter,
                    color = cs.onSurfaceVariant,
                )
            }

            if (loading) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 1.6.dp, color = cs.accent)
                    Spacer(Modifier.width(8.dp))
                    Text(text = "正在生成授权链接…", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant)
                }
            }

            err?.let {
                Text(text = it, kind = CouiTextKind.ItemSummary, color = CouiDestructive)
            }

            url?.let { u ->
                Text(text = "第 1 步：打开下面的链接，用你的账号登录并授权", kind = CouiTextKind.ItemTitle, color = cs.onSurface)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(cs.onSurface.copy(alpha = 0.05f))
                        .padding(10.dp),
                ) {
                    Text(
                        text = u,
                        kind = CouiTextKind.GroupFooter,
                        color = cs.onSurfaceVariant,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        text = "在浏览器打开",
                        style = CouiButtonStyle.Primary,
                        onClick = {
                            runCatching {
                                ctx.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(u))
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            }
                        },
                    )
                    Button(
                        text = "复制链接",
                        style = CouiButtonStyle.Secondary,
                        onClick = { clipboard.setText(AnnotatedString(u)) },
                    )
                }

                Spacer(Modifier.height(2.dp))
                Text(
                    text = "第 2 步：授权后浏览器会跳到 127.0.0.1 的地址（打不开是正常的），" +
                        "把整条地址复制回来粘到下面；只能看到一串 code 的话粘 code 也行",
                    kind = CouiTextKind.GroupFooter,
                    color = cs.onSurfaceVariant,
                )
                InputDialogField(codeState, "粘贴回调地址或授权码")

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        text = if (submitting) "提交中…" else "提交完成授权",
                        style = CouiButtonStyle.Primary,
                        enabled = !submitting && codeState.text.isNotBlank(),
                        onClick = {
                            val p = proc
                            if (p == null) {
                                result = "授权进程已结束，请关闭重来"
                            } else {
                                submitting = true
                                scope.launch {
                                    val r = PluginAuth.submitCode(p, codeState.text.toString())
                                    submitting = false
                                    result = r
                                    statusText = withContext(Dispatchers.IO) { PluginAuth.status(pluginName) }
                                    if (r.startsWith("授权成功")) onFinished(r)
                                }
                            }
                        },
                    )
                    Button(
                        text = "重新生成链接",
                        style = CouiButtonStyle.Secondary,
                        onClick = {
                            scope.launch {
                                runCatching { proc?.destroy() }
                                loading = true
                                result = null
                                val (p, u2) = withContext(Dispatchers.IO) { PluginAuth.startLogin(pluginName) }
                                loading = false
                                proc = p
                                url = u2
                                if (u2 == null) err = "重新生成失败"
                            }
                        },
                    )
                }
            }

            result?.let {
                Text(
                    text = it,
                    kind = CouiTextKind.ItemSummary,
                    color = if (it.startsWith("授权成功")) cs.accent else CouiDestructive,
                )
            }
        }
    }
}

/** COUI 没有公开的「带下划线的输入框」快捷封装，这里用最小实现包一层。 */
@Composable
private fun InputDialogField(
    state: androidx.compose.foundation.text.input.TextFieldState,
    placeholder: String,
) {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(CouiTheme.colorScheme.onSurface.copy(alpha = 0.05f))
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        com.itos.coui.textfield.UnderlinedTextField(
            modifier = Modifier.fillMaxWidth(),
            value = state.text.toString(),
            onValueChange = { v -> state.edit { replace(0, length, v) } },
            placeholder = placeholder,
            clearable = state.text.isNotEmpty(),
        )
    }
}
