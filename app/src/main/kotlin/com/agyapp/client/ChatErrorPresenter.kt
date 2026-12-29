package com.agyapp.client

/**
 * 会话执行错误的识别与本地化。
 *
 * 服务端/CLI 会把错误当成普通回复文本吐回来（英文、无格式），直接落到正文里既刺眼又看不懂。
 * 这里做两件事：把文本归类，再给出中文标题、补充说明和可执行动作。
 *
 * 以后出现新错误时，只需要在 [rules] 里加一条正则、在 [present] 里补一段文案，
 * 界面不用动；完全没命中的错误会落到 [ChatErrorKind.Unknown]，仍然按卡片展示并保留原文。
 */
internal enum class ChatErrorKind {
    /** Claude / GPT 池额度用尽（第三方额度）。 */
    ThirdPartyQuota,

    /** 账户余额不足 / 欠费（HTTP 402、Insufficient Balance 等）。 */
    InsufficientBalance,

    /** 其他额度类（Gemini 池、单模型额度、限流）。 */
    Quota,
    Network,
    ContentSafety,
    RetriesExhausted,
    Auth,
    Timeout,

    /** ACP 会话建不起来：拿不到 sessionId、CLI 无响应等。 */
    SessionFailed,
    Unknown,
}

internal data class ChatErrorInfo(
    val kind: ChatErrorKind,
    val title: String,
    val detail: String,
    val raw: String,
    val canRetry: Boolean,
    val canSwitchModel: Boolean,
)

internal object ChatErrorPresenter {

    private class Rule(val pattern: Regex, val kind: ChatErrorKind)

    /** 规则按顺序匹配，越具体的放越前面。 */
    private val rules = listOf(
        // 会话建立失败优先：这条信息量最大，且容易被后面的通用规则误判
        Rule(Regex("会话(建立|请求)失败|session (creation|request) failed|无法创建会话"), ChatErrorKind.SessionFailed),
        Rule(Regex("(?i)third-party quota"), ChatErrorKind.ThirdPartyQuota),
        Rule(Regex("(?i)\\bhttp\\s*402\\b|insufficient[ _-]+balance|balance\\s+(is\\s+)?(insufficient|not enough|exhausted|depleted|zero)|credit[ _-]+balance\\s+is\\s+too\\s+low|payment[ _-]+required|no\\s+remaining\\s+credits?|arrearage|overdue[ -]?payment|余额不足|欠费"), ChatErrorKind.InsufficientBalance),
        Rule(Regex("(?i)individual quota|quota reached|quota exceeded|insufficient_quota|usage limit|rate limit"), ChatErrorKind.Quota),
        Rule(Regex("(?i)content safety|blocked by (content|safety)"), ChatErrorKind.ContentSafety),
        Rule(Regex("(?i)retries exhausted"), ChatErrorKind.RetriesExhausted),
        Rule(Regex("(?i)network issue|unable to connect|connection (reset|refused|closed)|no internet|offline|can't reach|check your network|workspace routing"), ChatErrorKind.Network),
        Rule(Regex("(?i)unauthori[sz]ed|401|not signed in|credential|token (expired|invalid)|re-?login"), ChatErrorKind.Auth),
        Rule(Regex("(?i)timed? ?out|timeout"), ChatErrorKind.Timeout),
    )

    /** 行首的告警前缀：`⚠`、`⚠️`、`Error:`、`Failed:`。 */
    private val prefix = Regex("^\\s*(?:⚠️|⚠|error[:：]|failed[:：])\\s*", RegexOption.IGNORE_CASE)

    private val resetsPattern = Regex("(?i)resets?\\s+in\\s+((?:\\d+\\s*[hms]\\s*)+)")

    /**
     * 整块文本是否都是错误提示。
     * 判据：每行都以告警符号开头，或整体命中已知规则且不算长（超长正文里的偶发命中不算）。
     */
    fun looksLikeError(text: String): Boolean {
        // 长文本最先短路：流式每 100ms 就会拿整段正文跑一次，别先 split + 正则
        if (text.length > 600) return false
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) return false
        if (lines.all { prefix.containsMatchIn(it) }) return true
        return rules.any { it.pattern.containsMatchIn(text) }
    }

    fun present(text: String): ChatErrorInfo {
        val raw = text.lines()
            .joinToString("\n") { prefix.replace(it, "").trim() }
            .trim()
            .ifEmpty { text.trim() }
        val kind = rules.firstOrNull { it.pattern.containsMatchIn(text) }?.kind ?: ChatErrorKind.Unknown
        val restore = restoreHint(text)

        return when (kind) {
            ChatErrorKind.ThirdPartyQuota -> ChatErrorInfo(
                kind = kind,
                title = "Claude / GPT 额度已用尽",
                detail = listOfNotNull(restore, "可改用 Gemini 模型，或待额度恢复后重试。").joinToString("，"),
                raw = raw,
                canRetry = true,
                canSwitchModel = true,
            )
            ChatErrorKind.InsufficientBalance -> ChatErrorInfo(
                kind = kind,
                title = "账户余额不足",
                detail = "当前模型提供商账户余额已用完（HTTP 402）。请前往对应平台充值，或切换其他可用模型/提供商后重试。",
                raw = raw,
                canRetry = true,
                canSwitchModel = true,
            )
            ChatErrorKind.Quota -> ChatErrorInfo(
                kind = kind,
                title = "模型额度已用尽",
                detail = listOfNotNull(restore, "可以换其他模型继续，或等额度恢复后再试。").joinToString("，"),
                raw = raw,
                canRetry = true,
                canSwitchModel = true,
            )
            ChatErrorKind.Network -> ChatErrorInfo(
                kind = kind,
                title = "网络连接失败",
                detail = "连不上服务端。检查网络后重试。",
                raw = raw,
                canRetry = true,
                canSwitchModel = false,
            )
            ChatErrorKind.ContentSafety -> ChatErrorInfo(
                kind = kind,
                title = "这轮输出被内容安全策略拦截",
                detail = "平台拦截了整段输出，通常因输出过长或命中内容过滤。可拆分需求或更换模型。",
                raw = raw,
                canRetry = true,
                canSwitchModel = true,
            )
            ChatErrorKind.RetriesExhausted -> ChatErrorInfo(
                kind = kind,
                title = "服务端多次重试都失败了",
                detail = "同一请求重试 4 次仍失败，多因输出过长或触发过滤。建议拆分需求或更换模型。",
                raw = raw,
                canRetry = true,
                canSwitchModel = true,
            )
            ChatErrorKind.Auth -> ChatErrorInfo(
                kind = kind,
                title = "登录状态失效",
                detail = "需要重新登录账号后再试。",
                raw = raw,
                canRetry = false,
                canSwitchModel = false,
            )
            ChatErrorKind.Timeout -> ChatErrorInfo(
                kind = kind,
                title = "请求超时",
                detail = "服务端响应太慢，稍后重试。",
                raw = raw,
                canRetry = true,
                canSwitchModel = false,
            )
            ChatErrorKind.SessionFailed -> ChatErrorInfo(
                kind = kind,
                title = "会话建立失败",
                detail = buildString {
                    append("无法与当前 AI 后端建立会话，常见原因：\n")
                    append("· 未登录或凭据已失效 —— 点「去登录」重新登录当前后端\n")
                    append("· CLI 进程异常退出 —— 重新发一次消息会自动重启\n")
                    append("· 网络中断或代理不可用 —— 检查网络后重试")
                    // 把服务端给的原始原因带在详情里，方便对照排查
                    val reason = raw.lines()
                        .firstOrNull { it.contains("：") || it.contains(":") }
                        ?.trim()
                    if (!reason.isNullOrBlank() && reason.length < 200) {
                        append("\n\n服务端原始信息：").append(reason)
                    }
                },
                raw = raw,
                canRetry = true,
                canSwitchModel = true,
            )
            ChatErrorKind.Unknown -> ChatErrorInfo(
                kind = kind,
                title = "本轮执行失败",
                detail = "未识别的错误。展开详情可查看原始信息。",
                raw = raw,
                canRetry = true,
                canSwitchModel = false,
            )
        }
    }

    /** 把 `Resets in 3h45m47s` 变成「3 小时 45 分后恢复」。 */
    private fun restoreHint(text: String): String? {
        val matched = resetsPattern.find(text) ?: return null
        val chunk = matched.groupValues[1]
        val hours = Regex("(\\d+)\\s*h", RegexOption.IGNORE_CASE).find(chunk)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val minutes = Regex("(\\d+)\\s*m", RegexOption.IGNORE_CASE).find(chunk)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        return when {
            hours > 0 && minutes > 0 -> "${hours} 小时 ${minutes} 分后额度恢复"
            hours > 0 -> "${hours} 小时后额度恢复"
            minutes > 0 -> "${minutes} 分后额度恢复"
            else -> null
        }
    }
}
