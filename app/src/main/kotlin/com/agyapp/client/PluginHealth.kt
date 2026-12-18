package com.agyapp.client

import java.io.File

/**
 * 插件健康状态：装完之后到底「能不能用」。
 *
 * 现状痛点：插件装完了只显示「已安装」，用户不知道还要不要授权、网络通不通，
 * 只能自己点「授权」碰运气。这里把判断拆成三档：
 *
 *  - [Usable]      可用：CLI 在、二进制 patch 过、resolv.conf 有、授权已登录
 *  - [NeedsAuth]  待授权：一切就绪，只差登录
 *  - [Broken]     不可用：缺 CLI / 缺网络配置 / 登录状态读不出来，并给出具体原因
 *
 * 判定全部来自本机真实文件与 CLI 输出，不做静态猜测。
 */
internal sealed class PluginHealth {
    /** 可用。 */
    data class Usable(val account: String = "") : PluginHealth()

    /** 只差授权。 */
    object NeedsAuth : PluginHealth()

    /** 不可用，[reason] 是给人看的一句话，[fix] 是可执行的处理建议。 */
    data class Broken(val reason: String, val fix: String = "") : PluginHealth()

    /**
     * 权限不被 Google 放行：服务端拒绝，跟本机网络/证书无关，重试也没用。
     * 单独成档是为了不与 [Broken]（本机能修）混在一起，避免给用户「点修复就能好」的错觉。
     */
    data class Blocked(val reason: String) : PluginHealth()

    /**
     * 远程 MCP 插件（zapier / cloudflare / whenever 等）。
     * 这类插件没有本机 CLI，授权由命令行侧对接远端服务器完成，
     * 所以不能按「可用/待授权」评价，只能说明它已接入、在对话里使用。
     */
    data class RemoteMcp(val servers: List<String>) : PluginHealth()

    /** 短标签：直接贴在列表行里。 */
    val label: String get() = when (this) {
        is Usable -> "可用"
        is NeedsAuth -> "待授权"
        is Broken -> "不可用"
        is Blocked -> "无法授权"
        is RemoteMcp -> "远程服务"
    }

    /** 一行说明：展开或用 toast 展示。 */
    val detail: String get() = when (this) {
        is Usable -> if (account.isBlank()) "已登录，可以正常调用" else "已登录：$account"
        is NeedsAuth -> "已就绪，只差 Google 账号授权"
        is Broken -> if (fix.isBlank()) reason else "$reason\n建议：$fix"
        is Blocked -> reason
        is RemoteMcp -> "已接入：${servers.joinToString("、")}。直接在对话里让 Agent 调用即可，首次使用会引导你登录"
    }

    /** 排序权重：可用 > 待授权 > 不可用，列表里把能用的排前面。 */
    val rank: Int get() = when (this) {
        is Usable -> 0
        is NeedsAuth -> 1
        is Broken -> 2
        is Blocked -> 3
        is RemoteMcp -> 1
    }
}

internal object PluginHealthCheck {

    /**
     * 检查一个插件的健康状态。会真实调用 `auth status`，**必须在 IO 线程执行**。
     *
     * @param proxyUrl 用户配置的代理，透传给 CLI 环境
     */
    fun check(pluginName: String, proxyUrl: String): PluginHealth {
        // 0) 远程 MCP 依赖 Antigravity 账号登录：
        //    CLI 日志明确写着 "Not reloading plugin MCP servers: cannot get the signed-in user"，
        //    没登录时它根本不加载插件 MCP，表现为「装了插件但完全没反应」。
        if (McpPluginBridge.isRemoteMcp(pluginName) && !isAntigravitySignedIn()) {
            return PluginHealth.Broken(
                reason = "尚未登录 Antigravity 账号，插件 MCP 服务不会被加载",
                fix = "先在设置里完成 Antigravity 账号登录",
            )
        }

        // 0.1) 远程 MCP 类插件（zapier / cloudflare / whenever 等）没有 CLI 二进制，
        //    它的「授权」由 CLI 侧对 MCP 服务器做 OAuth，不是本机的 auth login。
        //    这里判断依据是插件目录里有没有 mcp_config.json 的 serverUrl。
        if (McpPluginBridge.isRemoteMcp(pluginName)) {
            val servers = McpPluginBridge.serversOf(pluginName).map { it.first }
            // registeredServers() 返回数组（ACP 要求数组格式），按 name 字段比对
            val registeredArr = McpPluginBridge.registeredServers()
            val registeredNames = buildSet {
                for (i in 0 until registeredArr.length()) {
                    registeredArr.optJSONObject(i)?.optString("name")?.takeIf { it.isNotBlank() }
                        ?.let { add(it) }
                }
            }
            val missing = servers.filter { it !in registeredNames }
            return if (missing.isEmpty()) {
                PluginHealth.RemoteMcp(servers)
            } else {
                PluginHealth.Broken(
                    reason = "远程 MCP 服务没有注册到命令行（${missing.joinToString("、")}）",
                    fix = "点「修复」重新注册",
                )
            }
        }

        // 1) CLI 可执行文件在不在
        val cli = PluginAuth.cliPath(pluginName)
            ?: return PluginHealth.Broken(
                reason = "找不到插件命令行程序",
                fix = "卸载后重新安装，可能是安装中断留下的残件",
            )
        if (!File(cli).canExecute()) {
            return PluginHealth.Broken(
                reason = "插件命令行没有执行权限",
                fix = "点「修复插件网络」重新赋予权限，或重装该插件",
            )
        }

        // 2) 网络前置：resolv.conf 与二进制 patch。这两项任一缺失，Go 二进制连不上 Google
        val netIssue = PluginNet.diagnose(pluginName)
        if (netIssue != null) {
            return PluginHealth.Broken(reason = netIssue.first, fix = netIssue.second)
        }

        // 3) 权限范围：申请了 Google 受限 scope 的插件，官方客户端没资格申请，
        //    授权页必然 403 restricted_client。这是服务端拒绝，本机修不了，要提前讲清楚，
        //    别让用户反复点「授权」白折腾。
        // 先查实测名单（准），再退回二进制扫描（兜底）
        val known = PluginNet.restrictedReason(pluginName)
        val scanned = if (known == null) PluginNet.restrictedScopes(pluginName) else emptyList()
        if (known != null || scanned.isNotEmpty()) {
            val what = known ?: scanned.joinToString("、")
            return PluginHealth.Blocked(
                reason = "Google 拒绝了这个插件申请的权限（$what）。\n" +
                    "这些属于 Google 受限权限范围，官方客户端不具备申请资格，重新授权也不会成功。",
            )
        }

        // 4) 授权状态
        val status = PluginAuth.status(pluginName, proxyUrl)
        return when {
            PluginAuth.statusSaysLoggedIn(status) -> {
                // 从 "Logged in as xxx@gmail.com" 里抠出账号，抠不到就算空
                val account = Regex("""[\w.+-]+@[\w.-]+\.\w+""").find(status)?.value.orEmpty()
                PluginHealth.Usable(account)
            }
            // 状态读不出来（超时、CLI 崩溃）和「明确未登录」要分开对待，
            // 否则会把网络问题误报成「去授权就好」。
            status.contains("读取状态失败", ignoreCase = true) ||
                status.contains("无法启动", ignoreCase = true) ->
                PluginHealth.Broken(
                    reason = "读取登录状态失败：${status.take(120)}",
                    fix = "检查网络后重试；若反复失败，点「修复插件网络」",
                )
            else -> PluginHealth.NeedsAuth
        }
    }

    /**
     * Antigravity 账号是否已登录。
     * 只看 token 文件在不在——比起进程跑 `login --status` 快，且不阻塞 UI。
     * 文件位置与 AccountVault.ACTIVE_TOKEN 一致。
     */
    private fun isAntigravitySignedIn(): Boolean = runCatching {
        // 新版 CLI 写 -unified 后缀，两个都认
        tokenCandidates().any { File(it).isFile }
    }.getOrDefault(false)

    /** 批量检查，带一个 60 秒的进程内缓存，避免每次重组都跑一遍 CLI。 */
    private val cache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, PluginHealth>>()
    private const val CACHE_TTL_MS = 60_000L

    fun checkCached(pluginName: String, proxyUrl: String): PluginHealth {
        val now = System.currentTimeMillis()
        cache[pluginName]?.let { (at, h) ->
            if (now - at < CACHE_TTL_MS) return h
        }
        val h = check(pluginName, proxyUrl)
        cache[pluginName] = now to h
        return h
    }

    fun invalidate(pluginName: String? = null) {
        if (pluginName == null) cache.clear() else cache.remove(pluginName)
    }
}