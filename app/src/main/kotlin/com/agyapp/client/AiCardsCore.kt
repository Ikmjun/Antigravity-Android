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

@Composable
internal fun AiHeroBody(card: AiCardSpec) {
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

@Composable
internal fun AiStatisticBody(card: AiCardSpec) {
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

@Composable
internal fun AiComparisonBody(card: AiCardSpec) {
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
internal fun AiRankingBody(card: AiCardSpec) {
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
internal fun AiProgressBody(card: AiCardSpec) {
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
internal fun AiWarningBody(card: AiCardSpec) {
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
internal fun AiSummaryBody(card: AiCardSpec) {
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
internal fun AiTimelineBody(card: AiCardSpec) {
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
internal fun AiSourcesBody(card: AiCardSpec) {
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
internal fun AiExpandableBody(card: AiCardSpec, expanded: Boolean) {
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
