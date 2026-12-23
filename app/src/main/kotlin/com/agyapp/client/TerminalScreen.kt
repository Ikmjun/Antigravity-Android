package com.agyapp.client
import com.itos.coui.shape.CouiShape

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.tappableElement
import com.itos.coui.button.Button
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.effect.CouiFloatingRenderer
import com.itos.coui.floatingtoolbar.CouiFloatingToolbarItem
import com.itos.coui.floatingtoolbar.FloatingToolbar
import com.itos.coui.icons.CouiIcons
import com.itos.coui.layout.Scaffold
import com.itos.coui.navigation.CouiNavigationItem
import com.itos.coui.navigation.NavigationBar
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme
import com.itos.coui.topappbar.TopAppBar
import com.itos.coui.topappbar.TopAppBarButton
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
            if (isAgyLinuxInstalled()) "已连接 agy 独立 Linux 容器（Ubuntu 24.04 ARM64）。点右上角切换 Android Shell。"
            else "就绪。输入命令后点击「执行」（su -c，超时 10 秒，最多显示 500 行）。",
        )
    }
    var running by remember { mutableStateOf(false) }

    BackHandler { onBack() }

    LaunchedEffect(output) {
        scrollState.animateScrollTo(scrollState.maxValue)
    }

    val runCommand: () -> Unit = {
        val cmd = command.trim()
        if (cmd.isNotEmpty() && !running) {
            running = true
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
                    onQuickCommand = { cmd ->
                        command = cmd
                        runCommand()
                    },
                    running = running,
                )
            } else {
                LegacyTerminalBottomBars(
                    useLinux = useLinux,
                    onSelectMode = { useLinux = it },
                    onQuickCommand = { cmd ->
                        command = cmd
                        runCommand()
                    },
                    running = running,
                )
            }
        },
    ) { pad ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(pad)
                .padding(horizontal = 14.dp, vertical = 10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (running) "执行中…" else "Root Shell (su -c)",
                    kind = CouiTextKind.GroupFooter,
                    color = cs.onSurfaceVariant,
                )
                Button(text = "复制输出", onClick = copyOutput)
            }

            Spacer(Modifier.height(10.dp))

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(CouiShape(14.dp, 3f))
                    .background(cs.surface)
                    .border(1.dp, cs.onSurfaceVariant.copy(alpha = 0.25f), CouiShape(14.dp, 3f))
                    .padding(12.dp)
                    .verticalScroll(scrollState),
            ) {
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

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(CouiShape(12.dp, 3f))
                        .background(cs.surface)
                        .border(1.dp, cs.onSurfaceVariant.copy(alpha = 0.25f), CouiShape(12.dp, 3f))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    if (command.isEmpty()) {
                        androidx.compose.material3.Text(
                            text = "输入 shell 命令，例如 ls /sdcard",
                            color = cs.onSurfaceVariant,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.sp,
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
                            fontSize = 13.sp,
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
                )
            }
        }
    }
}

/**
 * 终端底栏：上方 FloatingToolbar 快捷命令，下方 NavigationBar 切 Android Shell / Linux。
 * 两者都放在 COUI Scaffold 的 bottomBar 槽位中，直接复用 Scaffold 提供的 backdrop。
 */
@RequiresApi(34)
@Composable
private fun TerminalBottomBars(
    useLinux: Boolean,
    onSelectMode: (Boolean) -> Unit,
    onQuickCommand: (String) -> Unit,
    running: Boolean,
) {
    val toolbarRenderer = remember { runCatching { CouiFloatingRenderer.standalone() }.getOrNull() }
    val navRenderer = remember { runCatching { CouiFloatingRenderer() }.getOrNull() }
    if (toolbarRenderer == null || navRenderer == null) {
        LegacyTerminalBottomBars(
            useLinux = useLinux,
            onSelectMode = onSelectMode,
            onQuickCommand = onQuickCommand,
            running = running,
        )
        return
    }
    val quickItems = listOf(
        CouiFloatingToolbarItem("ls /sdcard", "列 /sdcard", CouiIcons.Filled.ScanDocument, enabled = !running),
        CouiFloatingToolbarItem("pwd", "当前目录", CouiIcons.Filled.Scan, enabled = !running),
        CouiFloatingToolbarItem("clear", "清屏", CouiIcons.Outlined.Delete, enabled = !running),
        CouiFloatingToolbarItem("uname -a", "系统信息", CouiIcons.Filled.ShieldCheck, enabled = !running),
        CouiFloatingToolbarItem("date", "当前时间", CouiIcons.Outlined.Info, enabled = !running),
    )
    val navItems = listOf(
        CouiNavigationItem("Android Shell", CouiIcons.Outlined.Keyboard),
        CouiNavigationItem("Linux", CouiIcons.Filled.Lab),
    )
    Column(
        modifier = Modifier.fillMaxWidth(),
    ) {
        FloatingToolbar(
            items = quickItems,
            onItemClick = { cmd -> onQuickCommand(cmd) },
            renderer = toolbarRenderer,
            visible = true,
        )
        NavigationBar(
            items = navItems,
            renderer = navRenderer,
            selectedIndex = if (useLinux) 1 else 0,
            showSelectionIndicator = true,
            onSelection = { idx -> onSelectMode(idx == 1) },
        )
    }
}

/**
 * Android 13 及以下（无 COUI 悬浮材质）或渲染器创建失败时的普通底栏兜底。
 */
@Composable
private fun LegacyTerminalBottomBars(
    useLinux: Boolean,
    onSelectMode: (Boolean) -> Unit,
    onQuickCommand: (String) -> Unit,
    running: Boolean,
) {
    val cs = CouiTheme.colorScheme
    val quickCommands = listOf(
        "ls /sdcard" to "列 /sdcard",
        "pwd" to "当前目录",
        "clear" to "清屏",
        "uname -a" to "系统信息",
        "date" to "当前时间",
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .background(cs.surface)
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            quickCommands.forEach { (cmd, label) ->
                Button(
                    text = label,
                    onClick = { onQuickCommand(cmd) },
                    enabled = !running,
                    style = CouiButtonStyle.Transparent,
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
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
