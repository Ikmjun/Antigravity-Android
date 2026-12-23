package com.agyapp.client

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text as M3Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.FileOutputStream
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.itos.coui.layout.CouiPageDefaults
import com.itos.coui.layout.Divider
import com.itos.coui.shape.CouiShape
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text as CouiText
import com.itos.coui.theme.CouiColor
import com.itos.coui.theme.CouiTheme
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/** AI 卡片白名单类型（20 核心 + 10 组合 = 30）。 */
internal val AI_CARD_TYPES: Set<String> = setOf(
    "hero", "statistic", "comparison", "timeline", "prediction", "chart", "research", "progress",
    "warning", "expandable", "sources", "recommendation", "action", "profile", "ranking", "feature",
    "code", "file", "media", "summary",
    "bento", "dashboard", "evidence", "proscons", "decision", "workflow", "calendar", "table", "map", "form",
)

private val AI_CARD_ALIASES: Map<String, String> = buildMap {
    AI_CARD_TYPES.forEach { t -> put(t, t); put("${t}_card", t) }
    mapOf(
        "stat" to "statistic", "stats" to "statistic", "metrics" to "statistic",
        "compare" to "comparison", "source" to "sources", "recommend" to "recommendation",
        "pros_cons" to "proscons", "pros-cons" to "proscons",
        "bento_grid" to "bento", "bentogrid" to "bento", "metric_dashboard" to "dashboard",
        "interactive_form" to "form", "table_card" to "table", "map_card" to "map",
        "calendar_card" to "calendar", "hero_card" to "hero", "dashboard_card" to "dashboard",
    ).forEach { (k, v) -> put(k, v) }
}

internal fun normalizeAiCardType(raw: String): String {
    val k = raw.trim().lowercase()
    return AI_CARD_ALIASES[k] ?: k
}

data class AiCardSpec(
    val type: String,
    val rawType: String,
    val id: String,
    val title: String,
    val description: String,
    val data: JSONObject,
    val metadata: JSONObject,
    val sources: List<MdBlock.SourceItem>,
    val status: String,
    val actions: List<String>,
    val raw: String,
)

internal sealed interface AiCardParseResult {
    data class Ok(val cards: List<AiCardSpec>, val raw: String) : AiCardParseResult
    data class Error(val message: String) : AiCardParseResult
}

internal fun parseAiCards(raw: String): AiCardParseResult {
    val text = raw.trim()
    if (text.isEmpty()) return AiCardParseResult.Error("卡片数据为空")
    if (!text.startsWith("{") && !text.startsWith("[")) {
        return AiCardParseResult.Error("卡片数据必须是 JSON 对象或数组")
    }
    return runCatching {
        val arr = if (text.startsWith("[")) JSONArray(text) else JSONArray().put(JSONObject(text))
        val cards = ArrayList<AiCardSpec>()
        for (i in 0 until arr.length()) {
            arr.optJSONObject(i)?.let { cards.add(aiCardFromJson(it)) }
        }
        if (cards.isEmpty()) AiCardParseResult.Error("没有可渲染的卡片")
        else AiCardParseResult.Ok(cards, text)
    }.getOrElse { AiCardParseResult.Error(it.message ?: "JSON 解析失败") }
}

private fun aiCardFromJson(o: JSONObject): AiCardSpec {
    val rawType = o.optString("type").ifBlank { "unknown" }
    val norm = normalizeAiCardType(rawType)
    val type = if (norm in AI_CARD_TYPES) norm else "unknown"
    val sources = ArrayList<MdBlock.SourceItem>()
    o.optJSONArray("sources")?.let { a ->
        for (i in 0 until a.length()) {
            val s = a.optJSONObject(i) ?: continue
            val url = s.optString("url").trim()
            val host = s.optString("host").trim().ifBlank { hostOfUrl(url) }
            val title = s.optString("title").trim().ifBlank { host.ifBlank { url } }
            if (title.isNotBlank() || url.isNotBlank()) sources.add(MdBlock.SourceItem(title, host, url))
        }
    }
    val actions = ArrayList<String>()
    o.optJSONArray("actions")?.let { a ->
        for (i in 0 until a.length()) when (val act = a.opt(i)) {
            is JSONObject -> act.optString("type").takeIf { it.isNotBlank() }?.let { actions.add(it) }
            is String -> if (act.isNotBlank()) actions.add(act)
        }
    }
    return AiCardSpec(
        type = type,
        rawType = rawType,
        id = o.optString("id"),
        title = o.optString("title").trim(),
        description = o.optString("description").trim(),
        data = o.optJSONObject("data") ?: JSONObject(),
        metadata = o.optJSONObject("metadata") ?: JSONObject(),
        sources = sources,
        status = o.optString("status").ifBlank { "success" }.lowercase(),
        actions = actions,
        raw = o.toString(),
    )
}

private fun hostOfUrl(url: String): String = runCatching {
    (java.net.URI(url).host ?: "").removePrefix("www.")
}.getOrDefault("").ifBlank { url.substringAfter("://").substringBefore('/') }

internal fun JSONObject.aiStr(key: String): String = optString(key).trim()
internal fun JSONObject.aiArr(key: String): JSONArray? = optJSONArray(key)
internal fun JSONObject.aiObj(key: String): JSONObject? = optJSONObject(key)

internal fun aiCardToText(c: AiCardSpec): String {
    val sb = StringBuilder()
    val d = c.data
    val title = c.title.ifBlank { aiTypeLabel(c.type) }
    sb.append(title)
    if (c.description.isNotBlank()) sb.append('\n').append(c.description)
    fun line(s: String) { if (s.isNotBlank()) sb.append('\n').append(s) }
    fun bullet(s: String) { if (s.isNotBlank()) sb.append('\n').append("· ").append(s) }
    fun strItems(a: JSONArray?): List<String> {
        if (a == null) return emptyList()
        val out = ArrayList<String>()
        for (i in 0 until a.length()) {
            when (val v = a.opt(i)) {
                is String -> if (v.isNotBlank()) out.add(v.trim())
                is JSONObject -> {
                    val t = v.aiStr("text").ifBlank { v.aiStr("title") }.ifBlank { v.aiStr("name") }
                    if (t.isNotBlank()) out.add(t)
                }
            }
        }
        return out
    }
    when (c.type) {
        "hero" -> {
            line((d.aiStr("value") + d.aiStr("unit")).trim())
            line(d.aiStr("tag"))
            line(d.aiStr("note"))
        }
        "statistic", "dashboard" -> {
            val arr = d.aiArr(if (c.type == "dashboard") "metrics" else "items")
            if (arr != null) for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val label = o.aiStr("label").ifBlank { o.aiStr("name") }
                val value = (o.aiStr("value") + o.aiStr("unit")).trim()
                val delta = o.aiStr("delta")
                bullet(listOf(label, value, if (delta.isNotBlank()) "($delta)" else "").filter { it.isNotBlank() }.joinToString(" "))
            }
            line(d.aiStr("note"))
        }
        "comparison" -> {
            val arr = d.aiArr("items")
            if (arr != null) for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val score = if (o.has("score") && !o.isNull("score")) o.optString("score") else ""
                bullet(listOf(o.aiStr("name"), score, o.aiStr("tag"), o.aiStr("summary")).filter { it.isNotBlank() }.joinToString(" — "))
                strItems(o.aiArr("pros")).forEach { sb.append("\n  + ").append(it) }
                strItems(o.aiArr("cons")).forEach { sb.append("\n  - ").append(it) }
            }
        }
        "ranking" -> {
            val arr = d.aiArr("items")
            if (arr != null) for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val rank = o.optString("rank").ifBlank { (i + 1).toString() }
                bullet(listOf("$rank.", o.aiStr("name"), (o.aiStr("score") + o.aiStr("unit")).trim(), o.aiStr("delta")).filter { it.isNotBlank() }.joinToString(" "))
            }
        }
        "table" -> {
            val cols = strItems(d.aiArr("columns"))
            if (cols.isNotEmpty()) sb.append('\n').append(cols.joinToString(" | "))
            val rows = d.aiArr("rows")
            if (rows != null) for (i in 0 until rows.length()) {
                when (val r = rows.opt(i)) {
                    is JSONArray -> {
                        val cells = ArrayList<String>()
                        for (j in 0 until r.length()) cells.add(r.optString(j))
                        sb.append('\n').append(cells.joinToString(" | "))
                    }
                    is JSONObject -> sb.append('\n').append(cols.joinToString(" | ") { r.optString(it) })
                }
            }
        }
        "chart" -> {
            val labels = strItems(d.aiArr("labels"))
            val unit = d.aiStr("unit")
            val arr = d.aiArr("series")
            if (arr != null) for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val name = o.aiStr("name").ifBlank { "数据${i + 1}" }
                val vals = o.optJSONArray("values")
                val list = ArrayList<String>()
                if (vals != null) for (j in 0 until vals.length()) list.add(vals.optString(j))
                if (list.isNotEmpty()) {
                    sb.append('\n').append(name).append("：")
                    sb.append(labels.indices.joinToString("，") { idx ->
                        val l = labels.getOrNull(idx).orEmpty().ifBlank { "#${idx + 1}" }
                        val v = list.getOrNull(idx).orEmpty()
                        if (unit.isNotBlank()) "$l $v$unit" else "$l $v"
                    })
                }
            }
        }
        "timeline" -> {
            val arr = d.aiArr("items")
            if (arr != null) for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val st = when (o.aiStr("status").lowercase()) { "done" -> "（已完成）"; "active" -> "（进行中）"; "pending" -> "（待完成）"; else -> "" }
                bullet(listOf(o.aiStr("time"), o.aiStr("title")).filter { it.isNotBlank() }.joinToString(" · ") + st)
                line(o.aiStr("detail"))
            }
        }
        "workflow" -> {
            val arr = d.aiArr("steps")
            if (arr != null) for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                bullet("${i + 1}. " + o.aiStr("title"))
                line(o.aiStr("description").ifBlank { o.aiStr("desc") })
            }
        }
        "progress" -> {
            val pct = d.optString("percent")
            if (pct.isNotBlank()) line("进度：$pct%")
            line(d.aiStr("label"))
            val arr = d.aiArr("stages")
            if (arr != null) for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                bullet(o.aiStr("name") + "（" + o.aiStr("status") + "）")
            }
            line(d.aiStr("note"))
        }
        "warning" -> {
            val lvl = d.aiStr("level")
            if (lvl.isNotBlank()) line("风险等级：$lvl")
            val rs = strItems(d.aiArr("reasons"))
            if (rs.isNotEmpty()) { line("原因："); rs.forEach { bullet(it) } }
            line(d.aiStr("impact").let { if (it.isNotBlank()) "影响：$it" else "" })
            val sg = strItems(d.aiArr("suggestions"))
            if (sg.isNotEmpty()) { line("建议："); sg.forEach { bullet(it) } }
        }
        "summary" -> {
            strItems(d.aiArr("points")).forEach { bullet(it) }
            line(d.aiStr("conclusion"))
            line(d.aiStr("advice"))
        }
        "prediction" -> {
            line(d.aiStr("range").ifBlank { d.aiStr("period") })
            val parts = listOf(
                d.aiStr("probability").let { if (it.isNotBlank()) "概率 $it" else "" },
                d.aiStr("confidence").let { if (it.isNotBlank()) "置信度 $it" else "" },
                d.aiStr("horizon").let { if (it.isNotBlank()) "时间范围 $it" else "" },
            ).filter { it.isNotBlank() }
            if (parts.isNotEmpty()) line(parts.joinToString(" · "))
            line(d.aiStr("basis").let { if (it.isNotBlank()) "依据：$it" else "" })
            line(d.aiStr("note"))
        }
        "research" -> {
            line(d.aiStr("abstract"))
            val fs = strItems(d.aiArr("findings"))
            if (fs.isNotEmpty()) { line("关键发现："); fs.forEach { bullet(it) } }
        }
        "proscons" -> {
            val pros = strItems(d.aiArr("pros"))
            if (pros.isNotEmpty()) { line("优点："); pros.forEach { sb.append("\n+ ").append(it) } }
            val cons = strItems(d.aiArr("cons"))
            if (cons.isNotEmpty()) { line("缺点："); cons.forEach { sb.append("\n- ").append(it) } }
        }
        "evidence" -> {
            line(d.aiStr("claim").let { if (it.isNotBlank()) "命题：$it" else "" })
            val arr = d.aiArr("items")
            if (arr != null) for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                bullet(o.aiStr("text").ifBlank { o.aiStr("fact") })
            }
            line(d.aiStr("verdict").let { if (it.isNotBlank()) "结论：$it" else "" })
        }
        "decision" -> {
            line(d.aiStr("question"))
            val arr = d.aiArr("options")
            if (arr != null) for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                bullet(o.aiStr("name") + (if (o.optBoolean("recommended")) "（推荐）" else ""))
            }
            line(d.aiStr("recommendation").let { if (it.isNotBlank()) "建议：$it" else "" })
            line(d.aiStr("reason"))
        }
        "expandable" -> {
            line(d.aiStr("summary"))
            val arr = d.aiArr("details")
            if (arr != null) for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                line(o.aiStr("title"))
                line(o.aiStr("body"))
            }
        }
        else -> {
            if (sb.length <= title.length) sb.append('\n').append(c.raw.take(600))
        }
    }
    if (c.sources.isNotEmpty()) {
        sb.append("\n\n来源：\n")
        c.sources.forEachIndexed { i, s ->
            sb.append("${i + 1}. ${s.title}${if (s.host.isNotBlank() && s.host != s.title) "（${s.host}）" else ""}${if (s.url.isNotBlank()) " " + s.url else ""}\n")
        }
    }
    return sb.toString().trim()
}

@Composable
internal fun aiToneColor(tone: String): Color {
    val dark = CouiTheme.isDark
    fun c(day: Color, night: Color) = if (dark) night else day
    return when (tone.trim().lowercase()) {
        "green", "good", "success", "low", "done", "ok" -> c(CouiColor.Day.GREEN, CouiColor.Night.GREEN)
        "blue", "info" -> c(CouiColor.Day.BLUE, CouiColor.Night.BLUE)
        "orange", "medium", "warn", "warning", "active" -> c(CouiColor.Day.ORANGE, CouiColor.Night.ORANGE)
        "red", "high", "critical", "danger", "error", "failed" -> c(CouiColor.Day.RED, CouiColor.Night.RED)
        "yellow" -> c(CouiColor.Day.YELLOW, CouiColor.Night.YELLOW)
        else -> CouiTheme.colorScheme.accent
    }
}

internal fun aiTypeLabel(type: String): String = when (type) {
    "hero" -> "结论"
    "statistic" -> "指标"
    "comparison" -> "对比"
    "timeline" -> "时间线"
    "prediction" -> "预测"
    "chart" -> "图表"
    "research" -> "研究"
    "progress" -> "进度"
    "warning" -> "风险提示"
    "expandable" -> "详情"
    "sources" -> "来源"
    "recommendation" -> "推荐"
    "action" -> "操作"
    "profile" -> "资料"
    "ranking" -> "排行"
    "feature" -> "功能"
    "code" -> "代码"
    "file" -> "文件"
    "media" -> "媒体"
    "summary" -> "总结"
    "bento" -> "组合"
    "dashboard" -> "仪表盘"
    "evidence" -> "证据"
    "proscons" -> "优缺点"
    "decision" -> "决策"
    "workflow" -> "流程"
    "calendar" -> "日程"
    "table" -> "表格"
    "map" -> "地图"
    "form" -> "表单"
    else -> "卡片"
}

// ───────────────────────────── 基础原语 ─────────────────────────────

@Composable
private fun AiPill(text: String, tone: Color) {
    Box(
        Modifier
            .clip(CouiShape(50.dp, 3f))
            .background(tone.copy(alpha = 0.12f))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        CouiText(text = text, kind = CouiTextKind.GroupFooter, color = tone)
    }
}

@Composable
private fun AiAction(text: String, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(CouiShape(8.dp, 3f))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 9.dp),
    ) {
        CouiText(text = text, kind = CouiTextKind.GroupFooter, color = CouiTheme.colorScheme.accent)
    }
}

@Composable
private fun AiBullets(items: List<String>, bulletColor: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        items.forEach { line ->
            Row(verticalAlignment = Alignment.Top) {
                Box(
                    Modifier
                        .padding(top = 6.dp)
                        .width(5.dp)
                        .height(5.dp)
                        .clip(CircleShape)
                        .background(bulletColor),
                )
                Spacer(Modifier.width(8.dp))
                CouiText(
                    text = line,
                    kind = CouiTextKind.ItemSummary,
                    color = CouiTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun AiKV(label: String, value: String, valueColor: Color = CouiTheme.colorScheme.onSurface) {
    Row(Modifier.fillMaxWidth()) {
        CouiText(
            text = label,
            kind = CouiTextKind.GroupFooter,
            color = CouiTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.widthIn(min = 72.dp),
        )
        CouiText(
            text = value,
            kind = CouiTextKind.ItemSummary,
            color = valueColor,
            modifier = Modifier
                .weight(1f)
                .padding(start = 8.dp),
        )
    }
}

private val AiCardSpring: SpringSpec<Float> = spring(dampingRatio = 1f, stiffness = 322.2728f)
private val AiCardSpringSize: SpringSpec<IntSize> = spring(dampingRatio = 1f, stiffness = 322.2728f)

@Composable
private fun AiCardHead(
    card: AiCardSpec,
    expanded: Boolean,
    canExpand: Boolean,
    favorite: Boolean,
    showActions: Boolean = true,
    onToggle: () -> Unit,
    onFavorite: () -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit,
) {
    val cs = CouiTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(start = CouiPageDefaults.rowPadding, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CouiText(
            text = card.title.ifBlank { aiTypeLabel(card.type) },
            kind = CouiTextKind.ItemTitle,
            color = cs.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (showActions) {
            AiAction(if (favorite) "已收藏" else "收藏", onFavorite)
            AiAction("复制", onCopy)
            AiAction("分享", onShare)
            if (canExpand) AiAction(if (expanded) "收起" else "展开", onToggle)
        }
    }
    Divider()
}

@Composable
private fun AiSkeletonCard(card: AiCardSpec, modifier: Modifier = Modifier) {
    val cs = CouiTheme.colorScheme
    InlineCard(modifier) {
        CouiText(
            text = card.title.ifBlank { aiTypeLabel(card.type) },
            kind = CouiTextKind.ItemTitle,
            color = cs.onSurface,
            modifier = Modifier.padding(start = CouiPageDefaults.rowPadding, end = CouiPageDefaults.rowPadding, top = 12.dp),
        )
        Column(
            Modifier
                .fillMaxWidth()
                .padding(CouiPageDefaults.rowPadding),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            repeat(3) { i ->
                Box(
                    Modifier
                        .fillMaxWidth(if (i == 2) 0.6f else 1f)
                        .height(12.dp)
                        .clip(CouiShape(6.dp, 3f))
                        .background(cs.onSurface.copy(alpha = 0.08f)),
                )
            }
        }
    }
}

@Composable
private fun AiStateCard(
    card: AiCardSpec,
    label: String,
    message: String,
    tone: Color,
    onCopy: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = CouiTheme.colorScheme
    InlineCard(modifier) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(CouiPageDefaults.rowPadding),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CouiText(
                    text = card.title.ifBlank { aiTypeLabel(card.type) },
                    kind = CouiTextKind.ItemTitle,
                    color = cs.onSurface,
                    modifier = Modifier.weight(1f),
                )
                AiPill(label, tone)
            }
            CouiText(text = message, kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant)
            AiAction("复制", { onCopy(aiCardToText(card)) })
        }
    }
}

@Composable
private fun AiUnknownCard(card: AiCardSpec, onCopy: (String) -> Unit, modifier: Modifier = Modifier) {
    val cs = CouiTheme.colorScheme
    InlineCard(modifier) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(CouiPageDefaults.rowPadding),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CouiText(
                    text = card.title.ifBlank { "未知卡片 · ${card.rawType}" },
                    kind = CouiTextKind.ItemTitle,
                    color = cs.onSurface,
                    modifier = Modifier.weight(1f),
                )
                AiAction("复制", { onCopy(aiCardToText(card)) })
            }
            if (card.description.isNotBlank()) {
                CouiText(text = card.description, kind = CouiTextKind.ItemSummary, color = cs.onSurface)
            }
            CouiText(
                text = card.raw.take(300),
                kind = CouiTextKind.GroupFooter,
                color = cs.onSurfaceVariant,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

// ───────────────────────────── 入口与状态机 ─────────────────────────────

/** 适合并排的紧凑卡片类型；宽屏自动 2/3 列，手机单列。 */
private val AI_COMPACT_TYPES = setOf("statistic", "feature", "action", "summary", "profile")

@Composable
internal fun AiCardList(cards: List<AiCardSpec>, onCopy: (String) -> Unit) {
    if (cards.isEmpty()) return
    // 显式横向布局（卡片 metadata.layout = "horizontal" 且多张卡）→ 横向滚动
    if (cards.size > 1 && cards.first().metadata.aiStr("layout") == "horizontal") {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            cards.forEach { c -> Box(Modifier.width(300.dp)) { AiCardItem(c, onCopy) } }
        }
        return
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val maxCols = when {
            maxWidth >= 840.dp -> 3
            maxWidth >= 600.dp -> 2
            else -> 1
        }
        if (maxCols == 1) {
            Column(Modifier.fillMaxWidth()) {
                cards.forEachIndexed { idx, card ->
                    AiCardItem(card, onCopy, Modifier.padding(top = if (idx == 0) 6.dp else 8.dp, bottom = if (idx == cards.lastIndex) 8.dp else 0.dp))
                }
            }
        } else {
            // 宽屏：连续的同组紧凑卡按 maxCols 并排，其它卡占满整行
            val rows = ArrayList<List<AiCardSpec>>()
            var i = 0
            while (i < cards.size) {
                val c = cards[i]
                if (c.type in AI_COMPACT_TYPES && c.status == "success") {
                    val group = ArrayList<AiCardSpec>()
                    while (i < cards.size && group.size < maxCols && cards[i].type in AI_COMPACT_TYPES && cards[i].status == "success") {
                        group.add(cards[i]); i++
                    }
                    rows.add(group)
                } else { rows.add(listOf(c)); i++ }
            }
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                rows.forEachIndexed { ri, group ->
                    Row(Modifier.fillMaxWidth().padding(top = if (ri == 0) 6.dp else 0.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        group.forEach { c ->
                            Box(Modifier.weight(1f)) { AiCardItem(c, onCopy) }
                        }
                        repeat(maxCols - group.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun AiCardItem(card: AiCardSpec, onCopy: (String) -> Unit, modifier: Modifier = Modifier) {
    val cs = CouiTheme.colorScheme
    val ctx = LocalContext.current
    val cardSource = LocalCardSource.current
    var favorite by remember(card.raw, CardFavorites.version) { mutableStateOf(CardFavorites.isFavorite(ctx, card)) }
    var expanded by remember(card.raw) { mutableStateOf(false) }
    val graphicsLayer = rememberGraphicsLayer()
    var capturing by remember { mutableStateOf(false) }
    var sharing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val shareCardText: () -> Unit = {
        runCatching {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, aiCardToText(card))
            }
            ctx.startActivity(Intent.createChooser(send, "分享卡片").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        Unit
    }
    val share: () -> Unit = {
        if (!sharing) {
            sharing = true
            scope.launch {
                capturing = true
                var bmp: android.graphics.Bitmap? = null
                try {
                    // 等两帧：capturing=true 让卡片头隐藏动作按钮，下一帧绘制录进 graphicsLayer
                    withFrameNanos { }
                    withFrameNanos { }
                    bmp = graphicsLayer.toImageBitmap().asAndroidBitmap()
                } catch (_: Throwable) {
                    bmp = null
                }
                capturing = false
                sharing = false
                val shared = bmp?.let { b ->
                    withContext(Dispatchers.IO) {
                        runCatching {
                            val dir = File(ctx.cacheDir, "card_share").apply { mkdirs() }
                            val f = File(dir, "card_" + System.currentTimeMillis() + ".png")
                            FileOutputStream(f).use { outs ->
                                b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, outs)
                            }
                            val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", f)
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "image/png"
                                putExtra(Intent.EXTRA_STREAM, uri)
                                putExtra(Intent.EXTRA_TEXT, card.title.ifBlank { aiTypeLabel(card.type) })
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            ctx.startActivity(Intent.createChooser(send, "分享卡片").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            true
                        }.getOrDefault(false)
                    }
                } ?: false
                if (!shared) shareCardText()
            }
        }
    }
    when (card.status) {
        "loading" -> {
            AiSkeletonCard(card, modifier)
            return
        }
        "error" -> {
            AiStateCard(
                card,
                "加载失败",
                card.data.aiStr("message").ifBlank { card.description.ifBlank { "卡片生成失败" } },
                aiToneColor("red"),
                onCopy,
                modifier,
            )
            return
        }
        "empty" -> {
            AiStateCard(
                card,
                "暂无数据",
                card.description.ifBlank { "这张卡片没有可展示的数据" },
                cs.onSurfaceVariant,
                onCopy,
                modifier,
            )
            return
        }
    }
    if (card.type == "unknown") {
        AiUnknownCard(card, onCopy, modifier)
        return
    }
    val canExpand = (card.type == "expandable" && (card.data.aiArr("details")?.length() ?: 0) > 0) ||
        (card.type == "research" && (card.data.aiArr("sections")?.length() ?: 0) > 0) ||
        (card.type == "code" && card.data.aiStr("code").lines().size > 12)
    InlineCard(
        modifier.drawWithContent {
            graphicsLayer.record { this@drawWithContent.drawContent() }
            drawLayer(graphicsLayer)
        },
    ) {
        AiCardHead(
            card,
            expanded,
            canExpand,
            favorite,
            showActions = !capturing,
            onToggle = { expanded = !expanded },
            onFavorite = {
                val next = !favorite
                favorite = next
                CardFavorites.setFavorite(ctx, card, next, cardSource)
            },
            onCopy = { onCopy(aiCardToText(card)) },
            onShare = share,
        )
        Column(Modifier.fillMaxWidth()) {
            when (card.type) {
                "hero" -> AiHeroBody(card)
                "statistic" -> AiStatisticBody(card)
                "comparison" -> AiComparisonBody(card)
                "ranking" -> AiRankingBody(card)
                "progress" -> AiProgressBody(card)
                "warning" -> AiWarningBody(card)
                "summary" -> AiSummaryBody(card)
                "timeline" -> AiTimelineBody(card)
                "sources" -> AiSourcesBody(card)
                "expandable" -> AiExpandableBody(card, expanded)
                "chart" -> AiChartBody(card)
                "table" -> AiTableBody(card)
                "prediction" -> AiPredictionBody(card)
                "research" -> AiResearchBody(card, expanded)
                "evidence" -> AiEvidenceBody(card)
                "proscons" -> AiProsConsBody(card)
                "decision" -> AiDecisionBody(card)
                "workflow" -> AiWorkflowBody(card)
                "dashboard" -> AiDashboardBody(card)
                "profile" -> AiProfileBody(card)
                "feature" -> AiFeatureBody(card)
                "recommendation" -> AiRecommendationBody(card)
                "code" -> AiCodeBody(card, expanded, onCopy)
                "file" -> AiFileBody(card, onCopy)
                "media" -> AiMediaBody(card, onCopy)
                "calendar" -> AiCalendarBody(card)
                "map" -> AiMapBody(card)
                "form" -> AiFormBody(card, onCopy)
                "bento" -> AiBentoBody(card)
                else -> AiGenericBody(card)
            }
        }
    }
}

// ───────────────────────────── 10 种核心卡片 body ─────────────────────────────

@Composable
private fun AiHeroBody(card: AiCardSpec) {
    val cs = CouiTheme.colorScheme
    val value = card.data.aiStr("value")
    val unit = card.data.aiStr("unit")
    val tag = card.data.aiStr("tag")
    val tone = card.data.aiStr("tone")
    val note = card.data.aiStr("note")
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = CouiPageDefaults.rowPadding, vertical = CouiPageDefaults.contentPadding + 4.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (tag.isNotBlank()) AiPill(tag, aiToneColor(tone.ifBlank { "blue" }))
        if (value.isNotBlank()) {
            M3Text(
                text = value + unit,
                color = cs.onSurface,
                fontSize = 30.sp,
                lineHeight = 36.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        if (card.description.isNotBlank()) {
            CouiText(text = card.description, kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant)
        }
        if (note.isNotBlank()) {
            CouiText(text = note, kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
        }
    }
}

private fun aiArrow(trend: String, delta: String): String = when (trend.trim().lowercase()) {
    "up" -> "↑"
    "down" -> "↓"
    else -> when {
        delta.startsWith("-") -> "↓"
        delta.startsWith("+") -> "↑"
        else -> ""
    }
}

@Composable
private fun AiStatisticBody(card: AiCardSpec) {
    val cs = CouiTheme.colorScheme
    val arr = card.data.aiArr("items") ?: JSONArray()
    val objs = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
    objs.chunked(2).forEachIndexed { rowIdx, pair ->
        if (rowIdx > 0) Divider()
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = CouiPageDefaults.rowPadding, vertical = 8.dp),
        ) {
            pair.forEachIndexed { i, o ->
                if (i > 0) Spacer(Modifier.width(CouiPageDefaults.contentPadding))
                Column(
                    Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    val label = o.aiStr("label")
                    val value = o.aiStr("value")
                    val unit = o.aiStr("unit")
                    val delta = o.aiStr("delta")
                    val trend = o.aiStr("trend")
                    val tone = o.aiStr("tone")
                    val note = o.aiStr("note")
                    if (label.isNotBlank()) {
                        CouiText(text = label, kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
                    }
                    if (value.isNotBlank()) {
                        Row(verticalAlignment = Alignment.Bottom) {
                            M3Text(
                                text = value,
                                color = cs.onSurface,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                            if (unit.isNotBlank()) {
                                CouiText(
                                    text = unit,
                                    kind = CouiTextKind.GroupFooter,
                                    color = cs.onSurfaceVariant,
                                    modifier = Modifier.padding(start = 2.dp, bottom = 2.dp),
                                )
                            }
                        }
                    }
                    if (delta.isNotBlank()) {
                        val arrow = aiArrow(trend, delta)
                        val deltaTone = when {
                            tone.isNotBlank() -> aiToneColor(tone)
                            trend == "up" -> aiToneColor("green")
                            trend == "down" -> aiToneColor("red")
                            else -> cs.onSurfaceVariant
                        }
                        AiPill(arrow + delta, deltaTone)
                    }
                    if (note.isNotBlank()) {
                        CouiText(text = note, kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
                    }
                }
            }
            if (pair.size == 1) Spacer(Modifier.weight(1f))
        }
    }
    val updated = card.metadata.aiStr("updatedAt").ifBlank { card.data.aiStr("updatedAt") }
    if (updated.isNotBlank()) {
        Divider()
        CouiText(
            text = "更新于 $updated",
            kind = CouiTextKind.GroupFooter,
            color = cs.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = CouiPageDefaults.rowPadding, vertical = 8.dp),
        )
    }
}

private fun JSONArray.aiStrList(): List<String> =
    (0 until length()).mapNotNull { i -> optString(i).trim().takeIf { it.isNotBlank() } }

private fun JSONArray.aiObjects(): List<JSONObject> =
    (0 until length()).mapNotNull { optJSONObject(it) }

@Composable
private fun AiComparisonBody(card: AiCardSpec) {
    val cs = CouiTheme.colorScheme
    val items = (card.data.aiArr("items") ?: JSONArray()).aiObjects()
    items.forEachIndexed { idx, o ->
        if (idx > 0) Divider()
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = CouiPageDefaults.rowPadding, vertical = CouiPageDefaults.contentPadding),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val name = o.aiStr("name")
            val tag = o.aiStr("tag")
            val tone = o.aiStr("tone")
            val summary = o.aiStr("summary")
            val toneColor = aiToneColor(tone.ifBlank { "blue" })
            Row(verticalAlignment = Alignment.CenterVertically) {
                CouiText(
                    text = name,
                    kind = CouiTextKind.ItemTitle,
                    color = cs.onSurface,
                    modifier = Modifier.weight(1f),
                )
                if (tag.isNotBlank()) AiPill(tag, toneColor)
            }
            if (o.has("score") && !o.isNull("score")) {
                val score = o.optDouble("score", Double.NaN)
                if (!score.isNaN()) {
                    val frac = (score / 100.0).coerceIn(0.0, 1.0).toFloat()
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .weight(1f)
                                .height(6.dp)
                                .clip(CouiShape(3.dp, 3f))
                                .background(cs.onSurface.copy(alpha = 0.08f)),
                        ) {
                            Box(
                                Modifier
                                    .fillMaxWidth(frac)
                                    .height(6.dp)
                                    .clip(CouiShape(3.dp, 3f))
                                    .background(toneColor),
                            )
                        }
                        CouiText(
                            text = if (score % 1.0 == 0.0) score.toInt().toString() else score.toString(),
                            kind = CouiTextKind.ItemValue,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                }
            }
            if (summary.isNotBlank()) {
                CouiText(text = summary, kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant)
            }
            val pros = o.aiArr("pros")?.aiStrList().orEmpty()
            val cons = o.aiArr("cons")?.aiStrList().orEmpty()
            if (pros.isNotEmpty()) {
                val green = aiToneColor("green")
                pros.forEach { p ->
                    CouiText(text = "+ $p", kind = CouiTextKind.GroupFooter, color = green)
                }
            }
            if (cons.isNotEmpty()) {
                val red = aiToneColor("red")
                cons.forEach { c ->
                    CouiText(text = "− $c", kind = CouiTextKind.GroupFooter, color = red)
                }
            }
        }
    }
}

@Composable
private fun AiRankingBody(card: AiCardSpec) {
    val cs = CouiTheme.colorScheme
    val items = (card.data.aiArr("items") ?: JSONArray()).aiObjects()
    items.forEachIndexed { idx, o ->
        if (idx > 0) Divider()
        val rank = o.aiStr("rank").ifBlank { (idx + 1).toString() }
        val name = o.aiStr("name")
        val score = o.aiStr("score")
        val unit = o.aiStr("unit")
        val delta = o.aiStr("delta")
        val trend = o.aiStr("trend")
        val note = o.aiStr("note")
        Row(
            Modifier
                .fillMaxWidth()
                .padding(
                    horizontal = CouiPageDefaults.rowPadding,
                    vertical = (CouiPageDefaults.contentPadding - 2.dp).coerceAtLeast(0.dp),
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            M3Text(
                text = rank,
                color = if (idx < 3) cs.accent else cs.onSurfaceVariant,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.width(28.dp),
            )
            Column(
                Modifier
                    .weight(1f)
                    .padding(horizontal = 6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                CouiText(text = name, kind = CouiTextKind.ItemSummary, color = cs.onSurface)
                if (note.isNotBlank()) {
                    CouiText(text = note, kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
                }
            }
            if (score.isNotBlank()) {
                M3Text(
                    text = score + unit,
                    color = cs.onSurface,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (delta.isNotBlank()) {
                val deltaTone = when (trend.trim().lowercase()) {
                    "up" -> aiToneColor("green")
                    "down" -> aiToneColor("red")
                    else -> cs.onSurfaceVariant
                }
                Box(Modifier.padding(start = 6.dp)) {
                    AiPill(aiArrow(trend, delta) + delta, deltaTone)
                }
            }
        }
    }
}

@Composable
private fun AiProgressBody(card: AiCardSpec) {
    val cs = CouiTheme.colorScheme
    val pRaw = card.data.opt("percent")
    val pct = when (pRaw) {
        is Number -> pRaw.toDouble()
        is String -> pRaw.trim().removeSuffix("%").toDoubleOrNull() ?: 0.0
        else -> 0.0
    }.coerceIn(0.0, 100.0)
    val label = card.data.aiStr("label")
    val note = card.data.aiStr("note")
    val stages = (card.data.aiArr("stages") ?: JSONArray()).aiObjects()
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = CouiPageDefaults.rowPadding, vertical = CouiPageDefaults.contentPadding),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CouiText(
                text = label.ifBlank { card.title },
                kind = CouiTextKind.ItemSummary,
                color = cs.onSurface,
                modifier = Modifier.weight(1f),
            )
            M3Text(
                text = "${pct.toInt()}%",
                color = cs.accent,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(CouiShape(3.dp, 3f))
                .background(cs.onSurface.copy(alpha = 0.08f)),
        ) {
            Box(
                Modifier
                    .fillMaxWidth((pct / 100.0).toFloat())
                    .height(6.dp)
                    .clip(CouiShape(3.dp, 3f))
                    .background(cs.accent),
            )
        }
        if (stages.isNotEmpty()) {
            Row(Modifier.fillMaxWidth()) {
                stages.forEach { st ->
                    val name = st.aiStr("name")
                    val status = st.aiStr("status").lowercase()
                    val stageColor = when (status) {
                        "done", "active" -> cs.accent
                        else -> cs.onSurfaceVariant
                    }
                    Column(
                        Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Box(
                            Modifier
                                .height(16.dp)
                                .width(16.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            when (status) {
                                "active" -> {
                                    Box(
                                        Modifier
                                            .width(16.dp)
                                            .height(16.dp)
                                            .clip(CircleShape)
                                            .background(cs.accent.copy(alpha = 0.18f)),
                                    )
                                    Box(
                                        Modifier
                                            .width(8.dp)
                                            .height(8.dp)
                                            .clip(CircleShape)
                                            .background(cs.accent),
                                    )
                                }
                                "done" -> Box(
                                    Modifier
                                        .width(8.dp)
                                        .height(8.dp)
                                        .clip(CircleShape)
                                        .background(cs.accent),
                                )
                                else -> Box(
                                    Modifier
                                        .width(8.dp)
                                        .height(8.dp)
                                        .clip(CircleShape)
                                        .background(cs.onSurfaceVariant.copy(alpha = 0.35f)),
                                )
                            }
                        }
                        CouiText(
                            text = name,
                            kind = CouiTextKind.GroupFooter,
                            color = stageColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
        if (note.isNotBlank()) {
            CouiText(text = note, kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
        }
    }
}

@Composable
private fun AiWarningBody(card: AiCardSpec) {
    val cs = CouiTheme.colorScheme
    val level = card.data.aiStr("level").lowercase()
    val tone = aiToneColor(level)
    val levelLabel = when (level) {
        "low" -> "低风险"
        "medium" -> "中风险"
        "high" -> "高风险"
        "critical" -> "严重风险"
        else -> level.ifBlank { "提示" }
    }
    val reasons = card.data.aiArr("reasons")?.aiStrList().orEmpty()
    val suggestions = card.data.aiArr("suggestions")?.aiStrList().orEmpty()
    val impact = card.data.aiStr("impact")
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = CouiPageDefaults.rowPadding, vertical = CouiPageDefaults.contentPadding),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
        ) {
            Box(
                Modifier
                    .width(4.dp)
                    .height(36.dp)
                    .clip(CouiShape(2.dp, 3f))
                    .background(tone),
            )
            Column(
                Modifier
                    .weight(1f)
                    .padding(start = 10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                AiPill(levelLabel, tone)
                if (card.description.isNotBlank()) {
                    CouiText(text = card.description, kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant)
                }
            }
        }
        if (reasons.isNotEmpty()) {
            CouiText(
                text = "原因",
                kind = CouiTextKind.GroupFooter,
                color = cs.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
            AiBullets(reasons, tone)
        }
        if (impact.isNotBlank()) {
            AiKV("影响", impact)
        }
        if (suggestions.isNotEmpty()) {
            CouiText(
                text = "建议",
                kind = CouiTextKind.GroupFooter,
                color = cs.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp),
            )
            AiBullets(suggestions, aiToneColor("green"))
        }
    }
}

@Composable
private fun AiSummaryBody(card: AiCardSpec) {
    val cs = CouiTheme.colorScheme
    val points = card.data.aiArr("points")?.aiStrList().orEmpty()
    val conclusion = card.data.aiStr("conclusion")
    val advice = card.data.aiStr("advice")
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = CouiPageDefaults.rowPadding, vertical = CouiPageDefaults.contentPadding),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (points.isNotEmpty()) AiBullets(points, cs.accent)
        if (conclusion.isNotBlank()) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(CouiShape(10.dp, 3f))
                    .background(cs.accent.copy(alpha = 0.08f))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                CouiText(text = conclusion, kind = CouiTextKind.ItemSummary, color = cs.onSurface)
            }
        }
        if (advice.isNotBlank()) {
            CouiText(text = "建议", kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
            CouiText(text = advice, kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant)
        }
    }
}

@Composable
private fun AiTimelineBody(card: AiCardSpec) {
    val cs = CouiTheme.colorScheme
    val items = (card.data.aiArr("items") ?: JSONArray()).aiObjects()
    val itemOpen = remember(card.raw) { mutableStateMapOf<Int, Boolean>() }
    items.forEachIndexed { idx, o ->
        if (idx > 0) Divider()
        val time = o.aiStr("time")
        val title = o.aiStr("title")
        val detail = o.aiStr("detail")
        val status = o.aiStr("status").lowercase()
        val open = itemOpen[idx] ?: false
        val statusLabel = when (status) {
            "done" -> "已完成"
            "active" -> "进行中"
            "pending" -> "待完成"
            else -> ""
        }
        val statusColor = when (status) {
            "done", "active" -> aiToneColor(status)
            "pending" -> cs.onSurfaceVariant
            else -> cs.onSurfaceVariant
        }
        Column(
            Modifier
                .fillMaxWidth()
                .then(
                    if (detail.isNotBlank()) Modifier.clickable { itemOpen[idx] = !open }
                    else Modifier,
                )
                .padding(horizontal = CouiPageDefaults.rowPadding, vertical = 8.dp),
        ) {
            Row(verticalAlignment = Alignment.Top) {
                Column(
                    Modifier.width(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        Modifier
                            .padding(top = 4.dp)
                            .width(16.dp)
                            .height(16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        when (status) {
                            "active" -> {
                                Box(
                                    Modifier
                                        .width(18.dp)
                                        .height(18.dp)
                                        .clip(CircleShape)
                                        .background(cs.accent.copy(alpha = 0.18f)),
                                )
                                Box(
                                    Modifier
                                        .width(10.dp)
                                        .height(10.dp)
                                        .clip(CircleShape)
                                        .background(cs.accent),
                                )
                            }
                            "done" -> Box(
                                Modifier
                                    .width(10.dp)
                                    .height(10.dp)
                                    .clip(CircleShape)
                                    .background(cs.accent),
                            )
                            else -> Box(
                                Modifier
                                    .width(10.dp)
                                    .height(10.dp)
                                    .clip(CircleShape)
                                    .background(cs.onSurfaceVariant.copy(alpha = 0.5f)),
                            )
                        }
                    }
                }
                Column(
                    Modifier
                        .weight(1f)
                        .padding(start = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (time.isNotBlank()) {
                            CouiText(
                                text = time,
                                kind = CouiTextKind.GroupFooter,
                                color = cs.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                        } else {
                            Spacer(Modifier.weight(1f))
                        }
                        if (statusLabel.isNotBlank()) AiPill(statusLabel, statusColor)
                    }
                    if (title.isNotBlank()) {
                        CouiText(text = title, kind = CouiTextKind.ItemSummary, color = cs.onSurface)
                    }
                }
            }
            AnimatedVisibility(
                visible = detail.isNotBlank() && open,
                enter = expandVertically(animationSpec = AiCardSpringSize) + fadeIn(animationSpec = AiCardSpring),
                exit = shrinkVertically(animationSpec = AiCardSpringSize) + fadeOut(animationSpec = AiCardSpring),
            ) {
                CouiText(
                    text = detail,
                    kind = CouiTextKind.GroupFooter,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(start = 26.dp, top = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun AiSourcesBody(card: AiCardSpec) {
    val cs = CouiTheme.colorScheme
    val uri = LocalUriHandler.current
    val list: List<MdBlock.SourceItem> = if (card.sources.isNotEmpty()) card.sources else {
        (card.data.aiArr("items") ?: JSONArray()).aiObjects().map { o ->
            val url = o.aiStr("url")
            val host = o.aiStr("host").ifBlank { hostOfUrl(url) }
            val title = o.aiStr("title").ifBlank { host.ifBlank { url } }
            MdBlock.SourceItem(title, host, url)
        }
    }
    if (list.isEmpty()) {
        CouiText(
            text = "暂无来源",
            kind = CouiTextKind.GroupFooter,
            color = cs.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = CouiPageDefaults.rowPadding, vertical = CouiPageDefaults.contentPadding),
        )
        return
    }
    list.forEachIndexed { idx, s ->
        if (idx > 0) Divider()
        Row(
            Modifier
                .fillMaxWidth()
                .then(
                    if (s.url.isNotBlank()) Modifier.clickable {
                        val u = s.url.trim()
                        if (u.startsWith("http://", true) || u.startsWith("https://", true)) {
                            runCatching { uri.openUri(u) }
                        }
                    } else Modifier,
                )
                .padding(horizontal = CouiPageDefaults.rowPadding, vertical = 10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            CouiText(
                text = "${idx + 1}",
                kind = CouiTextKind.ItemValue,
                color = cs.onSurfaceVariant,
                modifier = Modifier.width(22.dp),
            )
            Column(
                Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                CouiText(
                    text = s.title,
                    kind = CouiTextKind.ItemSummary,
                    color = cs.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (s.host.isNotBlank()) {
                    CouiText(text = s.host, kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun AiExpandableBody(card: AiCardSpec, expanded: Boolean) {
    val cs = CouiTheme.colorScheme
    val summary = card.data.aiStr("summary")
    val details = (card.data.aiArr("details") ?: JSONArray()).aiObjects()
    Column(Modifier.fillMaxWidth()) {
        if (summary.isNotBlank()) {
            CouiText(
                text = summary,
                kind = CouiTextKind.ItemSummary,
                color = cs.onSurfaceVariant,
                modifier = Modifier.padding(
                    horizontal = CouiPageDefaults.rowPadding,
                    vertical = CouiPageDefaults.contentPadding,
                ),
            )
        }
        if (details.isEmpty()) {
            CouiText(
                text = card.description.ifBlank { "暂无详细内容" },
                kind = CouiTextKind.ItemSummary,
                color = cs.onSurfaceVariant,
                modifier = Modifier.padding(
                    horizontal = CouiPageDefaults.rowPadding,
                    vertical = CouiPageDefaults.contentPadding,
                ),
            )
        } else {
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(animationSpec = AiCardSpringSize) + fadeIn(animationSpec = AiCardSpring),
                exit = shrinkVertically(animationSpec = AiCardSpringSize) + fadeOut(animationSpec = AiCardSpring),
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(
                            horizontal = CouiPageDefaults.rowPadding,
                            vertical = CouiPageDefaults.contentPadding,
                        ),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    details.forEach { d ->
                        val t = d.aiStr("title")
                        val b = d.aiStr("body")
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            if (t.isNotBlank()) {
                                CouiText(
                                    text = t,
                                    kind = CouiTextKind.ItemSummary,
                                    color = cs.onSurface,
                                )
                            }
                            if (b.isNotBlank()) {
                                CouiText(text = b, kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun scalarText(v: Any?): String = when (v) {
    null -> ""
    is String -> v
    is Double -> if (v % 1.0 == 0.0) v.toLong().toString() else v.toString()
    is Float -> v.toString()
    is Number -> v.toString()
    is Boolean -> if (v) "是" else "否"
    else -> v.toString()
}

@Composable
private fun AiGenericBody(card: AiCardSpec) {
    val cs = CouiTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = CouiPageDefaults.rowPadding, vertical = CouiPageDefaults.contentPadding),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        var emitted = false
        if (card.description.isNotBlank()) {
            CouiText(text = card.description, kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant)
            emitted = true
        }
        val keys = card.data.keys().asSequence().toList()
        for (k in keys) {
            if (card.data.isNull(k)) continue
            when (val v = card.data.opt(k)) {
                is JSONArray -> {
                    val objs = (0 until v.length()).mapNotNull { v.optJSONObject(it) }
                    if (objs.isNotEmpty()) {
                        objs.forEach { o ->
                            val fields = o.keys().asSequence().toList().filter { !o.isNull(it) }.take(3)
                            fields.forEach { f ->
                                val sv = scalarText(o.opt(f))
                                if (sv.isNotBlank()) {
                                    AiKV(f, sv)
                                    emitted = true
                                }
                            }
                        }
                    } else {
                        val strs = v.aiStrList()
                        if (strs.isNotEmpty()) {
                            AiBullets(strs, cs.accent)
                            emitted = true
                        }
                    }
                }
                is JSONObject -> {
                    val ks = v.keys().asSequence().toList()
                    ks.forEach { f ->
                        if (!v.isNull(f)) {
                            val sv = scalarText(v.opt(f))
                            if (sv.isNotBlank()) {
                                AiKV("$k.$f", sv)
                                emitted = true
                            }
                        }
                    }
                }
                else -> {
                    val sv = scalarText(v)
                    if (sv.isNotBlank()) {
                        AiKV(k, sv)
                        emitted = true
                    }
                }
            }
        }
        if (!emitted) {
            CouiText(text = "暂无内容", kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
        }
    }
}

// ───────────────────────────── 占位 / 错误卡 ─────────────────────────────

@Composable
internal fun AiPendingPlaceholder(final: Boolean) {
    val cs = CouiTheme.colorScheme
    if (!final) {
        InlineCard {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(CouiPageDefaults.rowPadding),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CouiText(text = "卡片生成中…", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant)
                repeat(3) { i ->
                    Box(
                        Modifier
                            .fillMaxWidth(if (i == 2) 0.6f else 1f)
                            .height(12.dp)
                            .clip(CouiShape(6.dp, 3f))
                            .background(cs.onSurface.copy(alpha = 0.08f)),
                    )
                }
            }
        }
    } else {
        InlineCard {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(CouiPageDefaults.rowPadding),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                CouiText(text = "卡片未完成", kind = CouiTextKind.ItemTitle, color = cs.onSurface)
                CouiText(text = "卡片围栏没有闭合，内容未渲染。", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun AiCardParseErrorCard(message: String, raw: String, onCopy: (String) -> Unit) {
    val cs = CouiTheme.colorScheme
    InlineCard {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(CouiPageDefaults.rowPadding),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CouiText(
                    modifier = Modifier.weight(1f),
                    text = "卡片数据异常",
                    kind = CouiTextKind.ItemTitle,
                    color = cs.onSurface,
                )
                AiAction("复制原文") { onCopy(raw) }
            }
            CouiText(text = message, kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant)
            CouiText(
                text = raw,
                kind = CouiTextKind.GroupFooter,
                color = cs.onSurfaceVariant,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

// ───────────────────────────── 第二批：9 种组合卡片 body ─────────────────────────────

private data class AiSeries(val name: String, val values: List<Float>)

private fun aiStrings(a: JSONArray?): List<String> {
    if (a == null) return emptyList()
    val out = ArrayList<String>()
    for (i in 0 until a.length()) out.add(a.optString(i).trim())
    return out
}

private fun aiStringItems(a: JSONArray?): List<String> {
    if (a == null) return emptyList()
    val out = ArrayList<String>()
    for (i in 0 until a.length()) {
        when (val v = a.opt(i)) {
            null, JSONObject.NULL -> {}
            is JSONObject -> {
                val s = v.optString("text").trim()
                    .ifBlank { v.optString("point").trim() }
                    .ifBlank { v.optString("title").trim() }
                    .ifBlank { v.optString("name").trim() }
                if (s.isNotBlank()) out.add(s)
            }
            is String -> if (v.trim().isNotBlank()) out.add(v.trim())
            else -> out.add(scalarText(v))
        }
    }
    return out
}

@Composable
private fun aiPalette(): List<Color> {
    val cs = CouiTheme.colorScheme
    return listOf(
        cs.accent,
        aiToneColor("green"),
        aiToneColor("orange"),
        aiToneColor("red"),
        aiToneColor("yellow"),
        aiToneColor("blue"),
    )
}

@Composable
private fun AiSectionTitle(text: String) {
    CouiText(
        text = text,
        kind = CouiTextKind.GroupFooter,
        color = CouiTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(
            start = CouiPageDefaults.rowPadding,
            end = CouiPageDefaults.rowPadding,
            top = 6.dp,
            bottom = 2.dp,
        ),
    )
}

@Composable
private fun AiChartBody(card: AiCardSpec) {
    val cs = CouiTheme.colorScheme
    val data = card.data
    val chartType = data.aiStr("chartType").ifBlank { data.aiStr("kind") }.ifBlank { "bar" }.lowercase()
    val labels = remember(card.raw) { aiStrings(data.aiArr("labels")).filter { it.isNotBlank() } }
    val series = remember(card.raw) {
        (data.aiArr("series") ?: JSONArray()).aiObjects().map { o ->
            val name = o.optString("name").trim()
            val arr = o.optJSONArray("values") ?: JSONArray()
            val vals = (0 until arr.length()).map { i ->
                when (val v = arr.opt(i)) {
                    is Number -> v.toFloat()
                    is String -> v.toFloatOrNull() ?: 0f
                    else -> 0f
                }
            }
            AiSeries(name, vals)
        }
    }
    val hasData = series.any { s -> s.values.isNotEmpty() }
    if (!hasData) {
        CouiText(
            text = "暂无图表数据",
            kind = CouiTextKind.GroupFooter,
            color = cs.onSurfaceVariant,
            modifier = Modifier.padding(
                horizontal = CouiPageDefaults.rowPadding,
                vertical = CouiPageDefaults.contentPadding,
            ),
        )
        return
    }
    val palette = aiPalette()
    val unit = data.aiStr("unit")
    val updated = card.metadata.aiStr("updatedAt").ifBlank { data.aiStr("updatedAt") }
    Column(Modifier.fillMaxWidth()) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(180.dp)
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            val bottom = 8.dp.toPx()
            val topPad = 8.dp.toPx()
            val availH = (size.height - bottom - topPad).coerceAtLeast(1f)
            val allVals = series.flatMap { it.values }
            val maxV = maxOf(1f, allVals.maxOrNull() ?: 1f)
            when (chartType) {
                "pie" -> {
                    val values = series.firstOrNull()?.values.orEmpty()
                    val total = values.sum()
                    if (total > 0f) {
                        val d = minOf(size.width, size.height)
                        val tl = Offset((size.width - d) / 2f, 0f)
                        var start = -90f
                        values.forEachIndexed { i, v ->
                            val sweep = v / total * 360f
                            drawArc(
                                color = palette[i % palette.size],
                                startAngle = start,
                                sweepAngle = sweep,
                                useCenter = true,
                                topLeft = tl,
                                size = Size(d, d),
                            )
                            start += sweep
                        }
                    }
                }
                "line", "area", "scatter" -> {
                    series.forEachIndexed { si, s ->
                        val color = palette[si % palette.size]
                        val n = s.values.size
                        if (n == 0) return@forEachIndexed
                        fun px(i: Int): Float = if (n == 1) size.width / 2f else i.toFloat() / (n - 1f) * size.width
                        fun py(v: Float): Float = size.height - bottom - (v.coerceAtLeast(0f) / maxV) * availH
                        if (chartType == "scatter") {
                            s.values.forEachIndexed { i, v ->
                                drawCircle(color = color, radius = 4.dp.toPx(), center = Offset(px(i), py(v)))
                            }
                        } else {
                            val path = Path()
                            val fill = Path()
                            s.values.forEachIndexed { i, v ->
                                val x = px(i)
                                val y = py(v)
                                if (i == 0) {
                                    path.moveTo(x, y)
                                    fill.moveTo(x, size.height - bottom)
                                    fill.lineTo(x, y)
                                } else {
                                    path.lineTo(x, y)
                                    fill.lineTo(x, y)
                                }
                            }
                            if (chartType == "area") {
                                fill.lineTo(px(n - 1), size.height - bottom)
                                fill.close()
                                drawPath(fill, color.copy(alpha = 0.15f))
                            }
                            drawPath(path, color, style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round))
                        }
                    }
                    drawLine(
                        color = cs.onSurface.copy(alpha = 0.12f),
                        start = Offset(0f, size.height - 1f),
                        end = Offset(size.width, size.height - 1f),
                    )
                }
                else -> {
                    val groupCount = maxOf(labels.size, series.maxOfOrNull { it.values.size } ?: 0, 1)
                    val slotW = size.width / groupCount
                    val groupW = slotW * 0.7f
                    val colW = groupW / series.size.coerceAtLeast(1)
                    series.forEachIndexed { si, s ->
                        val color = palette[si % palette.size]
                        for (i in 0 until groupCount) {
                            val v = (s.values.getOrNull(i) ?: 0f).coerceAtLeast(0f)
                            val h = v / maxV * availH
                            if (h <= 0f) continue
                            val x = i * slotW + (slotW - groupW) / 2f + si * colW
                            drawRect(
                                color = color,
                                topLeft = Offset(x, size.height - bottom - h),
                                size = Size(colW * 0.86f, h),
                            )
                        }
                    }
                }
            }
        }
        if (chartType == "pie") {
            val values = series.firstOrNull()?.values.orEmpty()
            val total = values.sum()
            Column(
                Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                values.forEachIndexed { i, v ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(palette[i % palette.size]))
                        Spacer(Modifier.width(6.dp))
                        val lb = labels.getOrElse(i) { "${i + 1}" }
                        val pct = if (total > 0f) v / total * 100f else 0f
                        CouiText(
                            text = "$lb ${scalarText(v)} (${pct.toInt()}%)",
                            kind = CouiTextKind.GroupFooter,
                            color = cs.onSurfaceVariant,
                        )
                    }
                }
            }
        } else {
            Column(
                Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                series.forEachIndexed { si, s ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).clip(CircleShape).background(palette[si % palette.size]))
                        Spacer(Modifier.width(6.dp))
                        CouiText(
                            text = s.name.ifBlank { "系列 ${si + 1}" },
                            kind = CouiTextKind.GroupFooter,
                            color = cs.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        if (labels.isNotEmpty() && chartType != "pie") {
            val shown = if (labels.size > 8) listOf(labels.first(), "…", labels.last()) else labels
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                shown.forEach { lb ->
                    CouiText(
                        text = lb,
                        kind = CouiTextKind.GroupFooter,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        val info = listOfNotNull(
            unit.takeIf { it.isNotBlank() }?.let { "单位 $it" },
            updated.takeIf { it.isNotBlank() }?.let { "更新于 $it" },
        ).joinToString(" · ")
        if (info.isNotBlank()) {
            CouiText(
                text = info,
                kind = CouiTextKind.GroupFooter,
                color = cs.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = CouiPageDefaults.rowPadding, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun AiTableBody(card: AiCardSpec) {
    val cs = CouiTheme.colorScheme
    val data = card.data
    val columns = remember(card.raw) {
        aiStrings(data.aiArr("columns")).filter { it.isNotBlank() }.ifEmpty {
            data.aiArr("rows")?.optJSONObject(0)?.keys()?.asSequence()?.toList().orEmpty()
        }
    }
    val rows = remember(card.raw) {
        val out = ArrayList<List<String>>()
        data.aiArr("rows")?.let { a ->
            for (i in 0 until a.length()) {
                when (val r = a.opt(i)) {
                    is JSONArray -> out.add(List(columns.size) { ci -> scalarText(r.opt(ci)).trim() })
                    is JSONObject -> out.add(columns.map { c -> scalarText(r.opt(c)).trim() })
                }
            }
        }
        out
    }
    if (columns.isEmpty() || rows.isEmpty()) {
        CouiText(
            text = "暂无表格数据",
            kind = CouiTextKind.GroupFooter,
            color = cs.onSurfaceVariant,
            modifier = Modifier.padding(
                horizontal = CouiPageDefaults.rowPadding,
                vertical = CouiPageDefaults.contentPadding,
            ),
        )
        return
    }
    fun unitsOf(raw: String): Float {
        var w = 0f
        var i = 0
        while (i < raw.length) {
            val cp = raw.codePointAt(i)
            w += if (cp > 0x2E7F) 2f else 1f
            i += Character.charCount(cp)
        }
        return w
    }
    val numericRe = remember { Regex("^[¥$€￥+-]?[0-9][0-9,]*(\\.[0-9]+)?%?$") }
    val natural = remember(card.raw) {
        List(columns.size) { ci ->
            var mx = unitsOf(columns.getOrNull(ci).orEmpty())
            rows.forEach { r ->
                val u = unitsOf(r.getOrNull(ci).orEmpty())
                if (u > mx) mx = u
            }
            (mx * 7.2f + 16f).coerceIn(56f, 260f)
        }
    }
    val numeric = remember(card.raw) {
        List(columns.size) { ci ->
            val cells = rows.map { it.getOrNull(ci).orEmpty() }.filter { it.isNotBlank() }
            cells.isNotEmpty() && cells.all { it == "-" || it == "—" || numericRe.matches(it) }
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val needed = natural.sum() + 8f * (natural.size - 1) + 32f
        val scrollable = needed > maxWidth.value + 6f
        val contentWidth = if (scrollable) needed.dp else maxWidth
        Box(if (scrollable) Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()) else Modifier.fillMaxWidth()) {
            Column(Modifier.width(contentWidth).padding(horizontal = 8.dp)) {
                AiTableRow(columns, natural, numeric, scrollable, true)
                rows.forEach { r ->
                    Divider()
                    AiTableRow(r, natural, numeric, scrollable, false)
                }
            }
        }
    }
}

@Composable
private fun AiTableRow(
    cells: List<String>,
    natural: List<Float>,
    numeric: List<Boolean>,
    scrollable: Boolean,
    header: Boolean,
) {
    val cs = CouiTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = if (header) 9.dp else 8.dp),
    ) {
        natural.forEachIndexed { ci, nat ->
            if (ci > 0) Spacer(Modifier.width(8.dp))
            val m = if (scrollable) Modifier.width(nat.dp) else Modifier.weight(nat)
            CouiText(
                text = cells.getOrNull(ci).orEmpty(),
                kind = if (header) CouiTextKind.GroupTitle else CouiTextKind.ItemSummary,
                color = if (header) cs.onSurfaceVariant else cs.onSurface,
                textAlign = if (numeric.getOrElse(ci) { false }) TextAlign.End else TextAlign.Start,
                modifier = m,
            )
        }
    }
}

@Composable
private fun AiPredictionBody(card: AiCardSpec) {
    val cs = CouiTheme.colorScheme
    val data = card.data
    val range = data.aiStr("range").ifBlank { data.aiStr("period") }
    val probability = data.aiStr("probability")
    val confidence = data.aiStr("confidence")
    val horizon = data.aiStr("horizon")
    val basis = data.aiStr("basis")
    val note = data.aiStr("note")
    val kind = data.aiStr("kind").lowercase()
    val kindLabel = when (kind) {
        "official" -> "官方消息"
        "fact", "known", "verified" -> "已知事实"
        else -> "AI 推测"
    }
    val toneName = when (kind) {
        "official" -> "green"
        "fact", "known", "verified" -> "blue"
        else -> "orange"
    }
    val speculative = kind != "official" && kind != "fact" && kind != "known" && kind != "verified"
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.padding(
                start = CouiPageDefaults.rowPadding,
                end = CouiPageDefaults.rowPadding,
                top = CouiPageDefaults.contentPadding,
            ),
        ) {
            AiPill(kindLabel, aiToneColor(toneName))
        }
        if (speculative) {
            CouiText(
                text = "以下内容为模型推测，不是官方事实",
                kind = CouiTextKind.GroupFooter,
                color = aiToneColor("orange"),
                modifier = Modifier.padding(
                    start = CouiPageDefaults.rowPadding,
                    end = CouiPageDefaults.rowPadding,
                    top = 4.dp,
                ),
            )
        }
        if (range.isNotBlank()) {
            M3Text(
                text = range,
                color = cs.onSurface,
                fontSize = 22.sp,
                lineHeight = 28.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(
                    horizontal = CouiPageDefaults.rowPadding,
                    vertical = 6.dp,
                ),
            )
        }
        val metricPills = listOfNotNull(
            probability.takeIf { it.isNotBlank() }?.let { Pair("概率 $it", cs.accent) },
            confidence.takeIf { it.isNotBlank() }?.let { Pair("置信度 $it", aiToneColor("blue")) },
            horizon.takeIf { it.isNotBlank() }?.let { Pair("时间范围 $it", aiToneColor("orange")) },
        )
        if (metricPills.isNotEmpty()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                metricPills.forEach { (t, c) -> AiPill(t, c) }
            }
        }
        if (basis.isNotBlank()) {
            AiSectionTitle("预测依据")
            CouiText(
                text = basis,
                kind = CouiTextKind.ItemSummary,
                color = cs.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = CouiPageDefaults.rowPadding),
            )
        }
        if (note.isNotBlank()) {
            CouiText(
                text = note,
                kind = CouiTextKind.GroupFooter,
                color = cs.onSurfaceVariant,
                modifier = Modifier.padding(
                    horizontal = CouiPageDefaults.rowPadding,
                    vertical = 6.dp,
                ),
            )
        }
    }
}

@Composable
private fun AiResearchBody(card: AiCardSpec, expanded: Boolean) {
    val cs = CouiTheme.colorScheme
    val data = card.data
    val abstract = data.aiStr("abstract").ifBlank { data.aiStr("summary") }
    val findings = remember(card.raw) { aiStringItems(data.aiArr("findings")) }
    val sections = remember(card.raw) {
        (data.aiArr("sections") ?: JSONArray()).aiObjects().mapNotNull { o ->
            val t = o.aiStr("title")
            val b = o.aiStr("body")
            if (t.isBlank() && b.isBlank()) null else Pair(t, b)
        }
    }
    Column(Modifier.fillMaxWidth()) {
        if (abstract.isNotBlank()) {
            CouiText(
                text = abstract,
                kind = CouiTextKind.ItemSummary,
                color = cs.onSurface,
                modifier = Modifier.padding(
                    horizontal = CouiPageDefaults.rowPadding,
                    vertical = CouiPageDefaults.contentPadding,
                ),
            )
        } else if (findings.isEmpty() && card.description.isNotBlank()) {
            CouiText(
                text = card.description,
                kind = CouiTextKind.ItemSummary,
                color = cs.onSurfaceVariant,
                modifier = Modifier.padding(
                    horizontal = CouiPageDefaults.rowPadding,
                    vertical = CouiPageDefaults.contentPadding,
                ),
            )
        }
        if (findings.isNotEmpty()) {
            AiSectionTitle("关键发现")
            Box(Modifier.padding(horizontal = CouiPageDefaults.rowPadding)) {
                AiBullets(findings, cs.accent)
            }
        }
        if (sections.isNotEmpty()) {
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(animationSpec = AiCardSpringSize) + fadeIn(animationSpec = AiCardSpring),
                exit = shrinkVertically(animationSpec = AiCardSpringSize) + fadeOut(animationSpec = AiCardSpring),
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = CouiPageDefaults.rowPadding, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    sections.forEach { (t, b) ->
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            if (t.isNotBlank()) {
                                M3Text(
                                    text = t,
                                    color = cs.onSurface,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            if (b.isNotBlank()) {
                                CouiText(text = b, kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
            if (!expanded) {
                CouiText(
                    text = "点「展开」查看详细分析",
                    kind = CouiTextKind.GroupFooter,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = CouiPageDefaults.rowPadding, vertical = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun AiEvidenceBody(card: AiCardSpec) {
    val cs = CouiTheme.colorScheme
    val data = card.data
    val claim = data.aiStr("claim").ifBlank { card.description }
    val items = remember(card.raw) { (data.aiArr("items") ?: JSONArray()).aiObjects() }
    val verdict = data.aiStr("verdict")
    Column(Modifier.fillMaxWidth()) {
        if (claim.isNotBlank()) {
            AiSectionTitle("待证命题")
            CouiText(
                text = claim,
                kind = CouiTextKind.ItemValue,
                color = cs.onSurface,
                modifier = Modifier.padding(horizontal = CouiPageDefaults.rowPadding, vertical = 4.dp),
            )
            Divider()
        }
        items.forEachIndexed { idx, o ->
            if (idx > 0) Divider()
            val raw = o.aiStr("stance").ifBlank { o.aiStr("supports") }
            val label: String
            val toneName: String
            when (raw.lowercase()) {
                "yes", "support", "supports", "true", "pro", "支持" -> {
                    label = "支持"; toneName = "green"
                }
                "no", "refute", "refutes", "false", "con", "反驳", "反对" -> {
                    label = "反驳"; toneName = "red"
                }
                else -> {
                    label = "待证"; toneName = "orange"
                }
            }
            val text = o.aiStr("text").ifBlank { o.aiStr("fact") }.ifBlank { o.aiStr("claim") }
            val source = o.aiStr("source")
            val note = o.aiStr("note")
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = CouiPageDefaults.rowPadding, vertical = CouiPageDefaults.contentPadding),
                verticalAlignment = Alignment.Top,
            ) {
                AiPill(label, aiToneColor(toneName))
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (text.isNotBlank()) {
                        CouiText(text = text, kind = CouiTextKind.ItemSummary, color = cs.onSurface)
                    }
                    if (source.isNotBlank()) {
                        CouiText(text = source, kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
                    }
                    if (note.isNotBlank()) {
                        CouiText(text = note, kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
                    }
                }
            }
        }
        if (verdict.isNotBlank()) {
            AiSectionTitle("结论")
            CouiText(
                text = verdict,
                kind = CouiTextKind.ItemSummary,
                color = cs.onSurface,
                modifier = Modifier.padding(horizontal = CouiPageDefaults.rowPadding, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun AiProsConsBody(card: AiCardSpec) {
    val cs = CouiTheme.colorScheme
    val data = card.data
    val subject = data.aiStr("subject")
    val pros = remember(card.raw) { aiStringItems(data.aiArr("pros")) }
    val cons = remember(card.raw) { aiStringItems(data.aiArr("cons")) }
    if (pros.isEmpty() && cons.isEmpty()) {
        CouiText(
            text = "暂无优缺点数据",
            kind = CouiTextKind.GroupFooter,
            color = cs.onSurfaceVariant,
            modifier = Modifier.padding(
                horizontal = CouiPageDefaults.rowPadding,
                vertical = CouiPageDefaults.contentPadding,
            ),
        )
        return
    }
    Column(Modifier.fillMaxWidth()) {
        if (subject.isNotBlank()) {
            CouiText(
                text = subject,
                kind = CouiTextKind.ItemSummary,
                color = cs.onSurfaceVariant,
                modifier = Modifier.padding(
                    horizontal = CouiPageDefaults.rowPadding,
                    vertical = 6.dp,
                ),
            )
        }
        if (pros.isNotEmpty()) {
            AiSectionTitle("优点")
            val green = aiToneColor("green")
            pros.forEach { t ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = CouiPageDefaults.rowPadding, vertical = 3.dp),
                ) {
                    CouiText(
                        text = "+",
                        kind = CouiTextKind.ItemTitle,
                        color = green,
                        modifier = Modifier.width(16.dp),
                    )
                    CouiText(
                        text = t,
                        kind = CouiTextKind.ItemSummary,
                        color = cs.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        if (cons.isNotEmpty()) {
            AiSectionTitle("缺点")
            val red = aiToneColor("red")
            cons.forEach { t ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = CouiPageDefaults.rowPadding, vertical = 3.dp),
                ) {
                    CouiText(
                        text = "−",
                        kind = CouiTextKind.ItemTitle,
                        color = red,
                        modifier = Modifier.width(16.dp),
                    )
                    CouiText(
                        text = t,
                        kind = CouiTextKind.ItemSummary,
                        color = cs.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun AiDecisionBody(card: AiCardSpec) {
    val cs = CouiTheme.colorScheme
    val data = card.data
    val question = data.aiStr("question")
    val options = remember(card.raw) { (data.aiArr("options") ?: JSONArray()).aiObjects() }
    val recommendation = data.aiStr("recommendation")
    val reason = data.aiStr("reason")
    Column(Modifier.fillMaxWidth()) {
        if (question.isNotBlank()) {
            CouiText(
                text = question,
                kind = CouiTextKind.ItemSummary,
                color = cs.onSurfaceVariant,
                modifier = Modifier.padding(
                    horizontal = CouiPageDefaults.rowPadding,
                    vertical = 6.dp,
                ),
            )
        }
        val green = aiToneColor("green")
        val red = aiToneColor("red")
        options.forEachIndexed { idx, o ->
            if (idx > 0) Divider()
            val name = o.aiStr("name").ifBlank { o.aiStr("title") }
            val score = if (o.has("score") && !o.isNull("score")) scalarText(o.opt("score")) else ""
            val recommended = o.optBoolean("recommended", false) || o.aiStr("recommended").lowercase() == "true"
            val pros = aiStringItems(o.optJSONArray("pros"))
            val cons = aiStringItems(o.optJSONArray("cons"))
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = CouiPageDefaults.rowPadding, vertical = CouiPageDefaults.contentPadding),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    CouiText(
                        text = name,
                        kind = CouiTextKind.ItemTitle,
                        color = cs.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    if (recommended) AiPill("推荐", green)
                    if (score.isNotBlank()) AiPill(score, cs.accent)
                }
                pros.forEach { p ->
                    CouiText(text = "+ $p", kind = CouiTextKind.GroupFooter, color = green)
                }
                cons.forEach { c ->
                    CouiText(text = "− $c", kind = CouiTextKind.GroupFooter, color = red)
                }
            }
        }
        if (recommendation.isNotBlank() || reason.isNotBlank()) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp)
                    .clip(CouiShape(12.dp, 3f))
                    .background(cs.accent.copy(alpha = 0.08f))
                    .padding(12.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (recommendation.isNotBlank()) {
                        M3Text(
                            text = "建议：$recommendation",
                            color = cs.onSurface,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    if (reason.isNotBlank()) {
                        CouiText(text = reason, kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun AiWorkflowBody(card: AiCardSpec) {
    val cs = CouiTheme.colorScheme
    val data = card.data
    val steps = remember(card.raw) { (data.aiArr("steps") ?: JSONArray()).aiObjects() }
    if (steps.isEmpty()) {
        CouiText(
            text = "暂无流程步骤",
            kind = CouiTextKind.GroupFooter,
            color = cs.onSurfaceVariant,
            modifier = Modifier.padding(
                horizontal = CouiPageDefaults.rowPadding,
                vertical = CouiPageDefaults.contentPadding,
            ),
        )
        return
    }
    val green = aiToneColor("green")
    Column(Modifier.fillMaxWidth()) {
        steps.forEachIndexed { i, o ->
            val title = o.aiStr("title").ifBlank { o.aiStr("name") }
            val desc = o.aiStr("description").ifBlank { o.aiStr("desc") }
            val status = o.aiStr("status").lowercase()
            val owner = o.aiStr("owner")
            val substeps = remember(card.raw, i) { aiStringItems(o.optJSONArray("substeps")) }
            val isDone = status == "done" || status == "completed" || status == "finished"
            val isActive = status == "active" || status == "in_progress" || status == "doing"
            val tone = when {
                isDone -> green
                isActive -> cs.accent
                else -> cs.onSurfaceVariant.copy(alpha = 0.45f)
            }
            val pillTone = when {
                isDone -> green
                isActive -> cs.accent
                else -> cs.onSurfaceVariant
            }
            val statusLabel = when {
                isDone -> "已完成"
                isActive -> "进行中"
                status == "pending" || status == "todo" || status == "waiting" -> "待开始"
                status.isNotBlank() -> "待开始"
                else -> ""
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(
                        start = CouiPageDefaults.rowPadding,
                        end = CouiPageDefaults.rowPadding,
                        top = CouiPageDefaults.contentPadding,
                        bottom = CouiPageDefaults.contentPadding,
                    ),
                verticalAlignment = Alignment.Top,
            ) {
                Box(
                    Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(tone),
                    contentAlignment = Alignment.Center,
                ) {
                    M3Text(
                        text = "${i + 1}",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        CouiText(
                            text = title,
                            kind = CouiTextKind.ItemSummary,
                            color = cs.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        if (statusLabel.isNotBlank()) AiPill(statusLabel, pillTone)
                    }
                    if (desc.isNotBlank()) {
                        CouiText(text = desc, kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
                    }
                    if (substeps.isNotEmpty()) {
                        AiBullets(substeps, cs.accent)
                    }
                    if (owner.isNotBlank()) {
                        CouiText(
                            text = "负责：$owner",
                            kind = CouiTextKind.GroupFooter,
                            color = cs.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AiDashboardBody(card: AiCardSpec) {
    val cs = CouiTheme.colorScheme
    val data = card.data
    val metrics = remember(card.raw) { (data.aiArr("metrics") ?: JSONArray()).aiObjects() }
    val note = data.aiStr("note")
    if (metrics.isEmpty() && note.isBlank()) {
        CouiText(
            text = "暂无指标数据",
            kind = CouiTextKind.GroupFooter,
            color = cs.onSurfaceVariant,
            modifier = Modifier.padding(
                horizontal = CouiPageDefaults.rowPadding,
                vertical = CouiPageDefaults.contentPadding,
            ),
        )
        return
    }
    Column(Modifier.fillMaxWidth()) {
        metrics.chunked(2).forEachIndexed { rowIdx, rowItems ->
            if (rowIdx > 0) Divider()
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(
                        horizontal = CouiPageDefaults.rowPadding,
                        vertical = CouiPageDefaults.contentPadding,
                    ),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                rowItems.forEach { o ->
                    val label = o.aiStr("label").ifBlank { o.aiStr("name") }
                    val value = scalarText(o.opt("value"))
                    val unit = o.aiStr("unit")
                    val delta = o.aiStr("delta")
                    val trend = o.aiStr("trend").lowercase()
                    val toneName = o.aiStr("tone")
                    val toneColor = when {
                        toneName.isNotBlank() -> aiToneColor(toneName)
                        trend == "up" -> aiToneColor("green")
                        trend == "down" -> aiToneColor("red")
                        else -> cs.onSurfaceVariant
                    }
                    Column(
                        Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (label.isNotBlank()) {
                            CouiText(
                                text = label,
                                kind = CouiTextKind.GroupFooter,
                                color = cs.onSurfaceVariant,
                            )
                        }
                        M3Text(
                            text = value + unit,
                            color = cs.onSurface,
                            fontSize = 20.sp,
                            lineHeight = 26.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (delta.isNotBlank()) {
                            val arrow = when (trend) {
                                "up" -> "↑"
                                "down" -> "↓"
                                else -> ""
                            }
                            AiPill(arrow + delta, toneColor)
                        }
                    }
                }
                if (rowItems.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        if (note.isNotBlank()) {
            Divider()
            CouiText(
                text = note,
                kind = CouiTextKind.GroupFooter,
                color = cs.onSurfaceVariant,
                modifier = Modifier.padding(
                    horizontal = CouiPageDefaults.rowPadding,
                    vertical = 8.dp,
                ),
            )
        }
    }
}

// ───────────────────────────── 第三批：10 种补充卡片 body ─────────────────────────────

@Composable
private fun AiProfileBody(card: AiCardSpec) {
    val cs = CouiTheme.colorScheme
    val data = card.data
    val name = data.aiStr("name")
    val role = data.aiStr("role")
    val tags = aiStringItems(data.aiArr("tags"))
    val attrs = remember(card.raw) { (data.aiArr("attributes") ?: JSONArray()).aiObjects() }
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = CouiPageDefaults.rowPadding, vertical = CouiPageDefaults.contentPadding),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(cs.accent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                M3Text(
                    text = (name.firstOrNull() ?: '?').toString(),
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = cs.accent,
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                CouiText(
                    text = name.ifBlank { card.title },
                    kind = CouiTextKind.ItemTitle,
                    color = cs.onSurface,
                )
                if (role.isNotBlank()) {
                    CouiText(text = role, kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
                }
            }
        }
        if (tags.isNotEmpty()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = CouiPageDefaults.rowPadding),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                tags.take(5).forEach { t -> AiPill(t, cs.accent) }
            }
        }
        if (attrs.isNotEmpty()) {
            Divider()
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = CouiPageDefaults.rowPadding, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                attrs.forEach { o ->
                    val label = o.aiStr("label").ifBlank { o.aiStr("name") }
                    val value = o.aiStr("value")
                    if (label.isNotBlank() || value.isNotBlank()) AiKV(label, value)
                }
            }
        }
    }
}

@Composable
private fun AiFeatureBody(card: AiCardSpec) {
    val cs = CouiTheme.colorScheme
    val items = remember(card.raw) { (card.data.aiArr("items") ?: JSONArray()).aiObjects() }
    if (items.isEmpty()) {
        CouiText(
            text = "暂无功能项",
            kind = CouiTextKind.GroupFooter,
            color = cs.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = CouiPageDefaults.rowPadding, vertical = CouiPageDefaults.contentPadding),
        )
        return
    }
    Column(Modifier.fillMaxWidth()) {
        items.forEachIndexed { i, o ->
            val name = o.aiStr("name").ifBlank { o.aiStr("title") }
            val desc = o.aiStr("desc").ifBlank { o.aiStr("description") }
            val status = o.aiStr("status")
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(
                        horizontal = CouiPageDefaults.rowPadding,
                        vertical = CouiPageDefaults.contentPadding - 2.dp,
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CouiText(
                            text = name,
                            kind = CouiTextKind.ItemSummary,
                            color = cs.onSurface,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (status.isNotBlank()) {
                            Spacer(Modifier.width(6.dp))
                            val s = status.trim().lowercase()
                            val (label, toneName) = when (s) {
                                "on", "true", "enabled", "可用", "启用" -> "可用" to "green"
                                "beta", "测试", "test" -> "测试" to "orange"
                                "off", "disabled", "停用", "不可用" -> "已关闭" to ""
                                else -> status to ""
                            }
                            AiPill(label, aiToneColor(toneName))
                        }
                    }
                    if (desc.isNotBlank()) {
                        CouiText(text = desc, kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
                    }
                }
            }
            if (i < items.lastIndex) Divider()
        }
    }
}

@Composable
private fun AiRecommendationBody(card: AiCardSpec) {
    val cs = CouiTheme.colorScheme
    val items = remember(card.raw) { (card.data.aiArr("items") ?: JSONArray()).aiObjects() }
    if (items.isEmpty()) {
        CouiText(
            text = "暂无推荐",
            kind = CouiTextKind.GroupFooter,
            color = cs.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = CouiPageDefaults.rowPadding, vertical = CouiPageDefaults.contentPadding),
        )
        return
    }
    Column(Modifier.fillMaxWidth()) {
        items.forEachIndexed { i, o ->
            val name = o.aiStr("name").ifBlank { o.aiStr("title") }
            val reason = o.aiStr("reason")
            val priority = o.aiStr("priority")
            val scenario = o.aiStr("scenario")
            val pros = aiStringItems(o.optJSONArray("pros"))
            val cons = aiStringItems(o.optJSONArray("cons"))
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = CouiPageDefaults.rowPadding, vertical = CouiPageDefaults.contentPadding),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CouiText(
                        text = "${i + 1}",
                        kind = CouiTextKind.ItemValue,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.width(20.dp),
                    )
                    CouiText(
                        text = name,
                        kind = CouiTextKind.ItemTitle,
                        color = cs.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    if (priority.isNotBlank()) {
                        val tone = when {
                            priority.contains("高") || priority.contains("1") -> aiToneColor("green")
                            priority.contains("中") || priority.contains("2") -> aiToneColor("orange")
                            priority.contains("低") || priority.contains("3") -> aiToneColor("")
                            else -> cs.accent
                        }
                        AiPill(priority, tone)
                    }
                }
                if (reason.isNotBlank()) {
                    CouiText(
                        text = reason,
                        kind = CouiTextKind.ItemSummary,
                        color = cs.onSurface,
                        modifier = Modifier.padding(start = 20.dp),
                    )
                }
                if (scenario.isNotBlank()) {
                    CouiText(
                        text = "适用：$scenario",
                        kind = CouiTextKind.GroupFooter,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(start = 20.dp),
                    )
                }
                pros.forEach { p ->
                    CouiText(
                        text = "+ $p",
                        kind = CouiTextKind.GroupFooter,
                        color = aiToneColor("green"),
                        modifier = Modifier.padding(start = 20.dp),
                    )
                }
                cons.forEach { c ->
                    CouiText(
                        text = "− $c",
                        kind = CouiTextKind.GroupFooter,
                        color = aiToneColor("red"),
                        modifier = Modifier.padding(start = 20.dp),
                    )
                }
            }
            if (i < items.lastIndex) Divider()
        }
    }
}

@Composable
private fun AiCodeBody(card: AiCardSpec, expanded: Boolean, onCopy: (String) -> Unit) {
    val cs = CouiTheme.colorScheme
    val data = card.data
    val lang = data.aiStr("language").ifBlank { data.aiStr("lang") }.ifBlank { "code" }
    val code = data.aiStr("code")
    val filename = data.aiStr("filename")
    if (code.isBlank()) {
        CouiText(
            text = "暂无代码",
            kind = CouiTextKind.GroupFooter,
            color = cs.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = CouiPageDefaults.rowPadding, vertical = CouiPageDefaults.contentPadding),
        )
        return
    }
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = CouiPageDefaults.rowPadding, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CouiText(
                text = listOfNotNull(filename.takeIf { it.isNotBlank() }, lang).joinToString(" · "),
                kind = CouiTextKind.GroupTitle,
                color = cs.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            AiAction("复制") { onCopy(code) }
        }
        val lines = remember(code) { code.lines() }
        val shown = if (expanded || lines.size <= 12) code else lines.take(10).joinToString("\n")
        val isDark = CouiTheme.isDark
        val highlighted = remember(shown, lang, isDark) { highlightCode(shown, lang, isDark) }
        Box(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = CouiPageDefaults.rowPadding, vertical = 6.dp),
        ) {
            M3Text(
                text = highlighted,
                color = cs.onSurface,
                fontFamily = FontFamily.Monospace,
                fontSize = 12.5.sp,
                lineHeight = 18.sp,
                softWrap = false,
            )
        }
        if (lines.size > 12 && !expanded) {
            CouiText(
                text = "共 ${lines.size} 行 · 点「展开」查看全部",
                kind = CouiTextKind.GroupFooter,
                color = cs.onSurfaceVariant,
                modifier = Modifier.padding(
                    start = CouiPageDefaults.rowPadding,
                    end = CouiPageDefaults.rowPadding,
                    bottom = 8.dp,
                ),
            )
        }
    }
}

private fun aiFileExt(o: JSONObject): String {
    val direct = o.aiStr("format").ifBlank { o.aiStr("type") }.ifBlank { o.aiStr("ext") }
    if (direct.isNotBlank()) return direct.removePrefix(".").uppercase().take(4)
    val name = o.aiStr("name")
    val suffix = name.substringAfterLast('.', "").trim()
    return if (suffix.isNotBlank() && suffix.length <= 8) suffix.uppercase().take(4) else "FILE"
}

@Composable
private fun AiFileBody(card: AiCardSpec, onCopy: (String) -> Unit) {
    val cs = CouiTheme.colorScheme
    val items = remember(card.raw) {
        val a = card.data.aiArr("items")
        if (a != null && a.length() > 0) a.aiObjects()
        else (card.data.aiArr("files") ?: JSONArray()).aiObjects()
    }
    if (items.isEmpty()) {
        CouiText(
            text = "暂无文件",
            kind = CouiTextKind.GroupFooter,
            color = cs.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = CouiPageDefaults.rowPadding, vertical = CouiPageDefaults.contentPadding),
        )
        return
    }
    Column(Modifier.fillMaxWidth()) {
        items.forEachIndexed { i, o ->
            val name = o.aiStr("name").ifBlank { o.aiStr("filename") }
            val format = o.aiStr("format").ifBlank { o.aiStr("type") }
            val size = o.aiStr("size")
            val status = o.aiStr("status")
            val path = o.aiStr("path")
            val url = o.aiStr("url")
            val ext = aiFileExt(o)
            val metaParts = listOfNotNull(
                format.uppercase().takeIf { it.isNotBlank() },
                size.takeIf { it.isNotBlank() },
                status.takeIf { it.isNotBlank() },
            )
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(
                        horizontal = CouiPageDefaults.rowPadding,
                        vertical = CouiPageDefaults.contentPadding - 2.dp,
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CouiShape(10.dp, 3f))
                        .background(cs.onSurface.copy(alpha = 0.06f)),
                    contentAlignment = Alignment.Center,
                ) {
                    M3Text(
                        text = ext,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = cs.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    CouiText(
                        text = name,
                        kind = CouiTextKind.ItemSummary,
                        color = cs.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (metaParts.isNotEmpty()) {
                        CouiText(
                            text = metaParts.joinToString(" · "),
                            kind = CouiTextKind.GroupFooter,
                            color = cs.onSurfaceVariant,
                        )
                    }
                }
                if (path.isNotBlank()) AiAction("复制路径") { onCopy(path) }
                if (url.isNotBlank()) AiAction("复制链接") { onCopy(url) }
            }
            if (i < items.lastIndex) Divider()
        }
    }
}

@Composable
private fun AiMediaBody(card: AiCardSpec, onCopy: (String) -> Unit) {
    val cs = CouiTheme.colorScheme
    val items = remember(card.raw) {
        val a = card.data.aiArr("items")
        if (a != null && a.length() > 0) a.aiObjects()
        else (card.data.aiArr("images") ?: JSONArray()).aiObjects()
    }
    if (items.isEmpty()) {
        CouiText(
            text = "暂无媒体",
            kind = CouiTextKind.GroupFooter,
            color = cs.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = CouiPageDefaults.rowPadding, vertical = CouiPageDefaults.contentPadding),
        )
        return
    }
    Column(Modifier.fillMaxWidth()) {
        items.forEachIndexed { i, o ->
            val url = o.aiStr("url")
            val path = o.aiStr("path")
            val caption = o.aiStr("caption")
            val type = o.aiStr("type").lowercase()
            val aspect = o.aiStr("aspect").toFloatOrNull()?.takeIf { it > 0.3f && it < 3f } ?: (16f / 9f)
            val model: Any? = when {
                url.isNotBlank() -> url
                path.isNotBlank() && File(path).exists() -> File(path)
                else -> null
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(
                        horizontal = CouiPageDefaults.rowPadding,
                        vertical = CouiPageDefaults.contentPadding - 2.dp,
                    ),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (model != null) {
                    AsyncImage(
                        model = model,
                        contentDescription = caption.takeIf { it.isNotBlank() },
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(aspect)
                            .clip(CouiShape(12.dp, 3f)),
                    )
                } else {
                    CouiText(
                        text = "无可用媒体（未提供真实地址）",
                        kind = CouiTextKind.GroupFooter,
                        color = cs.onSurfaceVariant,
                    )
                }
                if (caption.isNotBlank()) {
                    CouiText(text = caption, kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
                }
                if ((type == "video" || type == "audio") && url.isNotBlank()) {
                    AiAction("复制链接") { onCopy(url) }
                }
            }
            if (i < items.lastIndex) Divider()
        }
    }
}

@Composable
private fun AiCalendarBody(card: AiCardSpec) {
    val cs = CouiTheme.colorScheme
    val data = card.data
    val month = data.aiStr("month")
    val events = remember(card.raw) { (data.aiArr("events") ?: JSONArray()).aiObjects() }
    if (month.isNotBlank()) AiSectionTitle(month)
    if (events.isEmpty()) {
        CouiText(
            text = "暂无日程",
            kind = CouiTextKind.GroupFooter,
            color = cs.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = CouiPageDefaults.rowPadding, vertical = CouiPageDefaults.contentPadding),
        )
        return
    }
    val grouped = LinkedHashMap<String, MutableList<JSONObject>>()
    events.forEach { o ->
        val date = o.aiStr("date")
        grouped.getOrPut(date) { ArrayList() }.add(o)
    }
    Column(Modifier.fillMaxWidth()) {
        var firstGroup = true
        grouped.forEach { (date, list) ->
            if (!firstGroup) Divider()
            firstGroup = false
            if (date.isNotBlank()) {
                Row(Modifier.padding(horizontal = CouiPageDefaults.rowPadding, vertical = 4.dp)) {
                    AiPill(date, cs.accent)
                }
            }
            list.forEachIndexed { idx, o ->
                val time = o.aiStr("time")
                val title = o.aiStr("title").ifBlank { o.aiStr("name") }
                val note = o.aiStr("note")
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = CouiPageDefaults.rowPadding, vertical = 4.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    if (time.isNotBlank()) {
                        CouiText(
                            text = time,
                            kind = CouiTextKind.ItemValue,
                            color = cs.accent,
                            modifier = Modifier.width(52.dp),
                        )
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        CouiText(text = title, kind = CouiTextKind.ItemSummary, color = cs.onSurface)
                        if (note.isNotBlank()) {
                            CouiText(text = note, kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
                        }
                    }
                }
                if (idx < list.lastIndex) Divider()
            }
        }
    }
}

@Composable
private fun AiMapBody(card: AiCardSpec) {
    val cs = CouiTheme.colorScheme
    val places = remember(card.raw) { (card.data.aiArr("places") ?: JSONArray()).aiObjects() }
    if (places.isEmpty()) {
        CouiText(
            text = "暂无地点信息",
            kind = CouiTextKind.GroupFooter,
            color = cs.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = CouiPageDefaults.rowPadding, vertical = CouiPageDefaults.contentPadding),
        )
        return
    }
    Column(Modifier.fillMaxWidth()) {
        places.forEachIndexed { i, o ->
            val name = o.aiStr("name").ifBlank { o.aiStr("title") }
            val address = o.aiStr("address")
            val note = o.aiStr("note")
            val hasLat = o.has("lat") && !o.isNull("lat")
            val hasLng = o.has("lng") && !o.isNull("lng")
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(
                        horizontal = CouiPageDefaults.rowPadding,
                        vertical = CouiPageDefaults.contentPadding - 2.dp,
                    ),
                verticalAlignment = Alignment.Top,
            ) {
                Box(
                    Modifier
                        .padding(top = 6.dp)
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(cs.accent),
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    CouiText(text = name, kind = CouiTextKind.ItemSummary, color = cs.onSurface)
                    if (address.isNotBlank()) {
                        CouiText(text = address, kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
                    }
                    if (hasLat && hasLng) {
                        CouiText(
                            text = "${o.opt("lat")}, ${o.opt("lng")}",
                            kind = CouiTextKind.GroupFooter,
                            color = cs.onSurfaceVariant,
                        )
                    }
                    if (note.isNotBlank()) {
                        CouiText(text = note, kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
                    }
                }
            }
            if (i < places.lastIndex) Divider()
        }
    }
}

@Composable
private fun AiFormBody(card: AiCardSpec, onCopy: (String) -> Unit) {
    val cs = CouiTheme.colorScheme
    val data = card.data
    val fields = remember(card.raw) { (data.aiArr("fields") ?: JSONArray()).aiObjects() }
    if (fields.isEmpty()) {
        CouiText(
            text = "暂无表单字段",
            kind = CouiTextKind.GroupFooter,
            color = cs.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = CouiPageDefaults.rowPadding, vertical = CouiPageDefaults.contentPadding),
        )
        return
    }
    fun keyOf(f: JSONObject, i: Int): String =
        f.optString("id").ifBlank { f.optString("name").ifBlank { "f$i" } }

    val values = remember(card.raw) {
        mutableStateMapOf<String, String>().apply {
            for (i in fields.indices) {
                val f = fields[i]
                put(keyOf(f, i), f.optString("value"))
            }
        }
    }
    var submitted by remember(card.raw) { mutableStateOf(false) }
    val chatSend = LocalChatSend.current
    val submitLabel = data.aiStr("submitLabel")
    val result = buildString {
        for (i in fields.indices) {
            val f = fields[i]
            val key = keyOf(f, i)
            val label = f.optString("label").ifBlank { key }
            append(label).append(": ").append(values[key].orEmpty()).append('\n')
        }
    }.trim()

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        fields.forEachIndexed { i, f ->
            val key = keyOf(f, i)
            val label = f.aiStr("label")
            val type = f.aiStr("type").ifBlank { "text" }.lowercase()
            val placeholder = f.aiStr("placeholder")
            val options = aiStringItems(f.optJSONArray("options"))
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = CouiPageDefaults.rowPadding, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (label.isNotBlank()) {
                    CouiText(text = label, kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
                }
                if (type == "select") {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        options.forEach { opt ->
                            val selected = values[key] == opt
                            Box(
                                Modifier
                                    .clip(CouiShape(50.dp, 3f))
                                    .background(
                                        if (selected) cs.accent.copy(alpha = 0.16f)
                                        else cs.onSurface.copy(alpha = 0.06f),
                                    )
                                    .clickable(enabled = !submitted) {
                                        values[key] = opt
                                        submitted = false
                                    }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                            ) {
                                CouiText(
                                    text = opt,
                                    kind = CouiTextKind.GroupFooter,
                                    color = if (selected) cs.accent else cs.onSurfaceVariant,
                                )
                            }
                        }
                    }
                } else {
                    BasicTextField(
                        value = values[key].orEmpty(),
                        onValueChange = { if (!submitted) values[key] = it },
                        singleLine = true,
                        enabled = !submitted,
                        textStyle = TextStyle(color = cs.onSurface, fontSize = 14.sp),
                        cursorBrush = SolidColor(cs.accent),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(CouiShape(10.dp, 3f))
                            .background(cs.onSurface.copy(alpha = 0.05f))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        decorationBox = { inner ->
                            Box {
                                if (values[key].isNullOrEmpty()) {
                                    CouiText(
                                        text = placeholder.ifBlank { "请输入" },
                                        kind = CouiTextKind.ItemSummary,
                                        color = cs.onSurfaceVariant.copy(alpha = 0.6f),
                                    )
                                }
                                inner()
                            }
                        },
                    )
                }
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = CouiPageDefaults.rowPadding, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!submitted) {
                InlineCardButton(text = submitLabel.ifBlank { "提交" }) {
                    submitted = true
                    val payload = buildString {
                        append("【表单提交】").append(card.title.ifBlank { "表单" })
                        if (result.isNotBlank()) {
                            result.lines().forEach { line -> append("\n- ").append(line) }
                        }
                    }
                    chatSend?.invoke(payload)
                }
            } else {
                AiPill("已提交", aiToneColor("green"))
                Spacer(Modifier.width(8.dp))
                AiAction("重新填写") { submitted = false }
                AiAction("复制结果") { onCopy(result) }
            }
        }
        if (submitted) {
            CouiText(
                text = result,
                kind = CouiTextKind.GroupFooter,
                color = cs.onSurfaceVariant,
                modifier = Modifier.padding(
                    start = CouiPageDefaults.rowPadding,
                    end = CouiPageDefaults.rowPadding,
                    bottom = 8.dp,
                ),
            )
        }
    }
}

@Composable
private fun AiBentoBody(card: AiCardSpec) {
    val cs = CouiTheme.colorScheme
    val modules = remember(card.raw) { (card.data.aiArr("modules") ?: JSONArray()).aiObjects() }
    if (modules.isEmpty()) {
        CouiText(
            text = "暂无模块",
            kind = CouiTextKind.GroupFooter,
            color = cs.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = CouiPageDefaults.rowPadding, vertical = CouiPageDefaults.contentPadding),
        )
        return
    }
    Column(Modifier.fillMaxWidth()) {
        modules.chunked(2).forEach { rowModules ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                rowModules.forEach { m ->
                    val title = m.aiStr("title")
                    val value = m.aiStr("value")
                    val unit = m.aiStr("unit")
                    val text = m.aiStr("text")
                    val items = aiStringItems(m.optJSONArray("items"))
                    Column(
                        Modifier
                            .weight(1f)
                            .clip(CouiShape(14.dp, 3f))
                            .background(cs.onSurface.copy(alpha = 0.05f))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        if (title.isNotBlank()) {
                            CouiText(text = title, kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
                        }
                        if (value.isNotBlank()) {
                            M3Text(
                                text = value + unit,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = cs.onSurface,
                            )
                        }
                        if (text.isNotBlank()) {
                            CouiText(text = text, kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant)
                        }
                        items.forEach { line ->
                            CouiText(text = "· $line", kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
                        }
                    }
                }
                if (rowModules.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}
