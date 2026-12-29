package com.agyapp.client

import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
import com.itos.coui.radiobutton.CouiRadioButtonDefaults
import com.itos.coui.radiobutton.RadioButton
import com.itos.coui.shape.CouiCapsuleShape
import com.itos.coui.shape.CouiShape
import com.itos.coui.switch.Switch
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.textfield.UnderlinedTextField
import com.itos.coui.theme.CouiTheme

private data class ProviderQuickTemplate(
    val label: String,
    val name: String,
    val baseUrl: String,
    val protocol: ProviderProtocol,
    val color: Long,
)

private val CUSTOM_PROVIDER_TEMPLATES = listOf(
    ProviderQuickTemplate("Ollama", "本地 Ollama", "http://127.0.0.1:11434/v1", ProviderProtocol.OpenAiChat, 0xFF3A3A3C),
    ProviderQuickTemplate("LM Studio", "LM Studio", "http://127.0.0.1:1234/v1", ProviderProtocol.OpenAiChat, 0xFF6D4AFF),
    ProviderQuickTemplate("vLLM", "本地 vLLM", "http://127.0.0.1:8000/v1", ProviderProtocol.OpenAiChat, 0xFF0080FF),
    ProviderQuickTemplate("中转网关", "NewAPI / OneAPI", "https://api.example.com/v1", ProviderProtocol.OpenAiChat, 0xFF10A37F),
)

private val CUSTOM_BADGE_PALETTE = listOf(
    0xFF0080FF,
    0xFF10A37F,
    0xFF6D4AFF,
    0xFFE5484D,
    0xFFF59E0B,
    0xFF3A3A3C,
)

private fun protocolDescription(proto: ProviderProtocol): String = when (proto) {
    ProviderProtocol.OpenAiChat -> "/chat/completions · 最通用（Ollama / DeepSeek / 中转）"
    ProviderProtocol.OpenAiResponses -> "/responses · OpenAI 新版 / 火山方舟 / 智谱"
    ProviderProtocol.AnthropicMessages -> "/v1/messages · Claude 官方或兼容接口"
    ProviderProtocol.Gemini -> "Google Gemini 原生交互协议"
}

/** 全屏二级页：添加 / 编辑自定义模型提供商（原生 COUI 卡片与组件组合）。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CustomProviderEditorPanel(
    s: AgySession,
    pad: PaddingValues,
    initial: ProviderDef?,
    onSaved: () -> Unit,
    onBack: () -> Unit,
) {
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val cs = CouiTheme.colorScheme
    val isDark = CouiTheme.isDark
    val editing = initial != null

    var name by remember(initial?.id) { mutableStateOf(initial?.name ?: "") }
    var baseUrl by remember(initial?.id) { mutableStateOf(initial?.baseUrl ?: "") }
    var protocol by remember(initial?.id) { mutableStateOf(initial?.protocol ?: ProviderProtocol.OpenAiChat) }
    var key by remember(initial?.id) { mutableStateOf("") }
    var showKey by remember(initial?.id) { mutableStateOf(false) }
    var badgeColor by remember(initial?.id) { mutableStateOf(initial?.badgeColor ?: CUSTOM_BADGE_PALETTE.first()) }
    var modelInput by remember(initial?.id) { mutableStateOf("") }
    var modelList by remember(initial?.id) { mutableStateOf(initial?.models ?: emptyList()) }
    var activateAfterSave by remember(initial?.id) { mutableStateOf(!editing) }

    var testing by remember(initial?.id) { mutableStateOf(false) }
    var fetching by remember(initial?.id) { mutableStateOf(false) }
    var statusMsg by remember(initial?.id) { mutableStateOf<String?>(null) }
    var statusOk by remember(initial?.id) { mutableStateOf(true) }
    var showDeleteConfirm by remember(initial?.id) { mutableStateOf(false) }

    val existingKey = remember(initial?.id) {
        if (initial != null) ProviderStore.apiKey(ctx, initial.id) else ""
    }
    val effectiveKey = key.trim().ifEmpty { existingKey }
    val trimmedUrl = baseUrl.trim()
    val urlLooksValid = trimmedUrl.startsWith("http://", ignoreCase = true) ||
        trimmedUrl.startsWith("https://", ignoreCase = true)
    val canSave = name.trim().isNotEmpty() && trimmedUrl.isNotEmpty() && urlLooksValid

    val accentChipColors = CouiChipDefaults.colors(isDark).copy(
        container = cs.controlAccent.copy(alpha = if (isDark) 0.20f else 0.10f),
        content = cs.accent,
    )
    val radioColors = CouiRadioButtonDefaults.colors(cs.controlAccent, isDark)
    val badgeText = name.trim().take(1).ifEmpty { "自" }
    val previewColor = Color(badgeColor.toInt())

    fun toast(msg: String) = Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()

    fun addModelsFromInput() {
        val added = modelInput.split(",", "，", "\n", " ")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
        if (added.isNotEmpty()) {
            modelList = (modelList + added).distinct()
            modelInput = ""
        }
    }

    SettingsLazyList(pad) {
        // 1. 顶部实时预览卡片 + 徽章色板
        item {
            Group(title = if (editing) "编辑自定义提供商" else "预览") {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            Modifier
                                .size(48.dp)
                                .clip(CouiShape(14.dp, 3f))
                                .background(previewColor),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = badgeText,
                                kind = CouiTextKind.SheetTitle,
                                color = Color.White,
                                modifier = Modifier.wrapContentSize(Alignment.Center),
                            )
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = name.trim().ifEmpty { "未命名提供商" },
                                    kind = CouiTextKind.ItemTitle,
                                    color = cs.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                Text(
                                    text = protocol.label,
                                    kind = CouiTextKind.GroupFooter,
                                    color = cs.accent,
                                    maxLines = 1,
                                    modifier = Modifier
                                        .clip(CouiCapsuleShape)
                                        .background(cs.controlAccent.copy(alpha = if (isDark) 0.18f else 0.10f))
                                        .padding(horizontal = 8.dp, vertical = 2.dp),
                                )
                            }
                            Text(
                                text = trimmedUrl.ifEmpty { "支持 OpenAI / Anthropic / Gemini 协议" },
                                kind = CouiTextKind.GroupFooter,
                                color = cs.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "徽章配色",
                            kind = CouiTextKind.GroupFooter,
                            color = cs.onSurfaceVariant,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            CUSTOM_BADGE_PALETTE.forEach { hex ->
                                val selected = badgeColor == hex
                                Box(
                                    Modifier
                                        .size(26.dp)
                                        .clip(CouiCapsuleShape)
                                        .background(Color(hex.toInt()))
                                        .then(
                                            if (selected) Modifier.border(2.dp, cs.onSurface, CouiCapsuleShape)
                                            else Modifier,
                                        )
                                        .clickable { badgeColor = hex },
                                )
                            }
                        }
                    }
                }
            }
        }

        // 2. 新建时的快捷模板（2×2 等宽网格，无滑动截断）
        if (!editing) {
            item {
                Group(
                    title = "快捷模板",
                    footer = "点一下自动填入常用本地或中转服务地址，再按需微调",
                ) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CUSTOM_PROVIDER_TEMPLATES.chunked(2).forEach { rowItems ->
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                rowItems.forEach { tpl ->
                                    Chip(
                                        modifier = Modifier.weight(1f),
                                        onClick = {
                                            name = tpl.name
                                            baseUrl = tpl.baseUrl
                                            protocol = tpl.protocol
                                            badgeColor = tpl.color
                                            statusMsg = null
                                        },
                                    ) {
                                        Text(
                                            text = tpl.label,
                                            kind = CouiTextKind.Chip,
                                            color = cs.onSurface,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // 3. 基本信息（官方 UnderlinedTextField）
        item {
            Group(
                title = "基本信息",
                footer = if (trimmedUrl.isNotEmpty() && !urlLooksValid) "Base URL 需以 http:// 或 https:// 开头"
                else if (editing && existingKey.isNotEmpty()) "API Key 留空则继续保留当前已保存的密钥"
                else "本地 Ollama / LM Studio 等免密服务可留空 API Key",
            ) {
                UnderlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    title = "名称",
                    placeholder = "例如 本地 Ollama",
                    clearable = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                UnderlinedTextField(
                    value = baseUrl,
                    onValueChange = { baseUrl = it },
                    title = "Base URL",
                    placeholder = "https://api.example.com/v1",
                    clearable = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                )
                UnderlinedTextField(
                    value = key,
                    onValueChange = { key = it },
                    title = if (editing) "API Key（留空保持不变）" else "API Key（可空）",
                    placeholder = if (editing && existingKey.isNotEmpty()) "已配置，留空保持不变" else "sk-...",
                    clearable = true,
                    visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailing = {
                        if (key.isEmpty()) {
                            Text(
                                text = "粘贴",
                                kind = CouiTextKind.GroupFooter,
                                color = cs.accent,
                                modifier = Modifier
                                    .clip(CouiShape(6.dp, 3f))
                                    .clickable {
                                        val pasted = clipboard.getText()?.text?.trim().orEmpty()
                                        if (pasted.isNotEmpty()) key = pasted
                                        else toast("剪贴板为空")
                                    }
                                    .padding(horizontal = 6.dp, vertical = 4.dp),
                            )
                        } else {
                            Text(
                                text = if (showKey) "隐藏" else "显示",
                                kind = CouiTextKind.GroupFooter,
                                color = cs.accent,
                                modifier = Modifier
                                    .clip(CouiShape(6.dp, 3f))
                                    .clickable { showKey = !showKey }
                                    .padding(horizontal = 6.dp, vertical = 4.dp),
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        // 4. 协议选择（原生 Item + RadioButton）
        item {
            Group(
                title = "接口协议",
                footer = "不确定时先选 OpenAI Chat，填完地址和模型后可点下方「测试连通性」验证",
            ) {
                Column(Modifier.fillMaxWidth().selectableGroup()) {
                    ProviderProtocol.entries.forEachIndexed { idx, proto ->
                        if (idx > 0) Divider()
                        val selected = proto == protocol
                        Item(
                            title = {
                                Text(
                                    text = proto.label,
                                    kind = CouiTextKind.ItemTitle,
                                    color = if (selected) cs.accent else cs.onSurface,
                                )
                            },
                            summary = {
                                Text(
                                    text = protocolDescription(proto),
                                    kind = CouiTextKind.ItemSummary,
                                    color = cs.onSurfaceVariant,
                                )
                            },
                            trailing = {
                                RadioButton(
                                    selected = selected,
                                    colors = radioColors,
                                )
                            },
                            onClick = { protocol = proto },
                        )
                    }
                }
            }
        }

        // 5. 模型列表管理（在线拉取 + 手动增删标签）
        item {
            Group(
                title = if (modelList.isEmpty()) "模型列表" else "模型列表（${modelList.size}）",
                footer = "支持逗号/空格一次添加多个模型；点已添加标签可移除",
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .animateContentSize(CouiMotion.ContentSizeSpring),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    UnderlinedTextField(
                        value = modelInput,
                        onValueChange = { modelInput = it },
                        title = "添加模型名",
                        placeholder = "model-a, model-b",
                        clearable = true,
                        trailing = {
                            if (modelInput.isNotBlank()) {
                                Text(
                                    text = "添加",
                                    kind = CouiTextKind.GroupFooter,
                                    color = cs.accent,
                                    modifier = Modifier
                                        .clip(CouiShape(6.dp, 3f))
                                        .clickable { addModelsFromInput() }
                                        .padding(horizontal = 6.dp, vertical = 4.dp),
                                )
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (modelList.isNotEmpty()) {
                        FlowRow(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            modelList.forEach { m ->
                                Chip(
                                    colors = CouiChipDefaults.colors(isDark),
                                    onClick = { modelList = modelList.filterNot { it == m } },
                                    icon = {
                                        ModelBrandIcon(
                                            modelId = m,
                                            size = 13.dp,
                                        )
                                    },
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text(
                                            text = m,
                                            kind = CouiTextKind.Chip,
                                            color = cs.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Icon(
                                            imageVector = CouiIcons.Outlined.Close,
                                            contentDescription = "移除",
                                            tint = cs.onSurfaceVariant,
                                            modifier = Modifier.size(12.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val canFetch = !fetching && urlLooksValid
                        Chip(
                            modifier = Modifier.weight(1f),
                            enabled = canFetch,
                            colors = accentChipColors,
                            onClick = {
                                fetching = true
                                statusMsg = null
                                Thread {
                                    val r = runCatching {
                                        fetchOpenAiModels(
                                            s,
                                            OpenAiConfig(trimmedUrl, effectiveKey, modelList.firstOrNull().orEmpty(), protocol),
                                        )
                                    }
                                    Handler(Looper.getMainLooper()).post {
                                        fetching = false
                                        r.onSuccess { list ->
                                            if (list.isNotEmpty()) {
                                                modelList = (modelList + list).distinct()
                                                statusOk = true
                                                statusMsg = "已拉取 ${list.size} 个模型"
                                            } else {
                                                statusOk = false
                                                statusMsg = "接口未返回可用模型"
                                            }
                                        }.onFailure { err ->
                                            statusOk = false
                                            statusMsg = "拉取失败：${err.message ?: "未知错误"}"
                                        }
                                    }
                                }.apply { isDaemon = true }.start()
                            },
                        ) {
                            Text(
                                text = if (fetching) "拉取中…" else "在线拉取模型",
                                kind = CouiTextKind.Chip,
                                color = if (canFetch) cs.accent else cs.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                        val canTest = !testing && urlLooksValid && modelList.isNotEmpty()
                        Chip(
                            modifier = Modifier.weight(1f),
                            enabled = canTest,
                            onClick = {
                                testing = true
                                statusMsg = null
                                val testModel = modelList.first()
                                val startedAt = System.currentTimeMillis()
                                Thread {
                                    val r = runCatching {
                                        testProviderConnectivity(
                                            trimmedUrl,
                                            effectiveKey,
                                            testModel,
                                            protocol,
                                            openConn = { s.openHttpConnection(it) },
                                        )
                                    }
                                    val elapsedMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(1L)
                                    Handler(Looper.getMainLooper()).post {
                                        testing = false
                                        r.onSuccess { msg ->
                                            statusOk = true
                                            statusMsg = "连通正常 · $msg（${elapsedMs} ms）"
                                        }.onFailure { err ->
                                            statusOk = false
                                            statusMsg = "测试失败：${err.message ?: "未知错误"}"
                                        }
                                    }
                                }.apply { isDaemon = true }.start()
                            },
                        ) {
                            Text(
                                text = if (testing) "测试中…" else "测试连通性",
                                kind = CouiTextKind.Chip,
                                color = if (canTest) cs.onSurface else cs.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                    if (statusMsg != null) {
                        Text(
                            text = statusMsg.orEmpty(),
                            kind = CouiTextKind.GroupFooter,
                            color = if (statusOk) cs.accent else CouiDestructive,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 16.dp, bottom = 12.dp)
                                .clip(CouiShape(10.dp, 3f))
                                .background(
                                    if (statusOk) cs.controlAccent.copy(alpha = if (isDark) 0.14f else 0.08f)
                                    else CouiDestructive.copy(alpha = if (isDark) 0.16f else 0.08f),
                                )
                                .clickable { statusMsg = null }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }
            }
        }

        // 6. 保存选项与操作按钮
        if (!editing) {
            item {
                Group {
                    Item(
                        title = {
                            Text(text = "保存后立即启用", kind = CouiTextKind.ItemTitle, color = cs.onSurface)
                        },
                        summary = {
                            Text(
                                text = "自动切换到此提供商并在主页显示其模型列表",
                                kind = CouiTextKind.ItemSummary,
                                color = cs.onSurfaceVariant,
                            )
                        },
                        trailing = {
                            Switch(
                                checked = activateAfterSave,
                                onCheckedChange = { activateAfterSave = it },
                            )
                        },
                        onClick = { activateAfterSave = !activateAfterSave },
                    )
                }
            }
        }

        item {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Button(
                        modifier = Modifier.weight(1f),
                        style = CouiButtonStyle.Secondary,
                        onClick = onBack,
                    ) {
                        Text(text = "取消", kind = CouiTextKind.Button, color = cs.onSurface)
                    }
                    Button(
                        modifier = Modifier.weight(1f),
                        style = CouiButtonStyle.Primary,
                        enabled = canSave,
                        onClick = {
                            if (modelInput.isNotBlank()) addModelsFromInput()
                            val finalModels = modelList.distinct()
                            val target = if (editing && initial != null) {
                                initial.copy(
                                    name = name.trim(),
                                    baseUrl = trimmedUrl,
                                    protocol = protocol,
                                    models = finalModels,
                                    badge = badgeText,
                                    badgeColor = badgeColor,
                                ).also { ProviderStore.updateCustomProvider(ctx, it) }
                            } else {
                                val created = ProviderStore.addCustomProvider(ctx, name.trim(), trimmedUrl, protocol, finalModels)
                                created.copy(badge = badgeText, badgeColor = badgeColor).also {
                                    ProviderStore.updateCustomProvider(ctx, it)
                                }
                            }
                            val inputKey = key.trim()
                            if (inputKey.isNotEmpty()) {
                                ProviderStore.setApiKey(ctx, target.id, inputKey)
                            }
                            if (finalModels.isNotEmpty()) {
                                ProviderStore.setCachedModels(ctx, target.id, finalModels)
                                if (ProviderStore.chosenModel(ctx, target.id).isBlank()) {
                                    ProviderStore.setChosenModel(ctx, target.id, finalModels.first())
                                }
                            }
                            if (activateAfterSave && finalModels.isNotEmpty()) {
                                val chosen = ProviderStore.chosenModel(ctx, target.id).ifBlank { finalModels.first() }
                                ProviderStore.setActiveProviderId(ctx, target.id)
                                Backends.saveOpenAiConfig(
                                    ctx,
                                    OpenAiConfig(
                                        baseUrl = target.baseUrl,
                                        apiKey = ProviderStore.apiKey(ctx, target.id),
                                        model = chosen,
                                        protocol = target.protocol,
                                    ),
                                )
                                s.switchBackend(Backends.OPENAI_ID)
                                s.syncOpenAiProviderModels()
                            } else if (s.backendId == Backends.OPENAI_ID && ProviderStore.activeProviderId(ctx) == target.id) {
                                s.syncOpenAiProviderModels()
                            }
                            toast(if (editing) "已更新 ${target.name}" else "已添加 ${target.name}")
                            onSaved()
                        },
                    ) {
                        Text(
                            text = if (editing) "保存更改" else if (activateAfterSave && modelList.isNotEmpty()) "添加并启用" else "添加提供商",
                            kind = CouiTextKind.Button,
                            color = Color.White,
                        )
                    }
                }
                if (editing && initial != null) {
                    Button(
                        modifier = Modifier.fillMaxWidth(),
                        style = CouiButtonStyle.Transparent,
                        onClick = { showDeleteConfirm = true },
                    ) {
                        Text(
                            text = "删除提供商",
                            kind = CouiTextKind.Button,
                            color = CouiDestructive,
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    if (showDeleteConfirm && initial != null) {
        Dialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = "删除提供商",
            message = "确定删除「${initial.name}」吗？它的 API Key 与模型选择也会一并移除。",
            dismissAction = CouiDialogAction("取消", onClick = { showDeleteConfirm = false }),
            confirmAction = dangerAction(text = "删除") {
                ProviderStore.removeCustomProvider(ctx, initial.id)
                showDeleteConfirm = false
                toast("已删除 ${initial.name}")
                onSaved()
            },
        )
    }
}
