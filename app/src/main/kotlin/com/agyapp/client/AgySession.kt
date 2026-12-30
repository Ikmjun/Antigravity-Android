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
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

enum class Role { User, Agent }

enum class RunStatus { RUNNING, FINISHED, CANCELLED, FAILED }

@Immutable
data class ToolCall(
    val name: String,
    val detail: String,
    val output: String = "",
    val running: Boolean = true,
    val failed: Boolean = false,
    val expanded: Boolean = false,
    val imagePath: String? = null,
    val planItems: List<TaskItem>? = null,
)

@Immutable
data class Attachment(
    val uri: Uri,
    val name: String,
    val sizeBytes: Long,
    val mime: String,
    val isImage: Boolean,
)

@Immutable
data class TurnFileAttachment(
    val name: String,
    val sizeBytes: Long,
    val mime: String,
    val path: String,
)

/** 一个 Turn 内按到达顺序排列的块：文字段 / 指向 turn.tools 的工具卡。 */
@Immutable
sealed interface TurnBlock {
    @Immutable
    data class Text(val text: String) : TurnBlock
    @Immutable
    data class ToolRef(val index: Int) : TurnBlock
}

/** 追加一段助手正文：与上一个块都是 Text 时合并，否则新开一段。 */
internal fun appendTextBlock(blocks: MutableList<TurnBlock>, text: String) {
    if (text.isEmpty()) return
    val last = blocks.lastOrNull()
    if (last is TurnBlock.Text) {
        blocks[blocks.size - 1] = TurnBlock.Text(last.text + text)
    } else {
        blocks.add(TurnBlock.Text(text))
    }
}

/** 登记一个新工具块；同一工具下标只登记一次。 */
internal fun addToolRef(blocks: MutableList<TurnBlock>, index: Int) {
    if (index < 0) return
    if (blocks.any { it is TurnBlock.ToolRef && it.index == index }) return
    blocks.add(TurnBlock.ToolRef(index))
}

/** 落盘/上屏前对块内文本做同样的流式裁剪。 */
internal fun clampTurnBlocks(blocks: List<TurnBlock>): List<TurnBlock> = blocks.map { b ->
    when (b) {
        is TurnBlock.Text -> TurnBlock.Text(clampStreamText(b.text))
        is TurnBlock.ToolRef -> b
    }
}

@Immutable
data class Turn(
    val role: Role,
    val text: String,
    val meta: String,
    val imagePath: String? = null,
    val imagePaths: List<String> = emptyList(),
    val files: List<TurnFileAttachment> = emptyList(),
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
    /** 稳定 id：列表 key 和「跳到某条消息」都靠它，删除中间消息后其它项不会一起重建。 */
    val id: String = "",
    /** 本回合内按到达顺序排列的块；空表示旧数据/旧路径，按「思考→全部工具→全文」渲染。 */
    val blocks: List<TurnBlock> = emptyList(),
    /** 产生这条消息的后端 id（跨后端同步标注来源用；空串兼容旧数据）。 */
    val backendId: String = "",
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
    /** 非 ACP 来源（如本机 MCP 工具审批）的决策回调：true=允许，false=拒绝。 */
    val onDecision: ((Boolean) -> Unit)? = null,
)

internal val ALLOW_OPTION_IDS = setOf("allow", "allow_once", "allow_always")
internal val DENY_OPTION_IDS = setOf("deny", "reject", "reject_once", "cancel")

internal fun isAllowOption(optionId: String): Boolean = optionId in ALLOW_OPTION_IDS
internal fun isDenyOption(optionId: String): Boolean = optionId in DENY_OPTION_IDS

/** 一次进行中的 run：会话 + 回合下标 + 累计正文 + 工具 id 映射 + 快照与重试上下文。 */
internal class RunCtx(
    val sessionId: String,
    var index: Int,
    val prompt: String = "",
    @Volatile var imageFiles: List<Pair<String, String>> = emptyList(),
    val retried: Boolean = false,
    val startedAt: Long = System.currentTimeMillis(),
) {
    /** 本轮对应的助手 Turn.id：Turn 列表位置会随删除变化，回填时按 id 定位（#106/#123）。 */
    @Volatile var turnId: String = ""
    /** 本轮归属的后端 id（在发请求时固定，避免中途切后端串标）。 */
    @Volatile var backendId: String = ""
    /** 请求是否已实际发给后端（仅已发送时才推进 backendCursor）。 */
    @Volatile var promptSent: Boolean = false
    /** 本轮注入的跨后端历史轮数（>0 时用于 meta 提示）。 */
    @Volatile var handoffSynced: Int = 0
    val acc = StringBuilder()
    val thoughtAcc = StringBuilder()
    /** 上次刷新到 UI 时两个缓冲区的长度：没变就不再 toString()，避免大文本重复拷贝。 */
    @Volatile var lastFlushLen: Int = 0
    @Volatile var lastFlushThoughtLen: Int = 0
    /** #10 首块是否已经刷新过（首块立即上屏，不等节流周期）；上次刷新时刻用于补足间隔。 */
    @Volatile var firstFlushDone: Boolean = false
    @Volatile var lastFlushAt: Long = 0L
    val toolIds = HashMap<String, Int>()
    val planCalls = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    /** 按到达顺序记录正文段与工具卡引用（受 synchronized(ctx) 保护）。 */
    val blocks = ArrayList<TurnBlock>()
    @Volatile var snapshotRef: String = ""
    @Volatile var snapshotHost: String = ""
    @Volatile var untrackedBefore: Set<String> = emptySet()
    @Volatile var cancelRequested: Boolean = false
    /** 本轮是否收到过服务端事件（session/update 或审批请求）：空闲看门狗选文案用。 */
    @Volatile var hadEvent: Boolean = false
    /** 上一次收到服务端事件的时刻（elapsedRealtime）：空闲看门狗按它判断「多久没有新输出」。 */
    @Volatile var lastEventAt: Long = 0L
    /** 当前进行中的 HTTP 连接：取消时立即断开。 */
    @Volatile var activeConn: HttpURLConnection? = null
}

/**
 * 会话与执行分离；执行走 ACP 常驻进程。
 * 多个会话可以各跑各的（一个 agy acp 进程承载多个 session）。
 */
private val titleWsRe = Regex("""[\r\n\t]+""")
private val titlePunctRe = Regex("""[，。！？、；：""''（）()【】\[\]{}<>《》.,!?;:"'`~@#$%^&*_+=|\\/\-]+""")
private val titleSpaceRe = Regex("""\s+""")

class AgySession(internal val context: Context) {

    /** 内置工作区（seed）：不可删除，判断用 host 比而不是下标（seed 条数以后可能变）。 */
    private val builtinWorkspaces: List<Workspace> =
        DefaultWorkspaces.seed(context).map { (label, path) -> Workspace(label, path) }
    internal val builtinHosts: Set<String> = builtinWorkspaces.map { it.host }.toSet()

    val workspaces = mutableStateListOf<Workspace>().apply { addAll(builtinWorkspaces) }

    internal val store = SessionStore(File(context.filesDir, "sessions.json"))
    val sessions = mutableStateListOf<Session>()
    var currentId by mutableStateOf<String?>(null)
        internal set

    /** 会话是否已从磁盘恢复完成：首帧靠它区分「还在加载」和「真的没有会话」。 */
    var sessionsLoaded by mutableStateOf(false)
        internal set

    /** 冷启动首屏会话已滚到底并画好：系统启动遮罩保持到这一刻再退场，避免露出「正在恢复会话…」。 */
    var startupChatReady by mutableStateOf(false)
        internal set

    val turns = mutableStateListOf<Turn>()

    var autoApprove by mutableStateOf(true)
    var workIndex by mutableStateOf(0)
    var quota by mutableStateOf("")
    var quotaDetail by mutableStateOf(QuotaDetail())
    /** 额度拿不到时的原因（如 Claude 未用订阅登录），面板里展示给用户 */
    var backendQuotaNote by mutableStateOf("")
    var version by mutableStateOf("")
    var runtimeReady by mutableStateOf(File(NATIVE).exists())
        internal set
    var suReady by mutableStateOf(File("/system/bin/su").exists())
        internal set
    var a11yReady by mutableStateOf(AgyAccessibilityService.isReady())
        internal set
    var bridgePort by mutableStateOf(PhoneBridgeServer.activePort)
        internal set
    var splitMode by mutableStateOf(true)
        internal set
    var superIslandEnabled by mutableStateOf(true)
        internal set
    var virtualDisplayMode by mutableStateOf(false)
    var virtualDisplayStarting by mutableStateOf(false)
        internal set
    var virtualDisplayId by mutableStateOf(-1)
        internal set
    var virtualDisplayPaused by mutableStateOf(false)
        internal set
    var initializing by mutableStateOf(false)
        internal set
    var downloadProgress by mutableStateOf<Float?>(null)
        internal set
    internal var updateChecking by mutableStateOf(false)
    internal var runtimeUpdateResult by mutableStateOf<RuntimeUpdateResult?>(null)
    var initLog by mutableStateOf("")
        internal set
    var oauthUrl by mutableStateOf("")
        internal set
    var oauthInProgress by mutableStateOf(false)

    /** 已提交授权码、正在等凭据落盘。UI 用它显示转圈并阻止重复提交。 */
    var oauthSubmitting by mutableStateOf(false)

    /** 提交授权码后的结果提示；成功为 "登录成功"，失败为具体原因。空串表示暂无。 */
    var oauthResult by mutableStateOf("")
        internal set
    internal var oauthProcess: Process? = null
    internal var oauthThread: Thread? = null
    @Volatile internal var ptyRunning = false
    @Volatile internal var pendingPrevAccountId: String? = null
    var model by mutableStateOf("gemini-4-neon-medium")
        internal set
    /** 当前 AI 后端 id（见 Backends.kt）：agy 是默认；其它 ACP CLI 用同一套链路。 */
    var backendId by mutableStateOf(Backends.DEFAULT_ID)
        internal set
    /** OpenAI 兼容后端下当前选中的模型提供商（供主页顶栏胶囊与模型选择器展示图标与全量模型）。 */
    var activeProviderInfo by mutableStateOf<ProviderDef?>(null)
        internal set
    val models = mutableStateListOf<String>()
    val modelDisplayNames = androidx.compose.runtime.mutableStateMapOf<String, String>()
    var pendingPerm by mutableStateOf<PermRequest?>(null)
        internal set
    val mcpServers = mutableStateListOf<String>()
    var mcpCount by mutableStateOf("")
        internal set
    var pluginCount by mutableStateOf("")
        internal set
    var acpState by mutableStateOf("未连接")
        internal set
    var contextUsed by mutableStateOf(0)
        internal set
    var contextLimit by mutableStateOf(1_000_000)
        internal set
    var authReady by mutableStateOf(false)

    /** 凭证状态：区分「有效 / 已过期 / 损坏 / 未登录」，用于界面给出准确提示。 */
    internal var credentialState by mutableStateOf(CredentialState.Missing)

    /** 该凭证对应的邮箱（提示里点名用）。 */
    var credentialEmail by mutableStateOf("")

    /** 用户关掉「过期提示」后不再打扰（本次运行内）。 */
    var credentialNoticeDismissed by mutableStateOf(false)

    /** 是否显示「凭证已过期」弹窗。 */
    var showCredentialNotice by mutableStateOf(false)
        internal set
    val savedAccounts = mutableStateListOf<SavedAccount>()
    var activeAccountId by mutableStateOf<String?>(null)
        internal set
    var themeMode by mutableStateOf(0) // 0=跟随系统, 1=深色, 2=浅色
        internal set
    var fontScale by mutableStateOf(1.0f)
        internal set
    var recordingFlow by mutableStateOf(false)
        internal set
    val savedFlows = mutableStateListOf<Pair<String, String>>()

    // CLI settings.json 同步配置
    var toolPermission by mutableStateOf("request-review")
    var agentMode by mutableStateOf("auto")
    var projectId by mutableStateOf("")
    var remoteAgentEnabled by mutableStateOf(false)
    var enableTerminalSandbox by mutableStateOf(false)
    var allowNonWorkspaceAccess by mutableStateOf(false)
    var proxyUrl by mutableStateOf("")
    var orchestratorPlanner by mutableStateOf("")
    var orchestratorExecutor by mutableStateOf("")
    var serverSessionCount by mutableStateOf<Int?>(null)
    var vdispShowEvent by mutableStateOf(0)

    fun setSuperIsland(enabled: Boolean) {
        superIslandEnabled = enabled
        context.getSharedPreferences("agy", 0).edit().putBoolean("super_island_enabled", enabled).apply()
        if (!enabled) {
            RunService.cancelIsland(context)
        }
    }

    fun requestShowVdisp() {
        main.post {
            virtualDisplayMode = true
            vdispShowEvent += 1
        }
    }

    // Skills 与长期记忆
    var skillList by mutableStateOf<List<Pair<String, Boolean>>>(emptyList())
    /** 记忆整份 Markdown 文本（唯一真实来源在 MEMORY.md，这里只是 UI 用的副本） */
    var memoryText by mutableStateOf("")
    /** 核心区字数（UI 展示） */
    var memoryCoreChars by mutableStateOf(0)
    /** 整份字数 */
    var memoryTotalChars by mutableStateOf(0)
    /** 是否启用记忆注入 */
    var memoryEnabled by mutableStateOf(true)
    /** 注入字数预算 */
    var memoryBudget by mutableStateOf(MemoryStore.DEFAULT_BUDGET_CHARS)
    /** 记忆条数（按核心区里的 "- " 行估算，用于列表展示） */
    var memories by mutableStateOf<List<MemoryItem>>(emptyList())

    /** UI 副标题用：核心区多少字 */
    val coreCharsLabel: String get() = "（核心 ${memoryCoreChars}）"
    var personas by mutableStateOf<List<Persona>>(emptyList())
    var activePersonaId by mutableStateOf("default")

    /** 每个会话是否正在跑（抽屉里显示）。 */
    val runningSessions = mutableStateListOf<String>()

    val work: Workspace get() = workspaces.getOrElse(workIndex) { workspaces[0] }
    val running: Boolean get() = currentId != null && runningSessions.contains(currentId)
    val isPaused: Boolean get() = !running && turns.lastOrNull()?.status == RunStatus.CANCELLED

    internal var client: AcpClient? = null
    // #120 这些 map/set 会被 ACP 读线程与主线程同时访问，改用并发容器
    internal val acpSessions = java.util.concurrent.ConcurrentHashMap<String, String>()   // 我们的会话 id -> ACP session id
    /** 定时任务运行中的会话 → 该任务的能力边界（审批层据此裁剪），任务结束时移除 */
    internal val sessionCapabilities = java.util.concurrent.ConcurrentHashMap<String, com.agyapp.client.scheduler.ScheduledTaskCapabilities>()
    /** 已下发给 ACP 的模型：同一个 acp session 不重复 notify set_model */
    internal val acpModelSynced = java.util.concurrent.ConcurrentHashMap<String, String>()
    /** 该 ACP 会话的模型走 configOptions（新版 ACP：opencode / pi）而不是 session/set_model */
    internal val acpModelConfig = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    /** session/new / session/load 拒绝过 mcpServers 的后端（如 codex-acp 的 MCP schema 不兼容）：下次不再注入 */
    internal val mcpUnsupportedBackends = HashSet<String>()
    /** 聊天页错误卡「去登录」请求：要打开的登录弹窗对应的后端 id（null 表示无请求，由 ChatOverlayHost 消费） */
    var requestBackendLogin by mutableStateOf<String?>(null)
    internal val runs = java.util.concurrent.ConcurrentHashMap<String, RunCtx>()   // 我们的会话 id -> 进行中的 run
    internal val waiting = HashMap<String, MutableList<Pair<String, List<Uri>>>>() // 同会话排队
    /** #84 正在压缩上下文的会话 id 集合，防止同一会话并发发起多次压缩 */
    private val compacting = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())
    private val killLock = Any()
    /** 被「工具软开关」拦下的次数（工具名 → 次数），仅用于展示 */
    internal val blockedToolHits = java.util.concurrent.ConcurrentHashMap<String, Int>()
    internal val main = Handler(Looper.getMainLooper())
    internal val ioPool = java.util.concurrent.Executors.newFixedThreadPool(3) { r ->
        Thread(r, "agy-io").apply { isDaemon = true }
    }
    internal val saveExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { r ->
        Thread(r, "agy-save").apply { isDaemon = true }
    }

    internal fun runSuSafe(cmd: String, timeoutSec: Long = 10L): String = safeRun("AgySession.runSuSafe") {
        val p = ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start()
        try {
            val out = p.inputStream.bufferedReader().readText().trim()
            if (!p.waitFor(timeoutSec, java.util.concurrent.TimeUnit.SECONDS)) {
                p.destroyForcibly()
                return@safeRun ""
            }
            out
        } finally {
            // 这是本地 su 进程，isAlive 不会抛；包裹只是防止收尾阶段再抛别的异常盖掉返回值
            runCatching { if (p.isAlive) p.destroyForcibly() }
        }
    } ?: ""
    internal val clock = SimpleDateFormat("HH:mm", Locale.getDefault())
    internal val cliPidFile = File(context.filesDir, "cli.pid")

    @Volatile
    internal var lastActiveAt: Long = System.currentTimeMillis()

    @Volatile
    internal var idleCheckScheduled = false

    internal val idleCheckRunnable = object : Runnable {
        override fun run() {
            idleCheckScheduled = false
            val c = client
            if (c == null || !c.alive()) {
                return
            }
            // #1 空闲回收拉长：原来 2/5 分钟就杀 ACP，回来要重新 su 起进程 + initialize + session/new
            //    冷启动好几秒。现在省电模式 10 分钟、普通 30 分钟才回收。
            val idleLimitMs = if (isPowerSaveMode(context)) 600_000L else 1_800_000L
            val idleMs = System.currentTimeMillis() - lastActiveAt
            if (runs.isEmpty() && waiting.isEmpty() && pendingPerm == null && idleMs > idleLimitMs) {
                killCliIdle()
                return
            }
            scheduleIdleCheck()
        }
    }

    internal fun touchActivity() {
        lastActiveAt = System.currentTimeMillis()
    }

    internal fun scheduleIdleCheck() {
        if (idleCheckScheduled) return
        idleCheckScheduled = true
        main.postDelayed(idleCheckRunnable, 30_000L)
    }

    internal fun killCliIdle() {
        val c = client
        client = null
        acpSessions.clear()
        acpModelSynced.clear()
        acpModelConfig.clear()
        releaseLeases()
        main.post { acpState = "已休眠" }
        ioPool.execute {
            runCatching {
                if (cliPidFile.exists()) {
                    val pid = cliPidFile.readText().trim()
                    // #95 读到 pid 后立刻清文件、存局部变量再异步 kill；kill 前用 kill -0 确认该 pid 仍在
                    cliPidFile.delete()
                    if (pid.isNotEmpty() && pid.all { it.isDigit() }) {
                        runSuSafe("kill -0 $pid 2>/dev/null && kill -9 $pid 2>/dev/null || true", 2L)
                    }
                }
            }
            runCatching { c?.stop() }
        }
    }

    init {
        // 启动时先清掉上次残留的后端会话租约（进程已死的直接删）；放后台线程，别占冷启动主线程
        ioPool.execute { runCatching { SessionLease.purgeStale() } }
        val prefs = context.getSharedPreferences("agy", 0)
        backendId = Backends.activeId(context)
        // 模型按后端分开记：agy 用旧的 "model" 键；其它后端用 "model_<backendId>"，
        // 没选过就留空，等 session/new 返回的 currentModelId 填上（不能把 agy 的模型名带给别的后端）。
        model = savedModelFor(backendId).ifEmpty {
            when (backendId) {
                Backends.DEFAULT_ID -> "gemini-4-neon-medium"
                Backends.OPENAI_ID -> Backends.openAiConfig(context).model
                else -> ""
            }
        }
        if (backendId == Backends.OPENAI_ID) {
            syncOpenAiProviderModels()
        }
        version = prefs.getString("cli_version", "") ?: ""
        splitMode = prefs.getBoolean("split_mode", true)
        superIslandEnabled = prefs.getBoolean("super_island_enabled", true)
        virtualDisplayMode = prefs.getBoolean("virtual_display_mode", false)
        themeMode = prefs.getInt("theme_mode", 0)
        fontScale = prefs.getFloat("font_scale", 1.0f)
        loadCustomWorkspaces(prefs.getString("custom_workspaces", null))
        loadSavedFlows(prefs.getString("saved_flows", null))
        loadCliSettingsFromPrefs(prefs)
        // 下面这些要读磁盘：全部挪到 IO 线程，主线程只负责启动首帧
        // 注意：virtual_display_mode 只是「允许 agent 使用虚拟屏」的开关，不是「自动打开」。
        // 以前这里在冷启动时 if (virtualDisplayMode) ensureStarted()，结果只要开关开着，
        // 每次冷启动都会弹出一块虚拟屏 + 悬浮窗。现在只由 /vdisplay/start、/vdisplay/show
        // 或用户主动操作创建。
        ioPool.execute {
            runCatching { MemoryStore.ensureInitialized(context) }
            val memText = runCatching { MemoryStore.read(context) }.getOrDefault("")
            val memCore = runCatching { MemoryStore.coreSection(context) }.getOrDefault("")
            val per = runCatching { PersonaStore.load(context) }.getOrDefault(emptyList())
            val savedPersonaId = prefs.getString("active_persona_id", "default") ?: "default"
            main.post {
                refreshMemoryState()
                loadMemoryPrefs()
                personas = per
                activePersonaId = if (per.any { it.id == savedPersonaId }) savedPersonaId else "default"
            }
        }

        // 异步首屏加载 sessions.json，彻底消除冷启动主线程磁盘阻塞
        ioPool.execute {
            val (loaded, current) = store.load()
            var fixedStale = false
            for (sess in loaded) {
                if (sess.turns.any { it.status == RunStatus.RUNNING || it.tools.any { tc -> tc.running } }) {
                    fixedStale = true
                    sess.turns = sess.turns.map { t ->
                        val fixedTools = if (t.tools.any { it.running }) {
                            t.tools.map { tc -> if (tc.running) tc.copy(running = false) else tc }
                        } else {
                            t.tools
                        }
                        if (t.status == RunStatus.RUNNING) {
                            t.copy(status = RunStatus.CANCELLED, meta = "agy · 已暂停", tools = fixedTools)
                        } else if (fixedTools !== t.tools) {
                            t.copy(tools = fixedTools)
                        } else {
                            t
                        }
                    }
                }
            }
            main.post {
                // 先把会话列表与当前会话的 turns 都准备好，最后才置 sessionsLoaded。
                // 否则「已加载」先于「turns 已填充」生效，会先渲染一帧空态欢迎页
                // （冷启动时肉眼可见的闪屏），随后 turns 到位才切到消息列表。
                if (sessions.isEmpty()) {
                    sessions.addAll(loaded)
                    if (sessions.isEmpty()) {
                        val s = newSessionObject()
                        sessions.add(s)
                        select(s.id)
                    } else {
                        select(current ?: sessions.first().id)
                    }
                    if (fixedStale) save()
                }
                sessionsLoaded = true
            }
        }
        main.post {
            refreshRuntime()
        }
        main.postDelayed({
            ioPool.execute {
                runCatching {
                    val dir = File(context.cacheDir, "attachments")
                    val cutoff = System.currentTimeMillis() - 7L * 24 * 3600 * 1000
                    dir.listFiles()?.forEach { f ->
                        if (f.isFile && f.lastModified() < cutoff) f.delete()
                    }
                }
            }
        }, 5_000L)
        // #2 启动预热顺序：先让 warmupAcp 独占 su/CPU 建好 ACP，配额/版本/模型表延后再跑，
        //    模型表优先命中本地缓存（loadModels 自带 24h 缓存）。
        ioPool.execute {
            refreshQuota()
            loadVersion()
            Thread.sleep(2_500L)
            loadModels()
        }
    }

    // ---------- 会话 ----------

    internal fun defaultSessionTitle(ts: Long = System.currentTimeMillis()): String {
        val nowCal = Calendar.getInstance()
        val cal = Calendar.getInstance().apply { timeInMillis = ts }
        val hhmm = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ts))
        val sameYear = nowCal.get(Calendar.YEAR) == cal.get(Calendar.YEAR)
        val dayDiff = nowCal.get(Calendar.DAY_OF_YEAR) - cal.get(Calendar.DAY_OF_YEAR)
        return when {
            sameYear && dayDiff == 0 -> "今天 $hhmm 的对话"
            sameYear && dayDiff == 1 -> "昨天 $hhmm 的对话"
            else -> "${SimpleDateFormat("MM-dd", Locale.getDefault()).format(Date(ts))} $hhmm 的对话"
        }
    }

    internal fun isDefaultSessionTitle(title: String): Boolean {
        val t = title.trim()
        return t.isEmpty() || t == "新对话" || t.endsWith(" 的对话")
    }

    internal fun newSessionObject(title: String? = null, agyId: String? = null, workspace: Int = workIndex): Session {
        val now = System.currentTimeMillis()
        return Session(UUID.randomUUID().toString(), title ?: defaultSessionTitle(now), now, now, agyId, workspace)
            .also { it.backend = backendId }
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
        workIndex = s.workspace.coerceIn(0, maxOf(0, workspaces.lastIndex))
        contextUsed = s.contextUsed
        contextLimit = s.contextLimit.coerceAtLeast(1)
        // 恢复该会话在当前后端上的模型：优先按后端的记录（backendModels），
        // 老数据只有 session.model 时，仅当会话就属于当前后端才采用（别的后端的模型名不能盖过来）
        val sessBackend = s.backend.ifEmpty { Backends.DEFAULT_ID }
        val sessModel = s.backendModels[backendId]?.takeIf { it.isNotEmpty() }
            ?: (if (sessBackend == backendId) s.model?.takeIf { it.isNotEmpty() } else null)
        if (sessModel != null && sessModel.isNotEmpty()) model = sessModel
        // 一次性换掉整条消息列表：不加事务的话 clear 和 addAll 会各触发一轮重组，
        // 大会话切进来时会白掉两帧
        androidx.compose.runtime.snapshots.Snapshot.withMutableSnapshot {
            turns.clear()
            turns.addAll(s.turns)
        }
        if (model.isNotEmpty() && sessBackend == backendId && (models.isEmpty() || model in models)) {
            acpSessions[id]?.let { sid ->
                applyModelToSession(sid, model)
                acpModelSynced[sid] = model
            }
        }
        save()
    }

    fun deleteSession(id: String) {
        val idx = sessions.indexOfFirst { it.id == id }
        if (idx < 0) return
        val target = sessions[idx]
        if (runningSessions.contains(id) || runs.containsKey(id)) cancel(id)
        // #88 清掉所有按会话/ACP id 索引的状态，并释放后端会话租约
        val sids = (listOfNotNull(acpSessions[id]) + target.backendSessions.values + listOfNotNull(target.agyId))
            .filter { it.isNotEmpty() }.distinct()
        for (sid in sids) {
            acpModelSynced.remove(sid)
            acpModelConfig.remove(sid)
        }
        target.backendSessions.forEach { (backend, sid) -> runCatching { SessionLease.release(backend, sid) } }
        acpSessions.remove(id)
        sessionCapabilities.remove(id)
        waiting.remove(id)
        runs.remove(id)
        runningSessions.remove(id)
        sessions.removeAt(idx)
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
            val custom = title.trim().ifEmpty { null }
            sessions[idx] = sessions[idx].copy(customTitle = custom, updatedAt = System.currentTimeMillis())
            if (sessions[idx].id == currentId) current()?.customTitle = custom
        }
        save()
    }

    /** 设置会话标签（逗号分隔的短词，最多 6 个，去重去空）。 */
    fun setSessionTags(id: String, tags: List<String>) {
        val idx = sessions.indexOfFirst { it.id == id }
        if (idx < 0) return
        val clean = tags.map { it.trim() }.filter { it.isNotEmpty() }.distinct().take(6)
        if (sessions[idx].tags == clean) return
        // #82 copy 整体替换，保证 Compose 能观察到变化
        sessions[idx] = sessions[idx].copy(tags = clean)
        save()
    }

    /**
     * 手动压缩上下文：把较早的轮次交给当前模型摘要，替换成一条摘要消息。
     * 只支持 OpenAI Chat 协议（其他协议的非流式请求格式不同，暂不处理）。
     */
    fun compactContext(onDone: (String) -> Unit = {}) {
        val session = current() ?: return
        // #84 同一会话同一时刻只允许一次压缩
        if (!compacting.add(session.id)) {
            onDone("正在压缩，请稍候")
            return
        }
        try {
            if (runs.containsKey(session.id)) {
                compacting.remove(session.id)
                onDone("正在运行，请先停止再压缩")
                return
            }
            val list = turns.toList()
            if (list.size <= 12) {
                compacting.remove(session.id)
                onDone("对话较短（${list.size} 条），无需压缩")
                return
            }
            val keep = 10
            val early = list.dropLast(keep)
            val rest = list.takeLast(keep)
            // #85 摘要输入总预算 60000 字，超出截断；#86 首条消息独立保留，不再重复喂给摘要
            val sourceSb = StringBuilder()
            for (t in early.drop(1)) {
                val piece = (if (t.role == Role.User) "用户：" else "助手：") + t.text.take(4000)
                if (sourceSb.length + piece.length > 60_000) {
                    sourceSb.append("\n…（已截断）")
                    break
                }
                if (sourceSb.isNotEmpty()) sourceSb.append("\n\n")
                sourceSb.append(piece)
            }
            val source = sourceSb.toString()
            onDone("正在压缩 ${early.size} 条消息…")
            // #87 仅做本地上下文压缩；ACP 服务端会话上下文不会同步缩减，需重开会话才能彻底释放
            Thread {
                runCatching {
                    val cfg = Backends.openAiConfig(context)
                    val summary = if (!cfg.configured || cfg.protocol != ProviderProtocol.OpenAiChat) {
                        ""
                    } else {
                        runCatching { summarizeWithOpenAi(cfg, source) }.getOrDefault("")
                    }
                    main.post {
                        try {
                            if (currentId != session.id) {
                                onDone("已切换会话，放弃压缩")
                                return@post
                            }
                            if (runs.containsKey(session.id)) {
                                onDone("正在运行，放弃压缩")
                                return@post
                            }
                            if (summary.isBlank()) {
                                onDone("压缩失败：当前后端不支持或模型未返回内容")
                                return@post
                            }
                            val newTurns = ArrayList<Turn>()
                            newTurns.add(list.first())
                            newTurns.add(Turn(role = Role.Agent, meta = "", text = "[上下文压缩摘要]\n" + summary.trim(), id = UUID.randomUUID().toString()))
                            newTurns.addAll(rest)
                            turns.clear()
                            turns.addAll(newTurns)
                            contextUsed = 0
                            sessionOf(session.id)?.contextUsed = 0
                            flushCurrent(); save()
                            onDone("已把 ${early.size} 条压缩成摘要")
                        } finally {
                            compacting.remove(session.id)
                        }
                    }
                }.onFailure {
                    main.post {
                        compacting.remove(session.id)
                        onDone("压缩失败：${it.message ?: it.javaClass.simpleName}")
                    }
                }
            }.start()
        } catch (t: Throwable) {
            compacting.remove(session.id)
            throw t
        }
    }

    private fun pathToUri(path: String): Uri? =
        runCatching { Uri.fromFile(java.io.File(path)) }.getOrNull()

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

    /** 释放本实例占着的后端会话租约（切后端 / 停 ACP / 休眠前调用）。 */
    internal fun releaseLeases() {
        runCatching { SessionLease.releaseAllOwned() }
    }

    fun flushCurrent() {
        // #81 只在主线程改 Compose state；后台线程调用时转发回主线程
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { flushCurrent() }
            return
        }
        current()?.let { it.turns = turns.toList() }
    }

    /** #80 为每个会话生成不可变快照（含 turns/map/list 的浅拷贝），后台写盘线程不再读主线程正在改的对象。 */
    private fun snapshotForSave(s: Session): Session = s.copy(
        turns = s.turns.toList(),
        backendSessions = s.backendSessions.toMap(),
        backendModels = s.backendModels.toMap(),
        backendCursor = s.backendCursor.toMap(),
        tags = s.tags.toList(),
    )

    internal val saveRunnable = Runnable {
        flushCurrent()
        val snap = sessions.map { snapshotForSave(it) }
        val cid = currentId
        saveExecutor.execute {
            safeRunUnit("AgySession.save") { store.save(snap, cid) }
        }
    }

    fun save() {
        // #81 只允许主线程操作状态与调度；后台线程调用时转发回主线程
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { save() }
            return
        }
        flushCurrent()
        main.removeCallbacks(saveRunnable)
        main.postDelayed(saveRunnable, 800L)
    }

    internal fun current(): Session? = sessions.firstOrNull { it.id == currentId }

    // ---------- 执行 ----------

    fun send(prompt: String, image: Uri? = null) {
        send(prompt, if (image != null) listOf(image) else emptyList())
    }

    fun send(prompt: String, images: List<Uri>) {
        val text = prompt.trim()
        if (text.isEmpty() && images.isEmpty()) return
        val session = current() ?: return
        // 凭证已失效时发消息必然失败，先把原因弹出来（方案 C），
        // 用户关掉后本次运行不再重复打扰。
        if (!credentialNoticeDismissed &&
            (credentialState == CredentialState.Expired || credentialState == CredentialState.Corrupt)
        ) {
            credentialNoticeDismissed = true
            showCredentialNotice = true
        }
        if (runs.containsKey(session.id)) {
            waiting.getOrPut(session.id) { mutableListOf() }.add(text to images)
            return
        }
        start(session, text, images)
    }

    fun cancel(sessionId: String? = null) {
        val id = sessionId ?: currentId ?: return
        val sid = acpSessions[id]
        if (sid != null) client?.notify("session/cancel", JSONObject().put("sessionId", sid))
        val ctx = runs[id]
        ctx?.cancelRequested = true
        runCatching { ctx?.activeConn?.disconnect() }
        if (sid == null && ctx == null) return
        if (ctx != null) {
            getTurn(id, ctx.index)?.let {
                setTurn(id, ctx.index, it.copy(status = RunStatus.CANCELLED, meta = "agy · 已暂停"))
            }
        }
        runs.remove(id)
        runningSessions.remove(id)
        waiting.remove(id)
        updatePendingPerm(null)
        if (runs.isEmpty()) {
            RunService.stop(context)
            (context.applicationContext as? AgyApp)?.setTaskRunning(false)
            releaseVirtualDisplayIfIdle()
        }
        save()
    }

    fun stop() { cancel() }

    /** 继续刚才暂停的会话，从中断处续跑。 */
    fun resumePaused(sessionId: String? = null) {
        val id = sessionId ?: currentId ?: return
        if (runs.containsKey(id)) return
        val session = sessionOf(id) ?: return
        start(session, "继续刚才暂停的任务，从中断处接着往下完成。", emptyList())
    }

    /** 重新生成：丢掉最后一条助手回复，用最后一条用户消息重发。 */
    fun regenerate() {
        val session = current() ?: return
        if (runs.containsKey(session.id)) return
        val idx = turns.indexOfLast { it.role == Role.User }
        if (idx < 0) return
        val lastUser = turns[idx]
        if (idx + 1 < turns.size && turns[idx + 1].role == Role.Agent) {
            turns.removeAt(idx + 1)
        }
        // #91 删掉原用户消息再交给 start 重新追加一条，避免出现两条重复的 user turn。
        //     普通文件附件（files）无法从缓存路径重建，不再带回；图片按 imagePaths 传回。
        turns.removeAt(idx)
        flushCurrent()
        start(session, lastUser.text, lastUser.imagePaths.mapNotNull { pathToUri(it) })
    }

    internal fun pumpWaiting(sessionId: String) {
        val list = waiting[sessionId] ?: return
        if (list.isEmpty()) {
            waiting.remove(sessionId)
            return
        }
        val session = sessionOf(sessionId) ?: run {
            waiting.remove(sessionId)
            return
        }
        val (prompt, images) = list.removeAt(0)
        if (list.isEmpty()) waiting.remove(sessionId)
        start(session, prompt, images)
    }

    /** 编辑某条用户消息后重发：截断该条之后的历史，再发。 */
    fun editAndResend(index: Int, newText: String) {
        val session = current() ?: return
        if (runs.containsKey(session.id)) return
        if (index !in turns.indices) return
        val keptImages = turns[index].imagePaths.mapNotNull { pathToUri(it) }
        while (turns.size > index) turns.removeAt(turns.lastIndex)
        flushCurrent(); save()
        start(session, newText.trim(), keptImages)
    }

    /** 编辑用户消息：若为最后一条用户消息则重发（返回 true），否则仅更新文本并持久化（返回 false）。 */
    fun editTurnText(index: Int, newText: String): Boolean {
        val session = current() ?: return false
        if (index !in turns.indices) return false
        val trimmed = newText.trim()
        if (trimmed.isEmpty()) return false
        val lastUserIdx = turns.indexOfLast { it.role == Role.User }
        if (index == lastUserIdx && !runs.containsKey(session.id)) {
            editAndResend(index, trimmed)
            return true
        }
        turns[index] = turns[index].copy(text = trimmed)
        flushCurrent()
        save()
        return false
    }

    /** 删除指定索引的消息并持久化；若删除正在运行的最后一条，先停止再删。 */
    fun deleteTurn(index: Int) {
        val session = current() ?: return
        if (index !in turns.indices) return
        if (runs.containsKey(session.id)) {
            if (index == turns.lastIndex) {
                cancel(session.id)
            } else {
                // #92 运行中禁止删除中间消息，避免上下文/下标错位
                android.widget.Toast.makeText(context, "运行中不能删除这条消息", android.widget.Toast.LENGTH_SHORT).show()
                return
            }
        }
        turns.removeAt(index)
        session.turns = turns.toList()
        save()
    }

    /** 合并一份导出的 sessions.json（后台读取解析，按 id 去重，单文件上限 10MB）。 */
    fun importSessions(uri: Uri) {
        ioPool.execute {
            val text = runCatching {
                context.contentResolver.openInputStream(uri)?.use { ins ->
                    val bytes = ins.readBytes()
                    if (bytes.size > 10 * 1024 * 1024) error("文件超过 10MB 上限")
                    bytes.toString(Charsets.UTF_8)
                }
            }.getOrNull()
            if (text == null) {
                main.post { initLog = "导入失败：无法读取文件或文件超过 10MB" }
                return@execute
            }
            val parsed = runCatching { SessionStore(File(context.filesDir, "sessions.json")).loadFromText(text) }.getOrNull()
            if (parsed == null) {
                main.post { initLog = "导入失败：文件格式无法解析" }
                return@execute
            }
            main.post {
                val existing = sessions.map { it.id }.toHashSet()
                val added = parsed.filterNot { existing.contains(it.id) }
                sessions.addAll(added)
                save()
                initLog = "已导入 ${added.size} 个会话"
            }
        }
    }

    /** 把全部会话导出成一份 JSON 写到用户选的位置（SAF 的 URI），供分享或导入到别的设备。 */
    fun exportSessionsTo(uri: Uri, onDone: (Result<String>) -> Unit = {}) {
        flushCurrent()
        // #16 浅拷贝：逐个会话 toList() 拷 turns 在大会话上要占主线程几十毫秒；
        //     Session 的 turns 字段本身只整体替换（不原地改），浅拷贝足够安全。
        val snap = sessions.toList()
        val cid = currentId
        ioPool.execute {
            val r = runCatching {
                val store = SessionStore(File(context.filesDir, "sessions.json"))
                val text = store.exportText(snap, cid)
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(text.toByteArray(Charsets.UTF_8))
                    out.flush()
                } ?: error("无法写入所选位置")
                "已导出 ${snap.size} 个会话"
            }
            main.post { onDone(r) }
        }
    }

    /**
     * 强制结束所有 agy（antigravity CLI / ACP 子进程），用于会话卡死或连接异常时恢复。
     * 等价于重启 ACP：断开当前客户端 → 结束进程 → 下次发消息会自动重新拉起。
     */
    fun killAllAgyProcesses(onDone: (String) -> Unit = {}) {
        Thread {
            synchronized(killLock) {
                runCatching { client?.stop() }
                client = null
                acpSessions.clear()
                acpModelConfig.clear()
                acpModelSynced.clear()
                releaseLeases()
                main.post { acpState = "未连接" }
                val msg = runCatching {
                    // #94 只杀本进程记录的 cli.pid / acp_client_*.pid 对应进程（含后代），不再 pkill 宽匹配
                    val root = RuntimeEnv.agyRoot()
                    val cmd = "D=" + shq(root) + "; CLI=" + shq(cliPidFile.absolutePath) + "; " +
                        "pids=\"\"; " +
                        "for f in \"\$CLI\" \"\$D\"/acp_client_*.pid; do [ -f \"\$f\" ] || continue; " +
                        "p=\$(cat \"\$f\" 2>/dev/null | tr -dc 0-9); rm -f \"\$f\" 2>/dev/null; " +
                        "[ -n \"\$p\" ] && pids=\"\$pids \$p\"; done; " +
                        "before=0; for p in \$pids; do kill -0 \"\$p\" 2>/dev/null && before=\$((before+1)); done; " +
                        "collect_tree() { local r=\$1; local kids=\$(ps -A -o pid,ppid 2>/dev/null | awk -v p=\"\$r\" '\$2==p{print \$1}'); " +
                        "for k in \$kids; do collect_tree \"\$k\"; done; echo \"\$r\"; }; " +
                        "for p in \$pids; do tree=\$(collect_tree \"\$p\"); " +
                        "for x in \$tree; do kill -TERM \"\$x\" 2>/dev/null || true; done; sleep 0.2; " +
                        "for x in \$tree; do kill -9 \"\$x\" 2>/dev/null || true; done; done; " +
                        "after=0; for p in \$pids; do kill -0 \"\$p\" 2>/dev/null && after=\$((after+1)); done; " +
                        "echo \"BEFORE=\$before AFTER=\$after\""
                    val p = RuntimeEnv.exec(cmd, merge = true)
                    val out = p.inputStream.bufferedReader().readText().also { p.waitFor() }
                    val before = Regex("BEFORE=(\\d+)").find(out)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                    val after = Regex("AFTER=(\\d+)").find(out)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                    when {
                        before == 0 -> "当前没有运行中的 agy 进程"
                        after == 0 -> "已结束 $before 个 agy 进程，下次发消息会自动重连"
                        else -> "已结束 ${before - after} 个，仍有 $after 个未退出"
                    }
                }.getOrElse { "结束失败：${it.message ?: it.javaClass.simpleName}" }
                main.post { onDone(msg) }
            }
        }.start()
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

    internal fun updatePendingPerm(perm: PermRequest?) {
        pendingPerm = perm
        RunService.updatePendingPerm(perm)
    }

    fun approvePerm(optionId: String, expectedRequestId: Int? = null) {
        val p = pendingPerm ?: return
        if (expectedRequestId != null && p.requestId != expectedRequestId) {
            runCatching {
                android.widget.Toast.makeText(context, "审批请求已过时，已忽略", android.widget.Toast.LENGTH_SHORT).show()
            }
            return
        }
        val cb = p.onDecision
        if (cb != null) {
            updatePendingPerm(null)
            cb(isAllowOption(optionId))
        } else {
            val reply = when {
                isAllowOption(optionId) || isDenyOption(optionId) -> optionId
                else -> p.options.firstOrNull { isDenyOption(it.first) }?.first ?: "cancel"
            }
            updatePendingPerm(null)
            approveAs(p.requestId, reply)
        }
    }

    internal fun approveAs(requestId: Int, optionId: String) {
        client?.respond(requestId, JSONObject().put("outcome", JSONObject()
            .put("outcome", "selected").put("optionId", optionId)))
    }

    internal fun extractAutoTitle(prompt: String, maxChars: Int = 12): String {
        val cleaned = prompt
            .replace(titleWsRe, " ")
            .replace(titlePunctRe, "")
            .replace(titleSpaceRe, " ")
            .trim()
        if (cleaned.isEmpty()) return "新对话"
        return cleaned.take(maxChars).trim()
    }

    internal fun maybeUpdateAutoTitle(session: Session, prompt: String, reply: String = "") {
        // 用户手动重命名过（customTitle 非空）就不再让自动标题改动它
        if (!session.customTitle.isNullOrBlank()) return
        // #104 只覆盖默认标题（新对话 / 空 / * 的对话）；用户已有语义标题不动
        if (!isDefaultSessionTitle(session.title)) return
        val replyLine = reply.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() && !it.startsWith("```") }.orEmpty()
        val cleanPrompt = prompt.trim().replace(titleWsRe, " ").replace(titleSpaceRe, " ").trim()
        val autoTitle = when {
            replyLine.isNotBlank() -> extractAutoTitle(replyLine, 16)
            cleanPrompt.isNotBlank() -> extractAutoTitle(cleanPrompt)
            else -> "图片对话"
        }
        if (autoTitle.isBlank() || autoTitle == "新对话") return
        val now = System.currentTimeMillis()
        val idx = sessions.indexOfFirst { it.id == session.id }
        if (idx >= 0) {
            // #82 用 copy 整体替换触发 Compose 重组
            sessions[idx] = sessions[idx].copy(title = autoTitle, updatedAt = now)
        } else {
            session.title = autoTitle
            session.updatedAt = now
        }
    }

    /** 首轮回答完成后，如果标题还是自动生成（默认/提示词前缀），用回答首行启发式改标题。 */
    internal fun applyAnswerTitle(sessionId: String, prompt: String, answer: String) {
        val session = sessionOf(sessionId) ?: return
        if (!session.customTitle.isNullOrBlank()) return
        val title = session.title.trim()
        val promptTitle = extractAutoTitle(prompt, 12)
        val rawPromptTitle = prompt.trim().replace(Regex("\\s+"), " ").take(12)
        val stillAuto = isDefaultSessionTitle(title) ||
            (prompt.isNotBlank() && (title == promptTitle || title == rawPromptTitle))
        if (!stillAuto) return
        val line = answer.lineSequence()
            .map { it.trim() }
            .firstOrNull { it.isNotEmpty() && !it.startsWith("```") }
            ?: return
        val cleaned = line
            .replace(Regex("^[#>*\\-\\s]+"), "")
            .replace("**", "")
            .replace("`", "")
            .trim()
        val newTitle = extractAutoTitle(cleaned, 16)
        if (newTitle.isBlank() || newTitle == "新对话") return
        val now = System.currentTimeMillis()
        val idx = sessions.indexOfFirst { it.id == session.id }
        if (idx >= 0) {
            sessions[idx] = sessions[idx].copy(title = newTitle, updatedAt = now)
        } else {
            session.title = newTitle
            session.updatedAt = now
        }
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

    internal fun sessionOf(id: String): Session? = sessions.firstOrNull { it.id == id }

    /** 生效的权限预设：会话里单独设了就用它，否则用全局设置。 */
    internal fun effectivePermission(session: Session? = current()): String =
        session?.permission ?: toolPermission

    /** 设置当前会话的权限预设；null 表示跟随全局。 */
    fun setSessionPermission(sessionId: String, permission: String?) {
        val idx = sessions.indexOfFirst { it.id == sessionId }
        if (idx < 0) return
        sessions[idx] = sessions[idx].copy(permission = permission)
        save()
        // 顺手把 CLI settings.json 对齐成「每次询问」，保证会话级覆盖能被审批层拦住
        syncCliSettingsToDisk()
    }

    internal fun getTurn(sessionId: String, index: Int): Turn? =
        if (sessionId == currentId) turns.getOrNull(index) else sessionOf(sessionId)?.turns?.getOrNull(index)

    internal fun setTurn(sessionId: String, index: Int, turn: Turn) {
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

    // ---------- 其它 ----------

    /** 同步当前选中的 OpenAI 兼容提供商信息与全量模型列表到主页模型表。 */
    internal fun syncOpenAiProviderModels() {
        if (backendId != Backends.OPENAI_ID) {
            activeProviderInfo = null
            return
        }
        val active = ProviderStore.activeProvider(context)
        activeProviderInfo = active
        val cfgModel = Backends.openAiConfig(context).model.trim()
        val chosen = active?.let { ProviderStore.chosenModel(context, it.id).trim() }.orEmpty()
        val list = buildList {
            active?.let { addAll(ProviderStore.modelsFor(context, it.id)) }
            if (cfgModel.isNotEmpty()) add(cfgModel)
            if (chosen.isNotEmpty()) add(chosen)
            if (model.isNotBlank()) add(model.trim())
        }.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        models.clear()
        models.addAll(list)
        val effective = chosen.ifEmpty { cfgModel }.ifEmpty { list.firstOrNull().orEmpty() }
        if (effective.isNotEmpty() && model != effective) {
            model = effective
        }
    }

    fun pickModel(id: String) {
        model = id
        rememberModelFor(backendId, id)
        if (backendId == Backends.OPENAI_ID && id.isNotBlank()) {
            val active = ProviderStore.activeProvider(context)
            if (active != null) {
                ProviderStore.setChosenModel(context, active.id, id)
                activeProviderInfo = active
            }
            val cfg = Backends.openAiConfig(context)
            Backends.saveOpenAiConfig(context, cfg.copy(model = id))
        }
        val cid = currentId
        val cidx = if (cid != null) sessions.indexOfFirst { it.id == cid } else -1
        if (cidx >= 0) {
            val cur = sessions[cidx]
            // #82 按后端记在会话里，copy 整体替换以触发 Compose 重组
            sessions[cidx] = cur.copy(model = id, backendModels = cur.backendModels + (backendId to id))
            save()
        }
        if (!Backends.active(context).cap(Backends.CAP_MODELS)) return
        // 模型不在当前后端可用列表里就不下发（避免把 agy 的模型名发给 codex/claude）
        if (models.isNotEmpty() && id !in models) return
        val sid = acpSessions[currentId] ?: return
        applyModelToSession(sid, id)
        acpModelSynced[sid] = id
    }

    /**
     * 给 ACP 会话下发模型：
     *  - 新式 ACP 后端（opencode / pi，session/new 返回 configOptions）用请求 `session/set_config_option`；
     *  - 旧式后端（agy / codex / gemini / qwen）用 `session/set_model` 通知。
     */
    internal fun applyModelToSession(sid: String, modelId: String) {
        if (sid in acpModelConfig) {
            val c = client
            if (c == null) {
                acpModelSynced.remove(sid)
                return
            }
            // #100 请求加 10 秒超时；失败/超时清掉同步标记，后续可重新下发
            c.request(
                "session/set_config_option",
                JSONObject().put("sessionId", sid).put("configId", "model").put("value", modelId),
                10_000L,
            ) { resp ->
                if (resp == null || resp.optJSONObject("error") != null) {
                    acpModelSynced.remove(sid)
                }
            }
        } else {
            val c = client
            if (c == null) {
                acpModelSynced.remove(sid)
                return
            }
            c.notify("session/set_model", JSONObject().put("sessionId", sid).put("modelId", modelId))
        }
    }

    /** 记住某后端的模型选择：agy 沿用旧键 "model"（兼容老逻辑），其它后端各用 "model_<id>"。 */
    internal fun rememberModelFor(backend: String, id: String) {
        if (id.isEmpty()) return
        val ed = context.getSharedPreferences("agy", 0).edit()
        ed.putString(if (backend == Backends.DEFAULT_ID) "model" else "model_$backend", id)
        ed.apply()
    }

    internal fun savedModelFor(backend: String): String =
        context.getSharedPreferences("agy", 0)
            .getString(if (backend == Backends.DEFAULT_ID) "model" else "model_$backend", null)
            .orEmpty()

    /** 由 ensureSession 在拿到后端模型表后调用：当前后端 = 该后端时更新内存模型并记住。 */
    internal fun adoptModelForBackend(backend: String, id: String) {
        if (backend != backendId || id.isEmpty()) return
        if (model != id) model = id
        rememberModelFor(backend, id)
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
        if (host in builtinHosts) return // 内置工作区不可删
        val idx = workspaces.indexOfFirst { it.host == host }
        if (idx < 0) return
        val wasCurrent = idx == workIndex
        workspaces.removeAt(idx)
        // 删除后下标左移：当前项自己没了 → 落到原位（原 idx 现在指向后面那个）；否则若删的在前面则前移一位
        if (workIndex >= workspaces.size) workIndex = 0
        else if (!wasCurrent && idx < workIndex) workIndex -= 1
        // #99 所有会话的 workspace 下标同步重算，避免指向错位或越界
        val lastIdx = maxOf(0, workspaces.lastIndex)
        for (i in sessions.indices) {
            val s = sessions[i]
            val ws = when {
                s.workspace == idx -> 0
                s.workspace > idx -> s.workspace - 1
                else -> s.workspace
            }.coerceIn(0, lastIdx)
            if (ws != s.workspace) sessions[i] = s.copy(workspace = ws)
        }
        val cid = currentId
        if (cid != null) {
            val ci = sessions.indexOfFirst { it.id == cid }
            if (ci >= 0) sessions[ci] = sessions[ci].copy(workspace = workIndex)
        }
        saveCustomWorkspaces()
        save()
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

    /** 给录制脚本改名。 */
    fun renameFlow(index: Int, title: String) {
        val t = title.trim()
        if (index !in savedFlows.indices || t.isEmpty()) return
        savedFlows[index] = t to savedFlows[index].second
        saveFlows()
    }

    /** 调整录制脚本顺序（上移 / 下移）。 */
    fun moveFlow(from: Int, to: Int) {
        if (from !in savedFlows.indices || to !in savedFlows.indices || from == to) return
        val item = savedFlows.removeAt(from)
        savedFlows.add(to, item)
        saveFlows()
    }

    /** 试跑一条录制脚本：在后台线程执行 phone-ctl flow，结束后把结果回调到主线程。 */
    fun runSavedFlow(index: Int, onDone: (Boolean, String) -> Unit) {
        val (_, cmd) = savedFlows.getOrNull(index) ?: return
        Thread {
            val r = runCatching {
                PhoneCtlInstaller.ensureInstalled(context)
                val bin = java.io.File(PhoneCtlInstaller.binDir(context), "phone-ctl").absolutePath
                val args = shellSplit(cmd.trim().removePrefix("phone-ctl ").trim())
                val p = RuntimeEnv.exec("sh " + shq(bin) + " " + args.joinToString(" ") { shq(it) })
                val out = StringBuilder()
                val reader = Thread {
                    runCatching {
                        p.inputStream.bufferedReader().use { br ->
                            var line = br.readLine()
                            while (line != null) {
                                synchronized(out) { if (out.length < 4000) out.append(line).append('\n') }
                                line = br.readLine()
                            }
                        }
                    }
                }
                reader.start()
                val done = p.waitFor(40, java.util.concurrent.TimeUnit.SECONDS)
                if (!done) p.destroyForcibly()
                reader.join(1500)
                val text = synchronized(out) { out.toString().trim() }
                val ok = done && (runCatching { p.exitValue() == 0 }.getOrDefault(true))
                ok to (text.ifBlank { if (ok) "执行完成" else "执行失败或无输出" }.lines().takeLast(6).joinToString("\n"))
            }.getOrElse { false to ("执行异常：" + (it.message ?: it.javaClass.simpleName)) }
            main.post { onDone(r.first, r.second) }
        }.start()
    }

    internal fun loadSavedFlows(raw: String?) {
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

    internal fun saveFlows() {
        val arr = JSONArray()
        savedFlows.forEach { (t, c) -> arr.put(JSONObject().put("title", t).put("cmd", c)) }
        context.getSharedPreferences("agy", 0).edit().putString("saved_flows", arr.toString()).apply()
    }

    fun nextWorkspace() {
        if (workspaces.size <= 1) return
        switchToWorkspaceIndex((workIndex + 1) % workspaces.size)
    }

    /** 切换到指定工作区（按 host）；已是当前工作区则什么都不做，不重启 ACP。 */
    fun selectWorkspace(host: String) {
        val idx = workspaces.indexOfFirst { it.host == host }
        if (idx < 0) return
        switchToWorkspaceIndex(idx)
    }

    /** #98 切换后端/工作区前把进行中的 run 统一收尾，避免旧 run 继续写 turn。 */
    private fun failActiveRuns(msg: String) {
        val ids = runs.keys.toList()
        if (ids.isNotEmpty()) {
            for (id in ids) {
                val s = sessionOf(id) ?: continue
                fail(s, msg)
            }
            runningSessions.clear()
        }
    }

    /** 真正切换：只有 index 变化时才清 ACP 会话并停掉常驻客户端（下次会话用新 cwd 重建）。 */
    private fun switchToWorkspaceIndex(idx: Int) {
        if (idx == workIndex || idx !in workspaces.indices) return
        failActiveRuns("已切换工作区")
        workIndex = idx
        val cid = currentId
        if (cid != null) {
            val ci = sessions.indexOfFirst { it.id == cid }
            if (ci >= 0) sessions[ci] = sessions[ci].copy(workspace = workIndex)
        }
        acpSessions.clear()
        acpModelConfig.clear()
        releaseLeases()
        client?.stop(); client = null
        acpState = "未连接"
        save()
    }

    fun toggleSplitMode() {
        splitMode = !splitMode
        context.getSharedPreferences("agy", 0).edit().putBoolean("split_mode", splitMode).apply()
        acpSessions.clear()
        acpModelConfig.clear()
        releaseLeases()
        client?.stop(); client = null
        acpState = "未连接"
    }

    /** 切换 AI 后端：停掉旧 ACP 进程、清会话映射与模型表，后台预热新后端（连上 + 取模型表）。 */
    fun switchBackend(id: String) {
        if (id == backendId) return
        val spec = Backends.allSpecs(context).firstOrNull { it.id == id } ?: return
        // 先把当前后端的模型选择记下来，再换到新后端自己的模型
        if (model.isNotEmpty()) rememberModelFor(backendId, model)
        backendId = spec.id
        Backends.setActive(context, spec.id)
        failActiveRuns("已切换后端")
        acpSessions.clear()
        acpModelSynced.clear()
        acpModelConfig.clear()
        releaseLeases()
        client?.stop(); client = null
        acpState = "未连接"
        models.clear()
        modelDisplayNames.clear()
        model = savedModelFor(spec.id)
        if (spec.id == Backends.OPENAI_ID) {
            syncOpenAiProviderModels()
        } else {
            activeProviderInfo = null
        }
        // 额度按后端隔离：先清掉旧后端的，再读新后端上次的缓存（没有就是空），后台再刷新一次
        val cachedQuota = runCatching { QuotaStore.backendQuota(context, spec.id) }.getOrNull()
        backendQuotaNote = ""
        if (cachedQuota != null) {
            quota = cachedQuota.first
            quotaDetail = cachedQuota.second.copy(backend = spec.id)
        } else {
            quota = ""
            quotaDetail = QuotaDetail(backend = spec.id)
        }
        save()
        // 额度刷新放在 warmupAcp 里、等 ACP 连上之后再做：codex 走已连着 ACP 的 quota/status，
        // 不再和 ACP 冷启动并排抢进程（以前并排放 ioPool 刷新，两边一起超时）
        warmupAcp(refreshQuota = true)
    }

    /** 重启当前后端的 ACP 进程：保存登录凭据 / 换 Key 后调用，下次 startup 读新的环境变量。 */
    fun restartBackendAcp() {
        acpSessions.clear()
        acpModelSynced.clear()
        acpModelConfig.clear()
        releaseLeases()
        client?.stop(); client = null
        acpState = "未连接"
        warmupAcp(refreshQuota = true)
    }

    fun toggleVirtualDisplayMode() {
        val next = !virtualDisplayMode
        virtualDisplayMode = next
        context.getSharedPreferences("agy", 0).edit()
            .putBoolean("virtual_display_enabled", next)
            .putBoolean("virtual_display_mode", next)
            .apply()
        if (!next && VirtualDisplayManager.isActive()) {
            com.agyapp.client.overlay.VirtualDisplayOverlayHost.hide()
            VirtualDisplayManager.stop()
            virtualDisplayId = -1
            virtualDisplayPaused = false
        }
    }

    fun toggleVirtualDisplayPause() {
        virtualDisplayPaused = !virtualDisplayPaused
        VirtualDisplayManager.setPaused(virtualDisplayPaused)
    }

    /** 从内存副本重新计算 UI 状态（条数、字数）。 */
    /** 对话/任务全部结束后自动释放虚拟屏（若用户未在手动接管）。 */
    internal fun releaseVirtualDisplayIfIdle() {
        if (!VirtualDisplayManager.isActive()) return
        if (com.agyapp.client.virtualdisplay.VirtualDisplayController.snapshots.value.userControlling) return
        com.agyapp.client.overlay.VirtualDisplayOverlayHost.hide()
        VirtualDisplayManager.stop()
        virtualDisplayId = -1
    }

    /** 从偏好里读回记忆开关与预算。 */
    fun loadMemoryPrefs() {
        val sp = context.getSharedPreferences("agy_settings", android.content.Context.MODE_PRIVATE)
        memoryEnabled = sp.getBoolean("memory_enabled", true)
        memoryBudget = sp.getInt("memory_budget", MemoryStore.DEFAULT_BUDGET_CHARS)
            .coerceIn(MemoryStore.MIN_BUDGET_CHARS, MemoryStore.MAX_BUDGET_CHARS)
    }

    fun applyMemoryEnabled(v: Boolean) {
        memoryEnabled = v
        context.getSharedPreferences("agy_settings", android.content.Context.MODE_PRIVATE)
            .edit().putBoolean("memory_enabled", v).apply()
    }

    fun applyMemoryBudget(v: Int) {
        memoryBudget = v.coerceIn(MemoryStore.MIN_BUDGET_CHARS, MemoryStore.MAX_BUDGET_CHARS)
        context.getSharedPreferences("agy_settings", android.content.Context.MODE_PRIVATE)
            .edit().putInt("memory_budget", memoryBudget).apply()
    }

    fun refreshMemoryState() {
        val text = runCatching { MemoryStore.read(context) }.getOrDefault("")
        memoryText = text
        memoryTotalChars = text.length
        memoryCoreChars = runCatching { MemoryStore.coreCharCount(context) }.getOrDefault(0)
        memories = parseMemoryLines(text)
    }

    /** 把核心区里的 "- xxx" 行解析成列表项，仅用于 UI 展示。 */
    private fun parseMemoryLines(text: String): List<MemoryItem> {
        val core = runCatching { MemoryStore.coreSection(context, Int.MAX_VALUE) }.getOrDefault("")
        return core.lines()
            .map { it.trim() }
            .filter { it.startsWith("- ") && it.length > 2 }
            .mapIndexed { i, line ->
                MemoryItem(id = "line_$i", content = line.removePrefix("- ").trim())
            }
    }

    /** 追加一条到核心区。 */
    fun addMemory(text: String) {
        if (text.trim().isEmpty()) return
        runCatching { MemoryStore.appendToCore(context, text) }
        refreshMemoryState()
    }

    /** 按内容原地更新某条核心记忆，保持在 MEMORY.md 中的位置不变。 */
    fun updateMemory(id: String, newText: String) {
        val target = memories.firstOrNull { it.id == id } ?: return
        val clean = newText.trim()
        if (clean.isEmpty()) return
        runCatching {
            val full = MemoryStore.read(context)
            var replaced = false
            val updated = full.lines().joinToString("\n") { line ->
                if (!replaced && line.trim() == "- ${target.content}") {
                    replaced = true
                    "- $clean"
                } else {
                    line
                }
            }
            if (replaced) MemoryStore.write(context, updated)
        }
        refreshMemoryState()
    }

    /** 删除某条（按内容匹配，Markdown 里没有稳定 id）。 */
    fun removeMemory(id: String) {
        val target = memories.firstOrNull { it.id == id } ?: return
        runCatching {
            val full = MemoryStore.read(context)
            val updated = full.lines()
                .filterNot { it.trim() == "- ${target.content}" }
                .joinToString("\n")
            MemoryStore.write(context, updated)
        }
        refreshMemoryState()
    }

    /** 整体保存编辑后的 Markdown。 */
    fun saveMemoryText(text: String) {
        runCatching { MemoryStore.write(context, text) }
        refreshMemoryState()
    }

    fun addWorkspace(label: String, host: String) {
        val cleanLabel = label.trim()
        val cleanHost = host.trim()
        if (cleanLabel.isEmpty() || cleanHost.isEmpty()) return
        if (workspaces.none { it.host == cleanHost }) {
            workspaces.add(Workspace(cleanLabel, cleanHost))
            saveCustomWorkspaces()
        }
        // 已存在且就是当前工作区时不动；否则切过去（内部有 no-op 保护）
        switchToWorkspaceIndex(workspaces.indexOfFirst { it.host == cleanHost }.coerceAtLeast(0))
    }

    internal fun loadCustomWorkspaces(raw: String?) {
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

    internal fun saveCustomWorkspaces() {
        val arr = JSONArray()
        // 只存自定义的（按 host 排除内置），不再按「前 4 个」下标切
        workspaces.filter { it.host !in builtinHosts }.forEach { w ->
            arr.put(JSONObject().put("label", w.label).put("host", w.host))
        }
        context.getSharedPreferences("agy", 0).edit().putString("custom_workspaces", arr.toString()).apply()
    }

    // ---------- 多账号 ----------

    val accounts = mutableStateListOf<String>()
    var account by mutableStateOf("default")
        internal set

}
