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

internal fun aiArrow(trend: String, delta: String): String = when (trend.trim().lowercase()) {
    "up" -> "↑"
    "down" -> "↓"
    else -> when {
        delta.startsWith("-") -> "↓"
        delta.startsWith("+") -> "↑"
        else -> ""
    }
}

internal fun JSONArray.aiStrList(): List<String> =
    (0 until length()).mapNotNull { i -> optString(i).trim().takeIf { it.isNotBlank() } }

internal fun JSONArray.aiObjects(): List<JSONObject> =
    (0 until length()).mapNotNull { optJSONObject(it) }

internal fun scalarText(v: Any?): String = when (v) {
    null -> ""
    is String -> v
    is Double -> if (v % 1.0 == 0.0) v.toLong().toString() else v.toString()
    is Float -> v.toString()
    is Number -> v.toString()
    is Boolean -> if (v) "是" else "否"
    else -> v.toString()
}

@Composable
internal fun AiGenericBody(card: AiCardSpec) {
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
internal fun AiProfileBody(card: AiCardSpec) {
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
internal fun AiFeatureBody(card: AiCardSpec) {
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
internal fun AiRecommendationBody(card: AiCardSpec) {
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
internal fun AiCodeBody(card: AiCardSpec, expanded: Boolean, onCopy: (String) -> Unit) {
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

internal fun aiFileExt(o: JSONObject): String {
    val direct = o.aiStr("format").ifBlank { o.aiStr("type") }.ifBlank { o.aiStr("ext") }
    if (direct.isNotBlank()) return direct.removePrefix(".").uppercase().take(4)
    val name = o.aiStr("name")
    val suffix = name.substringAfterLast('.', "").trim()
    return if (suffix.isNotBlank() && suffix.length <= 8) suffix.uppercase().take(4) else "FILE"
}

@Composable
internal fun AiFileBody(card: AiCardSpec, onCopy: (String) -> Unit) {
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
internal fun AiMediaBody(card: AiCardSpec, onCopy: (String) -> Unit) {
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
internal fun AiCalendarBody(card: AiCardSpec) {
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
internal fun AiMapBody(card: AiCardSpec) {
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
internal fun AiFormBody(card: AiCardSpec, onCopy: (String) -> Unit) {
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
    val formCtx = androidx.compose.ui.platform.LocalContext.current
    val formPrefs = remember(formCtx) { formCtx.getSharedPreferences("agy", 0) }
    val formKey = "ai_form_submit:" + card.id.ifBlank { "h" + card.raw.hashCode() }
    var submitted by remember(card.raw) { mutableStateOf(formPrefs.contains(formKey)) }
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
                    formPrefs.edit().putString(formKey, payload).apply()
                    chatSend?.invoke(payload)
                }
            } else {
                AiPill("已提交", aiToneColor("green"))
                Spacer(Modifier.width(8.dp))
                AiAction("重新填写") {
                    formPrefs.edit().remove(formKey).apply()
                    submitted = false
                }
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
internal fun AiBentoBody(card: AiCardSpec) {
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
