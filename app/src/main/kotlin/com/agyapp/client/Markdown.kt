package com.agyapp.client

import android.util.LruCache

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.delay
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.itos.coui.layout.CouiPageDefaults
import com.itos.coui.layout.Divider
import com.itos.coui.shape.CouiShape
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text as CouiText
import com.itos.coui.theme.CouiTheme

/**
 * 一个够用的 Markdown：围栏代码块、标题、无序/有序列表、引用、表格、段落。
 * 行内：**粗体**、`代码`、[链接](url)（按强调色显示，不可点）。
 */
sealed interface MdBlock {
    data class Paragraph(val text: String) : MdBlock
    data class Heading(val text: String, val level: Int = 2) : MdBlock
    data class Code(val lang: String, val body: String) : MdBlock
    /** ```webview [高度] 围栏：HTML 片段，在对话里用 WebView 直接渲染（图表/可视化用） */
    data class WebView(val heightDp: Int, val html: String, val title: String = "") : MdBlock
    /** ```callout 围栏：结论卡（大字标题 + 标签 + 说明） */
    data class Callout(val title: String, val tag: String, val note: String) : MdBlock
    /** ```compare 围栏：对比卡 */
    data class Compare(val items: List<CompareItem>, val title: String = "") : MdBlock
    data class CompareItem(val name: String, val summary: String, val tag: String, val tone: String)
    /** ```sources 围栏：来源列表 */
    data class Sources(val items: List<SourceItem>) : MdBlock
    data class SourceItem(val title: String, val host: String, val url: String)
    /** ```ui 围栏：AI 结构化卡片 JSON（白名单组件渲染，不执行 HTML/JS） */
    data class UiCards(val cards: List<AiCardSpec>, val raw: String) : MdBlock
    /** ```ui 围栏未闭合（流式中）：骨架占位 */
    data class UiPending(val raw: String) : MdBlock
    /** ```ui 围栏 JSON 非法：错误状态卡 */
    data class UiCardError(val message: String, val raw: String) : MdBlock
    data class Bullet(val text: String) : MdBlock
    data class Task(val checked: Boolean, val text: String) : MdBlock
    data class Ordered(val index: String, val text: String) : MdBlock
    data class Quote(val text: String) : MdBlock
    data class Table(val header: List<String>, val rows: List<List<String>>) : MdBlock
    data class Math(val body: String) : MdBlock
    object Rule : MdBlock
}

private val orderedRe = Regex("""^(\d{1,3})\.\s+(.*)$""")
private val taskRe = Regex("""^[-*]\s+\[([ xX])\]\s+(.*)$""")
private val hrRe = Regex("^(?:-{3,}|\\*{3,}|_{3,})$")
private val fenceLangRe = Regex("""^[A-Za-z0-9_:=\- ]{0,24}$""")
private val looseHtmlOpenRe = Regex("""<(!doctype\s+html|html[\s>])""", RegexOption.IGNORE_CASE)
private val looseHtmlCloseRe = Regex("""</html\s*>""", RegexOption.IGNORE_CASE)
private val tableSepStripRe = Regex("""[\s|:\-]""")
private val vizFenceRe = Regex("^(webview|htmlview)(?:[\\s:=]*(?:height\\s*=\\s*)?(\\d{2,4}))?(?:\\s+(.+))?$", RegexOption.IGNORE_CASE)
private val mdLinkStripRe = Regex("\\[([^\\]]+)\\]\\([^)]*\\)")
private val numericCellRe = Regex("^[¥$€￥+-]?[0-9][0-9,]*(\\.[0-9]+)?%?$")

// #245：标题必须 "# " 形式；#246：表格分隔行严格判定
private val headingRe = Regex("""^#{1,6}[ \t]+""")
private val tableSepRe = Regex("""^\|?\s*:?-{3,}:?\s*(\|\s*:?-{3,}:?\s*)*\|?$""")

/** 按原文总字符数限容（约 1.5M 字符）：长会话按条数 64 会被挤出，滚回重进屏就要重解析、掉帧。 */
private val mdBlocksCache = object : LruCache<String, List<MdBlock>>(1_500_000) {
    override fun sizeOf(key: String, value: List<MdBlock>): Int = key.length.coerceAtLeast(1)
}
private val inlineMdCache = LruCache<String, AnnotatedString>(256)
private val highlightCodeCache = LruCache<String, AnnotatedString>(128)

fun parseMarkdown(src: String, cacheable: Boolean = true): List<MdBlock> {
    mdBlocksCache.get(src)?.let { return it }
    val parsed = parseMarkdownUncached(src)
    // 流式中间态文本只会有一次生命期，不往 LRU 里塞垃圾（最终文本才缓存）
    if (cacheable) mdBlocksCache.put(src, parsed)
    return parsed
}

/** 代码围栏开行解析结果：围栏字符（` 或 ~）、长度（>=3）、info string（去首尾空白）。 */
internal data class FenceOpen(val char: Char, val len: Int, val info: String)

private fun leadingSpaces(line: String): Int {
    var i = 0
    while (i < line.length && i < 4 && line[i] == ' ') i++
    return i
}

/** 解析围栏开行（CommonMark 4.5）：0~3 前导空格 + 反引号或波浪号 >=3 个 + info string。反引号围栏的 info 不得含反引号。 */
internal fun parseFenceOpen(line: String): FenceOpen? {
    val indent = leadingSpaces(line)
    if (indent > 3 || indent >= line.length) return null
    val ch = line[indent]
    if (ch != '`' && ch != '~') return null
    var j = indent
    while (j < line.length && line[j] == ch) j++
    val len = j - indent
    if (len < 3) return null
    val info = line.substring(j).trim()
    if (ch == '`' && info.contains('`')) return null
    return FenceOpen(ch, len, info)
}

/** 是否为指定围栏的合法闭合行：0~3 前导空格 + 同一字符 >= 开围栏长度 + 剩余仅空白（不得带 info/语言名）。 */
internal fun isFenceClose(line: String, fence: FenceOpen): Boolean {
    val indent = leadingSpaces(line)
    if (indent > 3) return false
    var j = indent
    while (j < line.length && line[j] == fence.char) j++
    if (j - indent < fence.len) return false
    return line.substring(j).isBlank()
}

/**
 * 标准化 ``` 围栏：模型有时把围栏语言粘在正文行尾（如「…文字。```callout」），
 * 或把闭合 ``` 粘在正文行尾。这里把行内的 ``` 拆成独立行，避免围栏奇偶错位。
 */
internal fun normalizeFences(src: String): String {
    // #256：``` 与 ~~~ 两种围栏都支持
    if (!src.contains("```") && !src.contains("~~~")) return src
    val langRe = fenceLangRe
    val sb = StringBuilder()
    val lines = src.lines()
    var fence: FenceOpen? = null
    for (raw in lines) {
        val curFence = fence
        if (curFence != null) {
            if (isFenceClose(raw, curFence)) {
                fence = null
                sb.append(raw).append('\n')
                continue
            }
            val marker = if (curFence.char == '~') "~~~" else "```"
            val idx = raw.indexOf(marker)
            if (idx > 0) {
                val after = raw.substring(idx + marker.length).trim()
                if (after.isEmpty()) {
                    // 围栏内「内容```」→ 拆成 内容 行 + 闭围栏行
                    sb.append(raw.substring(0, idx)).append('\n')
                    sb.append(marker).append('\n')
                    fence = null
                    continue
                }
            }
            sb.append(raw).append('\n')
            continue
        }
        val fo = parseFenceOpen(raw)
        if (fo != null) {
            fence = fo
            sb.append(raw).append('\n')
            continue
        }
        // 行内围栏：取本行最早出现的 ``` 或 ~~~（位置 0 不算，那是正常开围栏）
        val btIdx = raw.indexOf("```")
        val tlIdx = raw.indexOf("~~~")
        val marker: String
        val idx: Int
        when {
            btIdx > 0 && (tlIdx <= 0 || btIdx < tlIdx) -> { marker = "```"; idx = btIdx }
            tlIdx > 0 -> { marker = "~~~"; idx = tlIdx }
            else -> {
                sb.append(raw).append('\n')
                continue
            }
        }
        val before = raw.substring(0, idx)
        val after = raw.substring(idx + 3).trim()
        if (langRe.matches(after)) {
            // 「正文。```lang」→ 拆成 正文 行 + ```lang 行（开围栏）
            sb.append(before.trimEnd()).append('\n')
            sb.append(marker).append(after).append('\n')
            fence = FenceOpen(marker[0], 3, after)
        } else {
            sb.append(raw).append('\n')
        }
    }
    // 去掉末尾多加的一个换行外的副作用：原 src 若无尾换行，lines 合并后多一个也无害（解析时最后一行可能空）
    return sb.toString().trimEnd('\n')
}

/** 把正文里「围栏外」的裸 HTML 文档自动包上 webview 围栏（围栏感知：只处理不在 ``` 内的 HTML）。 */
/** #254：裸 HTML 只认行首的 <!doctype html / <html，散文里提到的 "<html" 不误伤。返回非空白起点，-1 表示不是。 */
private fun looseHtmlOpenIndex(line: String): Int {
    val idx = line.indexOfFirst { !it.isWhitespace() }
    if (idx < 0) return -1
    val rest = line.substring(idx)
    if (!rest.startsWith("<!doctype html", ignoreCase = true) && !rest.startsWith("<html", ignoreCase = true)) return -1
    val m = looseHtmlOpenRe.find(rest) ?: return -1
    return if (m.range.first == 0) idx else -1
}

internal fun wrapLooseHtml(src: String): String {
    val openRe = looseHtmlOpenRe
    if (src.lineSequence().none { looseHtmlOpenIndex(it) >= 0 }) return src
    val closeRe = looseHtmlCloseRe
    val sb = StringBuilder()
    var pos = 0
    var fence: FenceOpen? = null
    while (pos < src.length) {
        val nl = src.indexOf('\n', pos)
        val lineEnd = if (nl < 0) src.length else nl
        val line = src.substring(pos, lineEnd)
        val nextPos = if (nl < 0) src.length else nl + 1
        val curFence = fence
        if (curFence != null) {
            if (isFenceClose(line, curFence)) fence = null
            sb.append(line)
            if (nl >= 0) sb.append('\n')
            pos = nextPos
            continue
        }
        val fo = parseFenceOpen(line)
        if (fo != null) {
            fence = fo
            sb.append(line)
            if (nl >= 0) sb.append('\n')
            pos = nextPos
            continue
        }
        val openIdx = looseHtmlOpenIndex(line)
        val m = if (openIdx >= 0) openRe.find(line, openIdx) else null
        if (m != null) {
            val start = pos + m.range.first
            val prefix = src.substring(pos, start)
            if (prefix.isNotBlank()) sb.append(prefix.trimEnd()).append("\n\n")
            val cm = closeRe.find(src, start)
            val end = if (cm != null) cm.range.last + 1 else src.length
            val html = src.substring(start, end).trim()
            sb.append("```webview 320\n").append(html).append("\n```")
            if (end < src.length) sb.append("\n\n")
            pos = end
            while (pos < src.length && (src[pos] == '\n' || src[pos] == ' ' || src[pos] == '\t')) pos++
            continue
        }
        sb.append(line)
        if (nl >= 0) sb.append('\n')
        pos = nextPos
    }
    return sb.toString()
}

private fun parseMarkdownUncached(srcRaw: String): List<MdBlock> {
    // 兜底：模型有时把整段 HTML 裸写在正文里（漏了 ```webview 围栏），
    // 直接按 Markdown 段落渲染就是满屏源码 + 星号被吃成斜体。这里把裸 HTML 文档包回围栏。
    val src = wrapLooseHtml(normalizeFences(srcRaw))
    val blocks = mutableListOf<MdBlock>()
    val para = StringBuilder()
    val lines = src.lines()
    var i = 0

    fun flushPara() {
        if (para.isNotEmpty()) {
            blocks.add(MdBlock.Paragraph(para.toString().trim()))
            para.clear()
        }
    }

    // #246：单元格支持 \| 转义（先占位再 split，最后还原成 |）
    fun cells(line: String): List<String> {
        val placeholder = '\u0001'
        val escaped = line.replace("\\|", placeholder.toString())
        return escaped.trim().trim('|').split('|').map { it.replace(placeholder, '|').trim() }
    }

    fun isTableRow(line: String) = line.trim().startsWith("|") && line.count { it == '|' } >= 2
    // #246：分隔行严格判定（每列至少 3 个 -，列间必须有 |）
    fun isTableSep(line: String) = tableSepRe.matches(line.trim())

    while (i < lines.size) {
        val line = lines[i]
        when {
            line.trim().let { it.startsWith("\$\$") || it.startsWith("\\[") } -> {
                flushPara()
                val trimmed = line.trim()
                val dollar = trimmed.startsWith("\$\$")
                val open = if (dollar) "\$\$" else "\\["
                val close = if (dollar) "\$\$" else "\\]"
                val rest = trimmed.removePrefix(open)
                val closeIdx = rest.indexOf(close)
                if (closeIdx >= 0) {
                    // 单行闭合：$$...$$ 或 \[...\]
                    blocks.add(MdBlock.Math(rest.substring(0, closeIdx).trim()))
                    val tail = rest.substring(closeIdx + close.length).trim()
                    if (tail.isNotEmpty()) blocks.add(MdBlock.Paragraph(tail))
                } else {
                    // 多行：一直收，直到某一行出现闭合定界符
                    val body = StringBuilder(rest)
                    i++
                    while (i < lines.size) {
                        val cur = lines[i]
                        val idx = cur.indexOf(close)
                        if (idx >= 0) {
                            body.append('\n').append(cur.substring(0, idx))
                            val tail = cur.substring(idx + close.length).trim()
                            if (tail.isNotEmpty()) blocks.add(MdBlock.Paragraph(tail))
                            break
                        }
                        body.append('\n').append(cur)
                        i++
                    }
                    blocks.add(MdBlock.Math(body.toString().trim()))
                }
            }

            parseFenceOpen(line) != null -> {
                val fo = parseFenceOpen(line)!!
                flushPara()
                val lang = fo.info
                val body = StringBuilder()
                i++
                while (i < lines.size && !isFenceClose(lines[i], fo)) {
                    body.append(lines[i]).append('\n'); i++
                }
                val closed = i < lines.size
                // 支持：```webview / ```webview 320 / ```webview 320 标题 / ```webview 标题
                val viz = vizFenceRe.find(lang.trim())
                val lowLang = lang.trim().lowercase()
                val calloutBlock = if (lowLang == "callout" || lowLang.startsWith("callout ")) parseCallout(body.toString()) else null
                val compareTitle = if (lowLang.startsWith("compare ")) lang.trim().drop(7).trim() else ""
                val compareBlock = if (calloutBlock == null && (lowLang == "compare" || lowLang.startsWith("compare "))) parseCompare(body.toString(), compareTitle) else null
                val sourcesBlock = if (calloutBlock == null && compareBlock == null && (lowLang == "sources" || lowLang.startsWith("sources "))) parseSources(body.toString()) else null
                val isUiFence = lowLang == "ui" || lowLang == "card" || lowLang == "cards" || lowLang.startsWith("ui ")
                when {
                    viz != null -> {
                        val h = viz.groupValues[2].toIntOrNull() ?: 320
                        val t = viz.groupValues.getOrNull(3)?.trim().orEmpty()
                        blocks.add(MdBlock.WebView(h.coerceIn(120, 900), body.toString().trimEnd(), t))
                    }
                    calloutBlock != null -> blocks.add(calloutBlock)
                    compareBlock != null && compareBlock.items.isNotEmpty() -> blocks.add(compareBlock)
                    sourcesBlock != null && sourcesBlock.items.isNotEmpty() -> blocks.add(sourcesBlock)
                    isUiFence -> {
                        val rawBody = body.toString().trim()
                        if (!closed) {
                            blocks.add(MdBlock.UiPending(rawBody))
                        } else {
                            when (val r = parseAiCards(rawBody)) {
                                is AiCardParseResult.Ok -> blocks.add(MdBlock.UiCards(r.cards, r.raw))
                                is AiCardParseResult.Error -> blocks.add(MdBlock.UiCardError(r.message, rawBody))
                            }
                        }
                    }
                    else -> blocks.add(MdBlock.Code(lang, body.toString().trimEnd()))
                }
            }

            isTableRow(line) && i + 1 < lines.size && isTableSep(lines[i + 1]) -> {
                flushPara()
                val header = cells(line)
                val rows = mutableListOf<List<String>>()
                i += 2
                while (i < lines.size && isTableRow(lines[i])) {
                    rows.add(cells(lines[i])); i++
                }
                i--
                blocks.add(MdBlock.Table(header, rows))
            }

            line.trimStart().startsWith(">") -> {
                flushPara()
                // #247：连续 > 行合并成一个引用块；">" 后没有空格也识别
                val quoted = mutableListOf<String>()
                while (i < lines.size && lines[i].trimStart().startsWith(">")) {
                    val body = lines[i].trimStart().removePrefix(">")
                    quoted.add((if (body.startsWith(" ")) body.substring(1) else body).trimEnd())
                    i++
                }
                i--
                blocks.add(MdBlock.Quote(quoted.joinToString("\n").trim()))
            }

            // #245：必须 "# "（# 后跟空白）才算标题，"#话题" 按普通段落；只去掉匹配到的 # 数量
            headingRe.containsMatchIn(line.trimStart()) -> {
                flushPara()
                val trimmed = line.trimStart()
                val hashes = trimmed.takeWhile { it == '#' }.length
                val level = hashes.coerceIn(1, 4)
                blocks.add(MdBlock.Heading(trimmed.drop(hashes).trim(), level))
            }

            taskRe.matches(line.trimStart()) -> {
                flushPara()
                val m = taskRe.find(line.trimStart())!!
                blocks.add(MdBlock.Task(m.groupValues[1].equals("x", ignoreCase = true), m.groupValues[2].trim()))
            }

            // #248：无序列表支持 "+ " 标记
            line.trimStart().startsWith("- ") || line.trimStart().startsWith("* ") ||
                line.trimStart().startsWith("+ ") -> {
                flushPara()
                blocks.add(
                    MdBlock.Bullet(
                        line.trimStart().removePrefix("- ").removePrefix("* ").removePrefix("+ ").trim(),
                    ),
                )
            }

            orderedRe.matches(line.trimStart()) -> {
                flushPara()
                val m = orderedRe.find(line.trimStart())!!
                blocks.add(MdBlock.Ordered(m.groupValues[1], m.groupValues[2]))
            }

            hrRe.matches(line.trim()) -> {
                flushPara()
                blocks.add(MdBlock.Rule)
            }

            line.isBlank() -> flushPara()

            else -> {
                if (para.isNotEmpty()) para.append('\n')
                para.append(line)
            }
        }
        i++
    }
    flushPara()
    return blocks
}

/** callout 围栏：第一个非空行=标题；以 @ 开头的行=标签（多个 @ 行用 · 连接）；其余行=说明。 */
private fun parseCallout(raw: String): MdBlock.Callout? {
    val lines = raw.lines().map { it.trim() }.filter { it.isNotEmpty() }
    if (lines.isEmpty()) return null
    var title = ""
    val tags = mutableListOf<String>()
    val note = mutableListOf<String>()
    for (l in lines) {
        when {
            title.isEmpty() -> title = l
            l.startsWith("@") -> tags.add(l.removePrefix("@").trim())
            else -> note.add(l)
        }
    }
    if (title.isEmpty()) return null
    return MdBlock.Callout(title = title, tag = tags.joinToString(" · "), note = note.joinToString("\n"))
}

/** compare 围栏：每行 `名称 | 规格摘要 | 结论标签 | 色调(green/blue/orange/red/yellow，可省)`。 */
private fun parseCompare(raw: String, title: String = ""): MdBlock.Compare {
    val items = raw.lines().map { it.trim() }.filter { it.isNotEmpty() && it.contains("|") }.mapNotNull { line ->
        val p = line.split("|").map { it.trim() }
        val name = p.getOrNull(0).orEmpty()
        if (name.isEmpty()) return@mapNotNull null
        MdBlock.CompareItem(
            name = name,
            summary = p.getOrNull(1).orEmpty(),
            tag = p.getOrNull(2).orEmpty(),
            tone = p.getOrNull(3).orEmpty().lowercase(),
        )
    }
    return MdBlock.Compare(items, title)
}

/** sources 围栏：每行 `标题 | 域名 | URL`（URL 可省）。 */
private fun parseSources(raw: String): MdBlock.Sources {
    val items = raw.lines().map { it.trim() }.filter { it.isNotEmpty() }.mapNotNull { line ->
        val p = line.split("|").map { it.trim() }
        val title = p.getOrNull(0).orEmpty()
        if (title.isEmpty()) return@mapNotNull null
        MdBlock.SourceItem(title = title, host = p.getOrNull(1).orEmpty(), url = p.getOrNull(2).orEmpty())
    }
    return MdBlock.Sources(items)
}

private val urlRe = Regex("""https?://[^\s。，、）)】」"']+""")

/** LaTeX 符号对照表：常见运算符、关系、箭头、希腊字母等转 Unicode。 */
private val latexSymbols: Map<String, String> = mapOf(
    "times" to "×", "cdot" to "·", "div" to "÷", "pm" to "±", "mp" to "∓",
    "le" to "≤", "leq" to "≤", "ge" to "≥", "geq" to "≥", "ne" to "≠", "neq" to "≠",
    "approx" to "≈", "equiv" to "≡", "sim" to "∼", "simeq" to "≃", "propto" to "∝",
    "ll" to "≪", "gg" to "≫", "prec" to "≺", "succ" to "≻",
    "in" to "∈", "notin" to "∉", "ni" to "∋", "subset" to "⊂", "supset" to "⊃",
    "subseteq" to "⊆", "supseteq" to "⊇", "cup" to "∪", "cap" to "∩",
    "emptyset" to "∅", "varnothing" to "∅", "forall" to "∀", "exists" to "∃",
    "neg" to "¬", "lnot" to "¬", "land" to "∧", "lor" to "∨", "wedge" to "∧", "vee" to "∨",
    "therefore" to "∴", "because" to "∵",
    "to" to "→", "rightarrow" to "→", "leftarrow" to "←", "leftrightarrow" to "↔",
    "Rightarrow" to "⇒", "Leftarrow" to "⇐", "Leftrightarrow" to "⇔",
    "implies" to "⇒", "impliedby" to "⇐", "iff" to "⇔", "mapsto" to "↦",
    "uparrow" to "↑", "downarrow" to "↓", "longrightarrow" to "⟶", "longleftarrow" to "⟵",
    "sum" to "∑", "prod" to "∏", "coprod" to "∐", "int" to "∫", "iint" to "∬",
    "iiint" to "∭", "oint" to "∮", "bigcup" to "⋃", "bigcap" to "⋂",
    "lvert" to "|", "rvert" to "|", "lVert" to "‖", "rVert" to "‖", "mid" to "|",
    "lt" to "<", "gt" to ">", "colon" to ":", "dotsb" to "…", "dotsc" to "…",
    "infty" to "∞", "partial" to "∂", "nabla" to "∇", "prime" to "′",
    "circ" to "∘", "bullet" to "•", "star" to "⋆", "ast" to "∗",
    "cdots" to "⋯", "ldots" to "…", "dots" to "…", "vdots" to "⋮", "ddots" to "⋱",
    "angle" to "∠", "perp" to "⊥", "parallel" to "∥", "triangle" to "△",
    "degree" to "°", "hbar" to "ℏ", "ell" to "ℓ",
    "lfloor" to "⌊", "rfloor" to "⌋", "lceil" to "⌈", "rceil" to "⌉",
    "langle" to "⟨", "rangle" to "⟩", "vert" to "|", "Vert" to "‖",
    "backslash" to "\\",
    "alpha" to "α", "beta" to "β", "gamma" to "γ", "delta" to "δ", "epsilon" to "ϵ",
    "varepsilon" to "ε", "zeta" to "ζ", "eta" to "η", "theta" to "θ", "vartheta" to "ϑ",
    "iota" to "ι", "kappa" to "κ", "lambda" to "λ", "mu" to "μ", "nu" to "ν",
    "xi" to "ξ", "omicron" to "ο", "pi" to "π", "varpi" to "ϖ", "rho" to "ρ",
    "varrho" to "ϱ", "sigma" to "σ", "varsigma" to "ς", "tau" to "τ", "upsilon" to "υ",
    "phi" to "ϕ", "varphi" to "φ", "chi" to "χ", "psi" to "ψ", "omega" to "ω",
    "Gamma" to "Γ", "Delta" to "Δ", "Theta" to "Θ", "Lambda" to "Λ", "Xi" to "Ξ",
    "Pi" to "Π", "Sigma" to "Σ", "Upsilon" to "Υ", "Phi" to "Φ", "Psi" to "Ψ",
    "Omega" to "Ω",
)

/** 函数名命令：去反斜杠保留字面，并在紧跟字母/数字时补一个空格。 */
private val latexFunctions: Set<String> = setOf(
    "ln", "log", "lg", "exp", "sin", "cos", "tan", "cot", "sec", "csc",
    "arcsin", "arccos", "arctan", "sinh", "cosh", "tanh", "coth",
    "lim", "max", "min", "sup", "inf", "det", "dim", "ker", "deg", "arg",
)

private fun latexSpacing(ch: Char): String? = when (ch) {
    ',' -> "\u2009"   // thin
    ':' -> "\u2005"   // medium
    ';' -> "\u2004"   // thick
    ' ' -> " "        // "\ "
    '!' -> ""         // 负间距
    else -> null
}

/** 读出 [start]（指向反斜杠）开始的命令，返回（命令名，下一位置）。 */
private fun readMathCommand(src: String, start: Int): Pair<String, Int> {
    var j = start + 1
    if (j >= src.length) return "" to j
    if (src[j].isLetter()) {
        while (j < src.length && src[j].isLetter()) j++
        return src.substring(start + 1, j) to j
    }
    return src.substring(j, j + 1) to (j + 1)
}

/** 读一个参数：{...} 去括号，或单个字符 / 单个命令。 */
private fun readMathGroup(src: String, start: Int): Pair<String, Int> {
    var j = start
    while (j < src.length && src[j] == ' ') j++
    if (j >= src.length) return "" to j
    if (src[j] == '{') {
        var depth = 0
        var k = j
        val sb = StringBuilder()
        while (k < src.length) {
            val ch = src[k]
            if (ch == '\\' && k + 1 < src.length) {
                sb.append(ch).append(src[k + 1])
                k += 2
                continue
            }
            if (ch == '{') {
                depth++
                if (depth > 1) sb.append(ch)
                k++
                continue
            }
            if (ch == '}') {
                depth--
                if (depth == 0) return sb.toString() to (k + 1)
                sb.append(ch)
                k++
                continue
            }
            sb.append(ch)
            k++
        }
        return sb.toString() to src.length
    }
    if (src[j] == '\\') {
        val (cmd, after) = readMathCommand(src, j)
        return "\\$cmd" to after
    }
    return src.substring(j, j + 1) to (j + 1)
}

/** 行内分数 / 根号参数是否需要圆括号包起来。 */
private fun mathArgNeedsParens(arg: String): Boolean {
    val t = arg.trim()
    if (t.length <= 1) return false
    return !t.all { it.isLetterOrDigit() || it == '.' }
}

/** 把一个 LaTeX 片段写进 AnnotatedString：上下标用 baselineShift，符号查表。 */
private fun AnnotatedString.Builder.appendMathText(src: String, base: SpanStyle?, depth: Int = 0) {
    // #255：递归深度上限 32，畸形 LaTeX 不会把调用栈打爆
    if (depth >= 32) {
        append(src)
        return
    }
    var i = 0
    val n = src.length
    while (i < n) {
        val c = src[i]
        when {
            c == '^' || c == '_' -> {
                val isSup = c == '^'
                val (inner, next) = readMathGroup(src, i + 1)
                i = next
                if (inner.isNotEmpty()) {
                    val style = (base ?: SpanStyle()).merge(
                        SpanStyle(
                            baselineShift = if (isSup) BaselineShift.Superscript else BaselineShift.Subscript,
                            fontSize = 0.78f.em,
                        ),
                    )
                    withStyle(style) { appendMathText(inner, base, depth + 1) }
                }
            }
            c == '\\' -> {
                val (cmd, after) = readMathCommand(src, i)
                i = after
                if (cmd.length == 1 && !cmd[0].isLetter()) {
                    latexSpacing(cmd[0])?.let { append(it); continue }
                    when (cmd[0]) {
                        '\\' -> append('\n')
                        '{' -> append('{')
                        '}' -> append('}')
                        '%' -> append('%')
                        '$' -> append('$')
                        '&' -> append(' ')
                        '[', ']', '(', ')' -> append(cmd[0])
                        else -> Unit
                    }
                    continue
                }
                when (cmd) {
                    "frac", "dfrac", "tfrac", "cfrac" -> {
                        val (a, j1) = readMathGroup(src, i)
                        val (b, j2) = readMathGroup(src, j1)
                        i = j2
                        val pa = mathArgNeedsParens(a)
                        val pb = mathArgNeedsParens(b)
                        if (pa) append('(')
                        appendMathText(a, base, depth + 1)
                        if (pa) append(')')
                        append('/')
                        if (pb) append('(')
                        appendMathText(b, base, depth + 1)
                        if (pb) append(')')
                    }
                    "sqrt" -> {
                        var j = i
                        while (j < n && src[j] == ' ') j++
                        var index: String? = null
                        if (j < n && src[j] == '[') {
                            val close = src.indexOf(']', j)
                            if (close > j) {
                                index = src.substring(j + 1, close)
                                j = close + 1
                            }
                        }
                        val (body, j2) = readMathGroup(src, j)
                        i = j2
                        if (!index.isNullOrBlank()) {
                            withStyle(SpanStyle(baselineShift = BaselineShift.Superscript, fontSize = 0.7f.em)) {
                                appendMathText(index, base, depth + 1)
                            }
                        }
                        append('√')
                        val pb = mathArgNeedsParens(body)
                        if (pb) append('(')
                        appendMathText(body, base, depth + 1)
                        if (pb) append(')')
                    }
                    "text", "textrm", "mathrm", "operatorname", "mathbf", "mathit",
                    "textbf", "textit", "mathsf", "mathtt", "mbox" -> {
                        val (body, j2) = readMathGroup(src, i)
                        i = j2
                        append(body)
                    }
                    "boxed", "fbox", "overline", "underline", "bar", "hat", "vec", "tilde",
                    "dot", "ddot", "widehat", "widetilde", "mathcal", "mathfrak",
                    "boldsymbol", "bm", "cancel", "bcancel", "xcancel", "sout" -> {
                        // 装饰类/包裹类命令：去掉命令本身，内容照常递归渲染（\boxed{\frac{1}{2}} 之类丢不了）
                        val (body, j2) = readMathGroup(src, i)
                        i = j2
                        appendMathText(body, base, depth + 1)
                    }
                    "mathbb" -> {
                        val (body, j2) = readMathGroup(src, i)
                        i = j2
                        val mapped = buildString {
                            for (ch in body) append(when (ch) {
                                'R' -> 'ℝ'; 'N' -> 'ℕ'; 'Z' -> 'ℤ'; 'Q' -> 'ℚ'; 'C' -> 'ℂ'; 'H' -> 'ℍ'; 'P' -> 'ℙ'
                                else -> ch
                            })
                        }
                        appendMathText(mapped, base, depth + 1)
                    }
                    "textcolor" -> {
                        val (_, j1) = readMathGroup(src, i)
                        val (body, j2) = readMathGroup(src, j1)
                        i = j2
                        appendMathText(body, base, depth + 1)
                    }
                    "color" -> {
                        val (_, j2) = readMathGroup(src, i)
                        i = j2
                    }
                    "binom", "dbinom", "tbinom" -> {
                        val (a, j1) = readMathGroup(src, i)
                        val (b, j2) = readMathGroup(src, j1)
                        i = j2
                        append("C("); appendMathText(a, base, depth + 1); append(","); appendMathText(b, base, depth + 1); append(")")
                    }
                    "pmod" -> {
                        val (g, j2) = readMathGroup(src, i)
                        i = j2
                        append(" (mod "); appendMathText(g, base, depth + 1); append(")")
                    }
                    "bmod", "mod" -> append(" mod ")
                    "overset", "stackrel" -> {
                        val (top, j1) = readMathGroup(src, i)
                        val (baseArg, j2) = readMathGroup(src, j1)
                        i = j2
                        appendMathText(baseArg, base, depth + 1)
                        val st = (base ?: SpanStyle()).merge(SpanStyle(baselineShift = BaselineShift.Superscript, fontSize = 0.78f.em))
                        withStyle(st) { appendMathText(top, base, depth + 1) }
                    }
                    "underset" -> {
                        val (below, j1) = readMathGroup(src, i)
                        val (baseArg, j2) = readMathGroup(src, j1)
                        i = j2
                        appendMathText(baseArg, base, depth + 1)
                        val st = (base ?: SpanStyle()).merge(SpanStyle(baselineShift = BaselineShift.Subscript, fontSize = 0.78f.em))
                        withStyle(st) { appendMathText(below, base, depth + 1) }
                    }
                    "xrightarrow", "xleftarrow" -> {
                        var j = i
                        while (j < n && src[j] == ' ') j++
                        var below: String? = null
                        if (j < n && src[j] == '[') {
                            val close = src.indexOf(']', j)
                            if (close > j) { below = src.substring(j + 1, close); j = close + 1 }
                        }
                        val (above, j2) = readMathGroup(src, j)
                        i = j2
                        append(if (cmd == "xrightarrow") "→" else "←")
                        if (!above.isNullOrBlank()) {
                            val st = (base ?: SpanStyle()).merge(SpanStyle(baselineShift = BaselineShift.Superscript, fontSize = 0.7f.em))
                            withStyle(st) { appendMathText(above, base, depth + 1) }
                        }
                        if (!below.isNullOrBlank()) {
                            val st = (base ?: SpanStyle()).merge(SpanStyle(baselineShift = BaselineShift.Subscript, fontSize = 0.7f.em))
                            withStyle(st) { appendMathText(below, base, depth + 1) }
                        }
                    }
                    "left", "right", "big", "Big", "bigg", "Bigg",
                    "bigl", "bigr", "Bigl", "Bigr", "biggl", "biggr" -> {
                        var j = i
                        while (j < n && src[j] == ' ') j++
                        if (j < n && src[j] == '.') i = j + 1
                    }
                    "begin", "end" -> {
                        val (_, j2) = readMathGroup(src, i)
                        i = j2
                    }
                    "quad" -> append('\u2003')
                    "qquad" -> { append('\u2003'); append('\u2003') }
                    "displaystyle", "textstyle", "scriptstyle", "limits", "nolimits",
                    "notag", "nonumber", "mathstrut", "strut" -> Unit
                    "hspace", "vspace", "phantom", "hphantom", "vphantom" -> {
                        val (_, j2) = readMathGroup(src, i)
                        i = j2
                    }
                    else -> {
                        val sym = latexSymbols[cmd]
                        when {
                            sym != null -> append(sym)
                            cmd in latexFunctions -> {
                                append(cmd)
                                if (i < n && src[i].isLetter()) append(' ')
                            }
                            else -> append(cmd) // 未知命令：去掉反斜杠原样输出
                        }
                    }
                }
            }
            c == '{' -> {
                val (inner, next) = readMathGroup(src, i)
                i = next
                appendMathText(inner, base, depth + 1)
            }
            c == '}' -> i++
            c == '&' -> { append('\u2003'); i++ }
            c == '~' -> { append('\u00A0'); i++ }
            c == '\n' -> { append('\n'); i++ }
            else -> { append(c); i++ }
        }
    }
}

internal fun mathAnnotated(src: String): AnnotatedString =
    buildAnnotatedString { appendMathText(src, null) }

/** 兼容旧入口：LaTeX → 近似纯文本。 */
fun latexLite(src: String): String = mathAnnotated(src).text

// ── 块级数学排版（真上下叠排分数 / 根号） ────────────────────────────────

internal sealed interface MathNode {
    data class Span(val annotated: AnnotatedString) : MathNode
    data class Row(val children: List<MathNode>) : MathNode
    data class Frac(val num: MathNode, val den: MathNode) : MathNode
    data class Sqrt(val body: MathNode, val index: String?) : MathNode
    data class Boxed(val child: MathNode) : MathNode
}

private fun wrapMathRow(nodes: List<MathNode>): MathNode = when (nodes.size) {
    0 -> MathNode.Span(AnnotatedString(""))
    1 -> nodes[0]
    else -> MathNode.Row(nodes)
}

/** 把块级公式解析成节点树：顶层与参数里的 \frac / \sqrt 变成真排版节点。 */
internal fun parseMathNodes(src: String): List<MathNode> {
    val nodes = mutableListOf<MathNode>()
    val text = StringBuilder()
    var i = 0
    val n = src.length
    fun flush() {
        if (text.isNotEmpty()) {
            nodes.add(MathNode.Span(mathAnnotated(text.toString())))
            text.setLength(0)
        }
    }
    while (i < n) {
        val c = src[i]
        if (c == '\\') {
            val (cmd, after) = readMathCommand(src, i)
            if (cmd == "frac" || cmd == "dfrac" || cmd == "tfrac" || cmd == "cfrac") {
                val (a, j1) = readMathGroup(src, after)
                val (b, j2) = readMathGroup(src, j1)
                flush()
                nodes.add(MathNode.Frac(wrapMathRow(parseMathNodes(a)), wrapMathRow(parseMathNodes(b))))
                i = j2
                continue
            }
            if (cmd == "sqrt") {
                var j = after
                while (j < n && src[j] == ' ') j++
                var index: String? = null
                if (j < n && src[j] == '[') {
                    val close = src.indexOf(']', j)
                    if (close > j) {
                        index = src.substring(j + 1, close)
                        j = close + 1
                    }
                }
                val (body, j2) = readMathGroup(src, j)
                flush()
                nodes.add(MathNode.Sqrt(wrapMathRow(parseMathNodes(body)), index))
                i = j2
                continue
            }
            if (cmd == "boxed" || cmd == "fbox") {
                val (body, j2) = readMathGroup(src, after)
                flush()
                nodes.add(MathNode.Boxed(wrapMathRow(parseMathNodes(body))))
                i = j2
                continue
            }
            text.append('\\').append(cmd)
            i = after
            continue
        }
        text.append(c)
        i++
    }
    flush()
    return nodes
}

@Composable
private fun MathNodeView(node: MathNode, color: Color, fontSize: TextUnit, lineHeight: TextUnit) {
    when (node) {
        is MathNode.Span -> Text(
            text = node.annotated,
            color = color,
            fontFamily = FontFamily.Serif,
            fontSize = fontSize,
            lineHeight = lineHeight,
            textAlign = TextAlign.Center,
        )
        is MathNode.Row -> Row(verticalAlignment = Alignment.CenterVertically) {
            node.children.forEach { MathNodeView(it, color, fontSize, lineHeight) }
        }
        is MathNode.Frac -> Column(
            modifier = Modifier.width(IntrinsicSize.Max),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            MathNodeView(node.num, color, fontSize * 0.92f, lineHeight * 0.88f)
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 1.dp)
                    .height(1.2.dp)
                    .background(color.copy(alpha = 0.85f)),
            )
            MathNodeView(node.den, color, fontSize * 0.92f, lineHeight * 0.88f)
        }
        is MathNode.Sqrt -> Row(verticalAlignment = Alignment.CenterVertically) {
            if (!node.index.isNullOrBlank()) {
                Text(
                    text = mathAnnotated(node.index),
                    color = color,
                    fontFamily = FontFamily.Serif,
                    fontSize = fontSize * 0.6f,
                    lineHeight = lineHeight * 0.6f,
                    modifier = Modifier.align(Alignment.Top),
                )
            }
            Text(
                text = "√",
                color = color,
                fontFamily = FontFamily.Serif,
                fontSize = fontSize * 1.08f,
                lineHeight = lineHeight,
            )
            Column(Modifier.width(IntrinsicSize.Max)) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 3.dp)
                        .height(1.dp)
                        .background(color.copy(alpha = 0.85f)),
                )
                MathNodeView(node.body, color, fontSize, lineHeight)
            }
        }
        is MathNode.Boxed -> Box(
            modifier = Modifier
                .padding(horizontal = 2.dp)
                .border(1.2.dp, color.copy(alpha = 0.75f), RoundedCornerShape(6.dp))
                .padding(horizontal = 8.dp, vertical = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            MathNodeView(node.child, color, fontSize, lineHeight)
        }
    }
}

/** 块级公式卡片：柔和底色圆角、居中、超长横向滚动、点击复制 LaTeX 原文。 */
@Composable
private fun MathBlockCard(
    body: String,
    color: Color,
    accent: Color,
    isDark: Boolean,
    fontScale: Float,
    isFirst: Boolean,
    isLast: Boolean,
    onCopy: (String) -> Unit,
) {
    val nodes = remember(body) { parseMathNodes(body) }
    val fontSize = (17f * fontScale).sp
    val lineHeight = (28f * fontScale).sp
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = if (isFirst) 2.dp else 6.dp, bottom = if (isLast) 2.dp else 10.dp),
    ) {
        val minWidth = maxWidth
        InlineCard {
            InlineCardHeader(
                title = "公式",
                actions = { InlineCardButton(text = "复制") { onCopy(body) } },
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { onCopy(body) },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .horizontalScroll(rememberScrollState())
                        .widthIn(min = minWidth)
                        .padding(horizontal = CouiPageDefaults.rowPadding, vertical = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        nodes.forEach { MathNodeView(it, color, fontSize, lineHeight) }
                    }
                }
            }
        }
    }
}

/** 找行内 `$...$` 的闭合 `$`：不跨行，开头/结尾不能是空白，`\$` 视为转义。 */
private fun findInlineMathEnd(text: String, openIdx: Int): Int {
    val first = openIdx + 1
    if (first >= text.length || text[first].isWhitespace()) return -1
    var j = first
    while (j < text.length) {
        val c = text[j]
        if (c == '\n') return -1
        if (c == '\\') { j += 2; continue }
        if (c == '$') {
            if (j > first && !text[j - 1].isWhitespace()) return j
            return -1
        }
        j++
    }
    return -1
}

internal fun safeMarkdownUrl(raw: String): String? {
    val u = raw.trim()
    val lower = u.lowercase()
    return if (lower.startsWith("http://") || lower.startsWith("https://") || lower.startsWith("mailto:")) u else null
}

fun inlineMarkdown(text: String, codeBg: Color, link: Color): AnnotatedString {
    val key = "${codeBg.value}_${link.value}_$text"
    inlineMdCache.get(key)?.let { return it }
    val built = inlineMarkdownUncached(text, codeBg, link)
    if (text.length <= 4_000) inlineMdCache.put(key, built)
    return built
}

private fun inlineMarkdownUncached(text: String, codeBg: Color, link: Color): AnnotatedString = buildAnnotatedString {
    var i = 0
    while (i < text.length) {
        // 裸 URL 自动变成可点链接
        if (text.startsWith("http", i)) {
            val m = urlRe.find(text, i)
            if (m != null && m.range.first == i) {
                withLink(
                    LinkAnnotation.Url(
                        m.value,
                        TextLinkStyles(SpanStyle(color = link, textDecoration = TextDecoration.Underline)),
                    ),
                ) { append(m.value) }
                i = m.range.last + 1
                continue
            }
        }
        when {
            text.startsWith("\\\$", i) -> { append('$'); i += 2 }

            text.startsWith("$$", i) -> {
                val end = text.indexOf("$$", i + 2)
                // #249：闭合符不跨换行
                if (end > i + 2 && !text.substring(i + 2, end).contains('\n')) {
                    withStyle(SpanStyle(fontFamily = FontFamily.Serif)) {
                        append(mathAnnotated(text.substring(i + 2, end)))
                    }
                    i = end + 2
                } else { append(text[i]); i++ }
            }

            text[i] == '$' -> {
                val end = findInlineMathEnd(text, i)
                if (end > i + 1) {
                    withStyle(SpanStyle(fontFamily = FontFamily.Serif)) {
                        append(mathAnnotated(text.substring(i + 1, end)))
                    }
                    i = end + 1
                } else { append(text[i]); i++ }
            }

            text.startsWith("\\(", i) -> {
                val end = text.indexOf("\\)", i + 2)
                if (end > i + 2) {
                    withStyle(SpanStyle(fontFamily = FontFamily.Serif)) {
                        append(mathAnnotated(text.substring(i + 2, end)))
                    }
                    i = end + 2
                } else { append(text[i]); i++ }
            }

            text.startsWith("\\[", i) -> {
                val end = text.indexOf("\\]", i + 2)
                if (end > i + 2) {
                    withStyle(SpanStyle(fontFamily = FontFamily.Serif)) {
                        append(mathAnnotated(text.substring(i + 2, end)))
                    }
                    i = end + 2
                } else { append(text[i]); i++ }
            }

            text.startsWith("**", i) -> {
                val end = text.indexOf("**", i + 2)
                // #249：闭合符不跨换行
                if (end > i + 2 && !text.substring(i + 2, end).contains('\n')) {
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(text.substring(i + 2, end)) }
                    i = end + 2
                } else { append(text[i]); i++ }
            }

            text.startsWith("~~", i) -> {
                val end = text.indexOf("~~", i + 2)
                if (end > i + 2) {
                    withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) { append(text.substring(i + 2, end)) }
                    i = end + 2
                } else { append(text[i]); i++ }
            }

            text[i] == '*' && (i + 1 < text.length && text[i + 1] != ' ' && text[i + 1] != '*') -> {
                val end = text.indexOf('*', i + 1)
                if (end > i + 1) {
                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(text.substring(i + 1, end)) }
                    i = end + 1
                } else { append(text[i]); i++ }
            }

            text[i] == '`' -> {
                val end = text.indexOf('`', i + 1)
                if (end > i + 1) {
                    withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBg)) {
                        append('\u2009')
                        append(text.substring(i + 1, end))
                        append('\u2009')
                    }
                    i = end + 1
                } else { append(text[i]); i++ }
            }

            text[i] == '[' -> {
                val close = text.indexOf(']', i)
                val open = if (close > 0) text.indexOf('(', close) else -1
                val end = if (open > 0) text.indexOf(')', open) else -1
                if (close > 0 && open == close + 1 && end > 0) {
                    val url = text.substring(open + 1, end).trim()
                    val safe = safeMarkdownUrl(url)
                    if (safe != null) {
                        withLink(
                            LinkAnnotation.Url(
                                safe,
                                TextLinkStyles(SpanStyle(color = link, textDecoration = TextDecoration.Underline)),
                            ),
                        ) {
                            append(text.substring(i + 1, close))
                        }
                    } else {
                        append(text.substring(i + 1, close))
                    }
                    i = end + 1
                } else { append(text[i]); i++ }
            }

            else -> { append(text[i]); i++ }
        }
    }
}

fun highlightCode(code: String, lang: String, isDark: Boolean): AnnotatedString {
    // #250：语言名归一化后再做缓存键（"Kotlin " 与 "kotlin" 同一条）
    val key = "${isDark}_${lang.trim().lowercase()}_$code"
    highlightCodeCache.get(key)?.let { return it }
    val built = highlightCodeUncached(code, lang, isDark)
    if (code.length <= 24_000) highlightCodeCache.put(key, built)
    return built
}

private fun highlightCodeUncached(code: String, lang: String, isDark: Boolean): AnnotatedString {
    val kwColor = if (isDark) ThemeTokens.CodeKeywordDark else ThemeTokens.CodeKeywordLight
    val strColor = if (isDark) ThemeTokens.CodeStringDark else ThemeTokens.CodeStringLight
    val cmtColor = if (isDark) ThemeTokens.CodeCommentDark else ThemeTokens.CodeCommentLight
    val numColor = if (isDark) ThemeTokens.CodeNumberDark else ThemeTokens.CodeNumberLight
    val fnColor = if (isDark) ThemeTokens.CodeFunctionDark else ThemeTokens.CodeFunctionLight

    val kwStyle = SpanStyle(color = kwColor, fontWeight = FontWeight.Medium)
    val strStyle = SpanStyle(color = strColor)
    val cmtStyle = SpanStyle(color = cmtColor, fontStyle = FontStyle.Italic)
    val numStyle = SpanStyle(color = numColor)
    val fnStyle = SpanStyle(color = fnColor)

    val lines = highlightCode(code, lang)
    return buildAnnotatedString {
        lines.forEachIndexed { lineIdx, line ->
            if (lineIdx > 0) append('\n')
            line.forEach { tok ->
                val style = when (tok.kind) {
                    CodeTokenKind.Plain -> null
                    CodeTokenKind.Keyword -> kwStyle
                    CodeTokenKind.String -> strStyle
                    CodeTokenKind.Comment -> cmtStyle
                    CodeTokenKind.Number -> numStyle
                    CodeTokenKind.Function -> fnStyle
                }
                if (style == null) append(tok.text) else withStyle(style) { append(tok.text) }
            }
        }
    }
}

private const val STREAM_PARSE_HEAVY_CHARS = 400
/** 流式采样间隔按长度自适应：越长解析越贵，采样越稀。 */
private fun streamSampleMs(len: Int): Long = when {
    len <= 4000 -> 120L
    len <= 16000 -> 260L
    else -> 480L
}

/**
 * 流式文本降频采样：把高频变化的 [text] 收敛成变化更慢的渲染值。
 *
 * 背景：流式输出每 ~50ms 就 flush 一次新文本，`remember(text) { parseMarkdown(text) }`
 * 会因此每 50ms 全量重新解析整段 markdown，长回复时是持续的 CPU 抖动。
 * - 非追加式变化（切会话 / 重试 / 编辑）立即切换，避免闪旧内容；
 * - 追加式变化（流式输出）在长文本时按 [STREAM_PARSE_SAMPLE_MS] 采样；
 * - 文本停止增长后循环会把最新值追平，最终内容不会缺尾。
 */
@Composable
private fun rememberStreamStableText(text: String, streaming: Boolean = false): String {
    val latest = rememberUpdatedState(text)
    var stable by remember { mutableStateOf(text) }
    LaunchedEffect(text) {
        if (!text.startsWith(stable)) stable = text
    }
    val active = streaming && text.length > STREAM_PARSE_HEAVY_CHARS
    val interval = streamSampleMs(text.length)
    if (active) {
        // #252：采样循环在文本连续 3 个周期没变化后自行退出，不再永久 while(true) 空转；
        // 有新内容（长度与已渲染值不一致）时 key 翻转，循环重新挂起。
        LaunchedEffect(interval, text.length == stable.length) {
            var idle = 0
            var last = latest.value
            while (idle < 3) {
                delay(interval)
                val t = latest.value
                if (t != last) {
                    last = t
                    idle = 0
                } else {
                    idle++
                }
                if (t != stable) stable = t
            }
        }
    }
    return stable
}

/** 语义色调名 → COUI 固定日夜色（green/blue/orange/red/yellow），未知回落 accent。 */
@Composable
private fun toneColor(tone: String): Color {
    val dark = com.itos.coui.theme.CouiTheme.isDark
    return when (tone.lowercase()) {
        "green" -> if (dark) com.itos.coui.theme.CouiColor.Night.GREEN else com.itos.coui.theme.CouiColor.Day.GREEN
        "blue" -> if (dark) com.itos.coui.theme.CouiColor.Night.BLUE else com.itos.coui.theme.CouiColor.Day.BLUE
        "orange" -> if (dark) com.itos.coui.theme.CouiColor.Night.ORANGE else com.itos.coui.theme.CouiColor.Day.ORANGE
        "red" -> if (dark) com.itos.coui.theme.CouiColor.Night.RED else com.itos.coui.theme.CouiColor.Day.RED
        "yellow" -> if (dark) com.itos.coui.theme.CouiColor.Night.YELLOW else com.itos.coui.theme.CouiColor.Day.YELLOW
        else -> CouiTheme.colorScheme.accent
    }
}

/** 从 callout 标签文字推断色调（含「低置信/风险/警」→orange；含「高/确认」→green；否则 accent）。 */
private fun calloutTone(block: MdBlock.Callout): String {
    val t = block.tag
    return when {
        t.contains("低") || t.contains("警") || t.contains("风险") || t.contains("预测") || t.contains("推测") -> "orange"
        t.contains("高置信") || t.contains("确认") || t.contains("已核") -> "green"
        else -> ""
    }
}

@Composable
fun MarkdownBody(
    text: String,
    color: Color,
    muted: Color,
    accent: Color,
    fontScale: Float = 1.0f,
    /** 流式生成中传 false：```webview 围栏先显示占位，等这一轮结束再真正挂 WebView（避免每来一个字符重载一次） */
    webviewEnabled: Boolean = true,
    streaming: Boolean = false,
    onCopy: (String) -> Unit = {},
) {
    val renderText = rememberStreamStableText(text, streaming)
    // #14 Markdown 解析移出主线程：长回复/多代码块时每次采样都在主线程全量重解析，会卡一帧。
    //      小文本（≤2000 字）仍同步解析；长文本放到 Default 线程，结果回来再换。
    // 首帧优先吃内存缓存（mdBlocksCache，上限 64 条）：命中就同步显示，不闪空。
    // 未命中时小文本（≤2000 字）同步解析；长文本先放空列表、在 Default 线程解析完再换（blocksState 驱动重组）。
    val initialBlocks = remember {
        mdBlocksCache.get(renderText)
            ?: if (renderText.length <= 2000) parseMarkdown(renderText, cacheable = renderText == text)
            else emptyList()
    }
    val blocksState = remember { mutableStateOf(initialBlocks) }
    var parsedFor by remember {
        mutableStateOf(if (initialBlocks.isNotEmpty() || renderText.length <= 2000) renderText else "")
    }
    LaunchedEffect(renderText) {
        if (renderText == parsedFor) return@LaunchedEffect
        val cacheable = renderText == text
        val cached = mdBlocksCache.get(renderText)
        val parsed = when {
            cached != null -> cached
            else -> withContext(Dispatchers.Default) { parseMarkdown(renderText, cacheable) }
        }
        parsedFor = renderText
        blocksState.value = parsed
    }
    val blocks = blocksState.value
    if (blocks.isEmpty()) return

    val isDark = color.luminance() > 0.5f
    val bodySize = (16f * fontScale).sp
    val bodyLineHeight = (16f * 1.58f * fontScale).sp
    val bodyLetterSpacing = 0.2.sp
    val inlineCodeBg = muted.copy(alpha = 0.16f)

    Column(Modifier.fillMaxWidth()) {
        blocks.forEachIndexed { idx, block ->
            key(idx, block) {
            val isFirst = idx == 0
            val isLast = idx == blocks.lastIndex
            when (block) {
                is MdBlock.WebView -> {
                    if (webviewEnabled) {
                        InlineWebViewBlock(
                            html = block.html,
                            heightDp = block.heightDp,
                            title = block.title,
                            color = color,
                            muted = muted,
                            accent = accent,
                            onCopy = { onCopy(block.html) },
                        )
                    } else {
                        InlineCard(Modifier.padding(top = 6.dp, bottom = 8.dp)) {
                            InlineCardHeader(title = "可视化图表", showDivider = false)
                            CouiText(
                                text = "可视化图表生成中…",
                                kind = CouiTextKind.ItemSummary,
                                color = CouiTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(
                                    horizontal = CouiPageDefaults.rowPadding,
                                    vertical = 12.dp,
                                ),
                            )
                        }
                    }
                }

                is MdBlock.UiCards -> AiCardList(block.cards, onCopy)
                is MdBlock.UiPending -> AiPendingPlaceholder(final = webviewEnabled)
                is MdBlock.UiCardError -> AiCardParseErrorCard(block.message, block.raw, onCopy)

                is MdBlock.Callout -> {
                    val fence = buildString {
                        append("```callout\n").append(block.title)
                        if (block.tag.isNotEmpty()) append("\n@").append(block.tag)
                        if (block.note.isNotEmpty()) append("\n").append(block.note)
                        append("\n```")
                    }
                    InlineCard(
                        Modifier.padding(top = if (isFirst) 2.dp else 6.dp, bottom = if (isLast) 2.dp else 8.dp),
                    ) {
                        InlineCardHeader(
                            title = "结论",
                            actions = {
                                MdCardHeaderActions(
                                    mdText = fence,
                                    title = block.title.ifBlank { "结论" },
                                    extra = listOf("复制" to { onCopy(fence) }),
                                )
                            },
                        )
                        Column(
                            Modifier.padding(
                                horizontal = CouiPageDefaults.rowPadding,
                                vertical = CouiPageDefaults.contentPadding + 4.dp,
                            ),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (block.tag.isNotEmpty()) {
                                val tone = toneColor(calloutTone(block))
                                Box(
                                    Modifier
                                        .clip(CouiShape(50.dp, 3f))
                                        .background(tone.copy(alpha = 0.12f))
                                        .padding(horizontal = 10.dp, vertical = 3.dp),
                                ) {
                                    CouiText(text = block.tag, kind = CouiTextKind.GroupFooter, color = tone)
                                }
                            }
                            Text(
                                text = block.title,
                                color = color,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = (21f * fontScale).sp,
                                lineHeight = (29f * fontScale).sp,
                            )
                            if (block.note.isNotEmpty()) {
                                CouiText(
                                    text = block.note,
                                    kind = CouiTextKind.ItemSummary,
                                    color = CouiTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }

                is MdBlock.Compare -> {
                    InlineCard(
                        Modifier.padding(top = if (isFirst) 2.dp else 6.dp, bottom = if (isLast) 2.dp else 8.dp),
                    ) {
                        InlineCardHeader(
                            title = block.title.ifBlank { "对比" },
                            actions = {
                                val fence = buildString {
                                    append("```compare")
                                    if (block.title.isNotBlank()) append(" ").append(block.title)
                                    append("\n")
                                    block.items.forEach { it2 ->
                                        append(listOf(it2.name, it2.summary, it2.tag, it2.tone).joinToString(" | ")).append("\n")
                                    }
                                    append("```")
                                }
                                MdCardHeaderActions(
                                    mdText = fence,
                                    title = block.title.ifBlank { "对比" },
                                    extra = listOf("复制" to {
                                        onCopy(block.items.joinToString("\n") { ci -> listOf(ci.name, ci.summary, ci.tag).filter { s -> s.isNotBlank() }.joinToString(" | ") })
                                    }),
                                )
                            },
                        )
                        block.items.forEachIndexed { i, it ->
                            if (i > 0) Divider()
                            val tone = toneColor(it.tone)
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        horizontal = CouiPageDefaults.rowPadding,
                                        vertical = CouiPageDefaults.contentPadding,
                                    ),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    Modifier
                                        .width(4.dp)
                                        .height(34.dp)
                                        .clip(CouiShape(2.dp, 3f))
                                        .background(tone),
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        CouiText(
                                            text = it.name,
                                            kind = CouiTextKind.ItemTitle,
                                            color = color,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        if (it.tag.isNotEmpty()) {
                                            Spacer(Modifier.width(8.dp))
                                            Box(
                                                Modifier
                                                    .widthIn(max = 120.dp)
                                                    .clip(CouiShape(50.dp, 3f))
                                                    .background(tone.copy(alpha = 0.12f))
                                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                                            ) {
                                                CouiText(
                                                    text = it.tag.take(10),
                                                    kind = CouiTextKind.GroupFooter,
                                                    color = tone,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                    }
                                    if (it.summary.isNotEmpty()) {
                                        CouiText(
                                            text = it.summary,
                                            kind = CouiTextKind.ItemSummary,
                                            color = CouiTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                is MdBlock.Sources -> {
                    InlineCard(
                        Modifier.padding(top = if (isFirst) 2.dp else 6.dp, bottom = if (isLast) 2.dp else 8.dp),
                    ) {
                        InlineCardHeader(
                            title = "来源",
                            actions = {
                                val fence = buildString {
                                    append("```sources\n")
                                    block.items.forEach { s ->
                                        append(listOf(s.title, s.host, s.url).joinToString(" | ")).append("\n")
                                    }
                                    append("```")
                                }
                                MdCardHeaderActions(
                                    mdText = fence,
                                    title = "来源",
                                    extra = listOf("复制" to {
                                        onCopy(block.items.joinToString("\n") { s2 -> listOf(s2.title, s2.url).filter { it.isNotBlank() }.joinToString(" ") })
                                    }),
                                )
                            },
                        )
                        block.items.forEachIndexed { i, it ->
                            if (i > 0) Divider()
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        horizontal = CouiPageDefaults.rowPadding,
                                        vertical = CouiPageDefaults.contentPadding - 2.dp,
                                    ),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                CouiText(
                                    text = "${i + 1}",
                                    kind = CouiTextKind.ItemValue,
                                    color = CouiTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    CouiText(
                                        text = it.title,
                                        kind = CouiTextKind.ItemSummary,
                                        color = color,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (it.host.isNotEmpty()) {
                                        CouiText(
                                            text = it.host,
                                            kind = CouiTextKind.GroupFooter,
                                            color = CouiTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                is MdBlock.Code -> {
                    val scroll = rememberScrollState()
                    val allLines = remember(block.body) { block.body.lines() }
                    val isLong = allLines.size > 15
                    var expanded by remember(block.body) { androidx.compose.runtime.mutableStateOf(!isLong) }
                    val shownBody = remember(block.body, expanded) {
                        if (expanded || !isLong) block.body else allLines.take(12).joinToString("\n")
                    }
                    InlineCard(
                        Modifier.padding(top = if (isFirst) 2.dp else 6.dp, bottom = if (isLast) 2.dp else 8.dp),
                    ) {
                        InlineCardHeader(
                            title = block.lang.ifEmpty { "code" } + if (isLong) " · ${allLines.size} 行" else "",
                            actions = {
                                if (isLong) {
                                    InlineCardButton(text = if (expanded) "收起" else "展开") { expanded = !expanded }
                                }
                                InlineCardButton(text = "复制") { onCopy(block.body) }
                            },
                        )
                        val codeFontSize = (AppPrefs.codeFontSp * fontScale).sp
                        val codeLineHeight = (AppPrefs.codeFontSp * 1.54f * fontScale).sp
                        val lineCount = remember(shownBody) { shownBody.count { it == '\n' } + 1 }
                        val lineNumbers = remember(lineCount) { (1..lineCount).joinToString("\n") }
                        val highlighted = remember(shownBody, block.lang, isDark) {
                            highlightCode(shownBody, block.lang, isDark)
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Min),
                        ) {
                            Text(
                                text = lineNumbers,
                                color = muted.copy(alpha = 0.5f),
                                fontFamily = FontFamily.Monospace,
                                fontSize = codeFontSize,
                                lineHeight = codeLineHeight,
                                textAlign = TextAlign.End,
                                modifier = Modifier
                                    .background(color.copy(alpha = 0.03f))
                                    .padding(start = 10.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
                            )
                            Box(
                                Modifier
                                    .width(0.5.dp)
                                    .fillMaxHeight()
                                    .background(muted.copy(alpha = 0.14f)),
                            )
                            Text(
                                text = highlighted,
                                color = color,
                                fontFamily = FontFamily.Monospace,
                                fontSize = codeFontSize,
                                lineHeight = codeLineHeight,
                                softWrap = false,
                                modifier = Modifier
                                    .weight(1f)
                                    .horizontalScroll(scroll)
                                    .padding(horizontal = 12.dp, vertical = 12.dp),
                            )
                        }
                        if (isLong && !expanded) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                InlineCardButton(text = "展开全部 ${allLines.size} 行") { expanded = true }
                            }
                        }
                    }
                }

                is MdBlock.Heading -> {
                    val headingSize = when (block.level) {
                        1 -> (20f * fontScale).sp
                        2 -> (18f * fontScale).sp
                        3 -> (16.5f * fontScale).sp
                        else -> (15.5f * fontScale).sp
                    }
                    val headingLineHeight = when (block.level) {
                        1 -> (27f * fontScale).sp
                        2 -> (25f * fontScale).sp
                        3 -> (23f * fontScale).sp
                        else -> (22f * fontScale).sp
                    }
                    Text(
                        text = remember(block.text, inlineCodeBg, accent) { inlineMarkdown(block.text, inlineCodeBg, accent) },
                        color = color,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = headingSize,
                        lineHeight = headingLineHeight,
                        letterSpacing = 0.15.sp,
                        modifier = Modifier.padding(
                            top = if (isFirst) 2.dp else 12.dp,
                            bottom = 4.dp,
                        ),
                    )
                }

                is MdBlock.Bullet -> Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 4.dp, top = 2.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Box(
                        modifier = Modifier
                            .width(16.dp)
                            .padding(top = (9.5f * fontScale).dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(5.dp)
                                .clip(CircleShape)
                                .background(accent.copy(alpha = 0.85f)),
                        )
                    }
                    Text(
                        text = remember(block.text, inlineCodeBg, accent) { inlineMarkdown(block.text, inlineCodeBg, accent) },
                        color = color,
                        fontWeight = FontWeight.Normal,
                        fontSize = bodySize,
                        lineHeight = bodyLineHeight,
                        letterSpacing = bodyLetterSpacing,
                        modifier = Modifier.weight(1f),
                    )
                }

                is MdBlock.Task -> Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 2.dp, top = 3.dp, bottom = 3.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    val boxShape = RoundedCornerShape(4.dp)
                    Box(
                        modifier = Modifier
                            .padding(top = (4.dp * fontScale))
                            .size(16.dp)
                            .clip(boxShape)
                            .then(
                                if (block.checked) {
                                    Modifier.background(accent)
                                } else {
                                    Modifier.border(1.5.dp, muted.copy(alpha = 0.65f), boxShape)
                                },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (block.checked) {
                            Text(
                                text = "✓",
                                color = Color.White,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                lineHeight = 11.sp,
                            )
                        }
                    }
                    Spacer(Modifier.width(9.dp))
                    Text(
                        text = remember(block.text, inlineCodeBg, accent) { inlineMarkdown(block.text, inlineCodeBg, accent) },
                        color = if (block.checked) muted else color,
                        fontWeight = FontWeight.Normal,
                        fontSize = bodySize,
                        lineHeight = bodyLineHeight,
                        letterSpacing = bodyLetterSpacing,
                        textDecoration = if (block.checked) TextDecoration.LineThrough else null,
                        modifier = Modifier.weight(1f),
                    )
                }

                is MdBlock.Ordered -> Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 4.dp, top = 2.dp, bottom = 2.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Text(
                        text = "${block.index}.",
                        color = accent,
                        fontWeight = FontWeight.Medium,
                        fontSize = bodySize,
                        lineHeight = bodyLineHeight,
                        modifier = Modifier.widthIn(min = 24.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = remember(block.text, inlineCodeBg, accent) { inlineMarkdown(block.text, inlineCodeBg, accent) },
                        color = color,
                        fontWeight = FontWeight.Normal,
                        fontSize = bodySize,
                        lineHeight = bodyLineHeight,
                        letterSpacing = bodyLetterSpacing,
                        modifier = Modifier.weight(1f),
                    )
                }

                is MdBlock.Quote -> {
                    InlineCard(
                        Modifier.padding(top = if (isFirst) 2.dp else 6.dp, bottom = if (isLast) 2.dp else 8.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Min)
                                .padding(
                                    horizontal = CouiPageDefaults.rowPadding,
                                    vertical = CouiPageDefaults.contentPadding,
                                ),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .fillMaxHeight()
                                    .clip(CouiShape(2.dp, 3f))
                                    .background(
                                        Brush.verticalGradient(
                                            listOf(accent, accent.copy(alpha = 0.35f)),
                                        ),
                                    ),
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = remember(block.text, inlineCodeBg, accent) { inlineMarkdown(block.text, inlineCodeBg, accent) },
                                color = muted,
                                fontWeight = FontWeight.Normal,
                                fontSize = (14.5f * fontScale).sp,
                                lineHeight = bodyLineHeight,
                                letterSpacing = bodyLetterSpacing,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                is MdBlock.Table -> {
                    val colCount = maxOf(block.header.size, block.rows.maxOfOrNull { it.size } ?: 0).coerceAtLeast(1)
                    // 每列自然宽度单位：按最长内容估算（CJK 计 2、其他计 1，1 单位≈7.2dp；去掉 markdown 标记）
                    val colUnits = remember(block) {
                        fun units(raw: String): Float {
                            val s = raw.replace(mdLinkStripRe, "$1")
                                .replace("**", "").replace("__", "").replace("`", "")
                            var w = 0f
                            var i = 0
                            while (i < s.length) {
                                val cp = s.codePointAt(i)
                                w += if (cp > 0x2E7F) 2f else 1f
                                i += Character.charCount(cp)
                            }
                            return w
                        }
                        List(colCount) { ci ->
                            var mx = units(block.header.getOrNull(ci).orEmpty())
                            for (row in block.rows) {
                                val u = units(row.getOrNull(ci).orEmpty())
                                if (u > mx) mx = u
                            }
                            mx
                        }
                    }
                    // 数值列（含金额/百分比/千分位）右对齐
                    val numericCols = remember(block) {
                        val numRe = numericCellRe
                        List(colCount) { ci ->
                            val cells = block.rows.mapNotNull { it.getOrNull(ci)?.trim() }.filter { it.isNotEmpty() }
                            cells.isNotEmpty() && cells.all { it == "-" || it == "—" || numRe.matches(it) }
                        }
                    }
                    val tableFence = buildString {
                        append("| ").append(block.header.joinToString(" | ")).append(" |\n")
                        append("| ").append(block.header.joinToString(" | ") { "---" }).append(" |\n")
                        block.rows.forEach { r -> append("| ").append(r.joinToString(" | ")).append(" |\n") }
                    }
                    InlineCard(
                        Modifier.padding(top = if (isFirst) 2.dp else 6.dp, bottom = if (isLast) 2.dp else 8.dp),
                    ) {
                        InlineCardHeader(
                            title = "表格",
                            actions = {
                                MdCardHeaderActions(
                                    mdText = tableFence,
                                    title = "表格",
                                    extra = listOf("复制" to { onCopy(tableFence) }),
                                )
                            },
                        )
                        BoxWithConstraints(Modifier.fillMaxWidth()) {
                            val natural = colUnits.map { (it * 7.2f + 6f).coerceIn(46f, 300f) }
                            // 每列外宽 = 内容自然宽 + 两侧各 8dp；列间竖线 1dp；外层 Row 左右各 8dp（合计左右 16dp = rowPadding）
                            val needed = natural.fold(0f) { a, w -> a + w } + colCount * 16f + (colCount - 1) * 1f + 16f
                            val scrollable = needed > maxWidth.value + 6f
                            val tableModifier = if (scrollable) Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()) else Modifier.fillMaxWidth()
                            val contentWidth = if (scrollable) needed.dp else maxWidth
                            val lineColor = CouiTheme.colorScheme.outlineVariant
                            // 单元格：带左右 8dp 内距、表头 9dp / 数据行 8dp 上下内距；竖线在 Row 内 fillMaxHeight 贯穿整行
                            val cell: @Composable RowScope.(String, Int, Boolean) -> Unit = { text, ci, isHeader ->
                                Text(
                                    text = remember(text, inlineCodeBg, accent) { inlineMarkdown(text, inlineCodeBg, accent) },
                                    color = color,
                                    fontSize = (13.5f * fontScale).sp,
                                    lineHeight = (20f * fontScale).sp,
                                    fontWeight = if (isHeader) FontWeight.SemiBold else FontWeight.Normal,
                                    textAlign = if (numericCols.getOrElse(ci) { false }) TextAlign.End else TextAlign.Start,
                                    modifier = (if (scrollable) Modifier.width(natural.getOrElse(ci) { 46f }.dp)
                                        else Modifier.weight(natural.getOrElse(ci) { 46f }))
                                        .padding(horizontal = 8.dp, vertical = if (isHeader) 9.dp else 8.dp),
                                )
                            }
                            Box(tableModifier) {
                                Column(Modifier.width(contentWidth)) {
                                    // 表头行
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .height(IntrinsicSize.Min)
                                            .padding(horizontal = 8.dp),
                                    ) {
                                        for (ci in 0 until colCount) {
                                            if (ci > 0) {
                                                Box(
                                                    Modifier
                                                        .width(1.dp)
                                                        .fillMaxHeight()
                                                        .background(lineColor),
                                                )
                                            }
                                            cell(block.header.getOrNull(ci).orEmpty(), ci, true)
                                        }
                                    }
                                    // 数据行：行间 COUI Divider + 列间竖线
                                    block.rows.forEach { row ->
                                        Divider()
                                        Row(
                                            Modifier
                                                .fillMaxWidth()
                                                .height(IntrinsicSize.Min)
                                                .padding(horizontal = 8.dp),
                                        ) {
                                            for (ci in 0 until colCount) {
                                                if (ci > 0) {
                                                    Box(
                                                        Modifier
                                                            .width(1.dp)
                                                            .fillMaxHeight()
                                                            .background(lineColor),
                                                    )
                                                }
                                                cell(row.getOrNull(ci).orEmpty(), ci, false)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                is MdBlock.Math -> MathBlockCard(
                    body = block.body,
                    color = color,
                    accent = accent,
                    isDark = isDark,
                    fontScale = fontScale,
                    isFirst = isFirst,
                    isLast = isLast,
                    onCopy = onCopy,
                )

                is MdBlock.Rule -> Divider(
                    modifier = Modifier.padding(top = 6.dp, bottom = 6.dp),
                    startIndent = 0.dp,
                    endIndent = 0.dp,
                )

                is MdBlock.Paragraph -> Text(
                    text = remember(block.text, inlineCodeBg, accent) { inlineMarkdown(block.text, inlineCodeBg, accent) },
                    color = color,
                    fontWeight = FontWeight.Normal,
                    fontSize = bodySize,
                    lineHeight = bodyLineHeight,
                    letterSpacing = bodyLetterSpacing,
                    modifier = Modifier.padding(bottom = if (isLast) 0.dp else 8.dp),
                )
            }
            }
        }
    }
}
