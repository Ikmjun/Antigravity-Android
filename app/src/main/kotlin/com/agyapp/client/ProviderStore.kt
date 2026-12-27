package com.agyapp.client

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI

/** 模型提供商协议类型。 */
enum class ProviderProtocol(val label: String) {
    OpenAiChat("OpenAI Chat"),
    OpenAiResponses("OpenAI Responses"),
    AnthropicMessages("Anthropic Messages"),
    Gemini("Gemini Interactions"),
}

/** 一个模型提供商（内置或自定义）。 */
data class ProviderDef(
    val id: String,
    val name: String,
    val baseUrl: String,
    val protocol: ProviderProtocol,
    val models: List<String>,
    val builtin: Boolean = true,
    val badge: String = "",
    val badgeColor: Long = 0xFF3A3A3C,
    val iconRes: Int = 0,
)

/** models.dev 目录里的一条提供商。 */
data class ModelsDevProvider(
    val id: String,
    val name: String,
    val api: String,
    val models: List<String>,
)

/** 模型提供商的本地存储与 16 家内置定义（API Key / 模型选择 / 当前 provider 都在 prefs \"agy\"）。 */
object ProviderStore {
    private const val PREFS = "agy"
    private const val KEY_CUSTOM = "providers_custom"
    private const val KEY_ACTIVE = "provider_active"
    private const val KEY_KEY_PREFIX = "provider_key_"
    private const val KEY_MODEL_PREFIX = "provider_model_"
    private const val KEY_MODELS_PREFIX = "provider_models_"
    private const val KEY_SORT = "provider_sort"
    private const val LEGACY_BASE_URL = "openai_base_url"
    private const val LEGACY_API_KEY = "openai_api_key"
    private const val LEGACY_MODEL = "openai_model"
    private const val LEGACY_PROFILES = "openai_profiles"
    private const val LEGACY_ACTIVE_PROFILE = "openai_active_profile"

    fun builtin(): List<ProviderDef> = listOf(
        ProviderDef("openai", "OpenAI", "https://api.openai.com/v1", ProviderProtocol.OpenAiResponses,
            listOf("gpt-5", "gpt-5-mini", "o4-mini"), badge = "O", badgeColor = 0xFF10A37F, iconRes = R.drawable.ic_provider_openai),
        ProviderDef("anthropic", "Anthropic", "https://api.anthropic.com", ProviderProtocol.AnthropicMessages,
            listOf("claude-sonnet-4-5", "claude-opus-4-1", "claude-haiku-4-5", "claude-3-7-sonnet", "claude-3-5-haiku"), badge = "A", badgeColor = 0xFFD97757, iconRes = R.drawable.ic_provider_anthropic),
        ProviderDef("dashscope", "阿里百炼", "https://dashscope.aliyuncs.com/compatible-mode/v1", ProviderProtocol.OpenAiChat,
            listOf("qwen3-max", "qwen3-coder-plus", "qwen-plus", "qwen-turbo", "qwen-vl-max", "qwen2.5-72b-instruct", "qwq-plus"), badge = "阿", badgeColor = 0xFF615CED, iconRes = R.drawable.ic_provider_dashscope),
        ProviderDef("deepseek", "DeepSeek", "https://api.deepseek.com", ProviderProtocol.OpenAiChat,
            listOf("deepseek-chat", "deepseek-reasoner"), badge = "D", badgeColor = 0xFF4D6BFE, iconRes = R.drawable.ic_provider_deepseek),
        ProviderDef("kimi", "Kimi", "https://api.moonshot.cn/v1", ProviderProtocol.OpenAiChat,
            listOf("kimi-k2-0905-preview", "moonshot-v1-128k"), badge = "K", badgeColor = 0xFF111111, iconRes = R.drawable.ic_provider_kimi),
        ProviderDef("mimo", "MiMo", "https://api.xiaomimimo.com/v1", ProviderProtocol.OpenAiChat,
            listOf("mimo-v2-flash", "mimo-v2-pro", "mimo-v2-vl", "mimo-v2-thinking"), badge = "M", badgeColor = 0xFF1F1F1F, iconRes = R.drawable.ic_provider_mimo),
        ProviderDef("minimax", "MiniMax", "https://api.minimaxi.com/v1", ProviderProtocol.OpenAiChat,
            listOf("MiniMax-M2"), badge = "Mi", badgeColor = 0xFFE5484D, iconRes = R.drawable.ic_provider_minimax),
        ProviderDef("stepfun", "StepFun", "https://api.stepfun.com/v1", ProviderProtocol.OpenAiChat,
            listOf("step-3", "step-2-16k"), badge = "S", badgeColor = 0xFF111111, iconRes = R.drawable.ic_provider_stepfun),
        ProviderDef("siliconflow", "硅基流动", "https://api.siliconflow.cn/v1", ProviderProtocol.OpenAiChat,
            emptyList(), badge = "硅", badgeColor = 0xFF6D4AFF, iconRes = R.drawable.ic_provider_siliconflow),
        ProviderDef("openrouter", "OpenRouter", "https://openrouter.ai/api/v1", ProviderProtocol.OpenAiChat,
            emptyList(), badge = "O", badgeColor = 0xFF222222, iconRes = R.drawable.ic_provider_openrouter),
        ProviderDef("xai", "xAI", "https://api.x.ai/v1", ProviderProtocol.OpenAiChat,
            emptyList(), badge = "x", badgeColor = 0xFF111111, iconRes = R.drawable.ic_provider_xai),
        ProviderDef("gemini", "Gemini", "https://generativelanguage.googleapis.com/v1beta", ProviderProtocol.Gemini,
            listOf("gemini-2.5-pro", "gemini-2.5-flash", "gemini-2.5-flash-lite", "gemini-2.5-pro-preview", "gemini-3-pro-preview", "gemini-3-flash"), badge = "G", badgeColor = 0xFF4285F4, iconRes = R.drawable.ic_provider_gemini),
        ProviderDef("volcengine", "火山方舟", "https://ark.cn-beijing.volces.com/api/v3", ProviderProtocol.OpenAiResponses,
            listOf("doubao-seed-1-6", "doubao-seed-1-6-flash", "doubao-1-5-pro-32k", "kimi-k2-250711"), badge = "火", badgeColor = 0xFF3370FF, iconRes = R.drawable.ic_provider_volcengine),
        ProviderDef("zhipu", "智谱 AI", "https://open.bigmodel.cn/api/v1", ProviderProtocol.OpenAiResponses,
            listOf("glm-4.6", "glm-4.5", "glm-4.5-air", "glm-4.5v"), badge = "Z", badgeColor = 0xFF111111, iconRes = R.drawable.ic_provider_zhipu),
        ProviderDef("tencent", "腾讯混元", "https://tokenhub.tencentmaas.com/v1", ProviderProtocol.OpenAiResponses,
            listOf("hunyuan-turbos-latest", "hunyuan-t1-latest"), badge = "腾", badgeColor = 0xFF2B5FF0, iconRes = R.drawable.ic_provider_tencent),
        ProviderDef("qianfan", "百度千帆", "https://qianfan.baidubce.com/v2", ProviderProtocol.OpenAiChat,
            listOf("ernie-4.5-turbo-128k", "ernie-x1-32k"), badge = "q", badgeColor = 0xFF2468F2, iconRes = R.drawable.ic_provider_qianfan),
    )

    private fun sp(ctx: Context) = ctx.getSharedPreferences(PREFS, 0)

    fun customProviders(ctx: Context): List<ProviderDef> {
        val raw = sp(ctx).getString(KEY_CUSTOM, null).orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id").trim()
                    if (id.isEmpty()) continue
                    val modelsArr = o.optJSONArray("models")
                    val models = buildList {
                        if (modelsArr != null) for (j in 0 until modelsArr.length()) {
                            val m = modelsArr.optString(j).trim()
                            if (m.isNotEmpty()) add(m)
                        }
                    }
                    add(
                        ProviderDef(
                            id = id,
                            name = o.optString("name").ifBlank { "自定义提供商" },
                            baseUrl = o.optString("baseUrl"),
                            protocol = runCatching { ProviderProtocol.valueOf(o.optString("protocol")) }
                                .getOrDefault(ProviderProtocol.OpenAiChat),
                            models = models,
                            builtin = false,
                            badge = o.optString("badge").ifBlank { o.optString("name").take(1).ifBlank { "?" } },
                            badgeColor = o.optLong("badgeColor", 0xFF5A5A5E),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveCustomProviders(ctx: Context, list: List<ProviderDef>) {
        val arr = JSONArray()
        list.filter { !it.builtin }.forEach { p ->
            val models = JSONArray()
            p.models.forEach { models.put(it) }
            arr.put(
                JSONObject()
                    .put("id", p.id)
                    .put("name", p.name)
                    .put("baseUrl", p.baseUrl)
                    .put("protocol", p.protocol.name)
                    .put("models", models)
                    .put("badge", p.badge)
                    .put("badgeColor", p.badgeColor),
            )
        }
        sp(ctx).edit().putString(KEY_CUSTOM, arr.toString()).apply()
    }

    fun allProviders(ctx: Context): List<ProviderDef> = builtin() + customProviders(ctx)

    fun addCustomProvider(
        ctx: Context,
        name: String,
        baseUrl: String,
        protocol: ProviderProtocol = ProviderProtocol.OpenAiChat,
        models: List<String> = emptyList(),
    ): ProviderDef {
        val cleanName = name.trim().ifBlank { "自定义提供商" }
        val cleanUrl = baseUrl.trim()
        val id = "custom-" + Integer.toHexString(cleanUrl.hashCode()) + "-" + System.currentTimeMillis()
        val p = ProviderDef(
            id = id,
            name = cleanName,
            baseUrl = cleanUrl,
            protocol = protocol,
            models = models,
            builtin = false,
            badge = cleanName.take(1).ifBlank { "?" },
            badgeColor = 0xFF5A5A5E,
        )
        saveCustomProviders(ctx, customProviders(ctx) + p)
        if (models.isNotEmpty()) setCachedModels(ctx, id, models)
        return p
    }

    /** 更新一条自定义提供商（按 id 替换；内置项不可改，原样忽略）。 */
    fun updateCustomProvider(ctx: Context, updated: ProviderDef) {
        if (updated.builtin) return
        val list = customProviders(ctx)
        val idx = list.indexOfFirst { it.id == updated.id }
        if (idx < 0) return
        val cleanName = updated.name.trim().ifBlank { "自定义提供商" }
        val normalized = updated.copy(
            name = cleanName,
            baseUrl = updated.baseUrl.trim(),
            badge = cleanName.take(1).ifBlank { "?" },
        )
        val next = list.toMutableList()
        next[idx] = normalized
        saveCustomProviders(ctx, next)
        if (normalized.models.isNotEmpty()) setCachedModels(ctx, normalized.id, normalized.models)
    }

    fun removeCustomProvider(ctx: Context, id: String) {
        saveCustomProviders(ctx, customProviders(ctx).filterNot { it.id == id })
        val e = sp(ctx).edit()
        e.remove(KEY_KEY_PREFIX + id)
        e.remove(KEY_MODEL_PREFIX + id)
        e.remove(KEY_MODELS_PREFIX + id)
        if (sp(ctx).getString(KEY_ACTIVE, null) == id) e.remove(KEY_ACTIVE)
        e.apply()
    }

    /** 已持久化的当前 provider（provider_active 命中才返回，不做默认回落）。 */
    fun storedActiveProvider(ctx: Context): ProviderDef? {
        val stored = sp(ctx).getString(KEY_ACTIVE, null).orEmpty()
        if (stored.isBlank()) return null
        return allProviders(ctx).firstOrNull { it.id == stored }
    }

    /**
     * 清理旧版遗留：明文 openai_api_key 就地加密；删除已废弃的 openai_profiles /
     * openai_active_profile（旧 profile JSON 含明文 apiKey，代码已无对应类型）。
     * 与 provider_active 是否已存在无关，每次都可安全重入。
     */
    private fun cleanupLegacyPlaintext(ctx: Context) {
        val prefs = sp(ctx)
        val e = prefs.edit()
        var dirty = false
        val legacyKey = prefs.getString(LEGACY_API_KEY, null).orEmpty()
        if (legacyKey.isNotBlank() && !legacyKey.startsWith(SecretStore.PREFIX)) {
            val enc = SecretStore.encrypt(ctx, legacyKey)
            if (enc != null) {
                e.putString(LEGACY_API_KEY, enc)
                dirty = true
            } else {
                Log.w("ProviderStore", "legacy api key encrypt failed; keep plaintext untouched")
            }
        }
        if (prefs.contains(LEGACY_PROFILES)) { e.remove(LEGACY_PROFILES); dirty = true }
        if (prefs.contains(LEGACY_ACTIVE_PROFILE)) { e.remove(LEGACY_ACTIVE_PROFILE); dirty = true }
        if (dirty) e.apply()
    }

    /** 把旧版 openai_* prefs 迁移进 ProviderStore（仅当 provider_active 为空且 baseUrl 能匹配到提供商）。 */
    fun migrateLegacyIfNeeded(ctx: Context) {
        val prefs = sp(ctx)
        cleanupLegacyPlaintext(ctx)
        if (prefs.getString(KEY_ACTIVE, null).orEmpty().isNotBlank()) return
        val cfgUrl = prefs.getString(LEGACY_BASE_URL, null).orEmpty().trimEnd('/')
        if (cfgUrl.isBlank()) return
        val match = allProviders(ctx).firstOrNull { it.baseUrl.trimEnd('/') == cfgUrl } ?: return
        val e = prefs.edit()
        if (prefs.getString(KEY_KEY_PREFIX + match.id, null).orEmpty().isBlank()) {
            val legacyKey = SecretStore.decrypt(ctx, prefs.getString(LEGACY_API_KEY, null).orEmpty()).trim()
            if (legacyKey.isNotBlank()) SecretStore.encrypt(ctx, legacyKey)?.let { e.putString(KEY_KEY_PREFIX + match.id, it) }
        }
        if (prefs.getString(KEY_MODEL_PREFIX + match.id, null).orEmpty().isBlank()) {
            val legacyModel = prefs.getString(LEGACY_MODEL, null).orEmpty().trim()
            if (legacyModel.isNotBlank()) e.putString(KEY_MODEL_PREFIX + match.id, legacyModel)
        }
        e.putString(KEY_ACTIVE, match.id)
        e.apply()
    }

    /** 当前选中的提供商 id；没存过时按已配置的旧 OpenAI baseUrl 反查，再回落 deepseek。 */
    fun activeProviderId(ctx: Context): String {
        migrateLegacyIfNeeded(ctx)
        val stored = sp(ctx).getString(KEY_ACTIVE, null).orEmpty()
        if (stored.isNotBlank()) {
            if (allProviders(ctx).any { it.id == stored }) return stored
        }
        val cfgUrl = sp(ctx).getString(LEGACY_BASE_URL, null).orEmpty().trimEnd('/')
        if (cfgUrl.isNotBlank()) {
            allProviders(ctx).firstOrNull { it.baseUrl.trimEnd('/') == cfgUrl }?.let { return it.id }
        }
        return "deepseek"
    }

    fun activeProvider(ctx: Context): ProviderDef? {
        val id = activeProviderId(ctx)
        return allProviders(ctx).firstOrNull { it.id == id }
    }

    fun setActiveProviderId(ctx: Context, id: String?) {
        val e = sp(ctx).edit()
        if (id.isNullOrBlank()) e.remove(KEY_ACTIVE) else e.putString(KEY_ACTIVE, id)
        e.apply()
    }

    fun sortMode(ctx: Context): String =
        sp(ctx).getString(KEY_SORT, "default").orEmpty().ifBlank { "default" }

    fun setSortMode(ctx: Context, mode: String) {
        sp(ctx).edit().putString(KEY_SORT, if (mode == "name") "name" else "default").apply()
    }

    private val apiKeyCache = java.util.concurrent.ConcurrentHashMap<String, String>()
    @Volatile private var modelCacheKey: String? = null
    @Volatile private var modelCacheValue: String = ""

    fun apiKey(ctx: Context, id: String): String {
        val raw = sp(ctx).getString(KEY_KEY_PREFIX + id, null).orEmpty()
        if (raw.isEmpty()) return ""
        if (!raw.startsWith(SecretStore.PREFIX)) return raw
        val cacheKey = id + "\u0000" + raw
        apiKeyCache[cacheKey]?.let { return it }
        val value = SecretStore.decrypt(ctx, raw)
        apiKeyCache[cacheKey] = value
        return value
    }

    /** 加密失败返回 false 且不写入明文（调用方按需提示保存失败）。 */
    fun setApiKey(ctx: Context, id: String, key: String): Boolean {
        val trimmed = key.trim()
        if (trimmed.isEmpty()) {
            apiKeyCache.keys.removeAll { it.startsWith("$id\u0000") }
            sp(ctx).edit().putString(KEY_KEY_PREFIX + id, "").apply()
            return true
        }
        val stored = SecretStore.encrypt(ctx, trimmed)
        if (stored == null) {
            Log.w("ProviderStore", "setApiKey encrypt failed for $id; refusing plaintext")
            return false
        }
        apiKeyCache.keys.removeAll { it.startsWith("$id\u0000") }
        sp(ctx).edit().putString(KEY_KEY_PREFIX + id, stored).apply()
        return true
    }

    fun chosenModel(ctx: Context, id: String): String {
        val stored = sp(ctx).getString(KEY_MODEL_PREFIX + id, null).orEmpty()
        if (stored.isNotBlank()) {
            val ck = id + "\u0000" + stored
            if (modelCacheKey == ck) return modelCacheValue
            modelCacheKey = ck
            modelCacheValue = stored
            return stored
        }
        return allProviders(ctx).firstOrNull { it.id == id }?.models?.firstOrNull().orEmpty()
    }

    fun setChosenModel(ctx: Context, id: String, model: String) {
        sp(ctx).edit().putString(KEY_MODEL_PREFIX + id, model.trim()).apply()
    }

    fun cachedModels(ctx: Context, id: String): List<String> {
        val raw = sp(ctx).getString(KEY_MODELS_PREFIX + id, null).orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val m = arr.optString(i).trim()
                    if (m.isNotEmpty()) add(m)
                }
            }
        }.getOrDefault(emptyList())
    }

    fun setCachedModels(ctx: Context, id: String, list: List<String>) {
        val arr = JSONArray()
        list.forEach { arr.put(it) }
        sp(ctx).edit().putString(KEY_MODELS_PREFIX + id, arr.toString()).apply()
    }

    fun modelsFor(ctx: Context, id: String): List<String> =
        cachedModels(ctx, id).ifEmpty { allProviders(ctx).firstOrNull { it.id == id }?.models ?: emptyList() }

    /** 导出全部提供商配置为 JSON（自定义全部 + 有 Key/模型配置的内置项）。 */
    fun exportProvidersJson(ctx: Context, includeKeys: Boolean = false): String {
        val arr = JSONArray()
        customProviders(ctx).forEach { p ->
            val o = JSONObject()
                .put("id", p.id)
                .put("name", p.name)
                .put("baseUrl", p.baseUrl)
                .put("protocol", p.protocol.name)
                .put("builtin", false)
                .put("badge", p.badge)
                .put("badgeColor", p.badgeColor)
                .put("models", JSONArray(p.models))
            if (includeKeys) {
                val key = apiKey(ctx, p.id)
                if (key.isNotBlank()) o.put("apiKey", key)
            }
            val model = sp(ctx).getString(KEY_MODEL_PREFIX + p.id, null).orEmpty()
            if (model.isNotBlank()) o.put("model", model)
            arr.put(o)
        }
        builtin().forEach { p ->
            val storedKey = sp(ctx).getString(KEY_KEY_PREFIX + p.id, null).orEmpty()
            val storedModel = sp(ctx).getString(KEY_MODEL_PREFIX + p.id, null).orEmpty()
            if (storedKey.isBlank() && storedModel.isBlank()) return@forEach
            val o = JSONObject()
                .put("id", p.id)
                .put("name", p.name)
                .put("baseUrl", p.baseUrl)
                .put("protocol", p.protocol.name)
                .put("builtin", true)
                .put("badge", p.badge)
                .put("badgeColor", p.badgeColor)
                .put("models", JSONArray(p.models))
            if (includeKeys) {
                val key = apiKey(ctx, p.id)
                if (key.isNotBlank()) o.put("apiKey", key)
            }
            if (storedModel.isNotBlank()) o.put("model", storedModel)
            arr.put(o)
        }
        return JSONObject().put("version", 1).put("providers", arr).toString(2)
    }

    /**
     * 从 JSON 导入提供商配置：自定义项按 id 新增或更新，内置项按 id 写入 Key / 模型选择。
     * 返回给人看的摘要；JSON 非法时抛 [IllegalArgumentException]。
     */
    private val PROVIDER_ID_RE = Regex("^[A-Za-z0-9_-]+$")

    internal fun isValidProviderId(id: String): Boolean = PROVIDER_ID_RE.matches(id.trim())

    /** 导入校验：只允许 https，或本机回环 http（127.0.0.1 / localhost / ::1）。 */
    internal fun isAllowedProviderBaseUrl(raw: String): Boolean {
        val u = runCatching { URI(raw.trim()) }.getOrNull() ?: return false
        val scheme = u.scheme?.lowercase() ?: return false
        val host = u.host?.lowercase() ?: return false
        if (host.isEmpty()) return false
        if (scheme == "https") return true
        if (scheme != "http") return false
        return host == "127.0.0.1" || host == "localhost" || host == "::1"
    }

    fun importProvidersJson(ctx: Context, json: String): String {
        val root = runCatching { JSONObject(json) }.getOrElse { throw IllegalArgumentException("不是有效的 JSON 文件") }
        val arr = root.optJSONArray("providers") ?: throw IllegalArgumentException("缺少 providers 列表")
        val builtinById = builtin().associateBy { it.id }
        val custom = customProviders(ctx).toMutableList()
        var addedCustom = 0
        var updatedCustom = 0
        var updatedKeys = 0
        var updatedModels = 0
        var skipped = 0
        var invalid = 0
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id").trim()
            val baseUrl = o.optString("baseUrl").trim()
            if (!isValidProviderId(id)) {
                skipped++
                invalid++
                continue
            }
            val protoRaw = o.optString("protocol").trim()
            val protocol = ProviderProtocol.entries.firstOrNull { it.name == protoRaw } ?: ProviderProtocol.OpenAiChat
            val modelsArr = o.optJSONArray("models")
            val models = buildList {
                if (modelsArr != null) for (j in 0 until modelsArr.length()) {
                    val m = modelsArr.optString(j).trim()
                    if (m.isNotEmpty()) add(m)
                }
            }
            val apiKey = o.optString("apiKey").trim()
            val model = o.optString("model").trim()
            val looksBuiltin = o.optBoolean("builtin", false) || id in builtinById
            if (looksBuiltin) {
                val target = builtinById[id]
                if (target == null) {
                    skipped++
                    continue
                }
                if (apiKey.isNotEmpty()) {
                    setApiKey(ctx, target.id, apiKey)
                    updatedKeys++
                }
                if (model.isNotEmpty()) {
                    setChosenModel(ctx, target.id, model)
                    updatedModels++
                }
                if (models.isNotEmpty()) setCachedModels(ctx, target.id, models)
                continue
            }
            if (baseUrl.isEmpty() || !isAllowedProviderBaseUrl(baseUrl)) {
                skipped++
                invalid++
                continue
            }
            val cleanName = o.optString("name").trim().ifBlank { "自定义提供商" }
            val badge = o.optString("badge").trim().ifBlank { cleanName.take(1).ifBlank { "?" } }
            val def = ProviderDef(
                id = id,
                name = cleanName,
                baseUrl = baseUrl,
                protocol = protocol,
                models = models,
                builtin = false,
                badge = badge,
                badgeColor = o.optLong("badgeColor", 0xFF5A5A5E),
            )
            val idx = custom.indexOfFirst { it.id == id }
            if (idx >= 0) {
                custom[idx] = def
                updatedCustom++
            } else {
                custom.add(def)
                addedCustom++
            }
            if (apiKey.isNotEmpty()) {
                setApiKey(ctx, id, apiKey)
                updatedKeys++
            }
            if (model.isNotEmpty()) setChosenModel(ctx, id, model)
            if (models.isNotEmpty()) setCachedModels(ctx, id, models)
        }
        saveCustomProviders(ctx, custom)
        val parts = ArrayList<String>()
        parts.add("新增 $addedCustom 个自定义提供商")
        parts.add("更新 $updatedCustom 个")
        parts.add("更新 $updatedKeys 个 API Key")
        if (skipped > 0) parts.add("跳过 $skipped 项")
        if (invalid > 0) parts.add("拒绝非法配置 $invalid 项")
        return "已导入：" + parts.joinToString("，")
    }

    /** 拉 models.dev 社区目录（https://models.dev/api.json）。调用方负责切到后台线程。 */
    fun fetchModelsDev(s: AgySession): List<ModelsDevProvider> {
        val conn = s.openHttpConnection("https://models.dev/api.json")
        try {
            conn.connectTimeout = 15000
            conn.readTimeout = 20000
            conn.setRequestProperty("Accept", "application/json")
            val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val root = JSONObject(body)
            val out = ArrayList<ModelsDevProvider>()
            val keys = root.keys()
            while (keys.hasNext()) {
                val id = keys.next()
                val o = root.optJSONObject(id) ?: continue
                val modelsObj = o.optJSONObject("models")
                val models = buildList {
                    if (modelsObj != null) {
                        val mk = modelsObj.keys()
                        while (mk.hasNext()) add(mk.next())
                    }
                }
                out.add(
                    ModelsDevProvider(
                        id = id,
                        name = o.optString("name").ifBlank { id },
                        api = o.optString("api").ifBlank { "" },
                        models = models,
                    ),
                )
            }
            return out.sortedBy { it.name.lowercase() }
        } finally {
            runCatching { conn.disconnect() }
        }
    }

    /** 模型能力标注（纯函数）：按模型名规则返回 "vision" / "reasoning" / "tools" 的子集。 */
    fun modelCapabilities(model: String): Set<String> {
        val m = model.trim().lowercase()
        if (m.isEmpty()) return setOf("tools")
        val out = LinkedHashSet<String>()
        val visionKeys = listOf(
            "vl", "vision", "omni", "gemini", "gpt-4o", "gpt-4.1", "gpt-5", "gpt-6", "claude",
            "o4", "glm-4v", "glm-4.5v", "mimo-v2-vl", "qwen-vl", "doubao-seed", "kimi-vl", "grok-4",
        )
        if (visionKeys.any { m.contains(it) }) out.add("vision")
        val reasoningKeys = listOf(
            "reason", "r1", "thinking", "o1", "o3", "o4", "qwq", "deepseek-reasoner",
            "gemini-2.5", "gemini-3", "gpt-6", "qwen3",
        )
        if (reasoningKeys.any { m.contains(it) }) out.add("reasoning")
        val noTools = listOf("o1-mini", "o1-preview")
        if (noTools.none { m.contains(it) }) out.add("tools")
        return out
    }

    /** 一组模型的能力并集（用于提供商行的能力汇总）。 */
    fun modelsCapabilities(models: List<String>): Set<String> {
        val out = LinkedHashSet<String>()
        models.forEach { out.addAll(modelCapabilities(it)) }
        return out
    }
}
