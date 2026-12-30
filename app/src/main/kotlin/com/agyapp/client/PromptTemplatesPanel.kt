package com.agyapp.client

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.itos.coui.button.Button
import com.itos.coui.button.CouiButtonStyle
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
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.textfield.UnderlinedTextField
import com.itos.coui.theme.CouiTheme

private val TEMPLATE_TRIGGER_RE = Regex("^[A-Za-z0-9_\u4e00-\u9fa5-]+$")
private const val TEMPLATE_MAX_CONTENT = 2000

/** 输入模板管理：搜索、查看、点击编辑、多行新增、复制、删除与恢复默认模板。 */
@Composable
internal fun PromptTemplatesPanel(
    ctx: Context,
    pad: PaddingValues,
) {
    val cs = CouiTheme.colorScheme
    val isDark = CouiTheme.isDark
    val clipboard = LocalClipboardManager.current
    var templates by remember { mutableStateOf(PromptTemplateStore.load(ctx)) }
    var searchQuery by remember { mutableStateOf("") }
    var menuTargetId by remember { mutableStateOf<String?>(null) }
    var showEditor by remember { mutableStateOf(false) }
    var editorInitial by remember { mutableStateOf<PromptTemplate?>(null) }
    var deleteTarget by remember { mutableStateOf<PromptTemplate?>(null) }

    val filtered = remember(templates, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) templates
        else templates.filter {
            it.title.lowercase().contains(q) ||
                it.trigger.lowercase().contains(q) ||
                it.content.lowercase().contains(q)
        }
    }

    fun copyContent(tpl: PromptTemplate) {
        clipboard.setText(AnnotatedString(tpl.content))
        Toast.makeText(ctx, "已复制「${tpl.title}」内容", Toast.LENGTH_SHORT).show()
    }

    fun restoreDefaults() {
        val existingTriggers = templates.map { it.trigger.lowercase() }.toSet()
        val missing = PromptTemplateStore.defaultTemplates().filter { it.trigger.lowercase() !in existingTriggers }
        if (missing.isEmpty()) {
            Toast.makeText(ctx, "内置模板已全部存在", Toast.LENGTH_SHORT).show()
        } else {
            val next = templates + missing
            PromptTemplateStore.save(ctx, next)
            templates = next
            Toast.makeText(ctx, "已恢复 ${missing.size} 个默认模板", Toast.LENGTH_SHORT).show()
        }
    }

    SettingsLazyList(pad) {
        if (templates.size > 4) {
            item {
                Group {
                    UnderlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = "筛选模板名称、触发词或内容…",
                        clearable = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }

        item {
            Group(
                title = if (searchQuery.isBlank()) "输入模板（${templates.size}）"
                else "筛选结果（${filtered.size}/${templates.size}）",
                footer = "在聊天输入框键入 /触发词 可快速插入模板；点击任意模板即可编辑",
            ) {
                if (filtered.isEmpty()) {
                    Item(
                        title = {
                            Text(
                                text = if (templates.isEmpty()) "暂无模板" else "没有匹配的模板",
                                kind = CouiTextKind.ItemTitle,
                                color = cs.onSurfaceVariant,
                            )
                        },
                        summary = {
                            Text(
                                text = if (templates.isEmpty()) "点下方「添加模板」新建，或一键恢复默认模板" else "换个关键词试试",
                                kind = CouiTextKind.ItemSummary,
                                color = cs.onSurfaceVariant,
                            )
                        },
                        trailing = {},
                    )
                } else {
                    filtered.forEachIndexed { idx, tpl ->
                        if (idx > 0) Divider()
                        Item(
                            title = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = tpl.title,
                                        kind = CouiTextKind.ItemTitle,
                                        color = cs.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    Text(
                                        text = "/${tpl.trigger}",
                                        kind = CouiTextKind.GroupFooter,
                                        color = cs.accent,
                                        maxLines = 1,
                                        modifier = Modifier
                                            .clip(CouiCapsuleShape)
                                            .background(cs.controlAccent.copy(alpha = if (isDark) 0.18f else 0.10f))
                                            .padding(horizontal = 8.dp, vertical = 2.dp),
                                    )
                                }
                            },
                            summary = {
                                Text(
                                    text = tpl.content.replace('\n', ' ').trim(),
                                    kind = CouiTextKind.ItemSummary,
                                    color = cs.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            trailing = {
                                Box(
                                    Modifier
                                        .size(40.dp)
                                        .clip(CouiShape(10.dp, 3f))
                                        .clickable { menuTargetId = tpl.id },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = CouiIcons.Outlined.More,
                                        contentDescription = "模板操作",
                                        tint = cs.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    if (menuTargetId == tpl.id) {
                                        Menu(
                                            expanded = true,
                                            onDismissRequest = { if (menuTargetId == tpl.id) menuTargetId = null },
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
                                                    "edit" -> {
                                                        editorInitial = tpl
                                                        showEditor = true
                                                    }
                                                    "copy" -> copyContent(tpl)
                                                    "delete" -> deleteTarget = tpl
                                                }
                                            },
                                        )
                                    }
                                }
                            },
                            onClick = {
                                editorInitial = tpl
                                showEditor = true
                            },
                        )
                    }
                }
            }
        }

        item {
            Group {
                Item(
                    title = {
                        Text(text = "添加模板", kind = CouiTextKind.ItemTitle, color = cs.accent)
                    },
                    summary = {
                        Text(
                            text = "支持多行正文与自定义 /触发词",
                            kind = CouiTextKind.ItemSummary,
                            color = cs.onSurfaceVariant,
                        )
                    },
                    trailing = {
                        Icon(
                            imageVector = CouiIcons.Outlined.Add,
                            contentDescription = null,
                            tint = cs.accent,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    onClick = {
                        editorInitial = null
                        showEditor = true
                    },
                )
                Divider()
                Item(
                    title = {
                        Text(text = "恢复默认模板", kind = CouiTextKind.ItemTitle, color = cs.onSurface)
                    },
                    summary = {
                        Text(
                            text = "补回已删除的内置模板（不会覆盖现有自定义）",
                            kind = CouiTextKind.ItemSummary,
                            color = cs.onSurfaceVariant,
                        )
                    },
                    onClick = { restoreDefaults() },
                )
            }
        }

        item { Spacer(Modifier.height(24.dp)) }
    }

    if (showEditor) {
        PromptTemplateEditorDialog(
            initial = editorInitial,
            existing = templates,
            onDismiss = {
                showEditor = false
                editorInitial = null
            },
            onCopy = editorInitial?.let { tpl -> { copyContent(tpl) } },
            onDelete = editorInitial?.let { tpl ->
                {
                    showEditor = false
                    editorInitial = null
                    deleteTarget = tpl
                }
            },
            onSave = { trigger, title, content ->
                val cur = editorInitial
                val next = if (cur != null) {
                    templates.map { if (it.id == cur.id) cur.copy(trigger = trigger, title = title, content = content) else it }
                } else {
                    templates + PromptTemplate(trigger = trigger, title = title, content = content)
                }
                PromptTemplateStore.save(ctx, next)
                templates = next
                showEditor = false
                editorInitial = null
                Toast.makeText(ctx, if (cur != null) "已保存更改" else "已添加 /$trigger", Toast.LENGTH_SHORT).show()
            },
        )
    }

    deleteTarget?.let { target ->
        Dialog(
            onDismissRequest = { deleteTarget = null },
            title = "删除模板？",
            message = "将删除模板「${target.title}」（/${target.trigger}）。",
            dismissAction = CouiDialogAction("取消", onClick = { deleteTarget = null }),
            confirmAction = dangerAction(text = "删除") {
                val next = templates.filterNot { it.id == target.id }
                PromptTemplateStore.save(ctx, next)
                templates = next
                deleteTarget = null
            },
        )
    }
}

@Composable
private fun PromptTemplateEditorDialog(
    initial: PromptTemplate?,
    existing: List<PromptTemplate>,
    onDismiss: () -> Unit,
    onCopy: (() -> Unit)?,
    onDelete: (() -> Unit)?,
    onSave: (trigger: String, title: String, content: String) -> Unit,
) {
    val cs = CouiTheme.colorScheme
    val isDark = CouiTheme.isDark
    val editing = initial != null
    var trigger by remember(initial?.id) { mutableStateOf(initial?.trigger.orEmpty()) }
    var title by remember(initial?.id) { mutableStateOf(initial?.title.orEmpty()) }
    var content by remember(initial?.id) { mutableStateOf(initial?.content.orEmpty()) }

    val cleanTrigger = trigger.trim().removePrefix("/")
    val cleanTitle = title.trim()
    val cleanContent = content.trim()

    val validationError = when {
        trigger.isBlank() && title.isBlank() && content.isBlank() -> null
        cleanTrigger.isNotEmpty() && !TEMPLATE_TRIGGER_RE.matches(cleanTrigger) ->
            "触发词只能包含中英文、数字、下划线和连字符"
        cleanTrigger.length > 50 -> "触发词不能超过 50 个字符"
        cleanTitle.length > 50 -> "标题不能超过 50 个字符"
        content.length > TEMPLATE_MAX_CONTENT -> "内容不能超过 $TEMPLATE_MAX_CONTENT 个字符"
        cleanTrigger.isNotEmpty() && existing.any {
            it.id != initial?.id && it.trigger.equals(cleanTrigger, ignoreCase = true)
        } -> "已存在同名触发词 /$cleanTrigger"
        else -> null
    }
    val canSave = cleanTrigger.isNotEmpty() &&
        cleanTitle.isNotEmpty() &&
        cleanContent.isNotEmpty() &&
        validationError == null

    val flushPadding = PaddingValues(start = 0.dp, top = 8.dp, end = 0.dp, bottom = 10.dp)

    Dialog(
        onDismissRequest = onDismiss,
        title = if (editing) "编辑输入模板" else "添加输入模板",
        dismissAction = CouiDialogAction("取消", onClick = onDismiss),
        confirmAction = CouiDialogAction(
            text = "保存",
            style = CouiButtonStyle.Primary,
            enabled = canSave,
            onClick = { onSave(cleanTrigger, cleanTitle, content.trimEnd()) },
        ),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 460.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            UnderlinedTextField(
                value = trigger,
                onValueChange = { trigger = it.removePrefix("/") },
                title = "触发词（不含斜杠）",
                placeholder = "例如 summary",
                clearable = true,
                contentPadding = flushPadding,
                leading = {
                    Text(
                        text = "/",
                        kind = CouiTextKind.ItemTitle,
                        color = cs.accent,
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            )
            UnderlinedTextField(
                value = title,
                onValueChange = { title = it },
                title = "标题",
                placeholder = "例如 总结要点",
                clearable = true,
                contentPadding = flushPadding,
                modifier = Modifier.fillMaxWidth(),
            )
            UnderlinedTextField(
                value = content,
                onValueChange = { if (it.length <= TEMPLATE_MAX_CONTENT) content = it },
                title = "模板内容",
                placeholder = "键入触发词后插入的正文，支持多行",
                minLines = 3,
                maxLines = 6,
                clearable = true,
                counter = "${content.length}/$TEMPLATE_MAX_CONTENT",
                counterIsError = content.length >= TEMPLATE_MAX_CONTENT,
                contentPadding = flushPadding,
                modifier = Modifier.fillMaxWidth(),
            )
            if (validationError != null) {
                Text(
                    text = validationError,
                    kind = CouiTextKind.GroupFooter,
                    color = CouiDestructive,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(CouiShape(10.dp, 3f))
                        .background(CouiDestructive.copy(alpha = if (isDark) 0.16f else 0.08f))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }
            if (onCopy != null || onDelete != null) {
                Divider()
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (onCopy != null) {
                        Button(
                            modifier = Modifier.weight(1f),
                            style = CouiButtonStyle.Secondary,
                            onClick = onCopy,
                        ) {
                            Text(text = "复制内容", kind = CouiTextKind.Button, color = cs.onSurface)
                        }
                    }
                    if (onDelete != null) {
                        Button(
                            modifier = Modifier.weight(1f),
                            style = CouiButtonStyle.Transparent,
                            onClick = onDelete,
                        ) {
                            Text(text = "删除", kind = CouiTextKind.Button, color = CouiDestructive)
                        }
                    }
                }
            }
        }
    }
}
