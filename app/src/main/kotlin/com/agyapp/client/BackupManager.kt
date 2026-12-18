package com.agyapp.client

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 一键备份 / 还原：把设置（SharedPreferences）、会话、记忆、角色、账号列表打成单个 JSON 文件，
 * 放在用户选的位置（SAF CreateDocument / OpenDocument）。
 *
 * 不包含：登录凭据（token 不随备份走，换机需要重新登录）、avatars、运行时二进制。
 * 还原后需要重启应用让内存状态（会话、主题、设置）重新加载。
 */
internal object BackupManager {

    /** 需要备份的 SharedPreferences 文件名。 */
    private val PREF_NAMES = listOf("agy", "agy_settings", "agy_tools", "agy_ui_prefs", "agy_scheduled_tasks")
    private const val FORMAT = 1
    private const val KEY_LAST_BACKUP_AT = "last_backup_at"
    private const val KEY_LAST_BACKUP_SESSIONS = "last_backup_sessions"

    fun exportTo(ctx: Context, uri: Uri): Result<String> = runCatching {
        val root = JSONObject()
        root.put("app", "agyapp")
        root.put("format", FORMAT)
        root.put("createdAt", System.currentTimeMillis())

        // 1) SharedPreferences（按类型存，读取时按类型还原）
        val prefsObj = JSONObject()
        PREF_NAMES.forEach { name ->
            val sp = ctx.getSharedPreferences(name, Context.MODE_PRIVATE)
            val o = JSONObject()
            sp.all.forEach { (k, v) ->
                runCatching {
                    when (v) {
                        is String -> o.put(k, JSONObject().put("s", v))
                        is Boolean -> o.put(k, JSONObject().put("b", v))
                        is Int -> o.put(k, JSONObject().put("i", v))
                        is Long -> o.put(k, JSONObject().put("l", v))
                        is Float -> o.put(k, JSONObject().put("f", v.toDouble()))
                        is Set<*> -> o.put(k, JSONObject().put("set", JSONArray(v.map { it.toString() })))
                    }
                }
            }
            prefsObj.put(name, o)
        }
        root.put("prefs", prefsObj)

        // 2) 会话（index.json + 每个会话文件）
        val sessDir = File(ctx.filesDir, "sessions")
        val sessObj = JSONObject()
        val filesObj = JSONObject()
        val indexFile = File(sessDir, "index.json")
        if (indexFile.exists()) sessObj.put("index", indexFile.readText())
        sessDir.listFiles { f -> f.isFile && f.name.endsWith(".json") && f.name != "index.json" }
            ?.forEach { f -> filesObj.put(f.name, f.readText()) }
        sessObj.put("files", filesObj)
        root.put("sessions", sessObj)

        // 3) 记忆 / 角色 / 账号列表
        File(ctx.filesDir, "MEMORY.md").takeIf { it.exists() }?.let { root.put("memory", it.readText()) }
        File(ctx.filesDir, "personas.json").takeIf { it.exists() }?.let { root.put("personas", it.readText()) }
        File(ctx.filesDir, "accounts.json").takeIf { it.exists() }?.let { root.put("accounts", it.readText()) }

        val text = root.toString(2)
        ctx.contentResolver.openOutputStream(uri)?.use { out ->
            out.write(text.toByteArray(Charsets.UTF_8))
            out.flush()
        } ?: error("无法写入所选位置")

        val n = filesObj.length()
        val now = System.currentTimeMillis()
        ctx.getSharedPreferences("agy", Context.MODE_PRIVATE).edit()
            .putLong(KEY_LAST_BACKUP_AT, now)
            .putInt(KEY_LAST_BACKUP_SESSIONS, n)
            .apply()
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(now))
        "已备份 $n 个会话及全部设置（$stamp）"
    }

    /** 最近一次完整备份的时间（毫秒，0 表示从未备份）。 */
    fun lastBackupAt(ctx: Context): Long =
        ctx.getSharedPreferences("agy", Context.MODE_PRIVATE).getLong(KEY_LAST_BACKUP_AT, 0L)

    /** 最近一次备份时间的中文相对描述。 */
    fun formatLastBackup(ts: Long): String {
        if (ts <= 0L) return "尚未备份"
        val diff = System.currentTimeMillis() - ts
        return when {
            diff < 60_000L -> "刚刚"
            diff < 3600_000L -> "${diff / 60_000L} 分钟前"
            diff < 24 * 3600_000L -> "${diff / 3600_000L} 小时前"
            diff < 30L * 24 * 3600_000L -> "${diff / (24 * 3600_000L)} 天前"
            else -> SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()).format(Date(ts))
        }
    }

    fun restoreFrom(ctx: Context, uri: Uri): Result<String> = runCatching {
        val text = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() }
            ?: error("无法读取所选文件")
        val root = JSONObject(text)
        require(root.optString("app") == "agyapp") { "不是 agyapp 的备份文件" }

        // 1) 会话：先写文件，再写 index.json
        val sess = root.optJSONObject("sessions")
        var count = 0
        if (sess != null) {
            val dir = File(ctx.filesDir, "sessions").apply { mkdirs() }
            sess.optJSONObject("files")?.let { files ->
                files.keys().forEach { name ->
                    if (name.endsWith(".json") && !name.contains("/")) {
                        File(dir, name).writeText(files.optString(name))
                        count++
                    }
                }
            }
            sess.optString("index").takeIf { it.isNotBlank() }?.let { File(dir, "index.json").writeText(it) }
        }

        // 2) 记忆 / 角色 / 账号列表
        root.optString("memory").takeIf { it.isNotBlank() }?.let { File(ctx.filesDir, "MEMORY.md").writeText(it) }
        root.optString("personas").takeIf { it.isNotBlank() }?.let { File(ctx.filesDir, "personas.json").writeText(it) }
        root.optString("accounts").takeIf { it.isNotBlank() }?.let { File(ctx.filesDir, "accounts.json").writeText(it) }

        // 3) SharedPreferences：逐项清空后按类型写回
        val prefs = root.optJSONObject("prefs")
        PREF_NAMES.forEach { name ->
            val o = prefs?.optJSONObject(name) ?: return@forEach
            val ed = ctx.getSharedPreferences(name, Context.MODE_PRIVATE).edit()
            ed.clear()
            o.keys().forEach { k ->
                val v = o.optJSONObject(k) ?: return@forEach
                when {
                    v.has("s") -> ed.putString(k, v.optString("s"))
                    v.has("b") -> ed.putBoolean(k, v.optBoolean("b"))
                    v.has("i") -> ed.putInt(k, v.optInt("i"))
                    v.has("l") -> ed.putLong(k, v.optLong("l"))
                    v.has("f") -> ed.putFloat(k, v.optDouble("f").toFloat())
                    v.has("set") -> {
                        val arr = v.optJSONArray("set") ?: JSONArray()
                        val set = HashSet<String>()
                        for (i in 0 until arr.length()) set.add(arr.optString(i))
                        ed.putStringSet(k, set)
                    }
                }
            }
            ed.apply()
        }
        "已还原 $count 个会话与设置，请重启应用生效"
    }
}
