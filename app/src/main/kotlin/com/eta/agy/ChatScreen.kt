package com.eta.agy

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.speech.RecognizerIntent
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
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
    val view = LocalView.current
    SideEffect {
        val window = (view.context as? Activity)?.window ?: return@SideEffect
        val ctrl = WindowCompat.getInsetsController(window, view)
        ctrl.isAppearanceLightStatusBars = !dark
        ctrl.isAppearanceLightNavigationBars = !dark
    }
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
                                Box(
                                    Modifier
                                        .clip(CircleShape)
                                        .clickable { drawerOpen = true }
                                        .padding(8.dp),
                                ) {
                                    Icon(
                                        imageVector = CouiIcons.Outlined.ListFilter,
                                        contentDescription = "菜单",
                                        tint = cs.onSurface,
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                            },
                            actions = {
                                Text(
                                    text = s.model.removePrefix("gemini-4-"),
                                    kind = CouiTextKind.GroupFooter,
                                    color = cs.onSurfaceVariant,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(cs.card)
                                        .clickable { modelPicker = true }
                                        .padding(horizontal = 10.dp, vertical = 5.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Box(
                                    Modifier
                                        .clip(CircleShape)
                                        .clickable { onOpenSettings() }
                                        .padding(8.dp),
                                ) {
                                    Icon(
                                        imageVector = CouiIcons.Outlined.Setting,
                                        contentDescription = "设置",
                                        tint = cs.onSurface,
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                            },
                        )
                        Row(
                            Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = s.work.label,
                                kind = CouiTextKind.GroupFooter,
                                color = cs.accent,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(cs.accent.copy(alpha = 0.12f))
                                    .clickable { s.nextWorkspace() }
                                    .padding(horizontal = 8.dp, vertical = 3.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (s.autoApprove) "自动" else "审批",
                                kind = CouiTextKind.GroupFooter,
                                color = if (s.autoApprove) cs.onSurfaceVariant else cs.accent,
                                modifier = Modifier.clickable { s.autoApprove = !s.autoApprove },
                            )
                            if (s.quota.isNotEmpty()) {
                                Text(text = " · ", kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
                                Text(text = s.quota, kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
                            }
                            Spacer(Modifier.weight(1f))
                            val limit = s.contextLimit.coerceAtLeast(1)
                            val pct = ((s.contextUsed.toFloat() / limit.toFloat()).coerceIn(0f, 1f) * 100).toInt()
                            val warn = pct >= 75
                            Text(
                                text = if (warn && !s.running) "${pct}% · 压缩" else "${pct}%",
                                kind = CouiTextKind.GroupFooter,
                                color = if (warn) Color(0xFFE53935) else cs.onSurfaceVariant,
                                modifier = if (warn && !s.running) Modifier.clickable { s.compactCurrent() } else Modifier,
                            )
                        }
                        run {
                            val limit = s.contextLimit.coerceAtLeast(1)
                            val ratio = (s.contextUsed.toFloat() / limit.toFloat()).coerceIn(0f, 1f)
                            val barColor = if (ratio >= 0.75f) Color(0xFFE53935) else cs.accent
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(2.dp)
                                    .background(cs.outlineVariant.copy(alpha = 0.35f)),
                            ) {
                                if (ratio > 0f) {
                                    Box(
                                        Modifier
                                            .fillMaxWidth(ratio.coerceAtLeast(0.02f))
                                            .height(2.dp)
                                            .background(barColor),
                                    )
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
                        if (!s.running && input.text.isEmpty()) {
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
                    WelcomeEmptyState(
                        s = s,
                        modifier = Modifier.fillMaxSize().padding(padding),
                        onPickPrompt = { p -> s.send(p, emptyList()) },
                    )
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

            AnimatedVisibility(
                visible = drawerOpen,
                enter = fadeIn() + slideInHorizontally { -it / 2 },
                exit = fadeOut() + slideOutHorizontally { -it / 2 },
            ) {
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
private fun WelcomeEmptyState(s: AgySession, modifier: Modifier, onPickPrompt: (String) -> Unit) {
    val cs = CouiTheme.colorScheme
    val starters = listOf(
        "查今日耗电" to "请查一下本机今天的电量与耗电情况",
        "总结当前屏幕" to "请用 phone-ctl screen 查看当前手机屏幕并简要总结",
        "检查工程改动" to "查看当前工作区的 git 状态和最近改动",
        "帮我定个闹钟" to "帮我定一个 10 分钟后的闹钟，标签为提醒",
    )
    Column(
        modifier.padding(horizontal = 24.dp, vertical = 36.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text = "agy", kind = CouiTextKind.TopBar, color = cs.onSurface)
        Spacer(Modifier.height(6.dp))
        Text(
            text = if (!s.runtimeReady) "运行时缺失，请去右上角设置里下载运行时"
            else "${s.work.label} · ${s.acpState} · ${s.model.removePrefix("gemini-4-")}",
            kind = CouiTextKind.GroupFooter,
            color = cs.onSurfaceVariant,
        )
        Spacer(Modifier.height(24.dp))
        starters.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                pair.forEach { (title, prompt) ->
                    Column(
                        Modifier
                            .weight(1f)
                            .clip(CouiShape(16.dp, 3f))
                            .background(cs.card)
                            .clickable { onPickPrompt(prompt) }
                            .padding(horizontal = 14.dp, vertical = 14.dp),
                    ) {
                        Text(text = title, kind = CouiTextKind.ItemSummary, color = cs.onSurface)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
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
    if (turn.role == Role.User) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.End,
        ) {
            Column(
                Modifier
                    .widthIn(max = 310.dp)
                    .clip(RoundedCornerShape(topStart = 18.dp, topEnd = 6.dp, bottomStart = 18.dp, bottomEnd = 18.dp))
                    .background(cs.accent.copy(alpha = 0.16f))
                    .combinedClickable(onClick = {}, onLongClick = onCopy)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                if (turn.text.isNotEmpty()) {
                    Text(text = turn.text, kind = CouiTextKind.ItemTitle, color = cs.onSurface)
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
            }
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(text = turn.meta, kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "编辑重发",
                    kind = CouiTextKind.GroupFooter,
                    color = cs.accent,
                    modifier = Modifier.clickable { onEdit() },
                )
            }
        }
        return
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
        val dotAlpha = if (call.running) {
            rememberInfiniteTransition(label = "toolDot").animateFloat(
                initialValue = 0.3f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(tween(650), RepeatMode.Reverse),
                label = "alpha",
            ).value
        } else 1f
        val dotColor = when {
            call.failed -> Color(0xFFE53935)
            call.running -> cs.accent.copy(alpha = dotAlpha)
            else -> Color(0xFF4CAF50)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(dotColor))
            Spacer(Modifier.width(8.dp))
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
