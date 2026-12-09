package com.agyapp.client

import android.util.LruCache

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import kotlinx.coroutines.delay
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 一个够用的 Markdown：围栏代码块、标题、无序/有序列表、引用、表格、段落。
 * 行内：**粗体**、`代码`、[链接](url)（按强调色显示，不可点）。
 */
sealed interface MdBlock {
    data class Paragraph(val text: String) : MdBlock
    data class Heading(val text: String, val level: Int = 2) : MdBlock
    data class Code(val lang: String, val body: String) : MdBlock
    data class Bullet(val text: String) : MdBlock
    data class Task(val checked: Boolean, val text: String) : MdBlock
    data class Ordered(val index: String, val text: String) : MdBlock
    data class Quote(val text: String) : MdBlock
    data class Table(val header: List<String>, val rows: List<List<String>>) : MdBlock
    data class Math(val body: String) : MdBlock
}

private val orderedRe = Regex("""^(\d{1,3})\.\s+(.*)$""")
private val taskRe = Regex("""^[-*]\s+\[([ xX])\]\s+(.*)$""")

private val mdBlocksCache = LruCache<String, List<MdBlock>>(64)
private val inlineMdCache = LruCache<String, AnnotatedString>(256)
private val highlightCodeCache = LruCache<String, AnnotatedString>(128)

fun parseMarkdown(src: String): List<MdBlock> {
    mdBlocksCache.get(src)?.let { return it }
    val parsed = parseMarkdownUncached(src)
    if (src.length <= 24_000) mdBlocksCache.put(src, parsed)
    return parsed
}

private fun parseMarkdownUncached(src: String): List<MdBlock> {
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

    fun cells(line: String): List<String> =
        line.trim().trim('|').split('|').map { it.trim() }

    fun isTableRow(line: String) = line.trim().startsWith("|") && line.count { it == '|' } >= 2
    fun isTableSep(line: String) = isTableRow(line) && line.replace(Regex("""[\s|:\-]"""), "").isEmpty()

    while (i < lines.size) {
        val line = lines[i]
        when {
            line.trim().startsWith("\$\$") && line.trim() != "\$\$" -> {
                flushPara()
                val body = StringBuilder(line.trim().removePrefix("\$\$"))
                i++
                while (i < lines.size && !lines[i].contains("\$\$")) {
                    body.append('\n').append(lines[i]); i++
                }
                if (i < lines.size) body.append('\n').append(lines[i].substringBefore("\$\$"))
                blocks.add(MdBlock.Math(body.toString().trim()))
            }

            line.trimStart().startsWith("```") -> {
                flushPara()
                val lang = line.trim().removePrefix("```").trim()
                val body = StringBuilder()
                i++
                while (i < lines.size && !lines[i].trimStart().startsWith("```")) {
                    body.append(lines[i]).append('\n'); i++
                }
                blocks.add(MdBlock.Code(lang, body.toString().trimEnd()))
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

            line.trimStart().startsWith("> ") -> {
                flushPara()
                blocks.add(MdBlock.Quote(line.trimStart().removePrefix("> ").trim()))
            }

            line.trimStart().startsWith("#") -> {
                flushPara()
                val trimmed = line.trimStart()
                val level = trimmed.takeWhile { it == '#' }.length.coerceIn(1, 4)
                blocks.add(MdBlock.Heading(trimmed.trimStart('#').trim(), level))
            }

            taskRe.matches(line.trimStart()) -> {
                flushPara()
                val m = taskRe.find(line.trimStart())!!
                blocks.add(MdBlock.Task(m.groupValues[1].equals("x", ignoreCase = true), m.groupValues[2].trim()))
            }

            line.trimStart().startsWith("- ") || line.trimStart().startsWith("* ") -> {
                flushPara()
                blocks.add(MdBlock.Bullet(line.trimStart().removePrefix("- ").removePrefix("* ").trim()))
            }

            orderedRe.matches(line.trimStart()) -> {
                flushPara()
                val m = orderedRe.find(line.trimStart())!!
                blocks.add(MdBlock.Ordered(m.groupValues[1], m.groupValues[2]))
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

private val urlRe = Regex("""https?://[^\s。，、）)】」"']+""")

private val supMap = mapOf(
    '0' to '⁰', '1' to '¹', '2' to '²', '3' to '³', '4' to '⁴', '5' to '⁵', '6' to '⁶', '7' to '⁷', '8' to '⁸', '9' to '⁹',
    'n' to 'ⁿ', 'i' to 'ⁱ', '+' to '⁺', '-' to '⁻', '=' to '⁼', '(' to '⁽', ')' to '⁾',
)
private val subMap = mapOf(
    '0' to '₀', '1' to '₁', '2' to '₂', '3' to '₃', '4' to '₄', '5' to '₅', '6' to '₆', '7' to '₇', '8' to '₈', '9' to '₉',
    'n' to 'ₙ', 'i' to 'ᵢ', '+' to '₊', '-' to '₋', '=' to '₌', '(' to '₍', ')' to '₎',
)

/** 极简 LaTeX → 文本近似：只处理分数、上下标与常见符号，不做真排版。 */
fun latexLite(src: String): String {
    var s = src
    s = Regex("""\\frac\{([^{}]*)\}\{([^{}]*)\}""").replace(s) { "(${it.groupValues[1]})/(${it.groupValues[2]})" }
    s = Regex("""\\sqrt\{([^{}]*)\}""").replace(s) { "√(${it.groupValues[1]})" }
    val symbols = mapOf(
        "\\times" to "×", "\\cdot" to "·", "\\div" to "÷", "\\pm" to "±",
        "\\le" to "≤", "\\leq" to "≤", "\\ge" to "≥", "\\geq" to "≥", "\\neq" to "≠",
        "\\approx" to "≈", "\\infty" to "∞", "\\pi" to "π", "\\alpha" to "α",
        "\\beta" to "β", "\\theta" to "θ", "\\lambda" to "λ", "\\mu" to "μ",
        "\\sigma" to "σ", "\\Delta" to "Δ", "\\sum" to "∑", "\\int" to "∫",
    )
    symbols.forEach { (k, v) -> s = s.replace(k, v) }
    s = Regex("""\^\{([^{}]*)\}""").replace(s) { r -> r.groupValues[1].map { supMap[it] ?: it }.joinToString("") }
    s = Regex("""\^([0-9n])""").replace(s) { r -> r.groupValues[1].map { supMap[it] ?: it }.joinToString("") }
    s = Regex("""_\{([^{}]*)\}""").replace(s) { r -> r.groupValues[1].map { subMap[it] ?: it }.joinToString("") }
    s = Regex("""_([0-9n])""").replace(s) { r -> r.groupValues[1].map { subMap[it] ?: it }.joinToString("") }
    return s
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
            text.startsWith("**", i) -> {
                val end = text.indexOf("**", i + 2)
                if (end > i + 2) {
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
                    withLink(
                        LinkAnnotation.Url(
                            url,
                            TextLinkStyles(SpanStyle(color = link, textDecoration = TextDecoration.Underline)),
                        ),
                    ) {
                        append(text.substring(i + 1, close))
                    }
                    i = end + 1
                } else { append(text[i]); i++ }
            }

            else -> { append(text[i]); i++ }
        }
    }
}

private val codeKeywords = setOf(
    "fun", "val", "var", "class", "object", "interface", "enum", "data", "sealed",
    "override", "private", "public", "protected", "internal", "companion", "suspend",
    "if", "else", "when", "switch", "case", "default", "for", "while", "do",
    "break", "continue", "return", "import", "package", "from", "as", "in", "is",
    "try", "catch", "finally", "throw", "def", "lambda", "pass", "with", "yield",
    "None", "True", "False", "true", "false", "null", "nil", "undefined",
    "const", "let", "function", "async", "await", "export", "new", "this", "super",
    "static", "void", "int", "long", "float", "double", "boolean", "string",
    "struct", "impl", "fn", "mut", "pub", "use", "mod", "match", "type",
    "go", "defer", "chan", "select", "echo", "fi", "then", "elif", "done", "esac",
)

fun highlightCode(code: String, lang: String, isDark: Boolean): AnnotatedString {
    val key = "${isDark}_${lang}_$code"
    highlightCodeCache.get(key)?.let { return it }
    val built = highlightCodeUncached(code, lang, isDark)
    if (code.length <= 12_000) highlightCodeCache.put(key, built)
    return built
}

private fun highlightCodeUncached(code: String, lang: String, isDark: Boolean): AnnotatedString = buildAnnotatedString {
    val kwColor = if (isDark) ThemeTokens.CodeKeywordDark else ThemeTokens.CodeKeywordLight
    val strColor = if (isDark) ThemeTokens.CodeStringDark else ThemeTokens.CodeStringLight
    val cmtColor = if (isDark) ThemeTokens.CodeCommentDark else ThemeTokens.CodeCommentLight
    val numColor = if (isDark) ThemeTokens.CodeNumberDark else ThemeTokens.CodeNumberLight

    val kwStyle = SpanStyle(color = kwColor, fontWeight = FontWeight.Medium)
    val strStyle = SpanStyle(color = strColor)
    val cmtStyle = SpanStyle(color = cmtColor, fontStyle = FontStyle.Italic)
    val numStyle = SpanStyle(color = numColor)

    val n = code.length
    var i = 0
    while (i < n) {
        val c = code[i]
        when {
            // // 单行注释
            c == '/' && i + 1 < n && code[i + 1] == '/' -> {
                val end = code.indexOf('\n', i).let { if (it < 0) n else it }
                withStyle(cmtStyle) { append(code.substring(i, end)) }
                i = end
            }

            // /* 多行注释 */
            c == '/' && i + 1 < n && code[i + 1] == '*' -> {
                val end = code.indexOf("*/", i + 2).let { if (it < 0) n else it + 2 }
                withStyle(cmtStyle) { append(code.substring(i, end)) }
                i = end
            }

            // # 单行注释
            c == '#' -> {
                val end = code.indexOf('\n', i).let { if (it < 0) n else it }
                withStyle(cmtStyle) { append(code.substring(i, end)) }
                i = end
            }

            // 字符串字面量 "..." 或 '...'
            c == '"' || c == '\'' -> {
                val quote = c
                var j = i + 1
                while (j < n && code[j] != '\n') {
                    if (code[j] == '\\' && j + 1 < n) {
                        j += 2
                    } else if (code[j] == quote) {
                        j++
                        break
                    } else {
                        j++
                    }
                }
                withStyle(strStyle) { append(code.substring(i, j)) }
                i = j
            }

            // 数字字面量
            c.isDigit() && (i == 0 || (!code[i - 1].isLetterOrDigit() && code[i - 1] != '_')) -> {
                var j = i + 1
                while (j < n && (code[j].isLetterOrDigit() || code[j] == '.' || code[j] == '_')) j++
                withStyle(numStyle) { append(code.substring(i, j)) }
                i = j
            }

            // 标识符 / 关键字
            c.isLetter() || c == '_' -> {
                var j = i + 1
                while (j < n && (code[j].isLetterOrDigit() || code[j] == '_')) j++
                val word = code.substring(i, j)
                if (word in codeKeywords) {
                    withStyle(kwStyle) { append(word) }
                } else {
                    append(word)
                }
                i = j
            }

            else -> {
                append(c)
                i++
            }
        }
    }
}

/** 超过这个字符数就认为"流式解析有成本"，开始降频采样。 */
private const val STREAM_PARSE_HEAVY_CHARS = 4000

/** 长文本流式渲染的采样间隔。 */
private const val STREAM_PARSE_SAMPLE_MS = 140L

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
private fun rememberStreamStableText(text: String): String {
    val latest = rememberUpdatedState(text)
    var stable by remember { mutableStateOf(text) }
    LaunchedEffect(text) {
        if (!text.startsWith(stable)) stable = text
    }
    if (text.length > STREAM_PARSE_HEAVY_CHARS) {
        LaunchedEffect(Unit) {
            while (true) {
                delay(STREAM_PARSE_SAMPLE_MS)
                val t = latest.value
                if (t != stable) stable = t
            }
        }
    }
    return stable
}

@Composable
fun MarkdownBody(
    text: String,
    color: Color,
    muted: Color,
    accent: Color,
    fontScale: Float = 1.0f,
    onCopy: (String) -> Unit = {},
) {
    val renderText = rememberStreamStableText(text)
    val blocks = remember(renderText) { parseMarkdown(renderText) }
    if (blocks.isEmpty()) return

    val isDark = color.luminance() > 0.5f
    val bodySize = (16f * fontScale).sp
    val bodyLineHeight = (16f * 1.58f * fontScale).sp
    val bodyLetterSpacing = 0.2.sp
    val inlineCodeBg = muted.copy(alpha = 0.16f)

    Column(Modifier.fillMaxWidth()) {
        blocks.forEachIndexed { idx, block ->
            val isFirst = idx == 0
            val isLast = idx == blocks.lastIndex
            when (block) {
                is MdBlock.Code -> {
                    val scroll = rememberScrollState()
                    val codeShape = RoundedCornerShape(12.dp)
                    val allLines = remember(block.body) { block.body.lines() }
                    val isLong = allLines.size > 15
                    var expanded by remember(block.body) { androidx.compose.runtime.mutableStateOf(!isLong) }
                    val shownBody = remember(block.body, expanded) {
                        if (expanded || !isLong) block.body else allLines.take(12).joinToString("\n")
                    }
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = if (isFirst) 2.dp else 6.dp, bottom = if (isLast) 2.dp else 8.dp)
                            .clip(codeShape)
                            .background(color.copy(alpha = 0.055f))
                            .border(1.dp, muted.copy(alpha = 0.22f), codeShape),
                    ) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .background(color.copy(alpha = 0.045f))
                                .padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = block.lang.ifEmpty { "code" } + if (isLong) " · ${allLines.size}行" else "",
                                color = muted,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                fontFamily = FontFamily.Monospace,
                            )
                            Spacer(Modifier.weight(1f))
                            if (isLong) {
                                Box(
                                    modifier = Modifier
                                        .padding(end = 6.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(muted.copy(alpha = 0.14f))
                                        .clickable { expanded = !expanded }
                                        .padding(horizontal = 9.dp, vertical = 3.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = if (expanded) "收起" else "展开",
                                        color = muted,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(accent.copy(alpha = 0.12f))
                                    .clickable { onCopy(block.body) }
                                    .padding(horizontal = 10.dp, vertical = 3.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "复制",
                                    color = accent,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(0.5.dp)
                                .background(muted.copy(alpha = 0.18f)),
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
                                    .background(color.copy(alpha = 0.04f))
                                    .clickable { expanded = true }
                                    .padding(vertical = 7.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = "展开全部 ${allLines.size} 行",
                                    color = accent,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Medium,
                                )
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
                        text = inlineMarkdown(block.text, inlineCodeBg, accent),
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
                        text = inlineMarkdown(block.text, inlineCodeBg, accent),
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
                        text = inlineMarkdown(block.text, inlineCodeBg, accent),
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
                        text = inlineMarkdown(block.text, inlineCodeBg, accent),
                        color = color,
                        fontWeight = FontWeight.Normal,
                        fontSize = bodySize,
                        lineHeight = bodyLineHeight,
                        letterSpacing = bodyLetterSpacing,
                        modifier = Modifier.weight(1f),
                    )
                }

                is MdBlock.Quote -> {
                    val quoteShape = RoundedCornerShape(10.dp)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = if (isFirst) 2.dp else 6.dp, bottom = if (isLast) 2.dp else 8.dp)
                            .clip(quoteShape)
                            .background(accent.copy(alpha = if (isDark) 0.08f else 0.055f))
                            .border(0.5.dp, accent.copy(alpha = 0.14f), quoteShape),
                    ) {
                        Text(
                            text = "“",
                            color = accent.copy(alpha = if (isDark) 0.16f else 0.12f),
                            fontSize = 36.sp,
                            lineHeight = 36.sp,
                            fontFamily = FontFamily.Serif,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(end = 10.dp, top = 2.dp),
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Min)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(
                                        Brush.verticalGradient(
                                            listOf(accent, accent.copy(alpha = 0.35f)),
                                        ),
                                    ),
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = inlineMarkdown(block.text, inlineCodeBg, accent),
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
                    val tableShape = RoundedCornerShape(12.dp)
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = if (isFirst) 2.dp else 6.dp, bottom = if (isLast) 2.dp else 8.dp)
                            .clip(tableShape)
                            .border(1.dp, muted.copy(alpha = 0.25f), tableShape),
                    ) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .background(accent.copy(alpha = 0.08f))
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                        ) {
                            block.header.forEachIndexed { colIdx, h ->
                                if (colIdx > 0) Spacer(Modifier.width(8.dp))
                                Text(
                                    text = inlineMarkdown(h, inlineCodeBg, accent),
                                    color = color,
                                    fontSize = (13.5f * fontScale).sp,
                                    lineHeight = (20f * fontScale).sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                        block.rows.forEach { row ->
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(0.5.dp)
                                    .background(muted.copy(alpha = 0.18f)),
                            )
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                            ) {
                                row.forEachIndexed { colIdx, c ->
                                    if (colIdx > 0) Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = inlineMarkdown(c, inlineCodeBg, accent),
                                        color = color,
                                        fontWeight = FontWeight.Normal,
                                        fontSize = (13.5f * fontScale).sp,
                                        lineHeight = (20f * fontScale).sp,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                }

                is MdBlock.Math -> Text(
                    text = latexLite(block.body),
                    color = color,
                    fontFamily = FontFamily.Serif,
                    fontSize = (16f * fontScale).sp,
                    lineHeight = (26f * fontScale).sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                )

                is MdBlock.Paragraph -> Text(
                    text = inlineMarkdown(block.text, inlineCodeBg, accent),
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
