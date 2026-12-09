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
            .combinedClickable(onClick = {}, onLongClick = { showActions = !showActions }),
    ) {
        Text(text = agentMeta, kind = CouiTextKind.GroupFooter, color = metaColor)

        if (turn.thoughtText.isNotBlank()) {
            val thoughtShape = CouiShape(12.dp, 3f)
            val thoughtScroll = rememberScrollState()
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
                    .clickable { thoughtExpanded = !thoughtExpanded }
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
