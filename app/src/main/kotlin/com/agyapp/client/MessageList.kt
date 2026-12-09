package com.agyapp.client
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.view.Surface
import androidx.core.content.FileProvider
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import java.io.File
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.itos.coui.icons.CouiIcons
import com.itos.coui.shape.CouiShape
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme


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
) {
    if (turn.role != Role.User && turn.tools.isEmpty() && turn.imagePaths.isEmpty() && turn.imagePath == null) {
        val trimmed = turn.text.trim()
        if (trimmed == "连接中" || trimmed == "连接中…" || trimmed == "连接中...") return
    }
    val cs = CouiTheme.colorScheme
    var thoughtExpanded by remember(turnIndex) { mutableStateOf(false) }
    var thoughtFullscreen by remember(turnIndex) { mutableStateOf(false) }
    var toolsGroupExpanded by remember(turnIndex) { mutableStateOf(false) }
    val hapticCtx = LocalContext.current
    val errColor = MaterialTheme.colorScheme.error
    val density = LocalDensity.current
    var showActions by remember(turnIndex, turn.text) { mutableStateOf(false) }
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
                    .combinedClickable(
                        // 按压不叠加 ripple 蒙层：气泡是半透明渐变，蒙层会让整条消息明显变暗
                        interactionSource = null,
                        indication = null,
                        onClick = {
                            AgentHaptics.tap(hapticCtx)
                            showActions = !showActions
                        },
                        onLongClick = {
                            AgentHaptics.tap(hapticCtx)
                            showActions = !showActions
                        },
                    )
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                if (turn.text.isNotEmpty()) {
                    SelectionContainer {
                        androidx.compose.material3.Text(
                            text = turn.text,
                            color = cs.onSurface,
                            fontSize = (16f * fontScale).sp,
                            lineHeight = (23f * fontScale).sp,
                        )
                    }
                }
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
                                    .clip(CouiShape(10.dp, 3f))
                                    .background(cs.surface.copy(alpha = 0.85f))
                                    .border(0.5.dp, cs.outlineVariant.copy(alpha = 0.35f), CouiShape(10.dp, 3f))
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
                                    androidx.compose.material3.Text(
                                        text = formatFileSize(fa.sizeBytes),
                                        color = cs.onSurfaceVariant,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(5.dp))
            Text(text = turn.meta, kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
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
                    MessageActionChip(icon = CouiIcons.Outlined.Pen, label = "编辑", onClick = { showActions = false; onEdit() })
                    MessageActionChip(icon = CouiIcons.Outlined.Delete, label = "删除", tint = errColor, onClick = { showActions = false; onDelete() })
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
            // 整段消息可长按，但按压不该把整块（含长文本）压暗
            .combinedClickable(
                interactionSource = null,
                indication = null,
                onClick = {},
                onLongClick = { showActions = !showActions },
            ),
    ) {
        Text(text = agentMeta, kind = CouiTextKind.GroupFooter, color = metaColor)

        if (turn.thoughtText.isNotBlank()) {
            val thoughtShape = CouiShape(12.dp, 3f)
            val thoughtScroll = rememberScrollState()
            // 贴底跟随：距底部 120px（约 40dp）以内视为"看最新内容"。用户上滑后自动为 false，
            // 由 derivedStateOf 自然失效，不需要额外的锁。
            val followTail by remember(turnIndex) {
                derivedStateOf { thoughtScroll.maxValue - thoughtScroll.value <= 120 }
            }
            LaunchedEffect(thoughtExpanded, turn.running, turn.thoughtText) {
                // 首次布局前 maxValue 还是 0，此时不滚，等下一帧文本变化再审
                if (thoughtExpanded && turn.running && followTail && thoughtScroll.maxValue > 0) {
                    thoughtScroll.animateScrollTo(thoughtScroll.maxValue)
                }
            }
            val shimmerPhase = if (turn.running) {
                rememberInfiniteTransition(label = "thoughtBorder").animateFloat(
                    initialValue = 0.22f,
                    targetValue = 0.85f,
                    animationSpec = infiniteRepeatable(tween(950, easing = FastOutSlowInEasing), RepeatMode.Reverse),
                    label = "thoughtBorderAlpha",
                ).value
            } else 0f
            // 渐变描边必须自绘。Modifier.border(brush = ...) 内部会把渐变预渲染成
            // (宽+2R) x (高+2R) x 4B 的位图；长思考展开后高度上万 dp，位图超过
            // Canvas 100MB 上限会直接抛 RuntimeException 闪退（曾实测 358MB 崩）。
            val borderModifier = if (turn.running) {
                Modifier.drawWithCache {
                    val outline = thoughtShape.createOutline(size, layoutDirection, this)
                    val borderPath = Path().apply { addOutline(outline) }
                    val shimmerBrush = Brush.linearGradient(
                        listOf(
                            cs.accent.copy(alpha = shimmerPhase),
                            cs.accent.copy(alpha = shimmerPhase * 0.28f),
                            cs.accent.copy(alpha = shimmerPhase * 0.85f),
                        ),
                        start = Offset.Zero,
                        end = Offset(size.width, size.height),
                    )
                    // 描边居中画，外层 .clip(thoughtShape) 会裁掉外侧一半，故宽度取 2 倍
                    val strokeWidth = 1.dp.toPx() * 2f
                    onDrawWithContent {
                        drawContent()
                        drawPath(borderPath, brush = shimmerBrush, style = Stroke(width = strokeWidth))
                    }
                }
            } else {
                Modifier.border(0.7.dp, cs.outlineVariant.copy(alpha = 0.45f), thoughtShape)
            }
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp)
                    .clip(thoughtShape)
                    .background(ThemeTokens.cardBg(CouiTheme.isDark, cs.card))
                    .then(borderModifier)
                    .clickable(interactionSource = null, indication = null) { thoughtExpanded = !thoughtExpanded }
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
                        color = if (turn.running) cs.accent else cs.onSurface,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        imageVector = CouiIcons.Outlined.LayoutSpliced,
                        contentDescription = "复制思考内容",
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier
                            .padding(start = 8.dp)
                            .size(16.dp)
                            .clickable {
                                AgentHaptics.tap(hapticCtx)
                                onCopyBlock(turn.thoughtText)
                            },
                    )
                    Icon(
                        imageVector = CouiIcons.Outlined.Scan,
                        contentDescription = "全屏查看思考过程",
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier
                            .padding(start = 10.dp)
                            .size(16.dp)
                            .clickable {
                                AgentHaptics.tap(hapticCtx)
                                thoughtFullscreen = true
                            },
                    )
                    Text(
                        text = if (thoughtExpanded) "⌃" else "⌄",
                        kind = CouiTextKind.GroupFooter,
                        color = cs.onSurfaceVariant,
                    )
                }
                if (thoughtExpanded) {
                    Spacer(Modifier.height(5.dp))
                    val thoughtChunks = remember(turn.thoughtText) { chunkThoughtText(turn.thoughtText) }
                    if (thoughtChunks.size > 1) {
                        // 分段渲染 + 限高滚动：单个 Paragraph 扛几万字符排版会卡主线程
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(max = 360.dp)
                                .verticalScroll(thoughtScroll),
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
                    } else {
                        Text(
                            text = turn.thoughtText,
                            kind = CouiTextKind.GroupFooter,
                            color = cs.onSurfaceVariant,
                        )
                    }
                } else if (turn.running) {
                    // 只从尾部反向扫描取最后两个非空行，running 时文本每帧都可能变但重算只有 O(尾部)
                    val thoughtPreview = remember(turn.thoughtText) { tailNonBlankLines(turn.thoughtText) }
                    if (thoughtPreview.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = thoughtPreview,
                            kind = CouiTextKind.GroupFooter,
                            color = cs.onSurfaceVariant.copy(alpha = 0.85f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            if (thoughtFullscreen) {
                // 全屏查看长思考：内容复用 chunkThoughtText 分段渲染，绝不把几万字塞进单个 Text
                Dialog(
                    onDismissRequest = { thoughtFullscreen = false },
                    properties = DialogProperties(usePlatformDefaultWidth = false),
                ) {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .background(cs.background)
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "思考过程",
                                kind = CouiTextKind.ItemSummary,
                                color = cs.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            Icon(
                                imageVector = CouiIcons.Outlined.Close,
                                contentDescription = "关闭",
                                tint = cs.onSurfaceVariant,
                                modifier = Modifier
                                    .size(18.dp)
                                    .clickable {
                                        AgentHaptics.tap(hapticCtx)
                                        thoughtFullscreen = false
                                    },
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        val fullChunks = remember(turn.thoughtText) { chunkThoughtText(turn.thoughtText) }
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            fullChunks.forEach { seg ->
                                Text(
                                    text = seg,
                                    kind = CouiTextKind.GroupFooter,
                                    color = cs.onSurfaceVariant,
                                )
                            }
                        }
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
                    .background(cs.surface)
                    .border(0.7.dp, cs.outlineVariant.copy(alpha = 0.35f), CouiShape(12.dp, 3f))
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
                    color = cs.onSurface.copy(alpha = 0.85f),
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
                        .clickable(interactionSource = null, indication = null) { toolsGroupExpanded = false },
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
                val cleanText = remember(turn.text) { stripNextTag(turn.text) }
                if (turn.running) {
                    MarkdownBody(
                        text = cleanText,
                        color = cs.onSurface,
                        muted = cs.onSurfaceVariant,
                        accent = cs.accent,
                        fontScale = fontScale,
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
                            onCopy = onCopyBlock,
                        )
                    }
                }
            } else {
                Text(text = turn.text, kind = CouiTextKind.ItemTitle, color = cs.onSurfaceVariant)
            }
        }

        if (turn.running && turn.role == Role.Agent) {
            StreamingPulseCursor(accent = cs.accent)
        }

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
