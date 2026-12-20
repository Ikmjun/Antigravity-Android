package com.agyapp.client

import android.content.Context
import org.json.JSONObject
import java.io.File

/**
 * 跨运行时账号同步。
 *
 * Root 环境与免 Root 环境的账号各自落在自己的 agyRoot 下（`/data/local/tmp/agy` 与
 * `filesDir/agy`），切环境后原来登录的账号就「丢」了，得重新走一遍 OAuth。
 *
 * 这里在**切换环境前**把当前环境的账号快照搬到目标环境：
 *  - `<agyRoot>/accounts/<id>.token`：各账号的凭证
 *  - `<agyRoot>/home/.gemini/antigravity-cli/antigravity-oauth-token`：当前激活账号
 * 元数据 accounts.json 本来就在 App 侧、两环境共用，无需搬。
 *
 * 全程 runCatching：同步失败不该阻断环境切换，最坏就是回到「要重新登录」。
 */
internal object AccountSync {

    /** shell 双引号；Kotlin 里直接写 "$f" 会被当模板插值，所以拼出来。 */
    private const val DQ = "\""

    private fun sandboxAgyRoot(ctx: Context): String =
        File(ctx.filesDir, "agy").absolutePath

    /** 返回 源.agyRoot to 目标.agyRoot */
    private fun srcDst(ctx: Context, toRoot: Boolean): Pair<String, String> =
        if (toRoot) sandboxAgyRoot(ctx) to "/data/local/tmp/agy"
        else "/data/local/tmp/agy" to sandboxAgyRoot(ctx)

    /**
     * 把当前环境的账号搬到目标环境。**必须在 RuntimeEnv.setRootMode 之前调用**。
     * 返回目标环境里账号 token 的数量；0 表示没有可同步的账号。
     */
    fun syncBeforeSwitch(ctx: Context, toRoot: Boolean): Int {
        val (src, dst) = srcDst(ctx, toRoot)
        if (src == dst) return 0

        val srcHome = "$src/home"
        val dstHome = "$dst/home"
        val srcActive = "$srcHome/.gemini/antigravity-cli/antigravity-oauth-token"
        val dstActive = "$dstHome/.gemini/antigravity-cli/antigravity-oauth-token"
        // 新版 CLI 用的是 unified 凭证 + 配套的 -unified-session 标记文件（缺标记 CLI 不认登录）
        val srcUnified = "$srcHome/.gemini/antigravity-cli/antigravity-oauth-token-unified"
        val dstUnified = "$dstHome/.gemini/antigravity-cli/antigravity-oauth-token-unified"
        val dstUnifiedSession = "$dstHome/.gemini/antigravity-cli/antigravity-oauth-token-unified-session"

        // 1) 源环境根本没有账号痕迹 → 不动目标，避免把已登录的一侧清掉
        val probe = runCatching {
            RuntimeEnv.exec("test -d ${shq("$src/accounts")} && echo YES || echo NO")
                .inputStream.bufferedReader().use { it.readText() }
        }.getOrDefault("")
        if (!probe.contains("YES")) return 0

        val cmd = buildString {
            append("mkdir -p ${shq("$dst/accounts")} ${shq("$dstHome/.gemini/antigravity-cli")} 2>/dev/null; ")
            // 只搬 *.token：*.bak 之类备份不进目标环境。
            // 通配符不能放进引号里，所以路径引号只包目录、* 露在外。
            append("for f in ${shq("$src/accounts")}/*.token; do ")
            append("[ -f " + DQ + "\$f" + DQ + " ] && cp -f " + DQ + "\$f" + DQ + " ${shq("$dst/accounts")}/ 2>/dev/null; done; ")
            // 当前登录态以源环境为准（用户正在用的那份）。
            // 源环境没有激活 token 时（例如刚被清理或从未 activate），
            // 用账号凭证里最新的一份补建，否则切过去会显示「未登录」。
            append("if [ -f ${shq(srcActive)} ]; then cp -f ${shq(srcActive)} ${shq(dstActive)}; ")
            append("elif [ ! -f ${shq(dstActive)} ]; then ")
            append("latest=\"\"; for f in ${shq("$src/accounts")}/*.token; do ")
            append("[ -f " + DQ + "\$f" + DQ + " ] || continue; ")
            append("if [ -z " + DQ + "\$latest" + DQ + " ] || [ " + DQ + "\$f" + DQ + " -nt " + DQ + "\$latest" + DQ + " ]; then latest=" + DQ + "\$f" + DQ + "; fi; ")
            append("done; [ -n " + DQ + "\$latest" + DQ + " ] && cp -f " + DQ + "\$latest" + DQ + " ${shq(dstActive)}; ")
            append("fi; ")
            // unified 凭证也搬：有就原样带过去并补上会话标记
            append("if [ -f ${shq(srcUnified)} ]; then cp -f ${shq(srcUnified)} ${shq(dstUnified)}; : > ${shq(dstUnifiedSession)}; ")
            append("elif [ -f ${shq(dstActive)} ]; then cp -f ${shq(dstActive)} ${shq(dstUnified)}; : > ${shq(dstUnifiedSession)}; fi; ")
            append("chmod 600 ${shq(dstActive)} ${shq(dstUnified)} ${shq(dstUnifiedSession)} 2>/dev/null; ")
            append("echo DONE")
        }

        val out = runCatching {
            val p = RuntimeEnv.exec(cmd)
            val text = p.inputStream.bufferedReader().use { it.readText() }
            p.waitFor()
            text
        }.getOrDefault("")
        if (!out.contains("DONE")) return 0

        // 切到免 root 时文件是 root 写的，必须 chown 回 App uid，否则 App 读不到
        if (!toRoot) runCatching { AccountVault.fixPermsUnder(ctx, dst) }

        return countTokens(dst)
    }

    /** 当前环境下有多少个账号凭证（切换后给用户一句反馈用）。 */
    fun countTargetAccounts(): Int = countTokens(RuntimeEnv.agyRoot())

    private fun countTokens(agyRoot: String): Int = runCatching {
        RuntimeEnv.exec("ls -1 ${shq("$agyRoot/accounts")} 2>/dev/null | grep -c '\\.token$'")
            .inputStream.bufferedReader().use { it.readText() }.trim().toIntOrNull() ?: 0
    }.getOrDefault(0)

    private fun shq(s: String) = "'" + s.replace("'", "'\\''") + "'"
}
