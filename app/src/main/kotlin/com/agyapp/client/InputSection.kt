package com.agyapp.client

import androidx.activity.compose.BackHandler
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
import android.os.Build
import com.itos.coui.backdrop.CouiBackdrop
import com.itos.coui.floatingactionbutton.CouiFabDefaults
import com.itos.coui.topappbar.CouiTopAppBarButtonDefaults
import com.itos.coui.topappbar.TopAppBarButton
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.clipPath
import com.itos.coui.effect.SpotlightPreset
import com.itos.coui.effect.rememberCouiSpotlight
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.sp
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
import com.itos.coui.motion.couiScaleVisibility
import com.itos.coui.motion.rememberCouiScaleVisibility
import com.itos.coui.motion.couiTouchMotion
import com.itos.coui.motion.rememberCouiTouchMotion
import com.itos.coui.motion.couiPressMotion
import com.itos.coui.motion.rememberCouiPressMotion
import com.itos.coui.shape.CouiCapsuleShape
import com.itos.coui.shape.CouiShape
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme


@Composable
internal fun AgentChatQueueStrip(onStop: () -> Unit) {
    val errContainer = CouiDestructive.copy(alpha = 0.14f)
    val onErrContainer = CouiDestructive
    val errColor = CouiDestructive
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
internal fun TopToastCapsule(
    message: String?,
    modifier: Modifier = Modifier,
    backdrop: CouiBackdrop? = null,
    dark: Boolean = CouiTheme.isDark,
) {
    val cs = CouiTheme.colorScheme
    var lastMessage by remember { mutableStateOf("") }
    if (message != null) lastMessage = message
    // COUI 缩放显隐：出现时放大回弹+淡入，收起时向中心缩小+淡出
    val scaleVisibility = rememberCouiScaleVisibility(visible = message != null)
    if (scaleVisibility.isPresent) {
    Box(
        modifier
            .statusBarsPadding()
            .padding(top = 60.dp, start = 24.dp, end = 24.dp)
            .couiScaleVisibility(scaleVisibility),
    ) {
        if (backdrop != null && Build.VERSION.SDK_INT >= 34) {
            // COUI 文字胶囊：形状/阴影/按压由库渲染；材质用 Fab 白色实底那一套，
            // 顶栏按钮那套材质会采样正文，落在彩色气泡上会变半透明糊掉
            val baseStyle = CouiTopAppBarButtonDefaults.style(dark = dark)
            val toastStyle = remember(baseStyle, dark, cs.card) {
                baseStyle.copy(
                    material = { CouiFabDefaults.material(cs.card, dark) },
                    contentColor = cs.onSurface,
                )
            }
            TopAppBarButton(
                onClick = {},
                text = true,
                backdrop = backdrop,
                style = toastStyle,
            ) {
                Text(
                    text = lastMessage,
                    kind = CouiTextKind.ItemValue,
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        } else {
            // 低版本退到同一套胶囊几何 + 实底（无描边、无手绘状态点）
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(CouiCapsuleShape)
                    .background(cs.surface)
                    .padding(horizontal = 16.dp, vertical = 9.dp),
            ) {
                Text(
                    text = lastMessage,
                    kind = CouiTextKind.ItemValue,
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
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

/**
 * 按压反馈：走 COUI 的 CouiPressMotion（形变 + 回弹用官方弹簧与触摸判定），
 * 不再自己 animateFloatAsState 到 0.95。全站 15 处调用点共用这一份实现。
 */
internal fun Modifier.pressBounce(onClick: () -> Unit): Modifier = composed {
    val press = rememberCouiPressMotion()
    val interaction = remember { MutableInteractionSource() }
    this
        .graphicsLayer {
            val s = press.scale.value
            scaleX = s
            scaleY = s
        }
        .couiPressMotion(press)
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
    // 抽屉开着时按返回键应该先收起抽屉，而不是直接退出整个应用
    BackHandler(enabled = visible) { onClose() }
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
        // COUI 触摸形变：拖动抽屉时面板跟手位移并轻微拉伸，松手用弹簧回弹
        val touch = rememberCouiTouchMotion(expanded = true)
        Box(
            Modifier
                .fillMaxHeight()
                .fillMaxWidth(0.77f)
                .widthIn(max = 328.dp)
                .padding(end = 8.dp)
                .graphicsLayer {
                    translationX = (drawerProgress.value - 1f) * panelWidthPx + touch.translationX.value
                    translationY = touch.translationY.value * 0.25f
                    scaleX = touch.scaleX.value
                    scaleY = touch.scaleY.value
                }
                .couiTouchMotion(touch, expanded = true),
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
    // 流式输出每 100ms 都会重跑本函数：先做一次 O(1) 的字符探测，绝大多数正文直接短路
    if (!text.contains("![") && !text.contains("file://") &&
        !text.contains(".png", true) && !text.contains(".jpg", true) &&
        !text.contains(".jpeg", true) && !text.contains(".webp", true) && !text.contains(".gif", true)
    ) return emptyList()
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


/** 上下文用量环的弹簧：与卡片展开同一组 COUI 参数。 */
private val RingSpringSpec = spring<Float>(dampingRatio = 1f, stiffness = 322.2728f)

/**
 * 上下文用量环。
 *
 * 只画进度弧、永远不显示百分比文字：26dp 环、36dp 热区，比发送键略小不抢位；轨道 onSurface 12%，进度弧
 * <70% 用强调色、70–90% 用警示色、>90% 用错误红；用量低于 3% 直接不显示。
 * 按下时叠 6% 圆形底，让「可点」看得出来；读屏走 contentDescription。
 */
@Composable
internal fun ContextUsageRing(
    ratio: Float,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val cs = CouiTheme.colorScheme
    val safeRatio = ratio.coerceIn(0f, 1f)
    val pct = (safeRatio * 100).toInt()
    // 低于 3% 视为没用量（小数弧没有信息量，反而像脏点）
    if (pct < 3) return

    val ringColor = when {
        safeRatio >= 0.9f -> CouiDestructive
        safeRatio >= 0.7f -> ThemeTokens.warning(CouiTheme.isDark)
        else -> cs.accent
    }
    val sweep by animateFloatAsState(
        targetValue = (safeRatio * 360f).coerceAtLeast(24f),
        animationSpec = RingSpringSpec,
        label = "contextRingSweep",
    )
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val ringPress = rememberCouiPressMotion()
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            // 48dp 与左右按钮同高：靠 24dp 的环本体显得小，但占位和它们齐平，
            // 否则 40dp 的盒子在居中的行里会被顶到上沿，视觉上比发送键高 5dp
            .size(48.dp)
            .graphicsLayer {
                val s = ringPress.scale.value
                scaleX = s
                scaleY = s
            }
            .couiPressMotion(ringPress)
            .clip(CircleShape)
            .background(if (pressed) cs.onSurface.copy(alpha = 0.06f) else Color.Transparent)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .semantics { contentDescription = "上下文已用 $pct%，点击查看详情" },
    ) {
        Canvas(Modifier.size(22.dp)) {
            // 22dp：和「+」、「发送圆」同一档；描边按直径 ~14%
            val stroke = Stroke(width = 3.2.dp.toPx(), cap = StrokeCap.Round)
            drawArc(
                color = cs.onSurface.copy(alpha = 0.12f),
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                style = stroke,
            )
            drawArc(
                color = ringColor,
                startAngle = -90f,
                sweepAngle = sweep,
                useCenter = false,
                style = stroke,
            )
        }
    }
}


/**
 * 输入栏右侧的发送/停止键。
 *
 * 圆和箭头都由 Canvas 直接画，直径就是 24dp —— 不再依赖图标的内部比例，
 * 因此和左边的「+」（24dp 图标）、上下文环（24dp）严格同径。
 */
@Composable
internal fun SendActionButton(
    canSend: Boolean,
    running: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val cs = CouiTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    // 颜色在组合期取好：Canvas 的 draw 作用域里不能调用 @Composable 的色板 getter
    val pressedBg = cs.onSurface.copy(alpha = 0.06f)
    val idleFill = cs.accent
    val disabledFill = cs.onSurface.copy(alpha = 0.18f)
    val disabledGlyph = cs.onSurface.copy(alpha = 0.45f)
    val stopFill = CouiDestructive
    // 按 COUI 自绘按钮的装配来：CouiPressMotion 缩放 + 跟手光（OpaqueSmall2）
    val press = rememberCouiPressMotion()
    val (lightInput, drawLight) = rememberCouiSpotlight(
        interactive = canSend || running,
        preset = SpotlightPreset.OpaqueSmall2,
        dark = CouiTheme.isDark,
    )
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(48.dp)
            .graphicsLayer {
                val s = press.scale.value
                scaleX = s
                scaleY = s
            }
            .then(lightInput)
            .drawWithCache {
                // 光效只落在 22dp 的实心圆里，不能糊到 48dp 的触摸热区
                val r = size.minDimension * 0.229f
                val cx = size.width / 2f
                val cy = size.height / 2f
                val lightClip = Path().apply {
                    addOval(Rect(cx - r, cy - r, cx + r, cy + r))
                }
                onDrawWithContent {
                    drawContent()
                    if (drawLight != null) {
                        clipPath(lightClip) { drawLight.invoke(this) }
                    }
                }
            }
            .clip(CircleShape)
            .background(if (pressed) pressedBg else Color.Transparent)
            .couiPressMotion(press, enabled = canSend || running)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = canSend || running,
                onClick = onClick,
            )
            .semantics { contentDescription = if (running) "停止" else "发送" },
    ) {
        Canvas(Modifier.size(22.dp)) {
            val r = size.minDimension / 2f
            val c = center
            val fill = when {
                running -> stopFill
                canSend -> idleFill
                else -> disabledFill
            }
            drawCircle(color = fill, radius = r, center = c)
            if (running) {
                // 停止：白色小方块
                val half = size.minDimension * 0.19f
                drawRoundRect(
                    color = Color.White,
                    topLeft = Offset(c.x - half, c.y - half),
                    size = androidx.compose.ui.geometry.Size(half * 2, half * 2),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(half * 0.45f),
                )
            } else {
                // 发送：向上的箭头，和圆形同一中心
                val glyph = if (canSend) Color.White else disabledGlyph
                val stroke = Stroke(width = size.minDimension * 0.11f, cap = StrokeCap.Round)
                val tip = c.y - size.minDimension * 0.20f
                val tail = c.y + size.minDimension * 0.21f
                drawLine(glyph, Offset(c.x, tail), Offset(c.x, tip), stroke.width, StrokeCap.Round)
                val wing = size.minDimension * 0.15f
                drawLine(glyph, Offset(c.x - wing, tip + wing), Offset(c.x, tip), stroke.width, StrokeCap.Round)
                drawLine(glyph, Offset(c.x + wing, tip + wing), Offset(c.x, tip), stroke.width, StrokeCap.Round)
            }
        }
    }
}


/**
 * 输入栏左侧的「+」。
 *
 * 和右边的环、发送键用同一套几何（48dp 触摸区、24dp 图标、垂直居中），
 * 这样三者的眼睛中心一定在一条线上 —— 库自带的 leading action 图标画法不同，
 * 会看着比圆环高半个像素。
 */
@Composable
internal fun AttachActionButton(
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val cs = CouiTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val press = rememberCouiPressMotion()
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(48.dp)
            .graphicsLayer {
                val s = press.scale.value
                scaleX = s
                scaleY = s
            }
            .clip(CircleShape)
            .background(if (pressed) cs.onSurface.copy(alpha = 0.06f) else Color.Transparent)
            .couiPressMotion(press)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .semantics { contentDescription = "添加附件" },
    ) {
        // 和发送键一样用 Canvas 画：加号的两个笔画精确居中在 24dp 里，
        // 不会因为图标自带的留白看着比旁边的圆低半格
        val plusColor = cs.onSurface
        Canvas(Modifier.size(22.dp)) {
            val c = center
            val arm = size.minDimension * 0.30f
            val w = size.minDimension * 0.105f
            drawLine(plusColor, Offset(c.x - arm, c.y), Offset(c.x + arm, c.y), w, StrokeCap.Round)
            drawLine(plusColor, Offset(c.x, c.y - arm), Offset(c.x, c.y + arm), w, StrokeCap.Round)
        }
    }
}
