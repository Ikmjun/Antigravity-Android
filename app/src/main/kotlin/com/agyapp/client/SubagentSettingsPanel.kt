package com.agyapp.client

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.itos.coui.button.Button
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.CouiDialogActionStyle
import com.itos.coui.dialog.Dialog
import com.itos.coui.layout.Divider
import com.itos.coui.layout.Group
import com.itos.coui.layout.Item
import com.itos.coui.switch.Switch
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.textfield.UnderlinedTextField
import com.itos.coui.theme.CouiTheme
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun thinkingLabel(key: String): String = when (key) {
    "low" -> "低"
    "medium" -> "中"
    "high" -> "高"
    else -> "自动"
}

/** 设置 → 子代理：通用与模型、内置 Subagent（explore/coder/plan）、自定义子代理，以及活动记录。 */
@Composable
internal fun SubagentSettingsPanel(pad: PaddingValues) {
    val ctx = LocalContext.current
    val cs = CouiTheme.colorScheme
    var st by remember { mutableStateOf(SubagentConfig.load(ctx)) }
    var customs by remember { mutableStateOf(SubagentConfig.customProfiles(ctx)) }
    var refresh by remember { mutableStateOf(0) }
    var editTarget by remember { mutableStateOf<SubagentProfile?>(null) }
    var detailProfile by remember { mutableStateOf<SubagentProfile?>(null) }
    var pickModel by remember { mutableStateOf(false) }
    var pickThinking by remember { mutableStateOf(false) }
    var pickBudget by remember { mutableStateOf(false) }
    val mainModel = remember(refresh) { Backends.openAiConfig(ctx).model.ifBlank { "未配置" } }

    var list by remember { mutableStateOf<List<SubagentActivity>>(emptyList()) }
    var detail by remember { mutableStateOf<SubagentActivity?>(null) }
    var confirmClear by remember { mutableStateOf(false) }
    val fmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }

    fun saveSettings(next: SubagentSettings) {
        st = next
        SubagentConfig.save(ctx, next)
    }

    LaunchedEffect(Unit) {
        SubagentTracker.attach(ctx)
        while (true) {
            list = SubagentTracker.snapshot().sortedByDescending { it.startedAt }
            delay(800)
        }
    }

    SettingsLazyList(pad) {
        item {
            Group(title = "通用与模型", footer = SubagentConfig.FOOTER) {
                Item(
                    title = {
                        Text(
                            text = "启用 Subagent",
                            kind = CouiTextKind.ItemTitle,
                            color = cs.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    summary = {
                        Text(
                            text = "关闭后模型不再获得 subagent 工具",
                            kind = CouiTextKind.ItemSummary,
                            color = cs.onSurfaceVariant,
                        )
                    },
                    trailing = {
                        Switch(
                            checked = st.enabled,
                            onCheckedChange = { saveSettings(st.copy(enabled = it)) },
                        )
                    },
                    onClick = { saveSettings(st.copy(enabled = !st.enabled)) },
                )
                Divider()
                SettingItem(
                    title = "Subagent 模型",
                    value = if (st.model.isBlank()) "跟随主模型" else st.model,
                    valueColor = cs.onSurfaceVariant,
                    summary = if (st.model.isBlank()) "当前主模型：$mainModel" else null,
                    showArrow = true,
                    onClick = { pickModel = true },
                )
                Divider()
                SettingItem(
                    title = "思考强度",
                    value = thinkingLabel(st.thinking),
                    valueColor = cs.onSurfaceVariant,
                    showArrow = true,
                    onClick = { pickThinking = true },
                )
                Divider()
                SettingItem(
                    title = "执行轮数预算",
                    value = "",
                    valueColor = cs.onSurfaceVariant,
                    summary = SubagentConfig.budgetLabel(st),
                    showArrow = true,
                    onClick = { pickBudget = true },
                )
            }
        }
        item {
            Group(title = "内置 Subagent") {
                SubagentConfig.BUILTIN.forEachIndexed { idx, p ->
                    if (idx > 0) Divider()
                    SettingItem(
                        title = p.name,
                        value = if (p.readonly) "只读" else "读写",
                        valueColor = cs.onSurfaceVariant,
                        summary = p.description,
                        showArrow = true,
                        onClick = { detailProfile = p },
                    )
                }
            }
        }
        item {
            Group(title = "自定义 Subagent") {
                customs.forEachIndexed { idx, p ->
                    if (idx > 0) Divider()
                    SettingItem(
                        title = p.name,
                        value = if (p.readonly) "只读" else "读写",
                        valueColor = cs.onSurfaceVariant,
                        summary = p.description.ifBlank { "（无描述）" },
                        showArrow = true,
                        onClick = { editTarget = p },
                    )
                }
                if (customs.isNotEmpty()) Divider()
                SettingItem(
                    title = "＋ 新增自定义子代理",
                    value = "",
                    valueColor = cs.onSurfaceVariant,
                    onClick = {
                        editTarget = SubagentProfile(id = "", name = "", description = "", prompt = "")
                    },
                )
            }
        }
        item {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(
                    text = "模型在对话中调用 subagent 工具时会在这里留下记录（最近 100 条）。",
                    kind = CouiTextKind.GroupFooter,
                    color = cs.onSurfaceVariant,
                )
            }
        }
        if (list.isEmpty()) {
            item {
                Group(title = "还没有子代理记录") {
                    SettingItem(
                        title = "在对话里让模型用 subagent 工具派发子任务后，这里会显示结果",
                        value = "",
                        valueColor = cs.onSurfaceVariant,
                    )
                }
            }
        } else {
            item {
                Group(title = "子代理记录（${list.size}）") {
                    list.forEachIndexed { idx, a ->
                        if (idx > 0) Divider()
                        val statusText = when (a.status) {
                            "running" -> "运行中 · 第 ${a.rounds} 轮"
                            "done" -> "完成 · ${a.resultChars} 字"
                            "failed" -> "失败"
                            "cancelled" -> "已取消"
                            else -> a.status
                        }
                        val statusColor = when (a.status) {
                            "running" -> cs.accent
                            "failed" -> CouiDestructive
                            else -> cs.onSurfaceVariant
                        }
                        val titleText = (a.description.ifBlank { a.id }) + "  ·  ${a.id}"
                        val tags = buildString {
                            if (a.readonly) append("只读 ")
                            if (a.fork) append("继承 ")
                        }
                        val summaryText = listOf(
                            a.parentSessionId.take(8),
                            fmt.format(Date(a.startedAt)),
                        ).joinToString(" · ") + (if (tags.isNotBlank()) " · $tags" else "")
                        Item(
                            title = {
                                Text(
                                    text = titleText,
                                    kind = CouiTextKind.ItemTitle,
                                    color = cs.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            summary = {
                                Text(
                                    text = summaryText,
                                    kind = CouiTextKind.ItemSummary,
                                    color = cs.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            trailing = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = statusText,
                                        kind = CouiTextKind.ItemValue,
                                        color = statusColor,
                                        maxLines = 1,
                                    )
                                    if (a.status == "running") {
                                        Button(
                                            text = "停止",
                                            style = CouiButtonStyle.Secondary,
                                            onClick = { SubagentTracker.requestCancel(a.parentSessionId, a.id) },
                                        )
                                    }
                                }
                            },
                            onClick = { detail = a },
                        )
                    }
                }
            }
        }
        item {
            val finishedCount = list.count { it.status != "running" }
            Group {
                SettingItem(
                    title = "清空已完成记录",
                    value = if (finishedCount == 0) "无可清空" else "$finishedCount 条",
                    valueColor = if (finishedCount == 0) cs.onSurfaceVariant else CouiDestructive,
                    onClick = { if (finishedCount > 0) confirmClear = true },
                )
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }

    // ---- 模型选择弹窗 ----
    if (pickModel) {
        var modelInput by remember { mutableStateOf(st.model) }
        val models = remember(refresh) {
            ProviderStore.modelsFor(ctx, ProviderStore.activeProviderId(ctx)).take(30)
        }
        Dialog(
            onDismissRequest = { pickModel = false },
            title = "Subagent 模型",
            dismissAction = CouiDialogAction("取消", onClick = { pickModel = false }),
            confirmAction = CouiDialogAction("完成", onClick = { pickModel = false }, style = CouiDialogActionStyle.Primary),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 8.dp),
            ) {
                Item(
                    title = {
                        Text(
                            text = "跟随主模型（$mainModel）",
                            kind = CouiTextKind.ItemTitle,
                            color = if (st.model.isBlank()) cs.accent else cs.onSurface,
                        )
                    },
                    onClick = {
                        saveSettings(st.copy(model = ""))
                        pickModel = false
                    },
                )
                if (models.isNotEmpty()) {
                    Text(
                        text = "该提供商模型",
                        kind = CouiTextKind.GroupFooter,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
                    )
                    models.forEach { m ->
                        Item(
                            title = {
                                Text(
                                    text = m,
                                    kind = CouiTextKind.ItemTitle,
                                    color = if (st.model == m) cs.accent else cs.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            onClick = {
                                saveSettings(st.copy(model = m))
                                pickModel = false
                            },
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                UnderlinedTextField(
                    modifier = Modifier.fillMaxWidth(),
                    value = modelInput,
                    onValueChange = { modelInput = it },
                    placeholder = "手填模型名",
                    clearable = modelInput.isNotEmpty(),
                )
                Spacer(Modifier.height(8.dp))
                Button(
                    text = "使用此模型",
                    style = CouiButtonStyle.Primary,
                    onClick = {
                        val name = modelInput.trim()
                        if (name.isNotEmpty()) {
                            saveSettings(st.copy(model = name))
                            pickModel = false
                        }
                    },
                )
            }
        }
    }

    // ---- 思考强度弹窗 ----
    if (pickThinking) {
        Dialog(
            onDismissRequest = { pickThinking = false },
            title = "思考强度",
            dismissAction = CouiDialogAction("取消", onClick = { pickThinking = false }),
            confirmAction = CouiDialogAction("完成", onClick = { pickThinking = false }, style = CouiDialogActionStyle.Primary),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 8.dp),
            ) {
                listOf("auto" to "自动", "low" to "低", "medium" to "中", "high" to "高").forEach { (key, label) ->
                    Item(
                        title = {
                            Text(
                                text = label,
                                kind = CouiTextKind.ItemTitle,
                                color = if (st.thinking == key) cs.accent else cs.onSurface,
                            )
                        },
                        onClick = {
                            saveSettings(st.copy(thinking = key))
                            pickThinking = false
                        },
                    )
                }
            }
        }
    }

    // ---- 轮数预算弹窗 ----
    if (pickBudget) {
        var preset by remember { mutableStateOf(st.budgetPreset) }
        var normalInput by remember { mutableStateOf(st.normalRounds.toString()) }
        var orchInput by remember { mutableStateOf(st.orchestratorRounds.toString()) }
        var cyclesInput by remember { mutableStateOf(st.orchestratorCycles.toString()) }
        Dialog(
            onDismissRequest = { pickBudget = false },
            title = "执行轮数预算",
            dismissAction = CouiDialogAction("取消", onClick = { pickBudget = false }),
            confirmAction = CouiDialogAction(
                text = "保存",
                style = CouiDialogActionStyle.Primary,
                onClick = {
                    val n = normalInput.toIntOrNull()?.coerceIn(1, 200) ?: st.normalRounds
                    val o = orchInput.toIntOrNull()?.coerceIn(1, 200) ?: st.orchestratorRounds
                    val c = cyclesInput.toIntOrNull()?.coerceIn(1, 50) ?: st.orchestratorCycles
                    saveSettings(
                        st.copy(
                            budgetPreset = preset,
                            normalRounds = n,
                            orchestratorRounds = o,
                            orchestratorCycles = c,
                        ),
                    )
                    pickBudget = false
                },
            ),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 8.dp),
            ) {
                listOf(
                    Triple("standard", "标准", "普通 15 轮 / 编排 30 轮×5 次"),
                    Triple("heavy", "重度工程", "普通 35 轮 / 编排 50 轮×10 次"),
                    Triple("custom", "自定义", "手动填写各轮数"),
                ).forEach { (key, label, desc) ->
                    Item(
                        title = {
                            Text(
                                text = label,
                                kind = CouiTextKind.ItemTitle,
                                color = if (preset == key) cs.accent else cs.onSurface,
                            )
                        },
                        summary = {
                            Text(
                                text = desc,
                                kind = CouiTextKind.ItemSummary,
                                color = cs.onSurfaceVariant,
                            )
                        },
                        onClick = {
                            preset = key
                            when (key) {
                                "standard" -> {
                                    normalInput = "15"; orchInput = "30"; cyclesInput = "5"
                                }
                                "heavy" -> {
                                    normalInput = "35"; orchInput = "50"; cyclesInput = "10"
                                }
                            }
                        },
                    )
                }
                Spacer(Modifier.height(8.dp))
                UnderlinedTextField(
                    modifier = Modifier.fillMaxWidth(),
                    value = normalInput,
                    onValueChange = { normalInput = it.filter { ch -> ch.isDigit() } },
                    placeholder = "普通子代理轮数",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                Spacer(Modifier.height(8.dp))
                UnderlinedTextField(
                    modifier = Modifier.fillMaxWidth(),
                    value = orchInput,
                    onValueChange = { orchInput = it.filter { ch -> ch.isDigit() } },
                    placeholder = "编排轮数",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
                Spacer(Modifier.height(8.dp))
                UnderlinedTextField(
                    modifier = Modifier.fillMaxWidth(),
                    value = cyclesInput,
                    onValueChange = { cyclesInput = it.filter { ch -> ch.isDigit() } },
                    placeholder = "编排次数",
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }
        }
    }

    // ---- 内置子代理详情 ----
    detailProfile?.let { p ->
        Dialog(
            onDismissRequest = { detailProfile = null },
            title = p.name,
            confirmAction = CouiDialogAction("关闭", onClick = { detailProfile = null }),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 8.dp),
            ) {
                Text(
                    text = p.description.ifBlank { "（无描述）" },
                    kind = CouiTextKind.ItemTitle,
                    color = cs.onSurface,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "只读：${if (p.readonly) "是" else "否"}",
                    kind = CouiTextKind.ItemSummary,
                    color = cs.onSurfaceVariant,
                )
                if (p.model.isNotBlank()) {
                    Text(
                        text = "模型：${p.model}",
                        kind = CouiTextKind.ItemSummary,
                        color = cs.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = p.prompt.ifBlank { "（无提示词）" },
                    kind = CouiTextKind.ItemSummary,
                    color = cs.onSurface,
                )
            }
        }
    }

    // ---- 自定义子代理编辑 ----
    editTarget?.let { target ->
        var name by remember(target) { mutableStateOf(target.name) }
        var desc by remember(target) { mutableStateOf(target.description) }
        var prompt by remember(target) { mutableStateOf(target.prompt) }
        var model by remember(target) { mutableStateOf(target.model) }
        var readonly by remember(target) { mutableStateOf(target.readonly) }
        Dialog(
            onDismissRequest = { editTarget = null },
            title = if (target.id.isBlank()) "新增自定义子代理" else "编辑子代理",
            dismissAction = CouiDialogAction("取消", onClick = { editTarget = null }),
            confirmAction = CouiDialogAction(
                text = "保存",
                enabled = name.isNotBlank(),
                style = CouiDialogActionStyle.Primary,
                onClick = {
                    val next = target.copy(
                        name = name.trim(),
                        description = desc.trim(),
                        prompt = prompt.trim(),
                        model = model.trim(),
                        readonly = readonly,
                    )
                    if (target.id.isBlank()) {
                        SubagentConfig.addCustom(ctx, next)
                    } else {
                        SubagentConfig.updateCustom(ctx, next)
                    }
                    customs = SubagentConfig.customProfiles(ctx)
                    editTarget = null
                },
            ),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 8.dp),
            ) {
                UnderlinedTextField(
                    modifier = Modifier.fillMaxWidth(),
                    value = name,
                    onValueChange = { name = it },
                    placeholder = "名称（如 reviewer）",
                    clearable = name.isNotEmpty(),
                )
                Spacer(Modifier.height(8.dp))
                UnderlinedTextField(
                    modifier = Modifier.fillMaxWidth(),
                    value = desc,
                    onValueChange = { desc = it },
                    placeholder = "简短描述",
                    clearable = desc.isNotEmpty(),
                )
                Spacer(Modifier.height(8.dp))
                UnderlinedTextField(
                    modifier = Modifier.fillMaxWidth(),
                    value = prompt,
                    onValueChange = { prompt = it },
                    placeholder = "角色提示词",
                    minLines = 4,
                    maxLines = 8,
                    clearable = prompt.isNotEmpty(),
                )
                Spacer(Modifier.height(8.dp))
                UnderlinedTextField(
                    modifier = Modifier.fillMaxWidth(),
                    value = model,
                    onValueChange = { model = it },
                    placeholder = "模型（可空，跟随全局）",
                    clearable = model.isNotEmpty(),
                )
                Spacer(Modifier.height(4.dp))
                Item(
                    title = {
                        Text(
                            text = "只读模式",
                            kind = CouiTextKind.ItemTitle,
                            color = cs.onSurface,
                        )
                    },
                    summary = {
                        Text(
                            text = "只允许 read_file / fetch_url / read_image",
                            kind = CouiTextKind.ItemSummary,
                            color = cs.onSurfaceVariant,
                        )
                    },
                    trailing = {
                        Switch(
                            checked = readonly,
                            onCheckedChange = { readonly = it },
                        )
                    },
                    onClick = { readonly = !readonly },
                )
                if (target.id.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Button(
                        text = "删除",
                        style = CouiButtonStyle.Secondary,
                        onClick = {
                            SubagentConfig.removeCustom(ctx, target.id)
                            customs = SubagentConfig.customProfiles(ctx)
                            editTarget = null
                        },
                    )
                }
            }
        }
    }

    // ---- 活动记录详情 ----
    detail?.let { act ->
        Dialog(
            onDismissRequest = { detail = null },
            title = act.description.ifBlank { act.id },
            confirmAction = CouiDialogAction("关闭", onClick = { detail = null }),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 8.dp),
            ) {
                Text(
                    text = act.resultPreview.ifBlank {
                        if (act.error.isNotBlank()) act.error else "(无结果摘要)"
                    },
                    kind = CouiTextKind.ItemSummary,
                    color = cs.onSurface,
                )
            }
        }
    }

    if (confirmClear) {
        Dialog(
            onDismissRequest = { confirmClear = false },
            title = "清空已完成记录",
            message = "将删除全部已结束的子代理记录（运行中的保留），不可恢复。",
            dismissAction = CouiDialogAction("取消", onClick = { confirmClear = false }),
            confirmAction = dangerAction(text = "清空") {
                SubagentTracker.clearAllFinished()
                confirmClear = false
                list = SubagentTracker.snapshot().sortedByDescending { it.startedAt }
            },
        )
    }
}
