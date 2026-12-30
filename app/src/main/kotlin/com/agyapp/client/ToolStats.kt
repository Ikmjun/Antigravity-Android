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

/** 判断工具名是否为 ACP/Codex 的通用占位名（需要从 title / kind / rawInput 中进一步提炼）。 */
internal fun isGenericToolName(name: String): Boolean {
    val low = name.trim().lowercase()
    return low.isEmpty() || low == "tool" || low == "other" || low == "unknown"
}

private val mcpTitleRe = Regex("""^[A-Za-z0-9_.-]+:\s+([A-Za-z][A-Za-z0-9_-]*)$""")

private val shellCmdPrefixRe = Regex(
    """^(?:nsenter|python3?|pip3?|node|npm|npx|sh|bash|zsh|ls|cat|head|tail|sed|awk|grep|rg|find|pwd|cd|mkdir|cp|mv|rm|touch|chmod|chown|echo|printf|curl|wget|git|tar|unzip|zip|readlink|file|which|command|stat|du|df|ps|kill|env|export|set|test|for|if|phone-ctl|adb|pm|am|wm|input|settings|dumpsys|getprop|setprop|sha256sum|md5sum|wc|sort|uniq|cut|tr|xargs|tee|diff|patch|ln|mktemp|source|\./|/[A-Za-z0-9._-]+/)(?:\s|$|;|&&|\|)""",
)

/**
 * 从 ACP / Codex 的工具事件与历史 ToolCall 记录中提炼规范工具键。
 *
 * 已有明确工具名（如 read_file、write_file、exec_command、call_mcp_tool）时直接原样返回；
 * 仅在工具名为空或 "tool"/"other"/"unknown" 时，按 rawInput.tool → title/detail 语义 → kind → shell 特征逐级提炼。
 */
internal fun resolveToolKey(
    rawName: String,
    titleOrDetail: String = "",
    kind: String = "",
    rawInputTool: String = "",
): String {
    val raw = rawName.trim()
    if (!isGenericToolName(raw)) return raw

    val mcpTool = rawInputTool.trim()
    if (mcpTool.isNotEmpty() && !isGenericToolName(mcpTool)) return mcpTool

    val detail = titleOrDetail.trim()
    val low = detail.lowercase()

    // Codex / ACP 各类 reporter 固定标题与前缀
    when {
        low == "guardian review" -> return "guardian_review"
        low == "compact conversation" -> return "compact_conversation"
        low == "image generation" -> return "image_generation"
        low == "implement this plan?" -> return "plan_review"
        low.startsWith("web search") -> return "web_search"
        low.startsWith("open page") || low == "mcp server requests to open a url" -> return "open_page"
        low.startsWith("find in page") -> return "find_in_page"
        low.startsWith("view image") -> return "view_image"
        low == "read" || low.startsWith("read file") -> return "read_file"
        low.startsWith("list files") -> return "list_dir"
        low.startsWith("search for ") || low.startsWith("search files") -> return "file_search"
        low.startsWith("editing files") || low.startsWith("edit file") -> return "edit_file"
        low.startsWith("start subagent") ||
            low.startsWith("interact with subagent") ||
            low.startsWith("interrupt subagent") ||
            low.startsWith("complete subagent") -> return "subagent"
        low.contains("network access to ") -> return "network_access"
        low == "run command" || low == "run command with file reads" -> return "exec_command"
    }

    // MCP 常见标题格式：server: tool_name（如 agy_plan: update_plan）
    mcpTitleRe.matchEntire(detail)?.groupValues?.getOrNull(1)?.takeIf { !isGenericToolName(it) }?.let {
        return it
    }

    // 标准 ACP kind 兜底
    when (kind.lowercase().trim()) {
        "read" -> return "read_file"
        "edit", "move" -> return "edit_file"
        "delete" -> return "delete_file"
        "search" -> return "file_search"
        "execute" -> return "exec_command"
        "fetch" -> return "web_fetch"
        "switch_mode" -> return "switch_mode"
        "think" -> return if ("guardian" in low || "review" in low) "guardian_review" else "think"
    }

    // 历史 Codex tool_call 未保存 kind，直接将 shell 命令放在 title/detail 中
    val cmd = detail.trimStart('"', '\'')
    if (cmd.isNotEmpty() && (shellCmdPrefixRe.containsMatchIn(cmd) || cmd.contains("nsenter -t "))) {
        return "exec_command"
    }

    return raw.ifEmpty { "tool" }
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
                    val name = resolveToolKey(tool.name, tool.detail)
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
    val enabled: Boolean = true,
) {
    val displayName: String get() = name.ifBlank { "（未命名插件）" }
}

internal fun parsePluginLines(lines: List<String>): List<PluginEntry> {
    // 实际输出形如：
    //   Installed plugins:
    //   - gcalendar (enabled, 0.0.10)
    //       Source:     antigravity
    //       Components: 1 skill
    // 缩进行属于上一个插件，不能单独成条。
    val out = ArrayList<PluginEntry>()
    var cur: PluginEntry? = null
    val itemRe = Regex("""^-\s+([A-Za-z0-9_.\-]+)(?:\s*\((enabled|disabled),\s*([^)]*)\))?""")
    for (raw in lines) {
        val line = raw.trimEnd()
        if (line.isBlank()) continue
        if (line.startsWith("Installed plugins")) continue
        if (line.startsWith("No plugins")) continue
        if (line.startsWith("ERROR")) continue
        val isIndented = raw.startsWith(" ") || raw.startsWith("\t")
        val m = itemRe.find(line.trim())
        if (!isIndented && m != null) {
            cur?.let { out.add(it) }
            cur = PluginEntry(
                name = m.groupValues[1],
                version = m.groupValues.getOrNull(3)?.trim().orEmpty(),
                source = "",
                description = "",
                enabled = m.groupValues.getOrNull(2) != "disabled",
            )
        } else if (cur != null) {
            val t = line.trim()
            when {
                t.startsWith("Source:") ->
                    cur = cur!!.copy(source = t.removePrefix("Source:").trim())
                t.startsWith("Components:") ->
                    cur = cur!!.copy(
                        description = listOf(cur!!.description, t.removePrefix("Components:").trim())
                            .filter { it.isNotBlank() }.joinToString(" · "),
                    )
            }
        }
    }
    cur?.let { out.add(it) }
    return out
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
                .put("description", it.description)
                .put("enabled", it.enabled),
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
                enabled = o.optBoolean("enabled", true),
            )
        }
    }.getOrDefault(emptyList())
}
