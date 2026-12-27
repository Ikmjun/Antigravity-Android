package com.agyapp.client

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

import android.net.Uri
import android.view.Surface
import android.provider.OpenableColumns
import androidx.compose.animation.AnimatedVisibility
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
import com.itos.coui.icon.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import android.graphics.Bitmap
import java.io.File
import java.util.Locale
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
import com.itos.coui.motion.couiPressMotion
import com.itos.coui.motion.rememberCouiPressMotion
import com.itos.coui.shape.CouiCapsuleShape
import com.itos.coui.shape.CouiShape
import com.itos.coui.effect.CouiGlassPanelDefaults
import com.itos.coui.effect.CouiMetaballBody
import com.itos.coui.effect.CouiMetaballRenderer
import com.itos.coui.effect.couiGlassPanel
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
        // #210：48dp 触控区 + 无障碍按钮语义
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .height(48.dp)
                .pressBounce { onStop() }
                .clip(CouiShape(12.dp, 3f))
                .background(errColor.copy(alpha = 0.14f))
                .padding(horizontal = 12.dp)
                .semantics { contentDescription = "停止任务"; role = Role.Button },
        ) {
            Text(
                text = "停止",
                kind = CouiTextKind.GroupFooter,
                color = errColor,
            )
        }
    }
}


@Composable
internal fun EditDialog(initial: String, onCancel: () -> Unit, onConfirm: (String) -> Unit) {
    val cs = CouiTheme.colorScheme
    var value by remember(initial) { mutableStateOf(initial) }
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
    // #202：缩略图解码挪到 IO 线程，并按 512px 长边做 inSampleSize 降采样，主线程不再解大图
    val bmp by androidx.compose.runtime.produceState<Bitmap?>(null, uri) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val resolver = ctx.contentResolver
                val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                resolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, bounds) }
                var sample = 1
                while (bounds.outWidth / sample > 512 || bounds.outHeight / sample > 512) sample *= 2
                val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
                resolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, opts) }
            }.getOrNull()
        }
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
        // #210：48dp 触控区 + 无障碍语义（视觉药丸仍保持原尺寸）
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .size(48.dp)
                .semantics { contentDescription = "移除附件"; role = Role.Button }
                .clickable { onRemove() },
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .clip(CouiShape(8.dp, 3f))
                    .background(ThemeTokens.ScrimDark)
                    .padding(horizontal = 4.dp),
            ) {
                Text(
                    text = "×",
                    kind = CouiTextKind.GroupFooter,
                    color = Color.White,
                )
            }
        }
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
    // #201：组合期不写 state —— 显示值直接取 message ?: lastMessage，记录推迟到 SideEffect
    val shown = message ?: lastMessage
    androidx.compose.runtime.SideEffect { if (message != null) lastMessage = message }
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
            // COUI 玻璃面板：模糊 / 混色 / 投影 / 轮廓光由 couiGlassPanel 绘制，前景内容单独录制
            Box(
                modifier = Modifier
                    .couiGlassPanel(
                        backdrop = backdrop,
                        shape = CouiShape(22.dp, 3f),
                        material = CouiGlassPanelDefaults.material(dark = dark),
                    )
                    .padding(horizontal = 16.dp, vertical = 9.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = shown,
                    kind = CouiTextKind.ItemValue,
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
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
                    text = shown,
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

/**
 * 流式输出脉冲光标：用 COUI Metaball 渲染器画两颗横向融合的小圆，
 * 第二颗一边淡入一边拉开、再收回，形成"正在打字"的融合呼吸。
 */
@Composable
internal fun StreamingPulseCursor(accent: Color, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "streamCursor")
    val fuse by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "streamCursorFuse",
    )
    val renderer = remember { runCatching { CouiMetaballRenderer() }.getOrNull() }
    Canvas(
        modifier = modifier
            .padding(top = 6.dp)
            .size(width = 30.dp, height = 14.dp),
    ) {
        val r = renderer ?: return@Canvas
        val cy = size.height / 2f
        val dot = 9.dp.toPx()
        val corner = dot / 2f
        val first = Offset(8.dp.toPx(), cy)
        val second = Offset(8.dp.toPx() + 12.dp.toPx() * fuse, cy)
        r.draw(
            scope = this,
            first = CouiMetaballBody(center = first, size = androidx.compose.ui.geometry.Size(dot, dot), cornerRadius = corner),
            second = CouiMetaballBody(center = second, size = androidx.compose.ui.geometry.Size(dot, dot), cornerRadius = corner),
            color = accent,
            blendRangePx = 6.dp.toPx(),
            secondAlpha = 0.35f + 0.65f * fuse,
            size = size,
        )
    }
}


internal fun submit(s: AgySession, state: TextFieldState, attachments: List<Uri>, onSent: () -> Unit) {
    val text = state.text.toString().trim()
    if (text.isEmpty() && attachments.isEmpty()) return
    s.currentId?.let { SubagentTracker.clearFinished(it) }
    s.send(text, attachments)
    state.clearText()
    onSent()
}

/**
 * 按压反馈：走 COUI 的 CouiPressMotion（形变 + 回弹用官方弹簧与触摸判定），
 * 不再自己 animateFloatAsState 到 0.95。全站 15 处调用点共用这一份实现。
 */
// #208：composed{} 会在每个调用点生成一份 ModifierNodeElement（约 15 处调用），
// 成本仅限组合期建节点、实测可接受，保持现状；要省的话得改成非 composed 的节点实现。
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
internal fun DrawerPanelLayer(
    // 抽屉进度（0..1）以 lambda 形式在 graphicsLayer 绘制阶段读取，
    // 拖动每帧改变进度时只刷新图层属性，不触发本组件与 DrawerContent 子树重组。
    drawerValue: () -> Float,
    visible: Boolean = true,
    panelWidthPx: Float,
    s: AgySession,
    backdrop: CouiBackdrop? = null,
    onPick: (Session) -> Unit,
    onDelete: (Session) -> Unit,
    onRename: (Session) -> Unit,
    onFork: (Session) -> Unit,
    onNew: () -> Unit,
    onSettings: () -> Unit,
    onOpenFavorites: () -> Unit = {},
    onClose: () -> Unit,
) {
    // 静态圆角 + 轻投影：形状/投影在图层上缓存，不随抽屉进度变化（避免每帧重建阴影）
    val drawerPanelShape = androidx.compose.foundation.shape.RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp)
    // 常驻组合（预热）：drawerValue=0 时整块移到屏外，拖动/展开不重建子树；
    // 页面层在上层随进度右移 + 压暗，遮罩与返回键由页面层负责。
    Box(
        Modifier
            .fillMaxHeight()
            .fillMaxWidth(0.77f)
            .widthIn(max = 328.dp)
            .padding(end = 8.dp)
            .graphicsLayer {
                val v = drawerValue()
                translationX = (v - 1f) * panelWidthPx
                alpha = if (v > 0.001f) 1f else 0f
                shape = drawerPanelShape
                clip = true
                shadowElevation = 8.dp.toPx()
            },
    ) {
        DrawerContent(
            s = s,
            visible = visible,
            backdrop = backdrop,
            onPick = onPick,
            onDelete = onDelete,
            onRename = onRename,
            onFork = onFork,
            onNew = onNew,
            onSettings = onSettings,
            onOpenFavorites = onOpenFavorites,
            onClose = onClose,
        )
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

/** #205：路径存在性缓存 —— 流式输出每轮采样都会重跑 extractLocalImagePaths，同路径不重复 stat。 */
private val localFileExistsCache = android.util.LruCache<String, Boolean>(128)

internal fun fileExistsCached(path: String): Boolean {
    localFileExistsCache.get(path)?.let { return it }
    val exists = runCatching { File(path).let { it.exists() && it.isFile } }.getOrDefault(false)
    localFileExistsCache.put(path, exists)
    return exists
}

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
        if (raw.startsWith("/") && fileExistsCached(raw)) {
            out.add(raw)
        }
    }
    return out.distinct()
}

internal fun formatFileSize(bytes: Long): String = when {
    bytes < 0L -> ""
    bytes < 1024L -> "${bytes} B"
    bytes < 1024L * 1024L -> "${bytes / 1024L} KB"
    else -> String.format(Locale.US, "%.1f MB", bytes / (1024f * 1024f))
}

@Composable
internal fun PendingFileChip(
    uri: Uri,
    ctx: android.content.Context,
    onRemove: () -> Unit,
) {
    val cs = CouiTheme.colorScheme
    // #206：ContentResolver 查询放到 IO 线程，不阻塞主线程组合
    val meta by androidx.compose.runtime.produceState(uri.lastPathSegment.orEmpty() to -1L, uri) {
        value = withContext(Dispatchers.IO) {
            var n = uri.lastPathSegment?.substringAfterLast('/') ?: "文件"
            var sz = -1L
            runCatching {
                ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        if (!c.isNull(0)) c.getString(0)?.takeIf { it.isNotBlank() }?.let { n = it }
                        if (!c.isNull(1)) sz = c.getLong(1)
                    }
                }
            }
            n to sz
        }
    }
    val name = meta.first
    val size = meta.second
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
            androidx.compose.material3.Text(
                text = if (size >= 0L) formatFileSize(size) else "未知大小",
                color = cs.onSurfaceVariant,
                fontSize = 12.sp,
                maxLines = 1,
            )
        }
        // #210：48dp 触控区 + 无障碍语义
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(48.dp)
                .semantics { contentDescription = "移除附件"; role = Role.Button }
                .clickable(onClick = onRemove),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(cs.outlineVariant.copy(alpha = 0.35f)),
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
    // #207：drawWithCache 的缓存块会长期持有旧 lambda，用 rememberUpdatedState 取最新光效
    val drawLightState = androidx.compose.runtime.rememberUpdatedState(drawLight)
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
                    val dl = drawLightState.value
                    if (dl != null) {
                        clipPath(lightClip) { dl.invoke(this) }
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
