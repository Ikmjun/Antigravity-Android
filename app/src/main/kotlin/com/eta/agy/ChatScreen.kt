package com.eta.agy

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.speech.RecognizerIntent
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import java.io.File
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itos.coui.button.Button
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.CouiSingleChoiceItem
import com.itos.coui.dialog.Dialog
import com.itos.coui.dialog.InputDialog
import com.itos.coui.dialog.SingleChoiceDialog
import com.itos.coui.icons.CouiIcons
import com.itos.coui.layout.Scaffold
import com.itos.coui.messageinput.CouiMessageInputAction
import com.itos.coui.messageinput.MessageInputBar
import com.itos.coui.shape.CouiShape
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme
import com.itos.coui.topappbar.TopAppBar

@Composable
fun AgyScreen(s: AgySession, onOpenSettings: () -> Unit) {
    val dark = s.resolveDarkTheme(isSystemInDarkTheme())
    CouiTheme(darkTheme = dark) {
        val cs = CouiTheme.colorScheme
        val ctx = LocalContext.current
        val clipboard = LocalClipboardManager.current
        val input = rememberTextFieldState()
        val listState = rememberLazyListState()
        val scope = rememberCoroutineScope()

        var drawerOpen by remember { mutableStateOf(false) }
        var modelPicker by remember { mutableStateOf(false) }
        var renameTarget by remember { mutableStateOf<Session?>(null) }
        var deleteTarget by remember { mutableStateOf<Session?>(null) }
        val attachments = remember { mutableStateListOf<Uri>() }
        var editTarget by remember { mutableStateOf<Pair<Int, String>?>(null) }
        var previewImage by remember { mutableStateOf<String?>(null) }
        var listening by remember { mutableStateOf(false) }
        var voiceTick by remember { mutableStateOf(0) }

        val isAtBottom by remember {
            derivedStateOf {
                val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                s.turns.isEmpty() || last >= (s.turns.lastIndex - 1).coerceAtLeast(0)
            }
        }

        fun copy(text: String) {
            clipboard.setText(AnnotatedString(text))
            Toast.makeText(ctx, "已复制", Toast.LENGTH_SHORT).show()
        }

        val voiceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
            val said = if (res.resultCode == Activity.RESULT_OK)
                res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull() else null
            if (!said.isNullOrBlank()) {
                val old = input.text.toString()
                input.edit { replace(0, length, if (old.isBlank()) said else old + said) }
            }
            if (listening) voiceTick++
        }

        LaunchedEffect(voiceTick) {
            if (voiceTick > 0 && listening) {
                runCatching {
                    voiceLauncher.launch(
                        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN"),
                    )
                }
            }
        }

        val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris: List<Uri> ->
            if (uris.isNotEmpty()) {
                attachments.addAll(uris)
            }
        }

        LaunchedEffect(s.turns.size, s.turns.lastOrNull()?.text, s.turns.lastOrNull()?.tools?.size) {
            if (s.turns.isNotEmpty() && isAtBottom) {
                listState.animateScrollToItem(s.turns.lastIndex)
            }
        }

        Box(
            Modifier
                .fillMaxSize()
                // 只在左边缘 24dp 起手的横滑接管，避免吃掉列表滚动
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (down.position.x > 24.dp.toPx()) return@awaitEachGesture
                        var dragged = 0f
                        var active = false
                        while (true) {
                            val ev = awaitPointerEvent()
                            val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                            if (!ch.pressed) break
                            val dx = ch.position.x - down.position.x
                            if (!active && dx > 40.dp.toPx()) active = true
                            if (active) {
                                dragged = dx
                                ch.consume()
                            }
                        }
                        if (active && dragged > size.width * 0.25f) drawerOpen = true
                    }
                },
        ) {
            Scaffold(
                topBar = {
                    Column {
                        TopAppBar(
                            title = { Text(text = "agy", kind = CouiTextKind.TopBar) },
                            navigationIcon = {
                                Text(
                                    text = "菜单",
                                    kind = CouiTextKind.ItemValue,
                                    color = cs.accent,
                                    modifier = Modifier.clickable { drawerOpen = true },
                                )
                            },
                            actions = {
                                Text(
                                    text = s.model.removePrefix("gemini-4-"),
                                    kind = CouiTextKind.ItemValue,
                                    color = cs.onSurfaceVariant,
                                    modifier = Modifier.clickable { modelPicker = true },
                                )
                                Spacer(Modifier.width(14.dp))
                                Text(
                                    text = "设置",
                                    kind = CouiTextKind.ItemValue,
                                    color = cs.accent,
                                    modifier = Modifier.clickable { onOpenSettings() },
                                )
                                Spacer(Modifier.width(16.dp))
                            },
                        )
                        Row(
                            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = s.work.label,
                                kind = CouiTextKind.GroupFooter,
                                color = cs.onSurfaceVariant,
                                modifier = Modifier.clickable { s.nextWorkspace() },
                            )
                            Text(text = "  ·  ", kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
                            Text(
                                text = if (s.autoApprove) "自动批准" else "逐个审批",
                                kind = CouiTextKind.GroupFooter,
                                color = if (s.autoApprove) cs.onSurfaceVariant else cs.accent,
                                modifier = Modifier.clickable { s.autoApprove = !s.autoApprove },
                            )
                            if (s.quota.isNotEmpty()) {
                                Text(text = "  ·  ", kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
                                Text(text = s.quota, kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
                            }
                            Text(text = "  ·  ", kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
                            Text(text = s.acpState, kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
                        }
                        run {
                            val limit = s.contextLimit.coerceAtLeast(1)
                            val ratio = (s.contextUsed.toFloat() / limit.toFloat()).coerceIn(0f, 1f)
                            val warn = ratio >= 0.75f
                            val barColor = if (warn) Color(0xFFE53935) else cs.accent
                            Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 6.dp)) {
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = "上下文 ${s.contextUsed / 1000}k / ${limit / 1000}k (${(ratio * 100).toInt()}%)",
                                        kind = CouiTextKind.GroupFooter,
                                        color = if (warn) barColor else cs.onSurfaceVariant,
                                    )
                                    Spacer(Modifier.weight(1f))
                                    if (warn && !s.running) {
                                        Text(
                                            text = "快满了 · 点此压缩",
                                            kind = CouiTextKind.GroupFooter,
                                            color = barColor,
                                            modifier = Modifier.clickable { s.compactCurrent() },
                                        )
                                    }
                                }
                                Spacer(Modifier.height(4.dp))
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(3.dp)
                                        .clip(RoundedCornerShape(2.dp))
                                        .background(cs.outlineVariant.copy(alpha = 0.5f)),
                                ) {
                                    if (ratio > 0f) {
                                        Box(
                                            Modifier
                                                .fillMaxWidth(ratio.coerceAtLeast(0.02f))
                                                .height(3.dp)
                                                .background(barColor),
                                        )
                                    }
                                }
                            }
                        }
                    }
                },
                bottomBar = {
                    Column {
                        s.pendingPerm?.let { perm -> PermissionCard(perm, s) }
                        if (attachments.isNotEmpty()) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                attachments.forEachIndexed { idx, uri ->
                                    PendingThumb(uri) { attachments.removeAt(idx) }
                                }
                            }
                        }
                        if (!s.running) {
                            QuickCommandBar(s) { cmd ->
                                if (cmd == "/compact") {
                                    s.compactCurrent()
                                } else {
                                    s.send(cmd, emptyList())
                                }
                            }
                        }
                        if (Build.VERSION.SDK_INT >= 34) {
                            MessageInputBar(
                                state = input,
                                onSubmit = { submit(s, input, attachments.toList()) { attachments.clear() } },
                                placeholder = when {
                                    s.running -> "正在跑，可以继续排队"
                                    attachments.isNotEmpty() -> "已附 ${attachments.size} 张图，点右侧发送"
                                    else -> "说点什么"
                                },
                                leadingAction = CouiMessageInputAction(
                                    icon = rememberVectorPainter(CouiIcons.Filled.Photo),
                                    contentDescription = "附图",
                                    onClick = { pickImage.launch("image/*") },
                                ),
                                trailingAction = CouiMessageInputAction(
                                    icon = rememberVectorPainter(CouiIcons.Filled.Microphone),
                                    contentDescription = "语音输入",
                                    onClick = {
                                        listening = !listening
                                        if (listening) {
                                            runCatching {
                                                voiceLauncher.launch(
                                                    Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                                                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                                        .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN"),
                                                )
                                            }
                                        }
                                    },
                                ),
                                primaryAction = if (s.running) {
                                    CouiMessageInputAction(
                                        icon = rememberVectorPainter(CouiIcons.Outlined.Close),
                                        contentDescription = "停止",
                                        onClick = { s.stop() },
                                    )
                                } else {
                                    CouiMessageInputAction(
                                        icon = rememberVectorPainter(CouiIcons.Outlined.Send),
                                        contentDescription = "发送",
                                        onClick = { submit(s, input, attachments.toList()) { attachments.clear() } },
                                    )
                                },
                            )
                        }
                    }
                },
            ) { padding ->
                if (s.turns.isEmpty()) {
                    Box(Modifier.fillMaxSize().padding(padding).padding(horizontal = 24.dp, vertical = 28.dp)) {
                        Text(
                            text = if (!s.runtimeReady)
                                "运行时缺失，去右上角「设置」里点「重新初始化运行时」。"
                            else
                                "当前工作区：${s.work.label}（${s.work.host}）\n通道：${s.acpState} · 权限：${if (s.autoApprove) "自动批准" else "逐个审批"}\n说点什么，它会跑命令、改文件，过程显示在这里。",
                            kind = CouiTextKind.ItemSummary,
                            color = cs.onSurfaceVariant,
                        )
                    }
                } else {
                    Box(Modifier.fillMaxSize().padding(padding)) {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(vertical = 12.dp),
                        ) {
                            itemsIndexed(s.turns) { i, turn ->
                                TurnRow(
                                    turn = turn,
                                    turnIndex = i,
                                    fontScale = s.fontScale,
                                    onCopy = { copy(turn.text) },
                                    onCopyBlock = { copy(it) },
                                    onToggleTool = { ti -> s.toggleTool(i, ti) },
                                    onEdit = { editTarget = i to turn.text },
                                    onImageClick = { previewImage = it },
                                    onExportArtifact = { path ->
                                        s.exportArtifact(path)
                                        Toast.makeText(ctx, "正在导出到 Download…", Toast.LENGTH_SHORT).show()
                                    },
                                    onRevert = {
                                        s.revertTurn(i)
                                        Toast.makeText(ctx, "正在撤销本次改动…", Toast.LENGTH_SHORT).show()
                                    },
                                    showRegenerate = i == s.turns.lastIndex &&
                                        turn.role == Role.Agent && !s.running && turn.text.isNotBlank(),
                                    onRegenerate = { s.regenerate() },
                                )
                            }
                        }
                        if (!isAtBottom) {
                            Text(
                                text = "↓ 回到底部",
                                kind = CouiTextKind.GroupFooter,
                                color = cs.onSurface,
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(16.dp)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(cs.card)
                                    .border(1.dp, cs.outlineVariant, RoundedCornerShape(18.dp))
                                    .clickable {
                                        scope.launch {
                                            if (s.turns.isNotEmpty()) listState.animateScrollToItem(s.turns.lastIndex)
                                        }
                                    }
                                    .padding(horizontal = 12.dp, vertical = 7.dp),
                            )
                        }
                    }
                }
            }

            val modelChoices = remember(s.models.toList(), s.model) {
                (if (s.models.isNotEmpty()) s.models.toList() else listOf(s.model))
                    .filter { it.isNotBlank() }
                    .distinct()
                    .map { CouiSingleChoiceItem(it, it) }
            }
            if (modelChoices.isNotEmpty()) {
                SingleChoiceDialog(
                    visible = modelPicker,
                    title = "选择模型",
                    items = modelChoices,
                    selectedValue = s.model,
                    onItemSelected = { id ->
                        s.pickModel(id)
                        modelPicker = false
                    },
                    onDismissRequest = { modelPicker = false },
                )
            }

            if (drawerOpen) {
                DrawerContent(
                    s = s,
                    onPick = { s.select(it.id); drawerOpen = false },
                    onDelete = { deleteTarget = it },
                    onRename = { renameTarget = it },
                    onFork = { target ->
                        if (target.id != s.currentId) s.select(target.id)
                        s.forkCurrent()
                        drawerOpen = false
                    },
                    onNew = { s.newSession(); drawerOpen = false },
                    onSettings = { drawerOpen = false; onOpenSettings() },
                    onClose = { drawerOpen = false },
                )
            }

            editTarget?.let { (idx, text) ->
                EditDialog(
                    initial = text,
                    onCancel = { editTarget = null },
                    onConfirm = { newText ->
                        s.editAndResend(idx, newText)
                        editTarget = null
                    },
                )
            }

            renameTarget?.let { target ->
                val renameState = rememberTextFieldState(target.title)
                InputDialog(
                    state = renameState,
                    onDismissRequest = { renameTarget = null },
                    title = "重命名会话",
                    placeholder = "输入新标题",
                    dismissAction = CouiDialogAction("取消", onClick = { renameTarget = null }),
                    confirmAction = CouiDialogAction(
                        text = "确定",
                        style = CouiButtonStyle.Primary,
                        onClick = {
                            val title = renameState.text.toString().trim()
                            if (title.isNotEmpty()) s.renameSession(target.id, title)
                            renameTarget = null
                        },
                    ),
                )
            }

            deleteTarget?.let { target ->
                Dialog(
                    onDismissRequest = { deleteTarget = null },
                    title = "删除会话",
                    message = "确定删除「${target.title.ifBlank { "无标题会话" }}」？删除后无法恢复。",
                    dismissAction = CouiDialogAction("取消", onClick = { deleteTarget = null }),
                    confirmAction = CouiDialogAction(
                        text = "删除",
                        style = CouiButtonStyle.Primary,
                        onClick = {
                            s.deleteSession(target.id)
                            deleteTarget = null
                        },
                    ),
                )
            }

            previewImage?.let { path ->
                ImagePreviewOverlay(path) { previewImage = null }
            }
        }
    }
}

@Composable
private fun PermissionCard(perm: PermRequest, s: AgySession) {
    val cs = CouiTheme.colorScheme
    val allow = perm.options.firstOrNull { it.first == "allow" }?.first ?: perm.options.firstOrNull()?.first
    val deny = perm.options.firstOrNull { it.first == "deny" }?.first ?: perm.options.lastOrNull()?.first
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .clip(CouiShape(18.dp, 3f))
            .background(cs.card)
            .border(1.dp, cs.accent, CouiShape(18.dp, 3f))
            .padding(14.dp),
    ) {
        Text(
            text = "需要批准 · " + perm.tool.ifEmpty { perm.title },
            kind = CouiTextKind.ItemTitle,
            color = cs.onSurface,
        )
        if (perm.title.isNotEmpty() && perm.title != perm.tool) {
            Text(text = perm.title, kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
        }
        Spacer(Modifier.height(8.dp))
        Row {
            Spacer(Modifier.weight(1f))
            Button(text = "拒绝", onClick = { deny?.let { s.approvePerm(it) } })
            Spacer(Modifier.width(10.dp))
            Button(text = "允许", onClick = { allow?.let { s.approvePerm(it) } }, style = CouiButtonStyle.Primary)
        }
    }
}

@Composable
private fun Thumb(path: String, onClick: () -> Unit) {
    val cs = CouiTheme.colorScheme
    val bmp = remember(path) { runCatching { android.graphics.BitmapFactory.decodeFile(path) }.getOrNull() } ?: return
    Image(
        bitmap = bmp.asImageBitmap(),
        contentDescription = null,
        modifier = Modifier
            .padding(top = 6.dp)
            .height(120.dp)
            .border(1.dp, cs.outlineVariant, RoundedCornerShape(10.dp))
            .clickable { onClick() },
    )
}

@Composable
private fun ImagePreviewOverlay(path: String, onClose: () -> Unit) {
    val bmp = remember(path) { runCatching { android.graphics.BitmapFactory.decodeFile(path) }.getOrNull() }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xE6000000))
            .clickable { onClose() },
    ) {
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().padding(16.dp),
            )
        }
        Text(
            text = "关闭",
            kind = CouiTextKind.ItemTitle,
            color = Color.White,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 42.dp, end = 20.dp)
                .clickable { onClose() },
        )
    }
}

@Composable
private fun EditDialog(initial: String, onCancel: () -> Unit, onConfirm: (String) -> Unit) {
    val cs = CouiTheme.colorScheme
    var value by remember { mutableStateOf(initial) }
    Dialog(
        onDismissRequest = onCancel,
        title = "编辑后重发",
        message = "将截断该条之后的历史消息并重新发送",
        dismissAction = CouiDialogAction("取消", onClick = onCancel),
        confirmAction = CouiDialogAction(
            text = "重发",
            style = CouiButtonStyle.Primary,
            onClick = { if (value.isNotBlank()) onConfirm(value.trim()) else onCancel() },
        ),
    ) {
        BasicTextField(
            value = value,
            onValueChange = { value = it },
            textStyle = TextStyle(fontSize = 15.sp, color = cs.onSurface),
            cursorBrush = SolidColor(cs.accent),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 6.dp)
                .height(110.dp)
                .background(cs.surface.copy(alpha = 0.65f), RoundedCornerShape(12.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp),
        )
    }
}

@Composable
private fun PendingThumb(uri: Uri, onRemove: () -> Unit) {
    val ctx = LocalContext.current
    val cs = CouiTheme.colorScheme
    val bmp = remember(uri) {
        runCatching {
            ctx.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it) }
        }.getOrNull()
    }
    Box(Modifier.size(56.dp)) {
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(10.dp))
                    .border(1.dp, cs.outlineVariant, RoundedCornerShape(10.dp)),
            )
        }
        Text(
            text = "×",
            kind = CouiTextKind.GroupFooter,
            color = Color.White,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xCC000000))
                .clickable { onRemove() }
                .padding(horizontal = 4.dp),
        )
    }
}

@Composable
private fun QuickCommandBar(s: AgySession, onRun: (String) -> Unit) {
    val cs = CouiTheme.colorScheme
    val presets = buildList {
        add("压缩上下文" to "/compact")
        add("总结当前屏幕" to "请用 phone-ctl screen 查看当前手机屏幕并简要总结")
        add("查今日耗电" to "请查一下本机今天的电量与耗电情况")
        s.savedFlows.take(4).forEach { (title, cmd) ->
            add(title to "请直接执行这条已录制的控机脚本：$cmd")
        }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        presets.forEach { (label, prompt) ->
            Text(
                text = label,
                kind = CouiTextKind.GroupFooter,
                color = cs.onSurfaceVariant,
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(cs.card)
                    .border(1.dp, cs.outlineVariant, RoundedCornerShape(14.dp))
                    .clickable { onRun(prompt) }
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            )
        }
    }
}

@Composable
private fun TurnRow(
    turn: Turn,
    turnIndex: Int,
    fontScale: Float,
    onCopy: () -> Unit,
    onCopyBlock: (String) -> Unit,
    onToggleTool: (Int) -> Unit,
    onEdit: () -> Unit,
    onImageClick: (String) -> Unit,
    onExportArtifact: (String) -> Unit,
    onRevert: () -> Unit,
    showRegenerate: Boolean,
    onRegenerate: () -> Unit,
) {
    val cs = CouiTheme.colorScheme
    var thoughtExpanded by remember(turnIndex) { mutableStateOf(false) }
    val metaColor = when {
        turn.failed || turn.running -> cs.accent
        else -> cs.onSurfaceVariant
    }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .combinedClickable(onClick = {}, onLongClick = onCopy),
    ) {
        Row {
            Text(text = turn.meta, kind = CouiTextKind.GroupFooter, color = metaColor)
            if (turn.thought > 0) {
                Spacer(Modifier.width(8.dp))
                Text(text = "思考 ${turn.thought}", kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
            }
        }

        if (turn.thoughtText.isNotBlank()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .clip(CouiShape(12.dp, 3f))
                    .background(cs.card.copy(alpha = 0.7f))
                    .clickable { thoughtExpanded = !thoughtExpanded }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Text(
                    text = if (thoughtExpanded) "思考过程（点击收起）" else "思考过程（点击展开）",
                    kind = CouiTextKind.GroupFooter,
                    color = cs.onSurfaceVariant,
                )
                if (thoughtExpanded) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = turn.thoughtText,
                        kind = CouiTextKind.GroupFooter,
                        color = cs.onSurfaceVariant,
                    )
                }
            }
        }

        turn.tools.forEachIndexed { ti, call -> ToolCard(call, onImageClick, onCopyBlock) { onToggleTool(ti) } }

        if (turn.text.isNotEmpty()) {
            if (turn.role == Role.Agent) {
                MarkdownBody(
                    text = turn.text,
                    color = cs.onSurface,
                    muted = cs.onSurfaceVariant,
                    accent = cs.accent,
                    fontScale = fontScale,
                    onCopy = onCopyBlock,
                )
            } else {
                Text(text = turn.text, kind = CouiTextKind.ItemTitle, color = cs.onSurfaceVariant)
            }
        }

        val allImages = if (turn.imagePaths.isNotEmpty()) turn.imagePaths else listOfNotNull(turn.imagePath)
        if (allImages.isNotEmpty()) {
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                allImages.forEach { path -> Thumb(path) { onImageClick(path) } }
            }
        }

        if (turn.artifacts.isNotEmpty() && !turn.running) {
            Spacer(Modifier.height(6.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(CouiShape(14.dp, 3f))
                    .background(cs.card)
                    .border(1.dp, cs.outlineVariant, CouiShape(14.dp, 3f))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Text(
                    text = "本轮产物（${turn.artifacts.size}）",
                    kind = CouiTextKind.ItemSummary,
                    color = cs.onSurface,
                )
                Spacer(Modifier.height(4.dp))
                turn.artifacts.take(6).forEach { path ->
                    val name = File(path).name
                    val isImg = name.endsWith(".png", true) || name.endsWith(".jpg", true) || name.endsWith(".jpeg", true) || name.endsWith(".webp", true)
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = name,
                            kind = CouiTextKind.GroupFooter,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        if (isImg) {
                            Text(
                                text = "预览",
                                kind = CouiTextKind.GroupFooter,
                                color = cs.accent,
                                modifier = Modifier.clickable { onImageClick(path) },
                            )
                            Spacer(Modifier.width(10.dp))
                        }
                        Text(
                            text = "导出",
                            kind = CouiTextKind.GroupFooter,
                            color = cs.accent,
                            modifier = Modifier.clickable { onExportArtifact(path) },
                        )
                    }
                }
            }
        }

        if (turn.changedFiles.isNotEmpty() && !turn.running) {
            Spacer(Modifier.height(8.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(CouiShape(14.dp, 3f))
                    .background(cs.card)
                    .border(1.dp, cs.outlineVariant, CouiShape(14.dp, 3f))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = if (turn.reverted) "已撤销本次改动（${turn.changedFiles.size} 个文件）"
                        else "本次改动 ${turn.changedFiles.size} 个文件",
                        kind = CouiTextKind.ItemSummary,
                        color = cs.onSurface,
                    )
                    Spacer(Modifier.weight(1f))
                    if (!turn.reverted && turn.snapshotRef.isNotEmpty()) {
                        Text(
                            text = "撤销这次",
                            kind = CouiTextKind.ItemValue,
                            color = cs.accent,
                            modifier = Modifier.clickable { onRevert() },
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                val shown = turn.changedFiles.take(5)
                Text(
                    text = shown.joinToString("\n") +
                        if (turn.changedFiles.size > 5) "\n… 等共 ${turn.changedFiles.size} 个文件" else "",
                    kind = CouiTextKind.GroupFooter,
                    color = cs.onSurfaceVariant,
                )
            }
        }

        if (turn.role == Role.User) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = "编辑重发",
                kind = CouiTextKind.GroupFooter,
                color = cs.accent,
                modifier = Modifier.clickable { onEdit() },
            )
        }

        if (showRegenerate) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = "重新生成",
                kind = CouiTextKind.GroupFooter,
                color = cs.accent,
                modifier = Modifier.clickable { onRegenerate() },
            )
        }
    }
}

/** 工具调用卡片：名字 + 参数摘要 + 输出（超过 4 行折叠），失败时边框变强调色。 */
@Composable
private fun ToolCard(call: ToolCall, onImageClick: (String) -> Unit, onCopy: (String) -> Unit, onToggle: () -> Unit) {
    val cs = CouiTheme.colorScheme
    val expanded = call.expanded
    val status = when {
        call.running -> "运行中"
        call.failed -> "失败"
        else -> "完成"
    }
    val edge = when {
        call.failed -> cs.accent
        call.running -> cs.accent.copy(alpha = 0.6f)
        else -> cs.outlineVariant
    }

    Column(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .clip(CouiShape(16.dp, 3f))
            .background(cs.card)
            .border(1.dp, edge, CouiShape(16.dp, 3f))
            .clickable { onToggle() }
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(text = call.name, kind = CouiTextKind.ItemValue, color = cs.onSurface)
            Spacer(Modifier.width(8.dp))
            Text(
                text = status,
                kind = CouiTextKind.GroupFooter,
                color = if (call.failed || call.running) cs.accent else cs.onSurfaceVariant,
            )
            Spacer(Modifier.weight(1f))
            if (call.detail.isNotEmpty()) {
                Text(
                    text = "复制命令",
                    kind = CouiTextKind.GroupFooter,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.clickable { onCopy(call.detail) },
                )
            }
            if (call.output.isNotBlank()) {
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "复制输出",
                    kind = CouiTextKind.GroupFooter,
                    color = cs.accent,
                    modifier = Modifier.clickable { onCopy(call.output) },
                )
            }
        }
        if (call.detail.isNotEmpty()) {
            Text(text = call.detail, kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
        }
        if (call.imagePath != null) {
            Thumb(call.imagePath) { onImageClick(call.imagePath) }
        }
        if (call.output.isNotBlank()) {
            val lines = call.output.trim().lines()
            val shown = if (expanded) lines else lines.take(4)
            Text(text = shown.joinToString("\n"), kind = CouiTextKind.GroupFooter, color = cs.onSurface)
            if (lines.size > 4) {
                Text(
                    text = if (expanded) "收起" else "展开 ${lines.size} 行",
                    kind = CouiTextKind.GroupFooter,
                    color = cs.accent,
                )
            }
        }
    }
}

private fun submit(s: AgySession, state: TextFieldState, attachments: List<Uri>, onSent: () -> Unit) {
    val text = state.text.toString().trim()
    if (text.isEmpty() && attachments.isEmpty()) return
    s.send(text, attachments)
    state.clearText()
    onSent()
}
