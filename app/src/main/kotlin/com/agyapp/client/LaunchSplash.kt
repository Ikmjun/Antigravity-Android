package com.agyapp.client

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.itos.coui.icon.Icon
import com.itos.coui.icons.CouiIcons
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 启动页停留时长（约 0.5 秒）。 */
internal const val LAUNCH_SPLASH_MS = 500L

/**
 * 冷启动启动页：品牌圆底 + AGY 字样，约 0.5 秒后淡出。
 * 以覆盖层方式盖在主界面上层，不阻塞主界面加载；显示起算 [LAUNCH_SPLASH_MS] 后回调 [onFinished]。
 */
@Composable
internal fun LaunchSplashOverlay(visible: Boolean, onFinished: () -> Unit) {
    val currentOnFinished by rememberUpdatedState(onFinished)
    LaunchedEffect(Unit) {
        delay(LAUNCH_SPLASH_MS)
        currentOnFinished()
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(200)),
        exit = fadeOut(tween(220)),
    ) {
        val cs = CouiTheme.colorScheme
        val iconAnim = remember { Animatable(0f) }
        val titleAnim = remember { Animatable(0f) }
        LaunchedEffect(Unit) {
            launch { iconAnim.animateTo(1f, tween(280, easing = FastOutSlowInEasing)) }
            launch {
                delay(60)
                titleAnim.animateTo(1f, tween(260, easing = FastOutSlowInEasing))
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(cs.background),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .graphicsLayer {
                            val p = iconAnim.value
                            scaleX = 0.8f + 0.2f * p
                            scaleY = 0.8f + 0.2f * p
                            alpha = p
                        }
                        .clip(CircleShape)
                        .background(cs.controlAccent),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = CouiIcons.Filled.AI,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(36.dp),
                    )
                }
                Spacer(Modifier.height(18.dp))
                Box(Modifier.graphicsLayer { alpha = titleAnim.value }) {
                    ScreenTitle(text = "AGY", color = cs.onSurface)
                }
                Spacer(Modifier.height(6.dp))
                Box(Modifier.graphicsLayer { alpha = titleAnim.value }) {
                    Text(
                        text = "本地 AI 助手",
                        kind = CouiTextKind.GroupFooter,
                        color = cs.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
