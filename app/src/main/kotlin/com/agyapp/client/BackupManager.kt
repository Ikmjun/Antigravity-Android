package com.agyapp.client

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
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

    private const val TAG = "BackupManager"

    /** 需要备份的 SharedPreferences 文件名。 */
    private val PREF_NAMES = listOf("agy", "agy_settings", "agy_tools", "agy_ui_prefs", "agy_scheduled_tasks")
    private const val FORMAT = 1
    private const val KEY_LAST_BACKUP_AT = "last_backup_at"
    private const val KEY_LAST_BACKUP_SESSIONS = "last_backup_sessions"

    private fun JSONObject.str(key: String): String? = if (isNull(key)) null else optString(key, "")

    /** 导出（调用方已在后台线程执行，这里只做 I/O 与日志）。 */
    fun exportTo(ctx: Context, uri: Uri): Result<String> = runCatching {
        Log.i(TAG, "exportTo start")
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
        // 会话部分的规范化摘要（与 JSON 键顺序无关），还原时校验完整性
        root.put("sessionsSha256", canonicalDigest(sessObj))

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
        Log.i(TAG, "exportTo ok: $n sessions, ${text.length} chars")
        "已备份 $n 个会话及全部设置（$stamp）"
    }.onFailure { Log.w(TAG, "exportTo failed: ${it.message ?: it.javaClass.simpleName}") }

    /** 对任意 JSON 结构生成与键顺序无关的 SHA-256 摘要（用于会话一致性校验）。 */
    internal fun canonicalDigest(v: Any?): String {
        val md = MessageDigest.getInstance("SHA-256")
        md.update(canonicalize(v).toByteArray(Charsets.UTF_8))
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun canonicalize(v: Any?): String = when (v) {
        null, JSONObject.NULL -> "null"
        is JSONObject -> v.keys().asSequence().toList().sorted().joinToString(",", "{", "}") { k ->
            JSONObject.quote(k) + ":" + canonicalize(v.opt(k))
        }
        is JSONArray -> (0 until v.length()).joinToString(",", "[", "]") { i -> canonicalize(v.opt(i)) }
        is String -> JSONObject.quote(v)
        is Number, is Boolean -> v.toString()
        else -> JSONObject.quote(v.toString())
    }

    private fun putPrefValue(ed: SharedPreferences.Editor, key: String, v: Any?) {
        when (v) {
            is String -> ed.putString(key, v)
            is Boolean -> ed.putBoolean(key, v)
            is Int -> ed.putInt(key, v)
            is Long -> ed.putLong(key, v)
            is Float -> ed.putFloat(key, v)
            is Set<*> -> ed.putStringSet(key, v.map { it.toString() }.toSet())
        }
    }

    /** 校验备份文件头与版本、会话 sha256；不通过直接抛异常。 */
    internal fun validateBackupRoot(root: JSONObject) {
        require(root.optString("app") == "agyapp") { "不是 agyapp 的备份文件" }
        if (root.has("format")) {
            val fmt = root.optInt("format", -1)
            if (fmt != FORMAT) error("备份格式版本不兼容（format=$fmt，当前支持 $FORMAT）")
        }
        val expectSha = root.optString("sessionsSha256").trim()
        if (expectSha.isNotEmpty()) {
            val actual = canonicalDigest(root.optJSONObject("sessions") ?: JSONObject())
            if (!actual.equals(expectSha, ignoreCase = true)) {
                error("备份校验失败：会话数据 sha256 不匹配（文件可能损坏）")
            }
        }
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

    /** 还原（调用方已在后台线程执行）。 */
    fun restoreFrom(ctx: Context, uri: Uri): Result<String> = runCatching {
        Log.i(TAG, "restoreFrom start")
        val text = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() }
            ?: error("无法读取所选文件")
        val root = JSONObject(text)
        validateBackupRoot(root)

        val filesDir = ctx.filesDir
        val sess = root.optJSONObject("sessions")
        val ts = System.currentTimeMillis()
        var count = 0
        var bakDir: File? = null
        var swapped = false
        try {
            // 1) 会话：先写临时目录，再备份旧目录并整体替换，失败回滚
            if (sess != null) {
                val dir = File(filesDir, "sessions")
                val tmp = File(filesDir, "sessions.restore.tmp")
                if (tmp.exists()) tmp.deleteRecursively()
                tmp.mkdirs()
                sess.optJSONObject("files")?.let { files ->
                    files.keys().forEach { name ->
                        if (name.endsWith(".json") && !name.contains('/') && !name.contains("..") && name != "index.json") {
                            File(tmp, name).writeText(files.optString(name))
                            count++
                        }
                    }
                }
                sess.str("index")?.takeIf { it.isNotBlank() }?.let { File(tmp, "index.json").writeText(it) }
                if (count > 0 || File(tmp, "index.json").exists()) {
                    val bak = File(filesDir, "sessions.bak.$ts")
                    if (dir.exists() && !dir.renameTo(bak)) {
                        tmp.deleteRecursively()
                        error("无法备份当前会话目录")
                    }
                    bakDir = bak.takeIf { it.exists() }
                    if (!tmp.renameTo(dir)) {
                        if (bakDir?.exists() == true) bakDir!!.renameTo(dir)
                        tmp.deleteRecursively()
                        error("会话目录替换失败，已回滚")
                    }
                    swapped = true
                } else {
                    tmp.deleteRecursively()
                }
            }

            // 2) 记忆 / 角色 / 账号列表
            root.str("memory")?.takeIf { it.isNotBlank() }
                ?.let { AtomicFileWriter.writeText(File(filesDir, "MEMORY.md"), it) }
            root.str("personas")?.takeIf { it.isNotBlank() }
                ?.let { AtomicFileWriter.writeText(File(filesDir, "personas.json"), it) }
            root.str("accounts")?.takeIf { it.isNotBlank() }
                ?.let { AtomicFileWriter.writeText(File(filesDir, "accounts.json"), it) }

            // 3) SharedPreferences：先快照旧值，commit() 同步写，失败回滚旧值
            val prefs = root.optJSONObject("prefs")
            PREF_NAMES.forEach { name ->
                val o = prefs?.optJSONObject(name) ?: return@forEach
                val target = ctx.getSharedPreferences(name, Context.MODE_PRIVATE)
                val snapshot = HashMap<String, Any?>(target.all)
                val ed = target.edit()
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
                if (!ed.commit()) {
                    val rb = target.edit()
                    rb.clear()
                    snapshot.forEach { (k, v) -> if (v != null) putPrefValue(rb, k, v) }
                    rb.commit()
                    error("写入设置失败：$name（已回滚）")
                }
            }
        } catch (t: Throwable) {
            if (swapped) {
                runCatching {
                    val dir = File(filesDir, "sessions")
                    dir.deleteRecursively()
                    bakDir?.takeIf { it.exists() }?.renameTo(dir)
                }
            }
            throw t
        }
        Log.i(TAG, "restoreFrom ok: $count sessions")
        "已还原 $count 个会话与设置，请重启应用生效"
    }.onFailure { Log.w(TAG, "restoreFrom failed: ${it.message ?: it.javaClass.simpleName}") }
}
