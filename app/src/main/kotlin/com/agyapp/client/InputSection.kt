package com.agyapp.client
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

import android.net.Uri
import android.view.Surface
import android.provider.OpenableColumns
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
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
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import android.graphics.Bitmap
import java.io.File
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itos.coui.button.Button
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.Dialog
import com.itos.coui.icons.CouiIcons
import com.itos.coui.shape.CouiShape
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme


@Composable
internal fun AgentChatQueueStrip(onStop: () -> Unit) {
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
internal fun EditDialog(initial: String, onCancel: () -> Unit, onConfirm: (String) -> Unit) {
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
                .background(cs.surface.copy(alpha = 0.65f), CouiShape(12.dp, 3f))
                .padding(horizontal = 12.dp, vertical = 10.dp),
        )
    }
}

@Composable
internal fun PendingThumb(uri: Uri, onRemove: () -> Unit) {
    val ctx = LocalContext.current
    val cs = CouiTheme.colorScheme
    val bmp = remember(uri) {
        runCatching {
            ctx.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it) }
        }.getOrNull()
    }
    Box(Modifier.size(56.dp)) {
        val img = bmp
        if (img != null) {
            Image(
                bitmap = img.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CouiShape(10.dp, 3f)),
            )
        }
        Text(
            text = "×",
            kind = CouiTextKind.GroupFooter,
            color = Color.White,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .clip(CouiShape(8.dp, 3f))
                .background(ThemeTokens.ScrimDark)
                .clickable { onRemove() }
                .padding(horizontal = 4.dp),
        )
    }
}

@Composable
internal fun QuickCommandBar(s: AgySession, onRun: (String) -> Unit) {
    val cs = CouiTheme.colorScheme
    val lastTurn = s.turns.lastOrNull()
    val suggestions = remember(s.turns.size, lastTurn?.text, lastTurn?.status, s.currentId) {
        if (lastTurn == null) {
            emptyList()
        } else {
            val aiNext = extractNextSuggestions(lastTurn.text)
            if (aiNext.isNotEmpty()) {
                aiNext.map { it to it }
            } else {
            val txt = lastTurn.text
            when {
                lastTurn.failed || lastTurn.status == RunStatus.CANCELLED -> listOf(
                    "继续" to "继续完成刚才未完成的任务",
                    "重试一次" to "重试刚才失败的步骤并排查原因",
                    "换个方案" to "换一种更稳妥的方案实现",
                )
                txt.contains("BUILD FAILED", true) || txt.contains("错误") || txt.contains("失败") || txt.contains("崩溃") -> listOf(
                    "继续修复" to "根据刚才的报错继续定位并修复",
                    "查看日志" to "查看详细错误日志并给出根因",
                    "换个方案" to "换一种方案绕过这个问题",
                )
                txt.contains("已修改") || txt.contains("已改好") || txt.contains(".kt") || txt.contains("代码") -> listOf(
                    "编译并安装" to "编译并安装到本机验证",
                    "继续下一步" to "继续执行下一步",
                    "检查一下改动" to "检查刚才的改动有没有遗漏或隐患",
                )
                txt.contains("方案") || txt.contains("建议") || txt.contains("步骤") || txt.contains("计划") -> listOf(
                    "按这个执行" to "按这个方案直接开始执行",
                    "继续" to "继续",
                    "简化一下" to "把方案再简化一下，只保留核心改动",
                )
                else -> listOf(
                    "继续" to "继续",
                    "帮我验证一下" to "帮我实测验证一下结果",
                    "再精简一点" to "把上面的内容再精简总结一下",
                )
            }
            }
        }
    }
    if (suggestions.isEmpty()) return
    Box(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 28.dp, top = 4.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            suggestions.forEach { (label, prompt) ->
                Text(
                    text = label,
                    kind = CouiTextKind.ItemSummary,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier
                        .pressBounce { onRun(prompt) }
                        .clip(CouiShape(14.dp, 3f))
                        .background(cs.surface)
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
internal fun TopToastCapsule(message: String?, modifier: Modifier = Modifier) {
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
            .padding(top = 60.dp, start = 24.dp, end = 24.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .clip(CouiShape(20.dp, 3f))
                .background(cs.surface)
                .border(0.8.dp, cs.outlineVariant.copy(alpha = 0.45f), CouiShape(20.dp, 3f))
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
internal fun MicGlyph(tint: Color, modifier: Modifier = Modifier) {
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
internal fun StreamingPulseCursor(accent: Color, modifier: Modifier = Modifier) {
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


internal fun submit(s: AgySession, state: TextFieldState, attachments: List<Uri>, onSent: () -> Unit) {
    val text = state.text.toString().trim()
    if (text.isEmpty() && attachments.isEmpty()) return
    s.send(text, attachments)
    state.clearText()
    onSent()
}

internal fun Modifier.pressBounce(onClick: () -> Unit): Modifier = composed {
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
internal fun DrawerOverlay(
    drawerProgress: Animatable<Float, *>,
    panelWidthPx: Float,
    s: AgySession,
    onPick: (Session) -> Unit,
    onDelete: (Session) -> Unit,
    onRename: (Session) -> Unit,
    onFork: (Session) -> Unit,
    onNew: () -> Unit,
    onSettings: () -> Unit,
    onClose: () -> Unit,
) {
    val visible by remember {
        derivedStateOf { drawerProgress.value > 0.005f }
    }
    if (visible) {
        Box(
            Modifier
                .fillMaxSize()
                .drawBehind { drawRect(Color.Black, alpha = drawerProgress.value * 0.32f) }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onClose,
                ),
        )
        Box(
            Modifier
                .fillMaxHeight()
                .fillMaxWidth(0.77f)
                .widthIn(max = 328.dp)
                .padding(end = 8.dp)
                .graphicsLayer { translationX = (drawerProgress.value - 1f) * panelWidthPx },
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

internal val nextTagClosedRe = Regex("""<!--\s*NEXT\s*:\s*(.*?)\s*-->""", RegexOption.DOT_MATCHES_ALL)
internal val nextTagPartialRe = Regex("""<!--\s*NEXT\b.*$""", RegexOption.DOT_MATCHES_ALL)

internal fun extractNextSuggestions(text: String): List<String> {
    if (text.isEmpty()) return emptyList()
    val match = nextTagClosedRe.findAll(text).lastOrNull() ?: return emptyList()
    return match.groupValues[1]
        .split("|", "｜")
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .distinct()
        .take(3)
}

internal fun stripNextTag(text: String): String {
    if (!text.contains("<!--")) return text
    return text
        .replace(nextTagClosedRe, "")
        .replace(nextTagPartialRe, "")
        .trimEnd()
}

internal val mdImagePathRe = Regex("""!\[[^\]]*]\(([^)]+)\)|file://([^\s)"'<>]+\.(?:png|jpg|jpeg|webp|gif))""", RegexOption.IGNORE_CASE)

internal fun extractLocalImagePaths(text: String): List<String> {
    if (text.isEmpty()) return emptyList()
    val out = mutableListOf<String>()
    for (m in mdImagePathRe.findAll(text)) {
        val raw = (m.groupValues[1].ifEmpty { m.groupValues[2] }).trim().removePrefix("file://")
        if (raw.startsWith("/") && File(raw).let { it.exists() && it.isFile }) {
            out.add(raw)
        }
    }
    return out.distinct()
}

internal fun formatFileSize(bytes: Long): String = when {
    bytes < 0L -> ""
    bytes < 1024L -> "${bytes} B"
    bytes < 1024L * 1024L -> "${bytes / 1024L} KB"
    else -> String.format("%.1f MB", bytes / (1024f * 1024f))
}

@Composable
internal fun PendingFileChip(
    uri: Uri,
    ctx: android.content.Context,
    onRemove: () -> Unit,
) {
    val cs = CouiTheme.colorScheme
    val (name, size) = remember(uri) {
        var n = uri.lastPathSegment?.substringAfterLast('/') ?: "文件"
        var sz = -1L
        runCatching {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    c.getString(0)?.takeIf { it.isNotBlank() }?.let { n = it }
                    sz = c.getLong(1)
                }
            }
        }
        n to sz
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .widthIn(min = 140.dp, max = 220.dp)
            .height(60.dp)
            .clip(CouiShape(12.dp, 3f))
            .background(cs.surface)
            .border(0.6.dp, cs.outlineVariant.copy(alpha = 0.45f), CouiShape(12.dp, 3f))
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Icon(
            imageVector = CouiIcons.Outlined.LayoutSpliced,
            contentDescription = null,
            tint = cs.accent,
            modifier = Modifier.size(18.dp),
        )
        Column(Modifier.weight(1f)) {
            Text(
                text = name,
                kind = CouiTextKind.ItemSummary,
                color = cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (size >= 0L) {
                androidx.compose.material3.Text(
                    text = formatFileSize(size),
                    color = cs.onSurfaceVariant,
                    fontSize = 12.sp,
                    maxLines = 1,
                )
            }
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(cs.outlineVariant.copy(alpha = 0.35f))
                .clickable(onClick = onRemove),
        ) {
            androidx.compose.material3.Text(
                text = "×",
                color = cs.onSurface,
                fontSize = 13.sp,
                maxLines = 1,
            )
        }
    }
}


