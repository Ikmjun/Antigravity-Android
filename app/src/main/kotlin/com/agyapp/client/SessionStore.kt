package com.agyapp.client

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * 会话表：一个会话持有历史与配置，一个 run 持有一次执行。
 * 落盘为 sessions.json（所有会话 + 当前会话 id）。
 */
data class Session(
    val id: String,
    var title: String,
    var createdAt: Long,
    var updatedAt: Long,
    var agyId: String? = null,
    var workspace: Int = 0,
    var auto: Boolean = false,
    var model: String? = null,
    var turns: List<Turn> = emptyList(),
    var contextUsed: Int = 0,
    var contextLimit: Int = 1_000_000,
    val pinned: Boolean = false,
    val archived: Boolean = false,
)

class SessionStore(private val file: File) {

    fun load(): Pair<List<Session>, String?> {
        if (!file.exists()) return emptyList<Session>() to null
        return parse(file.readText())
    }

    /** 解析一份 sessions.json 文本（导入用）。 */
    fun loadFromText(text: String): List<Session> = parse(text).first

    private fun parse(text: String): Pair<List<Session>, String?> {
        return runCatching {
            val root = JSONObject(text)
            val arr = root.optJSONArray("sessions") ?: JSONArray()
            val list = ArrayList<Session>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val turns = ArrayList<Turn>()
                o.optJSONArray("turns")?.let { ta ->
                    for (j in 0 until ta.length()) turns.add(turnFrom(ta.getJSONObject(j)))
                }
                list.add(
                    Session(
                        id = o.optString("id", UUID.randomUUID().toString()),
                        title = o.optString("title", "新对话"),
                        createdAt = o.optLong("createdAt", 0L),
                        updatedAt = o.optLong("updatedAt", 0L),
                        agyId = o.optString("agyId").ifEmpty { null },
                        workspace = o.optInt("workspace"),
                        auto = o.optBoolean("auto"),
                        model = o.optString("model").ifEmpty { null },
                        turns = turns,
                        contextUsed = o.optInt("contextUsed", 0),
                        contextLimit = o.optInt("contextLimit", 1_000_000).coerceAtLeast(1),
                        pinned = o.optBoolean("pinned", false),
                        archived = o.optBoolean("archived", false),
                    ),
                )
            }
            list to root.optString("current").ifEmpty { null }
        }.getOrDefault(emptyList<Session>() to null)
    }

    fun save(sessions: List<Session>, currentId: String?) {
        runCatching {
            val arr = JSONArray()
            sessions.forEach { s ->
                val turns = JSONArray()
                s.turns.forEach { turns.put(turnTo(it)) }
                arr.put(
                    JSONObject()
                        .put("id", s.id)
                        .put("title", s.title)
                        .put("createdAt", s.createdAt)
                        .put("updatedAt", s.updatedAt)
                        .put("agyId", s.agyId ?: "")
                        .put("workspace", s.workspace)
                        .put("auto", s.auto)
                        .put("model", s.model ?: "")
                        .put("contextUsed", s.contextUsed)
                        .put("contextLimit", s.contextLimit)
                        .put("pinned", s.pinned)
                        .put("archived", s.archived)
                        .put("turns", turns),
                )
            }
            JSONObject().put("sessions", arr).put("current", currentId ?: "").toString().let { file.writeText(it) }
        }
    }

    private fun turnTo(t: Turn): JSONObject {
        val tools = JSONArray()
        t.tools.forEach { c ->
            tools.put(
                JSONObject()
                    .put("name", c.name)
                    .put("detail", c.detail)
                    .put("output", c.output)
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
            .put("role", t.role.name)
            // 落盘前再兜一次截断：防止旧数据 / 其他写入路径把超长流式文本写进 sessions.json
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
        )
    }
}
