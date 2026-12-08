package com.agyapp.client

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Base64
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
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

enum class Role { User, Agent }

enum class RunStatus { RUNNING, FINISHED, CANCELLED, FAILED }

data class ToolCall(
    val name: String,
    val detail: String,
    val output: String = "",
    val running: Boolean = true,
    val failed: Boolean = false,
    val expanded: Boolean = false,
    val imagePath: String? = null,
)

data class Turn(
    val role: Role,
    val text: String,
    val meta: String,
    val imagePath: String? = null,
    val imagePaths: List<String> = emptyList(),
    val tools: List<ToolCall> = emptyList(),
    val thought: Int = 0,
    val thoughtText: String = "",
    val runId: String = "",
    val status: RunStatus = RunStatus.FINISHED,
    val changedFiles: List<String> = emptyList(),
    val artifacts: List<String> = emptyList(),
    val snapshotRef: String = "",
    val snapshotHost: String = "",
    val reverted: Boolean = false,
) {
    val running: Boolean get() = status == RunStatus.RUNNING
    val failed: Boolean get() = status == RunStatus.FAILED
}

data class Workspace(val label: String, val host: String)

data class PermRequest(
    val requestId: Int,
    val tool: String,
    val title: String,
    val options: List<Pair<String, String>>,
)

data class CronTask(
    val id: String,
    val schedule: String,
    val prompt: String,
    val enabled: Boolean = true,
    val lastRunAt: Long = 0L,
)

/** 一次进行中的 run：会话 + 回合下标 + 累计正文 + 工具 id 映射 + 快照与重试上下文。 */
private class RunCtx(
    val sessionId: String,
    var index: Int,
    val prompt: String = "",
    val imageFiles: List<Pair<String, String>> = emptyList(),
    val retried: Boolean = false,
) {
    val acc = StringBuilder()
    val thoughtAcc = StringBuilder()
    val toolIds = HashMap<String, Int>()
    @Volatile var snapshotRef: String = ""
    @Volatile var snapshotHost: String = ""
    @Volatile var untrackedBefore: Set<String> = emptySet()
}

/**
 * 会话与执行分离；执行走 ACP 常驻进程。
 * 多个会话可以各跑各的（一个 agy acp 进程承载多个 session）。
 */
class AgySession(private val context: Context) {

    val workspaces = mutableStateListOf(
        Workspace("余额岛", "/data/local/tmp/eta/balance-island"),
        Workspace("NexioUI", "/data/local/tmp/eta/NexioUI"),
        Workspace("agyapp", "/data/local/tmp/eta/agyapp"),
        Workspace("整个 eta", "/data/local/tmp/eta"),
    )

    private val store = SessionStore(File(context.filesDir, "sessions.json"))
    val sessions = mutableStateListOf<Session>()
    var currentId by mutableStateOf<String?>(null)
        private set

    val turns = mutableStateListOf<Turn>()

    var autoApprove by mutableStateOf(true)
    var workIndex by mutableStateOf(0)
    var quota by mutableStateOf("")
    var version by mutableStateOf("")
    var runtimeReady by mutableStateOf(File(NATIVE).exists())
        private set
    var suReady by mutableStateOf(File("/system/bin/su").exists())
        private set
    var a11yReady by mutableStateOf(AgyAccessibilityService.isReady())
        private set
    var bridgePort by mutableStateOf(PhoneBridgeServer.activePort)
        private set
    var splitMode by mutableStateOf(true)
        private set
    var virtualDisplayMode by mutableStateOf(false)
        private set
    var virtualDisplayId by mutableStateOf(-1)
        private set
    var virtualDisplayPaused by mutableStateOf(false)
        private set
    var initializing by mutableStateOf(false)
        private set
    var downloadProgress by mutableStateOf<Float?>(null)
        private set
    var initLog by mutableStateOf("")
        private set
    var showMigrateWarning by mutableStateOf(false)
        private set
    fun dismissMigrateWarning() { showMigrateWarning = false }
    var oauthUrl by mutableStateOf("")
        private set
    var oauthInProgress by mutableStateOf(false)
        private set
    private var oauthProcess: Process? = null
    private var oauthThread: Thread? = null
    @Volatile private var ptyRunning = false
    var model by mutableStateOf("gemini-4-neon-high")
        private set
    val models = mutableStateListOf<String>()
    var pendingPerm by mutableStateOf<PermRequest?>(null)
        private set
    val mcpServers = mutableStateListOf<String>()
    var mcpCount by mutableStateOf("")
        private set
    var pluginCount by mutableStateOf("")
        private set
    var acpState by mutableStateOf("未连接")
        private set
    var contextUsed by mutableStateOf(0)
        private set
    var contextLimit by mutableStateOf(1_000_000)
        private set
    var authReady by mutableStateOf(false)
        private set
    val savedAccounts = mutableStateListOf<SavedAccount>()
    var activeAccountId by mutableStateOf<String?>(null)
        private set
    var themeMode by mutableStateOf(0) // 0=跟随系统, 1=深色, 2=浅色
        private set
    var fontScale by mutableStateOf(1.0f)
        private set
    var recordingFlow by mutableStateOf(false)
        private set
    val savedFlows = mutableStateListOf<Pair<String, String>>()

    // CLI settings.json 同步配置
    var toolPermission by mutableStateOf("request-review")
    var agentMode by mutableStateOf("auto")
    var selectedAgent by mutableStateOf("")
    var projectId by mutableStateOf("")
    var remoteAgentEnabled by mutableStateOf(false)
    var enableTerminalSandbox by mutableStateOf(false)
    var allowNonWorkspaceAccess by mutableStateOf(false)
    var proxyUrl by mutableStateOf("")
    var orchestratorPlanner by mutableStateOf("")
    var orchestratorExecutor by mutableStateOf("")
    var serverSessionCount by mutableStateOf<Int?>(null)
    var vdispShowEvent by mutableStateOf(0)

    fun requestShowVdisp() {
        main.post {
            virtualDisplayMode = true
            vdispShowEvent += 1
        }
    }

    // Skills、定时任务与长期记忆
    var skillList by mutableStateOf<List<Pair<String, Boolean>>>(emptyList())
    var cronTasks by mutableStateOf<List<CronTask>>(emptyList())
    var memories by mutableStateOf<List<MemoryItem>>(emptyList())
    var personas by mutableStateOf<List<Persona>>(emptyList())
    var activePersonaId by mutableStateOf("default")

    /** 每个会话是否正在跑（抽屉里显示）。 */
    val runningSessions = mutableStateListOf<String>()

    val work: Workspace get() = workspaces.getOrElse(workIndex) { workspaces[0] }
    val running: Boolean get() = currentId != null && runningSessions.contains(currentId)

    private var client: AcpClient? = null
    private val acpSessions = HashMap<String, String>()   // 我们的会话 id -> ACP session id
    private val runs = HashMap<String, RunCtx>()          // 我们的会话 id -> 进行中的 run
    private val waiting = HashMap<String, MutableList<Pair<String, List<Uri>>>>() // 同会话排队
    private val justCompacted = HashSet<String>()         // 已自动压缩过的会话，防止连续触发
    private val main = Handler(Looper.getMainLooper())
    private val clock = SimpleDateFormat("HH:mm", Locale.getDefault())

    init {
        val (loaded, current) = store.load()
        sessions.addAll(loaded)
        if (sessions.isEmpty()) {
            val s = newSessionObject()
            sessions.add(s)
            select(s.id)
        } else {
            select(current ?: sessions.first().id)
        }
        val prefs = context.getSharedPreferences("agy", 0)
        model = prefs.getString("model", "gemini-4-neon-high")
            ?: "gemini-4-neon-high"
        splitMode = prefs.getBoolean("split_mode", true)
        virtualDisplayMode = prefs.getBoolean("virtual_display_mode", false)
        if (virtualDisplayMode) {
            virtualDisplayId = VirtualDisplayManager.ensureStarted(context)
        }
        themeMode = prefs.getInt("theme_mode", 0)
        fontScale = prefs.getFloat("font_scale", 1.0f)
        loadCustomWorkspaces(prefs.getString("custom_workspaces", null))
        loadSavedFlows(prefs.getString("saved_flows", null))
        loadCliSettingsFromPrefs(prefs)
        loadCronTasks()
        CronScheduler.rescheduleAll(context)
        main.post {
            val pending = CronScheduler.consumePendingPrompts(context)
            for (p in pending) {
                newSession()
                send(p, emptyList())
            }
        }
        memories = MemoryStore.load(context)
        personas = PersonaStore.load(context)
        val savedPersonaId = prefs.getString("active_persona_id", "default") ?: "default"
        activePersonaId = if (personas.any { it.id == savedPersonaId }) savedPersonaId else "default"
        refreshRuntime()
        Thread {
            refreshQuota()
            loadVersion()
            loadModels()
        }.start()
    }

    // ---------- 会话 ----------

    private fun newSessionObject(title: String = "新对话", agyId: String? = null, workspace: Int = workIndex): Session {
        val now = System.currentTimeMillis()
        return Session(UUID.randomUUID().toString(), title, now, now, agyId, workspace)
    }

    fun newSession() {
        flushCurrent()
        val s = newSessionObject()
        sessions.add(0, s)
        select(s.id)
    }

    fun select(id: String) {
        flushCurrent()
        val s = sessions.firstOrNull { it.id == id } ?: return
        currentId = id
        autoApprove = s.auto
        workIndex = s.workspace
        contextUsed = s.contextUsed
        contextLimit = s.contextLimit.coerceAtLeast(1)
        s.model?.let { model = it }
        turns.clear()
        turns.addAll(s.turns)
        if (model.isNotEmpty()) acpSessions[id]?.let { sid ->
            client?.notify("session/set_model", JSONObject().put("sessionId", sid).put("modelId", model))
        }
        save()
    }

    fun deleteSession(id: String) {
        val idx = sessions.indexOfFirst { it.id == id }
        if (idx < 0) return
        if (runningSessions.contains(id)) cancel(id)
        sessions.removeAt(idx)
        acpSessions.remove(id)
        if (currentId == id) {
            val next = sessions.firstOrNull()
            if (next == null) {
                val fresh = newSessionObject(); sessions.add(fresh); select(fresh.id)
            } else {
                currentId = null; select(next.id)
            }
        }
        save()
    }

    fun renameSession(id: String, title: String) {
        val idx = sessions.indexOfFirst { it.id == id }
        if (idx >= 0) {
            sessions[idx] = sessions[idx].copy(title = title, updatedAt = System.currentTimeMillis())
        }
        save()
    }

    fun togglePinSession(id: String) {
        val idx = sessions.indexOfFirst { it.id == id }
        if (idx < 0) return
        val s = sessions[idx]
        sessions[idx] = s.copy(pinned = !s.pinned, updatedAt = System.currentTimeMillis())
        save()
    }

    fun toggleArchiveSession(id: String) {
        val idx = sessions.indexOfFirst { it.id == id }
        if (idx < 0) return
        val s = sessions[idx]
        sessions[idx] = s.copy(archived = !s.archived, updatedAt = System.currentTimeMillis())
        save()
    }

    /** 从当前会话复制一份分支，接在服务端的 session/fork 上。 */
    fun forkCurrent() {
        val s = current() ?: return
        val acpSid = acpSessions[s.id]
        if (acpSid == null) {
            val copy = newSessionObject(s.title + "（副本）", null, s.workspace)
            copy.turns = turns.toList()
            sessions.add(0, copy)
            select(copy.id)
            return
        }
        Thread {
            ensureClient()
            val resp = rpc("session/fork", JSONObject().put("sessionId", acpSid), 20000)
            val newSid = resp?.optJSONObject("result")?.optString("sessionId")
            main.post {
                if (newSid.isNullOrEmpty()) {
                    val copy = newSessionObject(s.title + "（副本）", null, s.workspace)
                    copy.turns = turns.toList()
                    sessions.add(0, copy)
                    select(copy.id)
                } else {
                    flushCurrent()
                    val copy = newSessionObject(s.title + "（副本）", newSid, s.workspace)
                    copy.turns = turns.toList()
                    sessions.add(0, copy)
                    acpSessions[copy.id] = newSid
                    select(copy.id)
                }
            }
        }.start()
    }

    fun flushCurrent() {
        current()?.let { it.turns = turns.toList() }
    }

    fun save() {
        flushCurrent()
        store.save(sessions.toList(), currentId)
    }

    private fun current(): Session? = sessions.firstOrNull { it.id == currentId }

    // ---------- 执行 ----------

    fun send(prompt: String, image: Uri? = null) {
        send(prompt, if (image != null) listOf(image) else emptyList())
    }

    fun send(prompt: String, images: List<Uri>) {
        val text = prompt.trim()
        if (text.isEmpty() && images.isEmpty()) return
        val session = current() ?: return
        if (runs.containsKey(session.id)) {
            waiting.getOrPut(session.id) { mutableListOf() }.add(text to images)
            return
        }
        start(session, text, images)
    }

    fun cancel(sessionId: String? = null) {
        val id = sessionId ?: currentId ?: return
        val sid = acpSessions[id] ?: return
        client?.notify("session/cancel", JSONObject().put("sessionId", sid))
        val ctx = runs[id]
        if (ctx != null) {
            getTurn(id, ctx.index)?.let {
                setTurn(id, ctx.index, it.copy(status = RunStatus.CANCELLED, meta = "agy · 已停止"))
            }
        }
        runs.remove(id)
        runningSessions.remove(id)
        if (runs.isEmpty()) RunService.stop(context)
        save()
    }

    fun stop() { cancel() }

    /** 重新生成：丢掉最后一条助手回复，用最后一条用户消息重发。 */
    fun regenerate() {
        val session = current() ?: return
        if (runs.containsKey(session.id)) return
        val lastUser = turns.lastOrNull { it.role == Role.User } ?: return
        val idx = turns.indexOfLast { it.role == Role.User }
        if (idx >= 0 && idx + 1 < turns.size && turns[idx + 1].role == Role.Agent) {
            turns.removeAt(idx + 1)
        }
        flushCurrent()
        start(session, lastUser.text, emptyList())
    }

    private fun pumpWaiting(sessionId: String) {
        val list = waiting[sessionId] ?: return
        if (list.isEmpty()) return
        val (prompt, images) = list.removeAt(0)
        sessionOf(sessionId)?.let { start(it, prompt, images) }
    }

    /** 编辑某条用户消息后重发：截断该条之后的历史，再发。 */
    fun editAndResend(index: Int, newText: String) {
        val session = current() ?: return
        if (runs.containsKey(session.id)) return
        if (index !in turns.indices) return
        while (turns.size > index) turns.removeAt(turns.lastIndex)
        flushCurrent(); save()
        start(session, newText.trim(), emptyList())
    }

    /** 合并一份导出的 sessions.json。 */
    fun importSessions(uri: Uri) {
        val text = runCatching {
            context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
        }.getOrNull() ?: return
        val parsed = runCatching { SessionStore(File(context.filesDir, "sessions.json")).loadFromText(text) }.getOrNull() ?: return
        val existing = sessions.map { it.id }.toHashSet()
        val added = parsed.filterNot { existing.contains(it.id) }
        sessions.addAll(added)
        save()
        main.post { initLog = "已导入 ${added.size} 个会话" }
    }

    /** 工具卡片展开/收起，状态随会话落盘。 */
    fun toggleTool(turnIndex: Int, toolIndex: Int) {
        val t = turns.getOrNull(turnIndex) ?: return
        val tools = t.tools.toMutableList()
        if (toolIndex !in tools.indices) return
        tools[toolIndex] = tools[toolIndex].copy(expanded = !tools[toolIndex].expanded)
        turns[turnIndex] = t.copy(tools = tools)
        save()
    }

    private fun updatePendingPerm(perm: PermRequest?) {
        pendingPerm = perm
        RunService.updatePendingPerm(perm)
    }

    fun approvePerm(optionId: String) {
        val p = pendingPerm ?: return
        approveAs(p.requestId, optionId)
        updatePendingPerm(null)
    }

    private fun approveAs(requestId: Int, optionId: String) {
        client?.respond(requestId, JSONObject().put("outcome", JSONObject()
            .put("outcome", "selected").put("optionId", optionId)))
    }

    private fun extractAutoTitle(prompt: String): String {
        val cleaned = prompt
            .replace(Regex("""[\r\n\t]+"""), " ")
            .replace(Regex("""[，。！？、；：""''（）()【】\[\]{}<>《》.,!?;:"'`~@#$%^&*_+=|\\/\-]+"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
        if (cleaned.isEmpty()) return "新对话"
        return cleaned.take(12).trim()
    }

    private fun maybeUpdateAutoTitle(session: Session, prompt: String) {
        if (session.title.isNotBlank() && session.title != "新对话") return
        val autoTitle = if (prompt.isNotBlank()) extractAutoTitle(prompt) else "图片对话"
        if (autoTitle.isBlank() || autoTitle == "新对话") return
        val now = System.currentTimeMillis()
        session.title = autoTitle
        session.updatedAt = now
        val idx = sessions.indexOfFirst { it.id == session.id }
        if (idx >= 0) sessions[idx] = sessions[idx].copy(title = autoTitle, updatedAt = now)
    }

    fun currentPersona(): Persona =
        personas.firstOrNull { it.id == activePersonaId }
            ?: personas.firstOrNull()
            ?: PersonaStore.builtIns.first()

    fun selectPersona(id: String) {
        if (personas.none { it.id == id }) return
        activePersonaId = id
        context.getSharedPreferences("agy", 0).edit().putString("active_persona_id", id).apply()
    }

    fun addPersona(name: String, prompt: String) {
        val n = name.trim()
        val p = prompt.trim()
        if (n.isEmpty() || p.isEmpty()) return
        val item = Persona(
            id = "custom-" + UUID.randomUUID().toString().take(8),
            name = n,
            prompt = p,
            builtin = false,
        )
        val updated = personas + item
        personas = updated
        PersonaStore.save(context, updated)
    }

    fun removePersona(id: String) {
        val target = personas.firstOrNull { it.id == id } ?: return
        if (target.builtin) return
        val updated = personas.filterNot { it.id == id }
        personas = updated
        PersonaStore.save(context, updated)
        if (activePersonaId == id) {
            selectPersona("default")
        }
    }

    private fun start(session: Session, prompt: String, images: List<Uri>) {
        val isFirstTurn = session.turns.isEmpty() && (session.id != currentId || turns.isEmpty())
        if (session.turns.isEmpty()) {
            maybeUpdateAutoTitle(session, prompt)
        }
        val personaPrompt = if (isFirstTurn) currentPersona().prompt.trim() else ""
        val acpPrompt = if (isFirstTurn && prompt.isNotBlank() && (personaPrompt.isNotEmpty() || memories.isNotEmpty())) {
            buildString {
                if (personaPrompt.isNotEmpty()) {
                    append("[角色设定] ")
                    append(personaPrompt)
                    append("\n\n")
                }
                if (memories.isNotEmpty()) {
                    val summary = memories.take(5).joinToString("\n") { "- ${it.content}" }
                    append("[长期记忆]\n")
                    append(summary)
                    append("\n\n")
                }
                append(prompt)
            }
        } else {
            prompt
        }
        val copiedImages = images.mapIndexedNotNull { idxImg, uri ->
            runCatching {
                val mime = runCatching { context.contentResolver.getType(uri) }.getOrNull() ?: "image/jpeg"
                val f = File(context.cacheDir, "img-${System.currentTimeMillis()}-$idxImg.jpg")
                context.contentResolver.openInputStream(uri)?.use { i -> f.outputStream().use { i.copyTo(it) } }
                f.absolutePath to mime
            }.getOrNull()
        }
        val paths = copiedImages.map { it.first }
        val userTurn = Turn(
            Role.User,
            if (prompt.isEmpty()) "（图片）" else prompt,
            "你 · ${clock.format(Date())}",
            imagePath = paths.firstOrNull(),
            imagePaths = paths,
        )
        val agentTurn = Turn(Role.Agent, "", "agy · 连接中", status = RunStatus.RUNNING)
        if (session.id == currentId) {
            turns.add(userTurn); turns.add(agentTurn)
        } else {
            session.turns = session.turns + userTurn + agentTurn
        }
        val idx = if (session.id == currentId) turns.lastIndex else session.turns.lastIndex
        ensureWorkspaceDocs(workspaces.getOrElse(session.workspace) { workspaces[0] }.host)
        val ctx = RunCtx(session.id, idx, prompt, copiedImages, retried = false)
        runs[session.id] = ctx
        if (!runningSessions.contains(session.id)) runningSessions.add(session.id)
        RunService.updateStatus("agy · 思考中")
        RunService.start(context)
        save()

        Thread {
            captureGitSnapshot(session, ctx)
            runPrompt(session, acpPrompt, copiedImages)
        }.start()
    }

    private fun runPrompt(session: Session, prompt: String, imageFiles: List<Pair<String, String>>) {
        try {
            ensureClient()
            val sid = ensureSession(session) ?: run { fail(session, "会话建立失败"); return }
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

    private fun finalizeTurn(sessionId: String, resp: JSONObject?) {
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
            if (runs.isEmpty()) RunService.stop(context)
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
                        text = ctx.acc.toString(),
                        thoughtText = ctx.thoughtAcc.toString().trim(),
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

    private fun fail(session: Session, msg: String) {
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
            if (runs.isEmpty()) RunService.stop(context)
            ctx?.let { c ->
                getTurn(session.id, c.index)?.let { setTurn(session.id, c.index, it.copy(text = msg, status = RunStatus.FAILED, meta = "agy · 失败")) }
            }
            save()
        }
    }

    private fun shouldAutoRetry(errMsg: String): Boolean {
        if (errMsg.isBlank()) return false
        val low = errMsg.lowercase()
        return !low.contains("security_blocked") && !low.contains("cancel")
    }

    private fun retryRun(sessionId: String, prev: RunCtx, errMsg: String) {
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

    private fun captureGitSnapshot(session: Session, ctx: RunCtx) {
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

    private fun computeChangedFiles(sessionId: String, ctx: RunCtx) {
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
    fun revertTurn(turnIndex: Int) {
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
    fun loadTurnDiff(turnIndex: Int, onResult: (String) -> Unit) {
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
    fun loadRecentLogs(onResult: (String) -> Unit) {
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

    private fun sessionOf(id: String): Session? = sessions.firstOrNull { it.id == id }

    private fun getTurn(sessionId: String, index: Int): Turn? =
        if (sessionId == currentId) turns.getOrNull(index) else sessionOf(sessionId)?.turns?.getOrNull(index)

    private fun setTurn(sessionId: String, index: Int, turn: Turn) {
        if (sessionId == currentId) {
            if (index in turns.indices) turns[index] = turn
        } else {
            val s = sessionOf(sessionId) ?: return
            val list = s.turns.toMutableList()
            if (index in list.indices) {
                list[index] = turn
                s.turns = list
            }
        }
    }

    // ---------- ACP ----------

    /** App 启动后后台静默预热常驻 ACP 进程，消除首条消息冷启动等待。 */
    fun warmupAcp() {
        Thread {
            runCatching { ensureClient() }
        }.start()
    }

    @Synchronized
    private fun ensureClient(): Boolean {
        if (client?.alive() == true) return true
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
            proxyEnvPrefix() +
            "HOME=$HOME_DIR " +
            "AGY_BRIDGE_ENV=${shq(bridgeEnv)} " +
            "AGY_TMP_DIR=${shq(tmpDir)} " +
            "AGY_LAUNCH_MODE=${if (splitMode) "SPLIT" else "FULL"} " +
            "PATH=${shq(binDir)}:/system/bin:/system/xbin:/vendor/bin " +
            "exec $NATIVE acp"
        if (!c.start(cmd)) return false
        client = c
        main.post { acpState = "启动中…" }
        val init = rpc("initialize", JSONObject()
            .put("protocolVersion", 1)
            .put("clientCapabilities", JSONObject()
                .put("fs", JSONObject().put("readTextFile", true).put("writeTextFile", false))
                .put("terminal", false))
            .put("_meta", JSONObject().put("antigravity", JSONObject()
                .put("systemPrompt", JSONObject().put("append", SYSTEM_APPEND)))), 30000)
        if (init == null) { main.post { acpState = "initialize 超时" }; return false }
        main.post { acpState = "已连接" }
        return true
    }

    private fun ensureSession(session: Session): String? {
        acpSessions[session.id]?.let { return it }
        val cwdPath = workspaces.getOrElse(session.workspace) { workspaces[0] }.host
        val extra = JSONArray()
        workspaces.map { it.host }.distinct().filter { it != cwdPath }.forEach { extra.put(it) }
        val base = JSONObject()
            .put("cwd", cwdPath)
            .put("additionalDirectories", extra)
            .put("mcpServers", JSONArray())
        val method = if (session.agyId != null) "session/load" else "session/new"
        session.agyId?.let { base.put("sessionId", it) }
        val resp = rpc(method, base, 30000) ?: return null
        val res = resp.optJSONObject("result") ?: return null
        val sid = res.optString("sessionId").ifEmpty { return null }
        acpSessions[session.id] = sid
        session.agyId = sid
        res.optJSONObject("models")?.optJSONArray("availableModels")?.let { arr ->
            val list = mutableListOf<String>()
            for (i in 0 until arr.length()) list.add(arr.getJSONObject(i).optString("modelId"))
            main.post { if (models.isEmpty()) models.addAll(list) }
        }
        val wanted = session.model ?: model
        if (wanted.isNotEmpty()) {
            client?.notify("session/set_model", JSONObject().put("sessionId", sid).put("modelId", wanted))
            session.model = wanted
        }
        return sid
    }

    private fun rpc(method: String, params: JSONObject, timeoutMs: Long): JSONObject? {
        val c = client ?: return null
        val latch = CountDownLatch(1)
        var out: JSONObject? = null
        c.request(method, params) { r -> out = r; latch.countDown() }
        latch.await(timeoutMs, TimeUnit.MILLISECONDS)
        return out
    }

    private fun onServerMessage(o: JSONObject) {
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
            if (autoApprove) {
                val allow = opts.firstOrNull { it.first == "allow" }?.first ?: opts.firstOrNull()?.first
                if (allow != null) approveAs(req.requestId, allow)
            } else {
                main.post { updatePendingPerm(req) }
            }
            return
        }
        if (method != "session/update") return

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
                    ctx.thoughtAcc.append(text)
                    val snap = ctx.thoughtAcc.toString()
                    main.post { getTurn(sessionId, ctx.index)?.let { setTurn(sessionId, ctx.index, it.copy(thoughtText = snap)) } }
                }
            }

            "agent_message_chunk" -> {
                val text = update.optJSONObject("content")?.optString("text").orEmpty()
                if (text.isNotEmpty()) {
                    ctx.acc.append(text)
                    val snap = ctx.acc.toString()
                    main.post { getTurn(sessionId, ctx.index)?.let { setTurn(sessionId, ctx.index, it.copy(text = snap)) } }
                }
            }

            "tool_call", "tool_call_update" -> {
                val hay = (update.optString("name") + " " + update.optString("title") + " " +
                    update.optJSONObject("args")?.toString().orEmpty())
                val hit = BLOCKED.firstOrNull { hay.contains(it, true) }
                if (hit != null) {
                    cancel(sessionId)
                    main.post {
                        updatePendingPerm(null)
                        turns.add(Turn(Role.Agent, "已拦截：这次操作碰到了「" + hit + "」，涉及支付/银行，按安全红线不执行。", "安全 · 已拦截", status = RunStatus.FAILED))
                        save()
                    }
                    return
                }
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
                var imgPath: String? = null
                update.optJSONArray("content")?.let { arr ->
                    for (k in 0 until arr.length()) {
                        val item = arr.optJSONObject(k) ?: continue
                        val inner = item.optJSONObject("content") ?: item
                        inner.optString("text").takeIf { it.isNotEmpty() }?.let { outText.append(it).append('\n') }
                        if (inner.optString("type") == "image" || inner.optString("mimeType").startsWith("image/")) {
                            val b64 = inner.optString("data")
                            if (b64.isNotEmpty()) {
                                imgPath = runCatching {
                                    val f = File(context.cacheDir, "tool-" + System.currentTimeMillis() + ".png")
                                    f.writeBytes(Base64.decode(b64, Base64.DEFAULT))
                                    f.absolutePath
                                }.getOrNull()
                            }
                        }
                    }
                }
                val done = status == "completed" || status == "failed"
                RunService.updateStatus(if (done) "agy · 生成中" else "agy · $name")
                main.post {
                    val cur = getTurn(sessionId, ctx.index) ?: return@post
                    val list = cur.tools.toMutableList()
                    val idx = ctx.toolIds[tcId]
                    if (idx == null) {
                        ctx.toolIds[tcId] = list.size
                        list.add(ToolCall(name, detail, "", !done, status == "failed"))
                    } else if (idx < list.size) {
                        list[idx] = list[idx].copy(
                            running = !done,
                            failed = status == "failed",
                            detail = if (detail.isNotEmpty()) detail else list[idx].detail,
                            output = if (outText.isNotEmpty()) outText.toString().trimEnd() else list[idx].output,
                            imagePath = imgPath ?: list[idx].imagePath,
                        )
                    }
                    setTurn(sessionId, ctx.index, cur.copy(tools = list))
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

    // ---------- 其它 ----------

    fun pickModel(id: String) {
        model = id
        context.getSharedPreferences("agy", 0).edit().putString("model", id).apply()
        current()?.let { it.model = id; save() }
        val sid = acpSessions[currentId] ?: return
        client?.notify("session/set_model", JSONObject().put("sessionId", sid).put("modelId", id))
    }

    fun loadVersion() {
        val out = runCatching {
            val p = execSu("${proxyEnvPrefix()}HOME=$HOME_DIR PATH=/system/bin exec $NATIVE --version")
            p.inputStream.bufferedReader().readText().also { p.waitFor() }
        }.getOrNull()?.trim().orEmpty()
        if (out.isNotEmpty()) main.post { version = out.lines().first() }
    }

    fun loadModels() {
        val out = runCatching {
            val p = execSu("${proxyEnvPrefix()}HOME=$HOME_DIR PATH=/system/bin exec $NATIVE models")
            p.inputStream.bufferedReader().readText().also { p.waitFor() }
        }.getOrNull().orEmpty()
        val list = out.lineSequence().map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("Fetching") }
            .map { it.substringBefore('\t').trim() }
            .filter { it.contains('-') && !it.contains(' ') }
            .toList()
        if (list.isNotEmpty() && models.isEmpty()) main.post { models.addAll(list) }
    }

    /** 导出会话表到共享存储，方便备份/换机。 */
    fun exportSessions() {
        Thread {
            val name = "agy-sessions-" + System.currentTimeMillis() / 1000 + ".json"
            save()
            val out = runCatching {
                execSu(
                    "cp " + shq(File(context.filesDir, "sessions.json").absolutePath) +
                        " " + shq("/sdcard/Download/$name") + " && chmod 644 " + shq("/sdcard/Download/$name"),
                ).waitFor()
            }
            main.post {
                initLog = if (out.isSuccess) "已导出 /sdcard/Download/$name" else "导出失败"
            }
        }.start()
    }

    private fun refreshQuota() {
        val out = runCatching {
            val p = execSu("${proxyEnvPrefix()}HOME=$HOME_DIR PATH=/system/bin exec $NATIVE usage")
            p.inputStream.bufferedReader().readText().also { p.waitFor() }
        }.getOrNull() ?: return
        val g = Regex("Gemini Models\\s+Weekly Limit Remaining\\s+(\\d+)%").find(out)?.groupValues?.get(1)
        val c = Regex("Claude and GPT models\\s+Weekly Limit Remaining\\s+(\\d+)%").find(out)?.groupValues?.get(1)
        if (g != null) main.post {
            quota = buildString {
                append("G ").append(g).append('%')
                if (c != null) append(" · C ").append(c).append('%')
            }
        }
    }

    private fun openHttpConnection(urlStr: String): HttpURLConnection {
        val rawProxy = proxyUrl.trim()
        val conn = if (rawProxy.isNotEmpty()) {
            val normalized = if (rawProxy.contains("://")) rawProxy else "http://$rawProxy"
            val uri = runCatching { URI(normalized) }.getOrNull()
            val host = uri?.host
            val port = uri?.port ?: -1
            if (!host.isNullOrEmpty() && port > 0) {
                val proxy = Proxy(Proxy.Type.HTTP, InetSocketAddress(host, port))
                URL(urlStr).openConnection(proxy) as HttpURLConnection
            } else {
                URL(urlStr).openConnection() as HttpURLConnection
            }
        } else {
            URL(urlStr).openConnection() as HttpURLConnection
        }
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        conn.instanceFollowRedirects = true
        return conn
    }

    private fun detectTarCmd(): String? {
        val candidates = listOf(
            "/system/bin/tar",
            "toybox tar",
            "/data/adb/ksu/bin/busybox tar",
            "/data/adb/magisk/busybox tar",
            "/data/adb/apatch/bin/busybox tar",
        )
        for (cand in candidates) {
            val bin = cand.substringBefore(' ')
            val check = if (bin.startsWith("/")) {
                "[ -x ${shq(bin)} ] && echo OK"
            } else {
                "command -v ${shq(bin)} >/dev/null 2>&1 && echo OK"
            }
            val out = runCatching {
                val p = execSu(check)
                p.inputStream.bufferedReader().readText().also { p.waitFor() }
            }.getOrDefault("")
            if (out.contains("OK")) return cand
        }
        return null
    }

    private fun sha512OfPath(path: String): String {
        val f = File(path)
        if (f.exists() && f.canRead()) {
            val direct = sha512Of(f)
            if (direct.isNotEmpty()) return direct
        }
        return runCatching {
            val p = execSu("sha512sum ${shq(path)} 2>/dev/null")
            val out = p.inputStream.bufferedReader().readText().trim().also { p.waitFor() }
            out.substringBefore(' ').trim()
        }.getOrDefault("")
    }

    /** 拉官方 manifest，下载 android_arm64 原生包并安装到 /data/local/tmp/agy/bin。 */
    fun downloadRuntime() {
        if (initializing) return
        initializing = true
        downloadProgress = 0f
        initLog = "读取版本清单…"
        fun failDownload(msg: String) {
            main.post {
                initLog = msg
                downloadProgress = null
                initializing = false
            }
        }
        Thread {
            try {
                // 1. 拉取清单
                val manifestText = runCatching {
                    val conn = openHttpConnection(MANIFEST)
                    try {
                        val code = conn.responseCode
                        if (code !in 200..299) throw java.io.IOException("HTTP $code")
                        conn.inputStream.bufferedReader().readText()
                    } finally {
                        conn.disconnect()
                    }
                }.getOrElse {
                    failDownload("清单失败：" + (it.message ?: it.javaClass.simpleName))
                    return@Thread
                }
                val obj = runCatching { JSONObject(manifestText) }.getOrElse {
                    failDownload("清单失败：JSON 解析异常")
                    return@Thread
                }
                val ver = obj.optString("version")
                val url = obj.optString("url")
                if (url.isEmpty()) {
                    failDownload("清单失败：清单里没有下载地址")
                    return@Thread
                }

                // 2. 断点续传下载
                main.post { initLog = "下载 $ver…" }
                val part = File(context.cacheDir, "agy-cli.tgz.part")
                val tgz = File(context.cacheDir, "agy-cli.tgz")
                val existing = if (part.exists() && part.length() > 0L) part.length() else 0L
                val dlResult = runCatching {
                    val conn = openHttpConnection(url)
                    try {
                        if (existing > 0L) {
                            conn.setRequestProperty("Range", "bytes=$existing-")
                        }
                        val code = conn.responseCode
                        if (code == 416) {
                            part.delete()
                            throw java.io.IOException("HTTP 416（续传范围无效，已清理缓存请重试）")
                        }
                        if (code != 200 && code != 206) {
                            throw java.io.IOException("HTTP $code")
                        }
                        val append = (code == 206 && existing > 0L)
                        val totalBytes = if (append) {
                            val cr = conn.getHeaderField("Content-Range")
                            val fromHeader = cr?.substringAfter('/', "")?.toLongOrNull() ?: -1L
                            when {
                                fromHeader > 0L -> fromHeader
                                conn.contentLengthLong > 0L -> existing + conn.contentLengthLong
                                else -> -1L
                            }
                        } else {
                            conn.contentLengthLong
                        }
                        var downloaded = if (append) existing else 0L
                        var lastReportBytes = downloaded
                        var lastReportTime = System.currentTimeMillis()
                        conn.inputStream.use { input ->
                            FileOutputStream(part, append).use { output ->
                                val buf = ByteArray(64 * 1024)
                                while (true) {
                                    val n = input.read(buf)
                                    if (n < 0) break
                                    output.write(buf, 0, n)
                                    downloaded += n
                                    val now = System.currentTimeMillis()
                                    if (downloaded - lastReportBytes >= 256L * 1024L || now - lastReportTime >= 500L) {
                                        lastReportBytes = downloaded
                                        lastReportTime = now
                                        val cur = downloaded
                                        if (totalBytes > 0L) {
                                            val prog = (cur.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                                            val pct = (prog * 100f).toInt()
                                            val curMb = String.format(Locale.US, "%.1f", cur / 1_048_576.0)
                                            val totMb = String.format(Locale.US, "%.1f", totalBytes / 1_048_576.0)
                                            main.post {
                                                downloadProgress = prog
                                                initLog = "下载 ${pct}% · ${curMb}/${totMb} MB"
                                            }
                                        } else {
                                            val curMb = String.format(Locale.US, "%.1f", cur / 1_048_576.0)
                                            main.post {
                                                downloadProgress = 0f
                                                initLog = "下载 ${curMb} MB"
                                            }
                                        }
                                    }
                                }
                                output.flush()
                            }
                        }
                        main.post { downloadProgress = 1f }
                    } finally {
                        conn.disconnect()
                    }
                    tgz.delete()
                    if (!part.renameTo(tgz)) {
                        part.copyTo(tgz, overwrite = true)
                        part.delete()
                    }
                }
                dlResult.onFailure {
                    failDownload("下载失败：" + (it.message ?: it.javaClass.simpleName))
                    return@Thread
                }

                // 3. 校验压缩包 sha512
                val expect = obj.optString("sha512")
                if (expect.isNotEmpty()) {
                    main.post { initLog = "校验 sha512…" }
                    val actual = sha512Of(tgz)
                    if (!actual.equals(expect, ignoreCase = true)) {
                        tgz.delete()
                        failDownload("校验失败：包损坏或被篡改（期望 ${expect.take(12)}… 实际 ${actual.take(12)}…）")
                        return@Thread
                    }
                }

                // 4. 探测 tar 并解包
                main.post { initLog = "解包安装…" }
                val tarCmd = detectTarCmd()
                if (tarCmd == null) {
                    failDownload("解包失败：缺少 tar")
                    return@Thread
                }
                val unpackP = execSu(
                    "mkdir -p /data/local/tmp/agy/bin /data/local/tmp/agy/tmp && " +
                        "rm -rf /data/local/tmp/agy/tmp/* && " +
                        "$tarCmd -xzf ${shq(tgz.absolutePath)} -C /data/local/tmp/agy/tmp 2>&1",
                )
                val unpackOut = unpackP.inputStream.bufferedReader().readText()
                val unpackCode = unpackP.waitFor()
                if (unpackCode != 0) {
                    failDownload("解包失败：" + unpackOut.trim().ifEmpty { "exit $unpackCode" }.take(160))
                    return@Thread
                }

                // 5. 解包后校验产物
                val extracted = "/data/local/tmp/agy/tmp/antigravity"
                val sizeP = execSu("if [ -f $extracted ]; then wc -c < $extracted; else echo -1; fi")
                val binSize = sizeP.inputStream.bufferedReader().readText().trim().toLongOrNull() ?: -1L
                sizeP.waitFor()
                if (binSize <= 100L * 1024L * 1024L) {
                    failDownload("校验失败：解包产物不存在或大小异常（${binSize} 字节）")
                    return@Thread
                }
                val expectBinSha = obj.optString("binarySha512")
                if (expectBinSha.isNotEmpty()) {
                    main.post { initLog = "校验二进制 sha512…" }
                    val actualBinSha = sha512OfPath(extracted)
                    if (!actualBinSha.equals(expectBinSha, ignoreCase = true)) {
                        failDownload("校验失败：二进制 sha512 不匹配（期望 ${expectBinSha.take(12)}… 实际 ${actualBinSha.take(12)}…）")
                        return@Thread
                    }
                }

                // 6. 备份旧版本并安装（失败回滚）
                val installCmd =
                    "if [ -f $NATIVE ]; then cp -f $NATIVE ${NATIVE}.bak; fi && " +
                        "cp -f $extracted $NATIVE && chmod 755 $NATIVE && " +
                        "[ -x $NATIVE ] && [ \$(wc -c < $NATIVE) -gt 104857600 ]"
                val installP = execSu(installCmd)
                val installOut = installP.inputStream.bufferedReader().readText()
                val installCode = installP.waitFor()
                if (installCode != 0) {
                    runCatching {
                        execSu("if [ -f ${NATIVE}.bak ]; then mv -f ${NATIVE}.bak $NATIVE && chmod 755 $NATIVE; fi").waitFor()
                    }
                    failDownload("安装失败：" + installOut.trim().ifEmpty { "exit $installCode" }.take(160))
                    return@Thread
                }
                runCatching { execSu("rm -f ${NATIVE}.bak $extracted").waitFor() }
                main.post {
                    downloadProgress = null
                    initializing = false
                    refreshRuntime()
                    initLog = "已安装 $ver"
                    loadVersion()
                }
            } catch (t: Throwable) {
                failDownload("安装失败：" + (t.message ?: t.javaClass.simpleName))
            }
        }.start()
    }

    /** 让二进制自己更新（agy update），成功后刷新版本号。 */
    fun updateRuntime() {
        if (initializing) return
        initializing = true
        initLog = "更新中…"
        Thread {
            val out = runCatching {
                val p = execSu("${proxyEnvPrefix()}HOME=$HOME_DIR PATH=/system/bin exec $NATIVE update")
                p.inputStream.bufferedReader().readText().also { p.waitFor() }
            }.getOrElse { "失败：" + it.message }
            main.post {
                initLog = out.trim().ifEmpty { "已是最新" }.take(400)
                initializing = false
                loadVersion()
            }
        }.start()
    }

    private fun sha512Of(f: File): String = runCatching {
        val md = java.security.MessageDigest.getInstance("SHA-512")
        f.inputStream().use { ins ->
            val buf = ByteArray(1 shl 16)
            while (true) {
                val n = ins.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        md.digest().joinToString("") { "%02x".format(it) }
    }.getOrDefault("")

    fun initRuntime() = downloadRuntime()

    fun refreshRuntime() {
        repairTokenIfNeeded()
        runtimeReady = File(NATIVE).exists()
        suReady = File("/system/bin/su").exists()
        a11yReady = AgyAccessibilityService.isReady()
        bridgePort = PhoneBridgeServer.activePort
        val activeObj = AccountVault.readActiveToken()
        authReady = activeObj != null
        activeAccountId = if (activeObj != null) AccountVault.activeAccountId() else null
        recordingFlow = AgyAccessibilityService.recording
    }

    /** 校验并尝试修复 OAuth token JSON；损坏且无法修复时改名隔离并提示重新登录。 */
    fun repairTokenIfNeeded(): Boolean {
        val paths = listOf(
            "$HOME_DIR/.gemini/antigravity-oauth-token",
            "$HOME_DIR/.gemini/antigravity-cli/antigravity-oauth-token",
        )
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
    fun verifyAuthWithModels(): Boolean {
        val out = runCatching {
            val p = execSu("${proxyEnvPrefix()}HOME=$HOME_DIR PATH=/system/bin timeout 20 $NATIVE models 2>&1")
            p.inputStream.bufferedReader().readText().also { p.waitFor() }
        }.getOrDefault("")
        if (out.isBlank()) return false
        val low = out.lowercase(Locale.US)
        if (low.contains("error:") || low.contains("please sign in")) return false
        return low.contains("gemini") || low.contains("claude")
    }

    fun resolveDarkTheme(systemDark: Boolean): Boolean = when (themeMode) {
        1 -> true
        2 -> false
        else -> systemDark
    }

    fun cycleThemeMode() {
        themeMode = (themeMode + 1) % 3
        context.getSharedPreferences("agy", 0).edit().putInt("theme_mode", themeMode).apply()
    }

    fun cycleFontScale() {
        val steps = listOf(0.9f, 1.0f, 1.15f, 1.3f)
        val idx = steps.indexOfFirst { kotlin.math.abs(it - fontScale) < 0.05f }.let { if (it < 0) 1 else it }
        fontScale = steps[(idx + 1) % steps.size]
        context.getSharedPreferences("agy", 0).edit().putFloat("font_scale", fontScale).apply()
    }

    fun removeWorkspace(host: String) {
        val idx = workspaces.indexOfFirst { it.host == host }
        if (idx < 4) return // 内置前 4 个不可删
        workspaces.removeAt(idx)
        if (workIndex >= workspaces.size) workIndex = 0
        current()?.workspace = workIndex
        saveCustomWorkspaces()
        save()
    }

    fun exportArtifact(path: String) {
        Thread {
            val f = File(path)
            val dst = "/sdcard/Download/${f.name}"
            val ok = runCatching {
                execSu("cp ${shq(path)} ${shq(dst)} && chmod 644 ${shq(dst)}").waitFor() == 0
            }.getOrDefault(false)
            main.post {
                initLog = if (ok) "已导出 $dst" else "导出失败：$path"
            }
        }.start()
    }

    private fun extractTokenEmail(): String {
        val candidates = listOf(
            "$HOME_DIR/.gemini/antigravity-cli/antigravity-oauth-token",
            "$HOME_DIR/.gemini/antigravity-oauth-token",
        )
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

    private fun hasValidTokenOnDisk(minMtimeSec: Long = 0L): Boolean {
        val candidates = listOf(
            "$HOME_DIR/.gemini/antigravity-cli/antigravity-oauth-token",
            "$HOME_DIR/.gemini/antigravity-oauth-token",
        )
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

    fun submitOAuthCode(code: String) {
        val c = code.trim()
        if (c.isEmpty()) return
        val submitSec = System.currentTimeMillis() / 1000L - 2L
        Thread {
            runCatching {
                val p = oauthProcess
                p?.outputStream?.let { out ->
                    out.write((c + "\r").toByteArray())
                    out.flush()
                }
                main.post { initLog = "已提交授权码，正在等待凭据落盘…" }
                // 快速轮询 token 文件落盘，不等 PTY 慢慢进 TUI 或超时退出
                repeat(50) {
                    if (!ptyRunning || oauthProcess !== p) return@Thread
                    Thread.sleep(300L)
                    if (hasValidTokenOnDisk(submitSec)) {
                        ptyRunning = false
                        runCatching { p?.destroy() }
                        return@Thread
                    }
                }
            }.onFailure {
                main.post { initLog = "提交授权码失败：${it.message}" }
            }
        }.start()
    }

    fun importFoldAgyAuth() {
        Thread {
            main.post { initLog = "正在导入本机 FoldAgy 凭据…" }
            val src = "/data/local/tmp/fold_agy/home/.gemini/antigravity-cli/antigravity-oauth-token"
            val dstCli = "$HOME_DIR/.gemini/antigravity-cli/antigravity-oauth-token"
            val dstRoot = "$HOME_DIR/.gemini/antigravity-oauth-token"
            val srcState = "/data/local/tmp/fold_agy/home/.gemini/antigravity-cli/jetski_state.pbtxt"
            val dstState = "$HOME_DIR/.gemini/antigravity-cli/jetski_state.pbtxt"
            val cmd =
                "if [ ! -f ${shq(src)} ]; then echo NO_SRC; exit 0; fi; " +
                    "mkdir -p ${shq("$HOME_DIR/.gemini/antigravity-cli")} || { echo FAIL:cp; exit 1; }; " +
                    "cp -f ${shq(src)} ${shq(dstCli)} && " +
                    "cp -f ${shq(src)} ${shq(dstRoot)} && " +
                    "chmod 644 ${shq(dstCli)} ${shq(dstRoot)} || { echo FAIL:cp; exit 1; }; " +
                    "if [ -f ${shq(srcState)} ]; then cp -f ${shq(srcState)} ${shq(dstState)}; fi; " +
                    "echo OK"
            val p = execSu(cmd)
            val out = p.inputStream.bufferedReader().readText().trim()
            p.waitFor()
            if (out.contains("NO_SRC")) {
                main.post {
                    refreshRuntime()
                    initLog = "未找到本机 FoldAgy 凭据（NO_SRC）"
                }
                return@Thread
            }
            if (!out.contains("OK") || out.contains("FAIL:cp")) {
                main.post {
                    refreshRuntime()
                    initLog = "导入凭据失败（FAIL:cp）"
                }
                return@Thread
            }
            val tokenText = runCatching {
                val f = File(dstCli)
                if (f.canRead()) f.readText()
                else {
                    val rp = execSu("cat ${shq(dstCli)} 2>/dev/null")
                    rp.inputStream.bufferedReader().readText().also { rp.waitFor() }
                }
            }.getOrDefault("")
            val jsonOk = tokenText.isNotBlank() && runCatching { JSONObject(tokenText) }.isSuccess
            if (!jsonOk) {
                runCatching { execSu("rm -f ${shq(dstCli)} ${shq(dstRoot)}").waitFor() }
                main.post {
                    refreshRuntime()
                    initLog = "导入凭据失败：凭据 JSON 无效（FAIL:json）"
                }
                return@Thread
            }
            main.post {
                showMigrateWarning = true
                refreshRuntime()
                initLog = "已导入凭据（一次性迁移）"
            }
        }.start()
    }

    fun startOAuthLogin() {
        if (oauthInProgress) return
        oauthInProgress = true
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
                    runCatching { prevThread.join(500) }
                }
                main.post {
                    oauthUrl = ""
                    initLog = "正在通过内置 PTY 获取官方 Google 登录链接…"
                }
                val ptyFile = File(context.applicationInfo.nativeLibraryDir, "libagypty.so")
                if (!ptyFile.exists()) {
                    main.post { initLog = "PTY 组件缺失（libagypty.so 未安装），请重新安装应用" }
                    return@Thread
                }
                // 每次发起新登录前必须清除旧 active token，避免新登录复用旧凭证
                AccountVault.prepareForNewLogin()
                val ptyBin = ptyFile.absolutePath
                val p = execSu(
                    "mkdir -p $HOME_DIR && ${proxyEnvPrefix()}HOME=$HOME_DIR TERM=xterm-256color NO_BROWSER=true " +
                        "exec ${shq(ptyBin)} $NATIVE 2>&1",
                )
                oauthProcess = p
                ptyRunning = true
                val ansiRe = Regex("""\u001B\[[0-9;?]*[ -/]*[@-~]""")
                val urlRe = Regex("""https://accounts\.google\.com/o/oauth2/[^\s"'<>]+""")
                val accBuf = StringBuilder()
                var sentEnter = false
                val opened = java.util.concurrent.atomic.AtomicBoolean(false)
                val timedOut = java.util.concurrent.atomic.AtomicBoolean(false)
                var sawKeyringErr = false
                var readErr: Throwable? = null
                val timeoutThread = Thread {
                    try {
                        Thread.sleep(15_000L)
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
                        if (!sentEnter && (text.contains("Google OAuth") || text.contains("Sign in"))) {
                            sentEnter = true
                            runCatching {
                                p.outputStream.write("\r".toByteArray())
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
                val tokenObj = AccountVault.readActiveToken()
                if (tokenObj != null) {
                    val saved = AccountVault.syncActive(context, proxyUrl)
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
                    main.post {
                        refreshRuntime()
                        initLog = when {
                            timedOut.get() -> "授权失败：获取登录链接超时（15 秒），请重试"
                            readErr != null -> "授权失败：${readErr.message}"
                            opened.get() -> "授权失败：未检测到有效登录凭据，请重试"
                            else -> "授权失败：CLI 异常退出，未获取到登录链接"
                        }
                    }
                }
            } catch (t: Throwable) {
                main.post { initLog = "登录启动失败：${t.message}" }
            } finally {
                ptyRunning = false
                if (oauthThread === Thread.currentThread()) oauthThread = null
                main.post { oauthInProgress = false }
            }
        }
        oauthThread = worker
        worker.start()
    }

    fun toggleRecording(): String {
        return if (!AgyAccessibilityService.recording) {
            AgyAccessibilityService.startRecording()
            recordingFlow = true
            initLog = "开始录制操作：去其他 App 点一遍后回来点结束"
            ""
        } else {
            val cmd = AgyAccessibilityService.stopRecording()
            recordingFlow = false
            if (cmd.isNotEmpty()) {
                val title = "录制 ${clock.format(Date())}"
                savedFlows.add(0, title to cmd)
                saveFlows()
                initLog = "已保存录制脚本：$title"
            } else {
                initLog = "未录制到点击步骤"
            }
            cmd
        }
    }

    fun deleteSavedFlow(index: Int) {
        if (index !in savedFlows.indices) return
        savedFlows.removeAt(index)
        saveFlows()
    }

    private fun loadSavedFlows(raw: String?) {
        if (raw.isNullOrBlank()) return
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val t = o.optString("title")
                val c = o.optString("cmd")
                if (t.isNotEmpty() && c.isNotEmpty()) savedFlows.add(t to c)
            }
        }
    }

    private fun saveFlows() {
        val arr = JSONArray()
        savedFlows.forEach { (t, c) -> arr.put(JSONObject().put("title", t).put("cmd", c)) }
        context.getSharedPreferences("agy", 0).edit().putString("saved_flows", arr.toString()).apply()
    }

    fun nextWorkspace() {
        workIndex = (workIndex + 1) % workspaces.size
        current()?.workspace = workIndex
        acpSessions.clear()
        client?.stop(); client = null
        acpState = "未连接"
        save()
    }

    fun toggleSplitMode() {
        splitMode = !splitMode
        context.getSharedPreferences("agy", 0).edit().putBoolean("split_mode", splitMode).apply()
        acpSessions.clear()
        client?.stop(); client = null
        acpState = "未连接"
    }

    fun toggleVirtualDisplayMode() {
        virtualDisplayMode = !virtualDisplayMode
        context.getSharedPreferences("agy", 0).edit().putBoolean("virtual_display_mode", virtualDisplayMode).apply()
        if (virtualDisplayMode) {
            virtualDisplayId = VirtualDisplayManager.ensureStarted(context)
            if (virtualDisplayId <= 0) {
                virtualDisplayMode = false
                context.getSharedPreferences("agy", 0).edit().putBoolean("virtual_display_mode", false).apply()
            }
        } else {
            VirtualDisplayManager.stop()
            virtualDisplayId = -1
            virtualDisplayPaused = false
        }
    }

    fun toggleVirtualDisplayPause() {
        virtualDisplayPaused = !virtualDisplayPaused
        VirtualDisplayManager.setPaused(virtualDisplayPaused)
    }

    fun addMemory(text: String) {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return
        memories = listOf(MemoryItem(UUID.randomUUID().toString(), cleaned)) + memories
        MemoryStore.save(context, memories)
    }

    fun removeMemory(id: String) {
        memories = memories.filterNot { it.id == id }
        MemoryStore.save(context, memories)
    }

    fun addWorkspace(label: String, host: String) {
        val cleanLabel = label.trim()
        val cleanHost = host.trim()
        if (cleanLabel.isEmpty() || cleanHost.isEmpty()) return
        if (workspaces.none { it.host == cleanHost }) {
            workspaces.add(Workspace(cleanLabel, cleanHost))
            saveCustomWorkspaces()
        }
        workIndex = workspaces.indexOfFirst { it.host == cleanHost }.coerceAtLeast(0)
        current()?.workspace = workIndex
        acpSessions.clear()
        client?.stop(); client = null
        acpState = "未连接"
        save()
    }

    private fun loadCustomWorkspaces(raw: String?) {
        if (raw.isNullOrBlank()) return
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val label = o.optString("label").trim()
                val host = o.optString("host").trim()
                if (label.isNotEmpty() && host.isNotEmpty() && workspaces.none { it.host == host }) {
                    workspaces.add(Workspace(label, host))
                }
            }
        }
    }

    private fun saveCustomWorkspaces() {
        val arr = JSONArray()
        workspaces.drop(4).forEach { w ->
            arr.put(JSONObject().put("label", w.label).put("host", w.host))
        }
        context.getSharedPreferences("agy", 0).edit().putString("custom_workspaces", arr.toString()).apply()
    }

    private fun execSu(cmd: String): Process {
        var last: java.io.IOException? = null
        for (path in SU_CANDIDATES) {
            try {
                return ProcessBuilder(path, "-c", cmd).redirectErrorStream(true).start()
            } catch (e: java.io.IOException) {
                last = e
            }
        }
        throw last ?: java.io.IOException("找不到可执行的 su")
    }

    // ---------- 多账号 ----------

    val accounts = mutableStateListOf<String>()
    var account by mutableStateOf("default")
        private set

    // ---------- CLI 配置同步 ----------

    private fun proxyEnvPrefix(): String {
        val p = proxyUrl.trim()
        if (p.isEmpty()) return ""
        val q = shq(p)
        return "HTTPS_PROXY=$q HTTP_PROXY=$q ALL_PROXY=$q https_proxy=$q http_proxy=$q all_proxy=$q "
    }

    private fun loadCliSettingsFromPrefs(prefs: android.content.SharedPreferences) {
        if (prefs.contains("tool_permission")) {
            toolPermission = prefs.getString("tool_permission", "request-review") ?: "request-review"
            autoApprove = (toolPermission == "always-proceed")
        } else {
            toolPermission = if (autoApprove) "always-proceed" else "request-review"
        }
        agentMode = prefs.getString("agent_mode", "auto") ?: "auto"
        selectedAgent = prefs.getString("selected_agent", "") ?: ""
        projectId = prefs.getString("project_id", "") ?: ""
        remoteAgentEnabled = prefs.getBoolean("remote_agent_enabled", false)
        enableTerminalSandbox = prefs.getBoolean("enable_terminal_sandbox", false)
        allowNonWorkspaceAccess = prefs.getBoolean("allow_non_workspace_access", false)
        proxyUrl = prefs.getString("proxy_url", "") ?: ""
        orchestratorPlanner = prefs.getString("orchestrator_planner", "") ?: ""
        orchestratorExecutor = prefs.getString("orchestrator_executor", "") ?: ""
    }

    fun updateCliSettings(
        toolPermission: String = this.toolPermission,
        agentMode: String = this.agentMode,
        selectedAgent: String = this.selectedAgent,
        projectId: String = this.projectId,
        remoteAgentEnabled: Boolean = this.remoteAgentEnabled,
        enableTerminalSandbox: Boolean = this.enableTerminalSandbox,
        allowNonWorkspaceAccess: Boolean = this.allowNonWorkspaceAccess,
        proxyUrl: String = this.proxyUrl,
        orchestratorPlanner: String = this.orchestratorPlanner,
        orchestratorExecutor: String = this.orchestratorExecutor,
    ) {
        this.toolPermission = toolPermission
        this.agentMode = agentMode
        this.selectedAgent = selectedAgent.trim()
        this.projectId = projectId.trim()
        this.remoteAgentEnabled = remoteAgentEnabled
        this.enableTerminalSandbox = enableTerminalSandbox
        this.allowNonWorkspaceAccess = allowNonWorkspaceAccess
        this.proxyUrl = proxyUrl.trim()
        this.orchestratorPlanner = orchestratorPlanner.trim()
        this.orchestratorExecutor = orchestratorExecutor.trim()
        this.autoApprove = (toolPermission == "always-proceed")
        current()?.let { it.auto = this.autoApprove }

        context.getSharedPreferences("agy", 0).edit()
            .putString("tool_permission", this.toolPermission)
            .putString("agent_mode", this.agentMode)
            .putString("selected_agent", this.selectedAgent)
            .putString("project_id", this.projectId)
            .putBoolean("remote_agent_enabled", this.remoteAgentEnabled)
            .putBoolean("enable_terminal_sandbox", this.enableTerminalSandbox)
            .putBoolean("allow_non_workspace_access", this.allowNonWorkspaceAccess)
            .putString("proxy_url", this.proxyUrl)
            .putString("orchestrator_planner", this.orchestratorPlanner)
            .putString("orchestrator_executor", this.orchestratorExecutor)
            .apply()
        save()
        syncCliSettingsToDisk()
    }

    private fun syncCliSettingsToDisk() {
        val disabled = context.getSharedPreferences("agy", 0)
            .getStringSet("disabled_skills", emptySet())?.toList().orEmpty()
        val tp = toolPermission
        val am = agentMode
        val ag = selectedAgent
        val pj = projectId
        val ra = remoteAgentEnabled
        val sandbox = enableTerminalSandbox
        val nonWs = allowNonWorkspaceAccess
        val planner = orchestratorPlanner
        val executor = orchestratorExecutor
        Thread {
            runCatching {
                val settingsPath = "$HOME_DIR/.gemini/antigravity-cli/settings.json"
                val existing = runCatching {
                    val p = execSu("cat ${shq(settingsPath)} 2>/dev/null")
                    p.inputStream.bufferedReader().readText().also { p.waitFor() }
                }.getOrDefault("")
                val root = runCatching {
                    if (existing.trim().startsWith("{")) JSONObject(existing) else JSONObject()
                }.getOrDefault(JSONObject())
                root.put("toolPermission", tp)
                root.put("agentMode", am)
                if (ag.isNotEmpty()) root.put("agent", ag) else root.remove("agent")
                if (pj.isNotEmpty()) root.put("project", pj) else root.remove("project")
                root.put("remoteAgent", ra)
                root.put("enableTerminalSandbox", sandbox)
                root.put("allowNonWorkspaceAccess", nonWs)
                if (planner.isNotEmpty() || executor.isNotEmpty()) {
                    val orch = root.optJSONObject("orchestrator") ?: JSONObject()
                    if (planner.isNotEmpty()) orch.put("planner", planner) else orch.remove("planner")
                    if (executor.isNotEmpty()) orch.put("executor", executor) else orch.remove("executor")
                    root.put("orchestrator", orch)
                }
                val disabledArr = JSONArray()
                disabled.sorted().forEach { disabledArr.put(it) }
                root.put("disabledSkills", disabledArr)

                val tmp = File(context.cacheDir, "agy-settings.json")
                tmp.writeText(root.toString(2))
                execSu(
                    "mkdir -p ${shq("$HOME_DIR/.gemini/antigravity-cli")} && " +
                        "cp ${shq(tmp.absolutePath)} ${shq(settingsPath)} && chmod 644 ${shq(settingsPath)}",
                ).waitFor()
            }
        }.start()
    }

    // ---------- 定时任务 ----------

    private fun loadCronTasks() {
        cronTasks = CronScheduler.loadTasksFromDisk(context)
    }

    private fun saveCronTasks() {
        CronScheduler.saveTasksToDisk(context, cronTasks)
    }

    fun addCronTask(schedule: String, prompt: String) {
        val s = schedule.trim()
        val p = prompt.trim()
        if (s.isEmpty() || p.isEmpty()) return
        val task = CronTask(UUID.randomUUID().toString(), s, p, true)
        cronTasks = cronTasks + task
        saveCronTasks()
        CronScheduler.schedule(context, task)
    }

    fun removeCronTask(id: String) {
        cronTasks = cronTasks.filterNot { it.id == id }
        saveCronTasks()
        CronScheduler.cancel(context, id)
    }

    // ---------- 扩展 ----------

    fun refreshExtras() {
        Thread {
            val mcp = mcpList()
            val plugins = pluginList()
            val skills = scanSkills()
            main.post {
                mcpServers.clear()
                mcpServers.addAll(mcp)
                mcpCount = if (mcp.isEmpty()) "未配置" else mcp.size.toString() + " 个"
                pluginCount = if (plugins.isEmpty()) "未安装" else plugins.size.toString() + " 个"
                skillList = skills
            }
        }.start()
    }

    private fun disabledSkillsDir(): File = File(context.filesDir, "skills-disabled")

    private fun scanSkills(): List<Pair<String, Boolean>> {
        val builtinDir = "$HOME_DIR/.gemini/antigravity-cli/builtin/skills"
        val disabledDir = disabledSkillsDir().absolutePath
        val enabledOut = runCatching {
            val p = execSu("ls -1 ${shq(builtinDir)} 2>/dev/null")
            p.inputStream.bufferedReader().readText().also { p.waitFor() }
        }.getOrDefault("")
        val disabledOut = runCatching {
            val p = execSu("ls -1 ${shq(disabledDir)} 2>/dev/null")
            p.inputStream.bufferedReader().readText().also { p.waitFor() }
        }.getOrDefault("")
        val map = LinkedHashMap<String, Boolean>()
        disabledOut.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith(".") }
            .forEach { map[it] = false }
        enabledOut.lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith(".") }
            .forEach { map[it] = true }
        return map.entries.sortedBy { it.key }.map { it.key to it.value }
    }

    fun toggleSkill(name: String) {
        val cleanName = name.trim()
        if (cleanName.isEmpty() || cleanName.contains('/') || cleanName.contains("..")) return
        val currentlyEnabled = skillList.firstOrNull { it.first == cleanName }?.second ?: true
        val builtinPath = "$HOME_DIR/.gemini/antigravity-cli/builtin/skills/$cleanName"
        val disabledDir = disabledSkillsDir().absolutePath
        val disabledPath = "$disabledDir/$cleanName"
        Thread {
            val cmd = if (currentlyEnabled) {
                "mkdir -p ${shq(disabledDir)} && mv ${shq(builtinPath)} ${shq(disabledPath)}"
            } else {
                "mkdir -p ${shq("$HOME_DIR/.gemini/antigravity-cli/builtin/skills")} && mv ${shq(disabledPath)} ${shq(builtinPath)}"
            }
            val moveCode = runCatching { execSu(cmd).waitFor() }.getOrDefault(-1)
            val refreshed = scanSkills()
            main.post {
                skillList = refreshed
                if (moveCode != 0) {
                    initLog = "技能 $cleanName 切换失败"
                    return@post
                }
                acpState = "重连中…"
                initLog = "技能 $cleanName 已切换，正在重连 ACP…"
            }
            if (moveCode != 0) return@Thread

            val oldClient = client
            val binDir = PhoneCtlInstaller.ensureInstalled(context)
            val bridgeEnv = PhoneBridgeServer.bridgeEnvPath.ifEmpty { File(context.filesDir, "bridge.env").absolutePath }
            val tmpDir = PhoneCtlInstaller.tmpDir(context)
            val acpCmd = "mkdir -p $HOME_DIR ${shq(tmpDir)}; " +
                proxyEnvPrefix() +
                "HOME=$HOME_DIR " +
                "AGY_BRIDGE_ENV=${shq(bridgeEnv)} " +
                "AGY_TMP_DIR=${shq(tmpDir)} " +
                "AGY_LAUNCH_MODE=${if (splitMode) "SPLIT" else "FULL"} " +
                "PATH=${shq(binDir)}:/system/bin:/system/xbin:/vendor/bin " +
                "exec $NATIVE acp"
            val nextClient = AcpClient(
                onServer = { onServerMessage(it) },
                onExit = { msg ->
                    if (msg.contains("keyringAuth: failed to load stored token")) {
                        Thread { repairTokenIfNeeded() }.start()
                    }
                    main.post { acpState = msg }
                },
            )
            val started = nextClient.start(acpCmd)
            if (!started) {
                main.post {
                    acpState = if (oldClient?.alive() == true) "已连接" else "未连接"
                    initLog = "重连失败，技能未生效"
                }
                return@Thread
            }
            val initParams = JSONObject()
                .put("protocolVersion", 1)
                .put("clientInfo", JSONObject().put("name", "agyapp").put("version", "1.0"))
            val prevClient = client
            client = nextClient
            val initResp = rpc("initialize", initParams, 15000)
            if (initResp == null || initResp.has("error")) {
                nextClient.stop()
                client = prevClient
                main.post {
                    acpState = if (prevClient?.alive() == true) "已连接" else "未连接"
                    initLog = "重连失败，技能未生效"
                }
                return@Thread
            }
            prevClient?.stop()
            acpSessions.clear()
            main.post {
                acpState = "已连接"
                initLog = "技能 $cleanName 已生效并重连"
            }
        }.start()
    }

    fun mcpList(): List<String> = runCli("mcp list")
        .lines().map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("No MCP") && !it.startsWith("ERROR") }

    fun mcpAdd(name: String, url: String) {
        Thread { runCli("mcp add " + shq(name) + " " + shq(url)); main.post { initLog = "已添加 MCP：" + name } }.start()
    }

    fun mcpRemove(name: String) {
        Thread { runCli("mcp remove " + shq(name)); main.post { initLog = "已移除 MCP：" + name } }.start()
    }

    fun pluginList(): List<String> = runCli("plugin list")
        .lines().map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("No plugins") && !it.startsWith("ERROR") }

    fun pluginAction(action: String, name: String): Pair<Boolean, String> {
        val clean = name.trim()
        if (clean.isEmpty()) return false to "插件名不能为空"
        val (code, out) = runCliWithCode("plugin $action ${shq(clean)}")
        val msg = out.lines()
            .filterNot { it.startsWith("ERROR: logging before google.Init") }
            .joinToString("\n")
            .trim()
        return (code == 0) to (if (code == 0) msg.ifBlank { "操作成功" } else msg.ifBlank { "退出码 $code" }.take(200))
    }

    fun agentsList(): List<Pair<String, String>> {
        val raw = runCli("agents")
        return raw.lines()
            .map { it.trim() }
            .filter {
                it.isNotEmpty() &&
                    !it.startsWith("ERROR:") &&
                    !it.startsWith("Available") &&
                    !it.startsWith("No agents")
            }
            .map { line ->
                val parts = line.split(Regex("\\s{2,}|\\s+-\\s+|:"), limit = 2)
                if (parts.size == 2) parts[0].trim() to parts[1].trim() else line to ""
            }
    }

    fun changelogText(): String {
        val (code, out) = runCliWithCode("changelog")
        val lines = out.lines()
            .filterNot { it.startsWith("ERROR: logging before google.Init") }
            .take(500)
        val text = lines.joinToString("\n").trim()
        return if (code == 0 && text.isNotEmpty()) text else "读取更新日志失败：${text.ifBlank { "退出码 $code" }.take(200)}"
    }

    fun runCliInstall(): Pair<Boolean, String> {
        val (code, out) = runCliWithCode("install")
        val text = out.lines()
            .filterNot { it.startsWith("ERROR: logging before google.Init") }
            .joinToString("\n")
            .trim()
        return (code == 0) to (text.ifBlank { if (code == 0) "初始化完成" else "退出码 $code" }.take(400))
    }

    fun refreshServerSessionCount() {
        Thread {
            val out = runCli("conversations list")
            val count = out.lines()
                .map { it.trim() }
                .count {
                    it.isNotEmpty() &&
                        !it.startsWith("ERROR:") &&
                        !it.startsWith("ID") &&
                        !it.startsWith("No ") &&
                        !it.startsWith("Total") &&
                        !it.startsWith("---")
                }
            main.post { serverSessionCount = count }
        }.start()
    }

    /** 服务端会话：调用 agy conversations clean 清理并刷新数量。 */
    fun cleanServerSessions() {
        Thread {
            val (code, out) = runCliWithCode("conversations clean")
            val msg = out.lines()
                .filterNot { it.startsWith("ERROR: logging before google.Init") }
                .joinToString(" ")
                .trim()
            main.post {
                initLog = if (code == 0) {
                    msg.ifBlank { "已清理服务端会话" }.take(120)
                } else {
                    "清理失败：${msg.ifBlank { "退出码 $code" }.take(120)}"
                }
            }
            refreshServerSessionCount()
        }.start()
    }

    /** 压缩当前会话上下文（ACP 的 /compact 斜杠命令）。 */
    fun compactCurrent() {
        val s = current() ?: return
        if (runs.containsKey(s.id)) return
        send("/compact")
    }

    private fun runCliWithCode(args: String): Pair<Int, String> = runCatching {
        val p = execSu("${proxyEnvPrefix()}HOME=$HOME_DIR PATH=/system/bin exec $NATIVE " + args)
        val out = p.inputStream.bufferedReader().readText()
        val code = p.waitFor()
        code to out
    }.getOrElse { e -> -1 to (e.message ?: "执行异常") }

    private fun runCli(args: String): String = runCliWithCode(args).second

    fun refreshAccounts() {
        Thread {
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

    /** 把当前凭据同步保存到账号仓库。 */
    fun saveAsAccount(name: String) {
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
    fun switchAccount(idOrName: String) {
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
            }
        }.start()
    }

    /** 删除已保存账号；若删的是当前账号，authReady 变为 false。 */
    fun removeAccount(id: String) {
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
    fun ensureWorkspaceDocs(host: String) {
        runCatching {
            val doc = File(context.cacheDir, "AGENTS.md")
            if (!doc.exists()) doc.writeText(AGENTS_MD)
            execSu("test -f " + shq(host + "/AGENTS.md") + " || cp " + shq(doc.absolutePath) + " " + shq(host + "/AGENTS.md"))
                .waitFor()
        }
    }

    private companion object {
        /** 官方 android_arm64 构建（bionic，可直接在 Android 跑，不需要 chroot）。 */
        const val NATIVE = "/data/local/tmp/agy/bin/antigravity"
        const val HOME_DIR = "/data/local/tmp/agy/home"
        const val MANIFEST =
            "https://antigravity-cli-auto-updater-974169037036.us-central1.run.app/manifests/android_arm64.json"
        val SU_CANDIDATES = listOf("/system/bin/su", "/debug_ramdisk/su", "/system/xbin/su", "su")
        fun shq(s: String) = "'" + s.replace("'", "'\\''") + "'"

        /** 通过 ACP 追加的系统提示：安全红线 + 手机操作规范。 */
        val SYSTEM_APPEND = """
你运行在一台 Android 手机上，可以执行 shell 命令。
- 操作手机界面：先 `uiautomator dump /sdcard/ui.xml` 看结构，再 `input tap X Y` / `input swipe` / `input text`。
- 看屏幕：`screencap -p /sdcard/s.png` 再用 view_file 查看图片。
- 启动应用：`am start -n 包名/Activity`；枚举：`pm list packages`。
- 安全红线：涉及银行、支付、收银台、付款码、转账、验证码的界面，只观察不操作，不输入不截图外传。
- 删改文件前先说明影响；只做被要求的事。
""".trimIndent()

        /** 命中这些词的界面/命令一律不执行：银行、支付、收银台、付款码。 */
        val BLOCKED = listOf(
            "收银台", "付款码", "支付", "转账", "银行", "余额宝", "花呗", "白条",
            "com.icbc", "com.ccb", "com.abchina", "com.bankcomm", "com.cmbchina",
            "com.eg.android.AlipayGphone", "com.unionpay", "com.tencent.mm.plugin.wallet",
        )

        val AGENTS_MD = """
# 工作区约定

- 先读 README / docs 再动手；改动前说明计划，改完说明改了哪些文件。
- 只做被要求的事，不要顺手重构无关代码。
- 命令在手机上直接执行（Android shell / toybox），没有 bash 就用 sh。

## 操作这台手机（优先使用内置 `phone-ctl` 控机工具）

- 打开应用（按桌面中文名或包名，宽屏自动分屏到右半屏）：`phone-ctl open <应用名或包名>`
- 查看当前画面与带编号控件：`phone-ctl screen`（常规文字页直接按 `UI_NODES` 编号操作，无需看图）
- 多步本地连招：`phone-ctl flow "open:应用名 -> click:按钮 -> send:消息内容"`
- 按文字查找并点击：`phone-ctl find-click [--back|--scroll] <文字>`
- 单步操作：`phone-ctl click <编号>` / `phone-ctl type <编号> <中文>` / `phone-ctl send <编号> <中文>` / `phone-ctl send-any <中文>` / `phone-ctl tap <x> <y>` / `phone-ctl swipe <x1> <y1> <x2> <y2>` / `phone-ctl key <BACK|HOME|ENTER>`
- 系统直达：`phone-ctl goto url <网址>` / `phone-ctl goto alarm <时> <分> [标签]` / `phone-ctl goto settings <wifi|bt|display|sound|battery|apps|accessibility>`
- 纯图标/图片看不清时：`phone-ctl look "<要找的目标>"`（或用 read_file 查看 `PATH=...` 标号截图）
- 敏感操作确认：`phone-ctl ask "<说明>"`（收到 `APPROVED` 再执行）

## 安全红线（必须遵守）

- 涉及银行、支付、收银台、付款码、转账、验证码的界面：只看不动，禁止点击、输入、截图外传。
- 删除、覆盖文件前先说明影响。
""".trimIndent()
    }
}
