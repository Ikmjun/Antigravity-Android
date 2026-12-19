package com.agyapp.client

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 远程 MCP 类插件的注册。
 *
 * 插件分两种形态：
 *  1. **带 CLI 二进制**（gmail、gcalendar 等 Google 插件）——`plugin_data/<name>/bin/` 下有可执行文件，
 *     授权走 `PluginAuth` 那套 `auth login`。
 *  2. **远程 MCP**（zapier、cloudflare、whenever 等）——**没有二进制**，目录里只有一份
 *     `mcp_config.json`：
 *     ```
 *     { "mcpServers": { "zapier": { "serverUrl": "https://mcp.zapier.com/api/v1/connect" } } }
 *     ```
 *     这类插件必须先用 `antigravity mcp add <name> <url>` 注册成 CLI 的 MCP 服务器，
 *     否则会话里看不到它，点授权也没反应（旧版本就是如此：`cliPath` 找不到 → 直接返回 null）。
 *
 * CLI 把服务器写在 `<home>/.gemini/config/mcp_config.json`，格式为：
 * ```
 * { "mcpServers": { "<name>": { "disabled": false, "serverUrl": "<url>" } } }
 * ```
 * 我们用 CLI 自己的 `mcp add` 注册，不手写这个文件——避免与 CLI 的格式演进脱节。
 */
internal object McpPluginBridge {

    /** 插件目录（已安装插件的配置都在这里） */
    private fun pluginDir(name: String): File =
        File(RuntimeEnv.homeDir(), ".gemini/config/plugins/$name")

    /**
     * 从插件的 mcp_config.json 里读出所有 MCP 服务器。
     * 返回 (serverName, url) 列表；插件不是远程 MCP 类型时返回空。
     */
    fun serversOf(pluginName: String): List<Pair<String, String>> {
        val f = File(pluginDir(pluginName), "mcp_config.json")
        if (!f.isFile) return emptyList()
        return runCatching {
            val root = JSONObject(f.readText())
            val servers = root.optJSONObject("mcpServers") ?: return emptyList()
            buildList {
                servers.keys().forEach { key ->
                    val s = servers.optJSONObject(key) ?: return@forEach
                    val url = s.optString("serverUrl")
                        .ifBlank { s.optString("url") }
                    if (url.startsWith("http")) add(key to url)
                }
            }
        }.getOrDefault(emptyList())
    }

    /** 该插件是不是远程 MCP 类型（有 mcp_config.json 且里面是 URL）。 */
    fun isRemoteMcp(pluginName: String): Boolean = serversOf(pluginName).isNotEmpty()

    /**
     * 把插件声明的 MCP 服务器注册到 CLI。
     * 已存在同名的不重复添加（`mcp add` 本身是 upsert，重复调用无害）。
     */
    fun register(s: AgySession, pluginName: String): List<String> {
        val servers = serversOf(pluginName)
        if (servers.isEmpty()) return emptyList()
        val added = ArrayList<String>()
        for ((name, url) in servers) {
            val (code, out) = s.runCliWithCode("mcp add ${shq(name)} ${shq(url)}")
            if (code == 0 || out.contains("Added") || out.contains("Updated")) added.add(name)
        }
        cacheStamp = -1L
        cacheJson = null
        return added
    }

    /** 卸载插件时，把对应的 MCP 服务器一并移除，避免留下死配置。 */
    fun unregister(s: AgySession, pluginName: String) {
        serversOf(pluginName).forEach { (name, _) ->
            runCatching { s.runCliWithCode("mcp remove ${shq(name)}") }
        }
        cacheStamp = -1L
        cacheJson = null
    }

    /** 解析后的服务器列表内存缓存：mtime 变了才重读（每个新会话都要读一次，原来每次都磁盘解析）。 */
    @Volatile private var cacheStamp: Long = -1L
    @Volatile private var cacheJson: JSONArray? = null

    /**
     * 已注册的 MCP 服务器，读 CLI 的配置文件。
     * 用于 ACP 会话创建时把服务器挂进去（此前写死空数组，导致插件在会话里不可见）。
     */
    fun registeredServers(): JSONArray = runCatching {
        val f = File(RuntimeEnv.homeDir(), ".gemini/config/mcp_config.json")
        if (!f.isFile) return JSONArray()
        val stamp = f.lastModified()
        cacheJson?.let { if (cacheStamp == stamp) return it }
        val root = JSONObject(f.readText())
        // 注意：**配置文件**里 mcpServers 是对象（name -> config），
        // 但 **ACP session/new 的 mcpServers 参数是数组**（[]schema.MCPServerConfig）。
        // 之前误把两者当成同一种格式，传对象给 session/new 会直接报
        // "cannot unmarshal object into Go struct field ... of type []schema.MCPServerConfig"，
        // 导致会话建不起来、模型列表也为空。这里做对象→数组的转换。
        val servers = root.optJSONObject("mcpServers") ?: return JSONArray()
        val out = JSONArray()
        servers.keys().forEach { key ->
            val s = servers.optJSONObject(key) ?: return@forEach
            if (s.optBoolean("disabled", false)) return@forEach
            val entry = JSONObject().put("name", key)
            val url = s.optString("serverUrl").ifBlank { s.optString("url") }
            if (url.isNotBlank()) {
                entry.put("url", url)
                entry.put("type", "http")
            } else {
                val cmd = s.optString("command")
                if (cmd.isBlank()) return@forEach
                entry.put("command", cmd)
                s.optJSONArray("args")?.let { entry.put("args", it) }
                s.optJSONObject("env")?.let { entry.put("env", it) }
            }
            out.put(entry)
        }
        cacheStamp = stamp
        cacheJson = out
        out
    }.getOrDefault(JSONArray())

    private fun shq(x: String) = "'" + x.replace("'", "'\\''") + "'"

    /** 提到这些词就视为「可能要用任意插件」，全量挂载。 */
    private val MCP_ALL_HINTS = listOf("插件", "mcp", "plugin", "全部插件", "所有插件", "zapier 全部", "mcp 服务")

    /** 常见服务器的触发词（名称拆词之外再补的别名）。 */
    private val MCP_ALIASES = mapOf(
        "sinch" to listOf("sinch", "短信", "sms"),
        "zapier" to listOf("zapier", "自动化流程"),
        "gmail" to listOf("gmail", "邮件", "邮箱", "mail"),
        "github" to listOf("github", "仓库", "issue"),
        "pixiv" to listOf("pixiv", "插画"),
        "bilibili" to listOf("bilibili", "哔哩哔哩", "b站", "bv"),
        "xhs" to listOf("小红书", "xiaohongshu", "xhs"),
    )

    /**
     * #7 按 prompt 挑出本次会话要挂载的 MCP 服务器：
     *  - prompt 为空（预热 / 恢复会话）或提到「插件 / MCP」→ 全量；
     *  - 否则只挂 prompt 里点到名字的服务器；一个都没点到就空数组（session/new 快很多）。
     */
    fun serversForPrompt(prompt: String): JSONArray {
        val all = registeredServers()
        if (all.length() == 0) return all
        val p = prompt.trim()
        if (p.isEmpty()) return all
        val low = p.lowercase()
        if (MCP_ALL_HINTS.any { low.contains(it) }) return all
        val out = JSONArray()
        for (i in 0 until all.length()) {
            val e = all.optJSONObject(i) ?: continue
            val name = e.optString("name")
            if (name.isBlank()) continue
            val kws = buildSet {
                add(name.lowercase())
                name.lowercase().split('-', '_', '.', ' ', '/').filter { it.length >= 3 }.forEach { add(it) }
                MCP_ALIASES[name.lowercase()]?.forEach { add(it) }
            }
            if (kws.any { low.contains(it) }) out.put(e)
        }
        return out
    }

    /** 供 UI 展示：当前已注册几个 MCP 服务器。 */
    fun registeredCount(): Int = runCatching { registeredServers().length() }.getOrDefault(0)
}