package com.agyapp.client

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** 工作模式：控制聊天可用工具集。 */
internal enum class WorkMode(val id: String, val label: String, val desc: String) {
    Full("full", "全能", "完整能力"),
    Dev("dev", "开发", "开发与终端"),
    Chat("chat", "纯聊", "不使用工具");

    companion object {
        fun fromId(s: String?): WorkMode = entries.firstOrNull { it.id == s } ?: Full
    }
}

/** 工作模式 / 双阶段编排开关的持久化（与其它后端设置共用 prefs "agy"）。 */
internal object WorkPrefs {
    private const val PREFS = "agy"
    const val KEY_MODE = "work_mode"
    const val KEY_ORCH = "orchestrator_enabled"

    fun mode(ctx: Context): WorkMode =
        WorkMode.fromId(ctx.getSharedPreferences(PREFS, 0).getString(KEY_MODE, "full"))

    fun setMode(ctx: Context, m: WorkMode) {
        ctx.getSharedPreferences(PREFS, 0).edit().putString(KEY_MODE, m.id).apply()
    }

    fun orchestrator(ctx: Context): Boolean =
        ctx.getSharedPreferences(PREFS, 0).getBoolean(KEY_ORCH, false)

    fun setOrchestrator(ctx: Context, on: Boolean) {
        ctx.getSharedPreferences(PREFS, 0).edit().putBoolean(KEY_ORCH, on).apply()
    }
}

/** 纯函数：按工具名集合过滤 Chat 格式工具表（[{type:function,function:{name}}]）。 */
internal fun filterToolsByName(tools: JSONArray, allowed: Set<String>): JSONArray {
    val out = JSONArray()
    for (i in 0 until tools.length()) {
        val t = tools.optJSONObject(i) ?: continue
        val name = t.optJSONObject("function")?.optStringOrEmpty("name").orEmpty()
        if (name in allowed) out.put(t)
    }
    return out
}

/** 开发模式可用工具（终端 / 文件 / 子代理）。
 *  故意不含 fetch_url / web_search / read_image：开发模式聚焦本地终端与代码操作，
 *  联网检索与看图走全能模式或规划阶段（READONLY_PLANNER_TOOLS）即可。 */
internal val DEV_WORK_TOOLS = setOf(
    "run_command", "read_file", "write_file", "edit_file", "grep_files",
    "glob_files", "list_directory", "terminal_job", "subagent", "update_plan",
)

/** 纯函数：按工作模式过滤工具（tools 为 Chat 格式）。 */
internal fun filterToolsForWorkMode(tools: JSONArray, mode: WorkMode): JSONArray = when (mode) {
    WorkMode.Full -> tools
    WorkMode.Chat -> JSONArray()
    WorkMode.Dev -> filterToolsByName(tools, DEV_WORK_TOOLS)
}

/** 规划阶段只读工具集合。 */
internal val READONLY_PLANNER_TOOLS = setOf(
    "read_file", "fetch_url", "read_image", "web_search", "grep_files", "glob_files", "list_directory",
    "update_plan",
)

internal const val HANDOFF_TOOL_NAME = "handoff_to_executor"

/** 规划阶段交权工具声明（Chat 格式）。 */
internal fun handoffToolJson(): JSONObject = JSONObject(
    """{"type":"function","function":{"name":"handoff_to_executor","description":"规划完成后调用，把执行计划交给执行层去落地。","parameters":{"type":"object","properties":{"plan":{"type":"string","description":"分步执行计划：目标、涉及文件、步骤与验收标准"}},"required":["plan"]}}}""",
)

/** 纯函数：规划阶段工具表 = 只读工具 + handoff_to_executor。 */
internal fun plannerTools(tools: JSONArray): JSONArray {
    val out = filterToolsByName(tools, READONLY_PLANNER_TOOLS)
    out.put(handoffToolJson())
    return out
}

/** 纯函数：从 handoff_to_executor 的 arguments 里解析 plan 字段（失败时回退整段文本）。 */
internal fun parseHandoffPlan(argsJson: String): String {
    val raw = argsJson.trim()
    if (raw.isEmpty()) return ""
    val plan = runCatching { JSONObject(raw).optStringOrEmpty("plan").trim() }.getOrDefault("")
    return plan.ifBlank { raw }
}

/** 双阶段编排规划阶段的用户指令后缀。 */
internal const val PLANNING_INSTRUCTION =
    "\n\n[规划阶段] 你只能使用只读工具做调研（读文件/搜索/抓网页），不得修改任何东西。调研完成后调用 handoff_to_executor 提交执行计划（目标、涉及文件、步骤、验收）。"
