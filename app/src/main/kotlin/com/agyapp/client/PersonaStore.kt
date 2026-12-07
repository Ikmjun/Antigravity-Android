package com.agyapp.client

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class Persona(
    val id: String,
    val name: String,
    val prompt: String,
    val builtin: Boolean = false,
)

/**
 * 自定义角色与提示词预设持久化存储：读写 <filesDir>/personas.json。
 */
object PersonaStore {

    private const val FILE_NAME = "personas.json"

    val builtIns: List<Persona> = listOf(
        Persona(
            id = "default",
            name = "默认",
            prompt = "",
            builtin = true,
        ),
        Persona(
            id = "coder",
            name = "代码专家",
            prompt = "你是一位资深架构师与工程师，优先给出最小改动、可直接运行的精准方案与代码，避免冗长铺垫。",
            builtin = true,
        ),
        Persona(
            id = "phone",
            name = "控机管家",
            prompt = "你运行在用户 Android 手机本体，优先使用 phone-ctl 高效完成控机或系统查询，直接执行并如实简洁汇报。",
            builtin = true,
        ),
        Persona(
            id = "translator",
            name = "中英翻译",
            prompt = "你是专业中英互译专家，自动识别输入语言并输出地道流畅的译文，只给译文不做多余解释。",
            builtin = true,
        ),
        Persona(
            id = "concise",
            name = "精简直答",
            prompt = "直接用最精炼的要点给出核心结论，尽量控制在 3 句话以内，不要客套。",
            builtin = true,
        ),
    )

    fun load(ctx: Context): List<Persona> {
        val file = File(ctx.filesDir, FILE_NAME)
        val custom = if (!file.exists()) {
            emptyList()
        } else {
            runCatching {
                val arr = JSONArray(file.readText())
                buildList {
                    for (i in 0 until arr.length()) {
                        val o = arr.optJSONObject(i) ?: continue
                        val id = o.optString("id").trim()
                        val name = o.optString("name").trim()
                        val prompt = o.optString("prompt").trim()
                        if (id.isNotEmpty() && name.isNotEmpty() && prompt.isNotEmpty()) {
                            add(Persona(id = id, name = name, prompt = prompt, builtin = false))
                        }
                    }
                }
            }.getOrDefault(emptyList())
        }
        return builtIns + custom
    }

    fun save(ctx: Context, list: List<Persona>) {
        runCatching {
            val arr = JSONArray()
            for (p in list) {
                if (p.builtin) continue
                arr.put(
                    JSONObject()
                        .put("id", p.id)
                        .put("name", p.name)
                        .put("prompt", p.prompt),
                )
            }
            File(ctx.filesDir, FILE_NAME).writeText(arr.toString())
        }
    }
}
