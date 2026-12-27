package com.agyapp.client

import android.content.Context
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** 模型可调用的隔离上下文子代理（参考 Eta 的 subagent 设计）。 */
internal data class SubagentSpec(
    val name: String = "",
    val description: String = "",
    val prompt: String = "",
    val readonly: Boolean = false,
    val fork: Boolean = false,
    val resume: String = "",
    val model: String = "",
    val type: String = "",
)

internal data class SubagentTurn(val role: String, val text: String)

internal data class SubagentStoreData(
    val next: Int = 0,
    val agents: Map<String, List<SubagentTurn>> = emptyMap(),
)

internal data class SubagentActivity(
    val parentSessionId: String,
    val id: String,
    val description: String,
    val readonly: Boolean,
    val fork: Boolean,
    val status: String, // running | done | failed | cancelled
    val startedAt: Long,
    val finishedAt: Long = 0L,
    val rounds: Int = 0,
    val resultChars: Int = 0,
    val resultPreview: String = "",
    val error: String = "",
)

/** 纯函数：把子代理活动列表编码成 JSON（供重启后恢复）。 */
internal fun encodeActivities(list: List<SubagentActivity>): String {
    val arr = JSONArray()
    for (a in list) {
        arr.put(
            JSONObject()
                .put("parent", a.parentSessionId)
                .put("id", a.id)
                .put("desc", a.description)
                .put("readonly", a.readonly)
                .put("fork", a.fork)
                .put("status", a.status)
                .put("startedAt", a.startedAt)
                .put("finishedAt", a.finishedAt)
                .put("rounds", a.rounds)
                .put("resultChars", a.resultChars)
                .put("resultPreview", a.resultPreview)
                .put("error", a.error),
        )
    }
    return arr.toString()
}

/** 纯函数：解码子代理活动列表（坏数据返回空表）。 */
internal fun decodeActivities(json: String): List<SubagentActivity> {
    val arr = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
    val out = ArrayList<SubagentActivity>()
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        val parent = o.optStringOrEmpty("parent")
        val id = o.optStringOrEmpty("id")
        if (parent.isEmpty() || id.isEmpty()) continue
        out.add(
            SubagentActivity(
                parentSessionId = parent,
                id = id,
                description = o.optStringOrEmpty("desc"),
                readonly = o.optBoolean("readonly", false),
                fork = o.optBoolean("fork", false),
                status = o.optStringOrEmpty("status").ifEmpty { "done" },
                startedAt = o.optLong("startedAt", 0L),
                finishedAt = o.optLong("finishedAt", 0L),
                rounds = o.optInt("rounds", 0),
                resultChars = o.optInt("resultChars", 0),
                resultPreview = o.optStringOrEmpty("resultPreview"),
                error = o.optStringOrEmpty("error"),
            ),
        )
    }
    return out
}

/** 模型调用子代理的活动注册表：供聊天页实时轮询与单独停止。 */
internal object SubagentTracker {
    private val lock = Any()
    private val byParent = LinkedHashMap<String, LinkedHashMap<String, SubagentActivity>>()
    private val cancelFlags = HashSet<String>()

    @Volatile
    private var persistFile: File? = null

    /** 首次使用时挂上落盘文件并恢复历史条目（只恢复已结束的）。 */
    @Synchronized
    fun attach(ctx: Context) {
        if (persistFile != null) return
        val f = File(ctx.filesDir, "subagents_activity.json")
        persistFile = f
        if (!f.exists()) return
        val restored = decodeActivities(runCatching { f.readText() }.getOrDefault(""))
        synchronized(lock) {
            for (a in restored) {
                if (a.status == "running") continue
                byParent.getOrPut(a.parentSessionId) { LinkedHashMap() }[a.id] = a
            }
        }
    }

    private fun persist() {
        val f = persistFile ?: return
        // #174 在锁内取快照并原子落盘（写临时文件再 rename），避免并发写花文件
        synchronized(lock) {
            val list = byParent.values.flatMap { it.values.toList() }
                .filter { it.status != "running" }.takeLast(100)
            runCatching {
                f.parentFile?.mkdirs()
                val tmp = File(f.parentFile, f.name + ".tmp")
                tmp.writeText(encodeActivities(list))
                if (!tmp.renameTo(f)) {
                    f.writeText(encodeActivities(list))
                    tmp.delete()
                }
            }
        }
    }

    private fun key(parentSessionId: String, id: String) = "$parentSessionId:$id"

    fun snapshot(): List<SubagentActivity> = synchronized(lock) {
        byParent.values.flatMap { it.values.toList() }
    }

    fun snapshotFor(parentSessionId: String): List<SubagentActivity> = synchronized(lock) {
        byParent[parentSessionId]?.values?.toList().orEmpty()
    }

    fun start(
        parentSessionId: String,
        id: String,
        description: String,
        readonly: Boolean,
        fork: Boolean,
    ): SubagentActivity {
        val act = SubagentActivity(
            parentSessionId = parentSessionId,
            id = id,
            description = description,
            readonly = readonly,
            fork = fork,
            status = "running",
            startedAt = System.currentTimeMillis(),
        )
        synchronized(lock) {
            byParent.getOrPut(parentSessionId) { LinkedHashMap() }[id] = act
            cancelFlags.remove(key(parentSessionId, id))
        }
        return act
    }

    fun progress(parentSessionId: String, id: String, rounds: Int) {
        synchronized(lock) {
            val m = byParent[parentSessionId] ?: return
            val cur = m[id] ?: return
            m[id] = cur.copy(rounds = rounds)
        }
    }

    fun finish(
        parentSessionId: String,
        id: String,
        status: String,
        result: String = "",
        error: String = "",
    ) {
        var changed = false
        synchronized(lock) {
            val m = byParent[parentSessionId]
            val cur = m?.get(id)
            if (m != null && cur != null) {
                m[id] = cur.copy(
                    status = status,
                    finishedAt = System.currentTimeMillis(),
                    resultChars = result.length,
                    resultPreview = result.take(2000),
                    error = error.take(300),
                )
                changed = true
            }
            // #174 即使记录已不在，也要清掉取消标记，避免残留
            cancelFlags.remove(key(parentSessionId, id))
        }
        if (changed) persist()
    }

    fun requestCancel(parentSessionId: String, id: String) {
        synchronized(lock) { cancelFlags.add(key(parentSessionId, id)) }
    }

    fun isCancelRequested(parentSessionId: String, id: String): Boolean =
        synchronized(lock) { key(parentSessionId, id) in cancelFlags }

    fun clear(parentSessionId: String) {
        synchronized(lock) {
            byParent.remove(parentSessionId)
            cancelFlags.removeAll { it.startsWith("$parentSessionId:") }
        }
        persist()
    }

    fun clearFinished(parentSessionId: String) {
        synchronized(lock) {
            val m = byParent[parentSessionId] ?: return
            m.entries.removeAll { it.value.status != "running" }
            if (m.isEmpty()) byParent.remove(parentSessionId)
        }
        persist()
    }

    /** 清空所有会话里已结束的子代理记录（运行中的保留）。 */
    fun clearAllFinished() {
        synchronized(lock) {
            val it = byParent.entries.iterator()
            while (it.hasNext()) {
                val e = it.next()
                e.value.entries.removeAll { it.value.status != "running" }
                if (e.value.isEmpty()) it.remove()
            }
        }
        persist()
    }
}

/** 同时运行的子代理上限（父循环一轮可能并发派发多个）。 */
internal object SubagentGate {
    private val sem = java.util.concurrent.Semaphore(3, true)
    /** #52 返回是否真的拿到许可；被中断时恢复中断标志并返回 false。 */
    fun acquire(timeoutMs: Long = 0L): Boolean = try {
        if (timeoutMs <= 0L) {
            sem.acquire()
            true
        } else {
            sem.tryAcquire(timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS)
        }
    } catch (e: InterruptedException) {
        Thread.currentThread().interrupt()
        false
    } catch (t: Throwable) {
        false
    }
    fun release() {
        runCatching { sem.release() }
    }
}

internal object SubagentRunner {
    const val TOOL_NAME = "subagent"
    /** 只读沙箱允许的工具集合（纯只读：读文件、抓网页、看图）。 */
    val READONLY_TOOLS: Set<String> = setOf(
        "read_file", "fetch_url", "read_image",
        "web_search", "grep_files", "glob_files", "list_directory",
    )
    private const val MAX_ROUNDS = 8
    private val NAME_RE = Regex("^[a-z][a-z0-9-]{0,31}$")
    private val storeLock = Any()

    fun toolJson(): JSONObject = JSONObject(
        """{"type":"function","function":{"name":"subagent","description":"派发一个隔离上下文的子代理去完成聚焦子任务，只把最终汇总返回给你（中间过程不污染当前上下文）。同一轮可并行调用多个。","parameters":{"type":"object","properties":{"description":{"type":"string","description":"3-8 字任务标题"},"prompt":{"type":"string","description":"交给子代理的完整任务指令"},"name":{"type":"string","description":"可选语义短名（小写字母/数字/连字符，字母开头，会话内唯一）"},"readonly":{"type":"boolean","description":"只读沙箱：只允许 read_file、fetch_url、read_image 等只读工具，禁止写入文件和执行命令，默认 false"},"fork":{"type":"boolean","description":"继承当前会话已有轮次作为上下文，默认 false"},"resume":{"type":"string","description":"续接已有子代理上下文（传之前的子代理 id），不可与 fork 同用"},"model":{"type":"string","description":"可选，指定子代理使用的模型名，留空跟随当前模型"},"type":{"type":"string","description":"可选，子代理类型：explore / coder / plan 或自定义子代理名；留空用默认"}},"required":["description","prompt"]}}}""",
    )

    fun parseArgs(argsJson: String): SubagentSpec? {
        val obj = runCatching { JSONObject(argsJson.ifBlank { "{}" }) }.getOrNull() ?: return null
        val prompt = obj.optStringOrEmpty("prompt").trim()
        if (prompt.isEmpty()) return null
        var desc = obj.optStringOrEmpty("description").trim()
        if (desc.isEmpty()) desc = prompt.replace(Regex("\\s+"), " ").take(20)
        return SubagentSpec(
            name = obj.optStringOrEmpty("name").trim(),
            description = desc,
            prompt = prompt,
            readonly = obj.optBoolean("readonly", false),
            fork = obj.optBoolean("fork", false),
            resume = obj.optStringOrEmpty("resume").trim(),
            model = obj.optStringOrEmpty("model").trim(),
            type = obj.optStringOrEmpty("type").trim(),
        )
    }

    fun effectiveName(spec: SubagentSpec, existingIds: Set<String>, nextIndex: () -> Int): String {
        val n = spec.name
        if (n.isNotEmpty() && n != "lead" && NAME_RE.matches(n) && n !in existingIds) return n
        var guard = 0
        while (guard++ < 10_000) {
            val cand = "agent-${nextIndex()}"
            if (cand !in existingIds) return cand
        }
        return "agent-${System.nanoTime()}"
    }

    fun filterTools(readonly: Boolean): JSONArray {
        val out = JSONArray()
        for (i in 0 until OPENAI_TOOLS_JSON.length()) {
            val tool = OPENAI_TOOLS_JSON.optJSONObject(i) ?: continue
            val name = tool.optJSONObject("function")?.optStringOrEmpty("name").orEmpty()
            if (name.isEmpty() || name == TOOL_NAME) continue
            if (readonly && name !in READONLY_TOOLS) continue
            out.put(tool)
        }
        return out
    }

    fun encodeTranscripts(data: SubagentStoreData): String {
        val agents = JSONObject()
        for ((id, turns) in data.agents) {
            val arr = JSONArray()
            for (t in turns) {
                arr.put(JSONObject().put("role", t.role).put("text", t.text))
            }
            agents.put(id, JSONObject().put("turns", arr))
        }
        return JSONObject().put("next", data.next).put("agents", agents).toString()
    }

    fun decodeTranscripts(json: String): SubagentStoreData {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return SubagentStoreData()
        val next = root.optInt("next", 0)
        val agentsObj = root.optJSONObject("agents") ?: return SubagentStoreData(next)
        val map = LinkedHashMap<String, List<SubagentTurn>>()
        val keys = agentsObj.keys()
        while (keys.hasNext()) {
            val id = keys.next()
            val arr = agentsObj.optJSONObject(id)?.optJSONArray("turns") ?: continue
            val turns = ArrayList<SubagentTurn>()
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val role = o.optStringOrEmpty("role").ifEmpty { "assistant" }
                turns.add(SubagentTurn(role, o.optStringOrEmpty("text")))
            }
            map[id] = turns
        }
        return SubagentStoreData(next, map)
    }

    private fun storeFile(ctx: Context, parentSessionId: String): File {
        val safe = parentSessionId.replace(Regex("[^A-Za-z0-9._-]"), "_").ifEmpty { "session" }
        val dir = File(ctx.filesDir, "subagents").apply { mkdirs() }
        return File(dir, "$safe.json")
    }

    private fun loadFile(f: File): SubagentStoreData =
        if (!f.exists()) SubagentStoreData() else decodeTranscripts(runCatching { f.readText() }.getOrDefault(""))

    private fun saveFile(f: File, data: SubagentStoreData) {
        runCatching {
            f.parentFile?.mkdirs()
            // #173 每个子代理最多保留 60 条轮次（首条 + 最近 59 条）
            val capped = SubagentStoreData(
                next = data.next,
                agents = data.agents.mapValues { (_, turns) ->
                    if (turns.size > 60) listOf(turns.first()) + turns.takeLast(59) else turns
                },
            )
            // #172 先写临时文件再 rename，避免并发/中断写花
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.writeText(encodeTranscripts(capped))
            if (!tmp.renameTo(f)) {
                f.writeText(encodeTranscripts(capped))
                tmp.delete()
            }
        }
    }

    private fun systemPrompt(readonly: Boolean): String =
        "你是主助手派出的子代理，只负责完成交给你的聚焦子任务。prompt 里写清的任务是你的全部职责；直接做事并返回简洁、可用的结论（不要寒暄）。" +
            if (readonly) "当前为只读模式：只能调用 read_file、fetch_url、read_image 等只读工具，禁止写入文件、执行命令等改动操作。" else ""

    private fun parseSubSseLine(protocol: ProviderProtocol, line: String): ProtoDelta? {
        if (protocol == ProviderProtocol.OpenAiChat) {
            val d = parseOpenAiSseLine(line) ?: return null
            return ProtoDelta(
                content = d.content,
                reasoning = d.reasoning,
                toolCalls = d.toolCalls.map { ProtoToolCall(it.index, it.id, it.name, it.argumentsChunk) },
                finishReason = d.finishReason,
                done = d.done,
            )
        }
        return when (protocol) {
            ProviderProtocol.OpenAiResponses -> parseResponsesSseLine(line)
            ProviderProtocol.AnthropicMessages -> parseAnthropicSseLine(line)
            ProviderProtocol.Gemini -> parseGeminiSseLine(line)
            else -> null
        }
    }

    private fun initialPayload(protocol: ProviderProtocol, turns: List<SubagentTurn>, sys: String): JSONArray {
        val arr = JSONArray()
        when (protocol) {
            ProviderProtocol.OpenAiChat -> {
                arr.put(JSONObject().put("role", "system").put("content", sys))
                for (t in turns) {
                    arr.put(JSONObject().put("role", if (t.role == "user") "user" else "assistant").put("content", t.text))
                }
            }
            ProviderProtocol.OpenAiResponses -> {
                for (t in turns) {
                    val isUser = t.role == "user"
                    arr.put(
                        JSONObject().put("role", if (isUser) "user" else "assistant").put(
                            "content",
                            JSONArray().put(
                                JSONObject().put("type", if (isUser) "input_text" else "output_text").put("text", t.text),
                            ),
                        ),
                    )
                }
            }
            ProviderProtocol.AnthropicMessages -> {
                for (t in turns) {
                    arr.put(
                        JSONObject().put("role", if (t.role == "user") "user" else "assistant")
                            .put("content", JSONArray().put(JSONObject().put("type", "text").put("text", t.text))),
                    )
                }
            }
            ProviderProtocol.Gemini -> {
                for (t in turns) {
                    arr.put(
                        JSONObject().put("role", if (t.role == "user") "user" else "model")
                            .put("parts", JSONArray().put(JSONObject().put("text", t.text))),
                    )
                }
            }
        }
        return arr
    }

    private fun buildBody(
        cfg: OpenAiConfig,
        protocol: ProviderProtocol,
        payload: JSONArray,
        tools: JSONArray,
        sys: String,
    ): JSONObject = when (protocol) {
        ProviderProtocol.OpenAiChat -> JSONObject()
            .put("model", cfg.model)
            .put("stream", true)
            .put("messages", payload)
            .apply {
                // #56 空 tools 不 put，避免部分服务端拒绝空数组
                if (tools.length() > 0) {
                    put("tools", tools)
                    put("tool_choice", "auto")
                }
            }
            .put("stream_options", JSONObject().put("include_usage", true))
        ProviderProtocol.OpenAiResponses -> JSONObject()
            .put("model", cfg.model)
            .put("stream", true)
            .put("instructions", sys)
            .put("input", payload)
            .apply {
                if (tools.length() > 0) {
                    put("tools", tools)
                    put("tool_choice", "auto")
                }
                put("store", false)
                if (responsesIncludeReasoning(cfg.model)) {
                    put("include", JSONArray().put("reasoning.encrypted_content"))
                }
            }
        ProviderProtocol.AnthropicMessages -> JSONObject()
            .put("model", cfg.model)
            .put("max_tokens", if (cfg.maxTokens > 0) cfg.maxTokens else 8192)
            .put("stream", true)
            .put("system", sys)
            .put("messages", payload)
            .apply { if (tools.length() > 0) put("tools", tools) }
        ProviderProtocol.Gemini -> JSONObject()
            .put("contents", payload)
            .apply { if (tools.length() > 0) put("tools", tools) }
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", sys))))
            .put("generationConfig", JSONObject().put("maxOutputTokens", 8192))
    }.also { applyBackendParams(it, protocol, cfg) }

    private fun openSubHttpConnection(urlStr: String): HttpURLConnection {
        val c = URL(urlStr).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 60_000
        c.instanceFollowRedirects = true
        return c
    }

    private class SubToolAcc {
        var id: String = ""
        val name = StringBuilder()
        val args = StringBuilder()
        var sig: String = ""
    }

    private data class PreparedCall(val id: String, val name: String, val args: String, val sig: String = "")

    fun run(
        ctx: Context,
        parentSessionId: String,
        cfg: OpenAiConfig,
        parentHist: List<Pair<String, String>>,
        spec: SubagentSpec,
        isCancelled: () -> Boolean = { false },
        onNote: (String) -> Unit = {},
    ): String {
        if (!cfg.configured) return "子代理失败：AI 后端未配置"
        val st = SubagentConfig.load(ctx)
        if (!st.enabled) return "子代理已停用"
        if (spec.prompt.isBlank()) return "子代理失败：缺少 prompt"
        SubagentTracker.attach(ctx)
        val prof = if (spec.type.isNotBlank()) SubagentConfig.findProfile(ctx, spec.type) else null
        // #175 未知子代理类型：提示并按默认配置继续
        val unknownTypeNote = if (spec.type.isNotBlank() && prof == null) "未知子代理类型 ${spec.type}，已按默认处理" else ""
        if (unknownTypeNote.isNotEmpty()) onNote("[$unknownTypeNote]")
        fun withTypeNote(s: String): String = if (unknownTypeNote.isEmpty()) s else "$s\n[$unknownTypeNote]"
        val bothForkResume = spec.fork && spec.resume.isNotEmpty()
        val effReadonly = spec.readonly || (prof?.readonly == true)
        val modelName = spec.model.ifBlank { prof?.model.orEmpty() }.ifBlank { st.model }.ifBlank { cfg.model }
        // 子代理可单独指定模型；留空则跟随父会话当前模型
        val subCfg = cfg.copy(model = modelName)
        val file = storeFile(ctx, parentSessionId)
        val agentId: String
        val baseTurns: List<SubagentTurn>
        var reservedNext = 0
        synchronized(storeLock) {
            val data = loadFile(file)
            val existing = data.agents.keys
            if (spec.resume.isNotEmpty() && data.agents.containsKey(spec.resume)) {
                // #172 resume 优先于 fork
                agentId = spec.resume
                baseTurns = data.agents[spec.resume].orEmpty()
            } else if (spec.resume.isNotEmpty()) {
                // #172 续接不存在的 id 不再静默新建
                return "子代理续接失败：未找到 id ${spec.resume}"
            } else {
                var counter = maxOf(data.next, 1)
                val id = effectiveName(spec, existing) {
                    val v = counter
                    counter++
                    v
                }
                agentId = id
                reservedNext = counter
                baseTurns = if (spec.fork && spec.resume.isEmpty()) {
                    parentHist.filter { it.second.isNotBlank() }.map { SubagentTurn(it.first, it.second) }
                } else {
                    emptyList()
                }
                val newAgents = LinkedHashMap(data.agents)
                newAgents[agentId] = baseTurns
                saveFile(file, SubagentStoreData(maxOf(data.next, reservedNext), newAgents))
            }
        }
        if (bothForkResume) onNote("[fork 与 resume 同时给出，已按 resume 优先]")
        onNote("[子代理 $agentId 启动：${spec.description}]")
        val protocol = cfg.protocol
        val sys = systemPrompt(effReadonly) + if (prof != null && prof.prompt.isNotBlank()) "\n\n[角色]\n" + prof.prompt else ""
        val turns = baseTurns.toMutableList()
        turns.add(SubagentTurn("user", spec.prompt))
        val toolDefs = filterTools(effReadonly)
        val tools = convertChatTools(toolDefs, protocol)
        fun persistFinal(result: String) {
            synchronized(storeLock) {
                val data = loadFile(file)
                val newAgents = LinkedHashMap(data.agents)
                val saved = turns.toMutableList()
                if (result.isNotBlank()) saved.add(SubagentTurn("assistant", result))
                newAgents[agentId] = saved
                saveFile(file, SubagentStoreData(maxOf(data.next, reservedNext), newAgents))
            }
        }

        SubagentTracker.start(parentSessionId, agentId, spec.description, effReadonly, spec.fork)
        fun cancelled(): Boolean = isCancelled() || SubagentTracker.isCancelRequested(parentSessionId, agentId)

        var finalText = ""
        // #52/#53 等闸门期间每 200ms 检查取消；拿不到许可不进入执行
        var gateHeld = false
        while (!gateHeld) {
            if (cancelled()) {
                persistFinal(finalText)
                SubagentTracker.finish(parentSessionId, agentId, "cancelled", result = finalText)
                onNote("[子代理 $agentId 已取消]")
                return withTypeNote("子代理已取消")
            }
            gateHeld = SubagentGate.acquire(200L)
        }
        try {
            val payload = initialPayload(protocol, turns, sys)
            var conn: HttpURLConnection? = null
            var round = 0
            val maxRounds = if (st.normalRounds in 1..200) st.normalRounds else MAX_ROUNDS
            while (round < maxRounds) {
                if (cancelled()) {
                    runCatching { conn?.disconnect() }
                    persistFinal(finalText)
                    SubagentTracker.finish(parentSessionId, agentId, "cancelled", result = finalText)
                    onNote("[子代理 $agentId 已取消]")
                    return withTypeNote(finalText.ifBlank { "子代理已取消" })
                }
                round++
                SubagentTracker.progress(parentSessionId, agentId, round)
                val body = buildBody(subCfg, protocol, payload, tools, sys)
                if (st.thinking != "auto") {
                    when (protocol) {
                        ProviderProtocol.OpenAiResponses -> body.put("reasoning", JSONObject().put("effort", st.thinking))
                        ProviderProtocol.AnthropicMessages -> {
                            val budget = when (st.thinking) { "low" -> 1024; "medium" -> 4096; else -> 8192 }
                            body.put("thinking", JSONObject().put("type", "enabled").put("budget_tokens", budget))
                            // #56 max_tokens 必须大于 budget_tokens，留出正文空间
                            body.put("max_tokens", maxOf(subCfg.maxTokens, budget + 4096))
                        }
                        ProviderProtocol.OpenAiChat -> body.put("reasoning_effort", st.thinking)
                        ProviderProtocol.Gemini -> {
                            val g = body.optJSONObject("generationConfig")
                                ?: JSONObject().also { body.put("generationConfig", it) }
                            g.put(
                                "thinkingConfig",
                                JSONObject().put(
                                    "thinkingBudget",
                                    when (st.thinking) { "low" -> 1024; "medium" -> 4096; else -> 8192 },
                                ),
                            )
                        }
                        else -> {}
                    }
                }
                if (protocol == ProviderProtocol.AnthropicMessages && st.thinking != "auto") {
                    body.remove("temperature")
                }
                if (protocol == ProviderProtocol.Gemini && tools.length() > 0) {
                    body.put(
                        "toolConfig",
                        JSONObject().put("functionCallingConfig", JSONObject().put("mode", "AUTO")),
                    )
                }
                val url = protoEndpoint(subCfg.baseUrl, protocol, subCfg.model)
                val c = openSubHttpConnection(url)
                conn = c
                val toolAcc = sortedMapOf<Int, SubToolAcc>()
                val roundText = StringBuilder()
                val roundReasoning = StringBuilder()
                val roundThinking = StringBuilder()
                val roundThinkingSig = StringBuilder()
                try {
                    c.requestMethod = "POST"
                    c.doOutput = true
                    c.useCaches = false
                    applyProtoHeaders(c, cfg.apiKey, protocol)
                    c.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                    val code = c.responseCode
                    if (code !in 200..299) {
                        val err = runCatching {
                            (c.errorStream ?: c.inputStream).bufferedReader().use { it.readText() }
                        }.getOrDefault("")
                        val errText = runCatching {
                            val o = JSONObject(err)
                            val e = o.optJSONObject("error")
                            e?.optStringOrEmpty("message").orEmpty().ifEmpty { o.optStringOrEmpty("message") }
                        }.getOrNull().orEmpty().ifEmpty { err.trim() }
                        val errMsg = "HTTP $code ${errText.take(200)}"
                        persistFinal(finalText)
                        SubagentTracker.finish(parentSessionId, agentId, "failed", error = errMsg)
                        onNote("[子代理 $agentId 失败]")
                        return withTypeNote("子代理失败：$errMsg")
                    }
                    val reader = c.inputStream.bufferedReader()
                    try {
                        while (true) {
                            if (cancelled()) {
                                runCatching { c.disconnect() }
                                break
                            }
                            val line = reader.readLine() ?: break
                            val d = parseSubSseLine(protocol, line) ?: continue
                            if (d.reasoning.isNotEmpty()) roundReasoning.append(d.reasoning)
                            if (d.thinkingSignature.isNotEmpty()) roundThinkingSig.append(d.thinkingSignature)
                            if (d.done) break
                            if (d.content.isNotEmpty()) roundText.append(d.content)
                            if (d.reasoning.isNotEmpty()) roundThinking.append(d.reasoning)
                            for (tc in d.toolCalls) {
                                val acc = toolAcc.getOrPut(tc.index) { SubToolAcc() }
                                if (tc.id.isNotEmpty()) acc.id = tc.id
                                if (tc.name.isNotEmpty() && acc.name.isEmpty()) acc.name.append(tc.name)
                                if (tc.argsChunk.isNotEmpty()) acc.args.append(tc.argsChunk)
                                if (tc.thoughtSignature.isNotEmpty()) acc.sig = tc.thoughtSignature
                            }
                        }
                    } finally {
                        runCatching { reader.close() }
                    }
                } finally {
                    runCatching { c.disconnect() }
                    conn = null
                }
                if (cancelled()) {
                    persistFinal(finalText)
                    SubagentTracker.finish(parentSessionId, agentId, "cancelled", result = finalText)
                    onNote("[子代理 $agentId 已取消]")
                    return withTypeNote(roundText.toString().ifBlank { "子代理已取消" })
                }
                if (roundText.isNotBlank()) finalText = roundText.toString()
                val calls = ArrayList<PreparedCall>()
                for ((idx, acc) in toolAcc) {
                    val name = acc.name.toString().trim()
                    if (name.isEmpty()) continue
                    val id = acc.id.ifBlank { "sub_call_${round}_$idx" }
                    calls.add(PreparedCall(id, name, acc.args.toString().ifBlank { "{}" }, acc.sig))
                }
                if (calls.isEmpty()) {
                    val result = roundText.toString().ifBlank { finalText }.trim().ifEmpty { "(子代理未返回内容)" }
                    persistFinal(result)
                    SubagentTracker.finish(parentSessionId, agentId, "done", result = result)
                    onNote("[子代理 $agentId 完成（${result.length} 字）]")
                    return withTypeNote(result)
                }
                when (protocol) {
                    ProviderProtocol.OpenAiChat -> {
                        val tcs = JSONArray()
                        for (call in calls) {
                            tcs.put(
                                JSONObject().put("id", call.id).put("type", "function")
                                    .put("function", JSONObject().put("name", call.name).put("arguments", call.args)),
                            )
                        }
                        val msg = JSONObject().put("role", "assistant").put("content", roundText.toString()).put("tool_calls", tcs)
                        if (shouldReplayReasoning(subCfg.model, roundReasoning.toString())) {
                            msg.put("reasoning_content", roundReasoning.toString())
                        }
                        payload.put(msg)
                    }
                    ProviderProtocol.OpenAiResponses -> {
                        if (roundText.isNotBlank()) {
                            payload.put(
                                JSONObject().put("role", "assistant").put(
                                    "content",
                                    JSONArray().put(
                                        JSONObject().put("type", "output_text").put("text", roundText.toString()),
                                    ),
                                ),
                            )
                        }
                        for (call in calls) {
                            payload.put(
                                JSONObject().put("type", "function_call")
                                    .put("call_id", call.id).put("name", call.name).put("arguments", call.args),
                            )
                        }
                    }
                    ProviderProtocol.AnthropicMessages -> {
                        val content = JSONArray()
                        if (roundThinkingSig.isNotBlank()) {
                            content.put(
                                JSONObject().put("type", "thinking")
                                    .put("thinking", roundThinking.toString())
                                    .put("signature", roundThinkingSig.toString()),
                            )
                        }
                        if (roundText.isNotBlank()) {
                            content.put(JSONObject().put("type", "text").put("text", roundText.toString()))
                        }
                        for (call in calls) {
                            val inputObj = runCatching { JSONObject(call.args) }.getOrElse { JSONObject() }
                            content.put(
                                JSONObject().put("type", "tool_use").put("id", call.id)
                                    .put("name", call.name).put("input", inputObj),
                            )
                        }
                        payload.put(JSONObject().put("role", "assistant").put("content", content))
                    }
                    ProviderProtocol.Gemini -> {
                        val parts = JSONArray()
                        if (roundText.isNotBlank()) parts.put(JSONObject().put("text", roundText.toString()))
                        for (call in calls) {
                            val argsObj = runCatching { JSONObject(call.args) }.getOrElse { JSONObject() }
                            val part = JSONObject().put(
                                "functionCall",
                                JSONObject().put("name", call.name).put("args", argsObj),
                            )
                            if (call.sig.isNotBlank()) part.put("thoughtSignature", call.sig)
                            parts.put(part)
                        }
                        payload.put(JSONObject().put("role", "model").put("parts", parts))
                    }
                }
                val outputs = ArrayList<Pair<String, String>>() // (name, out)
                for (call in calls) {
                    val argsObj = runCatching { JSONObject(call.args.ifBlank { "{}" }) }.getOrNull()
                    val out = when {
                        effReadonly && call.name !in READONLY_TOOLS -> "只读模式禁止该工具：${call.name}"
                        call.name == TOOL_NAME -> "子代理不能再调用 subagent"
                        argsObj == null -> "[ARG] 工具参数不是合法 JSON：${call.args.take(120)}"
                        else -> {
                            // #58 子代理执行同样受审批约束（危险工具在非 always-proceed 下需用户确认）
                            val agy = (AppCtx.get() as? AgyApp)?.session
                            val target = agy?.sessionOf(parentSessionId)
                            if (agy != null && LocalMcpServer.shouldApproveTool(target?.permission, call.name)) {
                                if (LocalMcpServer.requestToolApproval(call.name, argsObj, agy, target)) {
                                    executeToolDirect(call.name, call.args)
                                } else {
                                    "[PERM] 用户拒绝了该操作，或等待确认超时。"
                                }
                            } else {
                                executeToolDirect(call.name, call.args)
                            }
                        }
                    }
                    outputs.add(call.name to out)
                    when (protocol) {
                        ProviderProtocol.OpenAiChat -> payload.put(
                            JSONObject().put("role", "tool").put("tool_call_id", call.id).put("content", out),
                        )
                        ProviderProtocol.OpenAiResponses -> payload.put(
                            JSONObject().put("type", "function_call_output").put("call_id", call.id).put("output", out),
                        )
                        else -> {}
                    }
                }
                // read_image 看图回传（子代理与主循环同一套规则）
                fun imageOuts(): List<Triple<String, ByteArray, String>> = buildList {
                    for ((_, out) in outputs) {
                        val path = toolImagePath(out) ?: continue
                        val img = readImageFile(path) ?: continue
                        add(Triple(path, img.first, img.second))
                    }
                }
                when (protocol) {
                    ProviderProtocol.OpenAiChat -> {
                        for ((path, bytes, mime) in imageOuts()) {
                            val b64 = encodeBase64NoWrap(bytes)
                            val parts = JSONArray()
                            parts.put(JSONObject().put("type", "text").put("text", "[工具返回的图片] $path"))
                            parts.put(
                                JSONObject().put("type", "image_url")
                                    .put("image_url", JSONObject().put("url", "data:$mime;base64,$b64")),
                            )
                            payload.put(JSONObject().put("role", "user").put("content", parts))
                        }
                    }
                    ProviderProtocol.OpenAiResponses -> {
                        for ((path, bytes, mime) in imageOuts()) {
                            val b64 = encodeBase64NoWrap(bytes)
                            val content = JSONArray()
                            content.put(JSONObject().put("type", "input_text").put("text", "[工具返回的图片] $path"))
                            content.put(
                                JSONObject().put("type", "input_image")
                                    .put("image_url", "data:$mime;base64,$b64"),
                            )
                            payload.put(JSONObject().put("role", "user").put("content", content))
                        }
                    }
                    ProviderProtocol.AnthropicMessages -> {
                        val content = JSONArray()
                        var idx = 0
                        for (call in calls) {
                            content.put(
                                JSONObject().put("type", "tool_result").put("tool_use_id", call.id)
                                    .put("content", outputs[idx].second),
                            )
                            idx++
                        }
                        payload.put(JSONObject().put("role", "user").put("content", content))
                        for ((path, bytes, mime) in imageOuts()) {
                            val b64 = encodeBase64NoWrap(bytes)
                            val imgContent = JSONArray()
                            imgContent.put(JSONObject().put("type", "text").put("text", "[工具返回的图片] $path"))
                            imgContent.put(
                                JSONObject().put("type", "image")
                                    .put(
                                        "source",
                                        JSONObject().put("type", "base64")
                                            .put("media_type", mime).put("data", b64),
                                    ),
                            )
                            payload.put(JSONObject().put("role", "user").put("content", imgContent))
                        }
                    }
                    ProviderProtocol.Gemini -> {
                        val parts = JSONArray()
                        for ((name, out) in outputs) {
                            parts.put(
                                JSONObject().put(
                                    "functionResponse",
                                    JSONObject().put("name", name).put("response", JSONObject().put("output", out)),
                                ),
                            )
                        }
                        for ((path, bytes, mime) in imageOuts()) {
                            val b64 = encodeBase64NoWrap(bytes)
                            parts.put(JSONObject().put("text", "[工具返回的图片] $path"))
                            parts.put(
                                JSONObject().put(
                                    "inlineData",
                                    JSONObject().put("mimeType", mime).put("data", b64),
                                ),
                            )
                        }
                        payload.put(JSONObject().put("role", "user").put("parts", parts))
                    }
                    else -> {}
                }
            }
            val result = finalText.trim().ifEmpty { "(子代理未返回内容)" }
            persistFinal(result)
            SubagentTracker.finish(parentSessionId, agentId, "done", result = result)
            onNote("[子代理 $agentId 完成（${result.length} 字）]")
            return withTypeNote(result)
        } catch (t: Throwable) {
            val msg = t.message ?: t.javaClass.simpleName
            persistFinal(finalText)
            SubagentTracker.finish(parentSessionId, agentId, "failed", error = msg)
            onNote("[子代理 $agentId 失败]")
            return withTypeNote("子代理失败：$msg")
        } finally {
            if (gateHeld) SubagentGate.release()
        }
    }
}
