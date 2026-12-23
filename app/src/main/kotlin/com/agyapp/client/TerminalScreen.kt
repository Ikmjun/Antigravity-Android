package com.agyapp.client
import com.itos.coui.shape.CouiShape

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import com.itos.coui.icon.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.annotation.RequiresApi
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.effect.CouiFloatingRenderer
import com.itos.coui.icons.CouiIcons
import com.itos.coui.layout.Scaffold
import com.itos.coui.navigation.CouiNavigationItem
import com.itos.coui.navigation.NavigationBar
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme
import com.itos.coui.topappbar.TopAppBar
import com.itos.coui.topappbar.TopAppBarButton
import com.itos.coui.button.Button
import com.itos.coui.chip.Chip
import com.itos.coui.chip.CouiChipDefaults
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.BufferedReader
import java.io.InputStreamReader

private const val TERMINAL_TIMEOUT_MS = 10_000L
private const val TERMINAL_MAX_LINES = 500

@Composable
fun TerminalScreen(onBack: () -> Unit) {
    val cs = CouiTheme.colorScheme
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()

    var command by remember { mutableStateOf("") }
    var useLinux by remember { mutableStateOf(isAgyLinuxInstalled()) }
    var output by remember {
        mutableStateOf(
            if (isAgyLinuxInstalled()) "已连接 agy 独立 Linux 容器（Ubuntu 24.04 ARM64）。点底部切换 Android Shell。"
            else "就绪。输入命令后点击「执行」（su -c，超时 10 秒，最多显示 500 行）。",
        )
    }
    var running by remember { mutableStateOf(false) }

    BackHandler { onBack() }

    LaunchedEffect(output) {
        scrollState.animateScrollTo(scrollState.maxValue)
    }

    val quickCommands = listOf(
        "ls /sdcard" to "列 /sdcard",
        "pwd" to "当前目录",
        "clear" to "清屏",
        "uname -a" to "系统信息",
        "date" to "当前时间",
    )

    val runCommand: () -> Unit = {
        val cmd = command.trim()
        if (cmd.equals("clear", ignoreCase = true)) {
            output = ""
            command = ""
        } else if (cmd.isNotEmpty() && !running) {
            running = true
            command = ""
            val prefix = if (useLinux) "linux$" else "$"
            output = "$prefix $cmd\n正在执行…"
            scope.launch {
                val actualCmd = if (useLinux) {
                    val escaped = cmd.replace("'", "'\\''")
                    "sh $AGY_LINUX_SCRIPT /bin/sh -c '$escaped'"
                } else {
                    cmd
                }
                val result = executeRootCommand(actualCmd)
                output = "$prefix $cmd\n$result"
                running = false
            }
        }
    }

    val copyOutput: () -> Unit = {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("terminal_output", output))
        Toast.makeText(ctx, "已复制输出", Toast.LENGTH_SHORT).show()
    }

    val envTitle = when {
        running -> "执行中…"
        useLinux -> "Linux 容器"
        else -> "Android Shell (root)"
    }
    val envDesc = if (useLinux) {
        "命令在独立 Ubuntu 24.04 容器里执行，不污染手机系统；超时 10 秒，最多显示 500 行。"
    } else {
        "命令以 root 身份直接在本机 Android shell 里执行（su -c）；超时 10 秒，最多显示 500 行。"
    }

    Scaffold(
        modifier = Modifier.fillMaxSize().imePadding(),
        topBar = {
            TopAppBar(
                useCouiBlur = true,
                title = { ScreenTitle(text = if (useLinux) "Linux 终端" else "终端") },
                navigationIcon = {
                    if (Build.VERSION.SDK_INT >= 34) {
                        TopAppBarButton(onClick = onBack) {
                            Icon(
                                imageVector = CouiIcons.Outlined.Back,
                                contentDescription = "返回",
                                tint = Color.Unspecified,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .clickable { onBack() },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = CouiIcons.Outlined.Back,
                                contentDescription = "返回",
                                tint = Color.Unspecified,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                },
            )
        },
        bottomBar = {
            if (Build.VERSION.SDK_INT >= 34) {
                TerminalBottomBars(
                    useLinux = useLinux,
                    onSelectMode = { useLinux = it },
                )
            } else {
                LegacyTerminalBottomBars(
                    useLinux = useLinux,
                    onSelectMode = { useLinux = it },
                )
            }
        },
    ) { pad ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(pad)
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            // 卡片 A：环境状态（层级化信息头）
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(CouiShape(24.dp, 3f))
                    .background(cs.surface)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (running) cs.accent else cs.onSurfaceVariant.copy(alpha = 0.45f)),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = envTitle,
                        kind = CouiTextKind.ItemTitle,
                        color = cs.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        text = "复制",
                        onClick = copyOutput,
                        style = CouiButtonStyle.Transparent,
                    )
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = envDesc,
                    kind = CouiTextKind.GroupFooter,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(start = 16.dp),
                )
            }

            Spacer(Modifier.height(10.dp))

            // 卡片 B：命令输出
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(CouiShape(24.dp, 3f))
                    .background(cs.surface)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "输出",
                        kind = CouiTextKind.GroupTitle,
                        color = cs.onSurfaceVariant,
                        textAlign = TextAlign.Start,
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        text = "清屏",
                        onClick = {
                            output = ""
                            command = ""
                        },
                        enabled = !running,
                        style = CouiButtonStyle.Transparent,
                    )
                }
                Spacer(Modifier.height(4.dp))
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(scrollState),
                ) {
                    if (output.isEmpty()) {
                        Text(
                            text = "还没有输出 — 输入命令或点下方快捷命令开始",
                            kind = CouiTextKind.GroupFooter,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 4.dp),
                        )
                    } else {
                        SelectionContainer {
                            androidx.compose.material3.Text(
                                text = output,
                                color = cs.onSurface,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                lineHeight = 17.sp,
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // 快捷命令：小号胶囊
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                quickCommands.forEach { (cmd, label) ->
                    Chip(
                        onClick = {
                            if (!running) {
                                command = cmd
                                runCommand()
                            }
                        },
                        colors = CouiChipDefaults.colors().copy(
                            container = cs.onSurface.copy(alpha = 0.06f),
                            content = cs.onSurfaceVariant,
                        ),
                    ) {
                        Text(
                            text = label,
                            kind = CouiTextKind.GroupFooter,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            // 输入行：单条紧凑终端行
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(CouiShape(24.dp, 3f))
                    .background(cs.surface)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                androidx.compose.material3.Text(
                    text = "$",
                    color = cs.accent,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 14.sp,
                )
                Spacer(Modifier.width(8.dp))
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (command.isEmpty()) {
                        androidx.compose.material3.Text(
                            text = "输入 shell 命令",
                            color = cs.onSurfaceVariant.copy(alpha = 0.8f),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 14.sp,
                        )
                    }
                    BasicTextField(
                        value = command,
                        onValueChange = { command = it },
                        singleLine = true,
                        enabled = !running,
                        textStyle = TextStyle(
                            color = cs.onSurface,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 14.sp,
                        ),
                        cursorBrush = SolidColor(cs.accent),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { runCommand() }),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Spacer(Modifier.width(8.dp))
                Button(
                    text = if (running) "执行中" else "执行",
                    onClick = runCommand,
                    enabled = !running,
                    style = CouiButtonStyle.Primary,
                )
            }
        }
    }
}

/**
 * 终端底栏：只保留 NavigationBar 切换 Android Shell / Linux。
 */
@RequiresApi(34)
@Composable
private fun TerminalBottomBars(
    useLinux: Boolean,
    onSelectMode: (Boolean) -> Unit,
) {
    val navRenderer = remember { runCatching { CouiFloatingRenderer() }.getOrNull() }
    if (navRenderer == null) {
        LegacyTerminalBottomBars(
            useLinux = useLinux,
            onSelectMode = onSelectMode,
        )
        return
    }
    val navItems = listOf(
        CouiNavigationItem("Android Shell", CouiIcons.Outlined.Keyboard),
        CouiNavigationItem("Linux", CouiIcons.Filled.Lab),
    )
    NavigationBar(
        items = navItems,
        renderer = navRenderer,
        selectedIndex = if (useLinux) 1 else 0,
        showSelectionIndicator = true,
        onSelection = { idx -> onSelectMode(idx == 1) },
    )
}

/**
 * Android 13 及以下（无 COUI 悬浮材质）或渲染器创建失败时的普通底栏兜底。
 */
@Composable
private fun LegacyTerminalBottomBars(
    useLinux: Boolean,
    onSelectMode: (Boolean) -> Unit,
) {
    val cs = CouiTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .background(cs.surface)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Button(
            modifier = Modifier.weight(1f),
            text = "Android Shell",
            onClick = { onSelectMode(false) },
            style = if (useLinux) CouiButtonStyle.Secondary else CouiButtonStyle.Primary,
        )
        Button(
            modifier = Modifier.weight(1f),
            text = "Linux",
            onClick = { onSelectMode(true) },
            style = if (useLinux) CouiButtonStyle.Primary else CouiButtonStyle.Secondary,
        )
    }
}

private suspend fun executeRootCommand(cmd: String): String = withContext(Dispatchers.IO) {
    var process: Process? = null
    try {
        process = ProcessBuilder("su", "-c", cmd)
            .redirectErrorStream(true)
            .start()
        val proc = process
        val completed = withTimeoutOrNull(TERMINAL_TIMEOUT_MS) {
            val lines = ArrayList<String>()
            var truncated = false
            BufferedReader(InputStreamReader(proc.inputStream)).use { reader ->
                while (true) {
                    val line = reader.readLine() ?: break
                    if (lines.size < TERMINAL_MAX_LINES) {
                        lines.add(line)
                    } else {
                        truncated = true
                    }
                }
            }
            val code = proc.waitFor()
            buildString {
                if (lines.isNotEmpty()) {
                    append(lines.joinToString("\n"))
                } else {
                    append("(无输出)")
                }
                if (truncated) {
                    append("\n…(已截断，最多显示 $TERMINAL_MAX_LINES 行)")
                }
                append("\n[exit=$code]")
            }
        }
        if (completed == null) {
            proc.destroyForcibly()
            "[超时] 命令执行超过 ${TERMINAL_TIMEOUT_MS / 1000} 秒已强制终止。"
        } else {
            completed
        }
    } catch (e: Throwable) {
        process?.destroyForcibly()
        "[错误] ${e.message ?: e.javaClass.simpleName}"
    }
}
