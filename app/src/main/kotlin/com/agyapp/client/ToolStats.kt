package com.agyapp.client

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

/**
 * 工具层的三个开关集合（A/B/C 里的 C）。
 *
 * - 黑名单：用户显式禁用的工具，审批层直接拒绝，并给模型一句提示；
 * - 自动允许：用户勾了「别问我」的工具，审批层直接放行，不再弹窗；
 * - 其余工具走原来的 autoApprove 逻辑。
 *
 * 落盘在 SharedPreferences（`agy_tools`），与其它偏好分开，方便单独清理。
 */
internal class ToolPolicyStore private constructor(context: Context) {

    private val prefs = context.getSharedPreferences("agy_tools", Context.MODE_PRIVATE)

    /** 被禁用的工具名（精确匹配 ACP 的 tool name） */
    var disabled by mutableStateOf<Set<String>>(emptySet())
        private set

    /** 自动放行、不再询问的工具名 */
    var autoAllowed by mutableStateOf<Set<String>>(emptySet())
        private set

    init {
        disabled = prefs.getStringSet(KEY_DISABLED, emptySet())?.toSet() ?: emptySet()
        autoAllowed = prefs.getStringSet(KEY_AUTO, emptySet())?.toSet() ?: emptySet()
    }

    fun isDisabled(tool: String): Boolean = disabled.any { it.equals(tool, ignoreCase = true) }

    fun isAutoAllowed(tool: String): Boolean = autoAllowed.any { it.equals(tool, ignoreCase = true) }

    fun setDisabled(tool: String, off: Boolean) {
        disabled = if (off) disabled + tool else disabled - tool
        prefs.edit().putStringSet(KEY_DISABLED, disabled).apply()
    }

    fun setAutoAllowed(tool: String, on: Boolean) {
        autoAllowed = if (on) autoAllowed + tool else autoAllowed - tool
        prefs.edit().putStringSet(KEY_AUTO, autoAllowed).apply()
    }

    companion object {
        private const val KEY_DISABLED = "disabled_tools"
        private const val KEY_AUTO = "auto_allowed_tools"

        @Volatile
        private var instance: ToolPolicyStore? = null

        fun get(context: Context): ToolPolicyStore =
            instance ?: synchronized(this) {
                instance ?: ToolPolicyStore(context.applicationContext).also { instance = it }
            }
    }
}

/** 单个工具的用量统计。 */
internal data class ToolStat(
    val name: String,
    val calls: Int,
    val ok: Int,
    val failed: Int,
    val running: Int,
    val lastUsedAt: Long,
    /** 最近几次调用的出处：会话标题 + 该消息片段 */
    val recent: List<ToolUsageSource>,
) {
    val successRate: Float get() = if (calls == 0) 0f else ok.toFloat() / calls
}

internal data class ToolUsageSource(
    val sessionTitle: String,
    val snippet: String,
    val at: Long,
)

/**
 * A：把会话历史里所有 tool_call 汇总成「每个工具用了多少次、成没成、最近在哪用」。
 *
 * 数据完全来自已有的会话快照，纯读不写，不涉及运行时。
 */
internal object ToolUsageStats {

    fun compute(sessions: List<Session>): List<ToolStat> {
        data class Acc(
            var calls: Int = 0,
            var ok: Int = 0,
            var failed: Int = 0,
            var running: Int = 0,
            var last: Long = 0L,
            val recent: MutableList<ToolUsageSource> = mutableListOf(),
        )

        val map = LinkedHashMap<String, Acc>()
        for (session in sessions) {
            session.turns.forEachIndexed { index, turn ->
                val at = parseMetaTime(turn.meta) ?: session.updatedAt
                for (tool in turn.tools) {
                    val name = tool.name.ifBlank { "tool" }
                    val acc = map.getOrPut(name) { Acc() }
                    acc.calls++
                    when {
                        tool.failed -> acc.failed++
                        tool.running -> acc.running++
                        else -> acc.ok++
                    }
                    if (at > acc.last) acc.last = at
                    if (acc.recent.size < 10) {
                        acc.recent.add(
                            ToolUsageSource(
                                sessionTitle = session.title.ifBlank { "（无标题会话）" },
                                snippet = turn.text.replace('\n', ' ').take(60),
                                at = at,
                            ),
                        )
                    }
                }
            }
        }
        return map.map { (name, a) ->
            ToolStat(name, a.calls, a.ok, a.failed, a.running, a.last, a.recent)
        }.sortedWith(compareByDescending<ToolStat> { it.calls }.thenBy { it.name })
    }

    /** meta 形如「14:02」或「昨天 09:12」，解析失败返回 null，调用方回落 session.updatedAt。 */
    private fun parseMetaTime(meta: String): Long? = runCatching {
        val m = Regex("(\\d{1,2}):(\\d{2})").find(meta) ?: return null
        val cal = java.util.Calendar.getInstance()
        cal.set(java.util.Calendar.HOUR_OF_DAY, m.groupValues[1].toInt())
        cal.set(java.util.Calendar.MINUTE, m.groupValues[2].toInt())
        cal.set(java.util.Calendar.SECOND, 0)
        cal.timeInMillis
    }.getOrNull()
}

/** B：`agy plugin list` 的文本行解析成结构化条目。 */
internal data class PluginEntry(
    val name: String,
    val version: String = "",
    val source: String = "",
    val description: String = "",
) {
    val displayName: String get() = name.ifBlank { "（未命名插件）" }
}

internal fun parsePluginLines(lines: List<String>): List<PluginEntry> {
    return lines.mapNotNull { raw ->
        val line = raw.trim()
        if (line.isEmpty()) return@mapNotNull null
        if (line.startsWith("No plugins") || line.startsWith("ERROR")) return@mapNotNull null
        // 常见格式：name  version  source  或者 name - description
        val parts = line.split(Regex("\\s{2,}")).map { it.trim() }.filter { it.isNotEmpty() }
        when {
            parts.isEmpty() -> null
            parts.size >= 3 -> PluginEntry(parts[0], parts[1], parts[2], parts.drop(3).joinToString(" "))
            parts.size == 2 -> PluginEntry(parts[0], parts[1])
            line.contains(" - ") -> {
                val (n, d) = line.split(" - ", limit = 2)
                PluginEntry(n.trim(), description = d.trim())
            }
            else -> PluginEntry(line)
        }
    }
}

/** B：把结构化插件列表编码进 SharedPreferences，避免每次进页面都要跑 CLI。 */
internal fun encodePlugins(list: List<PluginEntry>): String {
    val arr = JSONArray()
    list.forEach {
        arr.put(
            JSONObject()
                .put("name", it.name)
                .put("version", it.version)
                .put("source", it.source)
                .put("description", it.description),
        )
    }
    return arr.toString()
}

internal fun decodePlugins(raw: String?): List<PluginEntry> {
    if (raw.isNullOrBlank()) return emptyList()
    return runCatching {
        val arr = JSONArray(raw)
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            PluginEntry(
                name = o.optString("name"),
                version = o.optString("version"),
                source = o.optString("source"),
                description = o.optString("description"),
            )
        }
    }.getOrDefault(emptyList())
}
