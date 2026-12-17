package com.agyapp.client

import com.itos.coui.shape.CouiShape
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.itos.coui.button.Button
import com.itos.coui.button.CouiButtonStyle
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
 * 正确链路（对齐 DroidGravity v2.4.9：直接把 CLI stdout 交给系统浏览器，让本地
 * 回调自动完成，不再靠"让用户粘贴用过的 code"）：
 *   1. 先清旧凭证，避免"已登录"时点登录只是刷新旧 token、回调空等。
 *   2. 后台常驻一个读取协程跑 `<cli> auth login`，持续读 stdout：
 *      - 扫到 OAuth URL → 交给系统浏览器打开；
 *      - 扫到 `Authentication successful!` / `Credentials saved` 或进程正常退出 → 成功；
 *      - 扫到 `authentication failed` / `invalid_grant` → 失败。
 *   3. 同时每 1.2s 轮询一次 `auth status`，一旦 `Logged in` 立即成功并自动关面板。
 *   4. 粘贴框只作兜底。
 *
 * 关键：手机上 127.0.0.1 全机共享——浏览器登录后 Google 跳回 CLI 的
 * `127.0.0.1:<端口>/?code=...`，这一跳直接打通 CLI 回调，code 被 CLI 消费并
 * 自动换 token。之后再让用户把同一个 code 粘一次，就是"用过的 code 再换一次"，
 * Google 必回 `invalid_grant`。所以完成动作必须交给自动检测。
 */
internal object PluginAuth {

    private val AUTH_SUBCOMMANDS = listOf("auth login")

    /**
     * 用户提供的自定义 Google OAuth 客户端（可选）。
     *
     * 为什么需要：gmail / gdrive / gdocs / gsheets / gslides 这几个插件的权限属于 Google
     * Restricted Scopes，官方客户端的 OAuth ID 没通过安全评估，一律 `403 restricted_client`。
     * 用户可以自己到 Google Cloud 建一个 OAuth 客户端（Desktop 类型），把自建范围里加上
     * 对应权限，并在测试模式下添加自己的账号，再通过 CLI 的
     * `auth login --client-id <id> --client-secret <secret>` 走自己的客户端登录。
     *
     * 存在 SharedPreferences `agy_plugin_oauth`（只存本机，不外传）。
     */
    private const val PREFS = "agy_plugin_oauth"
    private const val KEY_CLIENT_ID = "client_id"
    private const val KEY_CLIENT_SECRET = "client_secret"

    data class CustomOAuth(val clientId: String, val clientSecret: String) {
        val configured: Boolean get() = clientId.isNotBlank() && clientSecret.isNotBlank()
    }

    fun loadCustomOAuth(pluginName: String): CustomOAuth {
        val ctx = com.agyapp.client.AppCtx.get() ?: return CustomOAuth("", "")
        val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return CustomOAuth(
            clientId = sp.getString("${pluginName}_$KEY_CLIENT_ID", "")?.trim().orEmpty(),
            clientSecret = sp.getString("${pluginName}_$KEY_CLIENT_SECRET", "")?.trim().orEmpty(),
        )
    }

    fun saveCustomOAuth(pluginName: String, clientId: String, clientSecret: String) {
        val ctx = com.agyapp.client.AppCtx.get() ?: return
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("${pluginName}_$KEY_CLIENT_ID", clientId.trim())
            .putString("${pluginName}_$KEY_CLIENT_SECRET", clientSecret.trim())
            .apply()
    }

    fun clearCustomOAuth(pluginName: String) {
        val ctx = com.agyapp.client.AppCtx.get() ?: return
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .remove("${pluginName}_$KEY_CLIENT_ID")
            .remove("${pluginName}_$KEY_CLIENT_SECRET")
            .apply()
    }

    /** 拼接自定义客户端的命令行参数；未配置返回空串。 */
    fun customOAuthArgs(pluginName: String): String {
        val c = loadCustomOAuth(pluginName)
        if (!c.configured) return ""
        return "--client-id ${shq(c.clientId)} --client-secret ${shq(c.clientSecret)}"
    }
    private val SUCCESS_MARKERS = listOf("Authentication successful", "Credentials saved")

    fun looksSuccess(out: String) = SUCCESS_MARKERS.any { out.contains(it, ignoreCase = true) }

    fun looksFailure(out: String) =
        out.contains("authentication failed", ignoreCase = true) ||
            out.contains("invalid_grant", ignoreCase = true) ||
            out.contains("failed to obtain credentials", ignoreCase = true)

    /**
     * 授权失败的原因分类。
     *
     * 原来所有失败都显示「授权失败 + 最后几行原始输出」，用户看不懂。
     * 实际失败就那么几类，每一类都有对应动作，这里按特征串归类并给出该怎么处理。
     */
    data class AuthFailure(
        /** 一句话原因 */
        val title: String,
        /** 可执行的下一步 */
        val action: String,
        /** 归类依据，调试时能看到命中了哪条 */
        val kind: Kind,
    ) {
        enum class Kind { ScopeRestricted, DNS, TLS, CodeExpired, Network, Unknown }
    }

    /** 把 CLI 的原始输出归类成一个可读的失败原因；识别不出就返回 Unknown。 */
    fun classifyFailure(raw: String): AuthFailure {
        val t = raw.lowercase()
        return when {
            // 权限范围未注册 / 客户端被限制：服务端直接拒绝，和本机网络、证书全都无关。
            // 典型是 Gmail 的 4 个 Restricted Scope（readonly/send/compose/modify）：
            // Antigravity 官方没做 Google 的安全评估，所以任何用户授权都会 403。
            t.contains("restricted_client") ||
                t.contains("unregistered scope") ||
                t.contains("access_denied") && t.contains("scope") ||
                t.contains("invalid_scope") ->
                AuthFailure(
                    title = "Google 拒绝了这个插件申请的权限",
                    action = "该插件需要的权限属于 Google 的受限范围（Restricted Scopes），官方客户端没有申请资格。" +
                        "可以在下方填写你自己的 Google OAuth 客户端（Google Cloud → 凭据 → OAuth 客户端 ID，类型选「桌面应用」），" +
                        "用自建客户端重新授权即可；或者换成不需要这些权限的插件",
                    kind = AuthFailure.Kind.ScopeRestricted,
                )

            // DNS：Go 的 resolver 报错，说明 resolv.conf 那条链路没通
            t.contains("connection refused") ||
                t.contains("no such host") ||
                t.contains("server misbehaving") ||
                t.contains("dial tcp") && t.contains(":53") ||
                t.contains("lookup oauth2.googleapis.com") ->
                AuthFailure(
                    title = "DNS 解析失败：连不上 Google 的登录服务器",
                    action = "点「修复插件网络」，然后重新授权",
                    kind = AuthFailure.Kind.DNS,
                )

            // TLS：VPN 做了 MITM，Go 不认那张证
            t.contains("x509") ||
                t.contains("certificate signed by unknown authority") ||
                t.contains("tls: failed to verify certificate") ->
                AuthFailure(
                    title = "证书不被信任：可能开了 VPN 并启用了抓包",
                    action = "关掉 VPN 的 HTTPS 抓包（MITM），或换成不抓包的模式后重试",
                    kind = AuthFailure.Kind.TLS,
                )

            // code 过期 / 已用：手机 127.0.0.1 共享，浏览器跳回时 CLI 已经消费掉了
            t.contains("invalid_grant") ||
                t.contains("expired") ||
                t.contains("code was already redeemed") ->
                AuthFailure(
                    title = "授权码已失效或已被使用",
                    action = "重新点「授权」，在浏览器里完成登录后不要手动粘贴授权码，等它自动完成",
                    kind = AuthFailure.Kind.CodeExpired,
                )

            // 其他网络层
            t.contains("timeout") ||
                t.contains("deadline exceeded") ||
                t.contains("network is unreachable") ||
                t.contains("i/o timeout") ->
                AuthFailure(
                    title = "网络超时：连不上登录服务器",
                    action = "检查网络后重试；如果一直失败，确认代理端口是否可用",
                    kind = AuthFailure.Kind.Network,
                )

            else -> AuthFailure(
                title = "授权失败",
                action = "可以再试一次；若反复失败，把下面的原始输出反馈出来",
                kind = AuthFailure.Kind.Unknown,
            )
        }
    }

    /** 把失败整理成给用户看的文本：原因 + 该做什么 + 原始输出（截断）。 */
    fun failureText(raw: String): String {
        val f = classifyFailure(raw)
        val tail = cleanLines(raw)
        return buildString {
            append(f.title)
            append("\n建议：").append(f.action)
            if (tail.isNotBlank() && f.kind == AuthFailure.Kind.Unknown) {
                append("\n\n原始输出：\n").append(tail.take(400))
            }
        }
    }

    /**
     * 插件里带的 CLI 可执行文件路径，找不到返回 null。
     * 目录是 `antigravity-cli/bin`（不是 `antigravity/bin`）；老版本写在后者，一起兜住。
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
     * 构造 `<cli>` 命令需要的环境前缀。
     *
     * 关键：插件 CLI 是**静态 Go 二进制**，它不经过 Android netd，而是自己解析
     * `/etc/resolv.conf`——而 Android 上这个文件根本不存在（`/etc` 是只读的
     * `/system/etc`），于是 Go 退回 127.0.0.1:53/::1 → `connection refused`，
     * 连 `oauth2.googleapis.com` 都到不了；就算能到，FlClash 之类 VPN 做了 TLS
     * MITM，Go 默认也不信任它的 CA 目录。
     *
     * 解法（两层一起治，实测有效）：
     *   ① `HTTPS_PROXY=http://127.0.0.1:<port>`：把代理指向本机 VPN 的 HTTP 口。
     *      代理用 IP 直连、免 DNS；Go 对 HTTPS 目标会把域名交给代理去解析。
     *   ② `SSL_CERT_DIR=/system/etc/security/cacerts`：让 Go 信任系统 CA（含 VPN
     *      的 MITM 根证书）→ 不再 `x509: certificate signed by unknown authority`。
     *   两者齐备后错误会从"连接失败"变成 `invalid_grant`（那只是假 code 被 Google
     *   正常拒绝），换真 code 即成功。
     *
     * 代理端口优先用用户配置（proxyUrl）；为空则自动探测常见本机端口。
     */
    private fun envFor(proxyUrl: String): String {
        // DNS 由 $HOME/etc/resolv.conf（PluginNet 生成 + 二进制已 patch 成相对路径）解决，
        // 不再强依赖代理；用户显式配置了代理才透传。
        val proxy = proxyUrl.trim().let {
            if (it.isEmpty()) "" else if (it.startsWith("http")) it else "http://$it"
        }
        val proxyEnv = if (proxy.isBlank()) "" else {
            val q = shq(proxy)
            "HTTPS_PROXY=$q HTTP_PROXY=$q ALL_PROXY=$q https_proxy=$q http_proxy=$q all_proxy=$q"
        }
        return "$proxyEnv " +
            "SSL_CERT_DIR=/system/etc/security/cacerts " +
            "HOME=$HOME_DIR ANTIGRAVITY_APP_DATA_DIR=$HOME_DIR/.gemini/antigravity " +
            "PATH=$HOME_DIR/.gemini/antigravity-cli/bin:$HOME_DIR/.gemini/antigravity/bin:/system/bin"
    }

    /** 在 $HOME 目录起进程（命中 patched 相对 resolv.conf）；root 走 su，免 root 走 Shizuku(shell)/sh；stdout/stderr 分开。 */
    private fun startProcess(cmd: String): Process? {
        return runCatching {
            if (!RuntimeEnv.rootMode) {
                if (ShizukuShell.isReady()) {
                    ShizukuShell.exec("cd ${shq(HOME_DIR)} && $cmd", merge = false)
                } else {
                    ProcessBuilder("/system/bin/sh", "-c", cmd)
                        .directory(java.io.File(HOME_DIR)).start()
                }
            } else {
                var chosen: ProcessBuilder? = null
                var last: java.io.IOException? = null
                for (path in SU_CANDIDATES) {
                    try { chosen = ProcessBuilder(path, "-c", cmd); break }
                    catch (e: java.io.IOException) { last = e }
                }
                val pb = chosen ?: throw (last ?: java.io.IOException("找不到可执行的 su"))
                pb.redirectErrorStream(false).directory(java.io.File(HOME_DIR)).start()
            }
        }.getOrNull()
    }

    /** 环境准备：写 resolv.conf + 打 patch（登录/状态/登出前都先确保）。 */
    fun prepare(pluginName: String) {
        runCatching {
            val ctx = com.agyapp.client.AppCtx.get() ?: return
            PluginNet.writeResolvConf(ctx)
            PluginNet.patchPlugin(ctx, pluginName)
        }
    }

    /** 发起登录：返回进程（供外部读 stdout 与结束），拿不到 CLI 时返回 null。调用前请先 [logout]。 */
    fun startLogin(pluginName: String, proxyUrl: String): Process? {
        prepare(pluginName)
        val cli = cliPath(pluginName) ?: return null
        val env = envFor(proxyUrl)
        val extra = customOAuthArgs(pluginName)
        for (sub in AUTH_SUBCOMMANDS) {
            val cmd = if (extra.isNotEmpty()) "$env $cli $sub $extra" else "$env $cli $sub"
            runCatching { startProcess(cmd) }.getOrNull()?.let { return it }
        }
        return null
    }

    /**
     * 该插件的授权是否被 Google 的 Restricted Scope 挡住。
     * 只有官方客户端会碰到；用户配置了自定义 OAuth 客户端时不再算「无解」。
     */
    fun isRestrictedByGoogle(pluginName: String): Boolean =
        pluginName.lowercase() in setOf("gmail", "gdrive", "gdocs", "gsheets", "gslides")

    /** 从一行输出里扫出 OAuth 授权 URL；没有返回 null。 */
    fun extractUrl(line: String): String? {
        val m = Regex("https://[^\\s\"']+").find(line) ?: return null
        val url = m.value
        return if (url.contains("accounts.google.com") || url.contains("/o/oauth2")) url else null
    }

    /** 清掉该插件的旧凭证，保证重新点授权是"新登录"而不是"刷新旧 token"。 */
    fun logout(pluginName: String, proxyUrl: String) {
        val cli = cliPath(pluginName) ?: return
        val env = envFor(proxyUrl)
        runCatching {
            val p = startProcess("$env timeout 20 $cli auth logout") ?: return
            p.waitFor(22, java.util.concurrent.TimeUnit.SECONDS)
            runCatching { p.inputStream.bufferedReader().readText() }
            runCatching { p.destroy() }
        }
    }

    /** 把用户粘贴的授权码/重定向地址写回 CLI，等它结束（兜底路径）。 */
    /**
     * 把用户粘贴的授权码/重定向地址写回 CLI，等它结束（兜底路径）。
     *
     * 注意：stdout 由调用方的常驻读取协程独占，**不能再开第二个 reader**（双 reader 会抢流、吞输出）。
     * 所以这里只负责写 stdin + 等进程结束，结果文本通过 [outputSupplier] 从共享缓冲取。
     */
    suspend fun submitCode(proc: Process, codeOrUrl: String, outputSupplier: () -> String): String = withContext(Dispatchers.IO) {
        runCatching {
            proc.outputStream.bufferedWriter().use { w ->
                w.write(codeOrUrl.trim())
                w.newLine()
                w.flush()
            }
            val done = proc.waitFor(30, java.util.concurrent.TimeUnit.SECONDS)
            val out = outputSupplier()
            val clean = cleanLines(out)
            when {
                !done -> "提交后 CLI 没在 30 秒内结束。\n建议：重新点「授权」，在浏览器里完成登录后等它自动关闭，不要手动粘贴"
                proc.exitValue() == 0 && !looksFailure(out) ->
                    "授权成功" + if (clean.isNotEmpty()) "\n$clean" else ""
                else -> failureText(out)
            }
        }.getOrElse { "提交失败：${it.message}" }
    }

    /** 当前授权状态（同步读，别在主线程调）。 */
    fun status(pluginName: String, proxyUrl: String): String {
        prepare(pluginName)
        val cli = cliPath(pluginName) ?: return "找不到该插件的 CLI"
        val env = envFor(proxyUrl)
        return runCatching {
            val p = startProcess("$env timeout 15 $cli auth status") ?: return "无法启动授权状态检查"
            p.waitFor(20, java.util.concurrent.TimeUnit.SECONDS)
            val txt = (p.inputStream.bufferedReader().readText()) +
                (runCatching { p.errorStream.bufferedReader().readText() }.getOrDefault(""))
            runCatching { p.destroy() }
            cleanLines(txt).take(300)
        }.getOrElse { "读取状态失败：${it.message}" }
    }

    fun statusSaysLoggedIn(status: String): Boolean =
        status.contains("Status: Logged in", ignoreCase = true) ||
            status.contains("Logged in as", ignoreCase = true)

    private fun cleanLines(raw: String): String = raw.lines()
        .filterNot { it.startsWith("ERROR: logging before google.Init") }
        .filter { it.isNotBlank() }
        .takeLast(6)
        .joinToString("\n")
}

/** 授权弹层：自动跑 auth login、开浏览器、盯 stdout + 轮询状态，成功后自动关闭。 */
@Composable
internal fun PluginAuthSheet(
    pluginName: String,
    proxyUrl: String,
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
    var success by remember(pluginName) { mutableStateOf(false) }
    var submitting by remember(pluginName) { mutableStateOf(false) }
    var statusText by remember(pluginName) { mutableStateOf<String?>(null) }
    var statusLoggedIn by remember(pluginName) { mutableStateOf(false) }
    val outBuf = remember(pluginName) { StringBuilder() }   // 常驻 reader 独占写入，submitCode 只读
    val codeState = rememberTextFieldState("")
    // 自定义 OAuth 客户端（给被 Google Restricted Scope 挡住的 Google 插件用）
    var oauthNonce by remember(pluginName) { mutableStateOf(0) }
    val savedOAuth = remember(pluginName, oauthNonce) { PluginAuth.loadCustomOAuth(pluginName) }
    val cidState = rememberTextFieldState(savedOAuth.clientId)
    val secretState = rememberTextFieldState(savedOAuth.clientSecret)
    LaunchedEffect(pluginName, oauthNonce) {
        cidState.edit { replace(0, length, savedOAuth.clientId) }
        secretState.edit { replace(0, length, savedOAuth.clientSecret) }
    }
    var showCustomOAuth by remember(pluginName) { mutableStateOf(PluginAuth.isRestrictedByGoogle(pluginName)) }

    fun openBrowser(u: String) {
        runCatching {
            ctx.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(u)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    suspend fun refreshStatus() {
        val st = withContext(Dispatchers.IO) { PluginAuth.status(pluginName, proxyUrl) }
        statusText = st
        statusLoggedIn = PluginAuth.statusSaysLoggedIn(st)
    }

    fun finishSuccess(msg: String) {
        if (success) return
        success = true
        result = msg
        statusLoggedIn = true
        scope.launch {
            delay(1200)
            visibleState.value = false
            onFinished(msg)
        }
    }

    // 主流程：清旧凭证 → 起登录 → 常驻读 stdout → 开浏览器 → 轮询状态
    LaunchedEffect(pluginName, oauthNonce) {
        loading = true
        err = null
        result = null
        success = false
        statusLoggedIn = false

        refreshStatus()
        val p = withContext(Dispatchers.IO) {
            PluginAuth.logout(pluginName, proxyUrl)
            PluginAuth.startLogin(pluginName, proxyUrl)
        }
        if (p == null) {
            loading = false
            err = "这个插件没有可用的授权命令，或它不需要登录"
            return@LaunchedEffect
        }
        proc = p

        // 常驻读取：stdout 专解析 URL / 成功；stderr 用 StreamDrain 后台排空 + 脱敏 + 扫失败。
        // 两流分开读，避免「同一条流两个 reader 抢数据」，也避免 stderr 写满管道阻塞子进程。
        launch(Dispatchers.IO) {
            val sawFailure = java.util.concurrent.atomic.AtomicBoolean(false)
            // 累积整段 stderr（限长）：只留一行没法判断是 DNS、证书还是 code 过期
            val errTail = java.util.concurrent.atomic.AtomicReference<String>("")
            val errLines = java.util.Collections.synchronizedList(ArrayList<String>())
            // stderr：单独线程 drain
            val errJob = launch(Dispatchers.IO) {
                try {
                    p.errorStream.bufferedReader().use { er ->
                        while (true) {
                            val line = er.readLine() ?: break
                            val clean = SensitiveDataRedactor.redactLine(line.trim()).orEmpty()
                            if (clean.isNotBlank()) {
                                errLines.add(clean)
                                // 只留最近 40 行，避免长跑进程把内存撑起来
                                if (errLines.size > 40) errLines.removeAt(0)
                                errTail.set(errLines.joinToString("\n"))
                            }
                            if (PluginAuth.looksFailure(clean)) sawFailure.set(true)
                        }
                    }
                } catch (_: Throwable) {
                }
            }
            // stdout：解析 URL / 成功
            var sawSuccess = false
            try {
                p.inputStream.bufferedReader().use { br ->
                    while (true) {
                        val line = br.readLine() ?: break
                        outBuf.append(line).append('\n')
                        if (outBuf.length > 16000) outBuf.delete(0, outBuf.length - 10000)
                        if (url == null) {
                            PluginAuth.extractUrl(line)?.let { u ->
                                withContext(Dispatchers.Main) {
                                    url = u
                                    loading = false
                                    openBrowser(u)
                                }
                            }
                        }
                        if (PluginAuth.looksSuccess(line)) sawSuccess = true
                    }
                }
            } catch (_: Throwable) {
            }
            runCatching { errJob.join() }
            val code = runCatching { p.waitFor() }.getOrDefault(-1)
            withContext(Dispatchers.Main) {
                loading = false
                if (!success) {
                    if (code == 0 && (sawSuccess || PluginAuth.looksSuccess(outBuf.toString()))) {
                        finishSuccess("授权成功")
                    } else {
                        val raw = errTail.get().orEmpty()
                        if (sawFailure.get()) {
                            val text = PluginAuth.failureText(raw)
                            err = text
                            result = text
                        } else if (code != 0) {
                            // 进程异常退出但没扫到明确的失败标记：也要给结论，不能静默
                            val text = if (raw.isBlank()) {
                                "授权进程异常退出（退出码 $code）\n建议：重新点「授权」再试一次"
                            } else {
                                PluginAuth.failureText(raw)
                            }
                            err = text
                            result = text
                        }
                    }
                }
            }
        }

        // 状态轮询：每 1.2s 看一次 auth status，Logged in 就收敛成功
        launch(Dispatchers.IO) {
            repeat(40) {
                if (success) return@launch
                val st = PluginAuth.status(pluginName, proxyUrl)
                withContext(Dispatchers.Main) {
                    statusText = st
                    statusLoggedIn = PluginAuth.statusSaysLoggedIn(st)
                }
                if (PluginAuth.statusSaysLoggedIn(st)) {
                    withContext(Dispatchers.Main) { finishSuccess("授权成功") }
                    return@launch
                }
                delay(1200)
            }
        }

        // 最多等 10s 拿 URL，拿不到提示
        delay(10_000)
        if (url == null && !success) {
            loading = false
            if (err == null) err = "没有拿到授权链接。点「重新生成链接」再试，或用下方兜底粘贴。"
        }
    }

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
                .heightIn(max = 560.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            statusText?.let {
                Text(
                    text = "当前状态：" + it.replace('\n', ' '),
                    kind = CouiTextKind.GroupFooter,
                    color = if (statusLoggedIn) cs.accent else cs.onSurfaceVariant,
                )
            }

            if (loading) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CouiSmallSpinner(size = 14.dp, strokeWidth = 1.6.dp, color = cs.accent)
                    Spacer(Modifier.width(8.dp))
                    Text(text = "正在生成授权链接…", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant)
                }
            }

            err?.let {
                Text(text = it, kind = CouiTextKind.ItemSummary, color = CouiDestructive)
            }

            // 被 Google Restricted Scope 拦住的插件：给一条自建 OAuth 客户端的路
            if (showCustomOAuth || savedOAuth.configured) {
                Text(
                    text = "使用自己的 Google OAuth 客户端（可选）",
                    kind = CouiTextKind.ItemTitle,
                    color = cs.onSurface,
                )
                Text(
                    text = "在 Google Cloud 控制台 → API 和服务 → 凭据 → 创建 OAuth 客户端 ID，类型选「桌面应用」，" +
                        "把返回的客户端 ID 与密钥填在这里，再点「保存并重试授权」。填过一次后会自动记住。",
                    kind = CouiTextKind.GroupFooter,
                    color = cs.onSurfaceVariant,
                )
                InputField(cidState, "OAuth Client ID（xxx.apps.googleusercontent.com）")
                InputField(secretState, "OAuth Client Secret")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        text = "保存并重试授权",
                        style = CouiButtonStyle.Secondary,
                        enabled = cidState.text.isNotBlank() && secretState.text.isNotBlank(),
                        onClick = {
                            PluginAuth.saveCustomOAuth(pluginName, cidState.text.toString(), secretState.text.toString())
                            oauthNonce++
                        },
                    )
                    if (savedOAuth.configured) {
                        Button(
                            text = "清除自定义客户端",
                            style = CouiButtonStyle.Secondary,
                            onClick = {
                                PluginAuth.clearCustomOAuth(pluginName)
                                oauthNonce++
                            },
                        )
                    }
                }
            } else {
                Button(
                    text = "填自定义 Google OAuth 客户端",
                    style = CouiButtonStyle.Secondary,
                    onClick = { showCustomOAuth = true },
                )
            }

            url?.let { u ->
                Text(
                    text = "第 1 步：已在浏览器打开授权页。登录并「允许」后会自动完成，不用手动复制。",
                    kind = CouiTextKind.ItemTitle,
                    color = cs.onSurface,
                )
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(CouiShape(12.dp, 3f))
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
                        text = "重新打开浏览器",
                        style = CouiButtonStyle.Primary,
                        onClick = { openBrowser(u) },
                    )
                    Button(
                        text = "复制链接",
                        style = CouiButtonStyle.Secondary,
                        onClick = { clipboard.setText(AnnotatedString(u)) },
                    )
                }

                Spacer(Modifier.height(2.dp))
                Text(
                    text = "第 2 步（一般不需要）：若浏览器停在 127.0.0.1 的报错页，说明回调没打回来，" +
                        "可把地址栏整条链接或其中的 code 粘到下面兜底提交。",
                    kind = CouiTextKind.GroupFooter,
                    color = cs.onSurfaceVariant,
                )
                InputField(codeState, "可选：粘贴回调地址或授权码")

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        text = if (submitting) "提交中…" else "兜底提交",
                        style = CouiButtonStyle.Secondary,
                        enabled = !submitting && codeState.text.isNotBlank() && !success,
                        onClick = {
                            val p = proc
                            if (p == null) {
                                result = "授权进程已结束，请关闭重来"
                            } else {
                                submitting = true
                                scope.launch {
                                    val r = PluginAuth.submitCode(p, codeState.text.toString()) { outBuf.toString() }
                                    submitting = false
                                    result = r
                                    refreshStatus()
                                    if (r.startsWith("授权成功")) finishSuccess(r) else err = r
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
                                err = null
                                success = false
                                url = null
                                val p = withContext(Dispatchers.IO) {
                                    PluginAuth.logout(pluginName, proxyUrl)
                                    PluginAuth.startLogin(pluginName, proxyUrl)
                                }
                                proc = p
                                if (p == null) { loading = false; err = "重新生成失败" }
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
private fun InputField(
    state: androidx.compose.foundation.text.input.TextFieldState,
    placeholder: String,
) {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(CouiShape(12.dp, 3f))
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
