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

    /** 短标签：直接贴在列表行里。 */
    val label: String get() = when (this) {
        is Usable -> "可用"
        is NeedsAuth -> "待授权"
        is Broken -> "不可用"
    }

    /** 一行说明：展开或用 toast 展示。 */
    val detail: String get() = when (this) {
        is Usable -> if (account.isBlank()) "已登录，可以正常调用" else "已登录：$account"
        is NeedsAuth -> "已就绪，只差 Google 账号授权"
        is Broken -> if (fix.isBlank()) reason else "$reason\n建议：$fix"
    }

    /** 排序权重：可用 > 待授权 > 不可用，列表里把能用的排前面。 */
    val rank: Int get() = when (this) {
        is Usable -> 0
        is NeedsAuth -> 1
        is Broken -> 2
    }
}

internal object PluginHealthCheck {

    /**
     * 检查一个插件的健康状态。会真实调用 `auth status`，**必须在 IO 线程执行**。
     *
     * @param proxyUrl 用户配置的代理，透传给 CLI 环境
     */
    fun check(pluginName: String, proxyUrl: String): PluginHealth {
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

        // 3) 授权状态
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