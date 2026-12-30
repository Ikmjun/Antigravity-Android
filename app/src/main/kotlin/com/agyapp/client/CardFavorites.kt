package com.agyapp.client

import android.content.Context
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/** 一条收藏：AI 卡片（card 非 null）或 Markdown 原生块（mdText 非空）。 */
internal data class FavEntry(
    val key: String,
    val card: AiCardSpec?,
    val mdText: String,
    val title: String,
    val sessionId: String,
    val sessionTitle: String,
    val savedAt: Long,
)

/**
 * 在目标会话的轮次中定位收藏卡片所在下标（兼容历史已收藏的老条目，无需重新收藏）。
 * 优先匹配助手消息；按「原文完整包含 → 标题包含 → 首条有效特征行包含」逐级降级。
 */
internal fun findFavoriteTurnIndex(turns: List<Turn>, entry: FavEntry): Int? {
    if (turns.isEmpty()) return null
    val rawNeedle = (entry.card?.raw?.takeIf { it.isNotBlank() } ?: entry.mdText).trim()
    val normRaw = rawNeedle.replace(Regex("\\s+"), " ")
    val titleNeedle = entry.title.trim()
    val snippetNeedle = rawNeedle.lineSequence()
        .map { it.trim().trim('`', '#', '-', '*', '|', '@', ' ') }
        .firstOrNull { it.length >= 6 && !it.startsWith("{") && !it.startsWith("}") }
        .orEmpty()

    fun matchIndex(candidates: List<Int>, predicate: (Turn) -> Boolean): Int? =
        candidates.firstOrNull { predicate(turns[it]) }

    val agentIndices = turns.indices.filter { turns[it].role == Role.Agent }
    val allIndices = turns.indices.toList()

    for (indices in listOf(agentIndices, allIndices)) {
        if (rawNeedle.isNotEmpty()) {
            matchIndex(indices) { t -> t.text.contains(rawNeedle) }?.let { return it }
            if (normRaw.length >= 12) {
                matchIndex(indices) { t -> t.text.replace(Regex("\\s+"), " ").contains(normRaw) }?.let { return it }
            }
        }
        if (titleNeedle.length >= 2) {
            matchIndex(indices) { t -> t.text.contains(titleNeedle) }?.let { return it }
        }
        if (snippetNeedle.isNotEmpty()) {
            matchIndex(indices) { t -> t.text.contains(snippetNeedle) }?.let { return it }
        }
    }
    return null
}

/** 已收藏的卡片：AI 卡片存 raw JSON，Markdown 块存围栏原文；另记来源会话。 */
internal object CardFavorites {
    private const val FILE_NAME = "ai_card_favs.json"
    private const val PREFS = "agy"
    private const val PREFIX = "ai_card_fav:"

    var version by mutableStateOf(0)
        private set

    private fun keyOf(card: AiCardSpec): String = PREFIX + card.id.ifBlank { "h" + sha256Short(card.raw) }
    internal fun mdKey(mdText: String): String = "md:" + sha256Short(mdText)

    /** SHA-256 前 16 字节的小写 hex，避免 String.hashCode 撞车。 */
    private fun sha256Short(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8))
            .take(16).joinToString("") { "%02x".format(it) }

    private fun file(ctx: Context) = File(ctx.filesDir, FILE_NAME)

    private fun read(ctx: Context): JSONArray {
        val f = file(ctx)
        if (!f.isFile) return JSONArray()
        val text = runCatching { f.readText() }.getOrNull() ?: return JSONArray()
        val arr = runCatching { JSONArray(text) }.getOrElse {
            runCatching {
                val bad = File(f.parentFile, f.name + ".bad")
                if (bad.exists()) bad.delete()
                f.copyTo(bad, overwrite = true)
            }
            Log.w("CardFavorites", "收藏文件解析失败，原文件已备份为 .bad：${it.message}")
            return JSONArray()
        }
        // 兼容旧数据：旧版 md key 用 hashCode、无 id 卡片 key 用 raw.hashCode，读到后迁移到 sha256
        var migrated = false
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val md = o.optString("md")
            if (md.isNotBlank()) {
                val newKey = mdKey(md)
                if (o.optString("key") != newKey) {
                    o.put("key", newKey)
                    migrated = true
                }
            } else {
                val raw = o.optString("raw")
                val oldKey = o.optString("key")
                if (raw.isNotBlank() && oldKey.startsWith(PREFIX + "h")) {
                    val newKey = PREFIX + "h" + sha256Short(raw)
                    if (oldKey != newKey) {
                        o.put("key", newKey)
                        migrated = true
                    }
                }
            }
        }
        if (migrated) write(ctx, arr)
        return arr
    }

    private fun write(ctx: Context, arr: JSONArray) {
        runCatching { AtomicFileWriter.writeText(file(ctx), arr.toString()) }
    }

    private fun removeKey(ctx: Context, key: String) {
        val arr = read(ctx)
        val out = JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("key") != key) out.put(o)
        }
        write(ctx, out)
    }

    fun isFavorite(ctx: Context, card: AiCardSpec): Boolean {
        val key = keyOf(card)
        val arr = read(ctx)
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("key") == key && o.has("raw")) return true
        }
        return ctx.getSharedPreferences(PREFS, 0).getBoolean(key, false)
    }

    fun setFavorite(ctx: Context, card: AiCardSpec, fav: Boolean, source: CardSource? = null) {
        val key = keyOf(card)
        removeKey(ctx, key)
        if (fav) {
            val arr = read(ctx)
            arr.put(JSONObject().apply {
                put("key", key)
                put("raw", card.raw)
                put("title", card.title)
                put("sessionId", source?.sessionId.orEmpty())
                put("sessionTitle", source?.sessionTitle.orEmpty())
                put("savedAt", System.currentTimeMillis())
            })
            write(ctx, arr)
        }
        ctx.getSharedPreferences(PREFS, 0).edit().putBoolean(key, fav).apply()
        version++
    }

    fun isFavoriteMd(ctx: Context, mdText: String): Boolean {
        val key = mdKey(mdText)
        val arr = read(ctx)
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("key") == key) return true
        }
        return false
    }

    fun setFavoriteMd(ctx: Context, mdText: String, title: String, fav: Boolean, source: CardSource? = null) {
        val key = mdKey(mdText)
        removeKey(ctx, key)
        if (fav) {
            val arr = read(ctx)
            arr.put(JSONObject().apply {
                put("key", key)
                put("md", mdText)
                put("title", title)
                put("sessionId", source?.sessionId.orEmpty())
                put("sessionTitle", source?.sessionTitle.orEmpty())
                put("savedAt", System.currentTimeMillis())
            })
            write(ctx, arr)
        }
        version++
    }

    /** 批量删除（按 key）。 */
    fun deleteKeys(ctx: Context, keys: Set<String>) {
        if (keys.isEmpty()) return
        val baseKeys = keys.map { it.substringBefore('#') }.toSet()
        val arr = read(ctx)
        val out = JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("key") !in baseKeys) out.put(o)
        }
        write(ctx, out)
        baseKeys.forEach { k ->
            if (k.startsWith(PREFIX)) ctx.getSharedPreferences(PREFS, 0).edit().putBoolean(k, false).apply()
        }
        version++
    }

    /** 纯函数：解析收藏 JSON 数组，新收藏在前；同一 raw 多卡用 key#index 区分。 */
    internal fun parseEntries(arr: JSONArray): List<FavEntry> {
        val out = ArrayList<FavEntry>()
        for (i in arr.length() - 1 downTo 0) {
            val o = arr.optJSONObject(i) ?: continue
            val key = o.optString("key")
            val raw = o.optString("raw")
            val md = o.optString("md")
            val savedAt = o.optLong("savedAt", 0L)
            val sessionId = o.optString("sessionId")
            val sessionTitle = o.optString("sessionTitle")
            when {
                raw.isNotBlank() -> when (val r = parseAiCards(raw)) {
                    is AiCardParseResult.Ok -> r.cards.forEachIndexed { idx, c ->
                        val entryKey = if (r.cards.size > 1) "$key#$idx" else key
                        out.add(FavEntry(entryKey, c, "", c.title.ifBlank { o.optString("title") }, sessionId, sessionTitle, savedAt))
                    }
                    else -> Unit
                }
                md.isNotBlank() -> out.add(FavEntry(key, null, md, o.optString("title"), sessionId, sessionTitle, savedAt))
            }
        }
        return out.sortedByDescending { it.savedAt }
    }

    /** 收藏列表（新收藏在前）。 */
    fun loadEntries(ctx: Context): List<FavEntry> = parseEntries(read(ctx))

    /** 只取 AI 卡片（兼容入口）。 */
    fun load(ctx: Context): List<AiCardSpec> = loadEntries(ctx).mapNotNull { it.card }
    /** 导出全部收藏为 JSON 文本（与磁盘格式一致，可直接再导入）。 */
    fun exportJson(ctx: Context): String = read(ctx).toString()

    /** 从 JSON 文本导入，遇到已存在的 key 跳过；返回新增条数。 */
    fun importJson(ctx: Context, text: String): Int {
        val incoming = runCatching { JSONArray(text.trim()) }.getOrNull() ?: return 0
        val arr = read(ctx)
        val existing = HashSet<String>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            existing.add(o.optString("key"))
        }
        var added = 0
        for (i in 0 until incoming.length()) {
            val o = incoming.optJSONObject(i) ?: continue
            val key = o.optString("key").trim()
            if (key.isEmpty() || key in existing) continue
            if (o.optString("raw").isBlank() && o.optString("md").isBlank()) continue
            val copy = JSONObject(o.toString())
            if (copy.optLong("savedAt", 0L) <= 0L) copy.put("savedAt", System.currentTimeMillis())
            arr.put(copy)
            existing.add(key)
            added++
            if (key.startsWith(PREFIX)) {
                ctx.getSharedPreferences(PREFS, 0).edit().putBoolean(key, true).apply()
            }
        }
        if (added > 0) {
            write(ctx, arr)
            version++
        }
        return added
    }

}
