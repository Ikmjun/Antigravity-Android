package com.agyapp.client

import android.content.Context
import java.io.File

/**
 * 长期记忆（Markdown 存储版）。
 *
 * **为什么从 JSON 换成 Markdown**
 *
 * 原来的 `memories.json` 是一串 `[{id, content, updatedAt}]`，只能一条条碎句地堆，
 * 没有层级、不能整体编辑，也没法按「重要程度」分层——所有内容要么全注入、要么全不注入。
 *
 * 现在改成单个 `MEMORY.md`，结构对齐成熟 Agent 客户端的做法：
 *
 * ```
 * # 核心记忆
 * （每次对话都会注入这部分，放最常用的稳定事实：学号、姓名、格式偏好）
 *
 * ## 自动记录
 * （较少用到、但需要时能查的细节；Agent 可以自己读文件，不占 prompt）
 * ```
 *
 * 注入时只取 `# 核心记忆` 到下一个一级标题之间的内容（有字数预算上限），
 * 其余部分留在文件里，由 Agent 在需要时自行读取。
 *
 * **迁移**：旧 `memories.json` 存在时，把每条内容转成核心区的 `- ` 列表项写进 MEMORY.md，
 * 然后重命名旧文件为 `.migrated`（不删，留个后悔的余地）。
 */
/** UI 列表用：从核心区的 "- " 行解析出来的条目（不是持久化实体）。 */
data class MemoryItem(
    val id: String,
    val content: String,
    val updatedAt: Long = System.currentTimeMillis(),
)

internal object MemoryStore {

    /** Markdown 文件名 */
    const val FILE_NAME = "MEMORY.md"

    /** 旧的 JSON 文件名（仅用于迁移） */
    private const val LEGACY_FILE = "memories.json"

    /** 核心区标题标记 */
    private const val CORE_MARKER = "# 核心记忆"

    /** 默认字数预算：#4 从 32000 降到 12000 —— 每轮都整段注入 prompt，过长会线性拖慢首 token；
     *  细节留在文件里按需读，用户仍可在设置里手动调高（上限 32000 不变）。 */
    const val DEFAULT_BUDGET_CHARS = 12_000

    /** 预算下限/上限，防止用户设成 0 或大得离谱 */
    const val MIN_BUDGET_CHARS = 2_000
    const val MAX_BUDGET_CHARS = 32_000

    fun file(ctx: Context): File = File(ctx.filesDir, FILE_NAME)

    /** 初始化：迁移旧数据（若有），否则创建带骨架的空文件。 */
    fun ensureInitialized(ctx: Context) {
        runCatching {
            val f = file(ctx)
            if (f.isFile) return
            val legacy = File(ctx.filesDir, LEGACY_FILE)
            val content = if (legacy.isFile) migrate(legacy) else SKELETON
            AtomicFileWriter.writeText(f, content)
            if (legacy.isFile) {
                runCatching { legacy.renameTo(File(ctx.filesDir, "$LEGACY_FILE.migrated")) }
            }
        }
    }

    /** 把旧 JSON 的条目转成核心区列表项。 */
    private fun migrate(legacy: File): String {
        val items = runCatching {
            val arr = org.json.JSONArray(legacy.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val c = o.optString("content").trim()
                    if (c.isNotEmpty()) add(c)
                }
            }
        }.getOrDefault(emptyList())
        if (items.isEmpty()) return SKELETON
        return buildString {
            append(CORE_MARKER).append("\n\n")
            items.forEach { append("- ").append(it).append('\n') }
            append("\n## 自动记录\n\n")
        }
    }

    // #4 读缓存：每轮发消息都要读整份 MEMORY.md 抠核心区；文件 mtime/size 没变就直接复用。
    private data class ReadCache(val stamp: Long, val len: Long, val text: String)
    @Volatile private var readCache: ReadCache? = null
    @Volatile private var coreCache: Pair<String, String>? = null

    /** 读取整个文件；不存在时返回骨架。 */
    fun read(ctx: Context): String {
        val f = file(ctx)
        if (!f.isFile) return SKELETON
        val stamp = f.lastModified()
        val len = f.length()
        readCache?.let { if (it.stamp == stamp && it.len == len) return it.text }
        val text = runCatching { f.readText() }.getOrDefault(SKELETON)
        readCache = ReadCache(stamp, len, text)
        return text
    }

    /** 整体写入（用户在编辑页保存时调用）。 */
    fun write(ctx: Context, content: String): Boolean = runCatching {
        AtomicFileWriter.writeText(file(ctx), content)
        readCache = null
        coreCache = null
        true
    }.getOrDefault(false)

    /**
     * 取出要注入 prompt 的部分：核心区（`# 核心记忆` 之后到下一个一级标题之前）。
     * 超过 [budget] 就按行截断，并在末尾注明还有多少内容没注入。
     *
     * @return 注入文本；没有核心区或内容为空时返回空串（此时完全不注入）。
     */
    fun coreSection(ctx: Context, budget: Int = DEFAULT_BUDGET_CHARS): String {
        val f = file(ctx)
        val stamp = if (f.isFile) f.lastModified() else -1L
        val len = if (f.isFile) f.length() else -1L
        val key = "$stamp|$len|$budget"
        coreCache?.let { if (it.first == key) return it.second }
        val full = read(ctx)
        val body = extractCore(full).trim()
        if (body.isEmpty()) return "".also { coreCache = key to it }
        if (body.length <= budget) return body.also { coreCache = key to it }

        // 超预算：按行截，避免把一句话切断
        val sb = StringBuilder()
        var used = 0
        for (line in body.lineSequence()) {
            if (used + line.length + 1 > budget) break
            sb.append(line).append('\n')
            used += line.length + 1
        }
        sb.append("\n（核心记忆超出预算，其余内容未注入；详见 ")
            .append(file(ctx).absolutePath)
            .append("）")
        return sb.toString().also { coreCache = key to it }
    }

    /** 从整份 Markdown 里抠出「# 核心记忆」到下一个「# 」或「## 自动记录」之间。 */
    internal fun extractCore(full: String): String {
        val lines = full.lines()
        var started = false
        val out = StringBuilder()
        for (line in lines) {
            // 一级标题（且不是核心区自己的标题）→ 核心区结束
            if (line.startsWith("# ") && !line.startsWith("## ")) {
                if (started) break
                if (line.trimStart().startsWith(CORE_MARKER)) {
                    started = true
                    continue
                }
                continue
            }
            // 「## 自动记录」之后是自动记录区，不属于核心区
            if (started && line.trimStart().startsWith("## 自动记录")) break
            if (started) out.append(line).append('\n')
        }
        return out.toString()
    }

    /** 统计核心区字数（UI 展示用）。 */
    fun coreCharCount(ctx: Context): Int = extractCore(read(ctx)).trim().length

    /** 整份文件字数。 */
    fun totalCharCount(ctx: Context): Int = read(ctx).length

    /** 纯函数版去重：保留原文件的换行符与末尾换行，只删重复行。 */
    internal fun dedupeText(full: String): Pair<String, Int> {
        val sep = if (full.contains("\r\n")) "\r\n" else "\n"
        val lines = full.split(sep)
        val seen = HashSet<String>()
        var removed = 0
        val out = ArrayList<String>(lines.size)
        var inCore = false
        for (line in lines) {
            if (line.startsWith("# ") && !line.startsWith("## ")) {
                inCore = line.trimStart().startsWith(CORE_MARKER)
                out.add(line)
                continue
            }
            if (inCore && line.trimStart().startsWith("## 自动记录")) {
                inCore = false
                out.add(line)
                continue
            }
            if (inCore && line.trim().startsWith("- ")) {
                val key = line.trim().lowercase()
                if (!seen.add(key)) {
                    removed++
                    continue
                }
            }
            out.add(line)
        }
        return out.joinToString(sep) to removed
    }

    /** 去掉核心区里重复的 “- xxx” 行，返回移除条数。 */
    fun dedupe(ctx: Context): Int = runCatching {
        val (updated, removed) = dedupeText(read(ctx))
        if (removed > 0) write(ctx, updated)
        removed
    }.getOrDefault(0)

    /** 纯函数：把一条新内容插到核心区末尾，返回新全文。 */
    internal fun appendCoreText(full: String, clean: String): String {
        val nl = if (full.contains("\r\n")) "\r\n" else "\n"
        val coreBody = extractCore(full)
        if (!full.contains(CORE_MARKER)) {
            return "$CORE_MARKER$nl$nl- $clean$nl$nl" + full
        }
        if (coreBody.trim().isEmpty()) {
            return full.replaceFirst(CORE_MARKER, "$CORE_MARKER$nl$nl- $clean")
        }
        // 插到核心区最后一行之后（偏移量必须把首行长度与换行算进去）
        val idx = full.indexOf(CORE_MARKER)
        val after = full.substring(idx)
        val ls = after.lines()
        var acc = ls[0].length + nl.length
        var stop = after.length
        for (l in ls.drop(1)) {
            if (l.startsWith("# ") && !l.startsWith("## ")) {
                stop = acc
                break
            }
            if (l.trimStart().startsWith("## 自动记录")) {
                stop = acc
                break
            }
            acc += l.length + nl.length
        }
        val insertAt = idx + stop
        return full.substring(0, insertAt).trimEnd() + nl + "- $clean" + nl + full.substring(insertAt)
    }

    /** 写入一段新内容到核心区末尾。 */
    fun appendToCore(ctx: Context, text: String): Boolean {
        val clean = text.trim().replace("\n", " ")
        if (clean.isEmpty()) return false
        return runCatching {
            val updated = appendCoreText(read(ctx), clean)
            AtomicFileWriter.writeText(file(ctx), updated)
            readCache = null
            coreCache = null
            true
        }.getOrDefault(false)
    }

    private val SKELETON = """# 核心记忆

每次对话都会注入这里的全部内容。放最常用的稳定事实（姓名、学号、格式偏好等），保持简短。

## 自动记录

较少用到、但需要时能查的细节。Agent 会在需要时自行读取整个文件。
"""
}