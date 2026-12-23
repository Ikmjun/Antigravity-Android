package com.agyapp.client

import com.itos.coui.icon.Icon
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntSize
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itos.coui.button.Button
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.layout.Divider
import com.itos.coui.layout.Group
import com.itos.coui.icons.CouiIcons
import com.itos.coui.layout.Item
import com.itos.coui.menu.CouiMenuItem
import com.itos.coui.menu.Menu
import com.itos.coui.menu.rememberCouiMenuAnchor
import com.itos.coui.textfield.TextFieldSelector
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

/** 手风琴弹簧参数：与「深度思考」「执行轨迹」「合并工具分组」同一组 COUI 弹簧。 */
private val LogExpandSpec = spring<Float>(dampingRatio = 1f, stiffness = 322.2728f)
private val LogExpandSizeSpec = spring<IntSize>(dampingRatio = 1f, stiffness = 322.2728f)

/**
 * 全屏二级页：CLI 更新日志（默认中文译文，可切换原文）。
 *
 * 交互：每个版本是一张 COUI Group 卡，头部行常驻（版本号 + 首条摘要 + 旋转箭头），
 * 展开/收起走同款弹簧手风琴动画；译文在后台按版本从新到旧预翻译（先翻前 20 个版本，
 * 其余展开时再翻），折叠行的摘要也会随译文到位逐条变成中文。
 */
@Composable
internal fun CliChangelogScreen(
    s: AgySession,
    pad: PaddingValues,
) {
    val ctx = LocalContext.current
    val cs = CouiTheme.colorScheme
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var entries by remember { mutableStateOf<List<ChangelogEntry>?>(null) }
    var loadFailed by remember { mutableStateOf(false) }
    // 展开的版本号（默认展开最新版）
    var expanded by remember { mutableStateOf<String?>(null) }
    // 是否显示英文原文
    var showOriginal by remember { mutableStateOf(false) }
    // 每个版本当前显示的条目文字（译文或英文）；只放已经翻译好的，避免覆盖后台写入的中间结果
    val translated = remember { mutableStateMapOf<String, List<String>>() }
    val translating = remember { mutableStateMapOf<String, Boolean>() }

    LaunchedEffect(Unit) {
        val raw = withContext(Dispatchers.IO) { runCatching { s.changelogText() }.getOrDefault("") }
        val parsed = parseChangelog(raw)
        entries = parsed
        loadFailed = parsed.isEmpty()
        if (parsed.isNotEmpty()) {
            // 先用本地缓存把已有的译文铺上
            parsed.forEach { e ->
                val cached = cachedChineseOf(ctx, e)
                if (cached != e.bullets) translated[e.version] = cached
            }
            expanded = parsed.first().version
        }
    }

    fun translateVersion(entry: ChangelogEntry) {
        if (translating[entry.version] == true) return
        val cachedAll = entry.bullets.all { ChangelogTranslator.cached(ctx, it) != null }
        if (cachedAll) {
            translated[entry.version] = cachedChineseOf(ctx, entry)
            return
        }
        translating[entry.version] = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                ChangelogTranslator.translateAll(ctx, s.proxyUrl, entry.bullets)
            }
            translated[entry.version] = result
            translating[entry.version] = false
        }
    }

    // 后台预翻译：从新到旧，先翻前 20 个版本，让折叠摘要也变中文；其余展开时再翻
    LaunchedEffect(entries) {
        val list = entries ?: return@LaunchedEffect
        list.take(20).forEach { e ->
            val need = e.bullets.any { ChangelogTranslator.cached(ctx, it) == null }
            if (need) {
                val result = withContext(Dispatchers.IO) {
                    ChangelogTranslator.translateAll(ctx, s.proxyUrl, e.bullets)
                }
                translated[e.version] = result
            }
        }
    }

    // 展开的版本没翻过就翻
    LaunchedEffect(expanded, entries) {
        val v = expanded ?: return@LaunchedEffect
        val entry = entries?.firstOrNull { it.version == v } ?: return@LaunchedEffect
        translateVersion(entry)
    }

    val bodyOf: (ChangelogEntry) -> List<String> = { e ->
        if (showOriginal) e.bullets else (translated[e.version] ?: e.bullets)
    }
    val displayList: () -> String = {
        entries.orEmpty().joinToString("\n\n") { e ->
            e.version + ":\n" + bodyOf(e).joinToString("\n") { "· $it" }
        }
    }

    SettingsLazyList(pad) {
        item(key = "changelog_head") {
            Group(title = "CLI 更新日志") {
                Item(
                    title = { Text(text = "版本变更记录", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
                    summary = {
                        Text(
                            text = when {
                                entries == null -> "正在读取…"
                                loadFailed -> "没有读到更新日志"
                                showOriginal -> "${entries!!.size} 个版本 · 当前显示英文原文"
                                else -> "${entries!!.size} 个版本 · 默认中文译文（联网翻译）"
                            },
                            kind = CouiTextKind.ItemSummary,
                            color = cs.onSurfaceVariant,
                        )
                    },
                    trailing = {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                text = if (showOriginal) "显示中文" else "显示原文",
                                style = CouiButtonStyle.Secondary,
                                onClick = { showOriginal = !showOriginal },
                            )
                            Button(
                                text = "复制",
                                style = CouiButtonStyle.Primary,
                                onClick = {
                                    clipboard.setText(AnnotatedString(displayList()))
                                    Toast.makeText(ctx, "已复制更新日志", Toast.LENGTH_SHORT).show()
                                },
                            )
                        }
                    },
                )
            }
        }

        entries.orEmpty().forEach { entry ->
            item(key = "ver_${entry.version}") {
                val open = expanded == entry.version
                val isTranslating = translating[entry.version] == true
                val body = bodyOf(entry)
                val chevron by animateFloatAsState(
                    targetValue = if (open) 90f else 0f,
                    animationSpec = LogExpandSpec,
                    label = "changelogChevron_${entry.version}",
                )
                Group {
                    // 头部行常驻：展开时也不消失，箭头随展开状态旋转
                    Item(
                        title = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = entry.version,
                                    kind = CouiTextKind.ItemTitle,
                                    color = cs.onSurface,
                                )
                                if (isTranslating) {
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = "翻译中…",
                                        kind = CouiTextKind.GroupFooter,
                                        color = cs.accent,
                                    )
                                }
                            }
                        },
                        summary = {
                            Text(
                                text = body.firstOrNull() ?: "${entry.bullets.size} 条更新",
                                kind = CouiTextKind.ItemSummary,
                                color = cs.onSurfaceVariant,
                                maxLines = if (open) 1 else 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        trailing = {
                            com.itos.coui.icon.Icon(
                                imageVector = CouiIcons.Outlined.Next,
                                contentDescription = if (open) "收起" else "展开",
                                tint = cs.onSurfaceVariant,
                                modifier = Modifier
                                    .size(16.dp)
                                    .graphicsLayer { rotationZ = chevron },
                            )
                        },
                        onClick = { expanded = if (open) null else entry.version },
                    )
                    // 展开内容：与「深度思考」「执行轨迹」同款手风琴（高度弹簧 + 淡入淡出）
                    AnimatedVisibility(
                        visible = open,
                        enter = expandVertically(LogExpandSizeSpec) + fadeIn(LogExpandSpec),
                        exit = shrinkVertically(LogExpandSizeSpec) + fadeOut(LogExpandSpec),
                    ) {
                        Column {
                            Divider()
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                body.forEach { line ->
                                    Row(verticalAlignment = Alignment.Top) {
                                        Text(
                                            text = "·",
                                            kind = CouiTextKind.ItemSummary,
                                            color = cs.onSurfaceVariant,
                                            modifier = Modifier.width(12.dp),
                                        )
                                        androidx.compose.material3.Text(
                                            text = line,
                                            color = cs.onSurface,
                                            fontSize = 14.sp,
                                            lineHeight = 21.sp,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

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
    val connModes = listOf("SSE / HTTP 地址", "本地 stdio 命令")
    var connModeIdx by remember { mutableStateOf(0) }
    var connMenuOpen by remember { mutableStateOf(false) }
    val connAnchor = rememberCouiMenuAnchor(16.dp)

    SettingsLazyList(pad) {
        item {
            Group(
                title = "连接方式",
                footer = "HTTP / SSE 填服务地址；stdio 填本地启动命令。",
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    TextFieldSelector(
                        text = connModes[connModeIdx],
                        expanded = connMenuOpen,
                        onClick = { connMenuOpen = true },
                    )
                    Menu(
                        expanded = connMenuOpen,
                        onDismissRequest = { connMenuOpen = false },
                        items = connModes.mapIndexed { idx, label -> CouiMenuItem(idx, label) },
                        onItemClick = { item ->
                            connModeIdx = item.value
                            connMenuOpen = false
                        },
                        anchor = connAnchor,
                    )
                }
            }
        }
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
            Group(title = "名称", footer = "必填；建议用英文，列表中按它显示。保存路径 ~/.gemini/config/agents/<name>.md") {
                com.itos.coui.textfield.UnderlinedTextField(
                    modifier = Modifier.fillMaxWidth(),
                    value = name,
                    onValueChange = { name = it },
                    placeholder = "例如 code-reviewer",
                    maxLines = 1,
                )
            }
        }
        item {
            Group(title = "描述", footer = "什么时候该用这个子代理，一句话即可。") {
                com.itos.coui.textfield.UnderlinedTextField(
                    modifier = Modifier.fillMaxWidth(),
                    value = desc,
                    onValueChange = { desc = it },
                    placeholder = "例如 检查改动中的正确性与风险",
                    maxLines = 1,
                )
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
                com.itos.coui.textfield.UnderlinedTextField(
                    modifier = Modifier.fillMaxWidth(),
                    value = body,
                    onValueChange = { body = it },
                    placeholder = "你是代码审查助手，负责检查改动中的正确性与风险……",
                    minLines = 5,
                    maxLines = 10,
                )
            }
        }
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    text = "取消",
                    style = CouiButtonStyle.Transparent,
                    modifier = Modifier.weight(0.6f),
                    onClick = onDone,
                )
                Button(
                    text = if (saving) "保存中…" else "保存",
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
