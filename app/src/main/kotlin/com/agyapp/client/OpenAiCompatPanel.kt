package com.agyapp.client

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import com.itos.coui.layout.Group
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.textfield.TextField
import com.itos.coui.theme.CouiTheme

/**
 * 「AI 后端」下的二级页面：自定义 OpenAI 兼容后端（直接调用 Base URL 的 /chat/completions，流式）。
 */
@Composable
internal fun OpenAiCompatPanel(s: AgySession, pad: PaddingValues, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val cs = CouiTheme.colorScheme
    val openAiCfg = remember { Backends.openAiConfig(ctx) }
    var baseUrl by remember { mutableStateOf(openAiCfg.baseUrl) }
    var apiKey by remember { mutableStateOf(openAiCfg.apiKey) }
    var modelName by remember { mutableStateOf(openAiCfg.model) }

    SettingsLazyList(pad) {
        item {
            Group(
                title = "自定义 OpenAI 兼容",
                footer = "直接调用 Base URL 的 /chat/completions（流式），不需要安装 CLI 或 Linux 环境；API Key 只保存在本机。",
            ) {
                Column(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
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
                                Backends.saveOpenAiConfig(
                                    ctx,
                                    OpenAiConfig(baseUrl.trim(), apiKey.trim(), modelName.trim()),
                                )
                                Toast.makeText(ctx, "已保存 OpenAI 兼容配置", Toast.LENGTH_SHORT).show()
                            },
                        )
                        Button(
                            text = if (s.backendId == Backends.OPENAI_ID) "使用中" else "保存并使用",
                            style = CouiButtonStyle.Primary,
                            modifier = Modifier.weight(1f),
                            enabled = baseUrl.trim().isNotEmpty() && apiKey.trim().isNotEmpty() && modelName.trim().isNotEmpty(),
                            onClick = {
                                Backends.saveOpenAiConfig(
                                    ctx,
                                    OpenAiConfig(baseUrl.trim(), apiKey.trim(), modelName.trim()),
                                )
                                s.switchBackend(Backends.OPENAI_ID)
                                Toast.makeText(ctx, "已切换到 OpenAI 兼容", Toast.LENGTH_SHORT).show()
                            },
                        )
                    }
                }
            }
        }
    }
}
