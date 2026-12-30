package com.agyapp.client

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.itos.coui.checkbox.Checkbox
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.itos.coui.icon.Icon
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.Dialog
import com.itos.coui.icons.CouiIcons
import com.itos.coui.layout.CouiPageDefaults
import com.itos.coui.layout.Divider
import com.itos.coui.layout.Item
import com.itos.coui.shape.CouiShape
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme

/** 工具类别 → COUI 图标。 */
@Composable
internal fun toolIcon(name: String): ImageVector {
    val low = name.lowercase()
    return when {
        "exec" in low || "cmd" in low || "shell" in low || "bash" in low || "terminal" in low || "command" in low ->
            CouiIcons.Outlined.Keyboard
        "file" in low || "read" in low || "write" in low || "edit" in low || "grep" in low || "find" in low || "list_dir" in low ->
            CouiIcons.Filled.ScanDocument
        "phone" in low || "screen" in low || "tap" in low || "click" in low || "open" in low || "swipe" in low ->
            CouiIcons.Filled.Phone
        "search" in low || "web" in low || "fetch" in low || "http" in low || "page" in low || "network" in low ->
            CouiIcons.Outlined.Search
        "planner" in low || "plan_review" in low -> CouiIcons.Filled.WandSpark
        "subagent" in low -> CouiIcons.Filled.Users
        else -> CouiIcons.Filled.Setting
    }
}

/** 将英文工具名映射为自然中文标题。 */
internal fun toolDisplayName(name: String): String {
    val low = name.lowercase().trim()
    return when {
        low == "invoke_subagent" || low == "call_subagent" || low == "spawn_subagent" -> "调用子代理"
        low == "manage_subagents" || low == "manage_subagent" || low == "subagents" -> "管理子代理"
        low == "update_plan" || low == "update_steps" || low == "todo_write" || low == "task_plan" -> "更新进度"
        low == "plan_review" -> "方案确认"
        low == "guardian_review" -> "安全审查"
        low == "compact_conversation" -> "压缩上下文"
        low == "run_command" || low == "bash" || low == "shell" || low == "terminal" || "command" in low || "exec" in low -> "执行命令"
        low == "read_file" || low == "view_file" || low == "open_file" -> "读取文件"
        low == "view_image" -> "查看图片"
        low == "image_generation" -> "生成图片"
        low == "write_file" || low == "write_to_file" || low == "create_file" -> "写入文件"
        low == "edit_file" || low == "replace_file_content" || low == "multi_edit" -> "编辑文件"
        low == "list_dir" || low == "list_directory" || low == "ls" -> "列出目录"
        "grep" in low || "find_files" in low || "file_search" in low || "code_search" in low -> "检索文件"
        low == "search_web" || low == "web_search" -> "联网搜索"
        low == "open_page" || "fetch_url" in low || low == "web_fetch" -> "打开网页"
        low == "find_in_page" -> "页内查找"
        low == "network_access" -> "网络访问"
        low == "call_mcp_tool" -> "调用 MCP 工具"
        low == "manage_task" -> "管理后台任务"
        low == "think" -> "思考校验"
        low == "switch_mode" -> "切换模式"
        low == "tool" -> "通用工具"
        low == "planner" -> "规划阶段"
        "subagent" in low -> "子代理"
        "phone" in low || "tap" in low || "click" in low || "swipe" in low || "screen" in low -> "控机操作"
        low == "delete_file" || low == "remove_file" -> "删除文件"
        low == "search_memory" || low == "memory_search" -> "检索记忆"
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
        val flat = detail.replace(whitespaceRe, " ").trim()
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
            else -> detail.replace(whitespaceRe, " ")
        }
    }

    return detail.replace(whitespaceRe, " ")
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

/** 连续 2 条及以上「已完成且同类」的常规步骤折叠成一行；进行中 / 失败 / 带图 / 已展开的保持独立。 */
private fun buildToolTimelineEntries(tools: List<ToolCall>): List<ToolTimelineEntry> {
    val out = mutableListOf<ToolTimelineEntry>()
    var i = 0
    while (i < tools.size) {
        val cur = tools[i]
        val collapsible = !cur.running && !cur.failed && cur.imagePath == null && !cur.expanded && cur.planItems == null
        if (!collapsible) {
            out.add(ToolTimelineEntry.Single(i, cur))
            i++
            continue
        }
        val title = toolDisplayName(cur.name)
        var j = i + 1
        while (j < tools.size) {
            val nxt = tools[j]
            val nxtCollapsible = !nxt.running && !nxt.failed && nxt.imagePath == null && !nxt.expanded && nxt.planItems == null
            if (nxtCollapsible && toolDisplayName(nxt.name) == title) j++ else break
        }
        val count = j - i
        if (count >= 2) {
            // #238：key 用「组标题 + 首条调用的名字/摘要」，不掺下标，前面插入调用时展开状态不漂移
            val key = "$title|${cur.name}|${cur.detail.take(64)}"
            val last = tools[j - 1]
            val sample = toolCompactDetail(last.name, last.detail)
            out.add(ToolTimelineEntry.Group(key, title, sample, (i until j).map { it to tools[it] }))
        } else {
            for (k in i until j) out.add(ToolTimelineEntry.Single(k, tools[k]))
        }
        i = j
    }
    return out
}

/**
 * 工具轨迹的白卡容器。
 *
 * 不用 COUI Group：Group 自带 horizontalMargin 16dp 和顶部 groupSpacing 16dp，
 * 而 TurnRow 已经统一留了 16dp 外边距，再套一层会让卡片左右各缩 16dp、和
 * 思考卡 / 正文对不齐。这里只保留 Group 的视觉（圆角 + 卡片底色），外边距交给宿主。
 */
@Composable
internal fun ToolsGroupCard(
    modifier: Modifier = Modifier,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(CouiPageDefaults.shape)
            .background(CouiTheme.colorScheme.card),
        content = content,
    )
}

/** 工具调用列表：白卡包住一组 Item。 */
@Composable
internal fun ToolCallTimeline(
    tools: List<ToolCall>,
    onImageClick: (String) -> Unit,
    onCopy: (String) -> Unit,
    onToggle: (Int) -> Unit,
) {
    ToolsGroupCard {
        ToolTimelineItems(tools, onImageClick, onCopy, onToggle)
    }
}

/** Group 内的 Item 序列（不含 Group 外壳），宿主可把头的 Item 和它放进同一张卡。 */
@Composable
internal fun ToolTimelineItems(
    tools: List<ToolCall>,
    onImageClick: (String) -> Unit,
    onCopy: (String) -> Unit,
    onToggle: (Int) -> Unit,
) {
    // #237：按 tools 列表身份记忆展开状态，避免只盯 size 时同长度替换串组
    val expandedGroups = remember(tools) { mutableStateMapOf<String, Boolean>() }
    val entries = remember(tools) { buildToolTimelineEntries(tools) }
    Column {
        entries.forEachIndexed { index, entry ->
            if (index > 0) Divider()
            when (entry) {
                is ToolTimelineEntry.Single -> {
                    ToolCard(entry.call, onImageClick, onCopy) { onToggle(entry.index) }
                }
                is ToolTimelineEntry.Group -> {
                    val isGroupOpen = expandedGroups[entry.groupKey] == true
                    // 合并分组：标题行常驻不消失，展开后卡片在标题下方手风琴展开（同一组弹簧 + 淡入淡出）
                    Column(Modifier.fillMaxWidth()) {
                        CollapsedToolGroupRow(
                            displayName = entry.displayName,
                            sampleName = entry.items.first().second.name,
                            sampleDetail = entry.sampleDetail,
                            count = entry.items.size,
                            expanded = isGroupOpen,
                            onToggle = { expandedGroups[entry.groupKey] = !isGroupOpen },
                        )
                        AnimatedVisibility(
                            visible = isGroupOpen,
                            enter = expandVertically(ToolExpandSizeSpec) + fadeIn(ToolExpandSpec),
                            exit = shrinkVertically(ToolExpandSizeSpec) + fadeOut(ToolExpandSpec),
                        ) {
                            Column {
                                entry.items.forEachIndexed { i, (idx, call) ->
                                    Divider()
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

/** 代码/输出块底色：深色用 onSurface 8%，浅色 5%，不再用偏亮的卡片色叠灰字。 */
@Composable
private fun codeBlockBg(failed: Boolean = false): Color {
    val cs = CouiTheme.colorScheme
    return when {
        failed -> CouiDestructive.copy(alpha = 0.10f)
        CouiTheme.isDark -> cs.onSurface.copy(alpha = 0.08f)
        else -> cs.onSurface.copy(alpha = 0.05f)
    }
}

/** 过滤 CLI 自己贴的「Showing lines a-b of n」提示行：只影响展示，复制输出仍是原文。 */
private val SHOWING_LINES_RE = Regex("Showing lines \\d+-\\d+ of \\d+")
private val whitespaceRe = Regex("\\s+")
private fun displayOutputLines(output: String): List<String> =
    output.trim().lines().filterNot { it.trim().matches(SHOWING_LINES_RE) }

/** 小号文字胶囊（展开全部 / 收起 / 全屏查看）。 */
@Composable
private fun ToolTextChip(label: String, tint: Color = CouiTheme.colorScheme.accent, onClick: () -> Unit) {
    val cs = CouiTheme.colorScheme
    Text(
        text = label,
        kind = CouiTextKind.GroupFooter,
        color = tint,
        modifier = Modifier
            .clip(CouiShape(10.dp, 3f))
            .background(cs.onSurface.copy(alpha = 0.06f))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
    )
}

@Composable
private fun CollapsedToolGroupRow(
    displayName: String,
    sampleName: String,
    sampleDetail: String,
    count: Int,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    val cs = CouiTheme.colorScheme
    val icon = toolIcon(sampleName)
    val chevron by animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = ToolExpandSpec,
        label = "toolGroupChevron",
    )
    // 与 ToolCard 同一套结构：图标、标题、箭头都在第一行（顶部对齐），摘要行缩进 32dp
    Item(
        title = {
            Column(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = "$displayName ×$count",
                        kind = CouiTextKind.ItemTitle,
                        color = cs.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(6.dp))
                    Icon(
                        imageVector = CouiIcons.Outlined.Next,
                        contentDescription = if (expanded) "收起" else "展开",
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier
                            .size(16.dp)
                            .graphicsLayer { rotationZ = chevron },
                    )
                }
                if (sampleDetail.isNotBlank()) {
                    Text(
                        text = sampleDetail,
                        kind = CouiTextKind.ItemSummary,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 32.dp, top = 2.dp),
                    )
                }
            }
        },
        onClick = onToggle,
    )
}

/** 工具调用节点：头部一行（图标 + 名称 · 摘要 + 折叠箭头），展开后两张卡片：命令卡、执行结果卡。 */
@Composable
internal fun ToolCard(call: ToolCall, onImageClick: (String) -> Unit, onCopy: (String) -> Unit, onToggle: () -> Unit) {
    val cs = CouiTheme.colorScheme
    call.planItems?.let { items ->
        val done = items.count { it.status == "completed" }
        val angle by animateFloatAsState(
            if (call.expanded) 90f else 0f, ToolExpandSpec, label = "planChevron",
        )
        Column(Modifier.fillMaxWidth().clip(CouiShape(16.dp, 3f)).background(cs.card)) {
            Item(
                title = {
                    Text(text = "任务清单 · $done/${items.size}", kind = CouiTextKind.ItemTitle, color = cs.onSurface)
                },
                trailing = {
                    Icon(
                        imageVector = CouiIcons.Outlined.Next,
                        contentDescription = if (call.expanded) "收起任务清单" else "展开任务清单",
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier.size(16.dp).graphicsLayer { rotationZ = angle },
                    )
                },
                onClick = onToggle,
            )
            AnimatedVisibility(
                visible = call.expanded,
                enter = expandVertically(ToolExpandSizeSpec) + fadeIn(ToolExpandSpec),
                exit = shrinkVertically(ToolExpandSizeSpec) + fadeOut(ToolExpandSpec),
            ) {
                Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
                    items.forEach { task -> PlanTaskRow(task) }
                }
            }
        }
        return
    }
    val expanded = call.expanded
    val errColor = CouiDestructive
    val icon = toolIcon(call.name)
    val displayName = remember(call.name) { toolDisplayName(call.name) }
    val compactDetail = remember(call.name, call.detail) { toolCompactDetail(call.name, call.detail) }
    // 展示层最多保留前 400 行 / 2 万字符：终端输出动辄几万行，展示层没必要全量保存；
    // 复制与「全屏查看」仍拿 call.output 原文
    val outLines = remember(call.output) {
        val capped = if (call.output.length > 20_000) call.output.take(20_000) else call.output
        displayOutputLines(capped)
    }
    // #239：输出展开状态按调用身份（名字+摘要）记忆，输出刷新不该把展开态冲掉
    var outExpanded by remember(call.expanded, call.name, call.detail) { mutableStateOf(false) }
    var outFullScreen by remember(call.output) { mutableStateOf(false) }
    val chevronRotation by animateFloatAsState(
        targetValue = if (expanded) 90f else 0f,
        animationSpec = ToolExpandSpec,
        label = "toolChevron",
    )
    val summaryLine = remember(outLines) { outLines.firstOrNull { it.isNotBlank() }?.trim().orEmpty() }
    val statusText = when {
        call.running -> "运行中"
        call.failed -> "执行失败"
        else -> "执行完成"
    }
    val hasBody = call.detail.isNotEmpty() || call.output.isNotBlank() || call.running || call.imagePath != null

    // 整个内容（含展开区）都放进 title 槽：图标和箭头永远跟第一行顶部对齐，
    // 展开时不会因为 Item 的垂直居中把图标推到中间。
    Item(
        title = {
            Column(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = if (compactDetail.isNotEmpty()) "$displayName · $compactDetail" else displayName,
                        kind = CouiTextKind.ItemTitle,
                        color = cs.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (call.running || call.failed) {
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (call.failed) "失败" else "运行中",
                            kind = CouiTextKind.ItemSummary,
                            color = if (call.failed) errColor else cs.accent,
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    Icon(
                        imageVector = CouiIcons.Outlined.Next,
                        contentDescription = if (expanded) "收起" else "展开",
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier
                            .size(16.dp)
                            .graphicsLayer { rotationZ = chevronRotation },
                    )
                }

                // 折叠态的一行输出摘要：和展开动画同步淡入淡出
                AnimatedVisibility(
                    visible = !expanded && summaryLine.isNotEmpty(),
                    enter = fadeIn(ToolExpandSpec),
                    exit = fadeOut(ToolExpandSpec),
                ) {
                    Text(
                        text = summaryLine,
                        kind = CouiTextKind.ItemSummary,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 32.dp, top = 2.dp),
                    )
                }

                if (!expanded && call.failed && call.output.isNotBlank()) {
                    val shown = outLines.take(3)
                    val outShape = CouiShape(10.dp, 3f)
                    androidx.compose.material3.Text(
                        text = shown.joinToString("\n"),
                        color = errColor,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier
                            .padding(start = 32.dp, top = 4.dp)
                            .fillMaxWidth()
                            .clip(outShape)
                            .background(codeBlockBg(failed = true))
                            .border(0.7.dp, errColor.copy(alpha = 0.4f), outShape)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                    )
                }

                // 展开区：与思考块 / 执行轨迹同一组手风琴动画（高度弹簧 + 淡入淡出）
                AnimatedVisibility(
                    visible = expanded && hasBody,
                    enter = expandVertically(ToolExpandSizeSpec) + fadeIn(ToolExpandSpec),
                    exit = shrinkVertically(ToolExpandSizeSpec) + fadeOut(ToolExpandSpec),
                ) {
                    Column(
                        Modifier.padding(start = 32.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (call.detail.isNotEmpty()) {
                            val cmdShape = CouiShape(10.dp, 3f)
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(cmdShape)
                                    .background(if (CouiTheme.isDark) cs.onSurface.copy(alpha = 0.07f) else cs.onSurface.copy(alpha = 0.045f))
                                    .border(0.6.dp, cs.outlineVariant.copy(alpha = 0.4f), cmdShape),
                            ) {
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(start = 12.dp, end = 2.dp, top = 2.dp, bottom = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = displayName,
                                        kind = CouiTextKind.GroupFooter,
                                        color = cs.onSurfaceVariant,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(CircleShape)
                                            .clickable { onCopy(call.detail) },
                                    ) {
                                        Icon(
                                            imageVector = CouiIcons.Outlined.LayoutSpliced,
                                            contentDescription = "复制命令",
                                            tint = cs.onSurfaceVariant,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    }
                                }
                                Divider(startIndent = 0.dp, endIndent = 0.dp, color = cs.outlineVariant.copy(alpha = 0.35f))
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                ) {
                                    androidx.compose.material3.Text(
                                        text = call.detail.trim(),
                                        color = cs.onSurface,
                                        fontSize = 12.5.sp,
                                        lineHeight = 18.sp,
                                        fontFamily = FontFamily.Monospace,
                                        softWrap = false,
                                    )
                                }
                            }
                        }
                        if (call.imagePath != null) {
                            Thumb(call.imagePath) { onImageClick(call.imagePath) }
                        }
                        if (call.output.isNotBlank() || call.running) {
                            val outShape = CouiShape(10.dp, 3f)
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(outShape)
                                    .background(if (CouiTheme.isDark) cs.onSurface.copy(alpha = 0.07f) else cs.onSurface.copy(alpha = 0.045f))
                                    .border(0.6.dp, cs.outlineVariant.copy(alpha = 0.4f), outShape),
                            ) {
                                Text(
                                    text = statusText,
                                    kind = CouiTextKind.ItemSummary,
                                    color = if (call.failed) errColor else cs.onSurfaceVariant,
                                    modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 4.dp),
                                )
                                if (call.output.isNotBlank()) {
                                    val shownLines = if (outExpanded) outLines else outLines.take(OUTPUT_PREVIEW_LINES)
                                    val remaining = (outLines.size - shownLines.size).coerceAtLeast(0)
                                    val outScroll = rememberScrollState()
                                    Box(
                                        Modifier
                                            .fillMaxWidth()
                                            .then(
                                                if (outExpanded) {
                                                    Modifier
                                                        .heightIn(max = OUTPUT_BLOCK_MAX_DP.dp)
                                                        .verticalScroll(outScroll)
                                                } else Modifier,
                                            )
                                            .padding(horizontal = 12.dp, vertical = 2.dp),
                                    ) {
                                        androidx.compose.material3.Text(
                                            text = shownLines.joinToString("\n"),
                                            color = if (call.failed) errColor else cs.onSurface.copy(alpha = 0.86f),
                                            fontSize = 12.5.sp,
                                            lineHeight = 18.sp,
                                            fontFamily = FontFamily.Monospace,
                                        )
                                    }
                                    if (remaining > 0 || outExpanded || call.output.length > 800) {
                                        Row(
                                            Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 8.dp, vertical = 4.dp),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            if (remaining > 0) {
                                                ToolTextChip("展开全部（还剩 $remaining 行）") { outExpanded = true }
                                            }
                                            if (outExpanded) {
                                                ToolTextChip("收起") { outExpanded = false }
                                            }
                                            Spacer(Modifier.weight(1f))
                                            if (outLines.size > OUTPUT_PREVIEW_LINES || call.output.length > 800) {
                                                ToolTextChip("全屏查看") { outFullScreen = true }
                                            }
                                        }
                                    } else {
                                        Spacer(Modifier.height(8.dp))
                                    }
                                } else {
                                    Spacer(Modifier.height(6.dp))
                                }
                            }
                        }
                    }
                }
            }
        },
        onClick = onToggle,
    )

    if (outFullScreen) {
        Dialog(
            onDismissRequest = { outFullScreen = false },
            title = "$displayName · 输出",
            confirmAction = CouiDialogAction("关闭", style = CouiButtonStyle.Primary, onClick = { outFullScreen = false }),
            dismissAction = CouiDialogAction("复制输出", onClick = { onCopy(call.output) }),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 8.dp),
            ) {
                androidx.compose.material3.Text(
                    text = call.output.trim(),
                    color = if (call.failed) errColor else cs.onSurface,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    fontFamily = FontFamily.Monospace,
                )
            }
        }
    }
}

private val ToolExpandSpec = spring<Float>(dampingRatio = 1f, stiffness = 322.2728f)
private val ToolExpandSizeSpec = spring<IntSize>(dampingRatio = 1f, stiffness = 322.2728f)

private const val OUTPUT_PREVIEW_LINES = 8
private const val OUTPUT_BLOCK_MAX_DP = 260

@Composable
private fun PlanTaskRow(task: TaskItem) {
    val cs = CouiTheme.colorScheme
    val done = task.status == "completed"
    val active = task.status == "in_progress"
    val label = when {
        done -> "已完成"
        active -> "进行中"
        else -> "未开始"
    }
    val color by animateColorAsState(
        when {
            done -> cs.onSurface.copy(alpha = 0.55f)
            active -> cs.accent
            else -> cs.onSurface
        },
        label = "planText",
    )
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(24.dp).semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
            // 保持复选框在组合中，进行中转为完成时才能播放勾选动画。
            Checkbox(checked = done, modifier = Modifier.graphicsLayer { alpha = if (active) 0f else 1f })
            if (active) {
                val pulse = rememberInfiniteTransition(label = "planPulse")
                val intensity by pulse.animateFloat(
                    initialValue = 0.45f, targetValue = 1f,
                    animationSpec = infiniteRepeatable(tween(700), RepeatMode.Reverse),
                    label = "planDot",
                )
                Spacer(Modifier.size(10.dp).graphicsLayer {
                    alpha = intensity
                    scaleX = 0.75f + intensity * 0.25f
                    scaleY = scaleX
                }.background(cs.accent, CircleShape))
            }
        }
        Spacer(Modifier.width(10.dp))
        Text(text = task.text, kind = CouiTextKind.ItemTitle, color = color)
    }
}
