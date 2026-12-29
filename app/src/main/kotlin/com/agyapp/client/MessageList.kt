package com.agyapp.client
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.view.Surface
import androidx.core.content.FileProvider
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import com.itos.coui.icon.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.delay
import java.io.File
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itos.coui.icons.CouiIcons
import com.itos.coui.layout.CouiPageDefaults
import com.itos.coui.shape.CouiShape
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme

/** COUI 手风琴弹簧：与 CouiMenuSubMenu 展开同一组参数（无回弹、约 0.35s 响应）。 */
private val CouiExpandSpec = spring<Float>(dampingRatio = 1f, stiffness = 322.2728f)

/** 底部快捷条（切换模型/切换账号）适用的错误类型集合，避免每次重组新建。 */
private val quotaOrAuthKinds = setOf(
    ChatErrorKind.ThirdPartyQuota,
    ChatErrorKind.Quota,
    ChatErrorKind.Auth,
    ChatErrorKind.SessionFailed,
)

/** 高度动画要 IntSize 版本的同一组弹簧参数。 */
private val CouiExpandSpecSize = spring<IntSize>(dampingRatio = 1f, stiffness = 322.2728f)

@Composable
internal fun TurnRow(
    turn: Turn,
    turnIndex: Int,
    fontScale: Float,
    onCopy: () -> Unit,
    onCopyBlock: (String) -> Unit,
    onToggleTool: (Int) -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onImageClick: (String) -> Unit,
    onExportArtifact: (String) -> Unit,
    onRevert: () -> Unit,
    onViewDiff: () -> Unit,
    showRegenerate: Boolean,
    onRegenerate: () -> Unit,
    onOpenModelPicker: () -> Unit,
    onOpenSettings: () -> Unit = {},
    /** 非 agy 后端：错误卡快捷条显示「去登录」，直接打开当前后端的登录弹窗。 */
    onOpenBackendLogin: (() -> Unit)? = null,
    multiSelect: Boolean = false,
    selected: Boolean = false,
    onToggleSelect: () -> Unit = {},
    onEnterMultiSelect: () -> Unit = {},
) {
    if (turn.role != Role.User && turn.tools.isEmpty() && turn.imagePaths.isEmpty() && turn.imagePath == null) {
        val trimmed = turn.text.trim()
        if (trimmed == "连接中" || trimmed == "连接中…" || trimmed == "连接中...") return
    }
    val cs = CouiTheme.colorScheme
    // #240：行内状态按消息稳定 id 记忆（id 为空才退回序号），列表重排/删中间一条不串状态
    val rowKey = turn.id.ifBlank { turnIndex.toString() }
    var thoughtExpanded by remember(rowKey) { mutableStateOf(false) }
    var toolsGroupExpanded by remember(rowKey) { mutableStateOf(false) }
    val hapticCtx = LocalContext.current
    val errColor = CouiDestructive
    val density = LocalDensity.current
    var showActions by remember(rowKey) { mutableStateOf(false) }
    if (turn.role == Role.User) {
        // 气泡跟 COUI 卡片一致：连续圆角 + 单色填充，不加渐变和描边（渐变+发丝描边看着像"塑料膜"）
        val userBubbleShape = CouiShape(18.dp, 3f)
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.End,
        ) {
            val userBubbleAlpha = when {
                selected -> if (CouiTheme.isDark) 0.42f else 0.26f
                else -> if (CouiTheme.isDark) 0.22f else 0.12f
            }
            Column(
                Modifier
                    .widthIn(max = 300.dp)
                    .clip(userBubbleShape)
                    .background(cs.accent.copy(alpha = userBubbleAlpha))
                    .then(if (selected) Modifier.border(1.5.dp, cs.accent, userBubbleShape) else Modifier)
                    .combinedClickable(
                        // 按压不叠加 ripple 蒙层：气泡是半透明渐变，蒙层会让整条消息明显变暗
                        interactionSource = null,
                        indication = null,
                        onClick = {
                            if (multiSelect) {
                                onToggleSelect()
                            } else {
                                AgentHaptics.tap(hapticCtx)
                                showActions = !showActions
                            }
                        },
                        onLongClick = {
                            if (multiSelect) {
                                onToggleSelect()
                            } else {
                                AgentHaptics.tap(hapticCtx)
                                showActions = !showActions
                            }
                        },
                    )
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                val mdImages = remember(turn.text) {
                    extractLocalImagePaths(turn.text)
                }
                val toolImages = remember(turn.tools) {
                    turn.tools.mapNotNull { it.imagePath }.filter { it.isNotBlank() }
                }
                val allImages = remember(turn.imagePaths, turn.imagePath, mdImages, toolImages) {
                    buildList {
                        if (turn.imagePaths.isNotEmpty()) addAll(turn.imagePaths)
                        else turn.imagePath?.let { add(it) }
                        addAll(mdImages)
                        addAll(toolImages)
                    }.distinct()
                }
                // 只发了图片/文件时 PromptDispatcher 写的 bubbleText 是「（图片）/（文件）」占位：
                // 附件已经能看，这行字没必要再占一行气泡
                val hidePlaceholder = isAttachmentPlaceholder(turn.text) && (allImages.isNotEmpty() || turn.files.isNotEmpty())
                if (turn.text.isNotEmpty() && !hidePlaceholder) {
                    SelectionContainer {
                        androidx.compose.material3.Text(
                            text = turn.text,
                            color = cs.onSurface,
                            fontSize = (16f * fontScale).sp,
                            lineHeight = (23f * fontScale).sp,
                        )
                    }
                }
                if (allImages.isNotEmpty()) {
                    ImageGallery(allImages, onImageClick)
                }
                if (turn.files.isNotEmpty()) {
                    val fileCtx = LocalContext.current
                    Column(
                        modifier = Modifier.padding(top = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        turn.files.forEach { fa ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(InlineMediaShape)
                                    .background(cs.card)
                                    .clickable {
                                        runCatching {
                                            val f = File(fa.path)
                                            if (f.exists()) {
                                                val u = FileProvider.getUriForFile(fileCtx, "${fileCtx.packageName}.fileprovider", f)
                                                val intent = Intent(Intent.ACTION_VIEW).apply {
                                                    setDataAndType(u, fa.mime.ifBlank { "*/*" })
                                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                                                }
                                                fileCtx.startActivity(intent)
                                            }
                                        }
                                    }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                            ) {
                                Icon(
                                    imageVector = CouiIcons.Outlined.LayoutSpliced,
                                    contentDescription = null,
                                    tint = cs.accent,
                                    modifier = Modifier.size(16.dp),
                                )
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        text = fa.name,
                                        kind = CouiTextKind.ItemSummary,
                                        color = cs.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        text = formatFileSize(fa.sizeBytes),
                                        kind = CouiTextKind.GroupFooter,
                                        color = cs.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(5.dp))
            // 只显示时间：历史消息里存的旧格式 "你 · 17:54" 也在渲染时去掉前缀
            Text(
                text = turn.meta.removePrefix("你 · ").removePrefix("agy · "),
                kind = CouiTextKind.GroupFooter,
                color = cs.onSurfaceVariant,
            )
            AnimatedVisibility(
                visible = showActions,
                enter = fadeIn(tween(120)) + slideInVertically(tween(120)) { with(density) { 8.dp.roundToPx() } },
                exit = fadeOut(tween(120)) + slideOutVertically(tween(120)) { with(density) { 8.dp.roundToPx() } },
            ) {
                Row(
                    modifier = Modifier.padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (turn.text.isNotBlank()) {
                        MessageActionChip(icon = CouiIcons.Outlined.LayoutSpliced, label = "复制", onClick = { showActions = false; onCopy() })
                    }
                    MessageActionChip(icon = CouiIcons.Outlined.ListFilter, label = "多选", onClick = { showActions = false; onEnterMultiSelect() })
                    MessageActionChip(icon = CouiIcons.Outlined.Pen, label = "编辑", onClick = { showActions = false; onEdit() })
                    MessageActionChip(icon = CouiIcons.Outlined.Delete, label = "删除", tint = errColor, onClick = { showActions = false; onDelete() })
                }
            }
        }
        return
    }

    // 空回合（没有思考/工具/正文/图片）整条不渲染。
    // 只隐藏名字的话，仍会留下 48dp 的空行，两段消息之间看着就是"一大片空白"。
    val hasBody = turn.thoughtText.isNotBlank() || turn.tools.isNotEmpty() || turn.text.isNotBlank() ||
        turn.imagePaths.isNotEmpty() || turn.imagePath != null
    if (turn.role == Role.Agent && !hasBody && !turn.running) return

    Column(
        Modifier
            .fillMaxWidth()
            .then(
                if (selected) Modifier.background(cs.accent.copy(alpha = 0.08f)) else Modifier,
            )
            .padding(horizontal = 16.dp, vertical = 10.dp)
            // 整段消息可长按，但按压不该把整块（含长文本）压暗
            .combinedClickable(
                interactionSource = null,
                indication = null,
                onClick = { if (multiSelect) onToggleSelect() },
                onLongClick = { if (multiSelect) onToggleSelect() else showActions = !showActions },
            ),
    ) {
        // 对话里不再显示 "agy" 署名：思考卡/正文自带语境，顶上挂个名字反而多一层噪音

        if (turn.thoughtText.isNotBlank()) {
            // 展开思考区不再内嵌 verticalScroll（嵌套纵向滚动会抢父级 LazyColumn 手势，上滑卡住），
            // 改为限高裁切 + 「展开全文」按钮；滚动完全交给外层 LazyColumn 接管
            val thoughtCollapseMaxPx = with(density) { 360.dp.roundToPx() }
            var thoughtShowAll by remember(rowKey) { mutableStateOf(false) }
            var thoughtOverflow by remember(rowKey) { mutableStateOf(false) }
            val thoughtChevron by animateFloatAsState(
                targetValue = if (thoughtExpanded) 270f else 90f,
                animationSpec = CouiExpandSpec,
                label = "thoughtChevron",
            )
            ToolsGroupCard(Modifier.padding(bottom = 4.dp)) {
                com.itos.coui.layout.Item(
                    title = {
                        Text(
                            text = when {
                                turn.running && thoughtExpanded -> "正在深度思考 · 点击收起"
                                turn.running -> "正在深度思考…"
                                thoughtExpanded -> "已深度思考 · 点击收起"
                                else -> "已深度思考 · 点击展开"
                            },
                            kind = CouiTextKind.ItemTitle,
                            color = if (turn.running) cs.accent else cs.onSurface,
                        )
                    },
                    trailing = {
                        Icon(
                            imageVector = CouiIcons.Outlined.Next,
                            contentDescription = if (thoughtExpanded) "收起思考过程" else "展开思考过程",
                            tint = cs.onSurfaceVariant,
                            modifier = Modifier
                                .size(16.dp)
                                .graphicsLayer { rotationZ = thoughtChevron },
                        )
                    },
                    onClick = { thoughtExpanded = !thoughtExpanded },
                )
                // COUI 手风琴：高度弹簧 + 淡入淡出，不再是瞬间跳开
                AnimatedVisibility(
                    visible = thoughtExpanded,
                    enter = expandVertically(CouiExpandSpecSize) + fadeIn(CouiExpandSpec),
                    exit = shrinkVertically(CouiExpandSpecSize) + fadeOut(CouiExpandSpec),
                ) {
                    Column(
                        Modifier.padding(
                            start = CouiPageDefaults.rowPadding,
                            end = CouiPageDefaults.rowPadding,
                            bottom = CouiPageDefaults.contentPadding,
                        ),
                    ) {
                        val thoughtChunks = remember(turn.thoughtText) { chunkThoughtText(turn.thoughtText) }
                        if (thoughtChunks.size > 1) {
                            // 分段渲染：单个 Paragraph 扛几万字符排版会卡主线程。
                            // 不内嵌滚动，限高裁切 + 展开全文按钮，避免抢父级 LazyColumn 的纵向手势
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .then(
                                        if (thoughtShowAll) Modifier
                                        else Modifier.heightIn(max = 360.dp).clipToBounds(),
                                    )
                                    .onSizeChanged { size ->
                                        if (!thoughtShowAll && size.height >= thoughtCollapseMaxPx) thoughtOverflow = true
                                    },
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    thoughtChunks.forEach { seg ->
                                        Text(
                                            text = seg,
                                            kind = CouiTextKind.GroupFooter,
                                            color = cs.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                            if (thoughtOverflow) {
                                com.itos.coui.button.Button(
                                    text = if (thoughtShowAll) "收起" else "展开全文",
                                    style = com.itos.coui.button.CouiButtonStyle.Transparent,
                                    onClick = { thoughtShowAll = !thoughtShowAll },
                                )
                            }
                        } else {
                            Text(
                                text = turn.thoughtText,
                                kind = CouiTextKind.GroupFooter,
                                color = cs.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        com.itos.coui.button.Button(
                            text = "复制",
                            style = com.itos.coui.button.CouiButtonStyle.Transparent,
                            onClick = { onCopyBlock(turn.thoughtText) },
                        )
                    }
                }
                if (!thoughtExpanded && turn.running) {
                    // 只从尾部反向扫描取最后两个非空行，running 时文本每帧都可能变但重算只有 O(尾部)
                    val thoughtPreview = remember(turn.thoughtText) { tailNonBlankLines(turn.thoughtText) }
                    if (thoughtPreview.isNotEmpty()) {
                        Text(
                            text = thoughtPreview,
                            kind = CouiTextKind.GroupFooter,
                            color = cs.onSurfaceVariant.copy(alpha = 0.85f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(
                                start = CouiPageDefaults.rowPadding,
                                end = CouiPageDefaults.rowPadding,
                                bottom = CouiPageDefaults.contentPadding,
                            ),
                        )
                    }
                }
            }

        }

        val cleanText = remember(turn.text) { stripNextTag(turn.text) }
        // #241：错误判定只算一遍，正文区错误卡与下方快捷条共用这一份结果
        val errorInfo = remember(cleanText, turn.running, turn.role) {
            if (!turn.running && turn.role == Role.Agent && cleanText.isNotBlank() && ChatErrorPresenter.looksLikeError(cleanText)) {
                ChatErrorPresenter.present(cleanText)
            } else {
                null
            }
        }
        // 有序 blocks 路径：按到达顺序交错渲染「文字段 → 工具卡 → 文字段」；空 blocks（旧数据/其它路径）或错误卡场景走旧顺序
        val useBlocks = turn.role == Role.Agent && turn.blocks.isNotEmpty() && errorInfo == null
        if (useBlocks) {
            turn.blocks.forEachIndexed { idx, block ->
                key(idx, block) {
                when (block) {
                    is TurnBlock.Text -> {
                        if (block.text.isNotEmpty()) {
                            val segClean = remember(block.text) { stripNextTag(block.text) }
                            if (turn.running) {
                                MarkdownBody(
                                    text = segClean,
                                    color = cs.onSurface,
                                    muted = cs.onSurfaceVariant,
                                    accent = cs.accent,
                                    fontScale = fontScale,
                                    webviewEnabled = false,
                                    streaming = turn.running,
                                    onCopy = onCopyBlock,
                                )
                            } else {
                                SelectionContainer {
                                    MarkdownBody(
                                        text = segClean,
                                        color = cs.onSurface,
                                        muted = cs.onSurfaceVariant,
                                        accent = cs.accent,
                                        fontScale = fontScale,
                                        streaming = turn.running,
                                        onCopy = onCopyBlock,
                                    )
                                }
                            }
                        }
                    }
                    is TurnBlock.ToolRef -> {
                        val call = turn.tools.getOrNull(block.index)
                        if (call != null) {
                            ToolsGroupCard(Modifier.padding(vertical = 4.dp)) {
                                ToolTimelineItems(listOf(call), onImageClick, onCopyBlock) { onToggleTool(block.index) }
                            }
                        }
                    }
                }
                }
            }
        } else {
        // 运行中也收成「已执行 N 步」头卡（前缀 ● 表示仍在执行），不再平铺整个时间线
        // Legacy turns have no ToolRef blocks. Keep the plan outside the collapsed history.
        val planIndex = remember(turn.tools) { turn.tools.indexOfFirst { it.planItems != null } }
        if (planIndex >= 0) {
            ToolsGroupCard(Modifier.padding(vertical = 4.dp)) {
                ToolCard(turn.tools[planIndex], onImageClick, onCopyBlock) { onToggleTool(planIndex) }
            }
        }
        val ordinary = remember(turn.tools) {
            if (planIndex < 0) turn.tools else turn.tools.filterIndexed { i, _ -> i != planIndex }
        }
        val toggleOrdinary: (Int) -> Unit = { i ->
            onToggleTool(if (planIndex in 0..i) i + 1 else i)
        }
        val shouldCollapseTools = ordinary.size >= 3
        LaunchedEffect(turn.running) {
            if (turn.running) toolsGroupExpanded = false
        }
        if (shouldCollapseTools) {
            val toolsChevron by animateFloatAsState(
                targetValue = if (toolsGroupExpanded) 270f else 90f,
                animationSpec = CouiExpandSpec,
                label = "toolsChevron",
            )
            val anyToolFailed = remember(ordinary) { ordinary.any { it.failed } }
            val anyToolRunning = remember(ordinary) { ordinary.any { it.running } }
            ToolsGroupCard {
                com.itos.coui.layout.Item(
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            // 状态前缀：失败 ! / 运行中 ● / 全成功 ✓（成功不上色，只给弱化符号）
                            // 固定 20dp 槽 + 12dp 间距，和下面工具卡的「图标 + 间距」同宽，
                            // 标题文字左缘才跟卡片里的标题对齐
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.size(20.dp),
                            ) {
                                Text(
                                    text = when {
                                        anyToolFailed -> "!"
                                        anyToolRunning -> "●"
                                        else -> "✓"
                                    },
                                    kind = CouiTextKind.GroupFooter,
                                    color = when {
                                        anyToolFailed -> CouiDestructive
                                        anyToolRunning -> cs.accent
                                        else -> cs.onSurfaceVariant.copy(alpha = 0.6f)
                                    },
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Text(
                                text = "已执行 ${ordinary.size} 步",
                                kind = CouiTextKind.ItemTitle,
                                color = cs.onSurface,
                            )
                        }
                    },
                    trailing = {
                        Icon(
                            imageVector = CouiIcons.Outlined.Next,
                            contentDescription = if (toolsGroupExpanded) "收起执行轨迹" else "展开执行轨迹",
                            tint = cs.onSurfaceVariant,
                            modifier = Modifier
                                .size(16.dp)
                                .graphicsLayer { rotationZ = toolsChevron },
                        )
                    },
                    onClick = { toolsGroupExpanded = !toolsGroupExpanded },
                )
                AnimatedVisibility(
                    visible = toolsGroupExpanded,
                    enter = expandVertically(CouiExpandSpecSize) + fadeIn(CouiExpandSpec),
                    exit = shrinkVertically(CouiExpandSpecSize) + fadeOut(CouiExpandSpec),
                ) {
                    Column {
                        com.itos.coui.layout.Divider()
                        ToolTimelineItems(ordinary, onImageClick, onCopyBlock, toggleOrdinary)
                    }
                }
            }
        } else if (ordinary.isNotEmpty()) {
            ToolsGroupCard {
                ToolTimelineItems(ordinary, onImageClick, onCopyBlock, toggleOrdinary)
            }
        }

        if (turn.text.isNotEmpty()) {
            if (turn.role == Role.Agent) {
                if (errorInfo != null) {
                    // 失败轮次不当正文渲染：收成附注级错误卡片，带重试 / 换模型入口
                    ChatErrorCard(
                        info = errorInfo,
                        onRetry = if (errorInfo.canRetry && showRegenerate) onRegenerate else null,
                        onSwitchModel = if (errorInfo.canSwitchModel) onOpenModelPicker else null,
                        onCopy = { onCopyBlock(errorInfo.raw) },
                    )
                } else if (turn.running) {
                    MarkdownBody(
                        text = cleanText,
                        color = cs.onSurface,
                        muted = cs.onSurfaceVariant,
                        accent = cs.accent,
                        fontScale = fontScale,
                        webviewEnabled = false,
                        streaming = turn.running,
                        onCopy = onCopyBlock,
                    )
                } else {
                    SelectionContainer {
                        MarkdownBody(
                            text = cleanText,
                            color = cs.onSurface,
                            muted = cs.onSurfaceVariant,
                            accent = cs.accent,
                            fontScale = fontScale,
                            streaming = turn.running,
                            onCopy = onCopyBlock,
                        )
                    }
                }
            } else {
                Text(text = turn.text, kind = CouiTextKind.ItemTitle, color = cs.onSurfaceVariant)
            }
        }
        }
        if (turn.running && turn.role == Role.Agent) {
            StreamingPulseCursor(accent = cs.accent)
        }

        val mdText = rememberSampledText(turn.text, if (turn.running) 500L else 0L)
        val mdImages = remember(mdText) {
            extractLocalImagePaths(mdText)
        }
        val toolImages = remember(turn.tools) {
            turn.tools.mapNotNull { it.imagePath }.filter { it.isNotBlank() }
        }
        val allImages = remember(turn.imagePaths, turn.imagePath, mdImages, toolImages) {
            buildList {
                if (turn.imagePaths.isNotEmpty()) addAll(turn.imagePaths)
                else turn.imagePath?.let { add(it) }
                addAll(mdImages)
                addAll(toolImages)
            }.distinct()
        }
        if (allImages.isNotEmpty()) {
            ImageGallery(allImages, onImageClick)
        }

        if (turn.artifacts.isNotEmpty() && !turn.running) {
            val artifactNames = remember(turn.artifacts) { turn.artifacts.take(6).map { File(it).name } }
            Spacer(Modifier.height(6.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(CouiPageDefaults.shape)
                    .background(cs.card)
                    .padding(horizontal = CouiPageDefaults.rowPadding, vertical = 8.dp),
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
                turn.artifacts.take(6).forEachIndexed { i, path ->
                    val name = artifactNames.getOrElse(i) { File(path).name }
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
                    .clip(CouiPageDefaults.shape)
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

        val structuredError = errorInfo
        val showQuotaOrAuthQuickBar = structuredError?.kind in quotaOrAuthKinds
        if (showQuotaOrAuthQuickBar) {
            Row(
                modifier = Modifier.padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MessageActionChip(icon = CouiIcons.Outlined.WandSpark, label = "切换模型", tint = cs.accent, onClick = onOpenModelPicker)
                val loginCb = onOpenBackendLogin
                if (loginCb != null) {
                    MessageActionChip(icon = CouiIcons.Filled.UserCircle, label = "去登录", tint = cs.accent, onClick = loginCb)
                } else {
                    MessageActionChip(icon = CouiIcons.Filled.UserCircle, label = "切换账号", tint = cs.accent, onClick = onOpenSettings)
                }
            }
        }

        AnimatedVisibility(
            visible = showActions && !turn.running,
            enter = fadeIn(tween(120)) + slideInVertically(tween(120)) { with(density) { 8.dp.roundToPx() } },
            exit = fadeOut(tween(120)) + slideOutVertically(tween(120)) { with(density) { 8.dp.roundToPx() } },
        ) {
            Row(
                modifier = Modifier.padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (turn.text.isNotBlank()) {
                    MessageActionChip(icon = CouiIcons.Outlined.LayoutSpliced, label = "复制", onClick = { showActions = false; onCopy() })
                }
                MessageActionChip(icon = CouiIcons.Outlined.ListFilter, label = "多选", onClick = { showActions = false; onEnterMultiSelect() })
                if (showRegenerate) {
                    MessageActionChip(icon = CouiIcons.Outlined.WandSpark, label = "重新生成", onClick = { showActions = false; onRegenerate() })
                }
                MessageActionChip(icon = CouiIcons.Outlined.Delete, label = "删除", tint = errColor, onClick = { showActions = false; onDelete() })
            }
        }
    }
}

/**
 * 把超长思考文本切成可独立排版的段落。
 * Compose 单个 Paragraph 承载数万字符时排版开销随长度线性上升，分段后每次只排一段。
 */
internal fun chunkThoughtText(text: String, chunkSize: Int = 1200): List<String> {
    if (text.length <= chunkSize) return listOf(text)
    val out = ArrayList<String>(text.length / chunkSize + 2)
    var start = 0
    while (start < text.length) {
        var end = minOf(start + chunkSize, text.length)
        if (end < text.length) {
            val nl = text.lastIndexOf('\n', end - 1)
            if (nl >= start + chunkSize / 2) end = nl + 1
        }
        out.add(text.substring(start, end))
        start = end
    }
    return out
}

/**
 * 从字符串尾部反向扫描，只取最后 [count] 个非空行（用 lastIndexOf 风格的反向遍历）。
 * 折叠态预览每帧都会用到它，所以不能对全文做 lines()/filter/joinToString（几万字时全是临时对象）。
 */
private fun tailNonBlankLines(text: String, count: Int = 2): String {
    if (count <= 0 || text.isEmpty()) return ""
    val picked = ArrayList<String>(count)
    var end = text.length
    while (end > 0 && picked.size < count) {
        // 先跳过行尾的空白/回车，保持行内容不含尾随空白
        var i = end - 1
        while (i >= 0 && (text[i] == ' ' || text[i] == '\t' || text[i] == '\r')) i--
        val lineEnd = i + 1
        var start = i
        while (start >= 0 && text[start] != '\n') start--
        if (i >= 0) {
            val line = text.substring(start + 1, lineEnd)
            if (line.isNotBlank()) picked.add(line)
        }
        end = start
    }
    if (picked.isEmpty()) return ""
    val sb = StringBuilder()
    for (idx in picked.indices.reversed()) {
        if (sb.isNotEmpty()) sb.append('\n')
        sb.append(picked[idx])
    }
    return sb.toString()
}

/** 「只发了图片/文件」时 PromptDispatcher 填的占位气泡文本。 */
private fun isAttachmentPlaceholder(text: String): Boolean {
    val t = text.trim()
    return t == "（图片）" || t == "(图片)" || t == "（文件）" || t == "(文件)"
}

/** 流式期间把高频变化的文本按 [intervalMs] 采样；intervalMs<=0 时直接返回原值。 */
@Composable
internal fun rememberSampledText(text: String, intervalMs: Long): String {
    // #242：remember/LaunchedEffect 不能写在 if 后面（intervalMs 在 0 与 500 之间切换会改变组合结构）
    var sampled by remember { mutableStateOf(text) }
    val latest = rememberUpdatedState(text)
    LaunchedEffect(intervalMs) {
        if (intervalMs <= 0L) {
            // 非流式：直接跟到最新
            sampled = latest.value
            return@LaunchedEffect
        }
        while (true) {
            delay(intervalMs)
            val t = latest.value
            if (t != sampled) sampled = t
        }
    }
    // 非追加式变化（切会话 / 重试 / 编辑）立即跟进，避免显示旧内容
    LaunchedEffect(text) {
        if (!text.startsWith(sampled)) sampled = text
        if (intervalMs <= 0L) sampled = text
    }
    return if (intervalMs <= 0L) text else sampled
}
