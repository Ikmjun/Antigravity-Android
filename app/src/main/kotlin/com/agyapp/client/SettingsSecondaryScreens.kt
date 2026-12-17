package com.agyapp.client

import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itos.coui.button.Button
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.layout.Divider
import com.itos.coui.layout.Group
import com.itos.coui.layout.Item
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 全屏二级页：诊断日志（最近 80 行）。 */
@Composable
internal fun DiagnosticLogsScreen(
    s: AgySession,
    pad: PaddingValues,
) {
    val ctx = LocalContext.current
    val cs = CouiTheme.colorScheme
    val clipboard = LocalClipboardManager.current
    var logs by remember { mutableStateOf("正在读取日志…") }
    var nonce by remember { mutableStateOf(0) }

    LaunchedEffect(nonce) {
        logs = "正在读取日志…"
        s.loadRecentLogs { logs = it.ifBlank { "暂无日志" } }
    }

    SettingsLazyList(pad) {
        item {
            Group(title = "诊断日志（最近 80 行）") {
                Item(
                    title = { Text(text = "运行日志", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
                    trailing = {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                text = "刷新",
                                style = CouiButtonStyle.Secondary,
                                onClick = { nonce++ },
                            )
                            Button(
                                text = "复制",
                                style = CouiButtonStyle.Primary,
                                onClick = {
                                    clipboard.setText(AnnotatedString(logs))
                                    Toast.makeText(ctx, "已复制诊断日志", Toast.LENGTH_SHORT).show()
                                },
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
                    androidx.compose.foundation.text.selection.SelectionContainer {
                        androidx.compose.material3.Text(
                            text = logs,
                            color = cs.onSurface,
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                }
            }
        }
    }
}

/** 全屏二级页：CLI 更新日志。 */
@Composable
internal fun CliChangelogScreen(
    s: AgySession,
    pad: PaddingValues,
) {
    val ctx = LocalContext.current
    val cs = CouiTheme.colorScheme
    val clipboard = LocalClipboardManager.current
    var text by remember { mutableStateOf("正在加载更新日志…") }

    LaunchedEffect(Unit) {
        text = withContext(Dispatchers.IO) { s.changelogText() }
    }

    SettingsLazyList(pad) {
        item {
            Group(title = "CLI 更新日志") {
                Item(
                    title = { Text(text = "版本变更记录", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
                    trailing = {
                        Button(
                            text = "复制",
                            style = CouiButtonStyle.Secondary,
                            onClick = {
                                clipboard.setText(AnnotatedString(text))
                                Toast.makeText(ctx, "已复制更新日志", Toast.LENGTH_SHORT).show()
                            },
                        )
                    },
                )
                Divider()
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    androidx.compose.foundation.text.selection.SelectionContainer {
                        androidx.compose.material3.Text(
                            text = text,
                            color = cs.onSurface,
                            fontSize = 13.sp,
                            lineHeight = 20.sp,
                            fontFamily = FontFamily.Monospace,
                        )
                    }
                }
            }
        }
    }
}

/** 全屏二级页：新增自定义角色（名称 + 系统提示词）。 */
@Composable
internal fun AddPersonaScreen(
    s: AgySession,
    pad: PaddingValues,
    onDone: () -> Unit,
) {
    val ctx = LocalContext.current
    val cs = CouiTheme.colorScheme
    var name by remember { mutableStateOf("") }
    var prompt by remember { mutableStateOf("") }

    SettingsLazyList(pad) {
        item {
            Group(title = "角色名称") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    if (name.isEmpty()) {
                        Text(text = "例如：代码审查员 / 英文润色助手", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant)
                    }
                    BasicTextField(
                        value = name,
                        onValueChange = { name = it },
                        singleLine = true,
                        textStyle = TextStyle(color = cs.onSurface, fontSize = 15.sp),
                        cursorBrush = SolidColor(cs.accent),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        item {
            Group(
                title = "系统提示词",
                footer = "新建会话或切换角色时将自动注入此提示词。",
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    if (prompt.isEmpty()) {
                        Text(
                            text = "描述角色的行为风格、专业领域与输出格式要求…",
                            kind = CouiTextKind.ItemSummary,
                            color = cs.onSurfaceVariant,
                        )
                    }
                    BasicTextField(
                        value = prompt,
                        onValueChange = { prompt = it },
                        textStyle = TextStyle(color = cs.onSurface, fontSize = 15.sp, lineHeight = 22.sp),
                        cursorBrush = SolidColor(cs.accent),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 160.dp),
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
                    text = "保存角色",
                    style = CouiButtonStyle.Primary,
                    enabled = name.trim().isNotEmpty() && prompt.trim().isNotEmpty(),
                    modifier = Modifier.weight(1f),
                    onClick = {
                        s.addPersona(name.trim(), prompt.trim())
                        Toast.makeText(ctx, "已添加角色：${name.trim()}", Toast.LENGTH_SHORT).show()
                        onDone()
                    },
                )
            }
        }
    }
}

/** 全屏二级页：添加 MCP 服务。 */
@Composable
internal fun AddMcpScreen(
    s: AgySession,
    pad: PaddingValues,
    onDone: () -> Unit,
) {
    val ctx = LocalContext.current
    val cs = CouiTheme.colorScheme
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }

    SettingsLazyList(pad) {
        item {
            Group(title = "服务名称") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    if (name.isEmpty()) {
                        Text(text = "例如：github / filesystem", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant)
                    }
                    BasicTextField(
                        value = name,
                        onValueChange = { name = it },
                        singleLine = true,
                        textStyle = TextStyle(color = cs.onSurface, fontSize = 15.sp),
                        cursorBrush = SolidColor(cs.accent),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        item {
            Group(
                title = "服务地址或启动命令",
                footer = "支持 SSE/HTTP URL 或本地 stdio 命令。",
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    if (url.isEmpty()) {
                        Text(text = "例如：https://mcp.example.com/sse", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant)
                    }
                    BasicTextField(
                        value = url,
                        onValueChange = { url = it },
                        textStyle = TextStyle(color = cs.onSurface, fontSize = 14.sp, lineHeight = 20.sp, fontFamily = FontFamily.Monospace),
                        cursorBrush = SolidColor(cs.accent),
                        modifier = Modifier.fillMaxWidth().heightIn(min = 80.dp),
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
                    text = "添加服务",
                    style = CouiButtonStyle.Primary,
                    enabled = name.trim().isNotEmpty() && url.trim().isNotEmpty(),
                    modifier = Modifier.weight(1f),
                    onClick = {
                        s.mcpAdd(name.trim(), url.trim())
                        Toast.makeText(ctx, "已添加 MCP 服务：${name.trim()}", Toast.LENGTH_SHORT).show()
                        onDone()
                    },
                )
            }
        }
    }
}

/** 全屏二级页：添加自定义工作区。 */
@Composable
internal fun AddWorkspaceScreen(
    s: AgySession,
    pad: PaddingValues,
    onDone: () -> Unit,
) {
    val ctx = LocalContext.current
    val cs = CouiTheme.colorScheme
    var label by remember { mutableStateOf("") }
    var host by remember { mutableStateOf("") }

    SettingsLazyList(pad) {
        item {
            Group(title = "显示名称") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    if (label.isEmpty()) {
                        Text(text = "例如：我的项目", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant)
                    }
                    BasicTextField(
                        value = label,
                        onValueChange = { label = it },
                        singleLine = true,
                        textStyle = TextStyle(color = cs.onSurface, fontSize = 15.sp),
                        cursorBrush = SolidColor(cs.accent),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        item {
            Group(
                title = "目录路径",
                footer = "填写设备上的绝对路径，例如 /sdcard/Projects/demo。",
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    if (host.isEmpty()) {
                        Text(text = "/sdcard/...", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant)
                    }
                    BasicTextField(
                        value = host,
                        onValueChange = { host = it },
                        singleLine = true,
                        textStyle = TextStyle(color = cs.onSurface, fontSize = 14.sp, fontFamily = FontFamily.Monospace),
                        cursorBrush = SolidColor(cs.accent),
                        modifier = Modifier.fillMaxWidth(),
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
                    text = "添加工作区",
                    style = CouiButtonStyle.Primary,
                    enabled = label.trim().isNotEmpty() && host.trim().isNotEmpty(),
                    modifier = Modifier.weight(1f),
                    onClick = {
                        s.addWorkspace(label.trim(), host.trim())
                        Toast.makeText(ctx, "已添加工作区：${label.trim()}", Toast.LENGTH_SHORT).show()
                        onDone()
                    },
                )
            }
        }
    }
}

/** 全屏二级页：新建子代理（COUI Group + 标题输入 TextField + Checkbox 多选 + 保存）。 */
@Composable
internal fun AddSubagentScreen(
    s: AgySession,
    pad: PaddingValues,
    onDone: () -> Unit,
) {
    val ctx = LocalContext.current
    val cs = CouiTheme.colorScheme
    var name by remember { mutableStateOf("") }
    var desc by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    val tools = remember { mutableStateListOf("read_file") }
    val allTools = remember { SubagentStore.allTools() }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    SettingsLazyList(pad) {
        item {
            Group(title = "基本信息", footer = "名称不能为空；保存为 ~/.gemini/config/agents/<name>.md") {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    com.itos.coui.textfield.TextField(
                        modifier = Modifier.fillMaxWidth(),
                        value = name,
                        onValueChange = { name = it },
                        title = "名称",
                        placeholder = "例如 code-reviewer（建议英文，用于选择时显示）",
                        maxLines = 1,
                    )
                    com.itos.coui.textfield.TextField(
                        modifier = Modifier.fillMaxWidth(),
                        value = desc,
                        onValueChange = { desc = it },
                        title = "描述",
                        placeholder = "什么时候该用这个子代理",
                        maxLines = 1,
                    )
                }
            }
        }
        item {
            Group(
                title = "可用工具",
                footer = "默认只勾选读取文件；需要它改文件或跑命令再打开对应项。",
            ) {
                allTools.forEachIndexed { idx, tool ->
                    if (idx > 0) Divider()
                    val checked = tools.contains(tool)
                    Item(
                        title = {
                            Text(
                                text = SubagentStore.toolLabel(tool),
                                kind = CouiTextKind.ItemTitle,
                                color = cs.onSurface,
                            )
                        },
                        summary = {
                            Text(
                                text = SubagentStore.toolSummary(tool) + "（" + tool + "）",
                                kind = CouiTextKind.ItemSummary,
                                color = cs.onSurfaceVariant,
                            )
                        },
                        trailing = {
                            com.itos.coui.checkbox.Checkbox(checked = checked)
                        },
                        onClick = { if (checked) tools.remove(tool) else tools.add(tool) },
                    )
                }
            }
        }
        item {
            Group(title = "系统提示词", footer = "这个子代理的角色、边界与做事方式。") {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                    com.itos.coui.textfield.TextField(
                        modifier = Modifier.fillMaxWidth(),
                        value = body,
                        onValueChange = { body = it },
                        placeholder = "你是代码审查助手，负责检查改动中的正确性与风险……",
                        minLines = 6,
                        maxLines = 12,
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
                    text = if (saving) "保存中…" else "保存子代理",
                    style = CouiButtonStyle.Primary,
                    enabled = !saving && name.trim().isNotEmpty(),
                    modifier = Modifier.weight(1f),
                    onClick = {
                        saving = true
                        val n = name.trim()
                        val d = desc.trim()
                        val b = body.trim()
                        val list = tools.toList()
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) {
                                runCatching { SubagentStore.save(n, d, list, b) }.getOrDefault(false)
                            }
                            saving = false
                            Toast.makeText(
                                ctx,
                                if (ok) "已保存子代理：$n（新会话生效）" else "保存失败，请检查运行时环境",
                                Toast.LENGTH_SHORT,
                            ).show()
                            if (ok) onDone()
                        }
                    },
                )
            }
        }
    }
}
