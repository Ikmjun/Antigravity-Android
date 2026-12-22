package com.agyapp.client

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text as M3Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itos.coui.layout.CouiPageDefaults
import com.itos.coui.layout.Divider
import com.itos.coui.shape.CouiShape
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text as CouiText
import com.itos.coui.theme.CouiColor
import com.itos.coui.theme.CouiTheme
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
    if (c.title.isNotBlank()) sb.append(c.title).append('\n')
    if (c.description.isNotBlank()) sb.append(c.description).append('\n')
    sb.append(c.raw)
    if (c.sources.isNotEmpty()) {
        sb.append("\n来源:\n")
        c.sources.forEachIndexed { i, s ->
            sb.append("${i + 1}. ${s.title}${if (s.url.isNotBlank()) " " + s.url else ""}\n")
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
            .padding(horizontal = 8.dp, vertical = 8.dp),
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
    onToggle: () -> Unit,
    onFavorite: () -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit,
) {
    val cs = CouiTheme.colorScheme
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = CouiPageDefaults.rowPadding, end = 8.dp, top = 8.dp),
        ) {
            CouiText(
                text = card.title.ifBlank { aiTypeLabel(card.type) },
                kind = CouiTextKind.ItemTitle,
                color = cs.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AiAction(if (favorite) "已收藏" else "收藏", onFavorite)
            AiAction("复制", onCopy)
            AiAction("分享", onShare)
            if (canExpand) AiAction(if (expanded) "收起" else "展开", onToggle)
        }
        Divider()
    }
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

@Composable
internal fun AiCardList(cards: List<AiCardSpec>, onCopy: (String) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        cards.forEachIndexed { idx, card ->
            AiCardItem(
                card,
                onCopy,
                Modifier.padding(
                    top = if (idx == 0) 6.dp else 8.dp,
                    bottom = if (idx == cards.lastIndex) 8.dp else 0.dp,
                ),
            )
        }
    }
}

@Composable
private fun AiCardItem(card: AiCardSpec, onCopy: (String) -> Unit, modifier: Modifier = Modifier) {
    val cs = CouiTheme.colorScheme
    val ctx = LocalContext.current
    val prefs = remember(ctx) { ctx.getSharedPreferences("agy", 0) }
    val favKey = "ai_card_fav:" + card.id.ifBlank { "h" + card.raw.hashCode() }
    var favorite by remember(favKey) { mutableStateOf(prefs.getBoolean(favKey, false)) }
    var expanded by remember(card.raw) { mutableStateOf(false) }
    val share = {
        runCatching {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, aiCardToText(card))
            }
            ctx.startActivity(Intent.createChooser(send, "分享卡片").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        Unit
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
    val canExpand = card.type == "expandable" && (card.data.aiArr("details")?.length() ?: 0) > 0
    InlineCard(modifier) {
        AiCardHead(
            card,
            expanded,
            canExpand,
            favorite,
            onToggle = { expanded = !expanded },
            onFavorite = {
                favorite = !favorite
                prefs.edit().putBoolean(favKey, favorite).apply()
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
                        runCatching { uri.openUri(s.url) }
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
