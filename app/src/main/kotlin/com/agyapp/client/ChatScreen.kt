package com.agyapp.client

import android.app.Activity
import android.content.Intent
import android.graphics.SurfaceTexture
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.speech.RecognizerIntent
import android.view.Surface
import android.view.TextureView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import kotlinx.coroutines.delay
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.runtime.produceState
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.math.hypot
import com.itos.coui.backdrop.couiBackdrop
import com.itos.coui.backdrop.drawCouiBackdrop
import com.itos.coui.backdrop.rememberCouiBackdrop
import com.itos.coui.button.Button
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.CouiDialogDefaults
import com.itos.coui.dialog.CouiSingleChoiceItem
import com.itos.coui.dialog.Dialog
import com.itos.coui.dialog.InputDialog
import com.itos.coui.dialog.SingleChoiceDialog
import com.itos.coui.menu.CouiMenuItem
import com.itos.coui.menu.Menu
import com.itos.coui.menu.rememberCouiWindowBackdrop
import com.itos.coui.sheet.BottomSheet
import com.itos.coui.sheet.CouiSheetButton
import com.itos.coui.sheet.CouiSheetDefaults
import com.itos.coui.floatingactionbutton.Fab
import com.itos.coui.icons.CouiIcons
import com.itos.coui.layout.Scaffold
import com.itos.coui.messageinput.CouiMessageInputAction
import com.itos.coui.messageinput.MessageInputBar
import com.itos.coui.scroll.rememberCouiOverscrollEffect
import com.itos.coui.shape.CouiShape
import com.itos.coui.sheet.BottomSheet
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme
import com.itos.coui.topappbar.TopAppBar
import com.itos.coui.topappbar.CouiTopAppBarDefaults
import com.itos.coui.topappbar.TopAppBarButton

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
        val chatBackdrop = rememberCouiBackdrop()

        var drawerOpen by remember { mutableStateOf(false) }
        var subPage by remember { mutableStateOf<String?>(null) }
        var showTopMenu by remember { mutableStateOf(false) }
        val modelPickerState = remember { mutableStateOf(false) }
        var modelPicker by modelPickerState
        var renameTarget by remember { mutableStateOf<Session?>(null) }
        var deleteTarget by remember { mutableStateOf<Session?>(null) }
        val attachments = remember { mutableStateListOf<Uri>() }
        var editTarget by remember { mutableStateOf<Pair<Int, String>?>(null) }
        var previewImage by remember { mutableStateOf<String?>(null) }
        var diffPreview by remember { mutableStateOf<String?>(null) }
        var showContextSheet by remember { mutableStateOf(false) }
        var showAttachMenu by remember { mutableStateOf(false) }
        var showVdispCard by remember { mutableStateOf(false) }
        LaunchedEffect(s.vdispShowEvent) {
            if (s.vdispShowEvent > 0) showVdispCard = true
        }
        var showPersonaSheet by remember { mutableStateOf(false) }
        var confirmCompact by remember { mutableStateOf(false) }
        var cameraOutputUri by remember { mutableStateOf<Uri?>(null) }
        var listening by remember { mutableStateOf(false) }
        var voiceTick by remember { mutableStateOf(0) }
        var toastMsg by remember { mutableStateOf<String?>(null) }
        val promptTemplates = remember { PromptTemplateStore.load(ctx) }

        LaunchedEffect(s.currentId) {
            val sid = s.currentId ?: return@LaunchedEffect
            val saved = AppPrefs.loadDraft(ctx, sid)
            if (saved != input.text.toString()) {
                input.edit { replace(0, length, saved) }
            }
        }
        LaunchedEffect(s.currentId) {
            val sid = s.currentId ?: return@LaunchedEffect
            snapshotFlow { input.text.toString() }.collectLatest { draft ->
                delay(300)
                withContext(Dispatchers.IO) {
                    AppPrefs.saveDraft(ctx, sid, draft)
                }
            }
        }

        LaunchedEffect(toastMsg) {
            if (toastMsg != null) {
                delay(2000)
                toastMsg = null
            }
        }

        fun showToast(msg: String) {
            toastMsg = msg
        }

        val isAtBottom by remember {
            derivedStateOf {
                val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
                s.turns.isEmpty() || last >= (s.turns.lastIndex - 1).coerceAtLeast(0)
            }
        }

        fun copy(text: String) {
            clipboard.setText(AnnotatedString(text))
            showToast("已复制")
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

        val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
            val u = cameraOutputUri
            if (ok && u != null) attachments.add(u)
        }

        LaunchedEffect(listState) {
            snapshotFlow {
                val last = s.turns.lastOrNull()
                Triple(s.turns.size, last?.text?.length ?: 0, last?.tools?.size ?: 0)
            }.collect { (size, _, _) ->
                if (size > 0 && isAtBottom) {
                    listState.scrollToItem(size - 1)
                }
            }
        }

        when (subPage) {
            "terminal" -> {
                TerminalScreen(onBack = { subPage = null })
                return@CouiTheme
            }
            "browser" -> {
                BrowserScreen(onBack = { subPage = null })
                return@CouiTheme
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
                modifier = Modifier
                    .imePadding()
                    .pointerInput(drawerOpen) {
                        if (drawerOpen) return@pointerInput
                        var accX = 0f
                        detectHorizontalDragGestures(
                            onDragStart = { accX = 0f },
                            onDragEnd = { accX = 0f },
                            onDragCancel = { accX = 0f },
                        ) { _, dragAmount ->
                            if (dragAmount > 0f) {
                                accX += dragAmount
                                if (accX > 90f) {
                                    drawerOpen = true
                                    accX = 0f
                                }
                            } else {
                                accX = 0f
                            }
                        }
                    },
                topBar = {
                    val currentTitle = s.sessions
                        .firstOrNull { it.id == s.currentId }
                        ?.title
                        ?.ifBlank { "新对话" }
                        ?: "新对话"
                    TopAppBar(
                        colors = CouiTopAppBarDefaults.colors(
                            backgroundColor = cs.background,
                            dark = dark,
                        ),
                        title = {
                            Text(
                                text = currentTitle,
                                kind = CouiTextKind.TopBar,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.clickable { drawerOpen = true },
                            )
                        },
                        navigationIcon = {
                            if (Build.VERSION.SDK_INT >= 34) {
                                TopAppBarButton(onClick = { drawerOpen = true }) {
                                    Icon(
                                        imageVector = CouiIcons.Outlined.ListFilter,
                                        contentDescription = "会话抽屉",
                                        tint = cs.onSurface,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            } else {
                                Box(
                                    Modifier
                                        .clip(CircleShape)
                                        .clickable { drawerOpen = true }
                                        .padding(8.dp),
                                ) {
                                    Icon(
                                        imageVector = CouiIcons.Outlined.ListFilter,
                                        contentDescription = "会话抽屉",
                                        tint = cs.onSurface,
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                            }
                        },
                        actions = {
                            Box {
                                if (Build.VERSION.SDK_INT >= 34) {
                                    TopAppBarButton(onClick = { showTopMenu = true }) {
                                        Icon(
                                            imageVector = CouiIcons.Outlined.More,
                                            contentDescription = "更多",
                                            tint = cs.onSurface,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                } else {
                                    Box(
                                        Modifier
                                            .clip(CircleShape)
                                            .clickable { showTopMenu = true }
                                            .padding(8.dp),
                                    ) {
                                        Icon(
                                            imageVector = CouiIcons.Outlined.More,
                                            contentDescription = "更多",
                                            tint = cs.onSurface,
                                            modifier = Modifier.size(22.dp),
                                        )
                                    }
                                }
                                Menu(
                                    expanded = showTopMenu,
                                    onDismissRequest = { showTopMenu = false },
                                    items = listOf(
                                        CouiMenuItem({ s.newSession() }, "新建对话"),
                                        CouiMenuItem({ subPage = "terminal" }, "打开终端"),
                                        CouiMenuItem({ subPage = "browser" }, "打开浏览器"),
                                    ),
                                    onItemClick = {
                                        showTopMenu = false
                                        it.value()
                                    },
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                        },
                    )
                },
                bottomBar = {
                    Box(Modifier.fillMaxWidth()) {
                        Box(
                            Modifier
                                .matchParentSize()
                                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                                .drawWithContent {
                                    drawContent()
                                    drawRect(
                                        brush = Brush.verticalGradient(
                                            0f to Color.Transparent,
                                            0.38f to Color.Black.copy(alpha = 0.88f),
                                            1f to Color.Black,
                                        ),
                                        blendMode = BlendMode.DstIn,
                                    )
                                }
                                .drawCouiBackdrop(
                                    backdrop = chatBackdrop,
                                    shape = { RectangleShape },
                                    effects = { blur(26.dp.toPx()) },
                                    onDrawSurface = {
                                        drawRect(
                                            brush = Brush.verticalGradient(
                                                0f to Color.Transparent,
                                                0.45f to cs.background.copy(alpha = 0.48f),
                                                1f to cs.background.copy(alpha = 0.85f),
                                            ),
                                        )
                                    },
                                ),
                        )
                        Column(
                            Modifier.fillMaxWidth(),
                        ) {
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
                        val (modelFamilyLabel, _) = remember(s.model) {
                            splitModelFamilyAndTier(s.model)
                        }
                        val hasInput = input.text.isNotBlank() || attachments.isNotEmpty()
                        val errColor = MaterialTheme.colorScheme.error
                        val slashQuery = input.text.toString()
                        val matchedTemplates = remember(slashQuery, promptTemplates) {
                            if (slashQuery.startsWith("/") && !slashQuery.contains("\n")) {
                                val key = slashQuery.removePrefix("/").trim()
                                promptTemplates.filter {
                                    key.isEmpty() || it.trigger.contains(key, true) || it.title.contains(key, true)
                                }.take(4)
                            } else {
                                emptyList()
                            }
                        }
                        if (matchedTemplates.isNotEmpty()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp)
                                    .padding(bottom = 6.dp)
                                    .clip(CouiShape(14.dp, 3f))
                                    .background(cs.card)
                                    .padding(vertical = 4.dp),
                            ) {
                                matchedTemplates.forEach { tpl ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                input.edit { replace(0, length, tpl.content) }
                                            }
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = "/${tpl.trigger}",
                                            kind = CouiTextKind.GroupFooter,
                                            color = cs.accent,
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = tpl.title,
                                            kind = CouiTextKind.ItemSummary,
                                            color = cs.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                        val composerShape = CouiShape(24.dp, 3f)
                        Column(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                                .clip(composerShape)
                                .background(cs.surface)
                                .background(cs.card)
                                .border(0.5.dp, cs.outlineVariant.copy(alpha = 0.45f), composerShape)
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                        ) {
                            BasicTextField(
                                state = input,
                                lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 1, maxHeightInLines = 6),
                                textStyle = TextStyle(
                                    fontSize = 16.sp,
                                    lineHeight = 23.sp,
                                    color = cs.onSurface,
                                ),
                                cursorBrush = SolidColor(cs.accent),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 2.dp, vertical = 2.dp),
                                decorator = { inner ->
                                    Box(Modifier.fillMaxWidth()) {
                                        if (input.text.isEmpty()) {
                                            androidx.compose.material3.Text(
                                                text = when {
                                                    s.running -> "正在跑，可排队..."
                                                    attachments.isNotEmpty() -> "已附 ${attachments.size} 图..."
                                                    else -> "输入指令或问题..."
                                                },
                                                color = cs.onSurfaceVariant.copy(alpha = 0.7f),
                                                fontSize = 16.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        inner()
                                    }
                                },
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(36.dp)
                                        .pressBounce { showAttachMenu = true }
                                        .clip(CircleShape)
                                        .background(cs.surface.copy(alpha = 0.85f)),
                                ) {
                                    Icon(
                                        imageVector = CouiIcons.Outlined.Add,
                                        contentDescription = "添加附件",
                                        tint = cs.onSurface,
                                        modifier = Modifier.size(19.dp),
                                    )
                                    Menu(
                                        expanded = showAttachMenu,
                                        onDismissRequest = { showAttachMenu = false },
                                        items = listOf(
                                            CouiMenuItem("image", "添加图片"),
                                            CouiMenuItem("file", "添加文件"),
                                        ),
                                        onItemClick = { clicked ->
                                            showAttachMenu = false
                                            when (clicked.value) {
                                                "image" -> pickImage.launch("image/*")
                                                "file" -> pickImage.launch("*/*")
                                            }
                                        },
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    modifier = Modifier
                                        .height(36.dp)
                                        .pressBounce { modelPicker = true }
                                        .clip(CouiShape(18.dp, 3f))
                                        .background(cs.surface.copy(alpha = 0.85f))
                                        .padding(horizontal = 12.dp),
                                ) {
                                    Text(
                                        text = modelFamilyLabel,
                                        kind = CouiTextKind.ItemValue,
                                        color = cs.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.widthIn(max = 156.dp),
                                    )
                                    Icon(
                                        imageVector = CouiIcons.Outlined.Next,
                                        contentDescription = "选择模型",
                                        tint = cs.onSurfaceVariant,
                                        modifier = Modifier.size(13.dp),
                                    )
                                }
                                Spacer(Modifier.weight(1f))
                                val limit = s.contextLimit.coerceAtLeast(1)
                                val ratio = (s.contextUsed.toFloat() / limit.toFloat()).coerceIn(0f, 1f)
                                val pct = (ratio * 100).toInt()
                                val warn = ratio >= 0.78f
                                val ringColor = if (warn) errColor else cs.accent
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(32.dp)
                                        .pressBounce { showContextSheet = true },
                                ) {
                                    Canvas(Modifier.size(26.dp)) {
                                        val stroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                                        drawArc(
                                            color = cs.outlineVariant.copy(alpha = 0.35f),
                                            startAngle = 0f,
                                            sweepAngle = 360f,
                                            useCenter = false,
                                            style = stroke,
                                        )
                                        if (ratio > 0f) {
                                            drawArc(
                                                color = ringColor,
                                                startAngle = -90f,
                                                sweepAngle = (ratio * 360f).coerceAtLeast(10f),
                                                useCenter = false,
                                                style = stroke,
                                            )
                                        }
                                    }
                                    androidx.compose.material3.Text(
                                        text = "$pct",
                                        color = if (warn) errColor else cs.onSurfaceVariant,
                                        fontSize = 10.sp,
                                        maxLines = 1,
                                    )
                                }
                                val actionMode = when {
                                    s.running -> 2
                                    hasInput -> 1
                                    else -> 0
                                }
                                val actionBg by animateColorAsState(
                                    targetValue = when (actionMode) {
                                        2 -> errColor
                                        1 -> cs.accent
                                        else -> cs.surface.copy(alpha = 0.85f)
                                    },
                                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                                    label = "sendBtnBg",
                                )
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(36.dp)
                                        .pressBounce {
                                            when (actionMode) {
                                                2 -> s.stop()
                                                1 -> submit(s, input, attachments.toList()) { attachments.clear() }
                                                else -> Unit
                                            }
                                        }
                                        .clip(CircleShape)
                                        .background(actionBg),
                                ) {
                                    AnimatedContent(
                                        targetState = actionMode,
                                        transitionSpec = {
                                            (fadeIn(tween(150)) + scaleIn(initialScale = 0.72f, animationSpec = spring(stiffness = Spring.StiffnessMedium))) togetherWith
                                                (fadeOut(tween(120)) + scaleOut(targetScale = 0.72f))
                                        },
                                        label = "sendBtnMorph",
                                    ) { mode ->
                                        when (mode) {
                                            2 -> Box(
                                                Modifier
                                                    .size(12.dp)
                                                    .clip(RoundedCornerShape(3.dp))
                                                    .background(Color.White),
                                            )
                                            1 -> Icon(
                                                imageVector = CouiIcons.Outlined.Send,
                                                contentDescription = "发送",
                                                tint = Color.White,
                                                modifier = Modifier.size(18.dp),
                                            )
                                            else -> Icon(
                                                imageVector = CouiIcons.Outlined.Send,
                                                contentDescription = "发送",
                                                tint = cs.onSurfaceVariant.copy(alpha = 0.45f),
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        }
                    }
                },
            ) { padding ->
                if (s.turns.isEmpty()) {
                    WelcomeEmptyState(
                        s = s,
                        modifier = Modifier
                            .fillMaxSize()
                            .couiBackdrop(chatBackdrop)
                            .padding(padding),
                        onPickPrompt = { p -> s.send(p, emptyList()) },
                    )
                } else {
                    val overscroll = rememberCouiOverscrollEffect()
                    Box(Modifier.fillMaxSize().couiBackdrop(chatBackdrop)) {
                        LazyColumn(
                            state = listState,
                            overscrollEffect = overscroll,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(
                                top = padding.calculateTopPadding() + 12.dp,
                                bottom = padding.calculateBottomPadding() + 12.dp,
                            ),
                        ) {
                            itemsIndexed(
                                items = s.turns,
                                key = { i, turn -> "${i}_${turn.role}" },
                                contentType = { _, turn -> turn.role },
                            ) { i, turn ->
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .animateItem(
                                            fadeInSpec = spring(stiffness = Spring.StiffnessMediumLow),
                                            placementSpec = null,
                                            fadeOutSpec = null,
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Box(Modifier.fillMaxWidth().widthIn(max = 720.dp)) {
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
                                                showToast("正在导出到 Download…")
                                            },
                                            onRevert = {
                                                s.revertTurn(i)
                                                showToast("正在撤销本次改动…")
                                            },
                                            onViewDiff = {
                                                diffPreview = "正在读取 Diff…"
                                                s.loadTurnDiff(i) { diffPreview = it.ifBlank { "无 Diff 内容" } }
                                            },
                                            showRegenerate = i == s.turns.lastIndex &&
                                                turn.role == Role.Agent && !s.running && turn.text.isNotBlank(),
                                            onRegenerate = { s.regenerate() },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            ModelPickerSheet(
                visible = modelPickerState,
                models = (if (s.models.isNotEmpty()) s.models.toList() else listOf(s.model))
                    .filter { it.isNotBlank() }
                    .distinct(),
                selectedModel = s.model,
                onSelect = { id ->
                    s.pickModel(id)
                    modelPicker = false
                },
            )

            DrawerOverlay(
                drawerOpen = drawerOpen,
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

            if (showPersonaSheet) {
                SingleChoiceDialog(
                    visible = true,
                    title = "切换角色预设",
                    items = s.personas.map { CouiSingleChoiceItem(it.id, it.name) },
                    selectedValue = s.activePersonaId,
                    onItemSelected = { id ->
                        s.selectPersona(id)
                        val p = s.personas.firstOrNull { it.id == id }
                        if (p != null) {
                            showToast("已切换到 ${p.name}，新会话生效")
                        }
                        showPersonaSheet = false
                    },
                    onDismissRequest = { showPersonaSheet = false },
                )
            }

            if (confirmCompact) {
                Dialog(
                    onDismissRequest = { confirmCompact = false },
                    title = "压缩上下文",
                    message = "确定压缩当前会话上下文？早期详细记录将被摘要折叠以释放空间。",
                    dismissAction = CouiDialogAction("取消", onClick = { confirmCompact = false }),
                    confirmAction = CouiDialogAction(
                        text = "确定压缩",
                        style = CouiButtonStyle.Primary,
                        onClick = {
                            confirmCompact = false
                            if (!s.running) s.compactCurrent()
                        },
                    ),
                )
            }

            AnimatedVisibility(
                visible = showVdispCard && s.virtualDisplayMode && s.virtualDisplayId > 0,
                enter = fadeIn(spring(stiffness = Spring.StiffnessMediumLow)) +
                    scaleIn(initialScale = 0.90f, animationSpec = spring(Spring.DampingRatioLowBouncy, Spring.StiffnessMediumLow)),
                exit = fadeOut(spring(stiffness = Spring.StiffnessMedium)) +
                    scaleOut(targetScale = 0.92f, animationSpec = spring(stiffness = Spring.StiffnessMedium)),
            ) {
                VirtualDisplayOverlayCard(
                    s = s,
                    onDismiss = { showVdispCard = false },
                )
            }

            if (showContextSheet) {
                val limit = s.contextLimit.coerceAtLeast(1)
                val usedK = s.contextUsed / 1000
                val limitK = limit / 1000
                val pct = ((s.contextUsed.toFloat() / limit.toFloat()).coerceIn(0f, 1f) * 100).toInt()
                val (fam, tier) = splitModelFamilyAndTier(s.model)
                Dialog(
                    onDismissRequest = { showContextSheet = false },
                    title = "上下文与会话统计",
                    dismissAction = CouiDialogAction("关闭", onClick = { showContextSheet = false }),
                    confirmAction = CouiDialogAction(
                        text = "一键压缩上下文",
                        style = CouiButtonStyle.Primary,
                        onClick = {
                            showContextSheet = false
                            s.send("/compact", emptyList())
                        },
                    ),
                ) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(text = "Token 用量", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant)
                            Text(text = "${usedK}k / ${limitK}k（$pct%）", kind = CouiTextKind.ItemValue, color = cs.onSurface)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(text = "当前模型", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant)
                            Text(text = if (tier.isNotBlank()) "$fam · $tier" else fam, kind = CouiTextKind.ItemValue, color = cs.onSurface)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(text = "工作区", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant)
                            Text(text = s.work.label, kind = CouiTextKind.ItemValue, color = cs.onSurface)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(text = "消息轮数", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant)
                            Text(text = "${s.turns.size} 条（${s.turns.size / 2} 轮）", kind = CouiTextKind.ItemValue, color = cs.onSurface)
                        }
                    }
                }
            }

            previewImage?.let { path ->
                ImagePreviewOverlay(path) { previewImage = null }
            }

            diffPreview?.let { diffText ->
                Dialog(
                    onDismissRequest = { diffPreview = null },
                    title = "文件改动 Diff",
                    confirmAction = CouiDialogAction("关闭", style = CouiButtonStyle.Primary, onClick = { diffPreview = null }),
                ) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 360.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp, vertical = 8.dp),
                    ) {
                        androidx.compose.material3.Text(
                            text = diffText.take(6000),
                            color = cs.onSurface,
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                        )
                    }
                }
            }

            TopToastCapsule(
                message = toastMsg,
                modifier = Modifier.align(Alignment.TopCenter),
            )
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

private val thumbCache = object : LruCache<String, Bitmap>(24) {}

@Composable
private fun Thumb(path: String, onClick: () -> Unit) {
    val cs = CouiTheme.colorScheme
    val cached = remember(path) { thumbCache.get(path) }
    val bmp by produceState(initialValue = cached, key1 = path) {
        if (value == null) {
            val decoded = withContext(Dispatchers.IO) { decodeSampledBitmap(path, 480) }
            if (decoded != null) thumbCache.put(path, decoded)
            value = decoded
        }
    }
    val img = bmp ?: return
    Image(
        bitmap = img.asImageBitmap(),
        contentDescription = null,
        modifier = Modifier
            .padding(top = 6.dp)
            .height(120.dp)
            .clip(CouiShape(10.dp, 3f))
            .clickable { onClick() },
    )
}

private fun decodeSampledBitmap(path: String, maxDim: Int): android.graphics.Bitmap? = runCatching {
    val opts = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    android.graphics.BitmapFactory.decodeFile(path, opts)
    var sample = 1
    while (opts.outWidth / sample > maxDim || opts.outHeight / sample > maxDim) sample *= 2
    android.graphics.BitmapFactory.decodeFile(path, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
}.getOrNull()

@Composable
private fun ImagePreviewOverlay(path: String, onClose: () -> Unit) {
    val bmp = remember(path) { runCatching { android.graphics.BitmapFactory.decodeFile(path) }.getOrNull() }
    var scale by remember(path) { mutableStateOf(1f) }
    var offset by remember(path) { mutableStateOf(Offset.Zero) }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xEB000000))
            .pointerInput(path) {
                detectTapGestures(
                    onDoubleTap = {
                        if (scale > 1.2f) {
                            scale = 1f
                            offset = Offset.Zero
                        } else {
                            scale = 2.5f
                        }
                    },
                )
            }
            .pointerInput(path) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val nextScale = (scale * zoom).coerceIn(1f, 4f)
                    scale = nextScale
                    offset = if (nextScale <= 1.01f) {
                        Offset.Zero
                    } else {
                        val maxX = size.width * (nextScale - 1f) * 0.5f
                        val maxY = size.height * (nextScale - 1f) * 0.5f
                        Offset(
                            x = (offset.x + pan.x).coerceIn(-maxX, maxX),
                            y = (offset.y + pan.y).coerceIn(-maxY, maxY),
                        )
                    }
                }
            },
    ) {
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp)
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offset.x
                        translationY = offset.y
                    },
            )
        }
        Row(
            Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(top = 42.dp, start = 16.dp, end = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "${(scale * 100).toInt()}%" + if (scale > 1.05f) " · 复位" else "",
                kind = CouiTextKind.GroupFooter,
                color = Color.White,
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0x73000000))
                    .border(0.8.dp, Color(0x33FFFFFF), RoundedCornerShape(16.dp))
                    .clickable(enabled = scale > 1.05f) {
                        scale = 1f
                        offset = Offset.Zero
                    }
                    .padding(horizontal = 12.dp, vertical = 6.dp),
            )
            Text(
                text = "✕ 关闭",
                kind = CouiTextKind.ItemSummary,
                color = Color.White,
                modifier = Modifier
                    .pressBounce { onClose() }
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0x73000000))
                    .border(0.8.dp, Color(0x33FFFFFF), RoundedCornerShape(16.dp))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun AgentChatQueueStrip(onStop: () -> Unit) {
    val errContainer = MaterialTheme.colorScheme.errorContainer
    val onErrContainer = MaterialTheme.colorScheme.onErrorContainer
    val errColor = MaterialTheme.colorScheme.error
    val pulseAlpha by rememberInfiniteTransition(label = "queuePulse").animateFloat(
        initialValue = 0.3f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(650), RepeatMode.Reverse),
        label = "pulseAlpha",
    )
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .clip(CouiShape(12.dp, 3f))
            .background(errContainer)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(8.dp)
                .graphicsLayer { alpha = pulseAlpha }
                .clip(CircleShape)
                .background(onErrContainer),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = "任务运行中 · 可继续输入排队",
            kind = CouiTextKind.GroupFooter,
            color = onErrContainer,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = "停止",
            kind = CouiTextKind.GroupFooter,
            color = errColor,
            modifier = Modifier
                .pressBounce { onStop() }
                .clip(CouiShape(12.dp, 3f))
                .background(errColor.copy(alpha = 0.14f))
                .padding(horizontal = 10.dp, vertical = 3.dp),
        )
    }
}

@Composable
private fun ContextStatsCard(s: AgySession, onDismiss: () -> Unit) {
    val cs = CouiTheme.colorScheme
    val limit = s.contextLimit.coerceAtLeast(1)
    val ratio = (s.contextUsed.toFloat() / limit.toFloat()).coerceIn(0f, 1f)
    val pct = (ratio * 100).toInt()
    val warn = pct >= 75
    val barColor = if (warn) MaterialTheme.colorScheme.error else cs.accent
    val userRounds = s.turns.count { it.role == Role.User }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .clip(CouiShape(24.dp, 3f))
                .background(cs.card)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                )
                .padding(20.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "上下文与会话统计",
                    kind = CouiTextKind.TopBar,
                    color = cs.onSurface,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "${pct}%",
                    kind = CouiTextKind.ItemSummary,
                    color = barColor,
                    modifier = Modifier
                        .clip(CouiShape(10.dp, 3f))
                        .background(barColor.copy(alpha = 0.14f))
                        .padding(horizontal = 10.dp, vertical = 3.dp),
                )
            }
            Spacer(Modifier.height(14.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(CircleShape)
                    .background(cs.outlineVariant.copy(alpha = 0.35f)),
            ) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(ratio.coerceAtLeast(if (s.contextUsed > 0) 0.03f else 0f))
                        .clip(CircleShape)
                        .background(barColor),
                )
            }
            Spacer(Modifier.height(16.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(CouiShape(16.dp, 3f))
                    .background(cs.card)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ContextStatRow("Token 用量", "${s.contextUsed / 1000}k / ${limit / 1000}k", if (warn) barColor else cs.onSurface)
                ContextStatRow("当前模型", formatModelLabel(s.model), cs.onSurface)
                ContextStatRow("工作区", s.work.label, cs.onSurface)
                ContextStatRow("消息轮数", "${s.turns.size} 条（${userRounds} 轮）", cs.onSurface)
            }
            Spacer(Modifier.height(18.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    text = "关闭",
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                )
                Button(
                    text = if (s.running) "运行中" else "一键压缩上下文",
                    style = CouiButtonStyle.Primary,
                    onClick = {
                        if (!s.running) {
                            s.compactCurrent()
                            onDismiss()
                        }
                    },
                    modifier = Modifier.weight(1.4f),
                )
            }
        }
    }
}

@Composable
private fun ContextStatRow(label: String, value: String, valueColor: Color) {
    val cs = CouiTheme.colorScheme
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            kind = CouiTextKind.GroupFooter,
            color = cs.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            kind = CouiTextKind.ItemSummary,
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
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
                    .clip(RoundedCornerShape(10.dp)),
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
    val presets = remember(s.savedFlows.size) {
        buildList {
            add("压缩上下文" to "/compact")
            add("总结当前屏幕" to "请用 phone-ctl screen 查看当前手机屏幕并简要总结")
            add("查今日耗电" to "请查一下本机今天的电量与耗电情况")
            s.savedFlows.take(4).forEach { (title, cmd) ->
                add(title to "请直接执行这条已录制的控机脚本：$cmd")
            }
        }
    }
    Box(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 28.dp, top = 4.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            presets.forEach { (label, prompt) ->
                Text(
                    text = label,
                    kind = CouiTextKind.GroupFooter,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier
                        .pressBounce { onRun(prompt) }
                        .clip(CouiShape(12.dp, 3f))
                        .background(cs.card)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
        Box(
            Modifier
                .align(Alignment.CenterEnd)
                .width(24.dp)
                .height(32.dp)
                .background(Brush.horizontalGradient(listOf(Color.Transparent, cs.background.copy(alpha = 0.92f)))),
        )
    }
}

@Composable
private fun TopToastCapsule(message: String?, modifier: Modifier = Modifier) {
    val cs = CouiTheme.colorScheme
    var lastMessage by remember { mutableStateOf("") }
    if (message != null) lastMessage = message
    AnimatedVisibility(
        visible = message != null,
        enter = fadeIn(tween(180)) + slideInVertically(
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMedium,
            ),
            initialOffsetY = { -it * 2 },
        ),
        exit = fadeOut(tween(160)) + slideOutVertically(
            animationSpec = spring(stiffness = Spring.StiffnessMedium),
            targetOffsetY = { -it * 2 },
        ),
        modifier = modifier
            .statusBarsPadding()
            .padding(top = 8.dp, start = 24.dp, end = 24.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .clip(CouiShape(20.dp, 3f))
                .background(cs.card.copy(alpha = 0.96f))
                .border(0.8.dp, cs.outlineVariant.copy(alpha = 0.65f), CouiShape(20.dp, 3f))
                .padding(horizontal = 16.dp, vertical = 9.dp),
        ) {
            Box(
                Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(cs.accent),
            )
            Text(
                text = lastMessage,
                kind = CouiTextKind.ItemSummary,
                color = cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun MicGlyph(tint: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val stroke = Stroke(width = 1.7.dp.toPx(), cap = StrokeCap.Round)
        val cx = size.width / 2f
        val capW = size.width * 0.34f
        val capH = size.height * 0.44f
        val capTop = size.height * 0.14f
        drawRoundRect(
            color = tint,
            topLeft = Offset(cx - capW / 2f, capTop),
            size = androidx.compose.ui.geometry.Size(capW, capH),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(capW / 2f, capW / 2f),
            style = stroke,
        )
        val arcR = size.width * 0.32f
        val arcTop = size.height * 0.28f
        drawArc(
            color = tint,
            startAngle = 0f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(cx - arcR, arcTop),
            size = androidx.compose.ui.geometry.Size(arcR * 2f, arcR * 1.9f),
            style = stroke,
        )
        val stemTop = arcTop + arcR * 1.9f
        val stemBottom = size.height * 0.88f
        drawLine(tint, Offset(cx, stemTop), Offset(cx, stemBottom), strokeWidth = stroke.width, cap = StrokeCap.Round)
        drawLine(tint, Offset(cx - size.width * 0.18f, stemBottom), Offset(cx + size.width * 0.18f, stemBottom), strokeWidth = stroke.width, cap = StrokeCap.Round)
    }
}

@Composable
private fun StreamingPulseCursor(accent: Color, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "streamCursor")
    val pulse by transition.animateFloat(
        initialValue = 0.28f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(580, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "streamCursorAlpha",
    )
    val scale by transition.animateFloat(
        initialValue = 0.82f,
        targetValue = 1.15f,
        animationSpec = infiniteRepeatable(tween(580, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "streamCursorScale",
    )
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier.padding(top = 6.dp),
    ) {
        Box(
            Modifier
                .size(8.dp)
                .graphicsLayer {
                    alpha = pulse
                    scaleX = scale
                    scaleY = scale
                }
                .clip(CircleShape)
                .background(accent),
        )
    }
}

@Composable
private fun ImageGallery(paths: List<String>, onImageClick: (String) -> Unit) {
    if (paths.isEmpty()) return
    if (paths.size == 1) {
        Thumb(paths.first()) { onImageClick(paths.first()) }
        return
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        paths.chunked(2).forEach { rowPaths ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                rowPaths.forEach { path ->
                    GridThumb(
                        path = path,
                        modifier = Modifier
                            .weight(1f)
                            .aspectRatio(1f),
                        onClick = { onImageClick(path) },
                    )
                }
                if (rowPaths.size == 1) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun GridThumb(path: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val cs = CouiTheme.colorScheme
    val cached = remember(path) { thumbCache.get(path) }
    val bmp by produceState(initialValue = cached, key1 = path) {
        if (value == null) {
            val decoded = withContext(Dispatchers.IO) { decodeSampledBitmap(path, 480) }
            if (decoded != null) thumbCache.put(path, decoded)
            value = decoded
        }
    }
    val img = bmp
    val shape = CouiShape(12.dp, 3f)
    if (img != null) {
        Image(
            bitmap = img.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier
                .clip(shape)
                .border(0.8.dp, cs.outlineVariant.copy(alpha = 0.65f), shape)
                .clickable { onClick() },
        )
    } else {
        Box(
            modifier = modifier
                .clip(shape)
                .background(cs.card)
                .border(0.8.dp, cs.outlineVariant.copy(alpha = 0.45f), shape),
        )
    }
}

@Composable
private fun WelcomeEmptyState(s: AgySession, modifier: Modifier, onPickPrompt: (String) -> Unit) {
    val cs = CouiTheme.colorScheme
    val greeting = remember {
        val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        when (hour) {
            in 5..11 -> "早安"
            in 12..17 -> "下午好"
            else -> "晚上好"
        }
    }
    val quickCards = remember {
        listOf(
            Triple("总结当前屏幕", "查看本机画面并提炼重点", "请用 phone-ctl screen 查看当前手机屏幕并简要总结"),
            Triple("查今日耗电", "快速统计电量与耗电排行", "请查一下本机今天的电量与耗电情况"),
            Triple("检查工作区状态", "概览当前目录与近期改动", "请查看当前工作区目录结构和最近改动"),
        )
    }
    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .widthIn(max = 520.dp)
                .padding(horizontal = 24.dp, vertical = 28.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.size(64.dp),
        ) {
            Canvas(Modifier.size(44.dp)) {
                val sw = 3.2.dp.toPx()
                val top = Offset(size.width * 0.5f, size.height * 0.14f)
                val left = Offset(size.width * 0.18f, size.height * 0.86f)
                val right = Offset(size.width * 0.82f, size.height * 0.86f)
                drawLine(cs.accent, top, left, strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(cs.accent, top, right, strokeWidth = sw, cap = StrokeCap.Round)
                drawLine(
                    cs.accent.copy(alpha = 0.88f),
                    Offset(size.width * 0.30f, size.height * 0.62f),
                    Offset(size.width * 0.70f, size.height * 0.62f),
                    strokeWidth = sw * 0.88f,
                    cap = StrokeCap.Round,
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = "$greeting，随时为你待命",
            kind = CouiTextKind.TopBar,
            color = cs.onSurface,
        )
        Spacer(Modifier.height(6.dp))
        val errorColor = MaterialTheme.colorScheme.error
        val subtitleAnnotated = remember(s.runtimeReady, s.work.label, s.acpState, s.model, cs.onSurfaceVariant, errorColor) {
            buildAnnotatedString {
                if (!s.runtimeReady) {
                    withStyle(SpanStyle(color = errorColor)) {
                        append("运行时缺失，请去右上角设置里下载运行时")
                    }
                } else {
                    withStyle(SpanStyle(color = cs.onSurfaceVariant)) {
                        append("${s.work.label} · ")
                    }
                    val disconnected = s.acpState.contains("未连接") ||
                        s.acpState.contains("断开") ||
                        s.acpState.contains("失败")
                    withStyle(SpanStyle(color = if (disconnected) errorColor else cs.onSurfaceVariant)) {
                        append(s.acpState)
                    }
                    withStyle(SpanStyle(color = cs.onSurfaceVariant)) {
                        append(" · ${formatModelLabel(s.model)}")
                    }
                }
            }
        }
        androidx.compose.material3.Text(
            text = subtitleAnnotated,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(24.dp))
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            quickCards.forEach { (title, subtitle, prompt) ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .pressBounce { onPickPrompt(prompt) }
                        .clip(CouiShape(24.dp, 3f))
                        .background(cs.card)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        androidx.compose.material3.Text(
                            text = title,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Medium,
                            color = cs.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(2.dp))
                        androidx.compose.material3.Text(
                            text = subtitle,
                            fontSize = 13.sp,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Icon(
                        imageVector = CouiIcons.Outlined.Next,
                        contentDescription = null,
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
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
    onViewDiff: () -> Unit,
    showRegenerate: Boolean,
    onRegenerate: () -> Unit,
) {
    if (turn.role != Role.User && turn.tools.isEmpty() && turn.imagePaths.isEmpty() && turn.imagePath == null) {
        val trimmed = turn.text.trim()
        if (trimmed == "连接中" || trimmed == "连接中…" || trimmed == "连接中...") return
    }
    val cs = CouiTheme.colorScheme
    var thoughtExpanded by remember(turnIndex) { mutableStateOf(false) }
    var toolsGroupExpanded by remember(turnIndex) { mutableStateOf(false) }
    var showActions by remember(turnIndex) { mutableStateOf(false) }
    val metaColor = when {
        turn.failed || turn.running -> cs.accent
        else -> cs.onSurfaceVariant
    }
    if (turn.role == Role.User) {
        val userBubbleShape = RoundedCornerShape(
            topStart = 20.dp,
            topEnd = 6.dp,
            bottomStart = 20.dp,
            bottomEnd = 20.dp,
        )
        val userBubbleBrush = Brush.linearGradient(
            listOf(
                cs.accent.copy(alpha = if (CouiTheme.isDark) 0.28f else 0.16f),
                cs.accent.copy(alpha = if (CouiTheme.isDark) 0.17f else 0.09f),
            ),
        )
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.End,
        ) {
            Column(
                Modifier
                    .widthIn(max = 310.dp)
                    .clip(userBubbleShape)
                    .background(userBubbleBrush)
                    .border(0.7.dp, cs.accent.copy(alpha = if (CouiTheme.isDark) 0.28f else 0.16f), userBubbleShape)
                    .combinedClickable(onClick = {}, onLongClick = { showActions = !showActions })
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                if (turn.text.isNotEmpty()) {
                    androidx.compose.material3.Text(
                        text = turn.text,
                        color = cs.onSurface,
                        fontSize = (16f * fontScale).sp,
                        lineHeight = (23f * fontScale).sp,
                    )
                }
                val allImages = if (turn.imagePaths.isNotEmpty()) turn.imagePaths else listOfNotNull(turn.imagePath)
                if (allImages.isNotEmpty()) {
                    ImageGallery(allImages, onImageClick)
                }
            }
            Spacer(Modifier.height(5.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(text = turn.meta, kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
                if (showActions) {
                    if (turn.text.isNotBlank()) {
                        MessageActionChip(icon = CouiIcons.Outlined.LayoutSpliced, label = "复制", onClick = onCopy)
                    }
                    MessageActionChip(icon = CouiIcons.Outlined.Pen, label = "编辑", tint = cs.accent, onClick = onEdit)
                }
            }
        }
        return
    }

    val agentMeta = if (turn.role == Role.Agent) {
        buildString {
            append("agy")
            if (turn.thought > 0) append(" · 思考 ${turn.thought}")
        }
    } else {
        turn.meta
    }

    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .combinedClickable(onClick = {}, onLongClick = { showActions = !showActions }),
    ) {
        Text(text = agentMeta, kind = CouiTextKind.GroupFooter, color = metaColor)

        if (turn.thoughtText.isNotBlank()) {
            val thoughtShape = CouiShape(12.dp, 3f)
            val shimmerPhase = if (turn.running) {
                rememberInfiniteTransition(label = "thoughtBorder").animateFloat(
                    initialValue = 0.22f,
                    targetValue = 0.85f,
                    animationSpec = infiniteRepeatable(tween(950, easing = FastOutSlowInEasing), RepeatMode.Reverse),
                    label = "thoughtBorderAlpha",
                ).value
            } else 0f
            val borderModifier = if (turn.running) {
                Modifier.border(
                    width = 1.dp,
                    brush = Brush.linearGradient(
                        listOf(
                            cs.accent.copy(alpha = shimmerPhase),
                            cs.accent.copy(alpha = shimmerPhase * 0.28f),
                            cs.accent.copy(alpha = shimmerPhase * 0.85f),
                        ),
                    ),
                    shape = thoughtShape,
                )
            } else {
                Modifier.border(0.7.dp, cs.outlineVariant.copy(alpha = 0.45f), thoughtShape)
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .clip(thoughtShape)
                    .background(cs.card.copy(alpha = 0.72f))
                    .then(borderModifier)
                    .clickable { thoughtExpanded = !thoughtExpanded }
                    .animateContentSize(spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (turn.running) {
                        Box(
                            Modifier
                                .size(6.dp)
                                .graphicsLayer { alpha = shimmerPhase }
                                .clip(CircleShape)
                                .background(cs.accent),
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        text = when {
                            turn.running && thoughtExpanded -> "正在深度思考 · 点击收起"
                            turn.running -> "正在深度思考…"
                            thoughtExpanded -> "已深度思考 · 点击收起"
                            else -> "已深度思考 · 点击展开"
                        },
                        kind = CouiTextKind.GroupFooter,
                        color = if (turn.running) cs.accent else cs.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = if (thoughtExpanded) "⌃" else "⌄",
                        kind = CouiTextKind.GroupFooter,
                        color = cs.onSurfaceVariant,
                    )
                }
                if (thoughtExpanded) {
                    Spacer(Modifier.height(5.dp))
                    Text(
                        text = turn.thoughtText,
                        kind = CouiTextKind.GroupFooter,
                        color = cs.onSurfaceVariant,
                    )
                } else if (turn.running) {
                    val previewLines = turn.thoughtText.trim().lines().filter { it.isNotBlank() }.takeLast(2).joinToString("\n")
                    if (previewLines.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = previewLines,
                            kind = CouiTextKind.GroupFooter,
                            color = cs.onSurfaceVariant.copy(alpha = 0.85f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        val shouldCollapseTools = turn.tools.size >= 3 && !turn.running
        if (shouldCollapseTools && !toolsGroupExpanded) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .pressBounce { toolsGroupExpanded = true }
                    .clip(CouiShape(12.dp, 3f))
                    .background(cs.card.copy(alpha = 0.72f))
                    .border(0.7.dp, cs.outlineVariant.copy(alpha = 0.45f), CouiShape(12.dp, 3f))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Box(
                    Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(if (turn.tools.any { it.failed }) MaterialTheme.colorScheme.error else cs.accent),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "已执行 ${turn.tools.size} 步 · 点击展开轨迹",
                    kind = CouiTextKind.GroupFooter,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "›",
                    kind = CouiTextKind.GroupFooter,
                    color = cs.onSurfaceVariant,
                )
            }
        } else {
            if (shouldCollapseTools) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp, bottom = 2.dp)
                        .clickable { toolsGroupExpanded = false },
                ) {
                    Text(
                        text = "已执行 ${turn.tools.size} 步 · 点击收起轨迹",
                        kind = CouiTextKind.GroupFooter,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "⌃",
                        kind = CouiTextKind.GroupFooter,
                        color = cs.onSurfaceVariant,
                    )
                }
            }
            turn.tools.forEachIndexed { ti, call -> ToolCard(call, onImageClick, onCopyBlock) { onToggleTool(ti) } }
        }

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

        if (turn.running && turn.role == Role.Agent) {
            StreamingPulseCursor(accent = cs.accent)
        }

        val allImages = if (turn.imagePaths.isNotEmpty()) turn.imagePaths else listOfNotNull(turn.imagePath)
        if (allImages.isNotEmpty()) {
            ImageGallery(allImages, onImageClick)
        }

        if (turn.artifacts.isNotEmpty() && !turn.running) {
            Spacer(Modifier.height(6.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(CouiShape(14.dp, 3f))
                    .background(cs.card)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "本轮产物（${turn.artifacts.size}）",
                        kind = CouiTextKind.ItemSummary,
                        color = cs.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    if (turn.artifacts.size > 1) {
                        Text(
                            text = "全部导出",
                            kind = CouiTextKind.GroupFooter,
                            color = cs.accent,
                            modifier = Modifier.clickable {
                                turn.artifacts.forEach { onExportArtifact(it) }
                            },
                        )
                    }
                }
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
                    Text(
                        text = "查看 Diff",
                        kind = CouiTextKind.ItemValue,
                        color = cs.accent,
                        modifier = Modifier.clickable { onViewDiff() },
                    )
                    if (!turn.reverted && turn.snapshotRef.isNotEmpty()) {
                        Spacer(Modifier.width(12.dp))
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

        if (showActions && !turn.running && (turn.text.isNotBlank() || showRegenerate)) {
            Spacer(Modifier.height(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (turn.text.isNotBlank()) {
                    MessageActionChip(icon = CouiIcons.Outlined.LayoutSpliced, label = "复制", onClick = onCopy)
                }
                if (showRegenerate) {
                    MessageActionChip(icon = CouiIcons.Outlined.WandSpark, label = "重新生成", tint = cs.accent, onClick = onRegenerate)
                }
            }
        }
    }
}

@Composable
private fun MessageActionChip(
    icon: ImageVector,
    label: String,
    tint: Color = CouiTheme.colorScheme.onSurfaceVariant,
    onClick: () -> Unit,
) {
    val cs = CouiTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .pressBounce { onClick() }
            .clip(CouiShape(12.dp, 3f))
            .background(cs.card.copy(alpha = 0.85f))
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(13.dp),
        )
        Spacer(Modifier.width(4.dp))
        Text(text = label, kind = CouiTextKind.GroupFooter, color = tint)
    }
}

private fun toolBadge(name: String, accent: Color, muted: Color): Pair<String, Color> {
    val low = name.lowercase()
    return when {
        "exec" in low || "cmd" in low || "shell" in low || "bash" in low || "terminal" in low || "command" in low || "终端" in low ->
            "\$_" to accent
        "file" in low || "read" in low || "write" in low || "edit" in low || "grep" in low || "find" in low ->
            "文" to accent
        "phone" in low || "screen" in low || "tap" in low || "click" in low || "open" in low || "swipe" in low ->
            "屏" to accent
        "search" in low || "web" in low || "fetch" in low || "http" in low ->
            "搜" to accent
        else ->
            "工" to muted
    }
}

/** 时间轴式工具调用节点（Eta 风格）：左侧细竖线串联彩色状态点，点击展开详情与输出。 */
@Composable
private fun ToolCard(call: ToolCall, onImageClick: (String) -> Unit, onCopy: (String) -> Unit, onToggle: () -> Unit) {
    val cs = CouiTheme.colorScheme
    val expanded = call.expanded
    val status = when {
        call.running -> "运行中"
        call.failed -> "失败"
        else -> "完成"
    }
    val dotAlpha = if (call.running) {
        rememberInfiniteTransition(label = "toolDot").animateFloat(
            initialValue = 0.3f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(650), RepeatMode.Reverse),
            label = "alpha",
        ).value
    } else 1f
    val errColor = MaterialTheme.colorScheme.error
    val dotColor = when {
        call.failed -> errColor
        call.running -> cs.accent
        else -> cs.onSurfaceVariant
    }

    Row(
        Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .clickable { onToggle() }
            .padding(vertical = 4.dp),
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.width(18.dp).fillMaxHeight(),
        ) {
            Spacer(Modifier.height(5.dp))
            Box(
                Modifier
                    .size(8.dp)
                    .graphicsLayer { alpha = dotAlpha }
                    .clip(CircleShape)
                    .background(dotColor),
            )
            Spacer(Modifier.height(4.dp))
            Box(
                Modifier
                    .width(1.5.dp)
                    .weight(1f)
                    .background(cs.outlineVariant.copy(alpha = 0.5f)),
            )
        }
        Spacer(Modifier.width(8.dp))
        Column(
            Modifier
                .weight(1f)
                .then(
                    if (!call.running) Modifier.animateContentSize(spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow))
                    else Modifier,
                )
                .padding(bottom = 4.dp),
        ) {
            val (badgeLabel, badgeColor) = remember(call.name, cs.accent, cs.onSurfaceVariant) {
                toolBadge(call.name, cs.accent, cs.onSurfaceVariant)
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .clip(CouiShape(6.dp, 3f))
                        .background(badgeColor.copy(alpha = 0.16f))
                        .border(0.7.dp, badgeColor.copy(alpha = 0.42f), CouiShape(6.dp, 3f))
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                ) {
                    androidx.compose.material3.Text(
                        text = badgeLabel,
                        color = badgeColor,
                        fontSize = 10.sp,
                        lineHeight = 12.sp,
                    )
                }
                Spacer(Modifier.width(6.dp))
                Text(text = call.name, kind = CouiTextKind.ItemSummary, color = cs.onSurface)
                Spacer(Modifier.width(6.dp))
                Text(
                    text = status,
                    kind = CouiTextKind.GroupFooter,
                    color = if (call.failed || call.running) dotColor else cs.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = if (expanded) "⌄" else "›",
                    kind = CouiTextKind.GroupFooter,
                    color = cs.onSurfaceVariant,
                )
            }
            if (call.detail.isNotEmpty()) {
                Text(
                    text = call.detail,
                    kind = CouiTextKind.GroupFooter,
                    color = cs.onSurfaceVariant,
                    maxLines = if (expanded) 8 else 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (call.imagePath != null) {
                Thumb(call.imagePath) { onImageClick(call.imagePath) }
            }
            if (expanded && (call.detail.isNotEmpty() || call.output.isNotBlank())) {
                Spacer(Modifier.height(4.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (call.detail.isNotEmpty()) {
                        Text(
                            text = "复制命令",
                            kind = CouiTextKind.GroupFooter,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.clickable { onCopy(call.detail) },
                        )
                    }
                    if (call.output.isNotBlank()) {
                        Text(
                            text = "复制输出",
                            kind = CouiTextKind.GroupFooter,
                            color = cs.accent,
                            modifier = Modifier.clickable { onCopy(call.output) },
                        )
                    }
                }
            }
            if (call.output.isNotBlank() && (expanded || call.failed)) {
                Spacer(Modifier.height(4.dp))
                val lines = call.output.trim().lines()
                val shown = if (expanded) lines.take(24) else lines.take(3)
                Text(
                    text = shown.joinToString("\n"),
                    kind = CouiTextKind.GroupFooter,
                    color = if (call.failed) errColor else cs.onSurfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(CouiShape(10.dp, 3f))
                        .background(cs.card.copy(alpha = 0.75f))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
        }
    }
}

private sealed class StageTouchEffect(val seq: Long) {
    class Tap(
        seq: Long,
        val normX: Float,
        val normY: Float,
        val longPress: Boolean,
    ) : StageTouchEffect(seq)

    class Swipe(
        seq: Long,
        val startX: Float,
        val startY: Float,
        val endX: Float,
        val endY: Float,
        val durationMs: Int,
    ) : StageTouchEffect(seq)
}

@Composable
private fun VirtualDisplayOverlayCard(s: AgySession, onDismiss: () -> Unit) {
    val cs = CouiTheme.colorScheme
    val ctx = LocalContext.current
    val isPaused = s.virtualDisplayPaused
    val accent = if (isPaused) cs.onSurfaceVariant else cs.accent
    var appLabel by remember { mutableStateOf(VirtualDisplayManager.currentAppLabel) }
    var touchEffect by remember { mutableStateOf<StageTouchEffect?>(null) }
    var touchSeq by remember { mutableStateOf(0L) }
    var boundSurface by remember { mutableStateOf<Surface?>(null) }

    LaunchedEffect(s.virtualDisplayId) {
        while (true) {
            val label = withContext(Dispatchers.IO) {
                VirtualDisplayManager.refreshCurrentAppLabel(ctx)
            }
            if (label.isNotBlank()) appLabel = label
            delay(2000)
        }
    }

    DisposableEffect(s.virtualDisplayId) {
        onDispose {
            val surf = boundSurface
            boundSurface = null
            VirtualDisplayManager.detachPreviewSurface(surf)
            runCatching { surf?.release() }
        }
    }

    val cardShape = RoundedCornerShape(28.dp)
    val frameShape = RoundedCornerShape(18.dp)
    val frameBorderColor = if (isPaused) {
        accent.copy(alpha = 0.52f)
    } else {
        Color.White.copy(alpha = 0.14f)
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.48f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .width(296.dp)
                .clip(cardShape)
                .background(Color.Black.copy(alpha = 0.92f))
                .border(0.85.dp, Color(0x33FFFFFF), cardShape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                )
                .padding(horizontal = 10.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // ── 顶部状态圆环 + 状态文案 ───────────────────────────────────
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Canvas(Modifier.size(14.dp)) {
                    val stroke = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round)
                    drawCircle(
                        color = accent.copy(alpha = 0.25f),
                        radius = size.minDimension / 2f,
                        style = stroke,
                    )
                    drawArc(
                        color = accent,
                        startAngle = -90f,
                        sweepAngle = if (isPaused) 240f else 360f,
                        useCenter = false,
                        style = stroke,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (isPaused) "已暂停" else "运行中",
                    kind = CouiTextKind.ItemSummary,
                    color = Color.White,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "收起",
                    kind = CouiTextKind.GroupFooter,
                    color = Color(0x99FFFFFF),
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onDismiss() }
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }

            Spacer(Modifier.height(10.dp))

            // ── 中间画廊装裱视窗（60fps TextureView 实时渲染 + 点击/滑动接管）──
            Box(
                modifier = Modifier
                    .height(336.dp)
                    .aspectRatio(
                        VirtualDisplayManager.width.toFloat() / VirtualDisplayManager.height.toFloat(),
                        matchHeightConstraintsFirst = true,
                    )
                    .clip(frameShape)
                    .background(Color.Black)
                    .border(0.85.dp, frameBorderColor, frameShape)
                    .pointerInput(s.virtualDisplayId, isPaused) {
                        val touchSlopPx = viewConfiguration.touchSlop
                        val longPressTimeoutMs = viewConfiguration.longPressTimeoutMillis
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            down.consume()
                            val startPos = down.position
                            val downAt = SystemClock.uptimeMillis()
                            var lastPos = startPos
                            var dragged = false

                            do {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id }
                                    ?: event.changes.firstOrNull()
                                if (change != null) {
                                    lastPos = change.position
                                    if (hypot(lastPos.x - startPos.x, lastPos.y - startPos.y) > touchSlopPx) {
                                        dragged = true
                                    }
                                    change.consume()
                                }
                            } while (event.changes.any { it.pressed })

                            val w = size.width.toFloat().coerceAtLeast(1f)
                            val h = size.height.toFloat().coerceAtLeast(1f)
                            if (!s.virtualDisplayPaused) {
                                s.toggleVirtualDisplayPause()
                            }
                            val elapsed = (SystemClock.uptimeMillis() - downAt).toInt()
                            val nextSeq = touchSeq + 1L
                            touchSeq = nextSeq
                            if (dragged) {
                                val sx = (startPos.x / w).coerceIn(0f, 1f)
                                val sy = (startPos.y / h).coerceIn(0f, 1f)
                                val ex = (lastPos.x / w).coerceIn(0f, 1f)
                                val ey = (lastPos.y / h).coerceIn(0f, 1f)
                                val dur = elapsed.coerceIn(180, 900)
                                AgentHaptics.tap(ctx)
                                touchEffect = StageTouchEffect.Swipe(nextSeq, sx, sy, ex, ey, dur)
                                VirtualDisplayManager.injectSwipe(sx, sy, ex, ey, dur)
                            } else {
                                val nx = (lastPos.x / w).coerceIn(0f, 1f)
                                val ny = (lastPos.y / h).coerceIn(0f, 1f)
                                val longPress = elapsed >= longPressTimeoutMs
                                AgentHaptics.tap(ctx)
                                touchEffect = StageTouchEffect.Tap(nextSeq, nx, ny, longPress)
                                VirtualDisplayManager.injectTap(nx, ny, longPress)
                            }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                AndroidView(
                    factory = { viewCtx ->
                        TextureView(viewCtx).apply {
                            isOpaque = false
                            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                override fun onSurfaceTextureAvailable(
                                    surfaceTexture: SurfaceTexture,
                                    width: Int,
                                    height: Int,
                                ) {
                                    surfaceTexture.setDefaultBufferSize(
                                        VirtualDisplayManager.width,
                                        VirtualDisplayManager.height,
                                    )
                                    val surface = Surface(surfaceTexture)
                                    boundSurface = surface
                                    VirtualDisplayManager.attachPreviewSurface(surface)
                                }

                                override fun onSurfaceTextureSizeChanged(
                                    surfaceTexture: SurfaceTexture,
                                    width: Int,
                                    height: Int,
                                ) = Unit

                                override fun onSurfaceTextureDestroyed(surfaceTexture: SurfaceTexture): Boolean {
                                    val surf = boundSurface
                                    boundSurface = null
                                    VirtualDisplayManager.detachPreviewSurface(surf)
                                    runCatching { surf?.release() }
                                    return true
                                }

                                override fun onSurfaceTextureUpdated(surfaceTexture: SurfaceTexture) = Unit
                            }
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )

                StageTouchEffectOverlay(
                    effect = touchEffect,
                    accent = accent,
                )
            }

            Spacer(Modifier.height(10.dp))

            // ── 底部状态行（手动接管中 + 继续/暂停 + 全屏）──────────────────
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val modeText = if (isPaused) "手动接管中" else "自动运行中"
                val footerText = if (appLabel.isNotBlank()) "$appLabel · $modeText" else modeText
                Text(
                    text = footerText,
                    kind = CouiTextKind.GroupFooter,
                    color = Color(0xBBFFFFFF),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                StagePillButton(
                    label = if (isPaused) "继续" else "暂停",
                    highlighted = isPaused,
                    accent = accent,
                    onClick = {
                        AgentHaptics.confirm(ctx)
                        s.toggleVirtualDisplayPause()
                    },
                )
                Spacer(Modifier.width(6.dp))
                StagePillButton(
                    label = "全屏",
                    highlighted = false,
                    accent = accent,
                    onClick = {
                        AgentHaptics.confirm(ctx)
                        VirtualDisplayManager.moveToMainDisplay(ctx)
                        onDismiss()
                    },
                )
            }

            Spacer(Modifier.height(14.dp))

            // ── 底部 3 个圆形快捷按钮（编辑/接管、播放/暂停、停止）───────────
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // 1. 编辑 / 手动接管
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .pressBounce {
                            AgentHaptics.tap(ctx)
                            if (!s.virtualDisplayPaused) s.toggleVirtualDisplayPause()
                        }
                        .clip(CircleShape)
                        .background(if (isPaused) accent.copy(alpha = 0.22f) else Color(0x26FFFFFF))
                        .border(
                            width = 0.85.dp,
                            color = if (isPaused) accent.copy(alpha = 0.65f) else Color(0x22FFFFFF),
                            shape = CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "✎",
                        kind = CouiTextKind.ItemSummary,
                        color = if (isPaused) accent else Color.White,
                    )
                }

                // 2. 播放 / 暂停
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .pressBounce {
                            AgentHaptics.confirm(ctx)
                            s.toggleVirtualDisplayPause()
                        }
                        .clip(CircleShape)
                        .background(if (isPaused) accent.copy(alpha = 0.22f) else Color(0x26FFFFFF))
                        .border(
                            width = 0.85.dp,
                            color = if (isPaused) accent.copy(alpha = 0.65f) else Color(0x22FFFFFF),
                            shape = CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (isPaused) "▶" else "❚❚",
                        kind = CouiTextKind.ItemSummary,
                        color = if (isPaused) accent else Color.White,
                    )
                }

                // 3. 停止
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .pressBounce {
                            AgentHaptics.warn(ctx)
                            s.stop()
                            onDismiss()
                        }
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.error.copy(alpha = 0.85f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier
                            .size(13.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(Color.White),
                    )
                }
            }
        }
    }
}

@Composable
private fun StagePillButton(
    label: String,
    highlighted: Boolean,
    accent: Color,
    onClick: () -> Unit,
) {
    val bg = if (highlighted) accent.copy(alpha = 0.20f) else Color(0x24FFFFFF)
    val textColor = if (highlighted) accent else Color.White
    Box(
        modifier = Modifier
            .height(27.dp)
            .pressBounce(onClick)
            .clip(RoundedCornerShape(13.5.dp))
            .background(bg)
            .padding(horizontal = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            kind = CouiTextKind.GroupFooter,
            color = textColor,
            maxLines = 1,
        )
    }
}

@Composable
private fun StageTouchEffectOverlay(
    effect: StageTouchEffect?,
    accent: Color,
) {
    if (effect == null) return
    val progress = remember(effect.seq) { Animatable(0f) }
    LaunchedEffect(effect.seq) {
        val duration = when (effect) {
            is StageTouchEffect.Tap -> if (effect.longPress) 540 else 380
            is StageTouchEffect.Swipe -> effect.durationMs.coerceIn(240, 900)
        }
        progress.snapTo(0f)
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(
                durationMillis = duration,
                easing = if (effect is StageTouchEffect.Tap) FastOutSlowInEasing else LinearEasing,
            ),
        )
    }

    val p = progress.value
    if (p >= 0.99f) return

    Canvas(modifier = Modifier.fillMaxSize()) {
        when (effect) {
            is StageTouchEffect.Tap -> {
                val center = Offset(effect.normX * size.width, effect.normY * size.height)
                val maxRadius = (if (effect.longPress) 20.dp else 15.dp).toPx()
                val minRadius = 3.5.dp.toPx()
                val radius = lerp(minRadius, maxRadius, p)
                val fade = (1f - p).coerceIn(0f, 1f)

                drawCircle(
                    color = accent.copy(alpha = 0.18f * fade),
                    radius = radius,
                    center = center,
                )
                drawCircle(
                    color = accent.copy(alpha = 0.88f * fade),
                    radius = radius,
                    center = center,
                    style = Stroke(width = 1.6.dp.toPx()),
                )
                drawCircle(
                    color = accent.copy(alpha = 0.92f * (1f - p * 0.7f)),
                    radius = 2.8.dp.toPx(),
                    center = center,
                )
            }

            is StageTouchEffect.Swipe -> {
                val sx = effect.startX * size.width
                val sy = effect.startY * size.height
                val ex = effect.endX * size.width
                val ey = effect.endY * size.height
                val curX = lerp(sx, ex, p)
                val curY = lerp(sy, ey, p)
                val fade = if (p < 0.75f) 1f else (1f - (p - 0.75f) / 0.25f).coerceIn(0f, 1f)

                drawLine(
                    color = accent.copy(alpha = 0.55f * fade),
                    start = Offset(sx, sy),
                    end = Offset(curX, curY),
                    strokeWidth = 2.2.dp.toPx(),
                    cap = StrokeCap.Round,
                )
                drawCircle(
                    color = accent.copy(alpha = 0.9f * fade),
                    radius = 4.2.dp.toPx(),
                    center = Offset(curX, curY),
                )
                drawCircle(
                    color = accent.copy(alpha = 0.36f * fade),
                    radius = 8.5.dp.toPx(),
                    center = Offset(curX, curY),
                    style = Stroke(width = 1.2.dp.toPx()),
                )
            }
        }
    }
}

private data class ModelTierOption(val id: String, val tierLabel: String, val order: Int)
private data class ModelFamilyGroup(val title: String, val sortKey: Int, val options: List<ModelTierOption>)

private fun groupModelsForSheet(models: List<String>): List<ModelFamilyGroup> {
    val tierNames = mapOf(
        "low" to ("Low" to 1),
        "medium" to ("Medium" to 2),
        "high" to ("High" to 3),
        "xhigh" to ("XHigh" to 4),
    )
    val grouped = linkedMapOf<String, MutableList<ModelTierOption>>()
    for (id in models) {
        val low = id.lowercase()
        val parts = id.split("-")
        val last = parts.lastOrNull()?.lowercase()
        val tierInfo = tierNames[last]
        val familyTitle = if (parts.size >= 2 && tierInfo != null) {
            parts.dropLast(1).joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }
        } else {
            id.split("-").joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }
        }
        val opt = ModelTierOption(
            id = id,
            tierLabel = tierInfo?.first ?: "默认",
            order = tierInfo?.second ?: 0,
        )
        grouped.getOrPut(familyTitle) { mutableListOf() }.add(opt)
    }
    return grouped.entries.map { (title, opts) ->
        ModelFamilyGroup(
            title = title,
            sortKey = modelSortKey(opts.first().id),
            options = opts.sortedBy { it.order },
        )
    }.sortedBy { it.sortKey }
}

@Composable
private fun ModelPickerSheet(
    visible: androidx.compose.runtime.MutableState<Boolean>,
    models: List<String>,
    selectedModel: String,
    onSelect: (String) -> Unit,
) {
    val cs = CouiTheme.colorScheme
    val groups = remember(models) { groupModelsForSheet(models) }
    val selectedFamily = remember(groups, selectedModel) {
        groups.firstOrNull { g -> g.options.any { it.id == selectedModel } }?.title
    }
    var expandedFamily by remember(selectedFamily, visible.value) { mutableStateOf(selectedFamily) }
    val dark = isSystemInDarkTheme() || (cs.background.red + cs.background.green + cs.background.blue) < 1.5f
    val windowBackdrop = rememberCouiWindowBackdrop()
    val material = if (CouiDialogDefaults.isMaterialSupported() && windowBackdrop != null) {
        CouiSheetDefaults.material(dark)
    } else null

    BottomSheet(
        visible = visible,
        sheetHeight = (LocalConfiguration.current.screenHeightDp * 0.62f).dp,
        showDragHandle = true,
        material = material,
        leadingButton = CouiSheetButton(
            label = "关闭",
            onClick = { visible.value = false },
        ),
        titleContent = {
            Text(
                text = "选择模型与思考档位",
                kind = CouiTextKind.SheetTitle,
            )
        },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(top = 6.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
                groups.forEach { group ->
                    val isSelectedGroup = group.options.any { it.id == selectedModel }
                    val isExpanded = expandedFamily == group.title && group.options.size > 1
                    val cardBg = if (isSelectedGroup) cs.accent.copy(alpha = 0.12f) else cs.card

                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(CouiShape(16.dp, 3f))
                            .background(cardBg)
                            .clickable {
                                if (group.options.size <= 1) {
                                    onSelect(group.options.first().id)
                                } else {
                                    expandedFamily = if (expandedFamily == group.title) null else group.title
                                }
                            }
                            .animateContentSize(spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow))
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = group.title,
                                kind = CouiTextKind.ItemTitle,
                                color = cs.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            val capTag = remember(group.title) { modelCapabilityTag(group.title) }
                            if (capTag != null) {
                                Text(
                                    text = capTag,
                                    kind = CouiTextKind.GroupFooter,
                                    color = if (isSelectedGroup) cs.accent else cs.onSurfaceVariant,
                                    modifier = Modifier
                                        .clip(CouiShape(8.dp, 3f))
                                        .background(
                                            if (isSelectedGroup) cs.accent.copy(alpha = 0.14f)
                                            else cs.surface.copy(alpha = 0.85f),
                                        )
                                        .padding(horizontal = 7.dp, vertical = 2.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                            }
                            if (group.options.size > 1) {
                                Text(
                                    text = "${group.options.size} 档 " + if (isExpanded) "⌃" else "⌄",
                                    kind = CouiTextKind.GroupFooter,
                                    color = cs.onSurfaceVariant,
                                )
                            }
                        }
                        if (isExpanded) {
                            Spacer(Modifier.height(12.dp))
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                group.options.forEach { opt ->
                                    val active = opt.id == selectedModel
                                    Text(
                                        text = opt.tierLabel,
                                        kind = CouiTextKind.ItemSummary,
                                        color = if (active) Color.White else cs.onSurface,
                                        modifier = Modifier
                                            .pressBounce { onSelect(opt.id) }
                                            .clip(CouiShape(12.dp, 3f))
                                            .background(if (active) cs.accent else cs.surface)
                                            .padding(horizontal = 16.dp, vertical = 8.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

private fun modelCapabilityTag(title: String): String? {
    val low = title.lowercase()
    return when {
        "neon" in low -> "均衡推理"
        "carbon" in low -> "极速响应"
        "hydrogen" in low -> "深度思考"
        "pro" in low || "orchestrator" in low -> "多模态编排"
        "flash" in low -> "轻量极速"
        else -> null
    }
}

private fun splitModelFamilyAndTier(id: String): Pair<String, String> {
    val tierMap = mapOf(
        "low" to "Low",
        "medium" to "Medium",
        "high" to "High",
        "xhigh" to "XHigh",
    )
    val parts = id.split("-").filter { it.isNotBlank() }
    val last = parts.lastOrNull()?.lowercase()
    return if (parts.size >= 2 && last in tierMap) {
        val family = parts.dropLast(1).joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }
        family to (tierMap[last] ?: "")
    } else {
        val family = parts.joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }
        family to ""
    }
}

private fun modelSortKey(id: String): Int {
    val low = id.lowercase()
    val family = when {
        "neon" in low -> 0
        "carbon" in low -> 10
        "hydrogen" in low -> 20
        "flash" in low -> 30
        "pro" in low -> 40
        else -> 90
    }
    val tier = when {
        low.endsWith("-low") -> 1
        low.endsWith("-medium") -> 2
        low.endsWith("-high") -> 3
        low.endsWith("-xhigh") -> 4
        else -> 5
    }
    return family + tier
}

private fun formatModelLabel(id: String): String {
    val clean = id.removePrefix("gemini-4-").removePrefix("gemini-")
    val tierMap = mapOf(
        "low" to "低思考",
        "medium" to "中思考",
        "high" to "高思考",
        "xhigh" to "极高思考",
    )
    val parts = clean.split("-")
    val last = parts.lastOrNull()?.lowercase()
    return if (parts.size >= 2 && last in tierMap) {
        val name = parts.dropLast(1).joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }
        "$name · ${tierMap[last]}"
    } else {
        clean.split("-").joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }
    }
}

private fun submit(s: AgySession, state: TextFieldState, attachments: List<Uri>, onSent: () -> Unit) {
    val text = state.text.toString().trim()
    if (text.isEmpty() && attachments.isEmpty()) return
    s.send(text, attachments)
    state.clearText()
    onSent()
}

private fun Modifier.pressBounce(onClick: () -> Unit): Modifier = composed {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale = animateFloatAsState(
        targetValue = if (pressed) 0.95f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "pressBounce",
    )
    this
        .graphicsLayer { scaleX = scale.value; scaleY = scale.value }
        .clickable(interactionSource = interaction, indication = null, onClick = onClick)
}

@Composable
private fun DrawerOverlay(
    drawerOpen: Boolean,
    s: AgySession,
    onPick: (Session) -> Unit,
    onDelete: (Session) -> Unit,
    onRename: (Session) -> Unit,
    onFork: (Session) -> Unit,
    onNew: () -> Unit,
    onSettings: () -> Unit,
    onClose: () -> Unit,
) {
    val density = LocalDensity.current
    val screenWidthDp = LocalConfiguration.current.screenWidthDp.dp
    val panelWidthPx = with(density) { (screenWidthDp * 0.76f).coerceAtMost(320.dp).toPx() }
    val maskAlpha = animateFloatAsState(
        targetValue = if (drawerOpen) 0.32f else 0f,
        animationSpec = tween(durationMillis = 180),
        label = "drawerMaskAlpha",
    )
    val panelProgress = animateFloatAsState(
        targetValue = if (drawerOpen) 0f else -1f,
        animationSpec = if (drawerOpen) {
            tween(durationMillis = 260, easing = CubicBezierEasing(0.4f, 0f, 0.2f, 1f))
        } else {
            tween(durationMillis = 200, easing = CubicBezierEasing(0.33f, 0f, 0.67f, 1f))
        },
        label = "drawerPanelSlide",
    )
    val visible by remember(drawerOpen) {
        derivedStateOf { drawerOpen || maskAlpha.value > 0.005f || panelProgress.value > -0.995f }
    }
    if (visible) {
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind { drawRect(Color.Black, alpha = maskAlpha.value) }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onClose,
                ),
        )
        Box(
            Modifier
                .fillMaxHeight()
                .fillMaxWidth(0.76f)
                .widthIn(max = 320.dp)
                .offset { IntOffset((panelProgress.value * panelWidthPx).toInt(), 0) },
        ) {
            DrawerContent(
                s = s,
                onPick = onPick,
                onDelete = onDelete,
                onRename = onRename,
                onFork = onFork,
                onNew = onNew,
                onSettings = onSettings,
                onClose = onClose,
            )
        }
    }
}
