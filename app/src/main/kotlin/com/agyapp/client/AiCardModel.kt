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

internal val AI_CARD_ALIASES: Map<String, String> = buildMap {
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

internal fun aiCardFromJson(o: JSONObject): AiCardSpec {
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

internal fun hostOfUrl(url: String): String = runCatching {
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
