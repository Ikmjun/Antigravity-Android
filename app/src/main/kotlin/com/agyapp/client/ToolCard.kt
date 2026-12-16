package com.agyapp.client

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itos.coui.shape.CouiShape
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme

internal fun toolBadge(name: String, accent: Color, muted: Color): Pair<String, Color> {
    val low = name.lowercase()
    return when {
        "exec" in low || "cmd" in low || "shell" in low || "bash" in low || "terminal" in low || "command" in low || "终端" in low ->
            "\$_" to accent
        "file" in low || "read" in low || "write" in low || "edit" in low || "grep" in low || "find" in low ->
            "文" to accent
        "phone" in low || "screen" in low || "tap" in low || "click" in low || "open" in low || "swipe" in low ->
            "屏" to accent
        "search" in low || "web" in low || "fetch" in low || "http" in low ->
            "搜" to accent
        else ->
            "工" to muted
    }
}

/** 将英文工具名映射为自然中文标题。 */
internal fun toolDisplayName(name: String): String {
    val low = name.lowercase().trim()
    return when {
        low == "run_command" || low == "bash" || low == "shell" || "command" in low || "exec" in low -> "执行命令"
        low == "read_file" || low == "view_file" -> "读取文件"
        low == "write_file" || low == "write_to_file" -> "写入文件"
        low == "edit_file" || low == "replace_file_content" -> "编辑文件"
        "grep" in low || "find" in low || "list_dir" in low -> "检索文件"
        "search_web" in low || "web_search" in low || "fetch" in low -> "联网搜索"
        "update_steps" in low -> "更新进度"
        "subagent" in low -> "子代理"
        "phone" in low || "tap" in low || "click" in low || "swipe" in low || "screen" in low -> "控机操作"
        else -> name
    }
}

/** 折叠态精简展示：路径只留文件名，常见 phone-ctl 命令给出可读摘要。 */
internal fun toolCompactDetail(name: String, rawDetail: String): String {
    val detail = rawDetail.trim()
    if (detail.isEmpty()) return ""
    val lowName = name.lowercase()

    // 文件类工具：去掉长前缀，仅留文件名
    if ("file" in lowName || "read" in lowName || "write" in lowName || "edit" in lowName) {
        val cleaned = detail.removePrefix("File ").trim()
        val slash = cleaned.lastIndexOf('/')
        if (slash in 0 until cleaned.lastIndex) {
            return cleaned.substring(slash + 1)
        }
        return cleaned
    }

    // 进度回执类：原始 detail 是 "Run update_steps"，对用户没有信息量
    if ("update_steps" in lowName || detail.contains("update_steps")) {
        return "已更新步骤进度"
    }

    // 命令类：压成单行摘要，超过 72 字符硬截断
    if ("command" in lowName || "exec" in lowName || "bash" in lowName || "shell" in lowName || "terminal" in lowName) {
        val flat = detail.replace(Regex("\\s+"), " ").trim()
        return if (flat.length <= 72) flat else flat.take(72) + "…"
    }

    // 常见 phone-ctl 命令语义摘要
    if (detail.contains("phone-ctl")) {
        return when {
            "phone-ctl vdisplay" in detail -> "虚拟屏控制 · ${detail.take(40)}"
            "phone-ctl apps" in detail -> "查询已装应用"
            "phone-ctl open " in detail -> "打开应用 · ${detail.substringAfter("phone-ctl open ").take(24)}"
            "phone-ctl screen" in detail -> "获取当前屏幕信息"
            "phone-ctl tap" in detail || "phone-ctl click" in detail -> "执行屏幕点击"
            "phone-ctl swipe" in detail -> "执行屏幕滑动"
            else -> detail.replace(Regex("\\s+"), " ")
        }
    }

    return detail.replace(Regex("\\s+"), " ")
}

private sealed interface ToolTimelineEntry {
    data class Single(val index: Int, val call: ToolCall) : ToolTimelineEntry
    data class Group(
        val groupKey: String,
        val displayName: String,
        val sampleDetail: String,
        val items: List<Pair<Int, ToolCall>>,
    ) : ToolTimelineEntry
}

/**
 * 工具调用时间线：自动将连续 3 条及以上「已完成且同类」的常规步骤折叠为 1 行，
 * 进行中 / 失败 / 带图 / 已展开的条目始终独立显示。
 */
@Composable
internal fun ToolCallTimeline(
    tools: List<ToolCall>,
    onImageClick: (String) -> Unit,
    onCopy: (String) -> Unit,
    onToggle: (Int) -> Unit,
) {
    val expandedGroups = remember(tools.size) { mutableStateMapOf<String, Boolean>() }
    val entries = remember(tools) {
        buildList<ToolTimelineEntry> {
            var i = 0
            while (i < tools.size) {
                val cur = tools[i]
                val collapsible = !cur.running && !cur.failed && cur.imagePath == null && !cur.expanded
                if (!collapsible) {
                    add(ToolTimelineEntry.Single(i, cur))
                    i++
                    continue
                }
                val title = toolDisplayName(cur.name)
                var j = i + 1
                while (j < tools.size) {
                    val nxt = tools[j]
                    val nxtCollapsible = !nxt.running && !nxt.failed && nxt.imagePath == null && !nxt.expanded
                    if (nxtCollapsible && toolDisplayName(nxt.name) == title) j++ else break
                }
                val count = j - i
                if (count >= 2) {
                    val key = "${i}_${title}"
                    val last = tools[j - 1]
                    val sample = toolCompactDetail(last.name, last.detail)
                    add(ToolTimelineEntry.Group(key, title, sample, (i until j).map { it to tools[it] }))
                } else {
                    for (k in i until j) add(ToolTimelineEntry.Single(k, tools[k]))
                }
                i = j
            }
        }
    }

    val cs = CouiTheme.colorScheme
    Column(modifier = Modifier.animateContentSize(CouiMotion.ContentSizeSpring)) {
        entries.forEach { entry ->
            when (entry) {
                is ToolTimelineEntry.Single -> {
                    ToolCard(entry.call, onImageClick, onCopy) { onToggle(entry.index) }
                }
                is ToolTimelineEntry.Group -> {
                    val isGroupOpen = expandedGroups[entry.groupKey] == true
                    if (!isGroupOpen) {
                        CollapsedToolGroupRow(
                            displayName = entry.displayName,
                            sampleName = entry.items.first().second.name,
                            sampleDetail = entry.sampleDetail,
                            count = entry.items.size,
                            onExpand = { expandedGroups[entry.groupKey] = true },
                        )
                    } else {
                        // 展开的组：左侧 2dp accent 竖条 + 4% 淡底，一眼看出这组到哪结束
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Min)
                                .background(cs.accent.copy(alpha = 0.04f)),
                        ) {
                            Box(
                                Modifier
                                    .width(2.dp)
                                    .fillMaxHeight()
                                    .background(cs.accent.copy(alpha = 0.55f)),
                            )
                            Column(Modifier.weight(1f)) {
                                entry.items.forEach { (idx, call) ->
                                    ToolCard(call, onImageClick, onCopy) { onToggle(idx) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CollapsedToolGroupRow(
    displayName: String,
    sampleName: String,
    sampleDetail: String,
    count: Int,
    onExpand: () -> Unit,
) {
    val cs = CouiTheme.colorScheme
    val (badgeLabel, badgeColor) = remember(sampleName, cs.accent, cs.onSurfaceVariant) {
        toolBadge(sampleName, cs.accent, cs.onSurfaceVariant)
    }
    Row(
        Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .clickable { onExpand() }
            .padding(vertical = 2.dp),
    ) {
        // 与单条步骤同款的时间线：1dp 细线贯穿 + 弱化灰点
        Box(
            modifier = Modifier.width(18.dp).fillMaxHeight(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Box(
                Modifier
                    .padding(top = 7.dp)
                    .width(1.dp)
                    .fillMaxHeight()
                    .background(cs.outlineVariant.copy(alpha = 0.36f)),
            )
            Box(
                Modifier
                    .padding(top = 8.dp)
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(cs.onSurfaceVariant.copy(alpha = 0.40f)),
            )
        }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f).padding(bottom = 2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .clip(CouiShape(6.dp, 3f))
                        .background(badgeColor.copy(alpha = 0.10f))
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                ) {
                    androidx.compose.material3.Text(
                        text = badgeLabel,
                        color = badgeColor,
                        fontSize = 10.sp,
                        lineHeight = 12.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
                Spacer(Modifier.width(6.dp))
                androidx.compose.material3.Text(
                    text = "$displayName ×$count",
                    color = cs.onSurface,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(Modifier.weight(1f))
                Text(text = "›", kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
            }
            if (sampleDetail.isNotBlank()) {
                Spacer(Modifier.height(1.dp))
                androidx.compose.material3.Text(
                    text = sampleDetail,
                    color = cs.onSurfaceVariant.copy(alpha = 0.92f),
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    fontFamily = FontFamily.Monospace,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** 时间轴式工具调用节点：左侧细竖线串联彩色状态点，点击展开详情与输出。 */
@Composable
internal fun ToolCard(call: ToolCall, onImageClick: (String) -> Unit, onCopy: (String) -> Unit, onToggle: () -> Unit) {
    val cs = CouiTheme.colorScheme
    val isDark = isSystemInDarkTheme()
    val expanded = call.expanded
    val statusText = when {
        call.running -> "运行中"
        call.failed -> "失败"
        else -> ""
    }
    val dotAlpha = if (call.running) {
        rememberInfiniteTransition(label = "toolDot").animateFloat(
            initialValue = 0.3f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(650), RepeatMode.Reverse),
            label = "alpha",
        ).value
    } else 1f
    val errColor = CouiDestructive
    val dotColor = when {
        call.failed -> errColor
        call.running -> cs.accent
        // 成功是默认态，不上色：弱化灰点，把颜色留给运行中 / 失败
        else -> cs.onSurfaceVariant.copy(alpha = 0.40f)
    }

    val displayName = remember(call.name) { toolDisplayName(call.name) }
    val compactDetail = remember(call.name, call.detail) { toolCompactDetail(call.name, call.detail) }

    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = CouiMotion.IconRotateSpring,
        label = "toolChevron",
    )

    Row(
        Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .clickable { onToggle() }
            .padding(vertical = 2.dp),
    ) {
        // 时间线：1dp 细线从顶部贯到底，状态点压在线上面（不再点与线之间留空隙）
        Box(
            modifier = Modifier.width(18.dp).fillMaxHeight(),
            contentAlignment = Alignment.TopCenter,
        ) {
            Box(
                Modifier
                    .padding(top = 7.dp)
                    .width(1.dp)
                    .fillMaxHeight()
                    .background(cs.outlineVariant.copy(alpha = 0.36f)),
            )
            Box(
                Modifier
                    .padding(top = 8.dp)
                    .size(if (call.running || call.failed) 8.dp else 6.dp)
                    .graphicsLayer { alpha = if (call.running) dotAlpha else 1f }
                    .clip(CircleShape)
                    .background(dotColor),
            )
        }
        Spacer(Modifier.width(8.dp))
        Column(
            Modifier
                .weight(1f)
                .then(
                    if (!call.running) Modifier.animateContentSize(CouiMotion.ContentSizeSpring)
                    else Modifier,
                )
                .padding(bottom = 2.dp),
        ) {
            val (badgeLabel, badgeColor) = remember(call.name, cs.accent, cs.onSurfaceVariant) {
                toolBadge(call.name, cs.accent, cs.onSurfaceVariant)
            }
            val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = CouiMotion.IconRotateSpring,
        label = "toolChevron",
    )

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .clip(CouiShape(6.dp, 3f))
                        .background(badgeColor.copy(alpha = 0.10f))
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                ) {
                    androidx.compose.material3.Text(
                        text = badgeLabel,
                        color = badgeColor,
                        fontSize = 10.sp,
                        lineHeight = 12.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
                Spacer(Modifier.width(6.dp))
                androidx.compose.material3.Text(
                    text = displayName,
                    color = cs.onSurface,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.Medium,
                )
                if (statusText.isNotEmpty()) {
                    Spacer(Modifier.width(6.dp))
                    androidx.compose.material3.Text(
                        text = statusText,
                        color = dotColor,
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }
                Spacer(Modifier.weight(1f))
                Text(
                    text = "›",
                    kind = CouiTextKind.GroupFooter,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.graphicsLayer { rotationZ = chevronRotation },
                )
            }
            if (call.detail.isNotEmpty()) {
                if (!expanded) {
                    androidx.compose.material3.Text(
                        text = compactDetail,
                        color = cs.onSurfaceVariant.copy(alpha = 0.92f),
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 1.dp),
                    )
                } else {
                    Spacer(Modifier.height(4.dp))
                    androidx.compose.material3.Text(
                        text = call.detail,
                        color = cs.onSurface,
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp,
                        fontFamily = FontFamily.Monospace,
                        maxLines = 8,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(CouiShape(8.dp, 3f))
                            .background(cs.card.copy(alpha = 0.65f))
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                    )
                }
            }
            if (call.imagePath != null) {
                Thumb(call.imagePath) { onImageClick(call.imagePath) }
            }
            if (expanded && (call.detail.isNotEmpty() || call.output.isNotBlank())) {
                Spacer(Modifier.height(4.dp))
                val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = CouiMotion.IconRotateSpring,
        label = "toolChevron",
    )

    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (call.detail.isNotEmpty()) {
                        Text(
                            text = "复制命令",
                            kind = CouiTextKind.GroupFooter,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.clickable { onCopy(call.detail) },
                        )
                    }
                    if (call.output.isNotBlank()) {
                        Text(
                            text = "复制输出",
                            kind = CouiTextKind.GroupFooter,
                            color = cs.accent,
                            modifier = Modifier.clickable { onCopy(call.output) },
                        )
                    }
                }
            }
            if (call.output.isNotBlank() && (expanded || call.failed)) {
                Spacer(Modifier.height(4.dp))
                val lines = call.output.trim().lines()
                val shown = if (expanded) lines.take(24) else lines.take(3)
                val outShape = CouiShape(10.dp, 3f)
                androidx.compose.material3.Text(
                    text = shown.joinToString("\n"),
                    color = if (call.failed) errColor else cs.onSurfaceVariant,
                    fontSize = 11.5.sp,
                    lineHeight = 16.sp,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(outShape)
                        .background(if (call.failed) errColor.copy(alpha = 0.08f) else cs.card.copy(alpha = 0.75f))
                        .then(if (call.failed) Modifier.border(0.7.dp, errColor.copy(alpha = 0.4f), outShape) else Modifier)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }
    }
}
