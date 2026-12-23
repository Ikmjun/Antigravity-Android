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
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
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

internal data class AiSeries(val name: String, val values: List<Float>)

internal fun aiStrings(a: JSONArray?): List<String> {
    if (a == null) return emptyList()
    val out = ArrayList<String>()
    for (i in 0 until a.length()) out.add(a.optString(i).trim())
    return out
}

internal fun aiStringItems(a: JSONArray?): List<String> {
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
internal fun aiPalette(): List<Color> {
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
internal fun AiSectionTitle(text: String) {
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
internal fun AiChartBody(card: AiCardSpec) {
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
internal fun AiTableBody(card: AiCardSpec) {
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
        val needed = natural.sum() + (natural.size - 1) + 16f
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
internal fun AiTableRow(
    cells: List<String>,
    natural: List<Float>,
    numeric: List<Boolean>,
    scrollable: Boolean,
    header: Boolean,
) {
    val cs = CouiTheme.colorScheme
    val lineColor = cs.outlineVariant
    Row(
        Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
    ) {
        natural.forEachIndexed { ci, nat ->
            if (ci > 0) {
                Box(
                    Modifier
                        .width(1.dp)
                        .fillMaxHeight()
                        .background(lineColor),
                )
            }
            val m = if (scrollable) Modifier.width(nat.dp) else Modifier.weight(nat)
            CouiText(
                text = cells.getOrNull(ci).orEmpty(),
                kind = if (header) CouiTextKind.GroupTitle else CouiTextKind.ItemSummary,
                color = if (header) cs.onSurfaceVariant else cs.onSurface,
                textAlign = if (numeric.getOrElse(ci) { false }) TextAlign.End else TextAlign.Start,
                modifier = m.padding(horizontal = 8.dp, vertical = if (header) 9.dp else 8.dp),
            )
        }
    }
}

@Composable
internal fun AiPredictionBody(card: AiCardSpec) {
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
internal fun AiResearchBody(card: AiCardSpec, expanded: Boolean) {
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
internal fun AiEvidenceBody(card: AiCardSpec) {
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
internal fun AiProsConsBody(card: AiCardSpec) {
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
internal fun AiDecisionBody(card: AiCardSpec) {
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
internal fun AiWorkflowBody(card: AiCardSpec) {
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
internal fun AiDashboardBody(card: AiCardSpec) {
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
