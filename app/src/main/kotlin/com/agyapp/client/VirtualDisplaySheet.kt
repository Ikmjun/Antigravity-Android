package com.agyapp.client
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

import android.graphics.SurfaceTexture
import android.os.SystemClock
import android.view.Surface
import android.view.TextureView
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.aspectRatio
import kotlinx.coroutines.delay
import androidx.compose.foundation.gestures.awaitFirstDown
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.compose.ui.viewinterop.AndroidView
import kotlin.math.hypot
import com.itos.coui.button.Button
import com.itos.coui.shape.CouiShape
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme


internal sealed class StageTouchEffect(val seq: Long) {
    class Tap(
        seq: Long,
        val normX: Float,
        val normY: Float,
        val longPress: Boolean,
    ) : StageTouchEffect(seq)

    class Swipe(
        seq: Long,
        val startX: Float,
        val startY: Float,
        val endX: Float,
        val endY: Float,
        val durationMs: Int,
    ) : StageTouchEffect(seq)
}

@Composable
internal fun VirtualDisplayOverlayCard(s: AgySession, onDismiss: () -> Unit) {
    val cs = CouiTheme.colorScheme
    val ctx = LocalContext.current
    val isPaused = s.virtualDisplayPaused
    val accent = if (isPaused) cs.onSurfaceVariant else cs.accent
    var appLabel by remember { mutableStateOf(VirtualDisplayManager.currentAppLabel) }
    var touchEffect by remember { mutableStateOf<StageTouchEffect?>(null) }
    var touchSeq by remember { mutableStateOf(0L) }
    var boundSurface by remember { mutableStateOf<Surface?>(null) }

    LaunchedEffect(s.virtualDisplayId) {
        while (true) {
            val label = withContext(Dispatchers.IO) {
                VirtualDisplayManager.refreshCurrentAppLabel(ctx)
            }
            if (label.isNotBlank()) appLabel = label
            delay(2000)
        }
    }

    DisposableEffect(s.virtualDisplayId) {
        onDispose {
            val surf = boundSurface
            boundSurface = null
            VirtualDisplayManager.detachPreviewSurface(surf)
            runCatching { surf?.release() }
        }
    }

    val cardShape = CouiShape(28.dp, 3f)
    val frameShape = CouiShape(18.dp, 3f)
    val frameBorderColor = if (isPaused) {
        accent.copy(alpha = 0.52f)
    } else {
        Color.White.copy(alpha = 0.14f)
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.48f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .width(296.dp)
                .clip(cardShape)
                .background(Color.Black.copy(alpha = 0.92f))
                .border(0.85.dp, ThemeTokens.OverlayBorder, cardShape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                )
                .padding(horizontal = 10.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // ── 顶部状态圆环 + 状态文案 ───────────────────────────────────
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Canvas(Modifier.size(14.dp)) {
                    val stroke = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round)
                    drawCircle(
                        color = accent.copy(alpha = 0.25f),
                        radius = size.minDimension / 2f,
                        style = stroke,
                    )
                    drawArc(
                        color = accent,
                        startAngle = -90f,
                        sweepAngle = if (isPaused) 240f else 360f,
                        useCenter = false,
                        style = stroke,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = if (isPaused) "已暂停" else "运行中",
                    kind = CouiTextKind.ItemSummary,
                    color = Color.White,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "收起",
                    kind = CouiTextKind.GroupFooter,
                    color = ThemeTokens.OverlayTextMuted,
                    modifier = Modifier
                        .clip(CouiShape(10.dp, 3f))
                        .clickable { onDismiss() }
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }

            Spacer(Modifier.height(10.dp))

            // ── 中间画廊装裱视窗（60fps TextureView 实时渲染 + 点击/滑动接管）──
            Box(
                modifier = Modifier
                    .height(336.dp)
                    .aspectRatio(
                        VirtualDisplayManager.width.toFloat() / VirtualDisplayManager.height.toFloat(),
                        matchHeightConstraintsFirst = true,
                    )
                    .clip(frameShape)
                    .background(Color.Black)
                    .border(0.85.dp, frameBorderColor, frameShape)
                    .pointerInput(s.virtualDisplayId, isPaused) {
                        val touchSlopPx = viewConfiguration.touchSlop
                        val longPressTimeoutMs = viewConfiguration.longPressTimeoutMillis
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            down.consume()
                            val startPos = down.position
                            val downAt = SystemClock.uptimeMillis()
                            var lastPos = startPos
                            var dragged = false

                            do {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id }
                                    ?: event.changes.firstOrNull()
                                if (change != null) {
                                    lastPos = change.position
                                    if (hypot(lastPos.x - startPos.x, lastPos.y - startPos.y) > touchSlopPx) {
                                        dragged = true
                                    }
                                    change.consume()
                                }
                            } while (event.changes.any { it.pressed })

                            val w = size.width.toFloat().coerceAtLeast(1f)
                            val h = size.height.toFloat().coerceAtLeast(1f)
                            if (!s.virtualDisplayPaused) {
                                s.toggleVirtualDisplayPause()
                            }
                            val elapsed = (SystemClock.uptimeMillis() - downAt).toInt()
                            val nextSeq = touchSeq + 1L
                            touchSeq = nextSeq
                            if (dragged) {
                                val sx = (startPos.x / w).coerceIn(0f, 1f)
                                val sy = (startPos.y / h).coerceIn(0f, 1f)
                                val ex = (lastPos.x / w).coerceIn(0f, 1f)
                                val ey = (lastPos.y / h).coerceIn(0f, 1f)
                                val dur = elapsed.coerceIn(180, 900)
                                AgentHaptics.tap(ctx)
                                touchEffect = StageTouchEffect.Swipe(nextSeq, sx, sy, ex, ey, dur)
                                VirtualDisplayManager.injectSwipe(sx, sy, ex, ey, dur)
                            } else {
                                val nx = (lastPos.x / w).coerceIn(0f, 1f)
                                val ny = (lastPos.y / h).coerceIn(0f, 1f)
                                val longPress = elapsed >= longPressTimeoutMs
                                AgentHaptics.tap(ctx)
                                touchEffect = StageTouchEffect.Tap(nextSeq, nx, ny, longPress)
                                VirtualDisplayManager.injectTap(nx, ny, longPress)
                            }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                AndroidView(
                    factory = { viewCtx ->
                        TextureView(viewCtx).apply {
                            isOpaque = false
                            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                override fun onSurfaceTextureAvailable(
                                    surfaceTexture: SurfaceTexture,
                                    width: Int,
                                    height: Int,
                                ) {
                                    surfaceTexture.setDefaultBufferSize(
                                        VirtualDisplayManager.width,
                                        VirtualDisplayManager.height,
                                    )
                                    val surface = Surface(surfaceTexture)
                                    boundSurface = surface
                                    VirtualDisplayManager.attachPreviewSurface(surface)
                                }

                                override fun onSurfaceTextureSizeChanged(
                                    surfaceTexture: SurfaceTexture,
                                    width: Int,
                                    height: Int,
                                ) = Unit

                                override fun onSurfaceTextureDestroyed(surfaceTexture: SurfaceTexture): Boolean {
                                    val surf = boundSurface
                                    boundSurface = null
                                    VirtualDisplayManager.detachPreviewSurface(surf)
                                    runCatching { surf?.release() }
                                    return true
                                }

                                override fun onSurfaceTextureUpdated(surfaceTexture: SurfaceTexture) = Unit
                            }
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )

                StageTouchEffectOverlay(
                    effect = touchEffect,
                    accent = accent,
                )
            }

            Spacer(Modifier.height(10.dp))

            // ── 底部状态行（手动接管中 + 继续/暂停 + 全屏）──────────────────
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val modeText = if (isPaused) "手动接管中" else "自动运行中"
                val footerText = if (appLabel.isNotBlank()) "$appLabel · $modeText" else modeText
                Text(
                    text = footerText,
                    kind = CouiTextKind.GroupFooter,
                    color = ThemeTokens.OverlayTextSub,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                StagePillButton(
                    label = if (isPaused) "继续" else "暂停",
                    highlighted = isPaused,
                    accent = accent,
                    onClick = {
                        AgentHaptics.confirm(ctx)
                        s.toggleVirtualDisplayPause()
                    },
                )
                Spacer(Modifier.width(6.dp))
                StagePillButton(
                    label = "全屏",
                    highlighted = false,
                    accent = accent,
                    onClick = {
                        AgentHaptics.confirm(ctx)
                        VirtualDisplayManager.moveToMainDisplay(ctx)
                        onDismiss()
                    },
                )
            }

            Spacer(Modifier.height(14.dp))

            // ── 底部 3 个圆形快捷按钮（编辑/接管、播放/暂停、停止）───────────
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // 1. 编辑 / 手动接管
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .pressBounce {
                            AgentHaptics.tap(ctx)
                            if (!s.virtualDisplayPaused) s.toggleVirtualDisplayPause()
                        }
                        .clip(CircleShape)
                        .background(if (isPaused) accent.copy(alpha = 0.22f) else ThemeTokens.OverlayChipBg)
                        .border(
                            width = 0.85.dp,
                            color = if (isPaused) accent.copy(alpha = 0.65f) else ThemeTokens.OverlayChipBorder,
                            shape = CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "✎",
                        kind = CouiTextKind.ItemSummary,
                        color = if (isPaused) accent else Color.White,
                    )
                }

                // 2. 播放 / 暂停
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .pressBounce {
                            AgentHaptics.confirm(ctx)
                            s.toggleVirtualDisplayPause()
                        }
                        .clip(CircleShape)
                        .background(if (isPaused) accent.copy(alpha = 0.22f) else ThemeTokens.OverlayChipBg)
                        .border(
                            width = 0.85.dp,
                            color = if (isPaused) accent.copy(alpha = 0.65f) else ThemeTokens.OverlayChipBorder,
                            shape = CircleShape,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = if (isPaused) "▶" else "❚❚",
                        kind = CouiTextKind.ItemSummary,
                        color = if (isPaused) accent else Color.White,
                    )
                }

                // 3. 停止
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .pressBounce {
                            AgentHaptics.warn(ctx)
                            s.stop()
                            onDismiss()
                        }
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.error.copy(alpha = 0.85f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier
                            .size(13.dp)
                            .clip(CouiShape(3.dp, 3f))
                            .background(Color.White),
                    )
                }
            }
        }
    }
}

@Composable
internal fun StagePillButton(
    label: String,
    highlighted: Boolean,
    accent: Color,
    onClick: () -> Unit,
) {
    val bg = if (highlighted) accent.copy(alpha = 0.20f) else ThemeTokens.OverlayActionBg
    val textColor = if (highlighted) accent else Color.White
    Box(
        modifier = Modifier
            .height(27.dp)
            .pressBounce(onClick)
            .clip(CouiShape(13.5.dp, 3f))
            .background(bg)
            .padding(horizontal = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            kind = CouiTextKind.GroupFooter,
            color = textColor,
            maxLines = 1,
        )
    }
}

@Composable
internal fun StageTouchEffectOverlay(
    effect: StageTouchEffect?,
    accent: Color,
) {
    if (effect == null) return
    val progress = remember(effect.seq) { Animatable(0f) }
    LaunchedEffect(effect.seq) {
        val duration = when (effect) {
            is StageTouchEffect.Tap -> if (effect.longPress) 540 else 380
            is StageTouchEffect.Swipe -> effect.durationMs.coerceIn(240, 900)
        }
        progress.snapTo(0f)
        progress.animateTo(
            targetValue = 1f,
            animationSpec = tween(
                durationMillis = duration,
                easing = if (effect is StageTouchEffect.Tap) FastOutSlowInEasing else LinearEasing,
            ),
        )
    }

    val p = progress.value
    if (p >= 0.99f) return

    Canvas(modifier = Modifier.fillMaxSize()) {
        when (effect) {
            is StageTouchEffect.Tap -> {
                val center = Offset(effect.normX * size.width, effect.normY * size.height)
                val maxRadius = (if (effect.longPress) 20.dp else 15.dp).toPx()
                val minRadius = 3.5.dp.toPx()
                val radius = lerp(minRadius, maxRadius, p)
                val fade = (1f - p).coerceIn(0f, 1f)

                drawCircle(
                    color = accent.copy(alpha = 0.18f * fade),
                    radius = radius,
                    center = center,
                )
                drawCircle(
                    color = accent.copy(alpha = 0.88f * fade),
                    radius = radius,
                    center = center,
                    style = Stroke(width = 1.6.dp.toPx()),
                )
                drawCircle(
                    color = accent.copy(alpha = 0.92f * (1f - p * 0.7f)),
                    radius = 2.8.dp.toPx(),
                    center = center,
                )
            }

            is StageTouchEffect.Swipe -> {
                val sx = effect.startX * size.width
                val sy = effect.startY * size.height
                val ex = effect.endX * size.width
                val ey = effect.endY * size.height
                val curX = lerp(sx, ex, p)
                val curY = lerp(sy, ey, p)
                val fade = if (p < 0.75f) 1f else (1f - (p - 0.75f) / 0.25f).coerceIn(0f, 1f)

                drawLine(
                    color = accent.copy(alpha = 0.55f * fade),
                    start = Offset(sx, sy),
                    end = Offset(curX, curY),
                    strokeWidth = 2.2.dp.toPx(),
                    cap = StrokeCap.Round,
                )
                drawCircle(
                    color = accent.copy(alpha = 0.9f * fade),
                    radius = 4.2.dp.toPx(),
                    center = Offset(curX, curY),
                )
                drawCircle(
                    color = accent.copy(alpha = 0.36f * fade),
                    radius = 8.5.dp.toPx(),
                    center = Offset(curX, curY),
                    style = Stroke(width = 1.2.dp.toPx()),
                )
            }
        }
    }
}


