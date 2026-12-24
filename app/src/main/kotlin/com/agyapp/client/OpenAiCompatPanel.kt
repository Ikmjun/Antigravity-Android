package com.agyapp.client

import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.itos.coui.button.Button
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.Dialog
import com.itos.coui.dialog.InputDialog
import com.itos.coui.layout.Group
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.textfield.TextField
import com.itos.coui.theme.CouiTheme

/**
 * 「AI 后端」下的二级页面：自定义 OpenAI 兼容后端（直接调用 Base URL 的 /chat/completions，流式）。
 * 支持多套配置保存切换、拉取模型列表。
 */
@Composable
internal fun OpenAiCompatPanel(s: AgySession, pad: PaddingValues, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val cs = CouiTheme.colorScheme
    val initialCfg = remember { Backends.openAiConfig(ctx) }
    var profiles by remember { mutableStateOf(Backends.listOpenAiProfiles(ctx)) }
    var editingId by remember {
        mutableStateOf(
            profiles.firstOrNull { it.id == Backends.activeOpenAiProfileId(ctx) }?.id
                ?: profiles.firstOrNull()?.id.orEmpty(),
        )
    }
    var label by remember { mutableStateOf(profiles.firstOrNull { it.id == editingId }?.label ?: "默认配置") }
    var baseUrl by remember { mutableStateOf(initialCfg.baseUrl) }
    var apiKey by remember { mutableStateOf(initialCfg.apiKey) }
    var modelName by remember { mutableStateOf(initialCfg.model) }
    var models by remember { mutableStateOf<List<String>>(emptyList()) }
    var fetching by remember { mutableStateOf(false) }
    var showSaveAs by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<OpenAiProfile?>(null) }

    fun saveCurrent(newLabel: String? = null, forceNew: Boolean = false) {
        val existing = profiles.firstOrNull { it.id == editingId }
        val id = if (forceNew) "" else existing?.id.orEmpty()
        val p = OpenAiProfile(
            id = id,
            label = newLabel?.trim()?.ifBlank { null } ?: label.trim().ifBlank { "配置 ${profiles.size + 1}" },
            baseUrl = baseUrl.trim(),
            apiKey = apiKey.trim(),
            model = modelName.trim(),
        )
        val saved = Backends.upsertOpenAiProfile(ctx, p)
        Backends.setActiveOpenAiProfileId(ctx, saved.id)
        Backends.saveOpenAiConfig(ctx, OpenAiConfig(saved.baseUrl, saved.apiKey, saved.model))
        profiles = Backends.listOpenAiProfiles(ctx)
        editingId = saved.id
        label = saved.label
    }

    SettingsLazyList(pad) {
        if (profiles.isNotEmpty()) {
            item {
                Group(title = "已保存配置（${profiles.size}）", footer = "点击切换配置到表单；删除只移除这条保存的配置。") {
                    profiles.forEachIndexed { idx, p ->
                        if (idx > 0) com.itos.coui.layout.Divider()
                        val isEditing = p.id == editingId
                        Row(
                            Modifier.fillMaxWidth()
                                .clickable {
                                    editingId = p.id
                                    label = p.label
                                    baseUrl = p.baseUrl
                                    apiKey = p.apiKey
                                    modelName = p.model
                                    Backends.setActiveOpenAiProfileId(ctx, p.id)
                                    Backends.saveOpenAiConfig(ctx, OpenAiConfig(p.baseUrl, p.apiKey, p.model))
                                }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = (if (isEditing) "✓ " else "") + p.label,
                                    kind = CouiTextKind.ItemTitle,
                                    color = if (isEditing) cs.accent else cs.onSurface,
                                )
                                Text(
                                    text = listOf(p.model.ifBlank { "未填模型" }, p.baseUrl).joinToString(" · "),
                                    kind = CouiTextKind.ItemSummary,
                                    color = cs.onSurfaceVariant,
                                )
                            }
                            Text(
                                text = "删除",
                                kind = CouiTextKind.ItemValue,
                                color = CouiDestructive,
                                modifier = Modifier
                                    .clickable { pendingDelete = p }
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
            }
        }
        item {
            Group(
                title = "自定义 OpenAI 兼容",
                footer = "直接调用 Base URL 的 /chat/completions（流式），支持工具调用；不需要安装 CLI 或 Linux 环境；API Key 只保存在本机。",
            ) {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    TextField(
                        value = label,
                        onValueChange = { label = it },
                        title = "配置名称",
                        placeholder = "例如 DeepSeek / 本地 Ollama",
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TextField(
                        value = baseUrl,
                        onValueChange = { baseUrl = it },
                        title = "Base URL",
                        placeholder = "https://api.openai.com/v1",
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TextField(
                        value = apiKey,
                        onValueChange = { apiKey = it },
                        title = "API Key",
                        placeholder = "sk-...",
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TextField(
                        value = modelName,
                        onValueChange = { modelName = it },
                        title = "模型名",
                        placeholder = "gpt-4o-mini / deepseek-chat …",
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(
                            text = if (fetching) "拉取中…" else "拉取模型列表",
                            style = CouiButtonStyle.Secondary,
                            modifier = Modifier.weight(1f),
                            enabled = baseUrl.trim().isNotEmpty() && !fetching,
                            onClick = {
                                fetching = true
                                Thread {
                                    val r = runCatching {
                                        fetchOpenAiModels(s, OpenAiConfig(baseUrl.trim(), apiKey.trim(), modelName.trim()))
                                    }
                                    Handler(Looper.getMainLooper()).post {
                                        fetching = false
                                        r.onSuccess { list ->
                                            models = list
                                            if (list.isEmpty()) Toast.makeText(ctx, "接口未返回模型", Toast.LENGTH_SHORT).show()
                                        }.onFailure {
                                            Toast.makeText(ctx, "拉取失败：${it.message ?: "未知错误"}", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                }.apply { isDaemon = true }.start()
                            },
                        )
                        Button(
                            text = "另存为新配置",
                            style = CouiButtonStyle.Secondary,
                            modifier = Modifier.weight(1f),
                            enabled = baseUrl.trim().isNotEmpty(),
                            onClick = { showSaveAs = true },
                        )
                    }
                    if (models.isNotEmpty()) {
                        Text(
                            text = "点选模型（${models.size}）",
                            kind = CouiTextKind.GroupFooter,
                            color = cs.onSurfaceVariant,
                        )
                        Column(Modifier.fillMaxWidth()) {
                            models.take(60).forEach { m ->
                                Text(
                                    text = (if (m == modelName) "✓ " else "") + m,
                                    kind = CouiTextKind.ItemSummary,
                                    color = if (m == modelName) cs.accent else cs.onSurface,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { modelName = m }
                                        .padding(vertical = 5.dp),
                                )
                            }
                        }
                    }
                    if (s.backendId == Backends.OPENAI_ID) {
                        Text(text = "当前正在使用 OpenAI 兼容后端", kind = CouiTextKind.GroupFooter, color = cs.accent)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(
                            text = "保存",
                            style = CouiButtonStyle.Secondary,
                            modifier = Modifier.weight(1f),
                            enabled = baseUrl.isNotBlank(),
                            onClick = {
                                saveCurrent()
                                Toast.makeText(ctx, "已保存 OpenAI 兼容配置", Toast.LENGTH_SHORT).show()
                            },
                        )
                        Button(
                            text = if (s.backendId == Backends.OPENAI_ID) "使用中" else "保存并使用",
                            style = CouiButtonStyle.Primary,
                            modifier = Modifier.weight(1f),
                            enabled = baseUrl.trim().isNotEmpty() && apiKey.trim().isNotEmpty() && modelName.trim().isNotEmpty(),
                            onClick = {
                                saveCurrent()
                                s.switchBackend(Backends.OPENAI_ID)
                                Toast.makeText(ctx, "已切换到 OpenAI 兼容", Toast.LENGTH_SHORT).show()
                            },
                        )
                    }
                }
            }
        }
    }

    if (showSaveAs) {
        val nameState = rememberTextFieldState()
        InputDialog(
            state = nameState,
            onDismissRequest = { showSaveAs = false },
            title = "另存为新配置",
            placeholder = "输入新配置名称",
            dismissAction = CouiDialogAction("取消", onClick = { showSaveAs = false }),
            confirmAction = CouiDialogAction(
                text = "保存",
                style = CouiButtonStyle.Primary,
                onClick = {
                    val name = nameState.text.toString().trim()
                    saveCurrent(newLabel = name.ifBlank { "新配置" }, forceNew = true)
                    showSaveAs = false
                    Toast.makeText(ctx, "已另存为新配置", Toast.LENGTH_SHORT).show()
                },
            ),
        )
    }

    pendingDelete?.let { target ->
        Dialog(
            onDismissRequest = { pendingDelete = null },
            title = "删除配置",
            message = "确定删除「${target.label}」吗？",
            dismissAction = CouiDialogAction("取消", onClick = { pendingDelete = null }),
            confirmAction = dangerAction(text = "删除") {
                Backends.removeOpenAiProfile(ctx, target.id)
                profiles = Backends.listOpenAiProfiles(ctx)
                if (editingId == target.id) editingId = profiles.firstOrNull()?.id.orEmpty()
                pendingDelete = null
            },
        )
    }
}
