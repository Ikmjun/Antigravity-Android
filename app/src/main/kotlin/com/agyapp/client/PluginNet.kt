package com.agyapp.client

import android.content.Context
import android.net.ConnectivityManager
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * 插件 CLI 的网络环境准备（resolv.conf 相对路径 patch 的思路参考 DroidGravity
 * `modules/patches/groups/resolv/resolv_redirect.py`，Apache-2.0）。
 *
 * 背景：插件 CLI 是**静态 Go 二进制**，其纯 Go 解析器硬读 "/etc/resolv.conf"，
 * 而 Android 上这个文件不存在（/etc -> 只读 /system/etc），于是退回 ::1:53 报
 * connection refused，连 oauth2.googleapis.com 都解析不了。
 *
 * 做法（任一即可让 token 交换到达 Google）：
 *   ① 把二进制里的绝对路径 "/etc/resolv.conf"（16B）等长 patch 成
 *      相对 "etc//resolv.conf"（16B），再从 cwd=$HOME 启动，即命中
 *      $HOME/etc/resolv.conf；该文件由 ② 用当前网络真实 DNS 生成。
 *   ② 用 ConnectivityManager 取活动网络 DNS，写 $HOME/etc/resolv.conf。
 *
 * 不依赖代理，换网 / VPN 自适应。生成的文件和 patch 都经 su 落盘（HOME 属 root）。
 */
internal object PluginNet {

    private val TARGET = "/etc/resolv.conf".toByteArray(Charsets.US_ASCII)   // 16B
    private val REPLACE = "etc//resolv.conf".toByteArray(Charsets.US_ASCII)  // 16B（等长，不挪 ELF 偏移）

    // ── 1) 当前网络 DNS → 写 $HOME/etc/resolv.conf ──

    fun collectDns(ctx: Context): List<String> {
        val out = LinkedHashSet<String>()
        runCatching {
            val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return@runCatching
            val net = cm.activeNetwork ?: return@runCatching
            val lp = cm.getLinkProperties(net) ?: return@runCatching
            lp.dnsServers.forEach { a ->
                val h = a.hostAddress ?: return@forEach
                // 去掉 IPv6 scope id（fe80::1%wlan0 -> fe80::1）
                out.add(h.substringBefore('%'))
            }
        }
        // DNS 全空时给两个公共兜底（直连场景下通常能通；不行也无害）
        if (out.isEmpty()) {
            out.add("223.5.5.5")
            out.add("119.29.29.29")
        }
        return out.toList()
    }

    /** 用当前网络 DNS 生成 resolv.conf，经 su 写到 $HOME/etc/resolv.conf。返回写入内容。 */
    fun writeResolvConf(ctx: Context): String {
        val nameservers = collectDns(ctx)
        val content = buildString {
            append("# agyapp plugin resolver\n")
            append("options timeout:2 attempts:2\n")
            for (ns in nameservers) append("nameserver ").append(ns).append('\n')
        }
        runCatching {
            val tmp = File(ctx.cacheDir, "resolv.conf")
            tmp.writeText(content)
            su("mkdir -p $HOME_DIR/etc && cp -f ${shq(tmp.absolutePath)} $HOME_DIR/etc/resolv.conf && chmod 644 $HOME_DIR/etc/resolv.conf")
        }
        return content
    }

    // ── 2) 等长 patch 插件 Go 二进制 ──

    private fun isElf(f: File): Boolean = runCatching {
        f.isFile && f.length() > 4096 && f.inputStream().use { s ->
            val b = ByteArray(4)
            s.read(b) == 4 &&
                b[0] == 0x7f.toByte() && b[1] == 'E'.code.toByte() &&
                b[2] == 'L'.code.toByte() && b[3] == 'F'.code.toByte()
        }
    }.getOrDefault(false)

    /** 插件原生二进制目录列表（plugin_data/<name>/bin） */
    private fun binDirs(): List<File> {
        val root = File("$HOME_DIR/.gemini/antigravity/plugin_data")
        if (!root.isDirectory) return emptyList()
        return root.listFiles()?.filter { it.isDirectory }
            ?.map { File(it, "bin") }?.filter { it.isDirectory } ?: emptyList()
    }

    fun hasBinary(pluginName: String): Boolean {
        val d = File("$HOME_DIR/.gemini/antigravity/plugin_data/$pluginName/bin")
        return d.isDirectory && d.listFiles()?.any { isElf(it) } == true
    }

    /**
     * 对一个 ELF 文件做等长 patch：流式读写到 cache 临时文件，经 su 覆盖回原文件。
     * 覆盖前把原文件备份为 "<name>.orig"；patch 后校验大小不变、ELF 头完好，失败则还原。
     * 返回是否发生了改动（已 patch 过 / 无该串 / 不是 ELF 都返回 false）。
     */
    fun patchBinary(ctx: Context, f: File): Boolean {
        if (!isElf(f)) return false
        return runCatching {
            val tmp = File(ctx.cacheDir, "patched_${f.name}.bin")
            var matches = 0
            val nlen = TARGET.size
            FileInputStream(f).use { ins ->
                FileOutputStream(tmp).use { out ->
                    var carry = ByteArray(0)
                    val buf = ByteArray(1 shl 20)
                    while (true) {
                        val r = ins.read(buf)
                        val chunk = if (r < 0) carry else carry + buf.copyOf(r)
                        if (chunk.isEmpty()) break
                        // 末尾 (nlen-1) 字节可能跨块，留到下一轮
                        val processEnd = if (r < 0) chunk.size else maxOf(0, chunk.size - (nlen - 1))
                        var i = 0
                        var last = 0
                        while (i <= processEnd - nlen) {
                            if (regionMatch(chunk, i)) {
                                out.write(chunk, last, i - last)
                                out.write(REPLACE)
                                i += nlen
                                last = i
                                matches++
                            } else {
                                i++
                            }
                        }
                        out.write(chunk, last, processEnd - last)
                        carry = if (processEnd < chunk.size) chunk.copyOfRange(processEnd, chunk.size) else ByteArray(0)
                        if (r < 0) break
                    }
                }
            }
            if (matches == 0) { tmp.delete(); return false }
            // 校验：大小一致
            if (tmp.length() != f.length()) { tmp.delete(); return false }
            val origLen = f.length()
            val bak = "${f.absolutePath}.orig"
            val written = su(
                "if [ ! -f ${shq(bak)} ]; then cp -f ${shq(f.absolutePath)} ${shq(bak)}; fi && " +
                    "cp -f ${shq(tmp.absolutePath)} ${shq(f.absolutePath)} && chmod 755 ${shq(f.absolutePath)} && echo OK"
            )
            val verify = runCatching {
                f.length() == origLen && isElf(f)
            }.getOrDefault(false)
            tmp.delete()
            if (written.contains("OK") && verify) true
            else {
                // 失败还原
                runCatching { su("cp -f ${shq(bak)} ${shq(f.absolutePath)}") }
                false
            }
        }.getOrDefault(false)
    }

    /**
     * 对某个已安装插件的二进制做 patch（没有二进制则跳过）。
     *
     * 只处理真正的可执行文件，**必须排除 `.orig` 备份**：
     * `.orig` 本身也是 ELF、也含有原始 "/etc/resolv.conf" 串，一旦被当成待 patch 对象，
     * 就会再生成一份 `.orig.orig` 备份，下次再叠一层。实测曾累积出几十层
     * `xxx.orig.orig.orig…`，白白撑大目录。
     */
    fun patchPlugin(ctx: Context, pluginName: String): Boolean {
        val d = File("$HOME_DIR/.gemini/antigravity/plugin_data/$pluginName/bin")
        if (!d.isDirectory) return false
        var any = false
        d.listFiles()?.filterNot { isBackupName(it.name) }?.forEach { f ->
            if (patchBinary(ctx, f)) any = true
        }
        return any
    }

    /** `.orig`、`.orig.orig`…… 都属于备份，不参与 patch。 */
    private fun isBackupName(name: String): Boolean = name.contains(".orig")

    /**
     * 清理历史遗留的多层备份：只保留第一层 `.orig`，其余 `.orig.orig(+)` 删除。
     * 返回删除的个数。
     */
    fun pruneNestedBackups(): Int {
        var removed = 0
        binDirs().forEach { d ->
            d.listFiles()?.forEach { f ->
                val n = f.name
                val idx = n.indexOf(".orig.orig")
                if (idx > 0) {
                    if (runCatching { su("rm -f ${shq(f.absolutePath)} && echo OK") }.getOrDefault("").contains("OK")) {
                        removed++
                    }
                }
            }
        }
        return removed
    }

    /**
     * 诊断该插件的网络前置是否齐备，返回 null 表示没问题；
     * 否则返回 (问题描述, 处理建议)。
     *
     * 两项检查：
     *  1. 二进制是否已 patch（文件里还有没有原始 "/etc/resolv.conf" 串）
     *  2. $HOME/etc/resolv.conf 是否存在且有 nameserver
     *
     * 用 shell 读：root 模式下这些文件属 root，App 身份读不到。
     */
    fun diagnose(pluginName: String): Pair<String, String>? {
        val binDir = "$HOME_DIR/.gemini/antigravity/plugin_data/$pluginName/bin"
        val resolv = "$HOME_DIR/etc/resolv.conf"

        // 1) resolv.conf 在不在、有没有 nameserver
        val resolvOut = su(
            "if [ -f ${shq(resolv)} ]; then grep -c '^nameserver' ${shq(resolv)} 2>/dev/null; else echo MISSING; fi"
        ).trim()
        if (resolvOut.contains("MISSING")) {
            return "缺少网络配置（resolv.conf 未生成）" to "点「修复插件网络」"
        }
        val nsCount = resolvOut.lines().firstOrNull()?.trim()?.toIntOrNull() ?: 0
        if (nsCount <= 0) {
            return "网络配置里没有可用的 DNS" to "点「修复插件网络」重新写入"
        }

        // 2) 二进制 patch 状态：还有原始绝对路径串就说明没 patch
        // 只看真正的可执行文件：.orig 备份里必然还留着原始串，算进去会永远误报「未 patch」
        val binOut = su(
            "if [ -d ${shq(binDir)} ]; then " +
                "n=0; for f in ${shq(binDir)}/*; do [ -f \"\$f\" ] || continue; " +
                "case \"\$f\" in *.orig*) continue;; esac; " +
                "if grep -q -a '/etc/resolv.conf' \"\$f\" 2>/dev/null; then n=\$((n+1)); fi; done; echo \"\$n\"; " +
                "else echo NODIR; fi"
        ).trim()
        if (binOut.contains("NODIR")) {
            return "插件没有可执行二进制（可能安装不完整）" to "卸载后重新安装"
        }
        val unpatched = binOut.lines().lastOrNull()?.trim()?.toIntOrNull() ?: 0
        if (unpatched > 0) {
            return "插件二进制还没做网络路径修正" to "点「修复插件网络」"
        }

        return null
    }

    /** 批量 patch 所有已装插件二进制，返回 patch 成功的文件数。 */
    fun patchAllInstalled(ctx: Context): Int {
        var n = 0
        binDirs().forEach { d ->
            d.listFiles()?.filterNot { isBackupName(it.name) }?.forEach { f ->
                if (patchBinary(ctx, f)) n++
            }
        }
        return n
    }

    /**
     * 读出插件二进制里硬编码的 Google 权限范围（Gmail 那类会写死在字符串表里）。
     * 只做只读扫描，不修改文件。返回去重后的 scope 列表。
     */
    fun declaredScopes(pluginName: String): List<String> {
        val d = File("$HOME_DIR/.gemini/antigravity/plugin_data/$pluginName/bin")
        if (!d.isDirectory) return emptyList()
        val out = LinkedHashSet<String>()
        d.listFiles()?.filterNot { isBackupName(it.name) }?.forEach { f ->
            runCatching {
                val bytes = f.readBytes()
                // 直接在字节里找 "www.googleapis.com/auth/xxx" 形态
                val needle = "www.googleapis.com/auth/".toByteArray()
                var i = 0
                while (i <= bytes.size - needle.size) {
                    var hit = true
                    for (k in needle.indices) {
                        if (bytes[i + k] != needle[k]) { hit = false; break }
                    }
                    if (hit) {
                        val start = i + needle.size
                        var end = start
                        // Go 的字符串表是连续存放的，scope 后面常直接粘着下一条字符串
                        // （如 "drive.readonlyContent-Type:"）。只接受合法 scope 字符，
                        // 遇到非法字符就截断，避免把垃圾带进判断。
                        while (end < bytes.size && end - start < 64) {
                            val c = bytes[end].toInt().toChar()
                            val ok = c.isLetterOrDigit() || c == '.' || c == '_' || c == '-'
                            if (!ok) break
                            end++
                        }
                        if (end > start) {
                            val sc = String(bytes, start, end - start, Charsets.US_ASCII)
                            // 至少带一个点才算 scope（排除 "first"、"Show" 这类词）
                            if (sc.contains('.')) out.add(sc)
                        }
                        i = if (end > start) end else i + 1
                    } else i++
                }
            }
        }
        return out.toList()
    }

    /**
     * 已知会因 Google 受限权限（Restricted Scopes）而**必然授权失败**的插件。
     *
     * 数据来源不是猜，是 2026-12 逐个实测：对每个插件跑
     * `auth login --client-id <fake>`，从它生成的授权链接里读 scope 参数。
     *
     *   gmail    → gmail.readonly / gmail.send / gmail.compose / gmail.modify
     *   gdocs    → documents + drive
     *   gdrive   → drive
     *   gsheets  → spreadsheets + drive
     *   gslides  → presentations + documents + drive
     *   gcalendar→ 仅 calendar 系列，不含 drive          → 可用
     *
     * 为什么不扫二进制：实测 gdocs 的 ELF 里**找不到**完整的 `drive` 字符串
     * （它实际申请的 scope 是运行时拼的），扫描会漏判。按名字判定才准。
     */
    private val RESTRICTED_PLUGINS = mapOf(
        "gmail" to "gmail.*",
        "gdocs" to "documents + drive",
        "gdrive" to "drive",
        "gsheets" to "spreadsheets + drive",
        "gslides" to "presentations + documents + drive",
    )

    /**
     * 该插件是否属于已知无法授权的受限插件。
     * 返回命中的权限说明（如 "drive"）；不在名单里返回 null。
     */
    fun restrictedReason(pluginName: String): String? = RESTRICTED_PLUGINS[pluginName.lowercase()]

    /**
     * 仍保留二进制扫描，作为名单之外的兜底：万一以后有插件把受限 scope 写死在
     * 二进制里（gmail 就是这种），也能识别出来。
     */
    fun restrictedScopes(pluginName: String): List<String> {
        val declared = declaredScopes(pluginName)
        if (declared.isEmpty()) return emptyList()
        val byPrefix = RESTRICTED_SCOPE_PREFIXES.filter { p ->
            declared.any { sc -> sc == p || sc.startsWith(p) }
        }
        val byExact = RESTRICTED_SCOPE_EXACT.filter { e -> declared.any { sc -> sc == e } }
        return (byPrefix + byExact).distinct()
    }

    private val RESTRICTED_SCOPE_PREFIXES = listOf(
        "gmail.readonly", "gmail.send", "gmail.compose", "gmail.modify",
        "gmail.metadata", "gmail.labels",
    )

    /** 全等匹配：只有整个 Drive 全盘才算受限，drive.file / drive.appdata 不算。 */
    private val RESTRICTED_SCOPE_EXACT = listOf("drive", "https://mail.google.com/")

    private fun regionMatch(b: ByteArray, i: Int): Boolean {
        if (i + TARGET.size > b.size) return false
        for (k in TARGET.indices) if (b[i + k] != TARGET[k]) return false
        return true
    }

    private fun su(cmd: String): String = runCatching {
        val p = RuntimeEnv.exec(cmd)
        val out = p.inputStream.bufferedReader().readText()
        p.waitFor()
        out
    }.getOrDefault("")

    private fun shq(s: String): String = "'" + s.replace("'", "'\\''") + "'"
}
