package com.agyapp.client

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class MemoryItem(
    val id: String,
    val content: String,
    val updatedAt: Long = System.currentTimeMillis(),
)

/**
 * 长期记忆持久化存储：读写 <filesDir>/memories.json。
 */
object MemoryStore {

    private const val FILE_NAME = "memories.json"

    fun load(ctx: Context): List<MemoryItem> {
        val file = File(ctx.filesDir, FILE_NAME)
        if (!file.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(file.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id").trim()
                    val content = o.optString("content").trim()
                    val updatedAt = o.optLong("updatedAt", System.currentTimeMillis())
                    if (id.isNotEmpty() && content.isNotEmpty()) {
                        add(MemoryItem(id = id, content = content, updatedAt = updatedAt))
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    fun save(ctx: Context, list: List<MemoryItem>) {
        runCatching {
            val arr = JSONArray()
            for (item in list) {
                arr.put(
                    JSONObject()
                        .put("id", item.id)
                        .put("content", item.content)
                        .put("updatedAt", item.updatedAt),
                )
            }
            File(ctx.filesDir, FILE_NAME).let { AtomicFileWriter.writeText(it, arr.toString()) }
        }
    }
}
