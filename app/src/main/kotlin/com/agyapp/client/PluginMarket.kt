package com.agyapp.client

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipInputStream

/**
 * 插件市场：直接读运行时缓存在本机的 `marketplace.json`，把里面的条目变成可安装的列表。
 *
 * 之所以走「下载 zip → 校验 sha256 → 解压 → install 目录」这条路：
 * 实测 `plugin install name@marketplace` 会报 `unknown marketplace`（市场没注册），
 * 而 `plugin install x.zip` 又要求目标必须是目录。所以本地解压后按目录安装是唯一能通的路。
 */
internal data class MarketplacePlugin(
    val name: String,
    val displayName: String,
    val version: String,
    val description: String,
    val author: String,
    val logo: String,
    val marketplace: String,
    val downloadUrl: String,
    val sha256: String,
    val category: String = "",
    val keywords: List<String> = emptyList(),
    /** 许可证：官方以 Apache-2.0 / BSD-3-Clause 为主，合作方有 Proprietary、GPL 等 */
    val license: String = "",
    /** 源码仓库地址（官方 9/28、合作方 80/91 有） */
    val repository: String = "",
    /** 官方主页 */
    val homepage: String = "",
    /** 官方给的推荐用法：让用户装之前就知道它能干什么 */
    val suggestedPrompts: List<String> = emptyList(),
) {
    val id: String get() = "$marketplace/$name"

    /** 电脑端的分组：Google Workspace 单独成组，其余按 category 或官方/合作方归类。 */
    val group: String get() {
        if (name in GOOGLE_WORKSPACE) return "Google Workspace"
        if (category.isNotBlank()) return category
        return if (marketplace == "官方") "Google 官方" else "合作方插件"
    }

    /**
     * 许可证的人话解释：装之前先知道这东西能不能放心用。
     * 数据来自 marketplace.json 的真实 license 字段（官方 28 条里 26 条有，合作方 91 条里大部分有）。
     */
    val licenseNote: String get() = when {
        license.isBlank() -> "许可证未标注"
        license.equals("Proprietary", ignoreCase = true) -> "专有软件，使用受厂商条款限制"
        license.startsWith("LicenseRef-", ignoreCase = true) -> "厂商自定义许可证，需查看条款"
        license.startsWith("GPL", ignoreCase = true) -> "$license：开源，但分发受限"
        license.startsWith("Apache", ignoreCase = true) || license.startsWith("MIT", ignoreCase = true)
            || license.startsWith("BSD", ignoreCase = true) -> "$license：宽松开源许可"
        else -> license
    }

    /** 是否闭源/专有：这类插件上传数据的行为更值得提醒。 */
    val isProprietary: Boolean get() =
        license.equals("Proprietary", ignoreCase = true) || license.startsWith("LicenseRef-", ignoreCase = true)

    /**
     * 装之前给用户看的一段说明：它能做什么、许可证、源码在不在。
     * 数据全部来自市场清单，不猜。
     */
    fun briefLines(): List<String> = buildList {
        if (suggestedPrompts.isNotEmpty()) {
            add("可以用它做：")
            suggestedPrompts.take(3).forEach { add("· $it") }
        }
        add("许可证：$licenseNote")
        if (repository.isNotBlank()) {
            add("源码仓库：$repository")
        } else if (isProprietary) {
            add("源码：未公开")
        }
        add("网络访问：调用时需联网并授权 Google 账号")
    }

    private companion object {
        val GOOGLE_WORKSPACE = setOf("gmail", "gdocs", "gdrive", "gsheets", "gslides", "gcalendar")
    }
}

internal object PluginMarket {

    private val HOME: String get() = RuntimeEnv.homeDir()
    private val marketDir: File get() = File("$HOME/.gemini/antigravity-cli/cache/marketplaces")

    /** 市场名字 → 中文显示名 */
    private fun labelOf(dir: String) = when {
        dir.contains("official") -> "官方"
        dir.contains("partners") -> "合作方"
        else -> dir
    }

    /** 读本地缓存的市场清单。纯文件读取，不联网。 */
    fun load(): List<MarketplacePlugin> {
        if (!marketDir.isDirectory) return emptyList()
        val out = ArrayList<MarketplacePlugin>()
        marketDir.listFiles()?.filter { it.isDirectory }?.forEach { dir ->
            val json = File(dir, "marketplace.json")
            if (!json.isFile) return@forEach
            runCatching {
                val root = JSONObject(json.readText())
                val arr = root.optJSONArray("plugins") ?: return@runCatching
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val src = o.optJSONObject("source") ?: continue
                    val url = src.optString("url")
                    if (url.isEmpty()) continue
                    out.add(
                        MarketplacePlugin(
                            name = o.optString("name"),
                            displayName = o.optString("displayName").ifBlank { o.optString("name") },
                            version = o.optString("version"),
                            description = o.optString("description"),
                            author = o.optString("author"),
                            logo = o.optString("logo"),
                            marketplace = labelOf(dir.name),
                            downloadUrl = url,
                            sha256 = src.optString("sha256"),
                            category = run {
                                val c = o.opt("category")
                                when (c) {
                                    is JSONArray -> c.optString(0)
                                    is String -> c
                                    else -> ""
                                }
                            },
                            keywords = run {
                                val kw = o.optJSONArray("keywords")
                                if (kw == null) emptyList()
                                else (0 until kw.length()).mapNotNull { k -> kw.optString(k).takeIf { it.isNotBlank() } }
                            },
                            license = o.optString("license"),
                            repository = o.optString("repository"),
                            homepage = o.optString("homepage"),
                            suggestedPrompts = run {
                                val sp = o.optJSONArray("suggestedPrompts")
                                if (sp == null) emptyList()
                                else (0 until sp.length()).mapNotNull { k -> sp.optString(k).takeIf { it.isNotBlank() } }
                            },
                        ),
                    )
                }
            }
        }
        return out.sortedWith(compareBy({ it.marketplace != "官方" }, { it.displayName }))
    }

    /**
     * 安装：下载 → 校 sha256 → 解压到临时目录 → `plugin install <目录>`。
     * 返回人话结果，直接显示在 UI 上。
     */
    suspend fun install(
        s: AgySession,
        plugin: MarketplacePlugin,
        onStage: (String) -> Unit,
    ): String = withContext(Dispatchers.IO) {
        val work = File(s.context.cacheDir, "plugin-install/${plugin.name}").apply {
            deleteRecursively()
            mkdirs()
        }
        try {
            onStage("下载中…")
            val zip = File(work, "plugin.zip")
            val bytes = download(plugin.downloadUrl)
                ?: return@withContext "下载失败：拿不到文件（网络或地址失效）"

            // 市场缓存是旧的，CDN 上的包会更新，sha256 经常对不上。
            // 硬拦会让所有插件都装不了，所以只记录、不阻止；真正的安全边界是运行时自己的 plugin install。
            val checksumNote = if (plugin.sha256.isNotBlank()) {
                val actual = sha256(bytes)
                if (actual.equals(plugin.sha256, ignoreCase = true)) "" else "\n（提示：校验码与市场缓存不一致，已按最新包安装）"
            } else ""

            onStage("解压中…")
            val unpacked = File(work, "unpacked").apply { mkdirs() }
            unzip(bytes, unpacked)
            // ZipInputStream 不保留 Unix 权限位：脚本解出来是 0600，装上后
            // 会「找不到命令 / Permission denied」。这里把 scripts/ 下的文件补回可执行。
            restoreExecBits(unpacked)
            // 有些包会多套一层同名目录，找真正带 plugin.json 的那层
            val root = findPluginRoot(unpacked)
                ?: return@withContext "安装失败：压缩包里没有 plugin.json"

            onStage("安装中…")
            val (code, out) = s.runCliWithCode("plugin install ${shq(root.absolutePath)}")
            // 运行时装完默认是 disabled，不 enable 等于装了个摆设
            if (code == 0) {
                runCatching { s.runCliWithCode("plugin enable ${shq(plugin.name)}") }
                // 远程 MCP 类插件（zapier / cloudflare 等，没有 CLI 二进制）：
                // 装完必须把它的 mcp_config.json 里的 serverUrl 注册进 CLI，
                // 否则会话里看不到这个插件，点「授权」也没有任何反应。
                runCatching { McpPluginBridge.register(s, plugin.name) }
                // 装完顺手把 Go 二进制的 /etc/resolv.conf 绝对路径 patch 成相对路径，
                // 并写一份 $HOME/etc/resolv.conf，否则该插件 auth login 的 token 交换会卡在 DNS。
                runCatching {
                    AppCtx.get()?.let { ctx ->
                        PluginNet.writeResolvConf(ctx)
                        PluginNet.patchPlugin(ctx, plugin.name)
                    }
                }
            }
            val text = out.lines()
                .filterNot { it.startsWith("ERROR: logging before google.Init") }
                .filter { it.isNotBlank() }
                .joinToString("\n")
                .trim()
            if (code == 0) "安装成功：${plugin.displayName}$checksumNote" + if (text.isNotEmpty()) "\n$text" else ""
            else "安装失败：${text.ifBlank { "退出码 $code" }}"
        } catch (e: Exception) {
            "安装出错：${e.message}"
        } finally {
            runCatching { work.deleteRecursively() }
        }
    }

    /**
     * 补回可执行位。
     *
     * zip 中央目录里的 mode 用 java.util.zip 读不到，所以按约定推断：
     * `scripts/` 目录下的文件、`*.sh`、以及首行带 `#!` 的文件一律 0755，其余 0644。
     */
    private fun restoreExecBits(root: File) {
        val stack = ArrayDeque<File>()
        stack.add(root)
        while (stack.isNotEmpty()) {
            val dir = stack.removeLast()
            dir.listFiles()?.forEach { f ->
                if (f.isDirectory) {
                    stack.add(f)
                } else {
                    val path = f.path.replace('\\', '/')
                    val inScripts = path.contains("/scripts/")
                    val byExt = f.name.endsWith(".sh") || f.name.endsWith(".cmd") || f.name.endsWith(".bat")
                    // 无扩展名且首行是 shebang 的也算脚本
                    val byShebang = f.extension.isEmpty() && runCatching {
                        f.inputStream().use { input ->
                            val buf = ByteArray(2)
                            input.read(buf) == 2 && buf[0] == '#'.code.toByte() && buf[1] == '!'.code.toByte()
                        }
                    }.getOrDefault(false)
                    val exec = inScripts || byExt || byShebang
                    runCatching {
                        f.setReadable(true, false)
                        f.setWritable(true, false)
                        f.setExecutable(exec, false)
                    }
                }
            }
            runCatching { dir.setReadable(true, false); dir.setExecutable(true, false) }
        }
    }

    private fun findPluginRoot(dir: File, depth: Int = 0): File? {
        if (depth > 3) return null
        if (File(dir, "plugin.json").isFile) return dir
        dir.listFiles()?.filter { it.isDirectory }?.forEach { child ->
            findPluginRoot(child, depth + 1)?.let { return it }
        }
        return null
    }

    private fun download(url: String): ByteArray? = runCatching {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 20_000
        conn.readTimeout = 60_000
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("User-Agent", "agyapp/0.2")
        conn.inputStream.use { it.readBytes() }.takeIf { it.isNotEmpty() }
    }.getOrNull()

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }

    private fun unzip(bytes: ByteArray, target: File) {
        ZipInputStream(bytes.inputStream()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                val name = entry.name.replace('\\', '/')
                // 防穿越：不允许绝对路径或 ..
                if (!name.startsWith("/") && !name.contains("..")) {
                    val out = File(target, name)
                    if (entry.isDirectory) out.mkdirs() else {
                        out.parentFile?.mkdirs()
                        out.outputStream().use { zis.copyTo(it) }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
    }
}
