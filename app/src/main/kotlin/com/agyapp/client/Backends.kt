package com.agyapp.client

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * AI 后端描述：agyapp 走的是 ACP（Agent Client Protocol，JSON-RPC over stdio）。
 * agy 只是其中一个后端；任何说 ACP 的 CLI（Codex、Claude Code、Gemini CLI、OpenCode …）
 * 只要在手机上能跑起来，都可以用同一套客户端链路接入。
 *
 * 参考 dsh-go（ccch1mneyyy/dsh-go）的 ACP_PRESETS 与 custom-acp 设计：
 *  - 每个后端 = 一条可执行命令 + 参数 + 独立 HOME；
 *  - 能力位决定 UI/协议里哪些动作可用（模型表、MCP、系统提示 …）；
 *  - 自定义 ACP 后端存在 prefs 里，可增删。
 */
data class BackendSpec(
    val id: String,
    val label: String,
    val command: String,
    val args: List<String>,
    val capabilities: Set<String>,
    val hint: String = "",
    val builtin: Boolean = true,
) {
    fun cap(name: String): Boolean = name in capabilities
}

object Backends {
    const val CAP_SYSTEM_PROMPT = "systemPrompt"
    const val CAP_MODELS = "models"
    const val CAP_MCP = "mcp"
    const val DEFAULT_ID = "agy"

    private const val PREFS = "agy"
    private const val KEY_ACTIVE = "backend_id"
    private const val KEY_CUSTOM = "backends_custom"

    private val AGY_CAPS = setOf(CAP_SYSTEM_PROMPT, CAP_MODELS, CAP_MCP)

    fun agySpec(): BackendSpec = BackendSpec(
        id = DEFAULT_ID,
        label = "Antigravity CLI",
        command = RuntimeEnv.nativeBin(),
        args = listOf("acp"),
        capabilities = AGY_CAPS,
        hint = "内置运行时，在账号页登录后即可使用。",
    )

    /** ACP 预设（对齐 dsh-go 的 ACP_PRESETS：agy / opencode / gemini / qwen / pi，另加 codex、claude 适配器）。 */
    private val ACP_PRESETS = listOf(
        BackendSpec(
            "codex", "Codex（codex-acp）", "codex-acp", emptyList(), setOf(CAP_MODELS),
            "需 Node 环境与适配器：npm i -g @zed-industries/codex-acp，并先 codex login",
        ),
        BackendSpec(
            "claude", "Claude Code（claude-code-acp）", "claude-code-acp", emptyList(), setOf(CAP_MODELS),
            "需 Node 环境与适配器：npm i -g @zed-industries/claude-code-acp，并先 claude 登录",
        ),
        BackendSpec(
            "gemini", "Gemini CLI", "gemini", listOf("--experimental-acp"), setOf(CAP_MODELS),
            "需安装 Gemini CLI：npm i -g @google/gemini-cli，并先 gemini 登录",
        ),
        BackendSpec(
            "opencode", "OpenCode", "opencode", listOf("acp"), setOf(CAP_MODELS),
            "需安装 OpenCode：npm i -g opencode-ai",
        ),
        BackendSpec(
            "qwen", "Qwen Code", "qwen", listOf("--experimental-acp"), setOf(CAP_MODELS),
            "需安装 Qwen Code：npm i -g @qwen-code/qwen-code",
        ),
        BackendSpec(
            "pi", "Pi", "pi-acp", emptyList(), setOf(CAP_MODELS),
            "需安装 Pi 与适配器：npm i -g @earendil-works/pi-coding-agent pi-acp",
        ),
    )

    fun builtinSpecs(): List<BackendSpec> = listOf(agySpec()) + ACP_PRESETS

    fun customSpecs(ctx: Context): List<BackendSpec> {
        val raw = ctx.getSharedPreferences(PREFS, 0).getString(KEY_CUSTOM, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id")
                    val label = o.optString("label")
                    val cmd = o.optString("command")
                    if (id.isBlank() || label.isBlank() || cmd.isBlank()) continue
                    val args = o.optJSONArray("args")?.let { a -> (0 until a.length()).map { a.optString(it) } }
                        ?: emptyList()
                    add(BackendSpec(id, label, cmd, args, setOf(CAP_MODELS), "", builtin = false))
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveCustomSpecs(ctx: Context, specs: List<BackendSpec>) {
        val arr = JSONArray()
        specs.filter { !it.builtin }.forEach { sp ->
            arr.put(
                JSONObject()
                    .put("id", sp.id)
                    .put("label", sp.label)
                    .put("command", sp.command)
                    .put("args", JSONArray(sp.args)),
            )
        }
        ctx.getSharedPreferences(PREFS, 0).edit().putString(KEY_CUSTOM, arr.toString()).apply()
    }

    fun addCustomSpec(ctx: Context, label: String, command: String, args: List<String>): BackendSpec? {
        val l = label.trim()
        val c = command.trim()
        if (l.isEmpty() || c.isEmpty()) return null
        val id = "custom-" + Integer.toHexString((l + c).hashCode()) + "-" + System.currentTimeMillis().toString(36)
        val spec = BackendSpec(id, l, c, args, setOf(CAP_MODELS), "", builtin = false)
        saveCustomSpecs(ctx, customSpecs(ctx) + spec)
        return spec
    }

    fun removeCustomSpec(ctx: Context, id: String) {
        saveCustomSpecs(ctx, customSpecs(ctx).filterNot { it.id == id })
        if (activeId(ctx) == id) setActive(ctx, DEFAULT_ID)
    }

    fun allSpecs(ctx: Context): List<BackendSpec> = builtinSpecs() + customSpecs(ctx)

    fun activeId(ctx: Context): String {
        val id = ctx.getSharedPreferences(PREFS, 0).getString(KEY_ACTIVE, DEFAULT_ID) ?: DEFAULT_ID
        return if (allSpecs(ctx).any { it.id == id }) id else DEFAULT_ID
    }

    fun setActive(ctx: Context, id: String) {
        ctx.getSharedPreferences(PREFS, 0).edit().putString(KEY_ACTIVE, id).apply()
    }

    fun active(ctx: Context): BackendSpec =
        allSpecs(ctx).firstOrNull { it.id == activeId(ctx) } ?: agySpec()

    /** 每个后端一个独立 HOME：agy 沿用原来的 home 目录（登录态不变），其它后端各用各的。 */
    fun homeDir(spec: BackendSpec): String {
        if (spec.id == DEFAULT_ID) return RuntimeEnv.homeDir()
        return File(RuntimeEnv.agyRoot(), "backends/${spec.id}/home").absolutePath
    }

    /** 命令是否真的能跑：绝对路径看可执行位；裸命令名用 sh -c command -v 查 PATH。 */
    fun probe(spec: BackendSpec): Boolean {
        if (spec.command.startsWith("/")) return runCatching { File(spec.command).canExecute() }.getOrDefault(false)
        val home = homeDir(spec)
        val path = pathFor(home)
        val p = runCatching { RuntimeEnv.exec("PATH=${shq(path)} command -v ${shq(spec.command)} 2>/dev/null") }
            .getOrNull() ?: return false
        val out = runCatching { p.inputStream.bufferedReader().readText().trim() }.getOrDefault("")
        runCatching { p.waitFor() }
        return out.startsWith("/")
    }

    /** 后端的 PATH：先各后端 HOME 下的本地 bin（npm -g 常见落点），再内置运行时目录，最后系统目录。 */
    fun pathFor(home: String, binDir: String = ""): String = buildString {
        if (binDir.isNotEmpty()) append(binDir).append(':')
        append(home).append("/.local/bin:")
        append(home).append("/.npm-global/bin:")
        append(home).append("/.npm/bin:")
        append("/data/local/tmp/agy/bin:")
        append("/system/bin:/system/xbin:/vendor/bin")
    }
}
