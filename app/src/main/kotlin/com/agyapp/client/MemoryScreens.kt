package com.agyapp.client

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.ui.text.font.FontFamily
import com.itos.coui.button.Button
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.layout.Divider
import com.itos.coui.layout.Group
import com.itos.coui.layout.Item
import com.itos.coui.slider.Slider
import com.itos.coui.switch.Switch
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme
import kotlin.math.roundToInt
import java.util.Locale
import androidx.compose.ui.graphics.Color
import com.itos.coui.button.CouiButtonColors

private val MEMORY_PRESET_TAGS = listOf("个人偏好", "设备环境", "项目规范", "常用路径", "其他")
private val MEMORY_BUDGET_PRESETS = listOf(4_000 to "4K", 8_000 to "8K", 16_000 to "16K", 32_000 to "32K")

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

/** 长期记忆库主面板（COUI 原生控件 + 容量概览 + 快捷档位 + 标签筛选）。 */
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
    var selectedTag by remember { mutableStateOf("全部") }

    val ratio = if (s.memoryBudget > 0) {
        (s.memoryCoreChars.toFloat() / s.memoryBudget.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val barColor = when {
        ratio >= 0.9f -> ThemeTokens.danger(isDark)
        ratio >= 0.7f -> ThemeTokens.warning(isDark)
        else -> cs.accent
    }
    val pct = (ratio * 100f).toInt()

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
        // 4. 顶部容量概览条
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
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(cs.onSurface.copy(alpha = 0.08f)),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(ratio.coerceAtLeast(if (s.memoryCoreChars > 0) 0.02f else 0f))
                                        .fillMaxHeight()
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(barColor),
                                )
                            }
                            Text(
                                text = "文件总计 ${s.memoryTotalChars} 字 · 核心区约 ${formatApproxTokens(s.memoryCoreChars)} tokens（上限约 ${formatApproxTokens(s.memoryBudget)} tokens）",
                                kind = CouiTextKind.ItemSummary,
                                color = cs.onSurfaceVariant,
                            )
                        }
                    },
                )
            }
        }

        // 1 & 3. 注入设置（COUI 原生 Switch + COUI 原生 Slider）
        item {
            Group(
                title = "注入设置",
                footer = "核心区每次对话自动注入；细节区留在文件中，助手按需读取。",
            ) {
                Item(
                    title = { Text(text = "启用记忆注入", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
                    summary = {
                        Text(
                            text = if (s.memoryEnabled) "新会话自动注入核心区记忆" else "已暂停注入，记忆文件仍保留",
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
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(text = "注入字数上限", kind = CouiTextKind.ItemTitle, color = cs.onSurface)
                        Text(
                            text = "${s.memoryBudget} 字 · ≈${formatApproxTokens(s.memoryBudget)} tokens",
                            kind = CouiTextKind.ItemValue,
                            color = cs.accent,
                            modifier = Modifier.clickable { dlg.editMemoryBudget = true },
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    var budgetDraft by remember(s.memoryBudget) { mutableFloatStateOf(s.memoryBudget.toFloat()) }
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
                }
            }
        }

        // 2. 记忆管理（独立纯白分组，避免混排导致底色异常）
        item {
            Group(title = "记忆管理") {
                SettingItem(
                    title = "记忆文件",
                    summary = "全屏编辑 MEMORY.md 原文",
                    value = "${s.memoryTotalChars} 字",
                    valueColor = cs.onSurfaceVariant,
                    onClick = { onNavigate(SettingsPage.MemoryEditor) },
                )
                SettingItem(
                    title = "快速追加一条",
                    summary = "按分类标签写入核心区",
                    value = "新增",
                    valueColor = cs.accent,
                    onClick = { onNavigate(SettingsPage.MemoryAdd) },
                )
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

        // 5 & 12. 核心记忆预览 + 标签分类筛选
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
                            Button(
                                text = tag,
                                style = if (selected) CouiButtonStyle.Primary else CouiButtonStyle.Secondary,
                                onClick = { selectedTag = tag },
                            )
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
                                )
                            },
                            summary = {
                                Text(
                                    text = "分类：$tag",
                                    kind = CouiTextKind.ItemSummary,
                                    color = if (tag == "未分类") cs.onSurfaceVariant else cs.accent,
                                )
                            },
                            trailing = {
                                Button(
                                    text = "删除",
                                    style = CouiButtonStyle.Secondary,
                                    colors = CouiButtonColors(
                                        Color.Transparent,
                                        CouiDestructive,
                                        Color.Transparent,
                                        CouiDestructive.copy(alpha = 0.4f),
                                    ),
                                    onClick = {
                                        s.removeMemory(mem.id)
                                        Toast.makeText(ctx, "已删除该条记忆", Toast.LENGTH_SHORT).show()
                                    },
                                )
                            },
                        )
                    }
                }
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
    var text by remember(s.memoryText) { mutableStateOf(s.memoryText) }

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
                    text = "取消",
                    style = CouiButtonStyle.Secondary,
                    modifier = Modifier.weight(1f),
                    onClick = onDone,
                )
                Button(
                    text = "保存文件",
                    style = CouiButtonStyle.Primary,
                    modifier = Modifier.weight(1f),
                    onClick = {
                        s.saveMemoryText(text)
                        Toast.makeText(ctx, "记忆文件已保存", Toast.LENGTH_SHORT).show()
                        onDone()
                    },
                )
            }
        }
    }
}

/** 2 & 12. 全屏二级页：新增一条核心记忆（带分类标签选择）。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MemoryAddScreen(
    s: AgySession,
    pad: PaddingValues,
    onDone: () -> Unit,
) {
    val ctx = LocalContext.current
    val cs = CouiTheme.colorScheme
    var selectedTag by remember { mutableStateOf(MEMORY_PRESET_TAGS.first()) }
    var content by remember { mutableStateOf("") }

    SettingsLazyList(pad) {
        item {
            Group(
                title = "分类标签",
                footer = "保存时自动加上 [$selectedTag] 前缀，便于按分类筛选。",
            ) {
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MEMORY_PRESET_TAGS.forEach { tag ->
                        val active = selectedTag == tag
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .background(if (active) cs.accent else cs.onSurface.copy(alpha = 0.06f))
                                .clickable { selectedTag = tag }
                                .padding(horizontal = 14.dp, vertical = 7.dp),
                        ) {
                            Text(
                                text = tag,
                                kind = CouiTextKind.ItemSummary,
                                color = if (active) cs.onAccent else cs.onSurface,
                            )
                        }
                    }
                }
            }
        }
        item {
            Group(title = "记忆内容") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    if (content.isEmpty()) {
                        Text(
                            text = "例如：我的主力机是 Galaxy Z Fold8，回复默认使用简体中文",
                            kind = CouiTextKind.ItemSummary,
                            color = cs.onSurfaceVariant,
                        )
                    }
                    BasicTextField(
                        value = content,
                        onValueChange = { content = it },
                        textStyle = TextStyle(color = cs.onSurface, fontSize = 15.sp, lineHeight = 23.sp),
                        cursorBrush = SolidColor(cs.accent),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 140.dp),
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
                    text = "取消",
                    style = CouiButtonStyle.Secondary,
                    modifier = Modifier.weight(1f),
                    onClick = onDone,
                )
                Button(
                    text = "保存到核心区",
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
                )
            }
        }
    }
}
