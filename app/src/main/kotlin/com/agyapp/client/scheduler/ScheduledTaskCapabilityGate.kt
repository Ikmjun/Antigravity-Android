package com.agyapp.client.scheduler

/**
 * 定时任务能力边界（capabilities）→ 实际工具调用的判定。
 *
 * 为什么放在审批层而不是 CLI 层：agyapp 的 agent 跑在外部 Antigravity CLI 里，
 * 它的工具表由 CLI 自己决定，App 拿不到「这次调用属于哪个能力类别」的接口；
 * 唯一能真实拦截的点是 ACP 的 `session/request_permission`。
 *
 * 于是这里按「工具名 + 调用详情」做分类，任务里关掉哪一类就拒哪一类：
 * 默认 [ScheduledTaskCapabilities.guiTools] = false，后台静默跑的时候不会去点屏幕。
 */
internal object ScheduledTaskCapabilityGate {

    /**
     * 返回非 null 表示这次调用被任务的能力边界挡住，值是给用户看的原因。
     *
     * @param name   ACP 工具名（如 run_command / phone-ctl / web_search）
     * @param detail 工具调用的原始参数或标题，用来识别 run_command 里跑的 phone-ctl
     */
    fun denialReason(caps: ScheduledTaskCapabilities?, name: String, detail: String): String? {
        if (caps == null) return null
        val n = name.lowercase()
        val d = detail.lowercase()
        val blob = "$n $d"

        fun blocked(what: String) = "这个任务关闭了「$what」，工具调用已被拦截"

        return when {
            // 控屏（phone-ctl 及其底层 run_command）优先判定：它既是 GUI 也是终端命令
            blob.contains("phone-ctl") || blob.contains("phone_ctl") ||
                n.startsWith("phone") || n.contains("computer") ||
                n.contains("screen") || n.contains("tap") || n.contains("click") || n.contains("swipe") ->
                if (caps.guiTools) null else blocked("控屏操作")

            n.contains("mcp") || d.contains("mcp__") || d.contains("mcp /") ->
                if (caps.mcpTools) null else blocked("MCP 插件")

            n.contains("web") || n.contains("search") || n.contains("fetch") ||
                n.contains("browse") || n.contains("http") || n.contains("url") ->
                if (caps.browserTools) null else blocked("联网与浏览")

            n.contains("command") || n.contains("exec") || n.contains("shell") ||
                n.contains("bash") || n.contains("terminal") || n.contains("cmd") ->
                if (caps.terminalTools) null else blocked("终端与文件")

            else -> null
        }
    }
}