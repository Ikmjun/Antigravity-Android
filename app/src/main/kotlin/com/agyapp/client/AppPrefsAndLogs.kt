package com.agyapp.client

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

enum class ThemeMode(val label: String) {
    SYSTEM("跟随系统"),
    LIGHT("浅色"),
    DARK("深色"),
    OLED("纯黑 OLED"),
}

data class PromptTemplate(
    val id: String = UUID.randomUUID().toString(),
    val trigger: String,
    val title: String,
    val content: String,
)

data class SecurityAuditEntry(
    val timestamp: Long = System.currentTimeMillis(),
    val type: String,
    val detail: String,
)

data class CronHistoryEntry(
    val timestamp: Long = System.currentTimeMillis(),
    val taskId: String,
    val taskName: String,
    val success: Boolean,
    val summary: String,
)

/**
 * 统一外观偏好、草稿、提示词模板、安全审计日志与 Cron 执行历史存储。
 */
object AppPrefs {
    private const val PREF_NAME = "agy_ui_prefs"
    private const val KEY_THEME = "theme_mode"
    private const val KEY_BODY_SP = "body_font_sp"
    private const val KEY_CODE_SP = "code_font_sp"
    private const val KEY_DRAFT_PREFIX = "draft_"

    var themeMode by mutableStateOf(ThemeMode.SYSTEM)
        private set
    var bodyFontSp by mutableFloatStateOf(15f)
        private set
    var codeFontSp by mutableFloatStateOf(12.5f)
        private set

    fun init(ctx: Context) {
        ErrorLogStore.init(ctx)
        val sp = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        themeMode = runCatching {
            ThemeMode.valueOf(sp.getString(KEY_THEME, ThemeMode.SYSTEM.name) ?: ThemeMode.SYSTEM.name)
        }.getOrDefault(ThemeMode.SYSTEM)
        bodyFontSp = sp.getFloat(KEY_BODY_SP, 15f).coerceIn(12f, 22f)
        codeFontSp = sp.getFloat(KEY_CODE_SP, 12.5f).coerceIn(10f, 18f)
    }

    fun updateThemeMode(ctx: Context, mode: ThemeMode) {
        themeMode = mode
        ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_THEME, mode.name).apply()
    }

    fun updateBodyFontSp(ctx: Context, spVal: Float) {
        val clamped = spVal.coerceIn(12f, 22f)
        bodyFontSp = clamped
        ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putFloat(KEY_BODY_SP, clamped).apply()
    }

    fun updateCodeFontSp(ctx: Context, spVal: Float) {
        val clamped = spVal.coerceIn(10f, 18f)
        codeFontSp = clamped
        ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putFloat(KEY_CODE_SP, clamped).apply()
    }

    fun saveDraft(ctx: Context, sessionId: String, text: String) {
        if (sessionId.isBlank()) return
        val ed = ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit()
        if (text.isBlank()) ed.remove(KEY_DRAFT_PREFIX + sessionId) else ed.putString(KEY_DRAFT_PREFIX + sessionId, text)
        ed.apply()
    }

    fun loadDraft(ctx: Context, sessionId: String): String {
        if (sessionId.isBlank()) return ""
        return ctx.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getString(KEY_DRAFT_PREFIX + sessionId, "") ?: ""
    }
}

object PromptTemplateStore {
    private const val FILE_NAME = "prompt_templates.json"

    private val defaults = listOf(
        PromptTemplate("tpl_sum", "summary", "总结要点", "请用精炼的条目总结以上内容的核心结论与待办："),
        PromptTemplate("tpl_fix", "fix", "排查报错", "请帮我分析以下报错的根因并给出最小改动修复方案：\n"),
        PromptTemplate("tpl_tr", "tr", "中英互译", "请将下面内容翻译成自然地道的中文/英文，只输出译文：\n"),
        PromptTemplate("tpl_battery", "battery", "查本机电量", "帮我查看本机当前电量、昨日耗电排行和后台异常耗电情况。"),
    )

    fun load(ctx: Context): List<PromptTemplate> {
        val file = File(ctx.filesDir, FILE_NAME)
        if (!file.exists()) return defaults
        return runCatching {
            val arr = JSONArray(file.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val trigger = o.optString("trigger").trim()
                    val title = o.optString("title").trim()
                    val content = o.optString("content")
                    if (trigger.isNotEmpty() && title.isNotEmpty()) {
                        add(
                            PromptTemplate(
                                id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                                trigger = trigger,
                                title = title,
                                content = content,
                            ),
                        )
                    }
                }
            }.ifEmpty { defaults }
        }.getOrDefault(defaults)
    }

    fun save(ctx: Context, list: List<PromptTemplate>) {
        runCatching {
            val arr = JSONArray()
            list.forEach { t ->
                arr.put(
                    JSONObject()
                        .put("id", t.id)
                        .put("trigger", t.trigger)
                        .put("title", t.title)
                        .put("content", t.content),
                )
            }
            File(ctx.filesDir, FILE_NAME).writeText(arr.toString())
        }
    }
}

object SecurityAuditStore {
    private const val FILE_NAME = "security_audit.json"
    private const val MAX_ITEMS = 100
    @Volatile
    private var appCtx: Context? = null

    fun init(ctx: Context) {
        appCtx = ctx.applicationContext
    }

    fun record(type: String, detail: String, ctx: Context? = appCtx) {
        val c = ctx ?: return
        runCatching {
            val list = load(c).toMutableList()
            list.add(0, SecurityAuditEntry(System.currentTimeMillis(), type, detail.take(240)))
            save(c, list.take(MAX_ITEMS))
        }
    }

    fun load(ctx: Context): List<SecurityAuditEntry> {
        val file = File(ctx.filesDir, FILE_NAME)
        if (!file.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(file.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        SecurityAuditEntry(
                            timestamp = o.optLong("timestamp", 0L),
                            type = o.optString("type"),
                            detail = o.optString("detail"),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun clear(ctx: Context) {
        runCatching { File(ctx.filesDir, FILE_NAME).delete() }
    }

    private fun save(ctx: Context, list: List<SecurityAuditEntry>) {
        val arr = JSONArray()
        list.forEach { e ->
            arr.put(
                JSONObject()
                    .put("timestamp", e.timestamp)
                    .put("type", e.type)
                    .put("detail", e.detail),
            )
        }
        File(ctx.filesDir, FILE_NAME).writeText(arr.toString())
    }
}

object CronHistoryStore {
    private const val FILE_NAME = "cron_history.json"
    private const val MAX_ITEMS = 50

    fun record(ctx: Context, taskId: String, taskName: String, success: Boolean, summary: String) {
        runCatching {
            val list = load(ctx).toMutableList()
            list.add(0, CronHistoryEntry(System.currentTimeMillis(), taskId, taskName, success, summary.take(200)))
            val arr = JSONArray()
            list.take(MAX_ITEMS).forEach { e ->
                arr.put(
                    JSONObject()
                        .put("timestamp", e.timestamp)
                        .put("taskId", e.taskId)
                        .put("taskName", e.taskName)
                        .put("success", e.success)
                        .put("summary", e.summary),
                )
            }
            File(ctx.filesDir, FILE_NAME).writeText(arr.toString())
        }
    }

    fun load(ctx: Context): List<CronHistoryEntry> {
        val file = File(ctx.filesDir, FILE_NAME)
        if (!file.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(file.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        CronHistoryEntry(
                            timestamp = o.optLong("timestamp", 0L),
                            taskId = o.optString("taskId"),
                            taskName = o.optString("taskName"),
                            success = o.optBoolean("success", true),
                            summary = o.optString("summary"),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun clear(ctx: Context) {
        runCatching { File(ctx.filesDir, FILE_NAME).delete() }
    }
}


data class ErrorLogEntry(
    val timestamp: Long = System.currentTimeMillis(),
    val tag: String,
    val message: String,
)

object ErrorLogStore {
    private const val FILE_NAME = "recent_errors.json"
    private const val MAX_ITEMS = 50
    private val lock = Any()
    private val memory = ArrayDeque<ErrorLogEntry>()
    @Volatile
    private var logFile: File? = null

    fun init(ctx: Context) {
        synchronized(lock) {
            val f = File(ctx.filesDir, FILE_NAME)
            logFile = f
            if (memory.isEmpty() && f.exists()) {
                runCatching {
                    val arr = JSONArray(f.readText())
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        memory.addLast(
                            ErrorLogEntry(
                                timestamp = o.optLong("timestamp", 0L),
                                tag = o.optString("tag"),
                                message = o.optString("message"),
                            ),
                        )
                    }
                    while (memory.size > MAX_ITEMS) memory.removeLast()
                }
            }
        }
    }

    fun record(tag: String, message: String) {
        val entry = ErrorLogEntry(System.currentTimeMillis(), tag.take(40), message.take(240))
        synchronized(lock) {
            memory.addFirst(entry)
            while (memory.size > MAX_ITEMS) memory.removeLast()
            val f = logFile ?: return
            runCatching {
                val arr = JSONArray()
                memory.forEach { e ->
                    arr.put(
                        JSONObject()
                            .put("timestamp", e.timestamp)
                            .put("tag", e.tag)
                            .put("message", e.message),
                    )
                }
                f.writeText(arr.toString())
            }
        }
    }

    fun load(): List<ErrorLogEntry> = synchronized(lock) { memory.toList() }

    fun clear() {
        synchronized(lock) {
            memory.clear()
            runCatching { logFile?.delete() }
        }
    }
}

inline fun <T> safeRun(tag: String, block: () -> T): T? = try {
    block()
} catch (e: Throwable) {
    android.util.Log.w("agy", "[$tag] ${e.message}", e)
    ErrorLogStore.record(tag, "${e.javaClass.simpleName}: ${e.message ?: "unknown"}")
    null
}

inline fun safeRunUnit(tag: String, block: () -> Unit) {
    try {
        block()
    } catch (e: Throwable) {
        android.util.Log.w("agy", "[$tag] ${e.message}", e)
        ErrorLogStore.record(tag, "${e.javaClass.simpleName}: ${e.message ?: "unknown"}")
    }
}
