package com.agyapp.client

import org.json.JSONArray
import org.json.JSONObject

data class TaskItem(val text: String, val status: String)

internal fun acpPlanItems(update: JSONObject): List<TaskItem>? {
    val raw = update.optJSONObject("rawInput")
    return when (update.optString("sessionUpdate")) {
        "plan", "plan_update" -> readTaskItems(update.optJSONObject("plan")?.optJSONArray("entries")
            ?: update.optJSONArray("entries") ?: update.optJSONArray("plan"))
        "tool_call", "tool_call_update" -> {
            val name = update.optString("name")
            val title = update.optString("title").substringAfterLast(": ")
            raw?.let { parseTaskPlan(it.optString("tool"), it.opt("arguments")) }
                ?: listOf("rawInput", "args", "arguments", "input").firstNotNullOfOrNull {
                    parseTaskPlan(name, update.opt(it)) ?: parseTaskPlan(title, update.opt(it))
                }
        }
        else -> null
    }
}

internal fun parseTaskPlan(name: String, input: Any?): List<TaskItem>? {
    val key = name.trim().lowercase().removePrefix("run ").substringAfterLast("__")
    if (key !in setOf("update_plan", "update_steps", "todo_write", "todowrite", "task_plan")) return null
    val obj = when (input) {
        is JSONObject -> input
        is String -> runCatching { JSONObject(input) }.getOrNull()
        else -> null
    } ?: return null
    return listOf("plan", "steps", "todos", "items", "tasks", "entries")
        .firstNotNullOfOrNull { readTaskItems(obj.optJSONArray(it)) }
}

internal fun readTaskItems(array: JSONArray?): List<TaskItem>? {
    array ?: return null
    return (0 until array.length()).mapNotNull { i ->
        val item = array.optJSONObject(i) ?: return@mapNotNull null
        val text = listOf("step", "text", "content", "title", "description", "task")
            .firstNotNullOfOrNull { (item.opt(it) as? String)?.trim()?.takeIf(String::isNotEmpty) }
            ?: return@mapNotNull null
        val status = when (item.optString("status").trim().lowercase().replace('-', '_').replace(' ', '_')) {
            "completed", "complete", "done", "finished" -> "completed"
            "in_progress", "inprogress", "running", "active", "doing" -> "in_progress"
            else -> "pending"
        }
        TaskItem(text, status)
    }.takeIf { it.isNotEmpty() }
}

internal fun List<TaskItem>.toTaskArray() = JSONArray().also { array ->
    forEach { array.put(JSONObject().put("text", it.text).put("status", it.status)) }
}
