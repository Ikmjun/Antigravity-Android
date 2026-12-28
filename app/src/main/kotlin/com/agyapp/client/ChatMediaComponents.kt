package com.agyapp.client

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

import android.view.Surface
import androidx.compose.animation.core.tween
import kotlinx.coroutines.delay
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import com.itos.coui.icon.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.runtime.produceState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itos.coui.motion.rememberCouiScaleVisibility
import com.itos.coui.motion.couiScaleVisibility
import com.itos.coui.icons.CouiIcons
import com.itos.coui.shape.CouiShape
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme


private fun bitmapKb(bmp: Bitmap): Int = (bmp.byteCount / 1024).coerceAtLeast(1)

/**
 * 缩略图内存缓存：按「字节」而不是「张数」计量。
 * 按 24 张算，一路滚过去可能悄悄吃掉几十 MB；按堆内存比例计量才能跟着机型和系统压力自适应。
 */
internal val thumbCache = object : LruCache<String, Bitmap>(
    (Runtime.getRuntime().maxMemory() / 1024 / 8).toInt().coerceIn(8 * 1024, 32 * 1024),
) {
    override fun sizeOf(key: String, value: Bitmap): Int = bitmapKb(value)
}

/** 预览大图缓存：单张 2048px RGB_565 约 8MB，只留最近几张，收益是关掉后立刻重开不用重新解码。 */
internal val previewCache = object : LruCache<String, Bitmap>(24 * 1024) {
    override fun sizeOf(key: String, value: Bitmap): Int = bitmapKb(value)
}

private val imageBoundsCache = object : android.util.LruCache<String, Pair<Int, Int>>(128) {
    override fun sizeOf(key: String, value: Pair<Int, Int>) = 1
}

private fun readImageBounds(path: String): Pair<Int, Int>? = runCatching {
    val opts = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    android.graphics.BitmapFactory.decodeFile(path, opts)
    val w = opts.outWidth
    val h = opts.outHeight
    if (w > 0 && h > 0) w to h else null
}.getOrNull()

@Composable
internal fun Thumb(path: String, onClick: () -> Unit) {
    val cs = CouiTheme.colorScheme
    val cached = remember(path) { thumbCache.get(path) }
    var bounds by remember(path) { mutableStateOf(imageBoundsCache.get(path)) }
    val bmp by produceState(initialValue = cached, key1 = path) {
        if (value == null) {
            val decoded = withContext(Dispatchers.IO) {
                val b = imageBoundsCache.get(path) ?: readImageBounds(path)?.also { imageBoundsCache.put(path, it) }
                val d = decodeSampledBitmap(path, 720)
                if (d != null) thumbCache.put(path, d)
                b to d
            }
            bounds = decoded.first
            value = decoded.second
        }
    }
    val dims = when {
        bmp != null -> bmp!!.width to bmp!!.height
        bounds != null -> bounds!!
        else -> null
    } ?: return
    // 按原图比例撑成大图：横图宽最多 240dp，竖图高最多 320dp（原来固定 120dp 高，横图只有一小条）
    val ratio = (if (dims.second > 0) dims.first.toFloat() / dims.second else 1f).coerceIn(0.2f, 5f)
    val maxW = 240.dp
    val maxH = 320.dp
    val boxRatio = maxW.value / maxH.value
    val boxW = if (ratio >= boxRatio) maxW else maxH * ratio
    val boxH = if (ratio >= boxRatio) maxW / ratio else maxH
    val img = bmp
    if (img == null) {
        Box(
            Modifier
                .padding(top = 6.dp)
                .size(boxW, boxH)
                .clip(InlineMediaShape)
                .background(cs.card),
        )
        return
    }
    Image(
        bitmap = img.asImageBitmap(),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = Modifier
            .padding(top = 6.dp)
            .size(boxW, boxH)
            .clip(InlineMediaShape)
            .clickable { onClick() },
    )
}

internal fun decodeSampledBitmap(path: String, maxDim: Int): android.graphics.Bitmap? = runCatching {
    val opts = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    android.graphics.BitmapFactory.decodeFile(path, opts)
    var sample = 1
    while (opts.outWidth / sample > maxDim || opts.outHeight / sample > maxDim) sample *= 2
    android.graphics.BitmapFactory.decodeFile(
        path,
        android.graphics.BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = android.graphics.Bitmap.Config.RGB_565
        },
    )
}.getOrNull()

@Composable
internal fun ImagePreviewOverlay(path: String, onClose: () -> Unit) {
    val cachedPreview = remember(path) { previewCache.get(path) }
    val bmp by produceState<android.graphics.Bitmap?>(initialValue = cachedPreview, key1 = path) {
        if (value == null) {
            val decoded = withContext(Dispatchers.IO) { decodeSampledBitmap(path, 2048) }
            if (decoded != null) previewCache.put(path, decoded)
            value = decoded
        }
    }
    var scale by remember(path) { mutableStateOf(1f) }
    var offset by remember(path) { mutableStateOf(Offset.Zero) }
    // 大图预览是整屏浮层：返回键 / 关闭按钮都走同一条淡出路径，不再把应用退到桌面
    var visible by remember(path) { mutableStateOf(true) }
    // 直接吃 COUI 的缩放显隐：居中缩放 + 透明度 + 系统材质允许的前景模糊；
    // isPresent 会一直保持到三个通道都收尾，那时才真正移除浮层
    val scaleVisibility = rememberCouiScaleVisibility(visible = visible)
    val requestClose = { visible = false }
    BackHandler { requestClose() }
    LaunchedEffect(scaleVisibility.isPresent) {
        if (!scaleVisibility.isPresent) onClose()
    }

    Box(
        Modifier
            .fillMaxSize()
            .couiScaleVisibility(scaleVisibility)
            .background(ThemeTokens.ScrimHeavy)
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
        val img = bmp
        if (img != null) {
            Image(
                bitmap = img.asImageBitmap(),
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
                    .clip(CouiShape(16.dp, 3f))
                    .background(ThemeTokens.ScrimMedium)
                    .border(0.8.dp, ThemeTokens.OverlayBorder, CouiShape(16.dp, 3f))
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
                    .pressBounce { requestClose() }
                    .clip(CouiShape(16.dp, 3f))
                    .background(ThemeTokens.ScrimMedium)
                    .border(0.8.dp, ThemeTokens.OverlayBorder, CouiShape(16.dp, 3f))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            )
        }
    }
}


@Composable
internal fun ImageGallery(paths: List<String>, onImageClick: (String) -> Unit) {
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
internal fun GridThumb(path: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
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
    val shape = InlineMediaShape
    if (img != null) {
        Image(
            bitmap = img.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier
                .clip(shape)
                .clickable { onClick() },
        )
    } else {
        Box(
            modifier = modifier
                .clip(shape)
                .background(cs.card),
        )
    }
}

/**
 * 冷启动首帧占位。
 * 会话数据是异步从磁盘恢复的，这期间如果先渲染 [WelcomeEmptyState]，
 * 用户会看到「下午好」那一屏闪一下再跳进会话，很像卡住了。这里只画一个安静的小标记。
 */
@Composable
internal fun RestoringSessionsPlaceholder(modifier: Modifier = Modifier) {
    val cs = CouiTheme.colorScheme
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Canvas(Modifier.size(26.dp)) {
            val sw = 2.4.dp.toPx()
            val top = Offset(size.width * 0.5f, size.height * 0.16f)
            val left = Offset(size.width * 0.18f, size.height * 0.84f)
            val right = Offset(size.width * 0.82f, size.height * 0.84f)
            val tone = cs.accent.copy(alpha = 0.45f)
            drawLine(tone, top, left, strokeWidth = sw, cap = StrokeCap.Round)
            drawLine(tone, top, right, strokeWidth = sw, cap = StrokeCap.Round)
        }
        Spacer(Modifier.height(10.dp))
        Text(text = "正在恢复会话…", kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
    }
}

@Composable
internal fun WelcomeEmptyState(s: AgySession, modifier: Modifier, onPickPrompt: (String) -> Unit) {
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
        val errorColor = CouiDestructive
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
                        append(" · ${formatModelLabel(s.model, s.modelDisplayNames)}")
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
                        tint = Color.Unspecified,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
        }
    }
}



@Composable
internal fun MessageActionChip(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color = CouiTheme.colorScheme.onSurfaceVariant,
    onClick: () -> Unit,
) {
    val cs = CouiTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .pressBounce { onClick() }
            .clip(CouiShape(16.dp, 3f))
            .background(cs.surface)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(4.dp))
        androidx.compose.material3.Text(
            text = label,
            color = tint,
            fontSize = 13.sp,
            maxLines = 1,
        )
    }
}
