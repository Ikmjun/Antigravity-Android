package com.agyapp.client

import android.os.Build
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.itos.coui.button.Button
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.chip.Chip
import com.itos.coui.chip.ChipTabRow
import com.itos.coui.chip.CouiChipDefaults
import com.itos.coui.chip.CouiChipTabItem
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
import com.itos.coui.slider.Slider
import com.itos.coui.switch.Switch
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.textfield.TextField
import com.itos.coui.textfield.UnderlinedTextField
import com.itos.coui.theme.CouiTheme

/**
 * 「AI 后端」下的二级页面：模型提供商。
 * 搜索、新增（自定义 / models.dev）、16 家内置提供商列表、设当前、配置 API Key 与模型。
 */
@Composable
internal fun OpenAiCompatPanel(s: AgySession, pad: PaddingValues, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val cs = CouiTheme.colorScheme
    var refresh by remember { mutableStateOf(0) }
    var query by remember { mutableStateOf("") }
    var showAddCustom by remember { mutableStateOf(false) }
    var configTarget by remember { mutableStateOf<ProviderDef?>(null) }
    var pendingDelete by remember { mutableStateOf<ProviderDef?>(null) }
    var showModelsDev by remember { mutableStateOf(false) }
    var editTarget by remember { mutableStateOf<ProviderDef?>(null) }
    var sortMode by remember { mutableStateOf(ProviderStore.sortMode(ctx)) }
    var mdLoading by remember { mutableStateOf(false) }
    var mdError by remember { mutableStateOf<String?>(null) }
    var mdList by remember { mutableStateOf<List<ModelsDevProvider>>(emptyList()) }

    var showExportDialog by remember { mutableStateOf(false) }
    var exportIncludeKeys by remember { mutableStateOf(true) }

    fun toast(msg: String) = Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) {
            val res = runCatching {
                val json = ProviderStore.exportProvidersJson(ctx, exportIncludeKeys)
                ctx.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray(Charsets.UTF_8)) }
            }
            toast(if (res.isSuccess) "已导出提供商配置" else "导出失败：${res.exceptionOrNull()?.message ?: "未知错误"}")
        }
    }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            val text = runCatching {
                ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull()
            if (text == null) {
                toast("读取文件失败")
            } else {
                runCatching { ProviderStore.importProvidersJson(ctx, text) }
                    .onSuccess { msg ->
                        refresh++
                        toast(msg)
                    }
                    .onFailure { e -> toast("导入失败：${e.message ?: "JSON 格式错误"}") }
            }
        }
    }

    fun activate(p: ProviderDef, key: String, model: String) {
        ProviderStore.setApiKey(ctx, p.id, key)
        ProviderStore.setChosenModel(ctx, p.id, model)
        ProviderStore.setActiveProviderId(ctx, p.id)
        s.switchBackend(Backends.OPENAI_ID)
        s.syncOpenAiProviderModels()
        toast("已切换到 ${p.name}")
        refresh++
    }

    fun onPickProvider(p: ProviderDef) {
        val key = ProviderStore.apiKey(ctx, p.id)
        val model = ProviderStore.chosenModel(ctx, p.id)
        if (key.isBlank() || model.isBlank()) {
            configTarget = p
        } else {
            activate(p, key, model)
        }
    }

    fun startModelsDevFetch() {
        mdLoading = true
        mdError = null
        mdList = emptyList()
        Thread {
            val r = runCatching { ProviderStore.fetchModelsDev(s) }
            Handler(Looper.getMainLooper()).post {
                mdLoading = false
                r.onSuccess { mdList = it }
                    .onFailure { mdError = it.message ?: "未知错误" }
            }
        }.apply { isDaemon = true }.start()
    }

    val all = remember(refresh) { ProviderStore.allProviders(ctx) }
    val activeId = remember(refresh) { ProviderStore.activeProviderId(ctx) }
    val list = all.filter {
        query.isBlank() || it.name.contains(query, true) || it.baseUrl.contains(query, true)
    }.let { filtered -> if (sortMode == "name") filtered.sortedBy { it.name.lowercase() } else filtered }

    SettingsLazyList(pad) {
        item {
            UnderlinedTextField(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 12.dp, bottom = 4.dp),
                value = query,
                onValueChange = { query = it },
                placeholder = "搜索提供商",
                clearable = query.isNotEmpty(),
            )
        }
        item {
            Group(title = "新增提供商") {
                Item(
                    title = { Text(text = "添加自定义提供商", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
                    summary = {
                        Text(text = "支持 Messages、Responses、Chat 与 Gemini 协议", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant)
                    },
                    trailing = {},
                    onClick = { showAddCustom = true },
                )
                Divider()
                Item(
                    title = { Text(text = "从 models.dev 添加", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
                    summary = {
                        Text(text = "浏览 models.dev 社区目录并选择模型", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant)
                    },
                    trailing = {},
                    onClick = {
                        showModelsDev = true
                        startModelsDevFetch()
                    },
                )
            }
        }
        item {
            Group(title = "备份") {
                Item(
                    title = { Text(text = "导出提供商配置", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
                    summary = {
                        Text(text = "导出自定义提供商与已配置的内置项为 JSON 文件", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant)
                    },
                    trailing = {},
                    onClick = { showExportDialog = true },
                )
                Divider()
                Item(
                    title = { Text(text = "导入提供商配置", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
                    summary = {
                        Text(text = "从 JSON 文件恢复提供商、API Key 与模型选择", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant)
                    },
                    trailing = {},
                    onClick = { importLauncher.launch(arrayOf("application/json", "text/*")) },
                )
            }
        }
        item {
            Group(title = "排序") {
                Item(
                    title = { Text(text = "排序方式", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
                    summary = {
                        Text(
                            text = if (sortMode == "name") "按名称排序" else "默认顺序",
                            kind = CouiTextKind.ItemSummary,
                            color = cs.onSurfaceVariant,
                        )
                    },
                    trailing = {},
                    onClick = {
                        val next = if (sortMode == "name") "default" else "name"
                        ProviderStore.setSortMode(ctx, next)
                        sortMode = next
                    },
                )
            }
        }
        item {
            Group(title = "已启用（${list.size}）") {
                if (list.isEmpty()) {
                    Item(
                        title = {
                            Text(text = "没有匹配的提供商", kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
                        },
                        trailing = {},
                    )
                } else {
                    list.forEachIndexed { idx, p ->
                        if (idx > 0) Divider()
                        ProviderRow(
                            p = p,
                            isActive = p.id == activeId,
                            activeAccent = cs.accent,
                            onSurface = cs.onSurface,
                            onSurfaceVariant = cs.onSurfaceVariant,
                            onClick = { onPickProvider(p) },
                            onSettings = { configTarget = p },
                        )
                    }
                }
            }
        }
    }

    if (showAddCustom) {
        AddCustomProviderDialog(
            onDismiss = { showAddCustom = false },
            onAdd = { name, url, proto, key, models ->
                val p = ProviderStore.addCustomProvider(ctx, name, url, proto, models)
                if (key.isNotBlank()) ProviderStore.setApiKey(ctx, p.id, key)
                showAddCustom = false
                refresh++
                toast("已添加 ${p.name}")
                onPickProvider(p)
            },
        )
    }

    editTarget?.let { target ->
        AddCustomProviderDialog(
            initial = target,
            onDismiss = { editTarget = null },
            onAdd = { name, url, proto, key, models ->
                ProviderStore.updateCustomProvider(
                    ctx,
                    target.copy(name = name, baseUrl = url, protocol = proto, models = models),
                )
                val trimmedKey = key.trim()
                if (trimmedKey.isNotEmpty() && trimmedKey != ProviderStore.apiKey(ctx, target.id)) {
                    ProviderStore.setApiKey(ctx, target.id, trimmedKey)
                }
                editTarget = null
                refresh++
                toast("已更新 ${name}")
            },
        )
    }

    configTarget?.let { p ->
        ProviderConfigDialog(
            s = s,
            p = p,
            onDismiss = { configTarget = null },
            onSave = { key, model ->
                configTarget = null
                activate(p, key, model)
            },
            onRequestEdit = if (!p.builtin) {
                {
                    configTarget = null
                    editTarget = p
                }
            } else null,
            onRequestDelete = if (!p.builtin) {
                {
                    configTarget = null
                    pendingDelete = p
                }
            } else null,
        )
    }

    pendingDelete?.let { target ->
        Dialog(
            onDismissRequest = { pendingDelete = null },
            title = "删除提供商",
            message = "确定删除「${target.name}」吗？它的 API Key 与模型选择也会一并移除。",
            dismissAction = CouiDialogAction("取消", onClick = { pendingDelete = null }),
            confirmAction = dangerAction(text = "删除") {
                ProviderStore.removeCustomProvider(ctx, target.id)
                if (s.backendId == Backends.OPENAI_ID && ProviderStore.activeProviderId(ctx) != target.id) {
                    // 当前后端若指向被删 provider，保持运行时配置不变
                }
                pendingDelete = null
                refresh++
                toast("已删除 ${target.name}")
            },
        )
    }

    if (showExportDialog) {
        Dialog(
            onDismissRequest = { showExportDialog = false },
            title = "导出提供商配置",
            dismissAction = CouiDialogAction("取消", onClick = { showExportDialog = false }),
            confirmAction = CouiDialogAction(
                text = "含 Key 导出",
                style = CouiButtonStyle.Primary,
                onClick = {
                    exportIncludeKeys = true
                    showExportDialog = false
                    exportLauncher.launch("agyapp-providers.json")
                },
            ),
        ) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "导出自定义提供商与已配置的内置项。含 Key 导出会把 API Key 以明文写入 JSON 文件，请注意保管。",
                    kind = CouiTextKind.ItemSummary,
                    color = cs.onSurfaceVariant,
                )
                Button(
                    text = "不含 Key 导出",
                    style = CouiButtonStyle.Secondary,
                    onClick = {
                        exportIncludeKeys = false
                        showExportDialog = false
                        exportLauncher.launch("agyapp-providers.json")
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }

    if (showModelsDev) {
        Dialog(
            onDismissRequest = { showModelsDev = false },
            title = "从 models.dev 添加",
            dismissAction = CouiDialogAction("关闭", onClick = { showModelsDev = false }),
            confirmAction = CouiDialogAction(
                text = "完成",
                style = CouiButtonStyle.Primary,
                onClick = { showModelsDev = false },
            ),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "来自 models.dev 社区目录，点添加加入自定义提供商",
                    kind = CouiTextKind.GroupFooter,
                    color = cs.onSurfaceVariant,
                )
                when {
                    mdLoading -> Text(
                        text = "正在拉取 models.dev 目录…",
                        kind = CouiTextKind.ItemSummary,
                        color = cs.onSurfaceVariant,
                    )
                    mdError != null -> {
                        Text(
                            text = "拉取失败：${mdError}",
                            kind = CouiTextKind.ItemSummary,
                            color = CouiDestructive,
                        )
                        Button(
                            style = CouiButtonStyle.Secondary,
                            onClick = { startModelsDevFetch() },
                        ) {
                            Text(text = "重试", kind = CouiTextKind.Button)
                        }
                    }
                    mdList.isEmpty() -> Text(
                        text = "没有可用条目",
                        kind = CouiTextKind.ItemSummary,
                        color = cs.onSurfaceVariant,
                    )
                    else -> Column(
                        Modifier.fillMaxWidth().heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                    ) {
                        mdList.forEachIndexed { idx, md ->
                            if (idx > 0) Divider()
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = md.name,
                                        kind = CouiTextKind.ItemTitle,
                                        color = cs.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = "${md.models.size} 个模型 · ${md.api.ifBlank { "无默认端点" }}",
                                        kind = CouiTextKind.GroupFooter,
                                        color = cs.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "添加",
                                    kind = CouiTextKind.ItemValue,
                                    color = cs.accent,
                                    modifier = Modifier
                                        .clip(CouiShape(8.dp, 3f))
                                        .background(cs.accent.copy(alpha = 0.16f))
                                        .clickable {
                                            val p = ProviderStore.addCustomProvider(
                                                ctx,
                                                md.name,
                                                md.api.ifBlank { "https://api.models.dev/v1" },
                                                ProviderProtocol.OpenAiChat,
                                                md.models,
                                            )
                                            showModelsDev = false
                                            refresh++
                                            toast("已添加 ${p.name}")
                                        }
                                        .padding(horizontal = 10.dp, vertical = 5.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ProviderRow(
    p: ProviderDef,
    isActive: Boolean,
    activeAccent: Color,
    onSurface: Color,
    onSurfaceVariant: Color,
    onClick: () -> Unit,
    onSettings: () -> Unit,
) {
    val cs = CouiTheme.colorScheme
    val dark = cs.background.luminance() < 0.5f
    val brand = Color(p.badgeColor.toInt())
    val tint = if (brand.luminance() < 0.3f) (if (dark) Color.White else brand) else brand
    Row(
        Modifier.fillMaxWidth().clickable { onClick() }.padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier
                .size(40.dp)
                .clip(CouiShape(12.dp, 3f))
                .background(brand.copy(alpha = if (dark) 0.22f else 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            if (p.iconRes != 0) {
                Image(
                    painter = painterResource(p.iconRes),
                    contentDescription = p.name,
                    modifier = Modifier.size(24.dp),
                    colorFilter = ColorFilter.tint(tint),
                )
            } else {
                Text(
                    text = p.badge,
                    kind = CouiTextKind.ItemTitle,
                    color = Color.White,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CouiShape(12.dp, 3f))
                        .background(tint)
                        .wrapContentSize(Alignment.Center),
                )
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = p.name,
                    kind = CouiTextKind.ItemTitle,
                    color = if (isActive) activeAccent else onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (isActive) {
                    Spacer(Modifier.width(6.dp))
                    Box(
                        Modifier
                            .clip(CouiShape(6.dp, 3f))
                            .background(activeAccent.copy(alpha = 0.16f))
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    ) {
                        Text(text = "当前", kind = CouiTextKind.GroupFooter, color = activeAccent)
                    }
                }
            }
            Text(
                text = p.baseUrl,
                kind = CouiTextKind.ItemSummary,
                color = onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val caps = ProviderStore.modelsCapabilities(p.models)
            val capText = buildList {
                if ("vision" in caps) add("支持视觉")
                if ("reasoning" in caps) add("支持推理")
            }.joinToString(" · ")
            Text(
                text = "${p.protocol.label} · ${p.models.size} 个模型 · ${if (p.builtin) "内置" else "自定义"}" +
                    if (capText.isNotEmpty()) " · $capText" else "",
                kind = CouiTextKind.GroupFooter,
                color = onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = "设置",
            kind = CouiTextKind.GroupFooter,
            color = onSurfaceVariant,
            modifier = Modifier
                .clip(CouiShape(6.dp, 3f))
                .clickable { onSettings() }
                .padding(horizontal = 6.dp, vertical = 6.dp),
        )
        if (isActive) {
            Box(
                Modifier.size(22.dp).clip(CircleShape).background(activeAccent),
                contentAlignment = Alignment.Center,
            ) {
                Text(text = "✓", kind = CouiTextKind.GroupFooter, color = Color.White)
            }
        } else {
            Box(Modifier.size(22.dp).border(1.5.dp, onSurfaceVariant.copy(alpha = 0.4f), CircleShape))
        }
    }
}

@Composable
private fun ProviderDialogHeader(p: ProviderDef) {
    val cs = CouiTheme.colorScheme
    val dark = cs.background.luminance() < 0.5f
    val brand = Color(p.badgeColor.toInt())
    val tint = if (brand.luminance() < 0.3f) (if (dark) Color.White else brand) else brand
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            Modifier
                .size(40.dp)
                .clip(CouiShape(12.dp, 3f))
                .background(brand.copy(alpha = if (dark) 0.22f else 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            if (p.iconRes != 0) {
                Image(
                    painter = painterResource(p.iconRes),
                    contentDescription = p.name,
                    modifier = Modifier.size(24.dp),
                    colorFilter = ColorFilter.tint(tint),
                )
            } else {
                Text(
                    text = p.badge,
                    kind = CouiTextKind.ItemTitle,
                    color = Color.White,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CouiShape(12.dp, 3f))
                        .background(tint)
                        .wrapContentSize(Alignment.Center),
                )
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = p.name,
                    kind = CouiTextKind.ItemTitle,
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Text(
                    text = p.protocol.label,
                    kind = CouiTextKind.GroupFooter,
                    color = cs.accent,
                    maxLines = 1,
                    modifier = Modifier
                        .clip(CouiCapsuleShape)
                        .background(cs.controlAccent.copy(alpha = if (CouiTheme.isDark) 0.18f else 0.10f))
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
            Text(
                text = p.baseUrl,
                kind = CouiTextKind.GroupFooter,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun CouiRadioRow(
    text: String,
    selected: Boolean,
    enabled: Boolean = true,
    tags: String = "",
    onClick: () -> Unit,
) {
    val cs = CouiTheme.colorScheme
    val isDark = CouiTheme.isDark
    val interaction = remember { MutableInteractionSource() }
    val radioColors = CouiRadioButtonDefaults.colors(cs.controlAccent, isDark)
    val rowBg = if (selected) cs.controlAccent.copy(alpha = if (isDark) 0.16f else 0.08f) else Color.Transparent
    Row(
        Modifier
            .fillMaxWidth()
            .clip(CouiShape(12.dp, 3f))
            .background(rowBg)
            .selectable(
                selected = selected,
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                role = Role.RadioButton,
                onClick = onClick,
            )
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = text,
            kind = CouiTextKind.ItemSummary,
            color = if (selected) cs.accent else cs.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (tags.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                tags.split(" ").filter { it.isNotBlank() }.forEach { tag ->
                    Text(
                        text = tag,
                        kind = CouiTextKind.GroupFooter,
                        color = if (selected) cs.accent else cs.onSurfaceVariant,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(CouiShape(6.dp, 3f))
                            .background(
                                if (selected) cs.controlAccent.copy(alpha = if (isDark) 0.22f else 0.12f)
                                else cs.onSurface.copy(alpha = if (isDark) 0.10f else 0.06f),
                            )
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
        }
        RadioButton(selected = selected, enabled = enabled, colors = radioColors)
    }
}

@Composable
private fun ProviderConfigDialog(
    s: AgySession,
    p: ProviderDef,
    onDismiss: () -> Unit,
    onSave: (key: String, model: String) -> Unit,
    onRequestEdit: (() -> Unit)?,
    onRequestDelete: (() -> Unit)?,
) {
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val cs = CouiTheme.colorScheme
    val isDark = CouiTheme.isDark
    var key by remember(p.id) { mutableStateOf(ProviderStore.apiKey(ctx, p.id)) }
    var model by remember(p.id) { mutableStateOf(ProviderStore.chosenModel(ctx, p.id)) }
    var models by remember(p.id) { mutableStateOf(ProviderStore.modelsFor(ctx, p.id)) }
    var modelFilter by remember(p.id) { mutableStateOf("") }
    var fetching by remember(p.id) { mutableStateOf(false) }
    var showKey by remember(p.id) { mutableStateOf(false) }
    val initCfg = remember(p.id) { Backends.openAiConfig(ctx) }
    var systemPrompt by remember(p.id) { mutableStateOf(initCfg.systemPrompt) }
    var useCustomTemp by remember(p.id) { mutableStateOf(initCfg.temperature >= 0) }
    var tempValue by remember(p.id) {
        mutableStateOf(if (initCfg.temperature in 0.0..2.0) initCfg.temperature.toFloat() else 0.7f)
    }
    val tokenPresets = remember {
        listOf(
            "默认" to 0,
            "2K" to 2048,
            "4K" to 4096,
            "8K" to 8192,
            "16K" to 16384,
            "自定义" to -1,
        )
    }
    var selectedTokenPreset by remember(p.id) {
        val exact = tokenPresets.indexOfFirst { it.second == initCfg.maxTokens }
        mutableStateOf(if (exact >= 0) exact else if (initCfg.maxTokens > 0) tokenPresets.lastIndex else 0)
    }
    var customMaxTokensText by remember(p.id) {
        mutableStateOf(if (initCfg.maxTokens > 0) initCfg.maxTokens.toString() else "")
    }
    var showAdvanced by remember(p.id) {
        mutableStateOf(initCfg.systemPrompt.isNotBlank() || initCfg.temperature >= 0 || initCfg.maxTokens > 0)
    }
    var probing by remember(p.id) { mutableStateOf(false) }
    var testing by remember(p.id) { mutableStateOf(false) }
    var statusMsg by remember(p.id) { mutableStateOf<String?>(null) }
    var statusOk by remember(p.id) { mutableStateOf(true) }
    fun toast(msg: String, long: Boolean = false) =
        Toast.makeText(ctx, msg, if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
    val effectiveTemp = if (useCustomTemp) ((tempValue * 10f).toInt() / 10.0).coerceIn(0.0, 2.0) else -1.0
    val effectiveMaxTokens = when (val presetVal = tokenPresets.getOrNull(selectedTokenPreset)?.second ?: 0) {
        -1 -> customMaxTokensText.trim().toIntOrNull()?.coerceAtLeast(0) ?: 0
        else -> presetVal
    }
    val tempLabel = when {
        effectiveTemp < 0.0 -> "默认"
        effectiveTemp <= 0.3 -> "${String.format("%.1f", effectiveTemp)} · 严谨"
        effectiveTemp <= 1.0 -> "${String.format("%.1f", effectiveTemp)} · 均衡"
        else -> "${String.format("%.1f", effectiveTemp)} · 发散"
    }
    val advancedSummary = buildList {
        if (systemPrompt.trim().isNotEmpty()) add("含提示词")
        if (useCustomTemp) add("温度 ${String.format("%.1f", effectiveTemp)}")
        if (effectiveMaxTokens > 0) add("上限 $effectiveMaxTokens")
    }.joinToString(" · ")
    val accentChipColors = CouiChipDefaults.colors(isDark).copy(
        container = cs.controlAccent.copy(alpha = if (isDark) 0.20f else 0.10f),
        content = cs.accent,
    )
    val filteredModels = remember(models, modelFilter) {
        val q = modelFilter.trim().lowercase()
        if (q.isEmpty()) models else models.filter { it.lowercase().contains(q) }
    }

    Dialog(
        onDismissRequest = onDismiss,
        dismissAction = CouiDialogAction("取消", onClick = onDismiss),
        confirmAction = CouiDialogAction(
            text = "保存并使用",
            style = CouiButtonStyle.Primary,
            enabled = key.trim().isNotEmpty() && model.trim().isNotEmpty(),
            onClick = {
                Backends.saveOpenAiConfig(
                    ctx,
                    OpenAiConfig(
                        baseUrl = p.baseUrl.trim(),
                        apiKey = key.trim(),
                        model = model.trim(),
                        protocol = p.protocol,
                        systemPrompt = systemPrompt.trim(),
                        temperature = effectiveTemp,
                        maxTokens = effectiveMaxTokens,
                    ),
                )
                onSave(key.trim(), model.trim())
            },
        ),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 540.dp)
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, top = 22.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            ProviderDialogHeader(p)
            val baseLow = p.baseUrl.trim().lowercase()
            val isLocalEndpoint = baseLow.contains("localhost") ||
                baseLow.contains("127.0.0.1") ||
                baseLow.contains("192.168.") ||
                baseLow.contains("10.") ||
                baseLow.contains(".local")
            val hasDiagAuth = key.trim().isNotEmpty() || isLocalEndpoint
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val canTest = !testing && p.baseUrl.trim().isNotEmpty() && model.trim().isNotEmpty() && hasDiagAuth
                Chip(
                    enabled = canTest,
                    colors = accentChipColors,
                    onClick = {
                        testing = true
                        statusMsg = null
                        val base = p.baseUrl.trim()
                        val apiKey = key.trim()
                        val modelName = model.trim()
                        val startedAt = System.currentTimeMillis()
                        Thread {
                            val r = runCatching {
                                testProviderConnectivity(
                                    base, apiKey, modelName, p.protocol,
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
                        color = if (canTest) cs.accent else cs.onSurfaceVariant,
                    )
                }
                val canProbe = !probing && p.baseUrl.trim().isNotEmpty() && model.trim().isNotEmpty() && hasDiagAuth
                Chip(
                    enabled = canProbe,
                    onClick = {
                        val base = p.baseUrl.trim()
                        val apiKey = key.trim()
                        val modelName = model.trim()
                        val sp = ctx.getSharedPreferences("agy", 0)
                        val cacheKey = protoProbeCacheKey(base, modelName)
                        val cached = parseProbeCache(sp.getString(cacheKey, null))
                        if (cached != null && isProbeCacheFresh(cached.savedAtMs, System.currentTimeMillis())) {
                            statusOk = cached.protocol == p.protocol
                            statusMsg = when (cached.protocol) {
                                p.protocol -> "缓存结果：${cached.protocol.label} 可用"
                                else -> "检测到可用协议：${cached.protocol.label}（当前为 ${p.protocol.label}，可在下方编辑切换）"
                            }
                        } else {
                            probing = true
                            statusMsg = null
                            Thread {
                                val r = runCatching {
                                    probeFirstProtocol(
                                        base, apiKey, modelName,
                                        openConn = { s.openHttpConnection(it) },
                                    )
                                }
                                Handler(Looper.getMainLooper()).post {
                                    probing = false
                                    val res = r.getOrNull()
                                    if (res?.protocol != null) {
                                        sp.edit().putString(
                                            cacheKey,
                                            formatProbeCache(res.protocol, System.currentTimeMillis()),
                                        ).apply()
                                    }
                                    when {
                                        res == null -> {
                                            statusOk = false
                                            statusMsg = "探测失败：${r.exceptionOrNull()?.message ?: "未知错误"}"
                                        }
                                        res.protocol == null -> {
                                            statusOk = false
                                            statusMsg = "都不可用：${res.detail}"
                                        }
                                        res.protocol == p.protocol -> {
                                            statusOk = true
                                            statusMsg = "探测结果：${res.protocol.label} 可用"
                                        }
                                        else -> {
                                            statusOk = false
                                            statusMsg = "检测到可用协议：${res.protocol.label}（当前为 ${p.protocol.label}，可在下方编辑切换）"
                                        }
                                    }
                                }
                            }.apply { isDaemon = true }.start()
                        }
                    },
                ) {
                    Text(
                        text = if (probing) "探测中…" else "探测协议",
                        kind = CouiTextKind.Chip,
                        color = if (canProbe) cs.onSurface else cs.onSurfaceVariant,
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
                        .clip(CouiShape(10.dp, 3f))
                        .background(
                            if (statusOk) cs.controlAccent.copy(alpha = if (isDark) 0.14f else 0.08f)
                            else CouiDestructive.copy(alpha = if (isDark) 0.16f else 0.08f),
                        )
                        .clickable { statusMsg = null }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                )
            } else {
                Text(
                    text = if (hasDiagAuth) "探测会发一次极小的真实请求（结果缓存 7 天）"
                    else "填写 API Key 后可测试连通性或探测协议",
                    kind = CouiTextKind.GroupFooter,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 2.dp),
                )
            }
            Divider()
            TextField(
                value = key,
                onValueChange = { key = it },
                title = "API Key",
                placeholder = "sk-...",
                visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                trailing = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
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
                            Text(
                                text = "清空",
                                kind = CouiTextKind.GroupFooter,
                                color = cs.onSurfaceVariant,
                                modifier = Modifier
                                    .clip(CouiShape(6.dp, 3f))
                                    .clickable { key = "" }
                                    .padding(horizontal = 6.dp, vertical = 4.dp),
                            )
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            TextField(
                value = model,
                onValueChange = { model = it },
                title = "模型",
                placeholder = "输入或从下方选择模型名",
                modifier = Modifier.fillMaxWidth(),
            )
            Divider()
            val pullEnabled = p.baseUrl.trim().isNotEmpty() && !fetching
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = when {
                        models.isEmpty() -> "模型列表"
                        modelFilter.trim().isNotEmpty() -> "模型列表（${filteredModels.size}/${models.size}）"
                        else -> "模型列表（${models.size}）"
                    },
                    kind = CouiTextKind.GroupFooter,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Chip(
                    enabled = pullEnabled,
                    colors = accentChipColors,
                    onClick = {
                        fetching = true
                        Thread {
                            val r = runCatching {
                                fetchOpenAiModels(s, OpenAiConfig(p.baseUrl.trim(), key.trim(), model.trim(), p.protocol))
                            }
                            Handler(Looper.getMainLooper()).post {
                                fetching = false
                                r.onSuccess { list ->
                                    if (list.isNotEmpty()) {
                                        models = list
                                        ProviderStore.setCachedModels(ctx, p.id, list)
                                        if (s.backendId == Backends.OPENAI_ID && ProviderStore.activeProviderId(ctx) == p.id) {
                                            s.syncOpenAiProviderModels()
                                        }
                                        statusOk = true
                                        statusMsg = "已拉取 ${list.size} 个模型"
                                    } else {
                                        statusOk = false
                                        statusMsg = "接口未返回可用模型"
                                    }
                                }.onFailure {
                                    statusOk = false
                                    statusMsg = "拉取失败：${it.message ?: "未知错误"}"
                                }
                            }
                        }.apply { isDaemon = true }.start()
                    },
                ) {
                    Text(
                        text = if (fetching) "拉取中…" else "拉取模型列表",
                        kind = CouiTextKind.Chip,
                        color = if (pullEnabled) cs.accent else cs.onSurfaceVariant,
                    )
                }
            }
            if (models.size > 5) {
                UnderlinedTextField(
                    value = modelFilter,
                    onValueChange = { modelFilter = it },
                    placeholder = "筛选模型名…",
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (filteredModels.isNotEmpty()) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(max = 200.dp)
                        .verticalScroll(rememberScrollState())
                        .selectableGroup(),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    filteredModels.take(80).forEach { m ->
                        val caps = ProviderStore.modelCapabilities(m)
                        val tags = buildList {
                            if ("vision" in caps) add("视觉")
                            if ("reasoning" in caps) add("推理")
                            if ("tools" in caps) add("工具")
                        }.joinToString(" ")
                        CouiRadioRow(text = m, selected = m == model, tags = tags, onClick = { model = m })
                    }
                }
            } else if (models.isNotEmpty() && modelFilter.trim().isNotEmpty()) {
                Text(
                    text = "没有匹配「${modelFilter.trim()}」的模型",
                    kind = CouiTextKind.GroupFooter,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                )
            }
            Divider()
            Column(
                Modifier
                    .fillMaxWidth()
                    .animateContentSize(CouiMotion.ContentSizeSpring),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(CouiShape(12.dp, 3f))
                        .clickable { showAdvanced = !showAdvanced }
                        .padding(horizontal = 4.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "高级参数",
                            kind = CouiTextKind.ItemSummary,
                            color = cs.onSurface,
                        )
                        Text(
                            text = if (advancedSummary.isNotEmpty()) advancedSummary else "系统提示词、温度滑块、输出上限",
                            kind = CouiTextKind.GroupFooter,
                            color = if (advancedSummary.isNotEmpty()) cs.accent else cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Icon(
                        imageVector = CouiIcons.Outlined.Next,
                        contentDescription = if (showAdvanced) "收起" else "展开",
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier
                            .size(16.dp)
                            .graphicsLayer { rotationZ = if (showAdvanced) 270f else 90f },
                    )
                }
                if (showAdvanced) {
                    TextField(
                        value = systemPrompt,
                        onValueChange = { systemPrompt = it },
                        title = "系统提示词（可选）",
                        placeholder = "例如：你是一个严谨的助手",
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(CouiShape(14.dp, 3f))
                            .background(cs.onSurface.copy(alpha = if (isDark) 0.06f else 0.04f))
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "自定义温度",
                                    kind = CouiTextKind.ItemSummary,
                                    color = cs.onSurface,
                                )
                                Text(
                                    text = if (useCustomTemp) tempLabel else "跟随接口默认（不传）",
                                    kind = CouiTextKind.GroupFooter,
                                    color = if (useCustomTemp) cs.accent else cs.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = useCustomTemp,
                                onCheckedChange = { useCustomTemp = it },
                            )
                        }
                        if (useCustomTemp) {
                            Slider(
                                modifier = Modifier.fillMaxWidth(),
                                value = tempValue,
                                onValueChange = { v -> tempValue = ((v * 10f).toInt() / 10f).coerceIn(0f, 2f) },
                                valueRange = 0f..2f,
                                steps = 19,
                            )
                        }
                    }
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(CouiShape(14.dp, 3f))
                            .background(cs.onSurface.copy(alpha = if (isDark) 0.06f else 0.04f))
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "最大输出 token",
                                kind = CouiTextKind.ItemSummary,
                                color = cs.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            Text(
                                text = if (effectiveMaxTokens > 0) "$effectiveMaxTokens" else "默认",
                                kind = CouiTextKind.GroupFooter,
                                color = if (effectiveMaxTokens > 0) cs.accent else cs.onSurfaceVariant,
                            )
                        }
                        if (Build.VERSION.SDK_INT >= 34) {
                            ChipTabRow(
                                modifier = Modifier.fillMaxWidth(),
                                items = tokenPresets.mapIndexed { idx, (label, _) -> CouiChipTabItem(idx, label) },
                                selectedKey = selectedTokenPreset,
                                onSelectedKeyChange = { selectedTokenPreset = it as Int },
                                dark = isDark,
                                selectedColor = cs.accent,
                                selectedContentColor = Color.White,
                            )
                        } else {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                tokenPresets.forEachIndexed { idx, (label, _) ->
                                    val active = selectedTokenPreset == idx
                                    Chip(
                                        colors = if (active) accentChipColors else CouiChipDefaults.colors(isDark),
                                        onClick = { selectedTokenPreset = idx },
                                    ) {
                                        Text(
                                            text = label,
                                            kind = CouiTextKind.Chip,
                                            color = if (active) cs.accent else cs.onSurface,
                                        )
                                    }
                                }
                            }
                        }
                        if (tokenPresets.getOrNull(selectedTokenPreset)?.second == -1) {
                            TextField(
                                value = customMaxTokensText,
                                onValueChange = { customMaxTokensText = it },
                                title = "自定义上限",
                                placeholder = "例如 32768",
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    if (advancedSummary.isNotEmpty()) {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            Button(
                                style = CouiButtonStyle.Transparent,
                                onClick = {
                                    systemPrompt = ""
                                    useCustomTemp = false
                                    tempValue = 0.7f
                                    selectedTokenPreset = 0
                                    customMaxTokensText = ""
                                },
                            ) {
                                Text(
                                    text = "重置高级参数",
                                    kind = CouiTextKind.Button,
                                    color = cs.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
            if (onRequestEdit != null || onRequestDelete != null) {
                Divider()
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (onRequestEdit != null) {
                        Button(
                            modifier = Modifier.weight(1f),
                            style = CouiButtonStyle.Secondary,
                            onClick = { onRequestEdit() },
                        ) {
                            Text(
                                text = "编辑提供商",
                                kind = CouiTextKind.Button,
                                color = cs.onSurface,
                            )
                        }
                    }
                    if (onRequestDelete != null) {
                        Button(
                            modifier = Modifier.weight(1f),
                            style = CouiButtonStyle.Transparent,
                            onClick = { onRequestDelete() },
                        ) {
                            Text(
                                text = "删除提供商",
                                kind = CouiTextKind.Button,
                                color = CouiDestructive,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AddCustomProviderDialog(
    initial: ProviderDef? = null,
    onDismiss: () -> Unit,
    onAdd: (name: String, baseUrl: String, protocol: ProviderProtocol, key: String, models: List<String>) -> Unit,
) {
    val cs = CouiTheme.colorScheme
    val editing = initial != null
    var name by remember(initial?.id) { mutableStateOf(initial?.name ?: "") }
    var baseUrl by remember(initial?.id) { mutableStateOf(initial?.baseUrl ?: "") }
    var protocol by remember(initial?.id) { mutableStateOf(initial?.protocol ?: ProviderProtocol.OpenAiChat) }
    var key by remember(initial?.id) { mutableStateOf("") }
    var modelText by remember(initial?.id) { mutableStateOf(initial?.models?.joinToString(", ") ?: "") }

    Dialog(
        onDismissRequest = onDismiss,
        title = if (editing) "编辑自定义提供商" else "添加自定义提供商",
        dismissAction = CouiDialogAction("取消", onClick = onDismiss),
        confirmAction = CouiDialogAction(
            text = if (editing) "保存" else "添加",
            style = CouiButtonStyle.Primary,
            enabled = name.trim().isNotEmpty() && baseUrl.trim().isNotEmpty(),
            onClick = {
                val models = modelText.split(",", "，").map { it.trim() }.filter { it.isNotEmpty() }
                onAdd(name.trim(), baseUrl.trim(), protocol, key.trim(), models)
            },
        ),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .heightIn(max = 460.dp)
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "支持 Messages、Responses、Chat 与 Gemini 协议",
                kind = CouiTextKind.GroupFooter,
                color = cs.onSurfaceVariant,
            )
            TextField(
                value = name,
                onValueChange = { name = it },
                title = "名称",
                placeholder = "例如 本地 Ollama",
                modifier = Modifier.fillMaxWidth(),
            )
            TextField(
                value = baseUrl,
                onValueChange = { baseUrl = it },
                title = "Base URL",
                placeholder = "https://api.example.com/v1",
                modifier = Modifier.fillMaxWidth(),
            )
            Text(text = "协议", kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
            Column(Modifier.fillMaxWidth().selectableGroup()) {
                ProviderProtocol.entries.forEach { proto ->
                    CouiRadioRow(
                        text = proto.label,
                        selected = proto == protocol,
                        onClick = { protocol = proto },
                    )
                }
            }
            TextField(
                value = key,
                onValueChange = { key = it },
                title = if (editing) "API Key（留空则保持不变）" else "API Key（可空）",
                placeholder = "sk-...",
                modifier = Modifier.fillMaxWidth(),
            )
            TextField(
                value = modelText,
                onValueChange = { modelText = it },
                title = "模型名（可空，逗号分隔）",
                placeholder = "model-a, model-b",
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
