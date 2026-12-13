package com.agyapp.client

import org.json.JSONObject

/**
 * 登录凭证的可用性判定。
 *
 * 只判断「文件在不在」是不够的：Google 的 access_token 有效期只有 1 小时，
 * 过期后需要客户端拿 refresh_token 去 oauth2.googleapis.com 换新的。
 * 如果这台设备连不上 Google，续期就会失败，token 一直停在过期状态——
 * 此时文件明明还在，但实际已经不能用，界面却仍显示「已登录」，
 * 用户会陷入「明明登录了却用不了」的困惑。
 *
 * 这里读 token 文件里的 `expiry` 字段和当前时间比对，得出四种状态。
 */
internal enum class CredentialState {
    /** 没有凭证文件，从未登录或已被登出。 */
    Missing,

    /** 凭证有效，且距离过期还有 5 分钟以上。 */
    Valid,

    /** 已过期（或即将过期），需要重新登录。 */
    Expired,

    /** 文件存在但内容损坏，无法解析。 */
    Corrupt,
}

internal object CredentialChecker {

    /** 提前量：剩余不足 5 分钟就当作「即将过期」，避免请求途中失效。 */
    private const val EXPIRE_MARGIN_MS = 5 * 60 * 1000L

    /** 读取凭证状态；会实际读取文件内容。 */
    fun check(): CredentialState {
        val raw = runCatching { AccountVault.readActiveToken() }.getOrNull()
            ?: return CredentialState.Missing
        return fromJson(raw)
    }

    /** 从已解析的 token JSON 判断状态。 */
    fun fromJson(obj: JSONObject): CredentialState {
        // expiry 可能出现在顶层或 token 子对象里，两处都试
        val expiryText = obj.optString("expiry")
            .ifBlank { obj.optJSONObject("token")?.optString("expiry").orEmpty() }
        if (expiryText.isBlank()) {
            // 没有过期时间字段：有 access_token 就当有效（老格式）
            val hasToken = obj.optString("access_token").isNotBlank() ||
                obj.optJSONObject("token")?.optString("access_token")?.isNotBlank() == true
            return if (hasToken) CredentialState.Valid else CredentialState.Corrupt
        }
        val expiryMs = parseIsoMillis(expiryText) ?: return CredentialState.Corrupt
        val remain = expiryMs - System.currentTimeMillis()
        if (remain > EXPIRE_MARGIN_MS) return CredentialState.Valid

        // access_token 过期**不等于**登录失效。
        // Google 的访问令牌只有 1 小时有效期，这是正常设计；只要文件里还带着
        // refresh_token，CLI 就会在下次请求时自动换取新的访问令牌，用户无感知。
        // 之前这里只看 expiry，一过期就判「已登录变未登录」，属于误报
        //（正是这次把原本正常的登录状态显示成了过期）。
        // 只有「已过期且没有刷新令牌」才真的需要重新登录。
        val hasRefresh = obj.optString("refresh_token").isNotBlank() ||
            obj.optJSONObject("token")?.optString("refresh_token")?.isNotBlank() == true
        return if (hasRefresh) CredentialState.Valid else CredentialState.Expired
    }

    /** 凭证属于哪个邮箱（用于提示里点名）。 */
    fun email(): String = runCatching {
        val obj = AccountVault.readActiveToken() ?: return ""
        obj.optString("id_token_email")
            .ifBlank { obj.optJSONObject("token")?.optString("email").orEmpty() }
    }.getOrDefault("")

    /**
     * 解析形如 `2026-12-13T14:37:54.847535748+08:00` 的时间。
     * 不用 java.time（minSdk 33 其实支持，但这里保持与项目其他处的 SimpleDateFormat 一致），
     * 直接手工兼容带纳秒和时区偏移的格式。
     */
    private fun parseIsoMillis(text: String): Long? = runCatching {
        // 去掉纳秒部分（Google 给的是 9 位）
        var t = text.trim()
        val dot = t.indexOf('.')
        if (dot > 0) {
            val end = t.indexOfFirstFrom(dot) { it == '+' || it == '-' || it == 'Z' }
            t = if (end > dot) t.substring(0, dot) + t.substring(end) else t.substring(0, dot)
        }
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd'T'HH:mm:ssZ",
        )
        for (p in patterns) {
            val fmt = java.text.SimpleDateFormat(p, java.util.Locale.US)
            val d = runCatching { fmt.parse(t) }.getOrNull()
            if (d != null) return d.time
        }
        null
    }.getOrNull()

    /** 从 index 之后找第一个满足条件的字符位置。 */
    private inline fun String.indexOfFirstFrom(from: Int, predicate: (Char) -> Boolean): Int {
        for (i in from until length) if (predicate(this[i])) return i
        return -1
    }

    /**
     * 一行给人看的状态文案。
     * @param checking 是否正在检查/刷新
     */
    fun describe(state: CredentialState, checking: Boolean = false): String = when {
        checking -> "登录中…"
        state == CredentialState.Valid -> "已登录"
        state == CredentialState.Expired -> "登录已过期，需重新登录"
        state == CredentialState.Corrupt -> "凭证损坏，需重新登录"
        else -> "未登录"
    }
}