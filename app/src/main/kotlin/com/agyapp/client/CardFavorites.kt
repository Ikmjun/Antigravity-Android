package com.agyapp.client

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** 已收藏的 AI 卡片：存卡片原始 JSON（raw），收藏页重新解析渲染。 */
internal object CardFavorites {
    private const val FILE_NAME = "ai_card_favs.json"
    private const val PREFS = "agy"
    private const val PREFIX = "ai_card_fav:"

    /** 收藏变化计数：收藏页把它当 key 触发重读 */
    var version by mutableStateOf(0)
        private set

    private fun keyOf(card: AiCardSpec): String = PREFIX + card.id.ifBlank { "h" + card.raw.hashCode() }

    private fun file(ctx: Context) = File(ctx.filesDir, FILE_NAME)

    private fun read(ctx: Context): JSONArray {
        val f = file(ctx)
        if (!f.isFile) return JSONArray()
        return runCatching { JSONArray(f.readText()) }.getOrDefault(JSONArray())
    }

    private fun write(ctx: Context, arr: JSONArray) {
        runCatching { file(ctx).writeText(arr.toString()) }
    }

    fun isFavorite(ctx: Context, card: AiCardSpec): Boolean {
        val key = keyOf(card)
        val arr = read(ctx)
        for (i in 0 until arr.length()) {
            if (arr.optJSONObject(i)?.optString("key") == key) return true
        }
        // 兼容早期只用 prefs 布尔记录的状态
        return ctx.getSharedPreferences(PREFS, 0).getBoolean(key, false)
    }

    fun setFavorite(ctx: Context, card: AiCardSpec, fav: Boolean) {
        val key = keyOf(card)
        val arr = read(ctx)
        val out = JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("key") != key) out.put(o)
        }
        if (fav) {
            out.put(JSONObject().apply {
                put("key", key)
                put("raw", card.raw)
                put("savedAt", System.currentTimeMillis())
            })
        }
        write(ctx, out)
        ctx.getSharedPreferences(PREFS, 0).edit().putBoolean(key, fav).apply()
        version++
    }

    /** 收藏列表（新收藏在前）。 */
    fun load(ctx: Context): List<AiCardSpec> {
        val arr = read(ctx)
        val out = ArrayList<AiCardSpec>()
        for (i in arr.length() - 1 downTo 0) {
            val raw = arr.optJSONObject(i)?.optString("raw").orEmpty()
            if (raw.isBlank()) continue
            when (val r = parseAiCards(raw)) {
                is AiCardParseResult.Ok -> out.addAll(r.cards)
                else -> Unit
            }
        }
        return out
    }
}
