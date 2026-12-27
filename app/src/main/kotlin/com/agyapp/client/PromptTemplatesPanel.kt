package com.agyapp.client

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.Dialog
import com.itos.coui.dialog.InputDialog
import com.itos.coui.layout.Divider
import com.itos.coui.layout.Group
import com.itos.coui.layout.Item
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme

private val TEMPLATE_TRIGGER_RE = Regex("^[A-Za-z0-9_\u4e00-\u9fa5-]+$")

/** 输入模板管理：查看现有 `/触发词` 模板、删除、添加新模板。 */
@Composable
internal fun PromptTemplatesPanel(
    ctx: Context,
    pad: PaddingValues,
) {
    val cs = CouiTheme.colorScheme
    var templates by remember { mutableStateOf(PromptTemplateStore.load(ctx)) }
    var showAdd by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<PromptTemplate?>(null) }

    SettingsLazyList(pad) {
        item {
            Group(
                title = "输入模板（${templates.size}）",
                footer = "在聊天输入框键入 /触发词 可快速插入模板内容；触发词不含斜杠",
            ) {
                templates.forEachIndexed { idx, tpl ->
                    if (idx > 0) Divider()
                    Item(
                        title = {
                            Text(
                                text = "${tpl.title}  /${tpl.trigger}",
                                kind = CouiTextKind.ItemTitle,
                                color = cs.onSurface,
                            )
                        },
                        summary = {
                            Text(
                                text = tpl.content.replace('\n', ' ').take(80),
                                kind = CouiTextKind.ItemSummary,
                                color = cs.onSurfaceVariant,
                            )
                        },
                        trailing = {
                            Text(
                                text = "删除",
                                kind = CouiTextKind.ItemValue,
                                color = CouiDestructive,
                                modifier = Modifier.clickable { deleteTarget = tpl },
                            )
                        },
                        onClick = {},
                    )
                }
                if (templates.isNotEmpty()) Divider()
                Item(
                    title = {
                        Text(text = "添加模板", kind = CouiTextKind.ItemTitle, color = cs.accent)
                    },
                    onClick = { showAdd = true },
                )
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }

    if (showAdd) {
        val state = rememberTextFieldState("")
        InputDialog(
            state = state,
            onDismissRequest = { showAdd = false },
            title = "添加输入模板",
            placeholder = "触发词|标题|内容",
            dismissAction = CouiDialogAction("取消", onClick = { showAdd = false }),
            confirmAction = CouiDialogAction(
                text = "保存",
                style = com.itos.coui.button.CouiButtonStyle.Primary,
                onClick = {
                    val parts = state.text.toString().split("|", limit = 3)
                    val trigger = parts.getOrNull(0)?.trim().orEmpty().removePrefix("/")
                    val title = parts.getOrNull(1)?.trim().orEmpty()
                    val content = parts.getOrNull(2)?.trim().orEmpty()
                    val err = when {
                        trigger.isEmpty() || title.isEmpty() || content.isEmpty() -> "格式：触发词|标题|内容"
                        !TEMPLATE_TRIGGER_RE.matches(trigger) -> "触发词只能包含中英文、数字、下划线和连字符"
                        trigger.length > 50 || title.length > 50 -> "触发词和标题不能超过 50 个字符"
                        content.length > 2000 -> "内容不能超过 2000 个字符"
                        templates.any { it.trigger.equals(trigger, ignoreCase = true) } -> "已存在同名触发词 /$trigger"
                        else -> null
                    }
                    if (err != null) {
                        Toast.makeText(ctx, err, Toast.LENGTH_SHORT).show()
                    } else {
                        val next = templates + PromptTemplate(trigger = trigger, title = title, content = content)
                        PromptTemplateStore.save(ctx, next)
                        templates = next
                        showAdd = false
                    }
                },
            ),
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
