package com.agyapp.client

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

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

// AcpConnector：ACP 连接、initialize、session、流式读取、Git 快照与 Diff
internal fun AgySession.runPrompt(session: Session, prompt: String, imageFiles: List<Pair<String, String>>) {
        try {
            if (!ensureClient()) {
                // 连接初始化失败：清掉坏连接后重连一次，仍失败则明确报错，避免在死连接上等 30 秒
                runCatching { client?.stop() }
                client = null
                if (!ensureClient()) {
                    fail(session, "连接初始化失败：请检查运行时与登录状态")
                    return
                }
            }
            val sid = ensureSession(session) ?: run {
                val detail = lastSessionFailure.ifBlank { "未能创建会话，原因未知" }
                fail(session, "会话建立失败：$detail")
                return
            }
            val arr = JSONArray()
            if (prompt.isNotEmpty()) arr.put(JSONObject().put("type", "text").put("text", prompt))
            for ((path, mimeType) in imageFiles) {
                val f = File(path)
                if (f.exists()) {
                    val bytes = f.readBytes()
                    arr.put(
                        JSONObject().put("type", "image")
                            .put("mimeType", mimeType)
                            .put("data", Base64.encodeToString(bytes, Base64.NO_WRAP)),
                    )
                }
            }
            val params = JSONObject().put("sessionId", sid).put("prompt", arr)
            client?.request("session/prompt", params) { resp -> finalizeTurn(session.id, resp) }
        } catch (t: Throwable) {
            fail(session, t.message ?: t.javaClass.simpleName)
        }
    }

internal fun AgySession.finalizeTurn(sessionId: String, resp: JSONObject?) {
        val result = resp?.optJSONObject("result")
        val err = resp?.optJSONObject("error")
        val stopped = result?.optString("stopReason")
        val usage = result?.optJSONObject("usage")
        val tokens = usage?.optInt("totalTokens", 0) ?: 0
        val thought = usage?.optInt("thoughtTokens", 0) ?: 0

        main.post {
            val ctx = runs.remove(sessionId)
            val errMsg = err?.optString("message").orEmpty()
            if (errMsg.contains("keyringAuth: failed to load stored token")) {
                Thread { repairTokenIfNeeded() }.start()
            }
            if (err != null && ctx != null && !ctx.retried && shouldAutoRetry(errMsg)) {
                retryRun(sessionId, ctx, errMsg)
                return@post
            }
            runningSessions.remove(sessionId)
            if (runs.isEmpty()) {
            RunService.stop(context)
            (context.applicationContext as? AgyApp)?.setTaskRunning(false)
            releaseVirtualDisplayIfIdle()
        }
            if (tokens > 0) {
                sessionOf(sessionId)?.contextUsed = tokens
                if (sessionId == currentId) contextUsed = tokens
            }
            if (ctx != null) {
                val old = getTurn(sessionId, ctx.index)
                if (old != null) {
                    val status = when {
                        err != null -> RunStatus.FAILED
                        stopped == "cancelled" -> RunStatus.CANCELLED
                        else -> RunStatus.FINISHED
                    }
                    val toolArtifacts = old.tools.mapNotNull { it.imagePath }.distinct()
                    setTurn(sessionId, ctx.index, old.copy(
                        text = clampStreamText(ctx.acc.toString()),
                        thoughtText = clampStreamText(ctx.thoughtAcc.toString().trim()),
                        meta = when {
                            err != null -> "失败 · $errMsg"
                            stopped == "cancelled" -> "agy · 已停止"
                            tokens > 0 -> "agy · ${tokens / 1000}k tok"
                            else -> "agy · 完成"
                        },
                        thought = thought,
                        status = status,
                        artifacts = (old.artifacts + toolArtifacts).distinct(),
                        snapshotRef = ctx.snapshotRef,
                        snapshotHost = ctx.snapshotHost,
                    ))
                    if (ctx.snapshotRef.isNotEmpty() && ctx.snapshotHost.isNotEmpty()) {
                        Thread { computeChangedFiles(sessionId, ctx) }.start()
                    }
                }
            }
            updatePendingPerm(null)
            if (ctx != null && ctx.prompt.isNotBlank()) {
                sessionOf(sessionId)?.let { maybeUpdateAutoTitle(it, ctx.prompt) }
            }
            save()
            pumpWaiting(sessionId)
            if (err == null && stopped != "cancelled") {
                val body = ctx?.acc?.toString().orEmpty()
                if (body.isNotBlank()) {
                    RunService.notifyDone(context, "agy 回复好了", body.take(120), sessionId)
                }
            }
            val isCompactTurn = ctx?.prompt?.trim() == "/compact"
            if (isCompactTurn) {
                justCompacted.add(sessionId)
            } else if (contextLimit > 0 && contextUsed.toFloat() / contextLimit < 0.78f) {
                justCompacted.remove(sessionId)
            } else if (
                sessionId == currentId &&
                err == null &&
                stopped != "cancelled" &&
                !running &&
                contextLimit > 0 &&
                contextUsed.toFloat() / contextLimit >= 0.78f &&
                !justCompacted.contains(sessionId)
            ) {
                justCompacted.add(sessionId)
                val pct = (contextUsed.toLong() * 100 / contextLimit).toInt()
                initLog = "上下文已达 ${pct}%，自动静默压缩中…"
                RunService.updateStatus("agy · 自动压缩")
                main.post {
                    if (!running && currentId == sessionId) compactCurrent()
                }
            }
        }
    }

/** 最近一次建立会话失败的具体原因（供 UI 的错误卡片展示）。 */
internal var lastSessionFailure: String = ""

internal fun AgySession.fail(session: Session, msg: String) {
        if (msg.contains("keyringAuth: failed to load stored token")) {
            Thread { repairTokenIfNeeded() }.start()
        }
        main.post {
            val ctx = runs.remove(session.id)
            if (ctx != null && !ctx.retried && shouldAutoRetry(msg)) {
                retryRun(session.id, ctx, msg)
                return@post
            }
            runningSessions.remove(session.id)
            if (runs.isEmpty()) {
            RunService.stop(context)
            (context.applicationContext as? AgyApp)?.setTaskRunning(false)
            releaseVirtualDisplayIfIdle()
        }
            ctx?.let { c ->
                getTurn(session.id, c.index)?.let { setTurn(session.id, c.index, it.copy(text = msg, status = RunStatus.FAILED, meta = "agy · 失败")) }
            }
            save()
        }
    }

    private val streamFlushPending = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

internal fun AgySession.scheduleStreamFlush(sessionId: String, ctx: RunCtx) {
        if (streamFlushPending.putIfAbsent(sessionId, true) != null) return
        main.postDelayed({
            streamFlushPending.remove(sessionId)
            // 只做 UI 状态刷新；写盘由 AgySession.save() 的 800ms 防抖统一负责。
            // 100ms 一次（原来 50ms）：既保留"流式"观感，又把主线程整段拷贝/解析的次数砍半。
            // 锁里只做长度判断 + 拷贝，clamp 放到锁外，尽量缩短与读线程 append 的争用。
            val (textRaw, thoughtRaw) = synchronized(ctx) {
                val textChanged = ctx.acc.length != ctx.lastFlushLen
                val thoughtChanged = ctx.thoughtAcc.length != ctx.lastFlushThoughtLen
                if (!textChanged && !thoughtChanged) {
                    null to null
                } else {
                    ctx.lastFlushLen = ctx.acc.length
                    ctx.lastFlushThoughtLen = ctx.thoughtAcc.length
                    (if (textChanged) ctx.acc.toString() else null) to
                        (if (thoughtChanged) ctx.thoughtAcc.toString() else null)
                }
            }
            if (textRaw == null && thoughtRaw == null) return@postDelayed
            val textSnap = textRaw?.let { clampStreamText(it) }
            val thoughtSnap = thoughtRaw?.let { clampStreamText(it) }
            getTurn(sessionId, ctx.index)?.let { old ->
                val newText = textSnap ?: old.text
                val newThought = thoughtSnap ?: old.thoughtText
                if (old.text != newText || old.thoughtText != newThought) {
                    setTurn(sessionId, ctx.index, old.copy(text = newText, thoughtText = newThought))
                }
            }
        }, 100L)
    }

internal fun AgySession.shouldAutoRetry(errMsg: String): Boolean {
        if (errMsg.isBlank()) return false
        val low = errMsg.lowercase()
        return !low.contains("security_blocked") && !low.contains("cancel")
    }

internal fun AgySession.retryRun(sessionId: String, prev: RunCtx, errMsg: String) {
        val session = sessionOf(sessionId) ?: return
        val retryCtx = RunCtx(sessionId, prev.index, prev.prompt, prev.imageFiles, retried = true).apply {
            snapshotRef = prev.snapshotRef
            snapshotHost = prev.snapshotHost
            untrackedBefore = prev.untrackedBefore
        }
        runs[sessionId] = retryCtx
        getTurn(sessionId, prev.index)?.let {
            setTurn(sessionId, prev.index, it.copy(text = "", meta = "agy · 失败自动重试中…", status = RunStatus.RUNNING))
        }
        RunService.updateStatus("agy · 自动重试中")
        val retryPrompt = "上一轮执行失败，报错信息如下：\n$errMsg\n\n请根据报错修正后重新完成任务：\n${prev.prompt}"
        Thread { runPrompt(session, retryPrompt, prev.imageFiles) }.start()
    }

internal fun AgySession.captureGitSnapshot(session: Session, ctx: RunCtx) {
        val host = workspaces.getOrElse(session.workspace) { workspaces[0] }.host
        runCatching {
            val check = execSu("git -C ${shq(host)} rev-parse --is-inside-work-tree 2>/dev/null")
            val inside = check.inputStream.bufferedReader().readText().trim().also { check.waitFor() }
            if (inside != "true") return
            val stashP = execSu("git -C ${shq(host)} stash create 2>/dev/null")
            val stashRef = stashP.inputStream.bufferedReader().readText().trim().also { stashP.waitFor() }
            val ref = stashRef.ifEmpty {
                val headP = execSu("git -C ${shq(host)} rev-parse HEAD 2>/dev/null")
                headP.inputStream.bufferedReader().readText().trim().also { headP.waitFor() }
            }
            val untrackedP = execSu("git -C ${shq(host)} ls-files --others --exclude-standard 2>/dev/null")
            val untracked = untrackedP.inputStream.bufferedReader().readText().lines()
                .map { it.trim() }.filter { it.isNotEmpty() }.toSet()
                .also { untrackedP.waitFor() }
            if (ref.isNotEmpty()) {
                ctx.snapshotRef = ref
                ctx.snapshotHost = host
                ctx.untrackedBefore = untracked
            }
        }
    }

internal fun AgySession.computeChangedFiles(sessionId: String, ctx: RunCtx) {
        val host = ctx.snapshotHost
        val ref = ctx.snapshotRef
        val changed = runCatching {
            val diffP = execSu("git -C ${shq(host)} diff --name-only ${shq(ref)} 2>/dev/null")
            val tracked = diffP.inputStream.bufferedReader().readText().lines()
                .map { it.trim() }.filter { it.isNotEmpty() }.also { diffP.waitFor() }
            val untP = execSu("git -C ${shq(host)} ls-files --others --exclude-standard 2>/dev/null")
            val added = untP.inputStream.bufferedReader().readText().lines()
                .map { it.trim() }.filter { it.isNotEmpty() && !ctx.untrackedBefore.contains(it) }
                .also { untP.waitFor() }
            (tracked + added).distinct()
        }.getOrDefault(emptyList())
        if (changed.isEmpty()) return
        main.post {
            getTurn(sessionId, ctx.index)?.let {
                val fullPaths = changed.map { rel -> "${ctx.snapshotHost.trimEnd('/')}/$rel" }
                setTurn(sessionId, ctx.index, it.copy(
                    changedFiles = changed,
                    artifacts = (it.artifacts + fullPaths).distinct(),
                ))
                save()
            }
        }
    }

    /** 一键撤销某一轮对工作区文件的改动。 */
fun AgySession.revertTurn(turnIndex: Int) {
        val sessionId = currentId ?: return
        val t = turns.getOrNull(turnIndex) ?: return
        if (t.reverted || t.snapshotRef.isEmpty() || t.snapshotHost.isEmpty() || t.changedFiles.isEmpty()) return
        Thread {
            val host = t.snapshotHost
            val ref = t.snapshotRef
            val cmds = t.changedFiles.joinToString("; ") { path ->
                "if git -C ${shq(host)} cat-file -e ${shq("$ref:$path")} 2>/dev/null; then " +
                    "git -C ${shq(host)} checkout ${shq(ref)} -- ${shq(path)}; " +
                    "else rm -f ${shq("$host/$path")}; fi"
            }
            val ok = runCatching { execSu(cmds).waitFor() == 0 }.getOrDefault(false)
            main.post {
                if (ok) {
                    getTurn(sessionId, turnIndex)?.let {
                        setTurn(sessionId, turnIndex, it.copy(reverted = true))
                    }
                    initLog = "已撤销 ${t.changedFiles.size} 个文件的改动"
                    save()
                } else {
                    initLog = "撤销失败，请检查工作区状态"
                }
            }
        }.start()
    }

    /** 在后台线程读取该轮改动内容（git diff）回调给 UI。 */
fun AgySession.loadTurnDiff(turnIndex: Int, onResult: (String) -> Unit) {
        val t = turns.getOrNull(turnIndex)
        if (t == null) {
            main.post { onResult("") }
            return
        }
        val host = t.snapshotHost.ifEmpty { work.host }
        val ref = t.snapshotRef
        Thread {
            val diff = runCatching {
                val targetRef = if (ref.isNotEmpty()) shq(ref) else "HEAD"
                val p = execSu("git -C ${shq(host)} diff $targetRef 2>/dev/null")
                val text = p.inputStream.bufferedReader().readText().also { p.waitFor() }
                if (text.isNotBlank()) {
                    text.take(20000)
                } else if (t.changedFiles.isNotEmpty()) {
                    t.changedFiles.joinToString("\n") { "M $it" }
                } else {
                    ""
                }
            }.getOrDefault("")
            main.post { onResult(diff.ifBlank { "无代码改动" }) }
        }.start()
    }

    /** 在后台线程读取最近 80 行本包 logcat / 异常日志回调给 UI。 */
fun AgySession.loadRecentLogs(onResult: (String) -> Unit) {
        Thread {
            val pid = android.os.Process.myPid()
            val logs = runCatching {
                val p = execSu("logcat -d -t 80 --pid=$pid 2>/dev/null")
                val out = p.inputStream.bufferedReader().readText().also { p.waitFor() }
                if (out.isNotBlank()) {
                    out
                } else {
                    val p2 = execSu("logcat -d -t 80 *:W 2>/dev/null")
                    p2.inputStream.bufferedReader().readText().also { p2.waitFor() }
                }
            }.getOrDefault("")
            main.post { onResult(logs.trim().ifEmpty { "暂无日志" }) }
        }.start()
    }


    // ---------- ACP ----------

    /** App 启动后后台静默预热常驻 ACP 进程，消除首条消息冷启动等待。 */
fun AgySession.warmupAcp() {
        Thread {
            runCatching { ensureClient() }
        }.start()
    }

    @Synchronized
internal fun AgySession.ensureClient(): Boolean {
        if (client?.alive() == true) return true
        // 启动 ACP 前修正 token 属主/权限，防止非 root 进程读不到 root 属主的 unified token 导致 Authentication required
        runCatching { AccountVault.fixTokenPerms() }
        val c = AcpClient(
            onServer = { onServerMessage(it) },
            onExit = { msg ->
                if (msg.contains("keyringAuth: failed to load stored token")) {
                    Thread { repairTokenIfNeeded() }.start()
                }
                main.post { acpState = msg }
            },
        )
        val binDir = PhoneCtlInstaller.ensureInstalled(context)
        val bridgeEnv = PhoneBridgeServer.bridgeEnvPath.ifEmpty { File(context.filesDir, "bridge.env").absolutePath }
        val tmpDir = PhoneCtlInstaller.tmpDir(context)
        val cmd = "mkdir -p $HOME_DIR ${shq(tmpDir)}; " +
            "echo \$\$ > ${shq(cliPidFile.absolutePath)}; " +
            proxyEnvPrefix() +
            "HOME=$HOME_DIR " +
            "AGY_BRIDGE_ENV=${shq(bridgeEnv)} " +
            "AGY_TMP_DIR=${shq(tmpDir)} " +
            "AGY_LAUNCH_MODE=${if (splitMode) "SPLIT" else "FULL"} " +
            "PATH=${shq(binDir)}:/system/bin:/system/xbin:/vendor/bin " +
            "exec $NATIVE acp"
        if (!c.start(cmd)) return false
        client = c
        acpModelSynced.clear()
        touchActivity()
        main.post { scheduleIdleCheck() }
        main.post { acpState = "启动中…" }
        val init = rpc("initialize", JSONObject()
            .put("protocolVersion", 1)
            .put("clientCapabilities", JSONObject()
                .put("fs", JSONObject().put("readTextFile", true).put("writeTextFile", false))
                .put("terminal", false))
            .put("_meta", JSONObject().put("antigravity", JSONObject()
                .put("systemPrompt", JSONObject().put("append", SYSTEM_APPEND)))), 30000)
        if (init == null) {
            main.post { acpState = "initialize 超时" }
            runCatching { c.stop() }
            client = null
            return false
        }
        android.util.Log.i("agy", "[ACP.initialize] $init")
        main.post { acpState = "已连接" }
        return true
    }

internal fun AgySession.ensureSession(session: Session): String? {
        acpSessions[session.id]?.let { return it }
        val cwdPath = workspaces.getOrElse(session.workspace) { workspaces[0] }.host
        val extra = JSONArray()
        workspaces.map { it.host }.distinct().filter { it != cwdPath }.forEach { extra.put(it) }
        // mcpServers 必须是 JSON Object（CLI 会校验 "must be a JSON object"），
        // 此前写死空数组 → 插件市场里装的 MCP 插件在会话里根本不可见。
        val base = JSONObject()
            .put("cwd", cwdPath)
            .put("additionalDirectories", extra)
            .put("mcpServers", McpPluginBridge.registeredServers())
        val method = if (session.agyId != null) "session/load" else "session/new"
        session.agyId?.let { base.put("sessionId", it) }
        android.util.Log.i("agy", "[ACP.$method.req] $base")
        var resp = rpc(method, base, 20000)
        if (resp == null && method == "session/load") {
            // 原会话在 CLI 侧已失效：清掉死指针，改用新建，避免永远 load 失败
            session.agyId = null
            acpSessions.remove(session.id)
            runCatching { save() }
            base.remove("sessionId")
            main.post { acpState = "原会话已失效，已重建" }
            resp = rpc("session/new", base, 20000)
        }
        val firstErr = resp?.optJSONObject("error")?.optString("message").orEmpty()
        if (firstErr.contains("Authentication required", ignoreCase = true)) {
            android.util.Log.w("agy", "[ACP.auth] 检测到 Authentication required，修正 token 权限并重建 ACP 重试")
            runCatching { AccountVault.fixTokenPerms() }
            runCatching { client?.stop() }
            client = null
            if (ensureClient()) {
                resp = rpc("session/new", base, 20000)
            }
        }
        if (resp == null) {
            lastSessionFailure = "会话请求超时：$method 在 20 秒内没有返回"
            main.post { acpState = "会话请求超时（$method）" }
            if (models.isEmpty()) ioPool.execute { runCatching { loadModels() } }
            return null
        }
        val res = resp.optJSONObject("result") ?: run {
            val msg = resp.optJSONObject("error")?.optString("message").orEmpty()
            android.util.Log.w("agy", "[ACP.session.err] $resp")
            lastSessionFailure = when {
                msg.contains("Authentication required", ignoreCase = true) ->
                    "ACP 认证失败：服务端返回 $msg（请检查登录凭据权限或重新登录）"
                msg.isNotEmpty() -> "服务端返回错误：$msg"
                else -> "服务端没有返回会话数据（响应缺少 result 字段）"
            }
            main.post { acpState = if (msg.isNotEmpty()) "会话建立失败：$msg" else "会话建立失败" }
            if (models.isEmpty()) ioPool.execute { runCatching { loadModels() } }
            return null
        }
        val sid = res.optString("sessionId").ifEmpty {
            lastSessionFailure = "服务端返回的会话缺少 sessionId"
            return null
        }
        acpSessions[session.id] = sid
        session.agyId = sid
        res.optJSONObject("models")?.optJSONArray("availableModels")?.let { arr ->
            val list = mutableListOf<String>()
            val names = mutableMapOf<String, String>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val mid = obj.optString("modelId")
                val dname = obj.optString("name")
                if (mid.isNotEmpty()) {
                    list.add(mid)
                    if (dname.isNotEmpty()) names[mid] = dname
                }
            }
            main.post {
                if (names.isNotEmpty()) modelDisplayNames.putAll(names)
                if (list.isNotEmpty()) {
                    models.clear()
                    models.addAll(list)
                }
            }
        }
        if (models.isEmpty()) ioPool.execute { runCatching { loadModels() } }
        val wanted = session.model ?: model
        if (wanted.isNotEmpty()) {
            if (acpModelSynced[sid] != wanted) {
                client?.notify("session/set_model", JSONObject().put("sessionId", sid).put("modelId", wanted))
                acpModelSynced[sid] = wanted
            }
            session.model = wanted
        }
        return sid
    }

internal fun AgySession.rpc(method: String, params: JSONObject, timeoutMs: Long): JSONObject? {
        val c = client ?: return null
        val latch = CountDownLatch(1)
        var out: JSONObject? = null
        c.request(method, params) { r -> out = r; latch.countDown() }
        latch.await(timeoutMs, TimeUnit.MILLISECONDS)
        return out
    }

/**
 * 被软开关拦下的工具记一笔，设置页与工具面板会显示「今天被拦了几次」。
 * 真正把提示喂给模型要改运行时的 prompt 组装，这里先只做本地记账，避免影响现有会话流。
 */
internal fun AgySession.noteBlockedTool(name: String) {
    runCatching {
        blockedToolHits[name] = (blockedToolHits[name] ?: 0) + 1
    }
}

internal fun AgySession.onServerMessage(o: JSONObject) {
        val method = o.optString("method")
        val id = o.optInt("id", -1)

        if (method == "session/request_permission") {
            val p = o.optJSONObject("params") ?: return
            val tool = p.optJSONObject("toolCall")
            val opts = mutableListOf<Pair<String, String>>()
            p.optJSONArray("options")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val op = arr.getJSONObject(i)
                    opts.add(op.optString("optionId") to op.optString("name"))
                }
            }
            val req = PermRequest(id, tool?.optString("name").orEmpty(), tool?.optString("title").orEmpty(), opts)

            // 定时任务能力边界：任务级关掉的类别在审批层直接拒绝（任务跑在后台，不能弹窗等人）。
            val permAcpSid = p.optString("sessionId")
            val permSessionId = if (permAcpSid.isNotEmpty()) {
                acpSessions.entries.firstOrNull { it.value == permAcpSid }?.key
            } else null
            val taskCaps = permSessionId?.let { sessionCapabilities[it] }
            if (taskCaps != null) {
                val callDetail = buildString {
                    append(tool?.optString("title").orEmpty())
                    tool?.optJSONObject("args")?.let { a ->
                        a.keys().asSequence().forEach { k -> append(' ').append(a.optString(k)) }
                    }
                }
                val reason = com.agyapp.client.scheduler.ScheduledTaskCapabilityGate
                    .denialReason(taskCaps, req.tool.ifBlank { req.title }, callDetail)
                if (reason != null) {
                    val deny = opts.firstOrNull {
                        it.first.contains("reject", true) || it.first.contains("deny", true) ||
                            it.first.contains("cancel", true)
                    }?.first ?: opts.lastOrNull()?.first
                    noteBlockedTool(req.tool.ifBlank { req.title })
                    if (deny != null) approveAs(req.requestId, deny)
                    return
                }
            }

            // C：工具软开关。被禁用的工具直接拒绝，并记住给模型一句提示；
            // 勾过「自动允许」的工具直接放行，不再打扰用户。
            val policy = ToolPolicyStore.get(context)
            val toolName = req.tool.ifBlank { req.title }
            if (toolName.isNotBlank() && policy.isDisabled(toolName)) {
                val deny = opts.firstOrNull {
                    it.first.contains("reject", true) || it.first.contains("deny", true) ||
                        it.first.contains("cancel", true)
                }?.first ?: opts.lastOrNull()?.first
                noteBlockedTool(toolName)
                if (deny != null) approveAs(req.requestId, deny)
                return
            }
            val allowByPolicy = toolName.isNotBlank() && policy.isAutoAllowed(toolName)
            if (autoApprove || allowByPolicy) {
                val allow = opts.firstOrNull { it.first == "allow" }?.first ?: opts.firstOrNull()?.first
                if (allow != null) approveAs(req.requestId, allow)
            } else {
                main.post { updatePendingPerm(req) }
            }
            return
        }
        if (method != "session/update") return
        touchActivity()
        RunService.renewWakeLockIfNeeded()

        val params = o.optJSONObject("params") ?: return
        val update = params.optJSONObject("update") ?: return
        val acpSid = params.optString("sessionId")
        val sessionId = acpSessions.entries.firstOrNull { it.value == acpSid }?.key ?: return

        if (update.optString("sessionUpdate") == "usage_update") {
            val u = update.optJSONObject("usage") ?: update
            val used = u.optInt("used", u.optInt("totalTokens", u.optInt("contextTokens", 0)))
            val size = u.optInt("size", u.optInt("limit", u.optInt("maxTokens", 0)))
            if (used > 0 || size > 0) {
                main.post {
                    sessionOf(sessionId)?.let { s ->
                        if (used > 0) s.contextUsed = used
                        if (size > 0) s.contextLimit = size
                    }
                    if (sessionId == currentId) {
                        if (used > 0) contextUsed = used
                        if (size > 0) contextLimit = size
                    }
                }
            }
            return
        }

        val ctx = runs[sessionId] ?: return

        when (update.optString("sessionUpdate")) {
            "agent_thought_chunk" -> {
                val text = update.optJSONObject("content")?.optString("text").orEmpty()
                if (text.isNotEmpty()) {
                    synchronized(ctx) { ctx.thoughtAcc.append(text) }
                    scheduleStreamFlush(sessionId, ctx)
                }
            }

            "agent_message_chunk" -> {
                val text = update.optJSONObject("content")?.optString("text").orEmpty()
                if (text.isNotEmpty()) {
                    synchronized(ctx) { ctx.acc.append(text) }
                    scheduleStreamFlush(sessionId, ctx)
                }
            }

            "tool_call", "tool_call_update" -> {
                val tcId = update.optString("toolCallId")
                val name = update.optString("name").ifEmpty { "tool" }
                val title = update.optString("title")
                val status = update.optString("status")
                val detail = title.ifEmpty {
                    update.optJSONObject("args")?.let { a ->
                        a.keys().asSequence().firstOrNull()?.let { k -> a.optString(k) } ?: ""
                    }.orEmpty()
                }.take(120)
                val outText = StringBuilder()
                var imgB64: String? = null
                update.optJSONArray("content")?.let { arr ->
                    for (k in 0 until arr.length()) {
                        val item = arr.optJSONObject(k) ?: continue
                        val inner = item.optJSONObject("content") ?: item
                        inner.optString("text").takeIf { it.isNotEmpty() }?.let { outText.append(it).append('\n') }
                        if (inner.optString("type") == "image" || inner.optString("mimeType").startsWith("image/")) {
                            val b64 = inner.optString("data")
                            if (b64.isNotEmpty()) imgB64 = b64
                        }
                    }
                }
                val done = status == "completed" || status == "failed"
                RunService.updateStatus(if (done) "agy · 生成中" else "agy · $name")
                val outputNow = outText.toString().trimEnd()
                fun applyToolUpdate(imgPath: String?) {
                    main.post {
                        val cur = getTurn(sessionId, ctx.index) ?: return@post
                        val list = cur.tools.toMutableList()
                        val idx = ctx.toolIds[tcId]
                        if (idx == null) {
                            ctx.toolIds[tcId] = list.size
                            list.add(ToolCall(name, detail, "", !done, status == "failed", imagePath = imgPath))
                        } else if (idx < list.size) {
                            list[idx] = list[idx].copy(
                                running = !done,
                                failed = status == "failed",
                                detail = if (detail.isNotEmpty()) detail else list[idx].detail,
                                output = if (outputNow.isNotEmpty()) outputNow else list[idx].output,
                                imagePath = imgPath ?: list[idx].imagePath,
                            )
                        }
                        setTurn(sessionId, ctx.index, cur.copy(tools = list))
                    }
                }
                val b64 = imgB64
                if (b64 != null) {
                    // 图片解码/落盘交给 IO 线程，不再在读线程里同步做大文件写
                    ioPool.execute {
                        val imgPath = runCatching {
                            val f = File(context.cacheDir, "tool-" + System.currentTimeMillis() + ".png")
                            f.writeBytes(Base64.decode(b64, Base64.DEFAULT))
                            f.absolutePath
                        }.getOrNull()
                        applyToolUpdate(imgPath)
                    }
                } else {
                    applyToolUpdate(null)
                }
            }

            "session_info_update" -> {
                val title = update.optString("title")
                if (title.isNotEmpty()) main.post {
                    sessionOf(sessionId)?.let { it.title = title; it.updatedAt = System.currentTimeMillis(); save() }
                }
            }
        }
    }

