package com.agyapp.client

import com.itos.coui.messageinput.CouiMessageInputAction
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

import android.app.Activity
import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.speech.RecognizerIntent
import android.view.Surface
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import android.provider.OpenableColumns
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.calculateTargetValue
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.scrollBy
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
import com.itos.coui.icon.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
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
import com.itos.coui.motion.couiScaleVisibility
import com.itos.coui.motion.rememberCouiScaleVisibility
import com.itos.coui.icons.CouiIcons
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
import com.itos.coui.backdrop.CouiBackdrop
import com.itos.coui.backdrop.couiBackdrop
import com.itos.coui.backdrop.rememberCouiBackdrop
import com.itos.coui.shape.CouiCapsuleShape
import com.itos.coui.floatingactionbutton.CouiFabDefaults
import com.itos.coui.floatingactionbutton.Fab
import androidx.compose.ui.graphics.vector.rememberVectorPainter

@Composable
fun AgyScreen(
    s: AgySession,
    onOpenSettings: () -> Unit,
) {
    val dark = s.resolveDarkTheme(isSystemInDarkTheme())
    val view = LocalView.current
    // 键盘只顶起输入栏：聊天页期间窗口不 resize（adjustNothing），IME 高度由底栏自己的 WindowInsets.ime 占位处理
    val chatWindow = (view.context as? android.app.Activity)?.window
    DisposableEffect(chatWindow) {
        val w = chatWindow
        val prev = w?.attributes?.softInputMode
        fun applyAdjustNothing() {
            val win = w ?: return
            val p = win.attributes
            val cur = p.softInputMode and android.view.WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST
            if (cur == android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING) return
            p.softInputMode = (p.softInputMode and android.view.WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST.inv()) or
                android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
            win.attributes = p
        }
        applyAdjustNothing()
        // COUI MessageInputBar 内部的 ConfigureCouiImeWindow() 会在同一轮组合/布局的 Effect 阶段把窗口改回
        // ADJUST_RESIZE（它在我们之后执行），这里在下一消息队列再改回 NOTHING，并用全局布局监听兜底。
        w?.decorView?.post { applyAdjustNothing() }
        val decor = w?.decorView
        val layoutListener = android.view.ViewTreeObserver.OnGlobalLayoutListener { applyAdjustNothing() }
        decor?.viewTreeObserver?.addOnGlobalLayoutListener(layoutListener)
        onDispose {
            runCatching { decor?.viewTreeObserver?.removeOnGlobalLayoutListener(layoutListener) }
            if (w != null && prev != null) {
                w.attributes = w.attributes.apply { softInputMode = prev }
            }
        }
    }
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
        // 全文搜索命中某条消息后，切会话并滚到那一条
        var jumpTurn by remember { mutableStateOf<Int?>(null) }
        val searchVisible = remember { mutableStateOf(false) }
        val globalSearchVisible = remember { mutableStateOf(false) }
        val scope = rememberCoroutineScope()

        var drawerOpen by remember { mutableStateOf(false) }
        var subPage by remember { mutableStateOf<String?>(null) }
        var webZoom by remember { mutableStateOf<WebViewZoomRequest?>(null) }
        var pendingLink by remember { mutableStateOf<String?>(null) }
        var showTopMenu by remember { mutableStateOf(false) }
        val modelPickerState = remember { mutableStateOf(false) }
        var modelPicker by modelPickerState
        // 浮层开关统一收进 ChatOverlayState，对话框的渲染也搬到 ChatOverlays.kt
        val overlays = remember { ChatOverlayState() }
        val attachments = remember { mutableStateListOf<Uri>() }
        var showAttachMenu by remember { mutableStateOf(false) }
        var subagentDefs by remember { mutableStateOf<List<SubagentDef>>(emptyList()) }
        var showSubagentPicker by remember { mutableStateOf(false) }
        var subagentPicked by remember { mutableStateOf<SubagentDef?>(null) }
        LaunchedEffect(s.vdispShowEvent) {
            if (s.vdispShowEvent > 0) overlays.showVdispCard = true
        }
        var cameraOutputUri by remember { mutableStateOf<Uri?>(null) }
        var listening by remember { mutableStateOf(false) }
        var voiceTick by remember { mutableStateOf(0) }
        var toastMsg by remember { mutableStateOf<String?>(null) }
        var multiSelect by remember { mutableStateOf(false) }
        val multiSelected = remember { mutableStateListOf<Int>() }
        val promptTemplates = remember { PromptTemplateStore.load(ctx) }


        LaunchedEffect(Unit) {
            withContext(Dispatchers.IO) {
                runCatching {
                    s.workspaces.map { it.host }.distinct().forEach { h -> s.ensureWorkspaceDocs(h) }
                }
            }
        }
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
        androidx.compose.runtime.DisposableEffect(s.currentId) {
            val sid = s.currentId
            onDispose {
                if (sid != null) {
                    val latest = input.text.toString()
                    AppPrefs.saveDraft(ctx, sid, latest)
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

        // 复制 / 打开文件 / 附件这些副作用搬进了 ChatActions
        val actions = remember(ctx, clipboard) { ChatActions(ctx, clipboard) }
        SideEffect { actions.onToast = { msg -> showToast(msg) } }
        val storagePermLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions(),
        ) { result ->
            actions.onStoragePermissionResult(result.values.any { it })
        }

        fun tryOpenFile(raw: String) =
            actions.openFile(raw) { missing -> storagePermLauncher.launch(missing) }
        val rawUriHandler = remember(actions) {
            actions.uriHandler { missing -> storagePermLauncher.launch(missing) }
        }
        val safeUriHandler = remember(rawUriHandler) {
            object : UriHandler {
                override fun openUri(uri: String) {
                    val t = uri.trim()
                    if (t.startsWith("http://", true) || t.startsWith("https://", true)) {
                        pendingLink = t
                    } else {
                        rawUriHandler.openUri(uri)
                    }
                }
            }
        }

        // 兜底：任何浮层开着时，返回键只关闭最上面那层，绝不退出应用。
        // 各个浮层内部（BottomSheet / Dialog / 抽屉 / 大图）也有自己的处理，这里是漏网之鱼的保险。
        val hasOverlay = multiSelect || overlays.previewImage != null ||
            actions.showAllFilesHint ||
            overlays.renameTarget != null ||
            overlays.deleteTarget != null ||
            overlays.editTarget != null ||
            overlays.deleteTurnTarget != null ||
            overlays.diffPreview != null ||
            overlays.showPersonaSheet ||
            overlays.showVdispCard ||
            overlays.showQuotaSheet.value ||
            modelPickerState.value ||
            searchVisible.value ||
            globalSearchVisible.value ||
            subPage != null ||
            showAttachMenu ||
            drawerOpen
        BackHandler(enabled = hasOverlay) {
            when {
                multiSelect -> {
                    multiSelect = false
                    multiSelected.clear()
                }
                overlays.previewImage != null -> overlays.previewImage = null
                actions.showAllFilesHint -> actions.dismissAllFilesHint()
                overlays.renameTarget != null -> overlays.renameTarget = null
                overlays.deleteTarget != null -> overlays.deleteTarget = null
                overlays.editTarget != null -> overlays.editTarget = null
                overlays.deleteTurnTarget != null -> overlays.deleteTurnTarget = null
                overlays.diffPreview != null -> overlays.diffPreview = null
                overlays.showPersonaSheet -> overlays.showPersonaSheet = false
                overlays.showVdispCard -> overlays.showVdispCard = false
                overlays.showQuotaSheet.value -> overlays.showQuotaSheet.value = false
                modelPickerState.value -> modelPickerState.value = false
                searchVisible.value -> searchVisible.value = false
                globalSearchVisible.value -> globalSearchVisible.value = false
                showAttachMenu -> showAttachMenu = false
                subPage != null -> subPage = null
                drawerOpen -> drawerOpen = false
            }
        }

        val isAtBottom by remember {
            derivedStateOf {
                val info = listState.layoutInfo
                // 首帧列表还没测量完，visibleItemsInfo 为空。原实现把 last 兜底成 0，
                // 于是「0 >= lastIndex-1」在长会话里为假，被判成「不在底部」，
                // 「回到最新」按钮会闪一下。未测量时按「在底部」处理。
                if (info.visibleItemsInfo.isEmpty()) {
                    true
                } else {
                    val last = info.visibleItemsInfo.lastOrNull()?.index ?: 0
                    s.turns.isEmpty() || last >= (s.turns.lastIndex - 1).coerceAtLeast(0)
                }
            }
        }

        val copy: (String) -> Unit = remember(actions) { { text -> actions.copy(text) } }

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

        fun addAttachments(uris: List<Uri>) = actions.addAttachments(attachments, uris)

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

        val launchCameraTakePicture: () -> Unit = {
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

        val cameraPermLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission(),
        ) { granted ->
            if (granted) {
                launchCameraTakePicture()
            } else {
                showToast("未授予相机权限，无法拍照")
            }
        }

        val imagePermLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.RequestMultiplePermissions(),
        ) {
            pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }

        // 附件菜单项：和顶栏「更多」同款 COUI Menu，带图标
        val attachMenuItems = listOf(
            CouiMenuItem("image", "相册", icon = CouiIcons.Outlined.Album),
            CouiMenuItem("file", "文件", icon = CouiIcons.Filled.ScanDocument),
            CouiMenuItem("camera", "拍照", icon = CouiIcons.Outlined.Camera),
            CouiMenuItem("paste", "粘贴图片", icon = CouiIcons.Outlined.Photo),
            CouiMenuItem("subagent", "派发子代理", icon = CouiIcons.Filled.Users),
        )

        // 「+」菜单与低版本操作行共用的分发逻辑
        val pickAttachment: (String) -> Unit = { picked ->
            showAttachMenu = false
            when (picked) {
                "image" -> {
                    val perm = if (Build.VERSION.SDK_INT >= 33) {
                        Manifest.permission.READ_MEDIA_IMAGES
                    } else {
                        Manifest.permission.READ_EXTERNAL_STORAGE
                    }
                    if (ContextCompat.checkSelfPermission(ctx, perm) == PackageManager.PERMISSION_GRANTED) {
                        pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    } else {
                        imagePermLauncher.launch(arrayOf(perm))
                    }
                }
                "file" -> pickFiles.launch(arrayOf("*/*"))
                "camera" -> {
                    if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                        launchCameraTakePicture()
                    } else {
                        cameraPermLauncher.launch(Manifest.permission.CAMERA)
                    }
                }
                "subagent" -> {
                    scope.launch {
                        val host = s.workspaces.getOrNull(s.workIndex)?.host
                        val defs = withContext(Dispatchers.IO) {
                            runCatching { SubagentStore.list(ctx, host) }.getOrDefault(emptyList())
                        }
                        if (defs.isEmpty()) {
                            showToast("暂无子代理定义，可在 设置 → 子代理 里新建")
                        } else {
                            subagentDefs = defs
                            showSubagentPicker = true
                        }
                    }
                }
                "paste" -> {
                    runCatching {
                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                        val clip = cm.primaryClip
                        val item = if (clip != null && clip.itemCount > 0) clip.getItemAt(0) else null
                        val uri = item?.uri
                        if (uri != null) {
                            addAttachments(listOf(uri))
                        } else {
                            showToast("剪贴板里没有图片")
                        }
                    }.onFailure { showToast("读取剪贴板失败") }
                }
            }
        }

        var bottomBarHeightPx by remember { mutableStateOf(0) }
        var topBarHeightPx by remember { mutableStateOf(0) }
        // 贴底状态：默认贴底；用户手动往上滑才解除，滑回「真正的底部」才恢复。
        var stickToBottom by remember { mutableStateOf(true) }
        /** 冷启动首次定位到底部已完成（用于遮住首帧，避免闪一下顶部）。 */
        var initialBottomDone by remember { mutableStateOf(false) }
        // 程序自己滚动期间置位：scrollToItem/scrollBy 也会把 isScrollInProgress 置成 true，
        // 不屏蔽的话状态机会把「自动跟随」误判成「用户上滑」或者反过来。
        val autoScrolling = remember { java.util.concurrent.atomic.AtomicBoolean(false) }
        LaunchedEffect(s.currentId, s.sessionsLoaded) {
            if (!s.sessionsLoaded) return@LaunchedEffect
            stickToBottom = true
            if (s.turns.isEmpty()) {
                initialBottomDone = true
                return@LaunchedEffect
            }
            autoScrolling.set(true)
            try {
                // 冷启动/切会话时 LazyColumn 可能还没完成首帧测量：等 layoutInfo 里出现条目再滚（最多等 1 秒）
                withTimeoutOrNull(1000L) {
                    snapshotFlow { listState.layoutInfo.totalItemsCount }.first { it > 0 }
                }
                listState.scrollToItem(s.turns.lastIndex)
                // scrollToItem 只把最后一条的顶部对齐视口顶，最后一条比屏幕高时还没到底；
                // 再滚到真正的末尾（scrollBy 会按可滚动范围自动夹紧）
                listState.scrollBy(200_000f)
                // Markdown 异步解析 / 图片 / WebView 卡片高度可能晚几帧才稳定，稍后再补一次
                delay(120)
                listState.scrollBy(200_000f)
            } finally {
                // 等滚动状态稳定再放开标志，避免残留 isScrollInProgress 被状态机误判为用户上滑
                withTimeoutOrNull(300L) { snapshotFlow { listState.isScrollInProgress }.first { !it } }
                autoScrolling.set(false)
            }
            initialBottomDone = true
        }
        LaunchedEffect(initialBottomDone) {
            if (initialBottomDone) s.startupChatReady = true
        }

        LaunchedEffect(listState) {
            snapshotFlow {
                listState.isScrollInProgress to listState.canScrollForward
            }.collect { (scrolling, canForward) ->
                if (autoScrolling.get()) return@collect
                when {
                    // 用户手势往上拖（内容还能往下滚）→ 解除贴底
                    scrolling && canForward -> stickToBottom = false
                    // 已经真正贴到最底（没有可滚内容了）→ 恢复贴底
                    !canForward -> stickToBottom = true
                }
            }
        }

        // 内容变化（新消息 / 流式文本 / 工具调用 / 报错卡片出现）时，只要处于贴底状态就滚到底部。
        // 关键：这些长度读取必须放在 snapshotFlow 里——写在 LaunchedEffect 的 key 里会让整张 AgyScreen
        // 在每个流式 flush 都重组（顶栏/底栏/overlay lambda 全部重建），是流式卡顿的主因。
        LaunchedEffect(s.currentId, s.sessionsLoaded, listState) {
            snapshotFlow {
                val t = s.turns.lastOrNull()
                listOf(
                    s.turns.size,
                    t?.text?.length ?: 0,
                    t?.thoughtText?.length ?: 0,
                    t?.tools?.size ?: 0,
                    t?.status,
                    bottomBarHeightPx,
                )
            }.collect {
                if (s.turns.isEmpty()) return@collect
                if (!stickToBottom) return@collect
                // 用户正在手动拖拽/惯性滚动时不抢他的位置
                if (listState.isScrollInProgress && !autoScrolling.get()) return@collect
                // 等新内容完成一次测量后再滚，否则报错卡片/新气泡高度还没成型，滚不到真正的底部
                delay(60)
                if (!stickToBottom) return@collect
                withTimeoutOrNull(500L) { snapshotFlow { listState.layoutInfo.totalItemsCount }.first { it > 0 } }
                autoScrolling.set(true)
                try {
                    listState.scrollToItem(s.turns.lastIndex)
                    // scrollToItem 只把最后一条顶部对齐视口顶，长条目（流式正文 + 工具卡）还差一截
                    listState.scrollBy(200_000f)
                    // 卡片/气泡高度可能晚一帧才稳定，再补一次到真底部
                    delay(140)
                    if (stickToBottom) listState.scrollBy(200_000f)
                } finally {
                    autoScrolling.set(false)
                }
            }
        }

        val density = LocalDensity.current
        val screenWidthDp = LocalConfiguration.current.screenWidthDp.dp
        val drawerPanelWidthPx = with(density) { (screenWidthDp * 0.76f).coerceAtMost(320.dp).toPx() }
        val drawerProgress = remember { Animatable(0f) }
        LaunchedEffect(drawerOpen) {
            drawerProgress.animateTo(
                targetValue = if (drawerOpen) 1f else 0f,
                // COUI 面板位移规范（response 0.4）
                animationSpec = CouiMotion.SheetSpring,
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
                                    animationSpec = CouiMotion.SheetSpring,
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
                // 键盘只顶起底栏输入框：IME 占位不再加在整个 Scaffold 上，正文视口与滚动位置不变
                modifier = Modifier
                    .background(cs.background)
                    .couiBackdrop(pageBackdrop),
                topBar = {
                    val currentTitle = s.sessions
                        .firstOrNull { it.id == s.currentId }
                        ?.title
                        ?.ifBlank { "新对话" }
                        ?: "新对话"
                    val modelLabel = remember(s.model, s.backendId, s.modelDisplayNames[s.model]) {
                        // 非 agy 后端（Codex 等）优先用后端自己给的显示名，如「6.3 Astra (low)」
                        val dn = if (s.backendId != Backends.DEFAULT_ID) s.modelDisplayNames[s.model] else null
                        if (!dn.isNullOrBlank()) dn else {
                            val (family, tier) = splitModelFamilyAndTier(s.model)
                            if (tier.isBlank()) family else "$family $tier"
                        }
                    }
                    if (multiSelect) {
                        MultiSelectTopBarSection(
                            modifier = Modifier.onSizeChanged { topBarHeightPx = it.height },
                            count = multiSelected.size,
                            dark = dark,
                            onCancel = {
                                multiSelect = false
                                multiSelected.clear()
                            },
                            onCopy = {
                                val items = multiSelected.sorted().mapNotNull { idx ->
                                    val t = s.turns.getOrNull(idx) ?: return@mapNotNull null
                                    (if (t.role == Role.User) "用户" else "助手") to stripNextTag(t.text)
                                }
                                val merged = buildMultiCopyText(items)
                                if (merged.isBlank()) {
                                    showToast("没有可复制的消息")
                                } else {
                                    copy(merged)
                                    showToast("已复制 ${items.count { it.second.isNotBlank() }} 条")
                                }
                                multiSelect = false
                                multiSelected.clear()
                            },
                        )
                    } else {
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
                            onOpenQuotaSheet = { overlays.showQuotaSheet.value = true },
                            onOpenSearch = { searchVisible.value = true },
                        )
                    }
                },
                bottomBar = {
                    val imeBottomPx = WindowInsets.ime.getBottom(density)
                    // 键盘弹起时只把输入栏浮上去：用 offset 位移（不改测量高度），
                    // 避免撑着 bottomBar 让 Scaffold 的 contentPadding.bottom 变大把会话内容顶上去。
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .offset { androidx.compose.ui.unit.IntOffset(0, -imeBottomPx) },
                    ) {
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
                        // COUI 缩放显隐：附件缩略图行出现/收起
                        val attachVisibility = rememberCouiScaleVisibility(visible = attachments.isNotEmpty())
                        if (attachVisibility.isPresent) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .couiScaleVisibility(attachVisibility)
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
                                        items = attachMenuItems,
                                        onItemClick = { clicked -> pickAttachment(clicked.value) },
                                    )
                                }
                                Spacer(Modifier.weight(1f))
                                SessionPermissionControl(s)
                                Spacer(Modifier.width(6.dp))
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
                                enterToSend = AppPrefs.enterToSend,
                                placeholder = when {
                                    s.running -> "正在运行，可继续输入…"
                                    s.isPaused -> "已暂停，输入指令继续…"
                                    attachments.isNotEmpty() -> "已添加 ${attachments.size} 个附件…"
                                    else -> "输入消息…"
                                },
                                // 操作行：附件由库画在左，发送/停止由库画在右，
                                // 左侧「+」也自绘：和发送键共用同一套 48dp 几何，肉眼才落在一条线上
                                footerLeadingAction = null,
                                // 右侧发送/停止键改由 footer 内容自绘：库里的 primary action 带
                                // 自己的材质底盘，直径压不到 24dp
                                footerPrimaryAction = null,
                                footer = {
                                    // 跟左右两个 48dp 动作同一个行高、同一条中线
                                    Row(
                                        Modifier.fillMaxWidth().height(48.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Box {
                                            AttachActionButton(onClick = { showAttachMenu = true })
                                            Menu(
                                                expanded = showAttachMenu,
                                                onDismissRequest = { showAttachMenu = false },
                                                items = attachMenuItems,
                                                onItemClick = { clicked -> pickAttachment(clicked.value) },
                                            )
                                        }
                                        Spacer(Modifier.weight(1f))
                                        SessionPermissionControl(s)
                                        Spacer(Modifier.width(6.dp))
                                        SendActionButton(
                                            canSend = hasInput,
                                            running = s.running,
                                            onClick = {
                                                if (s.running) s.stop()
                                                else submit(s, input, attachments.toList()) { attachments.clear() }
                                            },
                                        )
                                    }
                                },
                                onSubmit = { submit(s, input, attachments.toList()) { attachments.clear() } },
                            )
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
                                                    s.running -> "正在运行，可继续输入…"
                                                    s.isPaused -> "已暂停，输入指令继续…"
                                                    attachments.isNotEmpty() -> "已添加 ${attachments.size} 个附件…"
                                                    else -> "输入消息…"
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
                    }
                },
            ) { padding ->
                // 顶栏 onSizeChanged 只测到内容行高度（52dp），不含状态栏 inset，
                // 直接用会让内容顶部被顶栏压住。这里统一算一个下界。
                val statusBarTopDp = WindowInsets.statusBars
                    .asPaddingValues()
                    .calculateTopPadding()
                val topBarMinDp = CouiTopAppBarDefaults.height + statusBarTopDp
                if (!s.sessionsLoaded) {
                    // 冷启动还在恢复会话：先占位，避免闪一下欢迎页再跳进会话
                    RestoringSessionsPlaceholder(
                        Modifier
                            .fillMaxSize()
                            .padding(
                                top = maxOf(
                                    padding.calculateTopPadding(),
                                    with(density) { topBarHeightPx.toDp() },
                                    topBarMinDp,
                                ),
                                bottom = maxOf(padding.calculateBottomPadding(), with(density) { bottomBarHeightPx.toDp() }),
                            ),
                    )
                } else if (s.turns.isEmpty()) {
                    WelcomeEmptyState(
                        s = s,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(
                                top = maxOf(
                                    padding.calculateTopPadding(),
                                    with(density) { topBarHeightPx.toDp() },
                                    topBarMinDp,
                                ),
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
                        val chatScrollBy = remember(listState) {
                            { dy: Float -> listState.dispatchRawDelta(dy) }
                        }
                        val chatFling: (Float) -> Unit = remember(listState, scope) {
                            { velocity ->
                                if (kotlin.math.abs(velocity) > 80f) {
                                    val decay = androidx.compose.animation.core.exponentialDecay<Float>()
                                    val dist = decay.calculateTargetValue(0f, velocity)
                                    if (kotlin.math.abs(dist) > 4f) {
                                        scope.launch { listState.animateScrollBy(dist) }
                                    }
                                }
                            }
                        }
                        val openWebZoom: (WebViewZoomRequest) -> Unit = remember {
                            { req ->
                                webZoom = req
                                subPage = "webzoom"
                            }
                        }
                        val chatSend: (String) -> Unit = remember(s) {
                            { text -> if (text.isNotBlank()) s.send(text, emptyList()) }
                        }
                        val cardSource: CardSource? = remember(s.currentId, s.sessions.size) {
                            val sid = s.currentId
                            if (sid.isNullOrEmpty()) null else CardSource(
                                sid,
                                s.sessions.firstOrNull { it.id == sid }?.title.orEmpty(),
                            )
                        }
                        CompositionLocalProvider(
                            LocalChatScrollBy provides chatScrollBy,
                            LocalChatFling provides chatFling,
                            LocalWebViewZoom provides openWebZoom,
                            LocalChatSend provides chatSend,
                            LocalCardSource provides cardSource,
                        ) {
                        LazyColumn(
                            state = listState,
                            overscrollEffect = overscroll,
                            modifier = Modifier
                                .fillMaxSize()
                                .couiBackdrop(listBackdrop),
                            contentPadding = PaddingValues(
                                // 顶栏胶囊是实心白卡，正文贴太近会像被"切一刀"，
                                // 这里多留 20dp 呼吸位（内容仍可从栏下滚过，模糊照常生效）
                                top = maxOf(padding.calculateTopPadding(), measuredTopDp, topBarMinDp) + 20.dp,
                                bottom = maxOf(padding.calculateBottomPadding(), measuredBottomDp) + 16.dp,
                            ),
                        ) {
                            itemsIndexed(
                                items = s.turns,
                                // 用消息自己的稳定 id 做 key：删掉/撤销中间一条时，其它项不会全部重建
                                key = { i, turn -> turn.id.ifBlank { "${i}_${turn.role}" } },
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
                                            onEdit = { overlays.editTarget = i to turn.text },
                                            onDelete = { overlays.deleteTurnTarget = i },
                                            onImageClick = { overlays.previewImage = it },
                                            onExportArtifact = { path ->
                                                s.exportArtifact(path)
                                                showToast("正在导出到「下载」目录…")
                                            },
                                            onRevert = {
                                                s.revertTurn(i)
                                                showToast("正在撤销改动…")
                                            },
                                            onViewDiff = {
                                                overlays.diffPreview = "正在读取 Diff…"
                                                s.loadTurnDiff(i) { overlays.diffPreview = it.ifBlank { "无 Diff 内容" } }
                                            },
                                            showRegenerate = i == s.turns.lastIndex &&
                                                turn.role == Role.Agent && !s.running && turn.text.isNotBlank(),
                                            onRegenerate = { s.regenerate() },
                                            onOpenModelPicker = { modelPicker = true },
                                            onOpenSettings = onOpenSettings,
                                            onOpenBackendLogin = if (s.backendId != Backends.DEFAULT_ID) {
                                                { s.requestBackendLogin = s.backendId }
                                            } else null,
                                            multiSelect = multiSelect,
                                            selected = multiSelected.contains(i),
                                            onToggleSelect = {
                                                if (!multiSelected.remove(i)) multiSelected.add(i)
                                            },
                                            onEnterMultiSelect = {
                                                multiSelect = true
                                                if (!multiSelected.contains(i)) multiSelected.add(i)
                                            },
                                        )
                                    }
                                }
                            }
                        }
                        }
                        if (!initialBottomDone) {
                            // 首次定位完成前用占位遮住顶部首帧，滚到底后再撤掉
                            RestoringSessionsPlaceholder(
                                Modifier
                                    .fillMaxSize()
                                    .padding(
                                        top = maxOf(padding.calculateTopPadding(), measuredTopDp, topBarMinDp),
                                        bottom = maxOf(padding.calculateBottomPadding(), measuredBottomDp),
                                    ),
                            )
                        }
                        LaunchedEffect(jumpTurn, s.currentId) {
                            val target = jumpTurn ?: return@LaunchedEffect
                            // 等一帧让新会话的 item 完成测量，再滚到命中的那条
                            delay(120)
                            val last = s.turns.lastIndex
                            if (last >= 0) listState.scrollToItem(target.coerceIn(0, last))
                            jumpTurn = null
                        }
                        // COUI 缩放显隐：浮动按钮出现时放大回弹，收起时缩小淡出
                        val jumpVisibility = rememberCouiScaleVisibility(visible = !isAtBottom && s.turns.isNotEmpty())
                        if (jumpVisibility.isPresent) {
                            Box(
                                Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(
                                        end = 16.dp,
                                        bottom = maxOf(padding.calculateBottomPadding(), measuredBottomDp) + 14.dp,
                                    )
                                    .couiScaleVisibility(jumpVisibility),
                            ) {
                            ScrollToBottomButton(
                                dark = dark,
                                backdrop = listBackdrop,
                                onClick = {
                                    scope.launch {
                                        if (s.turns.isNotEmpty()) {
                                            listState.animateScrollToItem(s.turns.lastIndex)
                                            // 同样补到真底部（最后一条比屏幕高时 animateScrollToItem 只到它的顶部）
                                            listState.scrollBy(200_000f)
                                        }
                                    }
                                },
                            )
                            }
                        }
                    }
                }
            }

            if (showSubagentPicker) {
                SingleChoiceDialog(
                    visible = true,
                    title = "选择要派发的子代理",
                    items = subagentDefs.map { CouiSingleChoiceItem(it.name, it.name) },
                    selectedValue = "",
                    onItemSelected = { name ->
                        showSubagentPicker = false
                        subagentPicked = subagentDefs.firstOrNull { it.name == name }
                    },
                    onDismissRequest = { showSubagentPicker = false },
                )
            }
            subagentPicked?.let { def ->
                androidx.compose.runtime.key(def.name) {
                    val taskState = rememberTextFieldState("")
                    InputDialog(
                        state = taskState,
                        onDismissRequest = { subagentPicked = null },
                        title = "派发子代理：${def.name}",
                        placeholder = "输入要交给它的任务（在当前会话执行）",
                        dismissAction = CouiDialogAction("取消", onClick = { subagentPicked = null }),
                        confirmAction = CouiDialogAction(
                            text = "派发",
                            style = CouiButtonStyle.Primary,
                            onClick = {
                                val task = taskState.text.toString().trim()
                                if (task.isEmpty()) {
                                    showToast("请输入任务内容")
                                } else {
                                    s.runSubagent(def, task)
                                    showToast("已派发子代理：${def.name}")
                                    subagentPicked = null
                                }
                            },
                        ),
                    )
                }
            }

            pendingLink?.let { link ->
                Dialog(
                    onDismissRequest = { pendingLink = null },
                    title = "打开链接",
                    dismissAction = CouiDialogAction("复制链接", onClick = {
                        actions.copy(link)
                        pendingLink = null
                        showToast("已复制链接")
                    }),
                    confirmAction = CouiDialogAction("打开", style = CouiButtonStyle.Primary, onClick = {
                        pendingLink = null
                        runCatching { rawUriHandler.openUri(link) }
                    }),
                ) {
                    Text(
                        text = link,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                        kind = CouiTextKind.ItemSummary,
                    )
                }
            }

            ChatOverlayHost(
                s = s,
                state = overlays,
                actions = actions,
                searchVisible = searchVisible,
                modelPickerState = modelPickerState,
                drawerProgress = drawerProgress,
                drawerPanelWidthPx = drawerPanelWidthPx,
                pageBackdrop = pageBackdrop,
                copy = copy,
                onToast = { showToast(it) },
                onDismissDrawer = { drawerOpen = false },
                onOpenSettings = onOpenSettings,
                onOpenFavorites = { subPage = "favcards" },
                onOpenGlobalSearch = { globalSearchVisible.value = true },
                onJumpToTurn = { idx -> jumpTurn = idx },
            )

            GlobalSearchSheet(
                visible = globalSearchVisible,
                s = s,
                onOpen = { sid, idx ->
                    s.select(sid)
                    jumpTurn = idx
                },
            )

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
                    "favcards" -> CardFavoritesScreen(
                        onBack = { subPage = null },
                        onOpenSession = { sid ->
                            if (sid.isNotBlank() && s.sessions.any { it.id == sid }) {
                                s.select(sid)
                                subPage = null
                            }
                        },
                    )
                    "webzoom" -> webZoom?.let { req ->
                        WebViewZoomScreen(html = req.html, title = req.title, onBack = { subPage = null })
                    }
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
    // 蓝色底 + 白色箭头：底色交给 COUI 浮动按钮 Fab（CouiFabDefaults.material），
    // 材质、边光、投影、按压回弹由库渲染
    if (Build.VERSION.SDK_INT >= 34) {
        Fab(
            backdrop = backdrop,
            onClick = onClick,
            dark = dark,
            material = CouiFabDefaults.material(cs.accent.copy(alpha = 0.92f), dark),
            contentColor = cs.onAccent,
        ) {
            Icon(
                imageVector = CouiIcons.Outlined.Next,
                contentDescription = "回到最新",
                tint = cs.onAccent,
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
                tint = cs.onAccent,
                modifier = Modifier
                    .size(24.dp)
                    .graphicsLayer { rotationZ = 90f },
            )
        }
    }
}
