package com.agyapp.client

import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

private fun JSONObject.str(key: String): String? = if (isNull(key)) null else optString(key, "")
private fun JSONArray.str(i: Int): String? = if (isNull(i)) null else optString(i, "")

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
    /** 每个后端已同步到的最后一个 Turn.id（backendId → turnId），切后端/重建时按差集补齐上下文 */
    var backendCursor: Map<String, String> = emptyMap(),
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
        cleanupTmpFiles()
        if (!dir.isDirectory) return emptyList<Session>() to null
        val idxText = if (indexFile.exists()) runCatching { indexFile.readText() }.getOrNull() else null
        val idx = idxText?.let { runCatching { JSONObject(it) }.getOrNull() }
        if (idx == null) {
            // index.json 缺失或解析失败：扫描目录里的会话文件重建，不删除任何文件
            val rebuilt = rebuildFromDir()
            if (rebuilt.first.isEmpty()) {
                if (idxText != null) Log.w("SessionStore", "index.json 解析失败，且目录里没有可用的会话文件")
                return emptyList<Session>() to null
            }
            val ids = JSONArray()
            rebuilt.first.forEach { ids.put(it.id) }
            val newIndex = JSONObject().put("ids", ids).put("current", rebuilt.second ?: "").toString()
            if (writeAtomic(indexFile, newIndex)) lastIndexText = newIndex
            knownIds.clear()
            knownIds.addAll(rebuilt.first.map { it.id })
            Log.w("SessionStore", "已从 ${rebuilt.first.size} 个会话文件重建 index.json")
            return rebuilt
        }
        return runCatching {
            val ids = idx.optJSONArray("ids") ?: JSONArray()
            val list = ArrayList<Session>(ids.length())
            for (i in 0 until ids.length()) {
                val id = ids.str(i)?.takeIf { it.isNotEmpty() } ?: continue
                val f = File(dir, "$id.json")
                if (!f.exists()) continue
                val sess = runCatching { parseSession(JSONObject(f.readText())) }.getOrNull()
                if (sess == null) {
                    quarantineCorrupt(f)
                    Log.w("SessionStore", "会话 $id 解析失败，原文件已改名保留为 .corrupt")
                    continue
                }
                fingerprints[sess.id] = fingerprint(sess)
                list.add(sess)
            }
            knownIds.clear()
            knownIds.addAll(list.map { it.id })
            lastIndexText = idxText
            list to idx.str("current")?.takeIf { it.isNotEmpty() }
        }.getOrElse {
            Log.w("SessionStore", "load 失败：${it.message ?: it.javaClass.simpleName}")
            emptyList<Session>() to null
        }
    }

    /** 删除上次写到一半留下的临时文件（*.tmp*）。 */
    private fun cleanupTmpFiles() {
        runCatching {
            dir.listFiles { f -> f.isFile && f.name.contains(".tmp") }?.forEach { f ->
                if (f.delete()) Log.w("SessionStore", "清理残留临时文件 ${f.name}")
            }
        }
    }

    /** 把损坏的会话文件改名留存，避免丢掉还能人工恢复的数据。 */
    private fun quarantineCorrupt(f: File) {
        runCatching {
            val bad = File(f.parentFile, f.name + ".corrupt")
            if (bad.exists()) bad.delete()
            if (!f.renameTo(bad)) f.copyTo(bad, overwrite = true)
        }
    }

    /** 扫描目录里的会话文件重建列表（index.json 缺失/损坏时兜底）。 */
    private fun rebuildFromDir(): Pair<List<Session>, String?> {
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".json") && f.name != "index.json" }.orEmpty()
        val list = ArrayList<Session>(files.size)
        for (f in files) {
            val sess = runCatching { parseSession(JSONObject(f.readText())) }.getOrNull()
            if (sess == null) {
                quarantineCorrupt(f)
                Log.w("SessionStore", "扫描时跳过损坏会话 ${f.name}")
                continue
            }
            fingerprints[sess.id] = fingerprint(sess)
            list.add(sess)
        }
        list.sortByDescending { it.updatedAt }
        return list to list.firstOrNull()?.id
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
        try {
            dir.mkdirs()
            val keep = HashSet<String>(sessions.size)
            var failed = 0
            val failedIds = ArrayList<String>()
            sessions.forEach { s ->
                keep.add(s.id)
                val target = File(dir, "${s.id}.json")
                val fp = fingerprint(s)
                if (fingerprints[s.id] == fp && target.exists()) return@forEach
                val ok = runCatching { writeAtomic(target, sessionTo(s).toString()) }.getOrDefault(false)
                if (ok) {
                    fingerprints[s.id] = fp
                } else {
                    failed++
                    if (failedIds.size < 3) failedIds.add(s.id)
                    Log.w("SessionStore", "写入会话 ${s.id} 失败")
                }
            }
            if (failed > 0) {
                Log.w("SessionStore", "save 有 $failed 个会话写入失败：$failedIds")
            }
            // #17 index.json 只在 id 列表 / 当前会话变化时重写（原来每次保存都写一遍）
            val ids = JSONArray()
            sessions.forEach { ids.put(it.id) }
            val indexText = JSONObject().put("ids", ids).put("current", currentId ?: "").toString()
            if (indexText != lastIndexText) {
                // 会话集合变了：只清掉已不在 keep 里的指纹；磁盘上的孤儿文件保留不删，仅告警
                if (knownIds != keep) {
                    val stale = fingerprints.keys.filter { it !in keep }
                    stale.forEach { fingerprints.remove(it) }
                    val orphans = dir.listFiles { f -> f.isFile && f.name.endsWith(".json") && f.name != "index.json" }
                        ?.map { it.name.removeSuffix(".json") }
                        ?.filter { it !in keep }
                        .orEmpty()
                    if (orphans.isNotEmpty()) {
                        Log.w("SessionStore", "保留 ${orphans.size} 个未在列表中的会话文件（不自动删除）")
                    }
                }
                if (writeAtomic(indexFile, indexText)) {
                    lastIndexText = indexText
                    knownIds.clear()
                    knownIds.addAll(keep)
                } else {
                    Log.w("SessionStore", "写入 index.json 失败")
                }
            }
        } catch (t: Throwable) {
            Log.w("SessionStore", "save 异常：${t.message ?: t.javaClass.simpleName}")
        }
    }

    // ---------- 内部 ----------

    /** 写唯一临时文件 + fsync 再 rename：失败时保留原文件，只清理临时文件。 */
    private fun writeAtomic(target: File, text: String): Boolean {
        target.parentFile?.mkdirs()
        val tmp = File(target.parentFile, target.name + ".tmp." + UUID.randomUUID())
        return try {
            FileOutputStream(tmp).use { out ->
                out.write(text.toByteArray(Charsets.UTF_8))
                out.flush()
                out.fd.sync()
            }
            if (tmp.renameTo(target)) {
                true
            } else {
                runCatching { tmp.delete() }
                false
            }
        } catch (t: Throwable) {
            runCatching { tmp.delete() }
            Log.w("SessionStore", "写 ${target.name} 失败：${t.message ?: t.javaClass.simpleName}")
            false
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
        h = 31 * h + s.backendCursor.hashCode()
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
        list to root.str("current")?.takeIf { it.isNotEmpty() }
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
            .put("backendCursor", mapToJson(s.backendCursor))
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
            id = o.str("id")?.takeIf { it.isNotEmpty() && it != "null" } ?: UUID.randomUUID().toString(),
            title = o.str("title")?.takeIf { it.isNotEmpty() && it != "null" } ?: "新对话",
            createdAt = o.optLong("createdAt", 0L),
            updatedAt = o.optLong("updatedAt", 0L),
            agyId = o.str("agyId")?.takeIf { it.isNotEmpty() && it != "null" },
            workspace = o.optInt("workspace"),
            model = o.str("model")?.takeIf { it.isNotEmpty() && it != "null" },
            permission = o.str("permission")?.takeIf { it.isNotEmpty() && it != "null" },
            turns = turns,
            contextUsed = o.optInt("contextUsed", 0),
            contextLimit = o.optInt("contextLimit", 1_000_000).coerceAtLeast(1),
            pinned = o.optBoolean("pinned", false),
            archived = o.optBoolean("archived", false),
            backend = o.str("backend")?.takeIf { it.isNotEmpty() && it != "null" } ?: "agy",
            backendSessions = o.optJSONObject("backendSessions")?.let { jo ->
                buildMap { jo.keys().forEach { k -> jo.str(k)?.takeIf { it.isNotEmpty() && it != "null" }?.let { put(k, it) } } }
            } ?: emptyMap(),
            backendModels = o.optJSONObject("backendModels")?.let { jo ->
                buildMap { jo.keys().forEach { k -> jo.str(k)?.takeIf { it.isNotEmpty() && it != "null" }?.let { put(k, it) } } }
            } ?: emptyMap(),
            backendCursor = o.optJSONObject("backendCursor")?.let { jo ->
                buildMap { jo.keys().forEach { k -> jo.str(k)?.takeIf { it.isNotEmpty() && it != "null" }?.let { put(k, it) } } }
            } ?: emptyMap(),
            cwdHost = o.str("cwdHost")?.takeIf { it != "null" } ?: "",
            customTitle = o.str("customTitle")?.trim()?.takeIf { it.isNotEmpty() && it != "null" },
            tags = run {
                val arr = o.optJSONArray("tags") ?: return@run emptyList()
                buildList {
                    for (i in 0 until arr.length()) {
                        val v = arr.str(i)?.trim() ?: continue
                        if (v.isNotEmpty() && v != "null") add(v)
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
                    .put("planItems", c.planItems?.toTaskArray())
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
            .put("blocks", encodeTurnBlocks(t.blocks))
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
            .put("backendId", t.backendId)
            .put("tools", tools)
    }

    private fun turnFrom(o: JSONObject): Turn {
        val tools = mutableListOf<ToolCall>()
        o.optJSONArray("tools")?.let { ta ->
            for (j in 0 until ta.length()) {
                val c = ta.optJSONObject(j) ?: continue
                tools.add(
                    ToolCall(
                        name = c.str("name") ?: "",
                        detail = c.str("detail") ?: "",
                        output = c.str("output") ?: "",
                        running = false,
                        failed = c.optBoolean("failed"),
                        expanded = c.optBoolean("expanded"),
                        planItems = readTaskItems(c.optJSONArray("planItems")),
                        imagePath = c.str("imagePath")?.takeIf { it.isNotEmpty() && it != "null" },
                    ),
                )
            }
        }
        val changedFiles = mutableListOf<String>()
        o.optJSONArray("changedFiles")?.let { ca ->
            for (j in 0 until ca.length()) {
                val f = ca.str(j) ?: continue
                if (f.isNotEmpty() && f != "null") changedFiles.add(f)
            }
        }
        val imagePaths = mutableListOf<String>()
        o.optJSONArray("imagePaths")?.let { ia ->
            for (j in 0 until ia.length()) {
                val p = ia.str(j) ?: continue
                if (p.isNotEmpty() && p != "null") imagePaths.add(p)
            }
        }
        val files = mutableListOf<TurnFileAttachment>()
        o.optJSONArray("files")?.let { fa ->
            for (j in 0 until fa.length()) {
                val fo = fa.optJSONObject(j) ?: continue
                val path = fo.str("path") ?: continue
                if (path.isNotEmpty() && path != "null") {
                    files.add(
                        TurnFileAttachment(
                            name = fo.str("name")?.takeIf { it.isNotEmpty() && it != "null" } ?: "文件",
                            sizeBytes = fo.optLong("sizeBytes", 0L),
                            mime = fo.str("mime")?.takeIf { it.isNotEmpty() && it != "null" } ?: "application/octet-stream",
                            path = path,
                        ),
                    )
                }
            }
        }
        val artifacts = mutableListOf<String>()
        o.optJSONArray("artifacts")?.let { aa ->
            for (j in 0 until aa.length()) {
                val p = aa.str(j) ?: continue
                if (p.isNotEmpty() && p != "null") artifacts.add(p)
            }
        }
        return Turn(
            role = runCatching { Role.valueOf(o.str("role") ?: "Agent") }.getOrDefault(Role.Agent),
            text = o.str("text") ?: "",
            meta = o.str("meta") ?: "",
            tools = tools,
            thought = o.optInt("thought"),
            thoughtText = o.str("thoughtText") ?: "",
            imagePath = o.str("imagePath")?.takeIf { it.isNotEmpty() && it != "null" },
            imagePaths = imagePaths,
            files = files,
            runId = o.str("runId") ?: "",
            status = runCatching { RunStatus.valueOf(o.str("status") ?: "FINISHED") }
                .getOrDefault(RunStatus.FINISHED),
            changedFiles = changedFiles,
            artifacts = artifacts,
            snapshotRef = o.str("snapshotRef") ?: "",
            snapshotHost = o.str("snapshotHost") ?: "",
            reverted = o.optBoolean("reverted"),
            backendId = o.str("backendId")?.takeIf { it != "null" } ?: "",
            // 老数据没有 id，这里补一个并随下次保存落盘；稳定 id 是列表 key 的前提
            id = o.str("id")?.takeIf { it.isNotEmpty() && it != "null" } ?: UUID.randomUUID().toString(),
            blocks = decodeTurnBlocks(o.optJSONArray("blocks"), tools.size),
        )
    }

    private fun clampText(text: String, limit: Int): String =
        if (text.length <= limit) text else text.take(limit) + "\n…（已截断）"

    private companion object {
        const val TOOL_OUTPUT_LIMIT = 6000
    }
}

/** Turn.blocks → JSON 数组：text / tool 两种元素。 */
internal fun encodeTurnBlocks(blocks: List<TurnBlock>): JSONArray {
    val arr = JSONArray()
    blocks.forEach { b ->
        when (b) {
            is TurnBlock.Text -> arr.put(JSONObject().put("type", "text").put("text", clampStreamText(b.text)))
            is TurnBlock.ToolRef -> arr.put(JSONObject().put("type", "tool").put("index", b.index))
        }
    }
    return arr
}

/** JSON 数组 → Turn.blocks：未知类型、越界工具下标一律跳过；缺失/坏数据返回空列表（走旧渲染）。 */
internal fun decodeTurnBlocks(arr: JSONArray?, toolCount: Int): List<TurnBlock> {
    if (arr == null) return emptyList()
    val out = ArrayList<TurnBlock>()
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        when (o.str("type")) {
            "text" -> {
                val t = o.str("text") ?: continue
                if (t.isNotEmpty()) out.add(TurnBlock.Text(t))
            }
            "tool" -> {
                val idx = o.optInt("index", -1)
                if (idx in 0 until toolCount) out.add(TurnBlock.ToolRef(idx))
            }
        }
    }
    return out
}
