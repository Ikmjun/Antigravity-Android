package com.agyapp.client

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.util.Base64
import android.webkit.MimeTypeMap
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URI
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

// AccountService：多账号仓库、OAuth 登录、Token 校验与修复
    /**
 * 所有可能存放 Antigravity 登录凭证的路径，按「当前版本优先」排序。
 *
 * 2026-12 实测：新版 CLI 写 `antigravity-oauth-token-unified`，旧版写
 * `antigravity-oauth-token`。只认旧名会导致 CLI 已登录（login --status 显示
 * Signed in）但 App 仍判为未登录。
 */
internal fun tokenCandidates(): List<String> = listOf(
    "$HOME_DIR/.gemini/antigravity-cli/antigravity-oauth-token-unified",
    "$HOME_DIR/.gemini/antigravity-cli/antigravity-oauth-token",
    "$HOME_DIR/.gemini/antigravity-oauth-token",
)

/** 校验并尝试修复 OAuth token JSON；损坏且无法修复时改名隔离并提示重新登录。 */
fun AgySession.repairTokenIfNeeded(): Boolean {
        // 新版 CLI 写 antigravity-oauth-token-unified，旧版写 antigravity-oauth-token；
        // 两种都要认，否则「CLI 已登录但 App 认为未登录」。
        val paths = tokenCandidates()
        var allHealthy = true
        for (path in paths) {
            val f = File(path)
            if (!f.exists()) continue
            val raw = runCatching {
                if (f.canRead()) f.readText()
                else {
                    val p = execSu("cat ${shq(path)} 2>/dev/null")
                    p.inputStream.bufferedReader().readText().also { p.waitFor() }
                }
            }.getOrNull() ?: continue
            if (runCatching { JSONObject(raw) }.isSuccess) continue

            var candidate = raw.trimEnd()
            var repaired: String? = null
            for (attempt in 1..3) {
                if (!candidate.endsWith("}")) break
                candidate = candidate.dropLast(1).trimEnd()
                if (runCatching { JSONObject(candidate) }.isSuccess) {
                    repaired = candidate
                    break
                }
            }
            if (repaired != null) {
                val wrote = runCatching {
                    if (f.canWrite()) {
                        f.writeText(repaired)
                        true
                    } else {
                        val tmp = File(context.cacheDir, "token-repair.tmp")
                        tmp.writeText(repaired)
                        execSu("cp -f ${shq(tmp.absolutePath)} ${shq(path)} && chmod 644 ${shq(path)}").waitFor() == 0
                    }
                }.getOrDefault(false)
                if (!wrote) allHealthy = false
            } else {
                allHealthy = false
                val corruptPath = "$path.corrupt-${System.currentTimeMillis()}"
                val renamed = runCatching {
                    if (f.renameTo(File(corruptPath))) true
                    else execSu("mv -f ${shq(path)} ${shq(corruptPath)}").waitFor() == 0
                }.getOrDefault(false)
                if (renamed || !File(path).exists()) {
                    main.post { initLog = "登录凭据已损坏，请重新登录" }
                }
            }
        }
        return allHealthy
    }

    /** 通过执行 `antigravity models`（20 秒超时）验证当前凭据是否真正可用。 */
fun AgySession.verifyAuthWithModels(): Boolean {
        val out = runCatching {
            val p = execSu("${proxyEnvPrefix()}HOME=$HOME_DIR PATH=/system/bin timeout 20 $NATIVE models 2>&1")
            p.inputStream.bufferedReader().readText().also { p.waitFor() }
        }.getOrDefault("")
        if (out.isBlank()) return false
        val low = out.lowercase(Locale.US)
        if (low.contains("error:") || low.contains("please sign in")) return false
        return low.contains("gemini") || low.contains("claude")
    }

internal fun AgySession.extractTokenEmail(): String {
        val candidates = tokenCandidates()
        for (path in candidates) {
            val raw = runCatching {
                val cp = execSu("cat ${shq(path)} 2>/dev/null")
                val txt = cp.inputStream.bufferedReader().readText().trim()
                cp.waitFor()
                txt
            }.getOrDefault("")
            if (raw.isBlank()) continue
            val obj = runCatching { JSONObject(raw) }.getOrNull() ?: continue
            val direct = obj.optString("email").ifBlank { obj.optString("account") }
            if (direct.contains("@")) return direct
            val idToken = obj.optString("id_token")
            if (idToken.count { it == '.' } >= 2) {
                val email = runCatching {
                    val payload = idToken.split('.')[1]
                    val decoded = String(android.util.Base64.decode(payload, android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or android.util.Base64.NO_PADDING))
                    JSONObject(decoded).optString("email")
                }.getOrDefault("")
                if (email.contains("@")) return email
            }
        }
        return ""
    }

internal fun AgySession.hasValidTokenOnDisk(minMtimeSec: Long = 0L): Boolean {
        val candidates = tokenCandidates()
        return candidates.any { path ->
            val raw = runCatching {
                val cmd = if (minMtimeSec > 0L) {
                    "t=\$(stat -c %Y ${shq(path)} 2>/dev/null || echo 0); [ \"\$t\" -ge $minMtimeSec ] && cat ${shq(path)} 2>/dev/null"
                } else {
                    "cat ${shq(path)} 2>/dev/null"
                }
                val cp = execSu(cmd)
                val txt = cp.inputStream.bufferedReader().readText().trim()
                cp.waitFor()
                txt
            }.getOrDefault("")
            raw.isNotBlank() && runCatching { JSONObject(raw) }.isSuccess
        }
    }

fun AgySession.submitOAuthCode(code: String) {
        val c = code.trim()
        if (c.isEmpty()) return
        if (oauthSubmitting) return
        oauthSubmitting = true
        oauthResult = ""
        val submitSec = System.currentTimeMillis() / 1000L - 2L
        // 本次提交的时刻：失败时只看这之后写入的日志，确保拿到的是本次的拒绝原因
        val submitAtSec = System.currentTimeMillis() / 1000L
        Thread {
            runCatching {
                val p = oauthProcess
                p?.outputStream?.let { out ->
                    out.write((c + "\r").toByteArray())
                    out.flush()
                }
                main.post { initLog = "已提交授权码，正在等待凭据落盘…" }
                // 快速轮询 token 文件落盘，不等 PTY 慢慢进 TUI 或超时退出
                val okRef = java.util.concurrent.atomic.AtomicBoolean(false)
                // 注意：命中后不能 return@Thread，否则下面的刷新和结论都会被跳过，
                // 用户提交完仍然什么都看不到。
                for (i in 0 until 50) {
                    if (!ptyRunning || oauthProcess !== p) break
                    Thread.sleep(300L)
                    if (hasValidTokenOnDisk(submitSec)) {
                        ptyRunning = false
                        runCatching { p?.destroy() }
                        okRef.set(true)
                        break
                    }
                }
                // 轮询结束：无论成功、失败还是超时，都必须刷新账号状态并给出结论。
                // 之前这里只是静默 return，用户提交完什么都看不到，
                // 要自己再点一次「重新检查」才知道到底成没成。
                main.post {
                    refreshRuntime()
                    refreshAccounts()
                    // oauthSubmitting 由 UI 在 oauthResult 变化后清零，这里先把结果写出来
                    oauthResult = if (okRef.get()) {
                        "登录成功"
                    } else {
                        // 优先用 Google 给出的资格拒绝原因（如「账号不符合 Antigravity
                        // 使用资格」），它比笼统的「未检测到凭据」有用得多。
                        val refusal = runCatching { LoginRefusalReader.read(submitAtSec) }.getOrNull()
                        if (!refusal.isNullOrBlank()) {
                            "登录失败：$refusal"
                        } else {
                            "未检测到有效凭据：授权码可能无效或已过期，请重新登录"
                        }
                    }
                    oauthSubmitting = false
                    initLog = oauthResult
                    if (okRef.get()) runCatching { AccountVault.syncActive(context) }
                }
            }.onFailure {
                main.post {
                    oauthSubmitting = false
                    oauthResult = "提交授权码失败：${it.message}"
                    initLog = oauthResult
                }
            }
        }.start()
    }

fun AgySession.startOAuthLogin() {
        // 防重入，但不能因为上一次残留状态把用户永久锁死：
        // 上次登录失败/超时后若 oauthInProgress 没复位，这里会直接 return，
        // 表现为「弹窗一直卡在正在获取登录链接」。
        if (oauthInProgress) {
            val t = oauthThread
            // 旧线程已经结束 → 状态是脏的，强制复位继续
            if (t != null && t.isAlive) return
            oauthInProgress = false
            oauthThread = null
            oauthProcess = null
        }
        oauthInProgress = true
        oauthResult = ""
        oauthSubmitting = false
        // 必须先取出旧进程再置空，否则 prevProcess 恒为 null，旧 PTY 永远不被清理
        val prevProcess = oauthProcess
        val prevThread = oauthThread
        oauthProcess = null
        ptyRunning = false
        val worker = Thread {
            try {
                // 清理旧进程与旧流，并等待旧读线程退出
                if (prevProcess != null) {
                    runCatching { prevProcess.inputStream.close() }
                    runCatching { prevProcess.outputStream.close() }
                    runCatching { prevProcess.errorStream.close() }
                    runCatching { prevProcess.destroy() }
                }
                if (prevThread != null && prevThread !== Thread.currentThread()) {
                    // 最多等 300ms；旧线程若还阻塞在 read() 上也不能拖住这次登录
                    runCatching { prevThread.join(300) }
                }
                main.post {
                    oauthUrl = ""
                    initLog = "正在通过内置 PTY 获取官方 Google 登录链接…"
                }
                val ptyFile = File(context.applicationInfo.nativeLibraryDir, "libagypty.so")
                if (!ptyFile.exists()) {
                    restorePrevAccountOnFailure()
                    main.post { initLog = "PTY 组件缺失（libagypty.so 未安装），请重新安装应用" }
                    return@Thread
                }
                // 每次发起新登录前必须清除旧 active token，避免新登录复用旧凭证
                AccountVault.prepareForNewLogin()
                // 关键：CLI 认为自己已登录时，`login` 不会重新给出授权链接
                //（实测：已登录状态下跑同一条命令，直接输出 Signed in as ... 就结束，
                //  于是 App 一直等链接直到超时，表现为「添加新账号」永久卡住）。
                // 所以这里先跑一次 logout，把 CLI 侧的登录状态也清掉，而不只是删文件。
                runCatching {
                    val lg = execSu(
                        "${proxyEnvPrefix()}HOME=$HOME_DIR timeout 20 $NATIVE logout 2>&1",
                    )
                    lg.waitFor(22, java.util.concurrent.TimeUnit.SECONDS)
                    lg.inputStream.bufferedReader().readText()
                    runCatching { lg.destroy() }
                }
                val ptyBin = ptyFile.absolutePath
                val regPath = PtyJanitor.registryPath()
                val loginCmd =
                    "mkdir -p $HOME_DIR && echo \$\$ >> ${shq(regPath)} && ${proxyEnvPrefix()}HOME=$HOME_DIR TERM=xterm-256color NO_BROWSER=true " +
                        "exec ${shq(ptyBin)} $NATIVE 2>&1"
                // 免 root 时 App 身份无法 exec 沙箱内的 antigravity，必须交给 Shizuku(shell/root) 执行；
                // 此时保留 stderr 合并，因为 PTY 输出本身就是一条混合流。
                val p = if (!RuntimeEnv.rootMode && ShizukuShell.isReady()) {
                    ShizukuShell.exec(loginCmd, merge = true)
                } else {
                    execSu(loginCmd)
                }
                oauthProcess = p
                ptyRunning = true
                val ansiRe = Regex("""\u001B\[[0-9;?]*[ -/]*[@-~]""")
                // 排除 BEL(\u0007)、ESC(\u001b)、DEL 等控制字符：
                // 实测 CLI 输出里 URL 后面紧跟 \u0007 和 ANSI 序列，不排除会把它们吞进链接里
                val urlRe = Regex("""https://accounts\.google\.com/o/oauth2/[^\s"'<>\u0000-\u001f\u007f]+""")
                val accBuf = StringBuilder()
                var sentEnter = false
                val opened = java.util.concurrent.atomic.AtomicBoolean(false)
                val timedOut = java.util.concurrent.atomic.AtomicBoolean(false)
                var sawKeyringErr = false
                var readErr: Throwable? = null
                val timeoutThread = Thread {
                    try {
                        Thread.sleep(25_000L)
                        if (!opened.get()) {
                            timedOut.set(true)
                            ptyRunning = false
                            runCatching { p.destroy() }
                        }
                    } catch (_: InterruptedException) {}
                }.apply { start() }
                val reader = p.inputStream
                val buf = ByteArray(1024)
                try {
                    while (ptyRunning) {
                        val n = reader.read(buf)
                        if (n <= 0) break
                        val chunk = ansiRe.replace(String(buf, 0, n), "")
                        accBuf.append(chunk)
                        if (accBuf.length > 12000) accBuf.delete(0, accBuf.length - 8000)
                        val text = accBuf.toString()
                        if (!sawKeyringErr && text.contains("keyringAuth: failed to load stored token")) {
                            sawKeyringErr = true
                            repairTokenIfNeeded()
                        }
                        // 交互式 TUI 第一步是「选择登录方式」菜单，实测长这样：
                        //   Select login method:
                        //    > 1. Continue with Google
                        //      2. Use enterprise SSO
                        // 原来的匹配串写的是 "Google OAuth" / "Sign in"，两个都命中不了，
                        // 于是回车永远不发送，15 秒后超时——这就是登录一直卡住的真正原因。
                        val atLoginMenu = text.contains("Continue with Google", ignoreCase = true) ||
                            text.contains("Select login method", ignoreCase = true)
                        if (!sentEnter && atLoginMenu) {
                            sentEnter = true
                            runCatching {
                                // 默认光标已在第 1 项（Continue with Google），直接回车即可
                                p.outputStream.write("\r".toByteArray())
                                p.outputStream.write("\n".toByteArray())
                                p.outputStream.flush()
                            }
                        }
                        if (!opened.get()) {
                            val compact = text.replace("\r", "").replace("\n", "")
                            val m = urlRe.find(compact)
                            if (m != null) {
                                val raw = m.value.trimEnd('.', ',', ')', ']')
                                val cutSecondHttps = raw.indexOf("https://", startIndex = 8)
                                val singleUrl = if (cutSecondHttps > 0) raw.substring(0, cutSecondHttps) else raw
                                val qIdx = singleUrl.indexOf('?')
                                val cleanUrl = if (qIdx > 0) {
                                    val base = singleUrl.substring(0, qIdx)
                                    val seen = HashSet<String>()
                                    val params = singleUrl.substring(qIdx + 1).split('&').filter { kv ->
                                        val k = kv.substringBefore('=')
                                        k.isNotEmpty() && seen.add(k)
                                    }
                                    "$base?${params.joinToString("&")}"
                                } else singleUrl
                                if (cleanUrl.contains("redirect_uri=") && cleanUrl.contains("state=")) {
                                    opened.set(true)
                                    timeoutThread.interrupt()
                                    main.post {
                                        oauthUrl = cleanUrl
                                        initLog = "已获取登录链接，请点「打开登录页」授权后粘贴授权码"
                                    }
                                }
                            }
                        }
                        if (text.contains("authenticated successfully") || text.contains("Signed in")) {
                            break
                        }
                    }
                } catch (ioe: java.io.IOException) {
                    val msg = ioe.message.orEmpty()
                    val normalClose = msg.contains("read interrupted by close", ignoreCase = true) ||
                        msg.contains("Stream closed", ignoreCase = true)
                    if (!normalClose) {
                        readErr = ioe
                    }
                }
                timeoutThread.interrupt()
                ptyRunning = false
                runCatching { p.inputStream.close() }
                runCatching { p.outputStream.close() }
                runCatching { p.errorStream.close() }
                runCatching { p.destroy() }
                if (oauthProcess === p) oauthProcess = null

                // 收尾：以 AccountVault.readActiveToken() 为唯一依据，同步账号仓库并刷新状态
                repairTokenIfNeeded()
                // 免 root 下 CLI 由 Shizuku(root) 写出 token，属主/权限可能让 App 读不到，这里统一修正
                AccountVault.fixTokenPerms()
                val tokenObj = AccountVault.readActiveToken()
                if (tokenObj != null) {
                    pendingPrevAccountId = null
                    val saved = AccountVault.syncActive(context, proxyUrl)
                    // 登录成功后把 PTY 进程收掉：否则它会一直挂着，
                    // 下一次「添加新账号」清理旧进程时可能被 drag 住。
                    runCatching { oauthProcess?.destroy() }
                    oauthProcess = null
                    ptyRunning = false
                    main.post {
                        oauthUrl = ""
                        refreshRuntime()
                        refreshAccounts()
                        initLog = when {
                            saved != null && saved.email.isNotBlank() -> "登录成功：${saved.email}"
                            saved != null -> "登录成功：${saved.displayName}"
                            else -> "授权失败：同步账号仓库失败"
                        }
                    }
                } else {
                    restorePrevAccountOnFailure()
                    main.post {
                        refreshRuntime()
                        // 同样优先给出 Google 的资格拒绝原因
                        val refusal = runCatching { LoginRefusalReader.read() }.getOrNull()
                        if (!refusal.isNullOrBlank()) {
                            oauthResult = "登录失败：$refusal"
                        } else {
                            oauthResult = when {
                                timedOut.get() -> "授权失败：获取登录链接超时（25 秒），请重试"
                                readErr != null -> "授权失败：${readErr.message}"
                                opened.get() -> "授权失败：未检测到有效登录凭据，请重试"
                                else -> "授权失败：CLI 异常退出，未获取到登录链接"
                            }
                        }
                        initLog = oauthResult
                    }
                }
            } catch (t: Throwable) {
                restorePrevAccountOnFailure()
                main.post { initLog = "登录启动失败：${t.message}" }
            } finally {
                ptyRunning = false
                runCatching { PtyJanitor.cleanRegistry(context) }
                if (oauthThread === Thread.currentThread()) oauthThread = null
                main.post { oauthInProgress = false }
            }
        }
        oauthThread = worker
        worker.start()
    }

fun AgySession.refreshAccounts() {
        Thread {
            // 激活凭据被 CLI 删掉时先从 vault 恢复，否则列表加载出来就是「未登录」
            runCatching { AccountVault.restoreActiveTokenFromVault() }
            val list = AccountVault.load(context)
            val activeId = AccountVault.activeAccountId()
            main.post {
                savedAccounts.clear()
                savedAccounts.addAll(list)
                activeAccountId = activeId
                accounts.clear()
                accounts.addAll(list.map { it.email.ifBlank { it.displayName } })
                val cur = list.firstOrNull { it.id == activeId }
                if (cur != null) account = cur.email.ifBlank { cur.displayName }
            }
        }.start()
    }

private fun AgySession.restorePrevAccountOnFailure() {
    val prevId = pendingPrevAccountId
    pendingPrevAccountId = null
    if (prevId != null && AccountVault.readActiveToken() == null) {
        if (AccountVault.switchTo(context, prevId)) {
            main.post {
                refreshRuntime()
                refreshAccounts()
            }
        }
    }
}

/** 取消进行中的 OAuth 登录：销毁 PTY 进程、复位状态并回滚到上一账号凭据。 */
fun AgySession.cancelOAuthLogin() {
    val p = oauthProcess
    val t = oauthThread
    oauthProcess = null
    oauthThread = null
    ptyRunning = false
    main.post {
        oauthInProgress = false
        oauthUrl = ""
        oauthResult = ""
    }
    Thread {
        runCatching { p?.destroy() }
        runCatching { t?.interrupt() }
        runCatching { PtyJanitor.cleanRegistry(context) }
        restorePrevAccountOnFailure()
    }.start()
}

    /** 保留当前账号并准备登录一个新 Google 账号；登录失败/超时/取消时在收尾恢复原账号。 */
fun AgySession.addNewAccount() {
        Thread {
            val synced = AccountVault.syncActive(context, proxyUrl)
            pendingPrevAccountId = synced?.id ?: AccountVault.activeAccountId()
            AccountVault.prepareForNewLogin()
            main.post {
                refreshAccounts()
                startOAuthLogin()
            }
        }.start()
    }

    /**
     * 立即刷新登录态：跑一次真实的 CLI 请求（`usage`），让 CLI 用 refresh_token 去换新的
     * access_token 并写回凭证文件；完成后重新判定凭据状态与额度。
     *
     * App 自己没有 client_secret，刷不了 OAuth，只能借 CLI 这一趟请求把状态带起来。
     * 回调返回一句给用户看的结果（成功/失败原因），失败时把 CLI 的原话附上，便于判断
     * 是网络、代理还是真的需要重新登录。
     */
fun AgySession.refreshLoginNow(onDone: (String) -> Unit = {}) {
        Thread {
            val before = runCatching { AccountVault.readTokenStatus() }.getOrDefault("")
            val out = runCatching {
                val p = execSu(
                    "${proxyEnvPrefix()}HOME=$HOME_DIR PATH=/system/bin timeout 25 $NATIVE usage 2>&1",
                )
                val text = p.inputStream.bufferedReader().readText()
                p.waitFor(30, java.util.concurrent.TimeUnit.SECONDS)
                text
            }.getOrElse { "执行失败：" + (it.message ?: it.javaClass.simpleName) }

            val cleaned = out.lines()
                .filterNot { it.startsWith("ERROR: logging before google.Init") }
                .joinToString("\n").trim()
            val after = runCatching { AccountVault.readTokenStatus() }.getOrDefault("")
            main.post {
                // 状态判定与额度一起刷新，界面上的「待刷新」会立刻变成新的过期时间
                refreshRuntime()
                refreshAccounts()
                if (cleaned.contains("Please sign in", ignoreCase = true) ||
                    cleaned.contains("not signed in", ignoreCase = true) ||
                    cleaned.contains("authentication required", ignoreCase = true)
                ) {
                    onDone("刷新失败：CLI 已不认这份登录，需要重新登录。$after")
                } else if (cleaned.contains("Limit Remaining") || cleaned.contains("Models")) {
                    onDone("已刷新登录态：$after")
                    runCatching { refreshQuota() }
                } else if (cleaned.isBlank()) {
                    onDone("刷新完成，但 CLI 没有输出。$after")
                } else {
                    onDone("刷新返回：${cleaned.take(120)}（原状态 $before）")
                }
            }
        }.start()
    }

    /** 把当前凭据同步保存到账号仓库。 */
fun AgySession.saveAsAccount(name: String) {
        val n = name.trim()
        Thread {
            val saved = AccountVault.syncActive(context, proxyUrl, customDisplayName = n)
            main.post {
                refreshRuntime()
                refreshAccounts()
                initLog = if (saved != null) {
                    "已保存账号：${saved.email.ifBlank { saved.displayName }}"
                } else {
                    "保存账号失败：当前无有效登录凭据"
                }
            }
        }.start()
    }

    /** 切换账号：通过 AccountVault.switchTo 覆盖 ACTIVE_TOKEN 并刷新状态。 */
fun AgySession.switchAccount(idOrName: String) {
        Thread {
            val list = AccountVault.load(context)
            val target = list.firstOrNull { it.id == idOrName }
                ?: list.firstOrNull { it.email == idOrName || it.displayName == idOrName }
            val ok = target != null && AccountVault.switchTo(context, target.id)
            main.post {
                if (ok && target != null) {
                    val label = target.email.ifBlank { target.displayName }
                    account = label
                    client?.stop(); client = null
                    acpSessions.clear()
                    acpState = "未连接"
                    refreshRuntime()
                    refreshAccounts()
                    initLog = "已切换到 $label"
                    android.widget.Toast.makeText(context, "已切换到 $label", android.widget.Toast.LENGTH_SHORT).show()
                } else {
                    initLog = "切换账号失败：未找到对应凭据"
                }
            }
            if (ok) {
                refreshQuota()
                loadVersion()
                // 切号后把新号的额度与重置时间用轻提示带出来，避免切到已用完的号
                main.post {
                    val q = quotaOneLine()
                    if (q.isNotBlank() && target != null) {
                        android.widget.Toast.makeText(
                            context,
                            "${target.email.ifBlank { target.displayName }} 额度：$q",
                            android.widget.Toast.LENGTH_LONG,
                        ).show()
                    }
                }
            }
        }.start()
    }

    /** 删除已保存账号；若删的是当前账号，authReady 变为 false。 */
fun AgySession.removeAccount(id: String) {
        Thread {
            val wasActive = AccountVault.remove(context, id)
            main.post {
                if (wasActive) {
                    client?.stop(); client = null
                    acpSessions.clear()
                    acpState = "未连接"
                }
                refreshRuntime()
                refreshAccounts()
                initLog = if (wasActive) "已删除当前账号，请重新登录或切换其他账号" else "已删除账号"
            }
        }.start()
    }

    /** 首次进某工作区时写一份 AGENTS.md：工程约定 + 手机操作方法。 */
