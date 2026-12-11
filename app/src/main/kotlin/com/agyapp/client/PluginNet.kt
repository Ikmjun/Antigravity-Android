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

    /** 对某个已安装插件的二进制做 patch（没有二进制则跳过）。 */
    fun patchPlugin(ctx: Context, pluginName: String): Boolean {
        val d = File("$HOME_DIR/.gemini/antigravity/plugin_data/$pluginName/bin")
        if (!d.isDirectory) return false
        var any = false
        d.listFiles()?.forEach { f -> if (patchBinary(ctx, f)) any = true }
        return any
    }

    /** 批量 patch 所有已装插件二进制，返回 patch 成功的文件数。 */
    fun patchAllInstalled(ctx: Context): Int {
        var n = 0
        binDirs().forEach { d -> d.listFiles()?.forEach { f -> if (patchBinary(ctx, f)) n++ } }
        return n
    }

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
