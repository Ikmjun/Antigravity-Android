package com.agyapp.client

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itos.coui.button.Button
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.chip.Chip
import com.itos.coui.chip.CouiChipDefaults
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.Dialog
import com.itos.coui.icon.Icon
import com.itos.coui.icons.CouiIcons
import com.itos.coui.layout.Divider
import com.itos.coui.layout.Group
import com.itos.coui.layout.Item
import com.itos.coui.menu.CouiMenuItem
import com.itos.coui.menu.Menu
import com.itos.coui.shape.CouiCapsuleShape
import com.itos.coui.shape.CouiShape
import com.itos.coui.slider.Slider
import com.itos.coui.switch.Switch
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.textfield.UnderlinedTextField
import com.itos.coui.theme.CouiTheme
import org.json.JSONArray
import java.util.Locale
import kotlin.math.roundToInt

private const val MEMORY_CUSTOM_TAGS_KEY = "memory_custom_tags"
private val MEMORY_PRESET_TAGS = listOf("个人偏好")
private val MEMORY_BUDGET_PRESETS = listOf(4_000 to "4K", 8_000 to "8K", 16_000 to "16K", 32_000 to "32K")

private fun loadMemoryCustomTags(ctx: Context): List<String> = runCatching {
    val raw = ctx.getSharedPreferences("agy", 0).getString(MEMORY_CUSTOM_TAGS_KEY, null).orEmpty()
    if (raw.isBlank()) return emptyList()
    val arr = JSONArray(raw)
    buildList {
        for (i in 0 until arr.length()) {
            val t = arr.optString(i).trim()
            if (t.isNotEmpty() && t !in MEMORY_PRESET_TAGS && t != "未分类") add(t)
        }
    }.distinct()
}.getOrDefault(emptyList())

private fun saveMemoryCustomTags(ctx: Context, tags: List<String>) {
    val arr = JSONArray()
    tags.map { it.trim() }.filter { it.isNotEmpty() && it !in MEMORY_PRESET_TAGS && it != "未分类" }.distinct()
        .forEach { arr.put(it) }
    ctx.getSharedPreferences("agy", 0).edit().putString(MEMORY_CUSTOM_TAGS_KEY, arr.toString()).apply()
}

private fun allMemoryTags(ctx: Context, memories: List<MemoryItem>, extra: String? = null): List<String> = buildList {
    addAll(MEMORY_PRESET_TAGS)
    addAll(loadMemoryCustomTags(ctx))
    memories.forEach { mem ->
        val (t, _) = parseMemoryTag(mem.content)
        if (!t.isNullOrBlank()) add(t)
    }
    if (!extra.isNullOrBlank() && extra != "未分类") add(extra)
}.distinct()

/** 从一条记忆文本中解析 `[标签] 正文`，无标签时返回 `null to 原文`。 */
private fun parseMemoryTag(raw: String): Pair<String?, String> {
    val trimmed = raw.trim()
    if (trimmed.startsWith("[")) {
        val end = trimmed.indexOf(']')
        if (end in 2..12) {
            val tag = trimmed.substring(1, end).trim()
            val body = trimmed.substring(end + 1).trim()
            if (tag.isNotEmpty() && body.isNotEmpty()) return tag to body
        }
    }
    return null to trimmed
}

/** 估算中英文混合文本对应的 Token 数量（约 2 字 ≈ 1 token）。 */
private fun formatApproxTokens(chars: Int): String {
    val approx = (chars / 2).coerceAtLeast(0)
    return if (approx >= 1_000) {
        val k = approx / 1_000.0
        if (approx % 1_000 == 0) "${approx / 1_000}K" else String.format(Locale.US, "%.1fK", k)
    } else {
        "$approx"
    }
}

/** 长期记忆库主面板（COUI 原生控件 + 容量概览 + 快捷档位 + 标签筛选 + 编辑/复制/删除确认）。 */
@Composable
internal fun MemoryPanelContent(
    s: AgySession,
    ctx: Context,
    pad: PaddingValues,
    dlg: SettingsDialogState,
    onNavigate: (SettingsPage) -> Unit,
) {
    val cs = CouiTheme.colorScheme
    val isDark = s.resolveDarkTheme(isSystemInDarkTheme())
    val clipboard = LocalClipboardManager.current
    var selectedTag by remember { mutableStateOf("全部") }
    var menuTargetId by remember { mutableStateOf<String?>(null) }
    var editTarget by remember { mutableStateOf<Triple<MemoryItem, String, String>?>(null) }
    var deleteTarget by remember { mutableStateOf<MemoryItem?>(null) }

    val detailChars = (s.memoryTotalChars - s.memoryCoreChars).coerceAtLeast(0)
    val ratio = if (s.memoryBudget > 0) {
        (s.memoryCoreChars.toFloat() / s.memoryBudget.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val barColor = when {
        ratio >= 0.9f -> ThemeTokens.danger(isDark)
        ratio >= 0.7f -> ThemeTokens.warning(isDark)
        else -> cs.accent
    }
    val pct = (ratio * 100f).toInt()

    val accentChipColors = CouiChipDefaults.colors(isDark).copy(
        container = cs.controlAccent.copy(alpha = if (isDark) 0.20f else 0.10f),
        content = cs.accent,
    )

    val parsedMemories = remember(s.memories) {
        s.memories.map { mem ->
            val (tag, body) = parseMemoryTag(mem.content)
            Triple(mem, tag ?: "未分类", body)
        }
    }
    val filterTags = remember(parsedMemories) {
        val existing = parsedMemories.map { it.second }.distinct()
        val ordered = MEMORY_PRESET_TAGS.filter { it in existing } +
            existing.filter { it !in MEMORY_PRESET_TAGS }
        listOf("全部") + ordered
    }
    val filteredMemories = remember(parsedMemories, selectedTag) {
        if (selectedTag == "全部") parsedMemories
        else parsedMemories.filter { it.second == selectedTag }
    }

    SettingsLazyList(pad) {
        // 1. 顶部容量概览条
        item {
            Group(title = "容量概览") {
                Item(
                    title = {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "核心区已用 ${s.memoryCoreChars} / ${s.memoryBudget} 字",
                                kind = CouiTextKind.ItemTitle,
                                color = cs.onSurface,
                            )
                            Text(
                                text = "$pct%",
                                kind = CouiTextKind.ItemSummary,
                                color = barColor,
                            )
                        }
                    },
                    summary = {
                        Column(
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(CouiCapsuleShape)
                                    .background(cs.onSurface.copy(alpha = 0.08f)),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(ratio.coerceAtLeast(if (s.memoryCoreChars > 0) 0.02f else 0f))
                                        .fillMaxHeight()
                                        .clip(CouiCapsuleShape)
                                        .background(barColor),
                                )
                            }
                            Text(
                                text = "核心区约 ${formatApproxTokens(s.memoryCoreChars)} tokens · 细节区 $detailChars 字 · 上限约 ${formatApproxTokens(s.memoryBudget)} tokens",
                                kind = CouiTextKind.ItemSummary,
                                color = cs.onSurfaceVariant,
                            )
                        }
                    },
                )
            }
        }

        // 2. 注入设置（实时 Slider + 4K/8K/16K/32K 快捷档位 Chip）
        item {
            Group(
                title = "注入设置",
                footer = "核心区每次对话自动注入；细节区留在文件中，助手按需读取。",
            ) {
                Item(
                    title = { Text(text = "启用记忆注入", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
                    summary = {
                        Text(
                            text = if (s.memoryEnabled) "每次对话自动注入核心区记忆" else "已暂停注入，记忆文件仍保留",
                            kind = CouiTextKind.ItemSummary,
                            color = cs.onSurfaceVariant,
                        )
                    },
                    trailing = {
                        Switch(
                            checked = s.memoryEnabled,
                            onCheckedChange = { s.applyMemoryEnabled(it) },
                        )
                    },
                    onClick = { s.applyMemoryEnabled(!s.memoryEnabled) },
                )
                Divider()
                var budgetDraft by remember(s.memoryBudget) { mutableFloatStateOf(s.memoryBudget.toFloat()) }
                val shownBudget = budgetDraft.toInt()
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(text = "注入字数上限", kind = CouiTextKind.ItemTitle, color = cs.onSurface)
                        Text(
                            text = "$shownBudget 字 · ≈${formatApproxTokens(shownBudget)} tokens",
                            kind = CouiTextKind.ItemValue,
                            color = cs.accent,
                            modifier = Modifier.clickable { dlg.editMemoryBudget = true },
                        )
                    }
                    Slider(
                        value = budgetDraft,
                        onValueChange = { raw ->
                            budgetDraft = ((raw / 2000f).roundToInt() * 2000)
                                .coerceIn(MemoryStore.MIN_BUDGET_CHARS, MemoryStore.MAX_BUDGET_CHARS).toFloat()
                        },
                        onValueChangeFinished = {
                            val snapped = budgetDraft.toInt()
                            if (snapped != s.memoryBudget) s.applyMemoryBudget(snapped)
                        },
                        valueRange = MemoryStore.MIN_BUDGET_CHARS.toFloat()..MemoryStore.MAX_BUDGET_CHARS.toFloat(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        MEMORY_BUDGET_PRESETS.forEach { (chars, label) ->
                            val active = shownBudget == chars
                            Chip(
                                modifier = Modifier.weight(1f),
                                colors = if (active) accentChipColors else CouiChipDefaults.colors(isDark),
                                onClick = {
                                    budgetDraft = chars.toFloat()
                                    if (chars != s.memoryBudget) s.applyMemoryBudget(chars)
                                },
                            ) {
                                Text(
                                    text = label,
                                    kind = CouiTextKind.Chip,
                                    color = if (active) cs.accent else cs.onSurface,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }

        // 3. 记忆管理（补齐 Divider 与右箭头）
        item {
            Group(title = "记忆管理") {
                SettingItem(
                    title = "记忆文件",
                    summary = "全屏编辑 MEMORY.md 原文",
                    value = "${s.memoryTotalChars} 字",
                    valueColor = cs.onSurfaceVariant,
                    showArrow = true,
                    onClick = { onNavigate(SettingsPage.MemoryEditor) },
                )
                Divider()
                SettingItem(
                    title = "快速追加一条",
                    summary = "按分类标签写入核心区",
                    value = "新增",
                    valueColor = cs.accent,
                    showArrow = true,
                    onClick = { onNavigate(SettingsPage.MemoryAdd) },
                )
                Divider()
                SettingItem(
                    title = "清理重复条目",
                    summary = "删除核心区里内容完全重复的条目",
                    value = "去重",
                    valueColor = cs.accent,
                    onClick = {
                        val n = MemoryStore.dedupe(ctx)
                        s.refreshMemoryState()
                        Toast.makeText(ctx, if (n > 0) "已清理 $n 条重复记忆" else "没有重复条目", Toast.LENGTH_SHORT).show()
                    },
                )
            }
        }

        // 4. 核心记忆预览 + Chip 标签筛选 + 编辑/复制/删除菜单
        item {
            Group(title = "核心记忆预览（${filteredMemories.size}/${s.memories.size}）") {
                if (filterTags.size > 1) {
                    LazyRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(filterTags) { tag ->
                            val selected = selectedTag == tag
                            Chip(
                                colors = if (selected) accentChipColors else CouiChipDefaults.colors(isDark),
                                onClick = { selectedTag = tag },
                            ) {
                                Text(
                                    text = tag,
                                    kind = CouiTextKind.Chip,
                                    color = if (selected) cs.accent else cs.onSurface,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                    Divider()
                }
                if (filteredMemories.isEmpty()) {
                    Item(
                        title = {
                            Text(
                                text = if (s.memories.isEmpty()) "暂无核心记忆条目" else "「$selectedTag」分类下暂无条目",
                                kind = CouiTextKind.ItemTitle,
                                color = cs.onSurface,
                            )
                        },
                        summary = {
                            Text(
                                text = "点「快速追加一条」添加常用偏好、设备信息或项目规范，之后每次对话都会带上。",
                                kind = CouiTextKind.ItemSummary,
                                color = cs.onSurfaceVariant,
                            )
                        },
                    )
                } else {
                    filteredMemories.forEachIndexed { idx, (mem, tag, body) ->
                        if (idx > 0) Divider()
                        Item(
                            title = {
                                Text(
                                    text = body,
                                    kind = CouiTextKind.ItemTitle,
                                    color = cs.onSurface,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            summary = {
                                Row(
                                    modifier = Modifier.padding(top = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = tag,
                                        kind = CouiTextKind.GroupFooter,
                                        color = if (tag == "未分类") cs.onSurfaceVariant else cs.accent,
                                        maxLines = 1,
                                        modifier = Modifier
                                            .clip(CouiCapsuleShape)
                                            .background(
                                                if (tag == "未分类") cs.onSurface.copy(alpha = if (isDark) 0.10f else 0.06f)
                                                else cs.controlAccent.copy(alpha = if (isDark) 0.18f else 0.10f),
                                            )
                                            .padding(horizontal = 8.dp, vertical = 2.dp),
                                    )
                                }
                            },
                            trailing = {
                                Box(
                                    Modifier
                                        .size(40.dp)
                                        .clip(CouiShape(10.dp, 3f))
                                        .clickable { menuTargetId = mem.id },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = CouiIcons.Outlined.More,
                                        contentDescription = "记忆操作",
                                        tint = cs.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    if (menuTargetId == mem.id) {
                                        Menu(
                                            expanded = true,
                                            onDismissRequest = { if (menuTargetId == mem.id) menuTargetId = null },
                                            items = listOf(
                                                CouiMenuItem("edit", "编辑", icon = CouiIcons.Outlined.Pen),
                                                CouiMenuItem("copy", "复制内容", icon = CouiIcons.Outlined.LayoutSpliced),
                                                CouiMenuItem(
                                                    "delete",
                                                    "删除",
                                                    icon = CouiIcons.Outlined.Delete,
                                                    iconTint = CouiDestructive,
                                                    dividerBefore = true,
                                                ),
                                            ),
                                            onItemClick = { clicked ->
                                                menuTargetId = null
                                                when (clicked.value) {
                                                    "edit" -> editTarget = Triple(mem, tag, body)
                                                    "copy" -> {
                                                        clipboard.setText(AnnotatedString(body))
                                                        Toast.makeText(ctx, "已复制该条记忆", Toast.LENGTH_SHORT).show()
                                                    }
                                                    "delete" -> deleteTarget = mem
                                                }
                                            },
                                        )
                                    }
                                }
                            },
                            onClick = { editTarget = Triple(mem, tag, body) },
                        )
                    }
                }
            }
        }

        item { Spacer(Modifier.height(24.dp)) }
    }

    editTarget?.let { (mem, initialTag, initialBody) ->
        MemoryEditDialog(
            ctx = ctx,
            existingMemories = s.memories,
            initialTag = if (initialTag == "未分类") MEMORY_PRESET_TAGS.first() else initialTag,
            initialBody = initialBody,
            onDismiss = { editTarget = null },
            onDelete = {
                editTarget = null
                deleteTarget = mem
            },
            onSave = { tag, body ->
                s.updateMemory(mem.id, "[$tag] $body")
                editTarget = null
                Toast.makeText(ctx, "已更新记忆", Toast.LENGTH_SHORT).show()
            },
        )
    }

    deleteTarget?.let { target ->
        val (_, body) = parseMemoryTag(target.content)
        Dialog(
            onDismissRequest = { deleteTarget = null },
            title = "删除这条记忆？",
            message = body.take(80),
            dismissAction = CouiDialogAction("取消", onClick = { deleteTarget = null }),
            confirmAction = dangerAction(text = "删除") {
                s.removeMemory(target.id)
                deleteTarget = null
                Toast.makeText(ctx, "已删除该条记忆", Toast.LENGTH_SHORT).show()
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MemoryEditDialog(
    ctx: Context,
    existingMemories: List<MemoryItem>,
    initialTag: String,
    initialBody: String,
    onDismiss: () -> Unit,
    onDelete: () -> Unit,
    onSave: (tag: String, body: String) -> Unit,
) {
    val cs = CouiTheme.colorScheme
    val isDark = CouiTheme.isDark
    var customTags by remember { mutableStateOf(loadMemoryCustomTags(ctx)) }
    var selectedTag by remember(initialTag, initialBody) { mutableStateOf(initialTag) }
    var body by remember(initialTag, initialBody) { mutableStateOf(initialBody) }
    var showAddTag by remember { mutableStateOf(false) }
    val tagChoices = remember(customTags, existingMemories, initialTag) {
        allMemoryTags(ctx, existingMemories, initialTag)
    }
    val accentChipColors = CouiChipDefaults.colors(isDark).copy(
        container = cs.controlAccent.copy(alpha = if (isDark) 0.20f else 0.10f),
        content = cs.accent,
    )
    Dialog(
        onDismissRequest = onDismiss,
        title = "编辑核心记忆",
        dismissAction = CouiDialogAction("取消", onClick = onDismiss),
        confirmAction = CouiDialogAction(
            text = "保存",
            style = CouiButtonStyle.Primary,
            enabled = body.trim().isNotEmpty(),
            onClick = { onSave(selectedTag, body.trim()) },
        ),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 420.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                tagChoices.forEach { tag ->
                    val active = selectedTag == tag
                    Chip(
                        colors = if (active) accentChipColors else CouiChipDefaults.colors(isDark),
                        onClick = { selectedTag = tag },
                    ) {
                        Text(
                            text = tag,
                            kind = CouiTextKind.Chip,
                            color = if (active) cs.accent else cs.onSurface,
                            maxLines = 1,
                        )
                    }
                }
                Chip(
                    onClick = { showAddTag = true },
                    icon = {
                        Icon(
                            imageVector = CouiIcons.Outlined.Add,
                            contentDescription = "添加分类",
                            tint = cs.accent,
                            modifier = Modifier.size(14.dp),
                        )
                    },
                ) {
                    Text(
                        text = "添加分类",
                        kind = CouiTextKind.Chip,
                        color = cs.accent,
                        maxLines = 1,
                    )
                }
            }
            UnderlinedTextField(
                value = body,
                onValueChange = { body = it },
                title = "记忆内容",
                placeholder = "输入需要长期记住的事实或偏好",
                minLines = 2,
                maxLines = 6,
                clearable = true,
                contentPadding = PaddingValues(start = 0.dp, top = 8.dp, end = 0.dp, bottom = 10.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Button(style = CouiButtonStyle.Transparent, onClick = onDelete) {
                    Text(text = "删除此条", kind = CouiTextKind.Button, color = CouiDestructive)
                }
            }
        }
    }
    if (showAddTag) {
        AddMemoryTagDialog(
            onDismiss = { showAddTag = false },
            onAdd = { newTag ->
                val next = (customTags + newTag).distinct()
                saveMemoryCustomTags(ctx, next)
                customTags = next
                selectedTag = newTag
                showAddTag = false
            },
        )
    }
}

@Composable
private fun AddMemoryTagDialog(
    onDismiss: () -> Unit,
    onAdd: (String) -> Unit,
) {
    val cs = CouiTheme.colorScheme
    var tagDraft by remember { mutableStateOf("") }
    val clean = tagDraft.trim().removeSurrounding("[", "]").trim()
    val valid = clean.isNotEmpty() && clean.length <= 12 && !clean.contains(']')
    Dialog(
        onDismissRequest = onDismiss,
        title = "添加分类标签",
        dismissAction = CouiDialogAction("取消", onClick = onDismiss),
        confirmAction = CouiDialogAction(
            text = "添加",
            style = CouiButtonStyle.Primary,
            enabled = valid,
            onClick = { onAdd(clean) },
        ),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 8.dp),
        ) {
            UnderlinedTextField(
                value = tagDraft,
                onValueChange = { if (it.length <= 12) tagDraft = it },
                title = "分类名称",
                placeholder = "例如 工作、学习、设备（最多 12 字）",
                clearable = true,
                contentPadding = PaddingValues(start = 0.dp, top = 8.dp, end = 0.dp, bottom = 10.dp),
                modifier = Modifier.fillMaxWidth(),
            )
            if (clean.contains(']')) {
                Text(
                    text = "分类名称不能包含方括号",
                    kind = CouiTextKind.GroupFooter,
                    color = CouiDestructive,
                )
            }
        }
    }
}

/** 2. 全屏二级页：编辑 MEMORY.md 原文。 */
@Composable
internal fun MemoryFileEditorScreen(
    s: AgySession,
    pad: PaddingValues,
    onDone: () -> Unit,
) {
    val ctx = LocalContext.current
    val cs = CouiTheme.colorScheme
    val clipboard = LocalClipboardManager.current
    var text by remember(s.memoryText) { mutableStateOf(s.memoryText) }
    val filePath = remember(ctx) { runCatching { MemoryStore.file(ctx).absolutePath }.getOrDefault("") }

    SettingsLazyList(pad) {
        item {
            Group(
                title = "Markdown 原文",
                footer = "「# 核心记忆」下的内容会自动注入；其余二级标题（如「## 自动记录」）作为细节区留在文件中。",
            ) {
                Item(
                    title = {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(text = "MEMORY.md", kind = CouiTextKind.ItemTitle, color = cs.onSurface)
                            Text(
                                text = "${text.length} 字 · ≈${formatApproxTokens(text.length)} tokens",
                                kind = CouiTextKind.ItemValue,
                                color = cs.accent,
                            )
                        }
                    },
                    summary = {
                        Row(
                            modifier = Modifier.padding(top = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (filePath.isNotEmpty()) {
                                Chip(
                                    onClick = {
                                        clipboard.setText(AnnotatedString(filePath))
                                        Toast.makeText(ctx, "已复制文件路径", Toast.LENGTH_SHORT).show()
                                    },
                                ) {
                                    Text(text = "复制路径", kind = CouiTextKind.Chip, color = cs.onSurface)
                                }
                            }
                            Chip(
                                onClick = {
                                    clipboard.setText(AnnotatedString(text))
                                    Toast.makeText(ctx, "已复制全文", Toast.LENGTH_SHORT).show()
                                },
                            ) {
                                Text(text = "复制全文", kind = CouiTextKind.Chip, color = cs.onSurface)
                            }
                        }
                    },
                )
                Divider()
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    if (text.isEmpty()) {
                        Text(
                            text = "# 核心记忆\n\n- [个人偏好] 回复简洁直接\n\n## 自动记录\n",
                            kind = CouiTextKind.ItemSummary,
                            color = cs.onSurfaceVariant,
                        )
                    }
                    BasicTextField(
                        value = text,
                        onValueChange = { text = it },
                        textStyle = TextStyle(
                            color = cs.onSurface,
                            fontSize = 14.sp,
                            lineHeight = 22.sp,
                            fontFamily = FontFamily.Monospace,
                        ),
                        cursorBrush = SolidColor(cs.accent),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 280.dp),
                    )
                }
            }
        }
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Button(
                    style = CouiButtonStyle.Secondary,
                    modifier = Modifier.weight(1f),
                    onClick = onDone,
                ) {
                    Text(text = "取消", kind = CouiTextKind.Button, color = cs.onSurface)
                }
                Button(
                    style = CouiButtonStyle.Primary,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        s.saveMemoryText(text)
                        Toast.makeText(ctx, "记忆文件已保存", Toast.LENGTH_SHORT).show()
                        onDone()
                    },
                ) {
                    Text(text = "保存文件", kind = CouiTextKind.Button, color = Color.White)
                }
            }
        }
    }
}

/** 3. 全屏二级页：新增一条核心记忆（原生 COUI Chip 标签 + UnderlinedTextField）。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MemoryAddScreen(
    s: AgySession,
    pad: PaddingValues,
    onDone: () -> Unit,
) {
    val ctx = LocalContext.current
    val cs = CouiTheme.colorScheme
    val isDark = CouiTheme.isDark
    var customTags by remember { mutableStateOf(loadMemoryCustomTags(ctx)) }
    var selectedTag by remember { mutableStateOf(MEMORY_PRESET_TAGS.first()) }
    var content by remember { mutableStateOf("") }
    var showAddTag by remember { mutableStateOf(false) }
    val tagChoices = remember(customTags, s.memories) {
        allMemoryTags(ctx, s.memories)
    }
    val accentChipColors = CouiChipDefaults.colors(isDark).copy(
        container = cs.controlAccent.copy(alpha = if (isDark) 0.20f else 0.10f),
        content = cs.accent,
    )

    SettingsLazyList(pad) {
        item {
            Group(
                title = "分类标签",
                footer = "保存时自动加上 [$selectedTag] 前缀，便于按分类筛选；点击自定义标签后的 × 可移除。",
            ) {
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    tagChoices.forEach { tag ->
                        val active = selectedTag == tag
                        val isCustom = tag !in MEMORY_PRESET_TAGS && tag in customTags
                        Chip(
                            colors = if (active) accentChipColors else CouiChipDefaults.colors(isDark),
                            onClick = { selectedTag = tag },
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = tag,
                                    kind = CouiTextKind.Chip,
                                    color = if (active) cs.accent else cs.onSurface,
                                    maxLines = 1,
                                )
                                if (isCustom) {
                                    Icon(
                                        imageVector = CouiIcons.Outlined.Close,
                                        contentDescription = "删除分类 $tag",
                                        tint = if (active) cs.accent else cs.onSurfaceVariant,
                                        modifier = Modifier
                                            .size(12.dp)
                                            .clickable {
                                                val next = customTags.filterNot { it == tag }
                                                saveMemoryCustomTags(ctx, next)
                                                customTags = next
                                                if (selectedTag == tag) selectedTag = MEMORY_PRESET_TAGS.first()
                                            },
                                    )
                                }
                            }
                        }
                    }
                    Chip(
                        onClick = { showAddTag = true },
                        icon = {
                            Icon(
                                imageVector = CouiIcons.Outlined.Add,
                                contentDescription = "添加分类",
                                tint = cs.accent,
                                modifier = Modifier.size(14.dp),
                            )
                        },
                    ) {
                        Text(
                            text = "添加分类",
                            kind = CouiTextKind.Chip,
                            color = cs.accent,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
        item {
            Group(title = "记忆内容") {
                UnderlinedTextField(
                    value = content,
                    onValueChange = { content = it },
                    placeholder = "例如：我的主力机是 Galaxy Z Fold8，回复默认使用简体中文",
                    minLines = 3,
                    maxLines = 8,
                    clearable = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Button(
                    style = CouiButtonStyle.Secondary,
                    modifier = Modifier.weight(1f),
                    onClick = onDone,
                ) {
                    Text(text = "取消", kind = CouiTextKind.Button, color = cs.onSurface)
                }
                Button(
                    style = CouiButtonStyle.Primary,
                    enabled = content.trim().isNotEmpty(),
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val clean = content.trim()
                        if (clean.isNotEmpty()) {
                            s.addMemory("[$selectedTag] $clean")
                            Toast.makeText(ctx, "已添加到核心记忆（$selectedTag）", Toast.LENGTH_SHORT).show()
                            onDone()
                        }
                    },
                ) {
                    Text(text = "保存到核心区", kind = CouiTextKind.Button, color = Color.White)
                }
            }
        }
    }
    if (showAddTag) {
        AddMemoryTagDialog(
            onDismiss = { showAddTag = false },
            onAdd = { newTag ->
                val next = (customTags + newTag).distinct()
                saveMemoryCustomTags(ctx, next)
                customTags = next
                selectedTag = newTag
                showAddTag = false
            },
        )
    }
}
