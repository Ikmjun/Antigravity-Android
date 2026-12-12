package com.agyapp.client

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
        return added
    }

    /** 卸载插件时，把对应的 MCP 服务器一并移除，避免留下死配置。 */
    fun unregister(s: AgySession, pluginName: String) {
        serversOf(pluginName).forEach { (name, _) ->
            runCatching { s.runCliWithCode("mcp remove ${shq(name)}") }
        }
    }

    /**
     * 已注册的 MCP 服务器，读 CLI 的配置文件。
     * 用于 ACP 会话创建时把服务器挂进去（此前写死空数组，导致插件在会话里不可见）。
     */
    fun registeredServers(): JSONObject = runCatching {
        val f = File(RuntimeEnv.homeDir(), ".gemini/config/mcp_config.json")
        if (!f.isFile) return JSONObject()
        val root = JSONObject(f.readText())
        val servers = root.optJSONObject("mcpServers") ?: return JSONObject()
        val out = JSONObject()
        servers.keys().forEach { key ->
            val s = servers.optJSONObject(key) ?: return@forEach
            // disabled 的不要带进会话
            if (s.optBoolean("disabled", false)) return@forEach
            val entry = JSONObject()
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
            out.put(key, entry)
        }
        out
    }.getOrDefault(JSONObject())

    private fun shq(x: String) = "'" + x.replace("'", "'\\''") + "'"

    /** 供 UI 展示：当前已注册几个 MCP 服务器。 */
    fun registeredCount(): Int = runCatching { registeredServers().length() }.getOrDefault(0)
}