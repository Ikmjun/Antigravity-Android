package com.agyapp.client

import android.util.Log
import androidx.compose.runtime.key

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
import com.itos.coui.icon.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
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


/**
 * 聊天页浮层的开关状态。
 *
 * 原来这些开关散在 AgyScreen 里，跟滚动位置、草稿、附件混成一锅：
 * 打开一个「删除会话」确认框，也会连带把整段消息列表一起重组。
 * 收进一个 holder 之后，浮层只读自己要的那几格，宿主 composable 也不再逐项 remember。
 */
internal class ChatOverlayState {
    var renameTarget by mutableStateOf<Session?>(null)
    var deleteTarget by mutableStateOf<Session?>(null)
    var editTarget by mutableStateOf<Pair<Int, String>?>(null)
    var deleteTurnTarget by mutableStateOf<Int?>(null)
    var previewImage by mutableStateOf<String?>(null)
    var diffPreview by mutableStateOf<String?>(null)
    var showPersonaSheet by mutableStateOf(false)
    var showStopConfirm by mutableStateOf(false)
    var showVdispCard by mutableStateOf(false)
    val showQuotaSheet = mutableStateOf(false)
}

/**
 * 聊天页的所有浮层：搜索、模型选择、抽屉、各类 Dialog、虚拟屏卡片、图片预览、额度与权限弹层。
 * 从 ChatScreen.kt 整段搬过来的，渲染顺序与原来完全一致，只是不再挡在 AgyScreen 里。
 */
@Composable
internal fun ChatOverlayHost(
    s: AgySession,
    state: ChatOverlayState,
    actions: ChatActions,
    searchVisible: MutableState<Boolean>,
    modelPickerState: MutableState<Boolean>,
    copy: (String) -> Unit,
    onToast: (String) -> Unit,
    onJumpToTurn: (Int) -> Unit,
    /** #231：顶栏搜索框带进来的关键词。 */
    searchQuery: String = "",
) {
    val cs = CouiTheme.colorScheme
    val ctx = LocalContext.current

            ChatSearchSheet(
                visible = searchVisible,
                session = s.sessions.firstOrNull { it.id == s.currentId },
                onJump = { idx -> onJumpToTurn(idx) },
                initialQuery = searchQuery,
            )

            if (actions.showAllFilesHint) {
                Dialog(
                    onDismissRequest = { actions.dismissAllFilesHint() },
                    title = "需要存储权限",
                    message = "要打开「下载」目录里的文件，需要在系统设置里允许本应用访问所有文件。",
                    dismissAction = CouiDialogAction(
                        "取消",
                        onClick = { actions.dismissAllFilesHint() },
                    ),
                    confirmAction = CouiDialogAction(
                        text = "去设置",
                        style = CouiButtonStyle.Primary,
                        onClick = {
                            actions.dismissAllFilesHint()
                            openAllFilesSetting(ctx)
                        },
                    ),
                )
            }

            val overlayScope = rememberCoroutineScope()
            // #211：loadModels 走 IO 协程而不是裸 Thread，失败写日志
            val loadModelsAsync: (Boolean) -> Unit = { force ->
                overlayScope.launch {
                    withContext(Dispatchers.IO) {
                        runCatching { s.loadModels(force) }.onFailure {
                            Log.w("AgyOverlays", "loadModels failed", it)
                        }
                    }
                }
            }
            LaunchedEffect(modelPickerState.value) {
                // 模型表兜底（antigravity models）只对 agy 有效；OpenAI 兼容后端同步当前提供商全量模型
                if (modelPickerState.value && s.backendId == Backends.OPENAI_ID) {
                    s.syncOpenAiProviderModels()
                } else if (modelPickerState.value && s.models.size <= 1 && s.backendId == Backends.DEFAULT_ID) {
                    loadModelsAsync(false)
                }
            }
            ModelPickerSheet(
                visible = modelPickerState,
                models = (if (s.models.isNotEmpty()) s.models.toList() else listOf(s.model))
                    .filter { it.isNotBlank() }
                    .distinct(),
                selectedModel = s.model,
                provider = if (s.backendId == Backends.OPENAI_ID) s.activeProviderInfo else null,
                orchestratorPlanner = s.orchestratorPlanner,
                orchestratorExecutor = s.orchestratorExecutor,
                agyExtras = s.backendId == Backends.DEFAULT_ID,
                onRefresh = {
                    if (s.backendId == Backends.DEFAULT_ID) {
                        loadModelsAsync(true)
                    } else if (s.backendId == Backends.OPENAI_ID) {
                        val active = ProviderStore.activeProvider(ctx)
                        if (active == null) {
                            onToast("未选择模型提供商")
                        } else {
                            overlayScope.launch {
                                val r = withContext(Dispatchers.IO) {
                                    runCatching {
                                        val key = ProviderStore.apiKey(ctx, active.id)
                                        fetchOpenAiModels(
                                            s,
                                            OpenAiConfig(active.baseUrl.trim(), key.trim(), s.model.trim(), active.protocol),
                                        )
                                    }
                                }
                                r.onSuccess { list ->
                                    if (list.isNotEmpty()) {
                                        ProviderStore.setCachedModels(ctx, active.id, list)
                                        s.syncOpenAiProviderModels()
                                        onToast("已拉取 ${list.size} 个模型")
                                    } else {
                                        onToast("接口未返回可用模型")
                                    }
                                }.onFailure { err ->
                                    onToast("拉取失败：${err.message ?: "未知错误"}")
                                }
                            }
                        }
                    } else {
                        // 非 agy 后端：重连一次并刷新当前会话的模型表（session/new 会带回 availableModels）
                        s.warmupAcp()
                    }
                },
                onApplyOrchestrator = { plannerId, executorId ->
                    s.updateCliSettings(
                        orchestratorPlanner = plannerId,
                        orchestratorExecutor = executorId,
                    )
                    // #212：不再硬编码兜底模型 id，模型表里没有就提示
                    val orchModel = s.models.firstOrNull { it.contains("orchestrator", ignoreCase = true) }
                    if (orchModel == null) {
                        onToast("模型表里还没有 orchestrator 模型，先刷新模型列表")
                    } else {
                        s.pickModel(orchModel)
                    }
                    modelPickerState.value = false
                },
                onSelect = { id ->
                    s.pickModel(id)
                    modelPickerState.value = false
                },
            )

            state.editTarget?.let { (idx, text) ->
                EditDialog(
                    initial = text,
                    onCancel = { state.editTarget = null },
                    onConfirm = { newText ->
                        val resent = s.editTurnText(idx, newText)
                        if (!resent) onToast("已更新，未重发")
                        state.editTarget = null
                    },
                )
            }

            state.deleteTurnTarget?.let { idx ->
                Dialog(
                    onDismissRequest = { state.deleteTurnTarget = null },
                    title = "删除这条消息？",
                    dismissAction = CouiDialogAction("取消", onClick = { state.deleteTurnTarget = null }),
                    confirmAction = dangerAction(text = "删除") {
                        s.deleteTurn(idx)
                        state.deleteTurnTarget = null
                    },
                )
            }

            state.renameTarget?.let { target ->
                // #213：按会话 id 记忆输入框状态，换一个会话改名不会残留上一个的草稿
                key(target.id) {
                    val renameState = rememberTextFieldState(target.customTitle ?: target.title)
                    InputDialog(
                        state = renameState,
                        onDismissRequest = { state.renameTarget = null },
                        title = "重命名会话",
                        placeholder = "输入新标题",
                        dismissAction = CouiDialogAction("取消", onClick = { state.renameTarget = null }),
                        confirmAction = CouiDialogAction(
                            text = "确定",
                            style = CouiButtonStyle.Primary,
                            onClick = {
                                val title = renameState.text.toString().trim()
                                // 空标题表示恢复自动标题（清除 customTitle）
                                s.renameSession(target.id, title)
                                state.renameTarget = null
                            },
                        ),
                    )
                }
            }

            state.deleteTarget?.let { target ->
                Dialog(
                    onDismissRequest = { state.deleteTarget = null },
                    title = "删除会话",
                    message = "确定删除「${target.displayTitle().ifBlank { "无标题会话" }}」？删除后无法恢复。",
                    dismissAction = CouiDialogAction("取消", onClick = { state.deleteTarget = null }),
                    confirmAction = dangerAction(text = "删除") {
                        s.deleteSession(target.id)
                        state.deleteTarget = null
                    },
                )
            }

            // 方案 C：凭证已过期时，用户一发消息就弹一次说明（每次运行只弹一次）
            if (s.showCredentialNotice) {
                val who = s.credentialEmail.ifBlank { "当前账号" }
                Dialog(
                    onDismissRequest = { s.showCredentialNotice = false },
                    title = "登录已过期",
                    message = buildString {
                        append(who).append(" 的登录凭据已失效。\n\n")
                        append("Google 的访问令牌只有 1 小时有效期，到期后客户端需要连上 ")
                        append("oauth2.googleapis.com 自动续期。续期失败通常是这台设备无法访问 ")
                        append("Google 服务器（网络或代理问题）。\n\n")
                        append("到设置里重新登录一次即可恢复。")
                    },
                    dismissAction = CouiDialogAction("知道了", onClick = { s.showCredentialNotice = false }),
                    confirmAction = CouiDialogAction(
                        text = "去重新登录",
                        style = CouiButtonStyle.Primary,
                        onClick = {
                            s.showCredentialNotice = false
                            s.startOAuthLogin()
                        },
                    ),
                )
            }

            // 若任务在弹窗期间自行完成，自动收起确认框
            LaunchedEffect(s.running, state.showStopConfirm) {
                if (state.showStopConfirm && !s.running) state.showStopConfirm = false
            }
            if (state.showStopConfirm) {
                Dialog(
                    onDismissRequest = { state.showStopConfirm = false },
                    title = "停止生成？",
                    message = "确定中断当前回复吗？已生成的内容会保留。",
                    dismissAction = CouiDialogAction("继续生成", onClick = { state.showStopConfirm = false }),
                    confirmAction = dangerAction(text = "停止") {
                        state.showStopConfirm = false
                        s.stop()
                    },
                )
            }

            if (state.showPersonaSheet) {
                SingleChoiceDialog(
                    visible = true,
                    title = "切换角色预设",
                    items = s.personas.map { CouiSingleChoiceItem(it.id, it.name) },
                    selectedValue = s.activePersonaId,
                    onItemSelected = { id ->
                        s.selectPersona(id)
                        val p = s.personas.firstOrNull { it.id == id }
                        if (p != null) {
                            onToast("已切换到 ${p.name}，新会话生效")
                        }
                        state.showPersonaSheet = false
                    },
                    onDismissRequest = { state.showPersonaSheet = false },
                )
            }

            // #215：虚拟屏条件不满足（已退出/ID 归零）时清掉卡片开关，否则一直挂在 true
            LaunchedEffect(state.showVdispCard, s.virtualDisplayMode, s.virtualDisplayId) {
                if (state.showVdispCard && !(s.virtualDisplayMode && s.virtualDisplayId > 0)) {
                    state.showVdispCard = false
                }
            }
            AnimatedVisibility(
                visible = state.showVdispCard && s.virtualDisplayMode && s.virtualDisplayId > 0,
                enter = fadeIn(CouiMotion.AlphaSpring) +
                    scaleIn(initialScale = CouiMotion.HIDDEN_SCALE, animationSpec = CouiMotion.ScaleSpring),
                exit = fadeOut(CouiMotion.AlphaSpring) +
                    scaleOut(targetScale = CouiMotion.HIDDEN_SCALE, animationSpec = CouiMotion.ScaleSpring),
            ) {
                androidx.compose.runtime.LaunchedEffect(Unit) {
                    com.agyapp.client.overlay.VirtualDisplayOverlayHost.show(ctx)
                    state.showVdispCard = false
                }
            }

            // 非 agy 后端的「去登录」：直接从聊天页弹出该后端的登录/凭据弹窗
            val loginReqId = s.requestBackendLogin
            val loginReqSpec = remember(loginReqId) {
                loginReqId?.let { id -> Backends.allSpecs(ctx).firstOrNull { it.id == id } }
            }
            if (loginReqId != null && loginReqSpec != null) {
                BackendLoginDialog(s, loginReqSpec) { s.requestBackendLogin = null }
            }

            state.previewImage?.let { path ->
                ImagePreviewOverlay(path) { state.previewImage = null }
            }

            state.diffPreview?.let { diffText ->
                Dialog(
                    onDismissRequest = { state.diffPreview = null },
                    title = "文件改动 Diff",
                    confirmAction = CouiDialogAction("关闭", style = CouiButtonStyle.Primary, onClick = { state.diffPreview = null }),
                ) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = 360.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp, vertical = 8.dp),
                    ) {
                        androidx.compose.material3.Text(
                            // #216：截断处给出提示，别让用户以为 Diff 就这么点
                            text = if (diffText.length > 6000) diffText.take(6000) + "\n…（已截断）" else diffText,
                            color = cs.onSurface,
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                        )
                    }
                }
            }

            if (state.showQuotaSheet.value) {
                QuotaBottomSheet(
                    visible = state.showQuotaSheet,
                    quotaText = s.quota,
                    detail = s.quotaDetail,
                    backendId = s.backendId,
                    note = s.backendQuotaNote,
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
}
