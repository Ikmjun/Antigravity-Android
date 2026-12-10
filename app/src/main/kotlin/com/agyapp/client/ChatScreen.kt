package com.agyapp.client

import com.itos.coui.messageinput.CouiMessageInputAction
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.speech.RecognizerIntent
import android.view.Surface
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import android.provider.OpenableColumns
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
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
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import kotlinx.coroutines.delay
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itos.coui.button.Button
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.CouiSingleChoiceItem
import com.itos.coui.dialog.Dialog
import com.itos.coui.dialog.InputDialog
import com.itos.coui.dialog.SingleChoiceDialog
import com.itos.coui.menu.CouiMenuItem
import com.itos.coui.menu.Menu
import com.itos.coui.sheet.BottomSheet
import com.itos.coui.icons.CouiIcons
import com.itos.coui.layout.Item
import com.itos.coui.layout.Divider
import com.itos.coui.dialog.CouiDialogPlacement
import com.itos.coui.layout.CouiPageDefaults
import com.itos.coui.layout.Scaffold
import com.itos.coui.topappbar.TopAppBarSurface
import com.itos.coui.scroll.rememberCouiOverscrollEffect
import com.itos.coui.shape.CouiShape
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme
import com.itos.coui.topappbar.TopAppBar
import com.itos.coui.topappbar.CouiTopAppBarDefaults
import com.itos.coui.topappbar.TopAppBarButton
import com.itos.coui.topappbar.CouiTopAppBarButtonDefaults
import com.itos.coui.backdrop.CouiBackdrop
import com.itos.coui.backdrop.couiBackdrop
import com.itos.coui.backdrop.rememberCouiBackdrop
import com.itos.coui.shape.CouiCapsuleShape
import com.itos.coui.floatingactionbutton.CouiFabDefaults
import androidx.compose.ui.graphics.vector.rememberVectorPainter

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
        var subPage by remember { mutableStateOf<String?>(null) }
        var showTopMenu by remember { mutableStateOf(false) }
        val modelPickerState = remember { mutableStateOf(false) }
        var modelPicker by modelPickerState
        var renameTarget by remember { mutableStateOf<Session?>(null) }
        var deleteTarget by remember { mutableStateOf<Session?>(null) }
        val attachments = remember { mutableStateListOf<Uri>() }
        var editTarget by remember { mutableStateOf<Pair<Int, String>?>(null) }
        var deleteTurnTarget by remember { mutableStateOf<Int?>(null) }
        var previewImage by remember { mutableStateOf<String?>(null) }
        var diffPreview by remember { mutableStateOf<String?>(null) }
        var showContextSheet by remember { mutableStateOf(false) }
        val showQuotaSheet = remember { mutableStateOf(false) }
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

        // 点消息里的文件：没有存储权限时先按系统流程申请，拿到后自动重试，不用 root
        var pendingOpenFile by remember { mutableStateOf<String?>(null) }
        var showAllFilesHint by remember { mutableStateOf(false) }
        val storagePermLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions(),
        ) { result ->
            val target = pendingOpenFile
            pendingOpenFile = null
            if (target == null) return@rememberLauncherForActivityResult
            if (result.values.any { it }) {
                if (!openLocalFile(ctx, target) && !hasAllFilesAccess()) showAllFilesHint = true
            } else {
                showToast("没有存储权限，打不开这个文件")
            }
        }

        fun tryOpenFile(raw: String) {
            val trimmed = raw.trim()
            val missing = missingStoragePermissions(ctx)
            if (missing.isNotEmpty()) {
                // 首次点文件：走系统权限框；授权结果在 storagePermLauncher 里接着打开
                pendingOpenFile = trimmed
                storagePermLauncher.launch(missing.toTypedArray())
                return
            }
            if (openLocalFile(ctx, trimmed)) return
            if (!hasAllFilesAccess()) {
                // Android 11+ 读下载目录里的文档要用户在设置里给「所有文件访问」
                pendingOpenFile = trimmed
                showAllFilesHint = true
                return
            }
            val display = trimmed.removePrefix("file://")
            clipboard.setText(AnnotatedString(display))
            showToast("打不开该文件，已复制路径: ${display.substringAfterLast('/')}")
        }
        val safeUriHandler = remember(ctx) {
            object : UriHandler {
                override fun openUri(uri: String) {
                    val trimmed = uri.trim()
                    if (trimmed.startsWith("http://", ignoreCase = true) ||
                        trimmed.startsWith("https://", ignoreCase = true)
                    ) {
                        val ok = runCatching {
                            ctx.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(trimmed))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }.isSuccess
                        if (!ok) {
                            clipboard.setText(AnnotatedString(trimmed))
                            showToast("无法打开链接，已复制")
                        }
                    } else {
                        // 本地文件：交给系统用对应 App 打开（mp4 → 播放器，docx → WPS…）
                        tryOpenFile(trimmed)
                    }
                }
            }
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

        fun addAttachments(uris: List<Uri>) {
            if (uris.isEmpty()) return
            var skippedLarge = false
            var hitLimit = false
            for (u in uris) {
                if (attachments.size >= 8) {
                    hitLimit = true
                    break
                }
                val size = runCatching {
                    ctx.contentResolver.query(u, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                        if (c.moveToFirst()) c.getLong(0) else -1L
                    } ?: -1L
                }.getOrDefault(-1L)
                if (size > 20L * 1024 * 1024) {
                    skippedLarge = true
                    continue
                }
                attachments.add(u)
            }
            when {
                hitLimit -> showToast("最多 8 个附件")
                skippedLarge -> showToast("文件过大，未添加")
            }
        }

        val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(8)) { uris: List<Uri> ->
            addAttachments(uris)
        }

        val pickFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
            addAttachments(uris)
        }

        val takePicture = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
            val u = cameraOutputUri
            if (ok && u != null) addAttachments(listOf(u))
        }

        LaunchedEffect(s.currentId) {
            if (s.turns.isNotEmpty()) {
                listState.scrollToItem(s.turns.lastIndex)
            }
        }

        LaunchedEffect(listState) {
            snapshotFlow {
                val last = s.turns.lastOrNull()
                Triple(s.turns.size, last?.text?.length ?: 0, last?.tools?.size ?: 0)
            }.collectLatest { (size, _, _) ->
                if (size > 0 && isAtBottom) {
                    delay(40)
                    listState.scrollToItem(size - 1)
                }
            }
        }

        val density = LocalDensity.current
        val screenWidthDp = LocalConfiguration.current.screenWidthDp.dp
        val drawerPanelWidthPx = with(density) { (screenWidthDp * 0.76f).coerceAtMost(320.dp).toPx() }
        val drawerProgress = remember { Animatable(0f) }
        var bottomBarHeightPx by remember { mutableStateOf(0) }
        var topBarHeightPx by remember { mutableStateOf(0) }
        LaunchedEffect(drawerOpen) {
            drawerProgress.animateTo(
                targetValue = if (drawerOpen) 1f else 0f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                ),
            )
        }

        CompositionLocalProvider(LocalUriHandler provides safeUriHandler) {
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(drawerPanelWidthPx) {
                    var lastDrag = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { lastDrag = 0f },
                        onDragEnd = {
                            val targetOpen = if (lastDrag > 12f) {
                                true
                            } else if (lastDrag < -12f) {
                                false
                            } else {
                                drawerProgress.value > 0.35f
                            }
                            drawerOpen = targetOpen
                            scope.launch {
                                drawerProgress.animateTo(
                                    targetValue = if (targetOpen) 1f else 0f,
                                    animationSpec = spring(
                                        dampingRatio = Spring.DampingRatioNoBouncy,
                                        stiffness = Spring.StiffnessMediumLow,
                                    ),
                                )
                            }
                        },
                        onDragCancel = {
                            val targetOpen = drawerProgress.value > 0.35f
                            drawerOpen = targetOpen
                            scope.launch {
                                drawerProgress.animateTo(if (targetOpen) 1f else 0f)
                            }
                        },
                    ) { _, dragAmount ->
                        if (drawerProgress.value > 0f || dragAmount > 0f) {
                            lastDrag = dragAmount
                            val next = (drawerProgress.value + dragAmount / drawerPanelWidthPx).coerceIn(0f, 1f)
                            scope.launch { drawerProgress.snapTo(next) }
                        }
                    }
                },
        ) {
            // 页面整体的采样源：给「回到最新」按钮和顶部 toast 胶囊采背景
            val pageBackdrop = rememberCouiBackdrop()
            Scaffold(
                modifier = Modifier
                    .imePadding()
                    .couiBackdrop(pageBackdrop),
                topBar = {
                    val currentTitle = s.sessions
                        .firstOrNull { it.id == s.currentId }
                        ?.title
                        ?.ifBlank { "新对话" }
                        ?: "新对话"
                    val modelLabel = remember(s.model) {
                        val (family, tier) = splitModelFamilyAndTier(s.model)
                        if (tier.isBlank()) family else "$family $tier"
                    }
                    ChatTopBarSection(
                        modifier = Modifier.onSizeChanged { topBarHeightPx = it.height },
                        title = currentTitle,
                        modelName = modelLabel,
                        quotaText = s.quota,
                        dark = dark,
                        showTopMenu = showTopMenu,
                        onOpenDrawer = { drawerOpen = true },
                        onOpenModelPicker = { modelPicker = true },
                        onShowTopMenuChange = { showTopMenu = it },
                        onNewSession = { s.newSession() },
                        onOpenTerminal = { subPage = "terminal" },
                        onOpenBrowser = { subPage = "browser" },
                        onOpenQuotaSheet = { showQuotaSheet.value = true },
                    )
                },
                bottomBar = {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .onSizeChanged { bottomBarHeightPx = it.height },
                    ) {
                        // 底栏背景用 COUI 的模糊容器 TopAppBarSurface（文档里的"可自由排版的背景容器"）。
                        // 它把模糊与不透明渐变都锚在"自身上下沿"，对底栏是反的：
                        // 外层纵向翻转一次，模糊才会落在栏位顶边、底色落在底部 composer 那一侧。
                        Box(
                            Modifier
                                .matchParentSize()
                                .graphicsLayer { scaleY = -1f },
                        ) {
                            TopAppBarSurface(
                                modifier = Modifier.fillMaxSize(),
                                gradientColor = cs.background,
                                fadeHeight = 96.dp,
                                useCouiBlur = true,
                                dark = dark,
                            ) {
                                Box(Modifier.fillMaxSize()) {}
                            }
                        }
                        Column(
                            Modifier.fillMaxWidth(),
                        ) {
                        AnimatedVisibility(
                            visible = attachments.isNotEmpty(),
                            enter = fadeIn(tween(150)) + slideInVertically(tween(150)) { it / 2 },
                            exit = fadeOut(tween(120)),
                        ) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState())
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                attachments.forEachIndexed { idx, uri ->
                                    val mime = remember(uri) {
                                        runCatching { ctx.contentResolver.getType(uri) }.getOrNull().orEmpty()
                                    }
                                    if (mime.startsWith("image/", ignoreCase = true)) {
                                        PendingThumb(uri) { attachments.removeAt(idx) }
                                    } else {
                                        PendingFileChip(uri, ctx) { attachments.removeAt(idx) }
                                    }
                                }
                            }
                        }
                        val hasInput = input.text.isNotBlank() || attachments.isNotEmpty()
                        val errColor = CouiDestructive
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
                        // 输入栏操作行（附件 / 上下文 / 发送）：API 34 组件与低版本自绘共用
                        val chatActionRow: @Composable () -> Unit = {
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
                                        tint = Color.Unspecified,
                                        modifier = Modifier.size(19.dp),
                                    )
                                    Menu(
                                        expanded = showAttachMenu,
                                        onDismissRequest = { showAttachMenu = false },
                                        items = listOf(
                                            CouiMenuItem("image", "相册"),
                                            CouiMenuItem("file", "文件"),
                                            CouiMenuItem("camera", "拍照"),
                                        ),
                                        onItemClick = { clicked ->
                                            showAttachMenu = false
                                            when (clicked.value) {
                                                "image" -> pickImage.launch(
                                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                                )
                                                "file" -> pickFiles.launch(arrayOf("*/*"))
                                                "camera" -> {
                                                    runCatching {
                                                        val dir = File(ctx.cacheDir, "attachments").apply { mkdirs() }
                                                        val f = File(dir, "cam_${System.currentTimeMillis()}.jpg")
                                                        val u = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", f)
                                                        cameraOutputUri = u
                                                        takePicture.launch(u)
                                                    }.onFailure {
                                                        showToast("无法打开相机")
                                                    }
                                                }
                                            }
                                        },
                                    )
                                }
                                Spacer(Modifier.weight(1f))
                                val limit = s.contextLimit.coerceAtLeast(1)
                                val ratio = (s.contextUsed.toFloat() / limit.toFloat()).coerceIn(0f, 1f)
                                val pct = (ratio * 100).toInt()
                                if (pct >= 3) {
                                    val warn = ratio >= 0.78f
                                    val ringColor = if (warn) errColor else cs.accent
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .size(38.dp)
                                            .pressBounce { showContextSheet = true },
                                    ) {
                                        Canvas(Modifier.size(34.dp)) {
                                            val stroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                                            drawArc(
                                                color = cs.outlineVariant.copy(alpha = 0.35f),
                                                startAngle = 0f,
                                                sweepAngle = 360f,
                                                useCenter = false,
                                                style = stroke,
                                            )
                                            drawArc(
                                                color = ringColor,
                                                startAngle = -90f,
                                                sweepAngle = (ratio * 360f).coerceAtLeast(10f),
                                                useCenter = false,
                                                style = stroke,
                                            )
                                        }
                                        androidx.compose.material3.Text(
                                            text = "${pct}%",
                                            color = if (warn) errColor else cs.onSurfaceVariant,
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                        )
                                    }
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
                                                    .clip(CouiShape(3.dp, 3f))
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
                        if (Build.VERSION.SDK_INT >= 34) {
                            // 上下文用量环：装饰内容，交给 footer
                            val composerContextRing: @Composable () -> Unit = {
                                val limit = s.contextLimit.coerceAtLeast(1)
                                val ratio = (s.contextUsed.toFloat() / limit).coerceIn(0f, 1f)
                                val pct = (ratio * 100).toInt()
                                if (pct >= 3) {
                                    val warn = ratio >= 0.78f
                                    val ringColor = if (warn) errColor else cs.accent
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .size(38.dp)
                                            .pressBounce { showContextSheet = true },
                                    ) {
                                        Canvas(Modifier.size(34.dp)) {
                                            val stroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
                                            drawArc(
                                                color = cs.outlineVariant.copy(alpha = 0.35f),
                                                startAngle = 0f,
                                                sweepAngle = 360f,
                                                useCenter = false,
                                                style = stroke,
                                            )
                                            drawArc(
                                                color = ringColor,
                                                startAngle = -90f,
                                                sweepAngle = (ratio * 360f).coerceAtLeast(10f),
                                                useCenter = false,
                                                style = stroke,
                                            )
                                        }
                                        androidx.compose.material3.Text(
                                            text = "${pct}%",
                                            color = if (warn) errColor else cs.onSurfaceVariant,
                                            fontSize = 12.sp,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                            // 运行态：库里没有停止动作的语义色，这里保留自绘红色停止键，
                            // 触摸区做成 48dp 与库 action 对齐，避免两种状态位置跳动
                            val composerStopButton: @Composable () -> Unit = {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(48.dp)
                                        .pressBounce { s.stop() },
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(CircleShape)
                                            .background(errColor),
                                    ) {
                                        Box(
                                            Modifier
                                                .size(12.dp)
                                                .clip(CouiShape(3.dp, 3f))
                                                .background(Color.White),
                                        )
                                    }
                                }
                            }
                            CouiChatComposer(
                                modifier = Modifier.fillMaxWidth().navigationBarsPadding(),
                                state = input,
                                placeholder = when {
                                    s.running -> "正在跑，可排队..."
                                    s.isPaused -> "已暂停，输入新指令继续..."
                                    attachments.isNotEmpty() -> "已附 ${attachments.size} 项..."
                                    else -> "输入指令或问题..."
                                },
                                // 操作行：附件由库画在左，发送/停止由库画在右，
                                // 中间留给装饰内容（上下文用量环）
                                footerLeadingAction = CouiMessageInputAction(
                                    icon = rememberVectorPainter(CouiIcons.Outlined.Add),
                                    contentDescription = "添加附件",
                                    onClick = { showAttachMenu = true },
                                ),
                                footerPrimaryAction = if (s.running) {
                                    CouiMessageInputAction(
                                        icon = rememberVectorPainter(CouiIcons.Outlined.Close),
                                        contentDescription = "停止",
                                        onClick = { s.stop() },
                                    )
                                } else {
                                    CouiMessageInputAction(
                                        icon = rememberVectorPainter(CouiIcons.Filled.Send),
                                        contentDescription = "发送",
                                        onClick = { submit(s, input, attachments.toList()) { attachments.clear() } },
                                        enabled = hasInput,
                                    )
                                },
                                footer = {
                                    // 固定 36dp 行高：上下文环不足 3% 不显示时，操作行高度也不跳
                                    Box(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 10.dp)) {
                                        Row(
                                            Modifier.fillMaxWidth().heightIn(min = 36.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Spacer(Modifier.weight(1f))
                                            composerContextRing()
                                        }
                                    }
                                },
                                onSubmit = { submit(s, input, attachments.toList()) { attachments.clear() } },
                            )
                            if (showAttachMenu) {
                                // 底部面板 + COUI 标准列表行：这里是「点一次就执行」，
                                // 不是「记住选中项」，所以不用带单选圆点的 SingleChoiceDialog
                                Dialog(
                                    onDismissRequest = { showAttachMenu = false },
                                    title = "添加附件",
                                    confirmAction = CouiDialogAction(
                                        "取消",
                                        onClick = { showAttachMenu = false },
                                    ),
                                    placement = CouiDialogPlacement.Bottom,
                                ) {
                                    val onPick: (String) -> Unit = { picked ->
                                        showAttachMenu = false
                                        when (picked) {
                                            "image" -> pickImage.launch(
                                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                            )
                                            "file" -> pickFiles.launch(arrayOf("*/*"))
                                            "camera" -> {
                                                runCatching {
                                                    val dir = File(ctx.cacheDir, "attachments").apply { mkdirs() }
                                                    val f = File(dir, "cam_${System.currentTimeMillis()}.jpg")
                                                    val u = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", f)
                                                    cameraOutputUri = u
                                                    takePicture.launch(u)
                                                }.onFailure {
                                                    showToast("无法打开相机")
                                                }
                                            }
                                        }
                                    }
                                    Item(
                                        title = { Text(text = "相册", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
                                        onClick = { onPick("image") },
                                    )
                                    Divider()
                                    Item(
                                        title = { Text(text = "文件", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
                                        onClick = { onPick("file") },
                                    )
                                    Divider()
                                    Item(
                                        title = { Text(text = "拍照", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
                                        onClick = { onPick("camera") },
                                    )
                                }
                            }
                        } else {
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
                                                    s.isPaused -> "已暂停，输入新指令继续..."
                                                    attachments.isNotEmpty() -> "已附 ${attachments.size} 项..."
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
                            chatActionRow()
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
                            .padding(
                                top = maxOf(padding.calculateTopPadding(), with(density) { topBarHeightPx.toDp() }),
                                bottom = maxOf(padding.calculateBottomPadding(), with(density) { bottomBarHeightPx.toDp() }),
                            ),
                        onPickPrompt = { p -> s.send(p, emptyList()) },
                    )
                } else {
                    val overscroll = rememberCouiOverscrollEffect()
                    val measuredBottomDp = with(density) { bottomBarHeightPx.toDp() }
                    val measuredTopDp = with(density) { topBarHeightPx.toDp() }
                    // 「回到最新」按钮要按 COUI 浮动按钮（TopAppBarButton）绘制，它必须从正文采样背景，
                    // 这里给正文单独录一份 backdrop，按钮作为兄弟节点采样（按钮自身不在采样范围内）。
                    val listBackdrop = rememberCouiBackdrop()
                    // 要让顶栏/底栏的模糊有内容可糊，正文必须能从两条栏位下面滚过，
                    // 所以这里回到 contentPadding（真实内缩会让栏位底下永远只有纯色）。
                    Box(
                        Modifier
                            .fillMaxSize(),
                    ) {
                        LazyColumn(
                            state = listState,
                            overscrollEffect = overscroll,
                            modifier = Modifier
                                .fillMaxSize()
                                .couiBackdrop(listBackdrop),
                            contentPadding = PaddingValues(
                                // 顶栏胶囊是实心白卡，正文贴太近会像被"切一刀"，
                                // 这里多留 8dp 呼吸位（内容仍可从栏下滚过，模糊照常生效）
                                top = maxOf(padding.calculateTopPadding(), measuredTopDp) + 20.dp,
                                bottom = maxOf(padding.calculateBottomPadding(), measuredBottomDp) + 16.dp,
                            ),
                        ) {
                            itemsIndexed(
                                items = s.turns,
                                key = { i, turn -> "${i}_${turn.role}" },
                                contentType = { _, turn -> turn.role },
                            ) { i, turn ->
                                Box(
                                    modifier = Modifier.fillMaxWidth(),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Box(Modifier.fillMaxWidth().widthIn(max = 720.dp)) {
                                        TurnRow(
                                            turn = turn,
                                            turnIndex = i,
                                            fontScale = s.fontScale,
                                            onCopy = { copy(stripNextTag(turn.text)) },
                                            onCopyBlock = { copy(it) },
                                            onToggleTool = { ti -> s.toggleTool(i, ti) },
                                            onEdit = { editTarget = i to turn.text },
                                            onDelete = { deleteTurnTarget = i },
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
                                            onOpenModelPicker = { modelPicker = true },
                                        )
                                    }
                                }
                            }
                        }
                        AnimatedVisibility(
                            visible = !isAtBottom && s.turns.isNotEmpty(),
                            enter = fadeIn(tween(150)) + scaleIn(initialScale = 0.85f),
                            exit = fadeOut(tween(120)) + scaleOut(targetScale = 0.85f),
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(
                                    end = 16.dp,
                                    bottom = maxOf(padding.calculateBottomPadding(), measuredBottomDp) + 14.dp,
                                ),
                        ) {
                            ScrollToBottomButton(
                                dark = dark,
                                backdrop = listBackdrop,
                                onClick = {
                                    scope.launch {
                                        if (s.turns.isNotEmpty()) {
                                            listState.animateScrollToItem(s.turns.lastIndex)
                                        }
                                    }
                                },
                            )
                        }
                    }
                }
            }

            if (showAllFilesHint) {
                Dialog(
                    onDismissRequest = { showAllFilesHint = false; pendingOpenFile = null },
                    title = "需要存储权限",
                    message = "要打开「下载」目录里的文件，需要在系统设置里允许本应用访问所有文件。",
                    dismissAction = CouiDialogAction(
                        "取消",
                        onClick = { showAllFilesHint = false; pendingOpenFile = null },
                    ),
                    confirmAction = CouiDialogAction(
                        text = "去设置",
                        style = CouiButtonStyle.Primary,
                        onClick = {
                            showAllFilesHint = false
                            openAllFilesSetting(ctx)
                        },
                    ),
                )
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
                drawerProgress = drawerProgress,
                panelWidthPx = drawerPanelWidthPx,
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
                        val resent = s.editTurnText(idx, newText)
                        if (!resent) showToast("已更新，未重发")
                        editTarget = null
                    },
                )
            }

            deleteTurnTarget?.let { idx ->
                Dialog(
                    onDismissRequest = { deleteTurnTarget = null },
                    title = "删除这条消息？",
                    dismissAction = CouiDialogAction("取消", onClick = { deleteTurnTarget = null }),
                    confirmAction = CouiDialogAction(
                        text = "删除",
                        style = CouiButtonStyle.Primary,
                        onClick = {
                            s.deleteTurn(idx)
                            deleteTurnTarget = null
                        },
                    ),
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

            if (showQuotaSheet.value) {
                QuotaBottomSheet(
                    visible = showQuotaSheet,
                    quotaText = s.quota,
                    detail = s.quotaDetail,
                    onRefresh = { done -> s.refreshQuotaAsync(done) },
                )
            }

            s.pendingPerm?.let { perm ->
                PermissionBottomSheet(
                    perm = perm,
                    s = s,
                    onCopy = { copy(it) },
                )
            }

            TopToastCapsule(
                message = toastMsg,
                modifier = Modifier.align(Alignment.TopCenter),
                backdrop = pageBackdrop,
                dark = dark,
            )

            AnimatedContent(
                targetState = subPage,
                transitionSpec = {
                    if (targetState != null) {
                        (slideInHorizontally(tween(240)) { it / 3 } + fadeIn(tween(180))) togetherWith
                            fadeOut(tween(120))
                    } else {
                        fadeIn(tween(120)) togetherWith
                            (slideOutHorizontally(tween(220)) { it / 3 } + fadeOut(tween(180)))
                    }
                },
                label = "subPageNav",
            ) { page ->
                when (page) {
                    "terminal" -> TerminalScreen(onBack = { subPage = null })
                    "browser" -> BrowserScreen(onBack = { subPage = null })
                    else -> Unit
                }
            }
        }
        }
    }
}
/**
 * 「回到最新」浮动按钮：按 COUI 浮动按钮规范走 `TopAppBarButton`
 * （两层混色材质 + 边光 + 物理按压反馈 + 按下拖拽接管），
 * 不再是自绘的「白圆 + 灰描边 + 蓝色 ↓ 字符」。
 *
 * API 34 以下退到同形状的胶囊圆钮，避免 `@RequiresApi(34)` 崩溃
 * （与顶栏 ChatBarButton 用的是同一套降级策略）。
 */
@Composable
private fun ScrollToBottomButton(
    dark: Boolean,
    backdrop: CouiBackdrop,
    onClick: () -> Unit,
) {
    val cs = CouiTheme.colorScheme
    // 蓝色底 + 白色箭头：底色交给 COUI 的浮动材质（CouiFabDefaults.material），
    // 材质、边光、投影、按压回弹仍由库渲染，不是手绘圆盘
    val baseStyle = CouiTopAppBarButtonDefaults.style(dark = dark)
    val fabStyle = remember(baseStyle, dark, cs.accent) {
        baseStyle.copy(
            material = { CouiFabDefaults.material(cs.accent.copy(alpha = 0.92f), dark) },
            contentColor = Color.White,
        )
    }
    if (Build.VERSION.SDK_INT >= 34) {
        TopAppBarButton(
            onClick = onClick,
            backdrop = backdrop,
            style = fabStyle,
        ) {
            Icon(
                imageVector = CouiIcons.Outlined.Next,
                contentDescription = "回到最新",
                tint = Color.White,
                modifier = Modifier
                    .size(24.dp)
                    .graphicsLayer { rotationZ = 90f },
            )
        }
    } else {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CouiCapsuleShape)
                .background(cs.accent)
                .clickable { onClick() },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = CouiIcons.Outlined.Next,
                contentDescription = "回到最新",
                tint = Color.White,
                modifier = Modifier
                    .size(24.dp)
                    .graphicsLayer { rotationZ = 90f },
            )
        }
    }
}
