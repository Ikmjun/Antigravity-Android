package com.agyapp.client

import java.io.File

/**
 * 从 CLI 日志里提取 Google 的账号资格拒绝原因。
 *
 * 背景：Antigravity 会在服务端判断账号是否有资格使用。没有资格时授权流程不会成功，
 * 但 App 这边只看到「拿不到 token」，给不出任何有用信息，用户完全不知道发生了什么。
 *
 * CLI 日志里有原文（`plans.go:332`）：
 * ```
 * personal lookup PLAN_SOURCE_STATUS_OK (err=<nil>,
 *   refusal="Your current account is not eligible for Antigravity. Verify your account
 *            to continue.\n\nAlternatively, try signing in with another personal Google
 *            account.", shown=true), ...
 * ```
 * 其中 `shown=true` 表示这条拒绝原因确实要展示给用户。
 *
 * 这里只做**只读**解析，不改日志、不联网。
 */
internal object LoginRefusalReader {

    /**
     * 读取最近一次登录尝试的拒绝原因。
     *
     * @param sinceEpochSec 只看这个时间点之后写入的日志行（登录开始时记下时间即可）
     * @return 清洗后的原因文本；没有拒绝或取不到时返回 null
     */
    fun read(sinceEpochSec: Long = 0L): String? {
        val dir = File(RuntimeEnv.homeDir(), ".gemini/antigravity-cli/log")
        if (!dir.isDirectory) return null

        // 扫最近 20 个日志文件：登录是低频操作，拒绝原因可能出现在几个文件之前，
        // 但也不该把几百个历史文件全读一遍。
        val files = runCatching {
            dir.listFiles { f -> f.isFile && f.name.endsWith(".log") }
        }.getOrNull()?.sortedByDescending { it.lastModified() }?.take(20) ?: return null

        var best: String? = null
        var bestTs = 0L

        files.forEach { f ->
            // 单文件上限 4 MB，从末尾读，最新的行在最后
            runCatching {
                val len = f.length()
                val start = maxOf(0L, len - 4L * 1024 * 1024)
                val text = f.inputStream().use { ins ->
                    ins.skip(start)
                    ins.readBytes().toString(Charsets.UTF_8)
                }
                text.lineSequence().forEach { line ->
                    if (!line.contains("refusal=\"")) return@forEach
                    // 必须 marked shown=true 才当真（shown=false 表示这条不展示）
                    if (!line.contains("shown=true")) return@forEach

                    val ts = parseLineTime(line, f)
                    if (ts in 1 until sinceEpochSec) return@forEach

                    val reason = extractRefusal(line) ?: return@forEach
                    if (ts >= bestTs) {
                        bestTs = ts
                        best = reason
                    }
                }
            }
        }

        return best?.takeIf { it.isNotBlank() }?.let { localize(it) }
    }

    /**
     * 把 Google 返回的英文拒绝原因转成中文。
     *
     * 这些文案在日志里是固定几句，可以直接映射；映射不到时保留原文，
     * 但前面加一句中文说明，避免用户只看到英文不知道发生了什么。
     */
    private fun localize(raw: String): String {
        val t = raw.lowercase()

        // 账号无资格（最常见）：地区不支持 / 未完成验证 / 组织账号
        if (t.contains("not eligible") || t.contains("verify your account")) {
            return buildString {
                append("这个 Google 账号没有使用 Antigravity 的资格，无法登录。\n\n")
                append("常见原因：\n")
                append("· 账号所在地区暂不支持 Antigravity\n")
                append("· 账号未完成身份验证（手机号 / 年龄验证等）\n")
                append("· 账号属于组织或学校托管账号，而非个人账号\n\n")
                append("换一个正常的个人 Google 账号登录即可。")
            }
        }

        // 组织策略禁用
        if (t.contains("admin") && (t.contains("disabled") || t.contains("policy")) ||
            t.contains("blocked by your administrator")
        ) {
            return "这个账号被组织管理员禁止使用 Antigravity。\n\n请换用个人 Google 账号登录。"
        }

        // 地区限制
        if (t.contains("not available in your") || t.contains("country") || t.contains("region")) {
            return "当前地区暂不支持 Antigravity。\n\n请换用其他地区注册的 Google 账号。"
        }

        // 其他：保留原文，但加一句中文引导
        return "登录被 Google 拒绝：\n\n$raw"
    }

    /** 从一行里抠出 refusal="..." 的内容，处理转义与截断。 */
    private fun extractRefusal(line: String): String? {
        val key = "refusal=\""
        val i = line.indexOf(key)
        if (i < 0) return null
        val start = i + key.length
        // 结尾：后面跟 ", 或直接 ")；日志里的内容不含未转义的裸双引号
        val endQuote = line.indexOf('"', start)
        if (endQuote <= start) return null
        var raw = line.substring(start, endQuote)
        // 日志里是字面量 \n，还原成换行
        raw = raw.replace("\\n", "\n").replace("\\\"", "\"")
        return raw.trim().ifBlank { null }
    }

    /** 行首时间形如 I1213 13:23:30.512893（月日 时分秒），转成 epoch 秒做新旧比较。 */
    private fun parseLineTime(line: String, file: File): Long = runCatching {
        val m = Regex("""[A-Z](\d{2})(\d{2}) (\d{2}):(\d{2}):(\d{2})""").find(line)
        if (m == null) return file.lastModified() / 1000
        val cal = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.YEAR, java.util.Calendar.getInstance().get(java.util.Calendar.YEAR))
            set(java.util.Calendar.MONTH, m.groupValues[1].toInt() - 1)
            set(java.util.Calendar.DAY_OF_MONTH, m.groupValues[2].toInt())
            set(java.util.Calendar.HOUR_OF_DAY, m.groupValues[3].toInt())
            set(java.util.Calendar.MINUTE, m.groupValues[4].toInt())
            set(java.util.Calendar.SECOND, m.groupValues[5].toInt())
            set(java.util.Calendar.MILLISECOND, 0)
        }
        cal.timeInMillis / 1000
    }.getOrDefault(file.lastModified() / 1000)
}