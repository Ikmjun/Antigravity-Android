package com.agyapp.client

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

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

/** 已收藏的卡片：AI 卡片存 raw JSON，Markdown 块存围栏原文；另记来源会话。 */
internal object CardFavorites {
    private const val FILE_NAME = "ai_card_favs.json"
    private const val PREFS = "agy"
    private const val PREFIX = "ai_card_fav:"

    var version by mutableStateOf(0)
        private set

    private fun keyOf(card: AiCardSpec): String = PREFIX + card.id.ifBlank { "h" + card.raw.hashCode() }
    internal fun mdKey(mdText: String): String = "md:" + mdText.hashCode()

    private fun file(ctx: Context) = File(ctx.filesDir, FILE_NAME)

    private fun read(ctx: Context): JSONArray {
        val f = file(ctx)
        if (!f.isFile) return JSONArray()
        return runCatching { JSONArray(f.readText()) }.getOrDefault(JSONArray())
    }

    private fun write(ctx: Context, arr: JSONArray) {
        runCatching { file(ctx).writeText(arr.toString()) }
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
        val arr = read(ctx)
        val out = JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("key") !in keys) out.put(o)
        }
        write(ctx, out)
        keys.forEach { k ->
            if (k.startsWith(PREFIX)) ctx.getSharedPreferences(PREFS, 0).edit().putBoolean(k, false).apply()
        }
        version++
    }

    /** 收藏列表（新收藏在前）。 */
    fun loadEntries(ctx: Context): List<FavEntry> {
        val arr = read(ctx)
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
                    is AiCardParseResult.Ok -> r.cards.forEach { c ->
                        out.add(FavEntry(key, c, "", c.title.ifBlank { o.optString("title") }, sessionId, sessionTitle, savedAt))
                    }
                    else -> Unit
                }
                md.isNotBlank() -> out.add(FavEntry(key, null, md, o.optString("title"), sessionId, sessionTitle, savedAt))
            }
        }
        return out
    }

    /** 只取 AI 卡片（兼容入口）。 */
    fun load(ctx: Context): List<AiCardSpec> = loadEntries(ctx).mapNotNull { it.card }
}
