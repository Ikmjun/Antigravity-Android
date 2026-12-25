package com.agyapp.client

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** 一个子代理角色/类型配置（内置三款 + 用户自定义）。 */
internal data class SubagentProfile(
    val id: String,
    val name: String,
    val description: String,
    val prompt: String,
    val readonly: Boolean = false,
    val model: String = "",
    val builtin: Boolean = false,
)

/** 子代理全局设置：开关、模型、思考强度、执行轮数预算。 */
internal data class SubagentSettings(
    val enabled: Boolean = true,
    val model: String = "",              // "" = 跟随主模型
    val thinking: String = "auto",       // auto | low | medium | high
    val budgetPreset: String = "heavy",  // standard | heavy | custom
    val normalRounds: Int = 35,
    val orchestratorRounds: Int = 50,
    val orchestratorCycles: Int = 10,
)

internal object SubagentConfig {
    val BUILTIN: List<SubagentProfile> = listOf(
        SubagentProfile(
            id = "explore", name = "explore",
            description = "只读探索与多源信息检索",
            prompt = "你是只读探索子代理：只做调研与信息检索，不改动任何文件或系统；返回简洁、有依据的结论。",
            readonly = true, builtin = true,
        ),
        SubagentProfile(
            id = "coder", name = "coder",
            description = "工程执行、文件编辑与终端任务",
            prompt = "你是工程执行子代理：负责读写文件、修改代码、执行终端命令并验证结果；完成后简明汇报改了什么、结果如何。",
            readonly = false, builtin = true,
        ),
        SubagentProfile(
            id = "plan", name = "plan",
            description = "只读架构分析与分步方案设计",
            prompt = "你是只读规划子代理：分析代码与架构并给出分步实施方案，不修改文件；输出清晰的步骤与依据。",
            readonly = true, builtin = true,
        ),
    )

    private fun sp(ctx: Context) = ctx.getSharedPreferences("agy", 0)

    fun load(ctx: Context): SubagentSettings {
        val p = sp(ctx)
        return SubagentSettings(
            enabled = p.getBoolean("subagent_enabled", true),
            model = p.getString("subagent_model", null).orEmpty(),
            thinking = p.getString("subagent_thinking", null).orEmpty().ifEmpty { "auto" },
            budgetPreset = p.getString("subagent_budget_preset", null).orEmpty().ifEmpty { "heavy" },
            normalRounds = p.getInt("subagent_normal_rounds", 35),
            orchestratorRounds = p.getInt("subagent_orchestrator_rounds", 50),
            orchestratorCycles = p.getInt("subagent_orchestrator_cycles", 10),
        )
    }

    fun save(ctx: Context, s: SubagentSettings) {
        sp(ctx).edit()
            .putBoolean("subagent_enabled", s.enabled)
            .putString("subagent_model", s.model)
            .putString("subagent_thinking", s.thinking)
            .putString("subagent_budget_preset", s.budgetPreset)
            .putInt("subagent_normal_rounds", s.normalRounds)
            .putInt("subagent_orchestrator_rounds", s.orchestratorRounds)
            .putInt("subagent_orchestrator_cycles", s.orchestratorCycles)
            .apply()
    }

    fun encodeProfiles(list: List<SubagentProfile>): String {
        val arr = JSONArray()
        for (p in list) {
            arr.put(
                JSONObject()
                    .put("id", p.id)
                    .put("name", p.name)
                    .put("description", p.description)
                    .put("prompt", p.prompt)
                    .put("readonly", p.readonly)
                    .put("model", p.model),
            )
        }
        return arr.toString()
    }

    fun decodeProfiles(json: String): List<SubagentProfile> {
        val arr = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
        val out = ArrayList<SubagentProfile>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optStringOrEmpty("id")
            if (id.isEmpty()) continue
            out.add(
                SubagentProfile(
                    id = id,
                    name = o.optStringOrEmpty("name").ifEmpty { "自定义子代理" },
                    description = o.optStringOrEmpty("description"),
                    prompt = o.optStringOrEmpty("prompt"),
                    readonly = o.optBoolean("readonly", false),
                    model = o.optStringOrEmpty("model"),
                    builtin = false,
                ),
            )
        }
        return out
    }

    fun customProfiles(ctx: Context): List<SubagentProfile> =
        decodeProfiles(sp(ctx).getString("subagents_custom", null).orEmpty())

    fun saveCustom(ctx: Context, list: List<SubagentProfile>) {
        sp(ctx).edit().putString("subagents_custom", encodeProfiles(list)).apply()
    }

    fun addCustom(ctx: Context, p: SubagentProfile): SubagentProfile {
        val list = customProfiles(ctx).toMutableList()
        var name = p.name.trim().ifEmpty { "自定义子代理" }
        val base = name
        var n = 2
        while (list.any { it.name == name }) {
            name = "$base-$n"
            n++
        }
        val created = p.copy(id = "custom-${System.currentTimeMillis()}", name = name, builtin = false)
        list.add(created)
        saveCustom(ctx, list)
        return created
    }

    fun updateCustom(ctx: Context, p: SubagentProfile) {
        val list = customProfiles(ctx).toMutableList()
        val idx = list.indexOfFirst { it.id == p.id }
        if (idx < 0) return
        list[idx] = p.copy(builtin = false)
        saveCustom(ctx, list)
    }

    fun removeCustom(ctx: Context, id: String) {
        val list = customProfiles(ctx).filter { it.id != id }
        saveCustom(ctx, list)
    }

    fun allProfiles(ctx: Context): List<SubagentProfile> = BUILTIN + customProfiles(ctx)

    fun findProfileIn(list: List<SubagentProfile>, type: String): SubagentProfile? =
        list.firstOrNull { it.id == type || it.name == type }

    fun findProfile(ctx: Context, type: String): SubagentProfile? =
        findProfileIn(allProfiles(ctx), type)

    fun budgetLabel(s: SubagentSettings): String = when (s.budgetPreset) {
        "standard" -> "标准 · 普通 15 轮 / 编排 30 轮×5 次"
        "heavy" -> "重度工程 · 普通 ${s.normalRounds} 轮 / 编排 ${s.orchestratorRounds} 轮×${s.orchestratorCycles} 次"
        else -> "自定义 · 普通 ${s.normalRounds} 轮 / 编排 ${s.orchestratorRounds} 轮×${s.orchestratorCycles} 次"
    }

    const val FOOTER = "此副模型与思考等级也会作为「双阶段编排」模式的执行层模型；留空沿用主模型时会自动平滑降档思考以加快执行。"
}
