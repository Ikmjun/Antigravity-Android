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
        if (Backends.activeId(context) == Backends.OPENAI_ID) {
            runOpenAiCompat(session, prompt, imageFiles)
            return
        }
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
            val sid = ensureSession(session, prompt) ?: run {
                val detail = lastSessionFailure.ifBlank { "未能创建会话，原因未知" }
                fail(session, "会话建立失败：$detail")
                return
            }
            // 到这里说明这一轮真的会发给模型（有用户消息）：把 ACP 会话 id 记下来，
            // 下次切后端回来能 session/load 续上上下文（空会话不记，见 ensureSession 的注释）
            val specId = Backends.activeId(context)
            val activeCtx = runs[session.id]
            activeCtx?.backendId = specId
            runCatching {
                SessionLease.acquire(specId, sid)
                if (session.backendSessions[specId] != sid) {
                    session.backendSessions = session.backendSessions + (specId to sid)
                    save()
                }
            }
            val arr = JSONArray()
            val handoff = runCatching {
                val priorTurns = priorHistoryTurns(
                    snapshotTurnsSafely(session),
                    activeCtx?.turnId.orEmpty(),
                )
                val sessionFile = File(context.filesDir, "sessions/${session.id}.json").absolutePath
                buildCrossBackendHandoff(
                    history = priorTurns,
                    cursorTurnId = session.backendCursor[specId],
                    rebuiltSession = false,
                    sessionJsonPath = sessionFile,
                )
            }.getOrNull()
            if (handoff != null && handoff.text.isNotEmpty()) {
                android.util.Log.i("agy", "[ACP.handoff] $specId mode=${handoff.mode} synced=${handoff.syncedTurns}")
                arr.put(JSONObject().put("type", "text").put("text", handoff.text + "\n\n"))
                activeCtx?.handoffSynced = handoff.syncedTurns
            }
            if (specId == "codex" && prompt.isNotEmpty()) {
                arr.put(JSONObject().put("type", "text").put("text",
                    "多步骤任务或用户要求任务清单时，请先调用 update_plan（可用 agy_plan 的同名工具），每步状态变化时重新提交完整 plan，结束时更新实际完成状态；步骤标题一律使用简短简体中文。简单问答无需清单。\n\n"))
            }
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
            val cli = client
            if (cli == null) {
                fail(session, "连接已断开，请重试")
                return
            }
            activeCtx?.promptSent = true
            // #110 单轮 10 分钟上限；超时/连接关闭时回调 null，由 finalizeTurn 按失败收尾
            val promptReqId = cli.request("session/prompt", params, 10 * 60_000L) { resp -> finalizeTurn(session.id, resp) }
            // 空闲看门狗：120 秒内没有任何新事件（含图片工具完成后后端不再推进）就收尾
            runCatching { schedulePromptIdleWatchdog(session.id, promptReqId) }
        } catch (t: Throwable) {
            fail(session, t.message ?: t.javaClass.simpleName)
        }
    }

/** 空闲超时：本轮在最后一次服务端事件之后多久没有任何新事件，就判定后端停摆并收尾。 */
private const val PROMPT_IDLE_TIMEOUT_MS = 120_000L

private val promptWatchdog: java.util.concurrent.ScheduledExecutorService =
    java.util.concurrent.Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "acp-prompt-watchdog").apply { isDaemon = true }
    }

/**
 * 空闲看门狗判定：距上一次服务端事件已达到阈值即收尾。
 * lastEventAt <= 0 表示本轮从未收到过事件，等同「一直空闲」（兼容原首响应超时语义）。
 */
internal fun shouldIdleFinalize(lastEventAt: Long, now: Long, threshold: Long = PROMPT_IDLE_TIMEOUT_MS): Boolean =
    lastEventAt <= 0L || now - lastEventAt >= threshold

/**
 * 空闲看门狗（原首响应看门狗的升级版）：本轮还在等 session/prompt 响应时按「最后一次服务端事件」计时——
 *  - 120 秒没有任何新事件（哪怕之前收到过工具调用/文本，例如 codex 图片工具完成后不再推进）→
 *    取消在途请求并按 FAILED 收尾（已累计正文保留）；
 *  - 期间还有新事件 → 再排一次检查；
 *  - 挂着用户审批不算空闲，再排一次检查。
 */
internal fun AgySession.schedulePromptIdleWatchdog(sessionId: String, requestId: Int) {
    val ctx = runs[sessionId] ?: return
    promptWatchdog.schedule({
        runCatching {
            // 会话已经收尾或换了新的一轮：旧看门狗直接退出
            if (runs[sessionId] !== ctx) return@schedule
            if (ctx.cancelRequested) return@schedule
            // 还挂着用户审批不算无响应
            if (pendingPerm != null) {
                schedulePromptIdleWatchdog(sessionId, requestId)
                return@schedule
            }
            if (!shouldIdleFinalize(ctx.lastEventAt, android.os.SystemClock.elapsedRealtime())) {
                schedulePromptIdleWatchdog(sessionId, requestId)
                return@schedule
            }
            // 先取消 pending 再收尾：迟到响应不会再触发一次 finalizeTurn
            if (client?.cancelPending(requestId) != true) return@schedule
            val msg = if (ctx.hadEvent) {
                "后端无响应：120 秒内没有新的输出，已结束本轮（可能任务未完成，可继续发送）"
            } else {
                "请求超时：120 秒内没有收到后端任何响应，请检查网络、代理或后端登录状态"
            }
            finalizeTurn(sessionId, JSONObject().put("error", JSONObject().put("message", msg)))
        }
    }, PROMPT_IDLE_TIMEOUT_MS, java.util.concurrent.TimeUnit.MILLISECONDS)
}

internal fun AgySession.finalizeTurn(sessionId: String, resp: JSONObject?) {
        // #110 resp == null 表示超时或连接已断开：合成一条 error 走失败/重试路径，不能误标 FINISHED
        val respObj = resp ?: JSONObject().put(
            "error",
            JSONObject().put("message", "请求超时或连接已断开"),
        )
        val result = respObj.optJSONObject("result")
        val err = respObj.optJSONObject("error")
        val stopped = result?.optString("stopReason")
        val usage = result?.optJSONObject("usage")
        val tokens = usage?.optInt("totalTokens", 0) ?: 0
        val thought = usage?.optInt("thoughtTokens", 0) ?: 0

        main.post {
            // #12 先把还没落盘的工具事件刷进 Turn，否则终态 copy 会把最后一次工具状态覆盖掉
            flushToolUpdates(sessionId)
            val ctx = runs.remove(sessionId)
            if (runs.isEmpty()) LocalMcpServer.onCardsAccepted = null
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
                    val effectiveBackend = ctx.backendId.ifBlank { Backends.activeId(context) }
                    val syncSuffix = if (ctx.handoffSynced > 0) " · 已同步${ctx.handoffSynced}轮" else ""
                    setTurn(sessionId, ctx.index, old.copy(
                        text = clampStreamText(ctx.acc.toString()),
                        blocks = clampTurnBlocks(synchronized(ctx) { ctx.blocks.toList() }),
                        thoughtText = clampStreamText(ctx.thoughtAcc.toString().trim()),
                        meta = (when {
                            err != null -> "失败 · $errMsg"
                            stopped == "cancelled" -> "agy · 已停止"
                            tokens > 0 -> "agy · ${tokens / 1000}k tok"
                            else -> "agy · 完成"
                        }) + syncSuffix,
                        thought = thought,
                        status = status,
                        artifacts = (old.artifacts + toolArtifacts).distinct(),
                        snapshotRef = ctx.snapshotRef,
                        snapshotHost = ctx.snapshotHost,
                        backendId = effectiveBackend,
                    ))
                    if (ctx.promptSent && old.id.isNotBlank()) {
                        sessionOf(sessionId)?.let { s ->
                            s.backendCursor = s.backendCursor + (effectiveBackend to old.id)
                        }
                    }
                    if (ctx.snapshotRef.isNotEmpty() && ctx.snapshotHost.isNotEmpty()) {
                        Thread { computeChangedFiles(sessionId, ctx) }.start()
                    }
                }
            }
            if (err == null && stopped != "cancelled") {
                runCatching {
                    val now = System.currentTimeMillis()
                    UsageStats.record(
                        context,
                        UsageRecord(
                            ts = now,
                            backendId = Backends.activeId(context),
                            backendLabel = Backends.active(context).label,
                            model = sessionOf(sessionId)?.model?.ifBlank { model }.orEmpty(),
                            elapsedMs = (now - (ctx?.startedAt ?: now)).coerceAtLeast(0L),
                            promptChars = ctx?.prompt?.length ?: 0,
                            replyChars = ctx?.acc?.length ?: 0,
                        ),
                    )
                }
            }
            updatePendingPerm(null)
            if (ctx != null && ctx.prompt.isNotBlank()) {
                sessionOf(sessionId)?.let { maybeUpdateAutoTitle(it, ctx.prompt, ctx.acc.toString()) }
                applyAnswerTitle(sessionId, ctx.prompt, ctx.acc.toString())
            }
            save()
            pumpWaiting(sessionId)
            if (err == null && stopped != "cancelled") {
                val body = ctx?.acc?.toString().orEmpty()
                if (body.isNotBlank()) {
                    RunService.notifyDone(context, "agy 回复好了", body.take(120), sessionId)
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
            flushToolUpdates(session.id)
            val ctx = runs.remove(session.id)
            if (runs.isEmpty()) LocalMcpServer.onCardsAccepted = null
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
                // #112 保留已流出的部分内容，没有内容才展示错误信息
                val partial = synchronized(c) { c.acc.toString() }
                val text = if (partial.isNotEmpty()) partial else msg
                val effectiveBackend = c.backendId.ifBlank { Backends.activeId(context) }
                getTurn(session.id, c.index)?.let {
                    setTurn(session.id, c.index, it.copy(text = text, status = RunStatus.FAILED, meta = "agy · 失败", backendId = effectiveBackend))
                    if (c.promptSent && it.id.isNotBlank()) {
                        sessionOf(session.id)?.let { s ->
                            s.backendCursor = s.backendCursor + (effectiveBackend to it.id)
                        }
                    }
                }
            }
            save()
            // #112 失败结束后继续跑同会话排队的下一条
            pumpWaiting(session.id)
        }
    }

    private val streamFlushPending = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

/** 流式刷新的目标间隔：首块立即上屏，之后按这个节奏合并（原 100ms 固定延迟）。 */
private const val STREAM_FLUSH_INTERVAL_MS = 80L

internal fun AgySession.scheduleStreamFlush(sessionId: String, ctx: RunCtx) {
        if (streamFlushPending.putIfAbsent(sessionId, true) != null) return
        // #10 首个 chunk 立即上屏，不再白等一个节流周期；后续按「距上次刷新已过多久」补足间隔。
        val now = System.currentTimeMillis()
        val delayMs = if (!ctx.firstFlushDone) 0L
            else (STREAM_FLUSH_INTERVAL_MS - (now - ctx.lastFlushAt)).coerceAtLeast(0L)
        val flush = Runnable {
            streamFlushPending.remove(sessionId)
            ctx.firstFlushDone = true
            ctx.lastFlushAt = System.currentTimeMillis()
            // 只做 UI 状态刷新；写盘由 AgySession.save() 的 800ms 防抖统一负责。
            // 锁里只做长度判断 + 拷贝，clamp 放到锁外，尽量缩短与读线程 append 的争用。
            val (textRaw, thoughtRaw, blocksRaw) = synchronized(ctx) {
                val textChanged = ctx.acc.length != ctx.lastFlushLen
                val thoughtChanged = ctx.thoughtAcc.length != ctx.lastFlushThoughtLen
                if (!textChanged && !thoughtChanged) {
                    Triple<String?, String?, List<TurnBlock>?>(null, null, null)
                } else {
                    ctx.lastFlushLen = ctx.acc.length
                    ctx.lastFlushThoughtLen = ctx.thoughtAcc.length
                    Triple(
                        if (textChanged) ctx.acc.toString() else null,
                        if (thoughtChanged) ctx.thoughtAcc.toString() else null,
                        ctx.blocks.toList(),
                    )
                }
            }
            if (textRaw == null && thoughtRaw == null) return@Runnable
            // #11 clampStreamText 未超上限本来就原样返回，这里只在超限时才走裁剪。
            val textSnap = textRaw?.let { if (it.length > MAX_STREAM_CHARS) clampStreamText(it) else it }
            val thoughtSnap = thoughtRaw?.let { if (it.length > MAX_STREAM_CHARS) clampStreamText(it) else it }
            val blocksSnap = blocksRaw?.let { clampTurnBlocks(it) }
            getTurn(sessionId, ctx.index)?.let { old ->
                val newText = textSnap ?: old.text
                val newThought = thoughtSnap ?: old.thoughtText
                val newBlocks = blocksSnap ?: old.blocks
                // #11 先比长度（O(1)），长度相同才逐字符比；没变就不 setTurn
                val textSame = old.text.length == newText.length && (textSnap == null || old.text == newText)
                val thoughtSame = old.thoughtText.length == newThought.length && (thoughtSnap == null || old.thoughtText == newThought)
                val blocksSame = blocksSnap == null || old.blocks == newBlocks
                if (!textSame || !thoughtSame || !blocksSame) {
                    setTurn(sessionId, ctx.index, old.copy(text = newText, thoughtText = newThought, blocks = newBlocks))
                    // #113 流式刷新后顺带调度防抖落盘（800ms 防抖，不会频繁写）
                    save()
                }
            }
        }
        if (delayMs <= 0L) main.post(flush) else main.postDelayed(flush, delayMs)
    }

/** 只有明确的连接/鉴权类瞬时故障才自动重试；其它错误（参数错、被拒、模型业务错）直接展示，不再白等一轮。 */
private val RETRYABLE_HINTS = listOf(
    "timeout", "timed out", "econnreset", "connection reset", "temporarily",
    "rate limit", "429", "503", "overloaded",
)

internal fun AgySession.shouldAutoRetry(errMsg: String, attempt: Int = 0): Boolean {
        if (errMsg.isBlank()) return false
        if (attempt >= 1) return false
        val low = errMsg.lowercase()
        if (low.contains("security_blocked") || low.contains("cancel")) return false
        return RETRYABLE_HINTS.any { low.contains(it) }
    }

internal fun AgySession.retryRun(sessionId: String, prev: RunCtx, errMsg: String) {
        val session = sessionOf(sessionId) ?: return
        val retryCtx = RunCtx(sessionId, prev.index, prev.prompt, prev.imageFiles, retried = true).apply {
            lastEventAt = android.os.SystemClock.elapsedRealtime()
            snapshotRef = prev.snapshotRef
            snapshotHost = prev.snapshotHost
            untrackedBefore = prev.untrackedBefore
            turnId = prev.turnId
            // #114 继承已累计的正文/思考内容，重试后不会把前一半输出丢掉
            synchronized(prev) {
                if (prev.acc.isNotEmpty()) acc.append(prev.acc)
                if (prev.thoughtAcc.isNotEmpty()) thoughtAcc.append(prev.thoughtAcc)
                if (prev.blocks.isNotEmpty()) blocks.addAll(prev.blocks)
            }
        }
        runs[sessionId] = retryCtx
        // #114 卡片回调指向新的 run ctx
        if (LocalMcpServer.onCardsAccepted != null) {
            LocalMcpServer.onCardsAccepted = { raw ->
                if (runs[sessionId] === retryCtx) {
                    val text = "\n\n```ui\n" + raw.trim() + "\n```\n"
                    synchronized(retryCtx) {
                        retryCtx.acc.append(text)
                        appendTextBlock(retryCtx.blocks, text)
                    }
                    scheduleStreamFlush(sessionId, retryCtx)
                }
            }
        }
        // #8 已经有产出（会话已拿到原 prompt，模型执行到一半断了）时只发简短的「继续」提示；
        //    只有连一个字都没回来（多半连 session/prompt 都没送达）才重发原 prompt。
        val hadProgress = synchronized(prev) {
            prev.acc.isNotEmpty() || prev.thoughtAcc.isNotEmpty() || prev.toolIds.isNotEmpty()
        }
        getTurn(sessionId, prev.index)?.let {
            setTurn(sessionId, prev.index, it.copy(
                text = if (hadProgress) it.text else "",
                meta = "agy · 连接中断，自动重试中…",
                status = RunStatus.RUNNING,
            ))
        }
        RunService.updateStatus("agy · 自动重试中")
        val retryPrompt = if (hadProgress) {
            "上一轮执行因连接/服务错误中断：${errMsg.take(300)}\n请从中断处继续完成原任务，不要重复已经完成的部分。"
        } else {
            "上一轮请求未能送达或执行失败，报错：${errMsg.take(300)}\n请重新完成以下任务：\n${prev.prompt}"
        }
        // #20 连接类错误先异步重建 ACP（若还活着会直接复用），不阻塞重试线程
        Thread {
            runCatching { ensureClient() }
            runPrompt(session, retryPrompt, prev.imageFiles)
        }.start()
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
        val turnId = ctx.turnId
        main.post {
            // #123 用 Turn.id 定位，不再依赖可能因删除消息而变化的下标
            val idx = when {
                turnId.isNotEmpty() && sessionId == currentId -> turns.indexOfFirst { it.id == turnId }
                turnId.isNotEmpty() -> sessionOf(sessionId)?.turns?.indexOfFirst { it.id == turnId } ?: -1
                else -> ctx.index
            }
            if (idx < 0) return@post
            getTurn(sessionId, idx)?.let {
                val fullPaths = changed.map { rel -> "${ctx.snapshotHost.trimEnd('/')}/$rel" }
                setTurn(sessionId, idx, it.copy(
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
            // #124 用 && 串联，任一文件失败即停止且退出码能反映失败
            val cmds = t.changedFiles.joinToString(" && ") { path ->
                "(if git -C ${shq(host)} cat-file -e ${shq("$ref:$path")} 2>/dev/null; then " +
                    "git -C ${shq(host)} checkout ${shq(ref)} -- ${shq(path)}; " +
                    "else rm -f ${shq("$host/$path")}; fi)"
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

    /** App 启动后后台静默预热常驻 ACP 进程，消除首条消息冷启动等待。
     *  agy：只 initialize；其它后端（codex/claude…）顺带把当前会话 session/new 一次，
     *  这样模型表（availableModels/currentModelId）不用等到第一条消息才有。
     *
     *  [refreshQuota] = true 时（切后端 / 换凭据后）等 ACP 连上、会话建好再刷新一次额度：
     *  codex 的额度现在走已连着的 codex-acp 的 `quota/status`，不用另起一个 codex app-server；
     *  以前在 switchBackend 里并排放 ioPool 刷新，会和 ACP 冷启动抢进程、抢网络，两边一起超时。 */
fun AgySession.warmupAcp(refreshQuota: Boolean = false) {
        if (Backends.activeId(context) == Backends.OPENAI_ID) return
        Thread {
            runCatching {
                if (ensureClient()) {
                    if (Backends.activeId(context) != Backends.DEFAULT_ID) {
                        // 等会话表加载完再建会话，避免冷启动时 sessions 还是空的
                        var waited = 0
                        while (!sessionsLoaded && waited < 40) {
                            Thread.sleep(150)
                            waited++
                        }
                        current()?.let { ensureSession(it) }
                    }
                    if (refreshQuota) runCatching { refreshQuota() }
                }
            }
        }.start()
    }

    @Synchronized
internal fun AgySession.ensureClient(): Boolean {
        if (client?.alive() == true) return true
        // 启动 ACP 前修正 token 属主/权限，并补齐 unified 凭证配套的会话标记（缺标记 CLI 会当作未登录）
        runCatching { AccountVault.fixTokenPerms() }
        runCatching { AccountVault.ensureUnifiedSession() }
        val c = AcpClient(
            onServer = { onServerMessage(it) },
            onExit = { msg ->
                if (msg.contains("keyringAuth: failed to load stored token")) {
                    Thread { repairTokenIfNeeded() }.start()
                }
                main.post {
                    // #111 进程退出后清掉会话映射，并把进行中的 run 统一以失败收尾
                    acpSessions.clear()
                    acpModelSynced.clear()
                    acpModelConfig.clear()
                    val ids = runs.keys.toList()
                    for (sid in ids) {
                        sessionOf(sid)?.let { fail(it, "ACP 进程已退出：$msg") }
                    }
                    acpState = msg
                }
            },
        )
        // 通用后端：活动后端决定启动命令/参数/HOME（agy 是其一；其它 ACP CLI 走同一套协议）
        // viaLinux 的后端（codex-acp / claude-code-acp / gemini …）套在 Eta 的 Debian(Linux) chroot 里跑，
        // 由 Backends.launchCommand 生成 runner 调用（脚本负责 nsenter 挂载 + chroot + HOME/PATH）。
        val spec = Backends.active(context)
        val isAgy = spec.id == Backends.DEFAULT_ID
        val tmpDir = PhoneCtlInstaller.tmpDir(context)
        val cmd = if (spec.viaLinux) {
            // 先把 phone-ctl（控屏/虚拟屏脚本）释放到 app 私有 bin，runner 会把它挂进 chroot 供各 Linux 后端调用
            runCatching { PhoneCtlInstaller.ensureInstalled(context) }
            "echo \$\$ > ${shq(cliPidFile.absolutePath)}; " +
                "mkdir -p ${shq("${RuntimeEnv.agyRoot()}/backends")} 2>/dev/null; " +
                Backends.launchCommand(context, spec)
        } else {
            val backendHome = Backends.homeDir(spec)
            val binDir = if (isAgy) PhoneCtlInstaller.ensureInstalled(context) else ""
            val bridgeEnv = PhoneBridgeServer.bridgeEnvPath.ifEmpty { File(context.filesDir, "bridge.env").absolutePath }
            val pathValue = Backends.pathFor(backendHome, binDir)
            val argLine = spec.args.joinToString(" ") { shq(it) }
            buildString {
                append("mkdir -p ${shq(backendHome)} ${shq(tmpDir)}; ")
                append("echo \$\$ > ${shq(cliPidFile.absolutePath)}; ")
                append(proxyEnvPrefix())
                append("HOME=${shq(backendHome)} ")
                if (isAgy) {
                    append("AGY_BRIDGE_ENV=${shq(bridgeEnv)} ")
                    append("AGY_TMP_DIR=${shq(tmpDir)} ")
                    append("AGY_LAUNCH_MODE=${if (splitMode) "SPLIT" else "FULL"} ")
                } else {
                    append("XDG_CONFIG_HOME=${shq("$backendHome/.config")} ")
                }
                append("PATH=${shq(pathValue)} ")
                append("exec ${shq(spec.command)}")
                if (argLine.isNotEmpty()) append(" ").append(argLine)
            }
        }
        if (!c.start(cmd)) return false
        client = c
        acpModelSynced.clear()
        touchActivity()
        main.post { scheduleIdleCheck() }
        main.post { acpState = "启动中…" }
        val initParams = JSONObject()
            .put("protocolVersion", 1)
            .put("clientCapabilities", JSONObject()
                .put("fs", JSONObject().put("readTextFile", true).put("writeTextFile", false))
                .put("terminal", false))
        // _meta.antigravity 是 agy 专属约定（追加安全红线系统提示）；其它 ACP 后端不带
        if (spec.cap(Backends.CAP_SYSTEM_PROMPT)) {
            initParams.put("_meta", JSONObject().put("antigravity", JSONObject()
                .put("systemPrompt", JSONObject().put("append", SYSTEM_APPEND))))
        }
        // codex-acp 冷启动时 initialize 要等它把 codex app-server 拉起来；网络慢/插件同步时 30s 不够
        val init = rpc("initialize", initParams, if (isAgy) 30000 else 45000)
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

/** 在后台安全读取会话的 Turn 快照（主线程直接拷，后台线程切主线程拷并最多等 1.5s）。 */
internal fun AgySession.snapshotTurnsSafely(session: Session): List<Turn> {
    if (Looper.myLooper() == Looper.getMainLooper()) {
        return if (session.id == currentId) turns.toList() else session.turns.toList()
    }
    val latch = CountDownLatch(1)
    val ref = java.util.concurrent.atomic.AtomicReference<List<Turn>>(session.turns.toList())
    main.post {
        ref.set(if (session.id == currentId) turns.toList() else session.turns.toList())
        latch.countDown()
    }
    latch.await(1500, TimeUnit.MILLISECONDS)
    return ref.get()
}

@Synchronized
internal fun AgySession.ensureSession(session: Session, promptHint: String = ""): String? {
        acpSessions[session.id]?.let { return it }
        val spec = Backends.active(context)
        // 这个会话原本属于哪个后端：后面选模型时要用「进来之前的」归属判断，
        // 不能直接用 session.backend——它在下面解析出 sid 后立刻会被改写成 spec.id
        val sessionPrevBackend = session.backend
        // 会话第一次开在哪，就永远用哪：Claude / Gemini / Qwen / Pi 按 cwd 分目录存会话，
        // 换了工作区它们的 session/load 会找不到 → 钉住 cwdHost（对 Codex / OpenCode 也无害）。
        var hostCwd = session.cwdHost.takeIf { it.isNotEmpty() }
            ?: workspaces.getOrElse(session.workspace) { workspaces[0] }.host
        if (session.cwdHost.isEmpty()) {
            session.cwdHost = hostCwd
            runCatching { save() }
        }
        // Linux 环境（chroot）里没有 /storage/emulated/0、/data 等 Android 路径：cwd 与附加目录要翻译成
        // chroot 可见的 /sdcard/... 或 /workspace，否则 opencode 这类会 realPath(cwd) 的 CLI 直接报错。
        val cwdPath = if (spec.viaLinux) Backends.linuxPathFor(hostCwd) else hostCwd
        val extra = JSONArray()
        workspaces.map { it.host }.distinct().map { h -> if (spec.viaLinux) Backends.linuxPathFor(h) else h }
            .filter { it != cwdPath }.distinct().forEach { extra.put(it) }
        // 每个后端各自记着自己的 ACP 会话 id（session.backendSessions）：
        // 之前在 codex ↔ agy 来回切时，切到 Codex 会用 Codex 的 id 覆盖 agyId，切回 agy 只能新建会话 → 上下文全丢。
        // 老数据没有 map：只有会话本来就属于当前后端时才沿用 agyId。
        val storedSid: String? = session.backendSessions[spec.id]?.takeIf { it.isNotEmpty() }
            ?: (if (sessionPrevBackend == spec.id) session.agyId?.takeIf { it.isNotEmpty() } else null)
        // #7 按需挂载 MCP：session/new 时每个远程 MCP 都要握手（网络慢时白白几秒），
        //    所以只把当前 prompt 可能用到的服务器传进去；无 prompt（预热/恢复）或提到「插件/MCP」时全量。
        //    MCP 是 agy 的插件体系，只有声明了 mcp 能力的后端才带。
        // 本机卡片工具 render_cards：有 mcp 能力的后端（目前只有 agy）追加一个回环 MCP 服务；
        // 复制一份数组再改，别动 McpPluginBridge 的缓存。
        val mcpArray = JSONArray()
        // 只给白名单后端注入 mcpServers：codex-acp 2.16.1 的 http MCP schema 要求 headers 数组，
        // 我们传的 agyapp-cards（name/url/type）会被判 -32602 Invalid params，整个 session/new 失败
        //（连带模型表拿不到、只剩旧列表）。之前被判过不支持 mcpServers 的后端也不再注入。
        val injectMcp = backendSupportsMcpServers(spec.id) && spec.id !in mcpUnsupportedBackends
        // Codex gets only the scoped plan endpoint, never the general phone/file tools.
        if (spec.id == "codex" && spec.id !in mcpUnsupportedBackends) {
            val port = LocalMcpServer.ensureStarted()
            if (port > 0) mcpArray.put(LocalMcpServer.planServerConfig(port))
        }
        if (injectMcp) {
            if (spec.cap(Backends.CAP_MCP)) {
                val baseArr = McpPluginBridge.serversForPrompt(promptHint)
                for (i in 0 until baseArr.length()) baseArr.opt(i)?.let { mcpArray.put(it) }
            }
            // 本机 MCP（卡片 + agyapp 工具），含内置工具之外的能力补充
            if (spec.command.isNotBlank()) {
                val mcpPort = LocalMcpServer.ensureStarted()
                if (mcpPort > 0) mcpArray.put(LocalMcpServer.selfServerConfig(mcpPort))
            }
        }
        val base = JSONObject()
            .put("cwd", cwdPath)
            .put("additionalDirectories", extra)
            .put("mcpServers", mcpArray)
        val prefs = context.getSharedPreferences("agy", 0)
        val loadFallbackKey = "acp_load_fallback_${spec.id}"
        val loadFallbackStreakKey = "acp_load_fallback_streak_${spec.id}"
        // 这个 ACP 会话是否被另一个 App 实例（主版 / 自改版）占着：占着就别去 load，直接新建
        var sidCandidate = storedSid
        if (sidCandidate != null && SessionLease.heldByOther(spec.id, sidCandidate)) {
            android.util.Log.w("agy", "[ACP.lease] ${spec.id}/${sidCandidate} 被其它实例占用，改新建会话")
            main.post { acpState = "会话被其它实例占用，已新建" }
            sidCandidate = null
        }
        // 该后端连续因 session/load 失败回退过：会话恢复直接新建，不再先等一次注定失败的 load
        if (sidCandidate != null && prefs.getBoolean(loadFallbackKey, false)) {
            android.util.Log.w("agy", "[ACP.load.skip] ${spec.id}: 曾连续 load 失败，直接新建会话")
            main.post { acpState = "原会话无法载入，已新建会话" }
            sidCandidate = null
        }
        // 只有「真的聊过」且游标仍有效才沿用；游标指向的 Turn 已被删/回滚则重建会话以防残留脏上下文
        if (sidCandidate != null) {
            val cursorId = session.backendCursor[spec.id]
            if (!cursorId.isNullOrBlank()) {
                val priorTurns = priorHistoryTurns(snapshotTurnsSafely(session), runs[session.id]?.turnId.orEmpty())
                if (isCursorMissing(priorTurns, cursorId)) {
                    android.util.Log.w("agy", "[ACP.cursor.stale] ${spec.id}: 游标 $cursorId 已不在历史中，改为 session/new 全量重放")
                    session.backendCursor = session.backendCursor - spec.id
                    sidCandidate = null
                }
            }
        }
        val method = if (sidCandidate != null) "session/load" else "session/new"
        sidCandidate?.let { base.put("sessionId", it) }
        android.util.Log.i("agy", "[ACP.$method.req] $base")
        // 非 agy 后端冷启动慢（codex app-server 要拉模型表、同步插件、连 MCP，网络差时 20 秒必超时，
        // 表现为切过去后模型表/会话一直起不来）；给 45 秒
        // 冷启动慢（codex app-server 要拉模型表、同步插件、连 MCP；agy 冷启动 + 慢网实测 load 可到 90 秒），
        // 统一给 60 秒
        val sessionTimeout = 60_000L
        var resp = rpc(method, base, sessionTimeout)
        // 带 mcpServers 的请求被后端判 Invalid params（典型：codex-acp 的 MCP schema 拒绝我们的 http 条目）：
        // 去掉 mcpServers 重试一次并记住该后端不支持，避免每次建会话都先失败一轮。
        if (mcpArray.length() > 0 && resp?.optJSONObject("result") == null) {
            val errObj = resp?.optJSONObject("error")
            if (errObj != null) {
                val errCode = errObj.optInt("code", 0)
                val errMsg = errObj.optString("message")
                val errData = errObj.optJSONObject("data")?.toString().orEmpty()
                if (isMcpUnsupportedError(errCode, errMsg, errData)) {
                    android.util.Log.w("agy", "[ACP.mcp] ${spec.id} 拒绝 mcpServers（$errCode $errMsg），去 mcpServers 重试")
                    mcpUnsupportedBackends.add(spec.id)
                    base.put("mcpServers", JSONArray())
                    resp = rpc(method, base, sessionTimeout)
                }
            }
        }
        // session/load 超时（rpc 无响应返回 null）：服务端可能只是冷启动慢，不能当会话失效清指针，
        // 否则会白丢上下文、下一轮直接 session/new 新建空会话。保留原指针，本轮报错，下轮重试 load。
        if (method == "session/load" && resp == null) {
            android.util.Log.w("agy", "[ACP.load.timeout] ${spec.id}:  ${sessionTimeout}ms 内无响应，保留原会话指针")
            lastSessionFailure = "读取会话超时：session/load 在 ${sessionTimeout / 1000} 秒内没有返回，稍后再试（已保留原会话）"
            main.post { acpState = "读取会话超时（已保留原会话）" }
            if (models.isEmpty() && spec.id == Backends.DEFAULT_ID) ioPool.execute { runCatching { loadModels() } }
            return null
        }
        // load 失败统一在这里兜底，按错误类型分处理（详见 loadFailurePlan）：
        //  - "占用型"（thread_active_writer / in use by another client）：先清掉我们自己的残留 ACP 进程，
        //    再 load 一次；还失败才新建。这类错误清进程后通常能救回来，直接新建会白丢上下文。
        //  - "超时"（timeout / timed out）与认证类：保留原会话指针，本轮失败返回 null，下轮重试 load。
        //  - "查无此会话"（no rollout found / Session not found / 进程退出）：直接新建。
        //  - "服务端内部错误"（Internal error / -32603）：先等 800ms 重试一次 load，仍失败就回退新建会话，
        //    不能永远停在「已保留原会话」（codex-acp 对无法 resume 的 thread 返回 Internal error）。
        if (method == "session/load" && resp?.optJSONObject("result") == null) {
            var loadErr = resp?.optJSONObject("error")?.optString("message").orEmpty()
            val plan = loadFailurePlan(loadErr)
            android.util.Log.w("agy", "[ACP.load.err] ${spec.id}: '$loadErr' -> ${plan.name}")
            if (plan == LoadFailurePlan.RETRY_AFTER_CLEANUP) {
                runCatching { killOwnAcpProcesses() }
                runCatching { client?.stop() }
                client = null
                if (ensureClient()) {
                    val retry = rpc("session/load", base, sessionTimeout)
                    if (retry?.optJSONObject("result") != null) resp = retry
                    else if (retry != null) {
                        resp = retry
                        retry.optJSONObject("error")?.optString("message")?.takeIf { it.isNotEmpty() }?.let { loadErr = it }
                    }
                }
            }
            if (resp?.optJSONObject("result") == null && plan == LoadFailurePlan.RETRY_THEN_REBUILD) {
                android.util.Log.w("agy", "[ACP.load.retry] ${spec.id}: '$loadErr'，800ms 后重试一次 session/load")
                runCatching { Thread.sleep(800) }
                val retry = rpc("session/load", base, sessionTimeout)
                if (retry?.optJSONObject("result") != null) resp = retry
                else if (retry != null) {
                    resp = retry
                    retry.optJSONObject("error")?.optString("message")?.takeIf { it.isNotEmpty() }?.let { loadErr = it }
                }
            }
            if (resp?.optJSONObject("result") != null) {
                // load 成功：清掉连续失败计数
                prefs.edit().putInt(loadFallbackStreakKey, 0).apply()
            } else {
                val latestPlan = loadFailurePlan(loadErr)
                if (latestPlan == LoadFailurePlan.KEEP) {
                    val lower = loadErr.lowercase()
                    val isTimeout = lower.contains("timeout") || lower.contains("timed out") || lower.contains("超时")
                    val isAuth = lower.contains("auth") || lower.contains("401")
                    val brief = loadErr.take(120).ifEmpty { "无错误信息" }
                    lastSessionFailure = when {
                        isTimeout -> "读取会话超时：session/load 未完成" +
                            (if (loadErr.isNotEmpty()) "（$brief）" else "") + "，稍后再试（已保留原会话）"
                        isAuth -> "会话载入失败：session/load 需要重新登录（$brief），已保留原会话，登录后再试"
                        else -> "会话载入失败：session/load 未完成（$brief），稍后再试（已保留原会话）"
                    }
                    main.post { acpState = if (isTimeout) "读取会话超时（已保留原会话）" else "会话载入失败（已保留原会话）" }
                    if (models.isEmpty() && spec.id == Backends.DEFAULT_ID) ioPool.execute { runCatching { loadModels() } }
                    return null
                }
                // 只清掉「当前后端」这一条死指针，别的后端存的会话 id 不动
                session.backendSessions = session.backendSessions - spec.id
                session.backendCursor = session.backendCursor - spec.id
                if (session.agyId == sidCandidate) session.agyId = null
                acpSessions.remove(session.id)
                runCatching { save() }
                base.remove("sessionId")
                sidCandidate = null
                // 连续 load 失败记忆：同后端连续回退 2 次后，以后会话恢复直接 session/new
                val streak = prefs.getInt(loadFallbackStreakKey, 0) + 1
                val ed = prefs.edit().putInt(loadFallbackStreakKey, streak)
                if (streak >= 2) ed.putBoolean(loadFallbackKey, true)
                ed.apply()
                val brief = loadErr.take(120).ifEmpty { "未知错误" }
                val note = if (plan == LoadFailurePlan.RETRY_THEN_REBUILD) "原会话无法载入（$brief），已新建会话继续"
                else "原会话已失效（$brief），已新建会话"
                android.util.Log.w("agy", "[ACP.load.rebuild] ${spec.id}: $note (streak=$streak)")
                main.post { acpState = note }
                resp = rpc("session/new", base, sessionTimeout)
            }
        }
        val firstErr = resp?.optJSONObject("error")?.optString("message").orEmpty()
        // 「修正凭据后重建 ACP 重试」只对 agy 有意义（修 token 权限 + 补 unified 会话标记）；
        // 其它后端报 Authentication required 是没填 API Key，重建 ACP 也没用，直接按未登录提示用户去登录。
        if (spec.id == Backends.DEFAULT_ID && (
                firstErr.contains("Authentication required", ignoreCase = true) ||
                    firstErr.contains("please sign in", ignoreCase = true) ||
                    firstErr.contains("not signed in", ignoreCase = true) ||
                    firstErr.contains("not logged in", ignoreCase = true)
                )
        ) {
            android.util.Log.w("agy", "[ACP.auth] 检测到未登录/认证失败（$firstErr），修正凭据权限与会话标记并重建 ACP 重试")
            runCatching { AccountVault.fixTokenPerms() }
            runCatching { AccountVault.ensureUnifiedSession() }
            runCatching { client?.stop() }
            client = null
            if (ensureClient()) {
                resp = rpc("session/new", base, sessionTimeout)
            }
        }
        if (resp == null) {
            lastSessionFailure = "会话请求超时：$method 在 ${sessionTimeout / 1000} 秒内没有返回"
            main.post { acpState = "会话请求超时（$method）" }
            if (models.isEmpty() && spec.id == Backends.DEFAULT_ID) ioPool.execute { runCatching { loadModels() } }
            return null
        }
        // 请求在途时用户又切了后端：这份响应属于旧后端，直接丢弃——否则会把旧后端的模型表／
        // ACP 会话 id 写进新后端（表现为切回后模型面板里是另一个后端的模型、选错模型）
        if (Backends.activeId(context) != spec.id) {
            android.util.Log.i("agy", "[ACP.session] 后端已切走（${spec.id} → ${Backends.activeId(context)}），丢弃本次会话结果")
            return null
        }
        val res = resp.optJSONObject("result") ?: run {
            val msg = resp.optJSONObject("error")?.optString("message").orEmpty()
            android.util.Log.w("agy", "[ACP.session.err] $resp")
            lastSessionFailure = when {
                msg.contains("Authentication required", ignoreCase = true) ->
                    "ACP 认证失败：服务端返回 $msg（请检查当前后端的登录凭据或重新登录）"
                msg.isNotEmpty() -> "服务端返回错误：$msg"
                else -> "服务端没有返回会话数据（响应缺少 result 字段）"
            }
            main.post { acpState = if (msg.isNotEmpty()) "会话建立失败：$msg" else "会话建立失败" }
            if (models.isEmpty() && spec.id == Backends.DEFAULT_ID) ioPool.execute { runCatching { loadModels() } }
            return null
        }
        // codex-acp 的 session/load 结果里不带 sessionId（只有 models/configOptions/modes），
        // 用我们传给它的那个 id 补上；session/new 才会返回新的 sessionId。
        val sid = res.optString("sessionId").ifEmpty { sidCandidate.orEmpty() }.ifEmpty {
            lastSessionFailure = "服务端返回的会话缺少 sessionId"
            return null
        }
        acpSessions[session.id] = sid
        session.agyId = sid
        session.backend = spec.id
        // 新建会话（含首次切换或 load 失败回退）清空该后端游标，确保下一条 prompt 全量补齐上下文
        if (method == "session/new" || sidCandidate == null) {
            session.backendCursor = session.backendCursor - spec.id
        }
        // 占住这个 ACP 会话（同一后端同一 id 只允许本实例持有，避免主版/自改版互踢）
        runCatching { SessionLease.acquire(spec.id, sid) }
        // 只有「真的聊过」才把这个会话 id 记下来：
        // Codex 的 thread 在没有用户消息前不落盘（没有 rollout 文件），记住这种空壳 id，
        // 等 ACP 进程重启后 session/load 必然失败（no rollout found）。宁可不记，下次新建。
        // 当前会话的用户消息先进全局 turns（还没 flush 回 session.turns），所以两处都要看
        val hasUserTurn = if (session.id == currentId) {
            turns.any { it.role == Role.User } || session.turns.any { it.role == Role.User }
        } else {
            session.turns.any { it.role == Role.User }
        }
        if (hasUserTurn || spec.id == Backends.DEFAULT_ID) {
            session.backendSessions = session.backendSessions + (spec.id to sid)
        }
        // 后端返回的模型表有两种形态：
        //  1) 旧版 ACP：{models:{availableModels:[{modelId,name}], currentModelId}}（agy / codex / gemini / qwen）
        //  2) 新版 ACP：{configOptions:[{id:"model", category:"model", currentValue, options:[{value,name}]}]}（opencode / pi）
        val availList = mutableListOf<String>()
        val availNames = mutableMapOf<String, String>()
        var currentFromServer = ""
        var modelViaConfig = false
        res.optJSONObject("models")?.let { m ->
            currentFromServer = m.optString("currentModelId")
            m.optJSONArray("availableModels")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val mid = obj.optString("modelId")
                    val dname = obj.optString("name")
                    if (mid.isNotEmpty()) {
                        availList.add(mid)
                        if (dname.isNotEmpty()) availNames[mid] = dname
                    }
                }
            }
        }
        if (availList.isEmpty()) {
            res.optJSONArray("configOptions")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val opt = arr.optJSONObject(i) ?: continue
                    val isModel = opt.optString("id") == "model" || opt.optString("category") == "model"
                    if (!isModel) continue
                    val cur = opt.optString("currentValue")
                    if (cur.isNotEmpty()) currentFromServer = cur
                    val opts = opt.optJSONArray("options") ?: continue
                    for (j in 0 until opts.length()) {
                        val o = opts.optJSONObject(j) ?: continue
                        val mid = o.optString("value")
                        val dname = o.optString("name")
                        if (mid.isNotEmpty()) {
                            availList.add(mid)
                            if (dname.isNotEmpty()) availNames[mid] = dname
                        }
                    }
                    if (availList.isNotEmpty()) modelViaConfig = true
                }
            }
            if (modelViaConfig) {
                acpModelConfig.add(sid)
            } else {
                acpModelConfig.remove(sid)
            }
        }
        if (availList.isNotEmpty()) {
            main.post {
                // 再核一次：主线程回调排队期间后端可能又切换了
                if (backendId != spec.id) return@post
                modelDisplayNames.putAll(availNames)
                models.clear()
                models.addAll(availList)
            }
        }
        // antigravity models 兜底只对 agy 有效；其它后端的模型只来自上面的 session 模型表
        if (models.isEmpty() && spec.id == Backends.DEFAULT_ID) ioPool.execute { runCatching { loadModels() } }
        // 模型也按后端分开记（session.backendModels）：codex ↔ agy 来回切时不能拿对方的模型名。
        // 优先级：该后端在这个会话里记的模型 → 老数据（会话就属于本后端时用 session.model）→ 该后端全局模型。
        val remembered = session.backendModels[spec.id]?.takeIf { it.isNotEmpty() }
            ?: (if (sessionPrevBackend == spec.id) session.model?.takeIf { it.isNotEmpty() } else null)
        if (spec.id == Backends.DEFAULT_ID) {
            val wanted = remembered ?: model
            if (wanted.isNotEmpty()) {
                if (acpModelSynced[sid] != wanted) {
                    applyModelToSession(sid, wanted)
                    acpModelSynced[sid] = wanted
                }
                if (availList.isEmpty() || wanted in availList) {
                    session.model = wanted
                    session.backendModels = session.backendModels + (spec.id to wanted)
                }
            }
        } else {
            // 其它后端：只能用它自己给出的模型 id（如 gpt-6.3-astra[low]）。
            // 不在模型表里就回落到后端默认的 currentModelId。
            var wanted = remembered ?: model
            if (availList.isNotEmpty() && wanted !in availList) {
                val fallback = currentFromServer.takeIf { it.isNotEmpty() && it in availList } ?: availList.first()
                android.util.Log.i("agy", "[ACP.model] '$wanted' 不在 ${spec.id} 的模型表，改用 $fallback")
                wanted = fallback
            }
            if (wanted.isNotEmpty()) {
                if (wanted != currentFromServer && acpModelSynced[sid] != wanted) {
                    applyModelToSession(sid, wanted)
                    acpModelSynced[sid] = wanted
                } else if (wanted == currentFromServer) {
                    acpModelSynced[sid] = wanted
                }
                session.model = wanted
                session.backendModels = session.backendModels + (spec.id to wanted)
                val picked = wanted
                main.post { adoptModelForBackend(spec.id, picked) }
            }
        }
        // 把 backendSessions / backendModels 落盘：切后端再切回来要靠它们找回各自的 ACP 会话与模型
        runCatching { save() }
        return sid
    }

/**
 * 通过已连着的 codex-acp 读账号额度（ACP 方法 `quota/status`，codex-acp 2.x 支持）。
 * 它内部读的就是同一个 codex app-server 的 account/rateLimits/read，只是复用现有连接：
 * 不再每次刷新额度都临时起一个 codex app-server（冷启动 20–40 秒，切后端时必超时）。
 * 返回 result（{pools:[...]}）；没连上 / 后端不支持 / 超时返回 null。
 */
internal fun AgySession.acpQuotaStatus(specId: String = "codex", timeoutMs: Long = 10000): JSONObject? {
        if (client?.alive() != true) return null
        if (Backends.activeId(context) != specId) return null
        val resp = rpc("quota/status", JSONObject(), timeoutMs) ?: return null
        return resp.optJSONObject("result")
    }

/** session/load 失败后的处置方式。 */
internal enum class LoadFailurePlan {
    /** 「查无此会话」：no rollout / not found / 进程退出 → 直接新建，重试没意义 */
    REBUILD,

    /** 「服务端内部错误」：Internal error / -32603 / unexpected → 800ms 后重试一次 session/load，仍失败就回退新建会话 */
    RETRY_THEN_REBUILD,

    /** 「会话被占用」：thread_active_writer 等 → 清掉我们自己的残留 ACP 进程后重试一次 */
    RETRY_AFTER_CLEANUP,

    /** 「超时 / 认证 / 未知」：会话可能只是冷启动慢、凭据待修正 → 保留原会话指针，本轮失败返回 null，下轮重试 load */
    KEEP,
}

/**
 * 哪些后端的 ACP `session/new` / `session/load` 可以注入 `mcpServers`。
 *
 * 目前只白名单 agy：codex-acp 2.16.1 的 `zMcpServerHttp` 要求 http 条目必须带 `headers` 数组，
 * 我们的本机服务 `agyapp-cards` 只有 name/url/type，会被判 -32602 Invalid params，
 * 导致整个 session/new 失败（模型表也拿不到）。其它后端先不注入，后续验证兼容再逐个加入。
 */
internal fun backendSupportsMcpServers(backendId: String): Boolean = backendId == Backends.DEFAULT_ID

/**
 * 会话请求的 JSON-RPC 错误是否属于「后端不接受 mcpServers」：
 * - code -32602 / Invalid params；data 里错误路径指向 mcpServers 时最确定；
 * - 后端没给 data 时只能按 Invalid params 兜底（调用方只在确实注入了 mcpServers 时才重试）。
 */
internal fun isMcpUnsupportedError(code: Int, message: String, data: String = ""): Boolean {
    val msg = message.lowercase()
    val invalid = code == -32602 || msg.contains("invalid params")
    if (!invalid) return false
    val d = data.lowercase()
    if (d.isNotBlank()) return d.contains("mcp")
    return true
}

/**
 * 按后端返回的报错文本决定 load 失败后的动作。
 * Codex: "no rollout found for thread id …"（空会话）/ "thread … already has an active writer"
 *       / "in use by another Codex client"；Claude: "Session not found"；其它: 通用 not found。
 */
internal fun loadFailurePlan(err: String): LoadFailurePlan {
    val e = err.lowercase()
    if (e.contains("timeout") || e.contains("timed out") || e.contains("超时")) return LoadFailurePlan.KEEP
    val busy = e.contains("already has an active writer") ||
        e.contains("thread_active_writer") ||
        e.contains("in use by another") ||
        e.contains("another codex client") ||
        e.contains("session is in use")
    if (busy) return LoadFailurePlan.RETRY_AFTER_CLEANUP
    // #116 认证类错误保留原会话指针，别当「会话不存在」重建
    if (e.contains("auth") || e.contains("unauthorized") || e.contains("401")) return LoadFailurePlan.KEEP
    // 只有明确的「查无此会话」才直接重建
    val notFound = e.contains("not found") || e.contains("no rollout") || e.contains("does not exist")
    if (notFound) return LoadFailurePlan.REBUILD
    // 服务端内部错误（codex-acp 对无法 resume 的 thread 返回 Internal error / JSON-RPC -32603）：
    // 先重试一次 session/load，仍失败就回退新建会话——归到 KEEP 会永远卡在「已保留原会话」
    val internal = e.contains("internal error") || e.contains("internal server error") ||
        e.contains("-32603") || e.contains("unexpected")
    if (internal) return LoadFailurePlan.RETRY_THEN_REBUILD
    return LoadFailurePlan.KEEP
}

/**
 * 清掉本机残留的 ACP 进程（后端换了、进程没死透时会有多个 writer 抢同一个会话）。
 * 只动 /data/local/tmp/agy 下登记过的 pid 文件对应的进程，不碰其它 App。
 */
internal fun AgySession.killOwnAcpProcesses() {
    // 用 su 在 shell 里做（/data/local/tmp/agy 是 root 属主，App 自己读不到）
    val root = RuntimeEnv.agyRoot()
    val cmd = """
        for f in $root/acp_client_*.pid; do
          [ -f "${'$'}f" ] || continue
          p=${'$'}(cat "${'$'}f" 2>/dev/null | tr -dc 0-9)
          rm -f "${'$'}f" 2>/dev/null
          [ -n "${'$'}p" ] || continue
          kids=${'$'}(ps -A -o pid,ppid 2>/dev/null | awk -v p="${'$'}p" '${'$'}2==p{print ${'$'}1}')
          for k in ${'$'}kids; do kill -9 "${'$'}k" 2>/dev/null; done
          kill -9 "${'$'}p" 2>/dev/null
        done
        true
    """.trimIndent()
    android.util.Log.w("agy", "[ACP.cleanup] 清理残留 ACP 进程")
    runCatching { RuntimeEnv.exec(cmd, merge = true).waitFor() }
}

internal fun AgySession.rpc(method: String, params: JSONObject, timeoutMs: Long): JSONObject? {
        val c = client ?: return null
        val latch = CountDownLatch(1)
        var out: JSONObject? = null
        c.request(method, params) { r -> out = r; latch.countDown() }
        // 进程中途退出（例如后端命令不存在）时立刻返回，不等满超时：
        // 否则 ensureClient 的 @Synchronized 锁会被白占 30 秒，切回可用后端也跟着卡住。
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (latch.await(150, TimeUnit.MILLISECONDS)) break
            if (client !== c || !c.alive()) break
        }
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

        // codex-acp 主动推的额度快照（账号限额变化 / 每轮结束刷新后）：
        // {pools:[{poolId,state,meters:[{meterId:"primary"|"secondary",usedPercent,resetsAt,...}]}]}
        if (method == "quota/status_update") {
            if (Backends.activeId(context) != "codex") return
            val params = o.optJSONObject("params") ?: return
            val detail = runCatching { codexDetailFromQuotaPools(params, quotaDetail.codexPlan) }.getOrNull() ?: return
            applyBackendQuota("codex", detail)
            return
        }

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
            // 审批请求本身就是服务端事件：记 hadEvent / 刷新 lastEventAt，空闲看门狗不再把它当无响应
            permSessionId?.let {
                runs[it]?.let { c ->
                    c.hadEvent = true
                    c.lastEventAt = android.os.SystemClock.elapsedRealtime()
                }
            }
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
                    approveAs(req.requestId, deny ?: "deny")
                    return
                }
            }

            // C：工具软开关。被禁用的工具直接拒绝，并记住给模型一句提示；
            // 勾过「自动允许」的工具直接放行，不再打扰用户。
            val policy = ToolPolicyStore.get(context)
            val rawPermTool = req.tool.trim()
            val toolName = resolveToolKey(
                rawPermTool,
                req.title,
                tool?.optString("kind").orEmpty(),
                tool?.optJSONObject("rawInput")?.optString("tool").orEmpty(),
            ).ifBlank { req.title }
            val disabledByPolicy = (toolName.isNotBlank() && policy.isDisabled(toolName)) ||
                (!isGenericToolName(rawPermTool) && policy.isDisabled(rawPermTool))
            if (disabledByPolicy) {
                val deny = opts.firstOrNull {
                    it.first.contains("reject", true) || it.first.contains("deny", true) ||
                        it.first.contains("cancel", true)
                }?.first ?: opts.lastOrNull()?.first
                noteBlockedTool(toolName)
                approveAs(req.requestId, deny ?: "deny")
                return
            }
            val allowByPolicy = (toolName.isNotBlank() && policy.isAutoAllowed(toolName)) ||
                (!isGenericToolName(rawPermTool) && policy.isAutoAllowed(rawPermTool))
            // 生效的权限预设：当前会话单独设过就以它为准，否则用全局设置。
            val effPerm = permSessionId?.let { sessionOf(it)?.permission } ?: toolPermission
            if (effPerm == "strict") {
                // 只读严格：审批层直接拒绝所有需要授权的操作
                val deny = opts.firstOrNull {
                    it.first.contains("reject", true) || it.first.contains("deny", true) ||
                        it.first.contains("cancel", true)
                }?.first ?: opts.lastOrNull()?.first
                noteBlockedTool(toolName.ifBlank { req.title })
                approveAs(req.requestId, deny ?: "deny")
                return
            }
            if (effPerm == "always-proceed" || allowByPolicy) {
                // #119 优先 allow* 选项；opts 为空时也显式回一个 deny，不能让服务端干等
                val allow = opts.firstOrNull { isAllowOption(it.first) }?.first
                    ?: opts.firstOrNull {
                        !it.first.contains("reject", true) &&
                            !it.first.contains("deny", true) &&
                            !it.first.contains("cancel", true)
                    }?.first
                    ?: opts.firstOrNull()?.first
                if (allow != null) approveAs(req.requestId, allow)
                else {
                    noteBlockedTool(toolName)
                    approveAs(req.requestId, "deny")
                }
            } else {
                main.post { updatePendingPerm(req) }
            }
            return
        }
        if (method != "session/update") return
        touchActivity()

        val params = o.optJSONObject("params") ?: return
        val update = params.optJSONObject("update") ?: return
        val acpSid = params.optString("sessionId")
        val sessionId = acpSessions.entries.firstOrNull { it.value == acpSid }?.key ?: return
        // 任意 session/update 都算服务端有活动：刷新 lastEventAt（含 usage_update 提前 return 的情况）
        runs[sessionId]?.lastEventAt = android.os.SystemClock.elapsedRealtime()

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
        ctx.hadEvent = true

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
                    synchronized(ctx) {
                        ctx.acc.append(text)
                        appendTextBlock(ctx.blocks, text)
                    }
                    scheduleStreamFlush(sessionId, ctx)
                }
            }

            "plan", "plan_update" -> {
                val items = acpPlanItems(update) ?: return
                enqueueToolUpdate(sessionId, ctx, "acp-plan", "update_plan", "", "", true, false, null, items)
            }

            "tool_call", "tool_call_update" -> {
                // #12 工具事件批量合并：原来每个事件都在主线程 setTurn 一次，工具输出流式回传时
                //     每 100ms 十几次整表拷贝+重组。现在先进 pending，按 80ms 合并成一次 setTurn。
                val tcId = update.optString("toolCallId")
                val rawName = update.optString("name")
                val title = update.optString("title")
                val kind = update.optString("kind")
                val rawInputTool = update.optJSONObject("rawInput")?.optString("tool").orEmpty()
                val name = resolveToolKey(rawName, title, kind, rawInputTool)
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
                RunService.updateStatus(if (done) "agy · 生成中" else "agy · ${toolDisplayName(name)}")
                val outputNow = outText.toString().trimEnd()
                val plan = acpPlanItems(update)
                // Codex repeats the original input on completion, possibly after a newer snapshot.
                val repeatedResult = plan != null && tcId.isNotEmpty() && !ctx.planCalls.add(tcId) && done
                fun applyToolUpdate(imgPath: String?) {
                    enqueueToolUpdate(sessionId, ctx, tcId, name, detail, outputNow, done, status == "failed", imgPath, if (repeatedResult) null else plan)
                }
                val b64 = imgB64
                if (b64 != null) {
                    // 图片解码/落盘交给 IO 线程，不再在读线程里同步做大文件写
                    ioPool.execute {
                        val imgPath = runCatching {
                            // #121 base64 上限 8MB，文件名带 toolCallId + 随机后缀避免冲突
                            if (b64.length > 8 * 1024 * 1024) error("tool image base64 超过 8MB 上限")
                            val safeTc = tcId.replace(Regex("[^A-Za-z0-9._-]"), "_").take(24).ifEmpty { "img" }
                            val f = File(
                                context.cacheDir,
                                "tool_${System.currentTimeMillis()}_${safeTc}_${java.util.UUID.randomUUID().toString().take(6)}.png",
                            )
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
                // #13 标题事件防抖：模型经常重复发同一个标题，原来每个事件都整会话落盘。
                val title = update.optString("title")
                if (title.isNotEmpty()) scheduleTitleUpdate(sessionId, title)
            }
        }
    }


// ---------- #12 工具事件批处理 / #13 标题防抖 ----------

private const val TOOL_FLUSH_INTERVAL_MS = 80L

private class PendingToolUpdate(
    val sessionId: String,
    val ctx: RunCtx,
    val tcId: String,
    var name: String,
    var detail: String,
    var output: String,
    var done: Boolean,
    var failed: Boolean,
    var imagePath: String?,
    var planItems: List<TaskItem>?,
    var order: Long = toolOrder.incrementAndGet(),
)

private val toolOrder = java.util.concurrent.atomic.AtomicLong()

private val toolUpdatePending = java.util.concurrent.ConcurrentHashMap<String, PendingToolUpdate>()
private val toolFlushScheduled = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

internal fun AgySession.enqueueToolUpdate(
    sessionId: String,
    ctx: RunCtx,
    tcId: String,
    name: String,
    detail: String,
    output: String,
    done: Boolean,
    failed: Boolean,
    imgPath: String?,
    planItems: List<TaskItem>? = null,
) {
    val key = "$sessionId|$tcId"
    // #122 单个工具输出上限 200000 字，超出截断
    val cappedOutput = if (output.length > 200_000) output.take(200_000) + "…[已截断]" else output
    toolUpdatePending.compute(key) { _, prev ->
        if (prev == null) {
            PendingToolUpdate(sessionId, ctx, tcId, name, detail, cappedOutput, done, failed, imgPath, planItems)
        } else {
            prev.apply {
                if (isGenericToolName(this.name) && !isGenericToolName(name)) this.name = name
                if (detail.isNotEmpty()) this.detail = detail
                if (cappedOutput.isNotEmpty()) this.output = cappedOutput
                this.done = done
                this.failed = failed
                if (planItems != null) {
                    this.planItems = planItems
                    order = toolOrder.incrementAndGet()
                }
                if (imgPath != null) this.imagePath = imgPath
            }
        }
    }
    if (toolFlushScheduled.putIfAbsent(sessionId, true) == null) {
        main.postDelayed({ flushToolUpdates(sessionId) }, TOOL_FLUSH_INTERVAL_MS)
    }
}

/** 立即把 pending 的工具更新刷进 Turn（结束/失败/取消时调用，保证终态不丢）。 */
internal fun AgySession.flushToolUpdates(sessionId: String) {
    toolFlushScheduled.remove(sessionId)
    val prefix = "$sessionId|"
    val entries = ArrayList<PendingToolUpdate>()
    for (k in toolUpdatePending.keys.toList()) {
        if (!k.startsWith(prefix)) continue
        toolUpdatePending.remove(k)?.let { entries.add(it) }
    }
    if (entries.isEmpty()) return
    // 同一 ctx 的多条更新合并成一次 setTurn
    entries.groupBy { it.ctx }.forEach { (ctx, list) ->
        val cur = getTurn(sessionId, ctx.index) ?: return@forEach
        val tools = cur.tools.toMutableList()
        var changed = false
        // Pending updates come from a hash map. Apply snapshots in arrival order.
        for (u in list.sortedBy { it.order }) {
            val plan = u.planItems
            val idx = if (plan != null) {
                tools.indexOfFirst { it.planItems != null }.takeIf { it >= 0 }
                    ?.also { ctx.toolIds[u.tcId] = it } ?: ctx.toolIds[u.tcId]
            } else ctx.toolIds[u.tcId]
            if (idx == null) {
                val newIdx = tools.size
                ctx.toolIds[u.tcId] = newIdx
                tools.add(ToolCall(u.name, u.detail, u.output, !u.done, u.failed, imagePath = u.imagePath, planItems = plan, expanded = plan != null))
                synchronized(ctx) { addToolRef(ctx.blocks, newIdx) }
                changed = true
            } else if (idx < tools.size) {
                val old = tools[idx]
                val nextName = if (isGenericToolName(old.name) && !isGenericToolName(u.name)) u.name else old.name
                val updated = old.copy(
                    name = nextName,
                    running = !u.done,
                    failed = u.failed,
                    detail = if (u.detail.isNotEmpty()) u.detail else old.detail,
                    output = if (u.output.isNotEmpty()) u.output else old.output,
                    imagePath = u.imagePath ?: old.imagePath,
                    planItems = plan ?: old.planItems,
                    expanded = old.expanded || (old.planItems == null && plan != null),
                )
                if (updated != old) {
                    tools[idx] = updated
                    changed = true
                }
            }
        }
        if (changed) {
            val blocksSnap = synchronized(ctx) { clampTurnBlocks(ctx.blocks.toList()) }
            setTurn(sessionId, ctx.index, cur.copy(tools = tools, blocks = blocksSnap))
        }
    }
}

private const val TITLE_DEBOUNCE_MS = 1000L
private val titlePending = java.util.concurrent.ConcurrentHashMap<String, String>()
private val titleFlushScheduled = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

private fun AgySession.scheduleTitleUpdate(sessionId: String, title: String) {
    titlePending[sessionId] = title
    if (titleFlushScheduled.putIfAbsent(sessionId, true) != null) return
    main.postDelayed({
        titleFlushScheduled.remove(sessionId)
        val t = titlePending.remove(sessionId) ?: return@postDelayed
        sessionOf(sessionId)?.let { s ->
            if (s.title != t) {
                s.title = t
                s.updatedAt = System.currentTimeMillis()
                save()
            }
        }
    }, TITLE_DEBOUNCE_MS)
}
