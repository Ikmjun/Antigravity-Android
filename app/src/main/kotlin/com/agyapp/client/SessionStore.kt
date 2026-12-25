package com.agyapp.client

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * 会话表：一个会话持有历史与配置，一个 run 持有一次执行。
 *
 * 落盘结构（从 v0.3 起）：
 * ```
 * filesDir/sessions/index.json      {"ids":[…],"current":"…"}
 * filesDir/sessions/<会话id>.json    单个会话（含全部消息）
 * ```
 * 老版本的单文件 `filesDir/sessions.json` 会在第一次加载时自动迁移成上面的结构，
 * 并改名为 `sessions.json.bak`（不删，留作兜底）。
 *
 * 这么改的原因：以前每次保存都要把所有会话拼成一个十几 MB 的 JSON 再整份覆盖，
 * 既慢又危险（写一半被杀就全没了）。现在只重写真正变动的那一个会话文件，
 * 并且全部走「写 tmp → rename」的原子替换。
 */
internal fun Session.displayTitle(): String =
    customTitle?.trim()?.takeIf { it.isNotEmpty() } ?: title

data class Session(
    val id: String,
    var title: String,
    var createdAt: Long,
    var updatedAt: Long,
    var agyId: String? = null,
    var workspace: Int = 0,
    var model: String? = null,
    /** 会话级权限覆盖：null 表示跟随全局权限模式 */
    var permission: String? = null,
    var turns: List<Turn> = emptyList(),
    var contextUsed: Int = 0,
    var contextLimit: Int = 1_000_000,
    val pinned: Boolean = false,
    val archived: Boolean = false,
    /** 该会话是在哪个 AI 后端上建立的（见 Backends.kt；空串兼容旧数据 → 按 agy 处理）。 */
    var backend: String = "",
    /**
     * 每个后端各自的 ACP 会话 id（backendId → sessionId）。
     * agy 与 Codex 来回切换时，各自应回到自己原来的 ACP 会话继续聊，不能互相覆盖——
     * 以前只有一个 agyId：切到 Codex 就把 agy 的 id 覆盖了，切回 agy 时只能新建会话、上下文全丢。
     */
    var backendSessions: Map<String, String> = emptyMap(),
    /** 每个后端各自的模型选择（backendId → modelId），避免切回某后端时拿到另一个后端的模型名 */
    var backendModels: Map<String, String> = emptyMap(),
    /** 用户自定义标题（重命名）；null 或空表示沿用自动生成的 title。 */
    var customTitle: String? = null,
    /**
     * 该会话第一次建 ACP 会话时用的工作区（host 路径），之后永远用它去 session/load。
     * Claude / Gemini / Qwen / Pi 都是按「工作区」分目录存会话的：换了工作区就找不到会话，
     * 表现为「切回来读不了上下文」。钉住 cwd 之后，切不切工作区都能续上。
     */
    var cwdHost: String = "",
    /** 用户自定义标签（抽屉里显示前两个，可用于搜索匹配）。 */
    var tags: List<String> = emptyList(),
)

class SessionStore(private val legacyFile: File) {

    private val dir = File(legacyFile.parentFile, "sessions")
    private val indexFile = File(dir, "index.json")

    /** 上次写盘时每个会话的指纹：内容没变就跳过重写。 */
    private val fingerprints = HashMap<String, Int>()

    /** #17 上次写盘时的会话 id 集合与 index.json 文本：没变就不重写 index、不扫目录。 */
    private val knownIds = HashSet<String>()
    private var lastIndexText: String? = null

    fun load(): Pair<List<Session>, String?> {
        migrateLegacyIfNeeded()
        if (!indexFile.exists()) return emptyList<Session>() to null
        return runCatching {
            val idx = JSONObject(indexFile.readText())
            val ids = idx.optJSONArray("ids") ?: JSONArray()
            val list = ArrayList<Session>(ids.length())
            for (i in 0 until ids.length()) {
                val id = ids.optString(i)
                if (id.isEmpty()) continue
                val f = File(dir, "$id.json")
                if (!f.exists()) continue
                val sess = runCatching { parseSession(JSONObject(f.readText())) }.getOrNull() ?: continue
                fingerprints[sess.id] = fingerprint(sess)
                list.add(sess)
            }
            list to idx.optString("current").ifEmpty { null }
        }.getOrDefault(emptyList<Session>() to null)
    }

    /** 解析一份旧的 sessions.json 文本（导入用）。 */
    fun loadFromText(text: String): List<Session> = parseLegacy(text).first

    /** 把会话列表导出成一份自包含 JSON（与导入用 parseLegacy 同一格式：{"sessions":[...],"current":"..."}）。 */
    fun exportText(sessions: List<Session>, currentId: String?): String {
        val arr = JSONArray()
        sessions.forEach { arr.put(sessionTo(it)) }
        return JSONObject()
            .put("app", "agyapp")
            .put("kind", "sessions")
            .put("exportedAt", System.currentTimeMillis())
            .put("sessions", arr)
            .put("current", currentId ?: "")
            .toString(2)
    }

    fun save(sessions: List<Session>, currentId: String?) {
        runCatching {
            dir.mkdirs()
            val keep = HashSet<String>(sessions.size)
            sessions.forEach { s ->
                keep.add(s.id)
                val target = File(dir, "${s.id}.json")
                val fp = fingerprint(s)
                if (fingerprints[s.id] == fp && target.exists()) return@forEach
                writeAtomic(target, sessionTo(s).toString())
                fingerprints[s.id] = fp
            }
            // #17 index.json 只在 id 列表 / 当前会话变化时重写（原来每次保存都写一遍）
            val ids = JSONArray()
            sessions.forEach { ids.put(it.id) }
            val indexText = JSONObject().put("ids", ids).put("current", currentId ?: "").toString()
            if (indexText != lastIndexText) {
                // 会话集合变了才扫目录清掉已删除的会话文件
                if (knownIds != keep) {
                    dir.listFiles { f -> f.isFile && f.name.endsWith(".json") && f.name != "index.json" }
                        ?.forEach { f ->
                            val id = f.name.removeSuffix(".json")
                            if (id !in keep) {
                                f.delete()
                                fingerprints.remove(id)
                            }
                        }
                }
                writeAtomic(indexFile, indexText)
                lastIndexText = indexText
                knownIds.clear()
                knownIds.addAll(keep)
            }
        }
    }

    // ---------- 内部 ----------

    /** 写 tmp 再 rename：避免进程被杀 / 断电时留下半截文件。 */
    private fun writeAtomic(target: File, text: String) {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, target.name + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(target)) {
            target.delete()
            tmp.renameTo(target)
        }
    }

    /** 会话的变更指纹：更新时间 + 消息数 + 末条消息长度，够用来判断「要不要重写」。 */
    /**
     * #16 内容指纹：原来只看「最后一条的长度」，同为长度但内容变了会漏写、改中间某条也不触发。
     * 现在把全部 turn 的 data class hashCode 滚进来（在保存线程算，不占主线程）。
     */
    private fun fingerprint(s: Session): Int {
        var h = 17
        h = 31 * h + s.title.hashCode()
        h = 31 * h + (s.customTitle ?: "").hashCode()
        h = 31 * h + (s.agyId ?: "").hashCode()
        h = 31 * h + (s.permission ?: "").hashCode()
        h = 31 * h + (s.model ?: "").hashCode()
        h = 31 * h + s.backend.hashCode()
        h = 31 * h + s.backendSessions.hashCode()
        h = 31 * h + s.backendModels.hashCode()
        h = 31 * h + s.cwdHost.hashCode()
        h = 31 * h + s.tags.hashCode()
        h = 31 * h + s.workspace
        h = 31 * h + s.contextUsed
        h = 31 * h + s.contextLimit
        h = 31 * h + (if (s.pinned) 1 else 0)
        h = 31 * h + (if (s.archived) 1 else 0)
        h = 31 * h + s.updatedAt.hashCode()
        h = 31 * h + s.turns.size
        for (t in s.turns) h = 31 * h + t.hashCode()
        return h
    }

    private fun migrateLegacyIfNeeded() {
        if (!legacyFile.exists() || indexFile.exists()) return
        runCatching {
            val (sessions, current) = parseLegacy(legacyFile.readText())
            save(sessions, current)
            legacyFile.renameTo(File(legacyFile.parentFile, legacyFile.name + ".bak"))
        }
    }

    private fun parseLegacy(text: String): Pair<List<Session>, String?> = runCatching {
        val root = JSONObject(text)
        val arr = root.optJSONArray("sessions") ?: JSONArray()
        val list = ArrayList<Session>(arr.length())
        for (i in 0 until arr.length()) {
            parseSession(arr.optJSONObject(i) ?: continue)?.let { list.add(it) }
        }
        list to root.optString("current").ifEmpty { null }
    }.getOrDefault(emptyList<Session>() to null)

    private fun sessionTo(s: Session): JSONObject {
        val turns = JSONArray()
        s.turns.forEach { turns.put(turnTo(it)) }
        return JSONObject()
            .put("id", s.id)
            .put("title", s.title)
            .put("customTitle", s.customTitle ?: "")
            .put("createdAt", s.createdAt)
            .put("updatedAt", s.updatedAt)
            .put("agyId", s.agyId ?: "")
            .put("workspace", s.workspace)
            .put("model", s.model ?: "")
            .put("permission", s.permission ?: "")
            .put("contextUsed", s.contextUsed)
            .put("contextLimit", s.contextLimit)
            .put("pinned", s.pinned)
            .put("archived", s.archived)
            .put("backend", s.backend)
            .put("backendSessions", mapToJson(s.backendSessions))
            .put("backendModels", mapToJson(s.backendModels))
            .put("cwdHost", s.cwdHost)
            .put("tags", JSONArray().apply { s.tags.forEach { put(it) } })
            .put("turns", turns)
    }

    private fun mapToJson(m: Map<String, String>): JSONObject {
        val jo = JSONObject()
        m.forEach { (k, v) -> if (k.isNotEmpty() && v.isNotEmpty()) jo.put(k, v) }
        return jo
    }

    private fun parseSession(o: JSONObject): Session {
        val turns = ArrayList<Turn>()
        o.optJSONArray("turns")?.let { ta ->
            for (j in 0 until ta.length()) {
                ta.optJSONObject(j)?.let { turns.add(turnFrom(it)) }
            }
        }
        return Session(
            id = o.optString("id").ifEmpty { UUID.randomUUID().toString() },
            title = o.optString("title", "新对话"),
            createdAt = o.optLong("createdAt", 0L),
            updatedAt = o.optLong("updatedAt", 0L),
            agyId = o.optString("agyId").ifEmpty { null },
            workspace = o.optInt("workspace"),
            model = o.optString("model").ifEmpty { null },
            permission = o.optString("permission").ifEmpty { null },
            turns = turns,
            contextUsed = o.optInt("contextUsed", 0),
            contextLimit = o.optInt("contextLimit", 1_000_000).coerceAtLeast(1),
            pinned = o.optBoolean("pinned", false),
            archived = o.optBoolean("archived", false),
            backend = o.optString("backend").ifEmpty { "agy" },
            backendSessions = o.optJSONObject("backendSessions")?.let { jo ->
                buildMap { jo.keys().forEach { k -> jo.optString(k).takeIf { it.isNotEmpty() }?.let { put(k, it) } } }
            } ?: emptyMap(),
            backendModels = o.optJSONObject("backendModels")?.let { jo ->
                buildMap { jo.keys().forEach { k -> jo.optString(k).takeIf { it.isNotEmpty() }?.let { put(k, it) } } }
            } ?: emptyMap(),
            cwdHost = o.optString("cwdHost"),
            customTitle = o.optString("customTitle").trim().ifEmpty { null },
            tags = run {
                val arr = o.optJSONArray("tags") ?: return@run emptyList()
                buildList {
                    for (i in 0 until arr.length()) {
                        val v = arr.optString(i).trim()
                        if (v.isNotEmpty()) add(v)
                    }
                }
            },
        )
    }

    private fun turnTo(t: Turn): JSONObject {
        val tools = JSONArray()
        t.tools.forEach { c ->
            tools.put(
                JSONObject()
                    .put("name", c.name)
                    .put("detail", c.detail)
                    // 工具输出动辄几十 KB（20 步就是几百 KB），落盘截断，避免会话文件无限膨胀
                    .put("output", clampText(c.output, TOOL_OUTPUT_LIMIT))
                    .put("failed", c.failed)
                    .put("expanded", c.expanded)
                    .put("imagePath", c.imagePath ?: ""),
            )
        }
        val changed = JSONArray()
        t.changedFiles.forEach { changed.put(it) }
        val imgs = JSONArray()
        t.imagePaths.forEach { imgs.put(it) }
        val filesArr = JSONArray()
        t.files.forEach { f ->
            filesArr.put(
                JSONObject()
                    .put("name", f.name)
                    .put("sizeBytes", f.sizeBytes)
                    .put("mime", f.mime)
                    .put("path", f.path),
            )
        }
        val arts = JSONArray()
        t.artifacts.forEach { arts.put(it) }
        return JSONObject()
            .put("id", t.id)
            .put("role", t.role.name)
            // 落盘前再兜一次截断：防止旧数据 / 其他写入路径把超长流式文本写进会话文件
            .put("text", clampStreamText(t.text))
            .put("meta", t.meta)
            .put("imagePath", t.imagePath ?: "")
            .put("imagePaths", imgs)
            .put("files", filesArr)
            .put("thought", t.thought)
            .put("thoughtText", clampStreamText(t.thoughtText))
            .put("runId", t.runId)
            .put("status", t.status.name)
            .put("changedFiles", changed)
            .put("artifacts", arts)
            .put("snapshotRef", t.snapshotRef)
            .put("snapshotHost", t.snapshotHost)
            .put("reverted", t.reverted)
            .put("tools", tools)
    }

    private fun turnFrom(o: JSONObject): Turn {
        val tools = mutableListOf<ToolCall>()
        o.optJSONArray("tools")?.let { ta ->
            for (j in 0 until ta.length()) {
                val c = ta.getJSONObject(j)
                tools.add(
                    ToolCall(
                        name = c.optString("name"),
                        detail = c.optString("detail"),
                        output = c.optString("output"),
                        running = false,
                        failed = c.optBoolean("failed"),
                        expanded = c.optBoolean("expanded"),
                        imagePath = c.optString("imagePath").ifEmpty { null },
                    ),
                )
            }
        }
        val changedFiles = mutableListOf<String>()
        o.optJSONArray("changedFiles")?.let { ca ->
            for (j in 0 until ca.length()) {
                val f = ca.optString(j)
                if (f.isNotEmpty()) changedFiles.add(f)
            }
        }
        val imagePaths = mutableListOf<String>()
        o.optJSONArray("imagePaths")?.let { ia ->
            for (j in 0 until ia.length()) {
                val p = ia.optString(j)
                if (p.isNotEmpty()) imagePaths.add(p)
            }
        }
        val files = mutableListOf<TurnFileAttachment>()
        o.optJSONArray("files")?.let { fa ->
            for (j in 0 until fa.length()) {
                val fo = fa.optJSONObject(j) ?: continue
                val path = fo.optString("path")
                if (path.isNotEmpty()) {
                    files.add(
                        TurnFileAttachment(
                            name = fo.optString("name", "文件"),
                            sizeBytes = fo.optLong("sizeBytes", 0L),
                            mime = fo.optString("mime", "application/octet-stream"),
                            path = path,
                        ),
                    )
                }
            }
        }
        val artifacts = mutableListOf<String>()
        o.optJSONArray("artifacts")?.let { aa ->
            for (j in 0 until aa.length()) {
                val p = aa.optString(j)
                if (p.isNotEmpty()) artifacts.add(p)
            }
        }
        return Turn(
            role = runCatching { Role.valueOf(o.optString("role", "Agent")) }.getOrDefault(Role.Agent),
            text = o.optString("text"),
            meta = o.optString("meta"),
            tools = tools,
            thought = o.optInt("thought"),
            thoughtText = o.optString("thoughtText"),
            imagePath = o.optString("imagePath").ifEmpty { null },
            imagePaths = imagePaths,
            files = files,
            runId = o.optString("runId"),
            status = runCatching { RunStatus.valueOf(o.optString("status", "FINISHED")) }
                .getOrDefault(RunStatus.FINISHED),
            changedFiles = changedFiles,
            artifacts = artifacts,
            snapshotRef = o.optString("snapshotRef"),
            snapshotHost = o.optString("snapshotHost"),
            reverted = o.optBoolean("reverted"),
            // 老数据没有 id，这里补一个并随下次保存落盘；稳定 id 是列表 key 的前提
            id = o.optString("id").ifEmpty { UUID.randomUUID().toString() },
        )
    }

    private fun clampText(text: String, limit: Int): String =
        if (text.length <= limit) text else text.take(limit) + "\n…（已截断）"

    private companion object {
        const val TOOL_OUTPUT_LIMIT = 6000
    }
}
