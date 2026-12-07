package com.agyapp.client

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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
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
    data class Ordered(val index: String, val text: String) : MdBlock
    data class Quote(val text: String) : MdBlock
    data class Table(val header: List<String>, val rows: List<List<String>>) : MdBlock
    data class Math(val body: String) : MdBlock
}

private val orderedRe = Regex("""^(\d{1,3})\.\s+(.*)$""")

fun parseMarkdown(src: String): List<MdBlock> {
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

fun inlineMarkdown(text: String, codeBg: Color, link: Color): AnnotatedString = buildAnnotatedString {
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
                if (end > i) {
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(text.substring(i + 2, end)) }
                    i = end + 2
                } else { append(text[i]); i++ }
            }

            text[i] == '`' -> {
                val end = text.indexOf('`', i + 1)
                if (end > i) {
                    withStyle(SpanStyle(fontFamily = FontFamily.Monospace, background = codeBg)) {
                        append(text.substring(i + 1, end))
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

@Composable
fun MarkdownBody(
    text: String,
    color: Color,
    muted: Color,
    accent: Color,
    fontScale: Float = 1.0f,
    onCopy: (String) -> Unit = {},
) {
    val blocks = remember(text) { parseMarkdown(text) }
    if (blocks.isEmpty()) return

    val bodySize = (15.5f * fontScale).sp
    val bodyLineHeight = (24.5f * fontScale).sp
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
                                text = block.lang.ifEmpty { "code" },
                                color = muted,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                fontFamily = FontFamily.Monospace,
                            )
                            Spacer(Modifier.weight(1f))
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
                        Text(
                            text = block.body,
                            color = color,
                            fontFamily = FontFamily.Monospace,
                            fontSize = (12.5f * fontScale).sp,
                            lineHeight = (19.5f * fontScale).sp,
                            softWrap = false,
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(scroll)
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                        )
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
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = if (isFirst) 2.dp else 6.dp, bottom = if (isLast) 2.dp else 8.dp)
                            .clip(quoteShape)
                            .background(color.copy(alpha = 0.045f))
                            .height(IntrinsicSize.Min)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Box(
                            modifier = Modifier
                                .width(3.dp)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(2.dp))
                                .background(accent),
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
