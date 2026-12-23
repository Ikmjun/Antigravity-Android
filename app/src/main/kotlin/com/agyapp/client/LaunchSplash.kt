package com.agyapp.client

import android.app.Activity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 启动页停留时长（约 0.3 秒；短促不拖沓）。 */
internal const val LAUNCH_SPLASH_MS = 200L

/**
 * 冷启动启动页：直接画应用自己的 Launcher 图标（自适应图标背景层 + 前景层，圆形裁切），
 * 下方 AGY 字样；约 [LAUNCH_SPLASH_MS] 后淡出。
 * 以覆盖层方式盖在主界面上层，不阻塞主界面加载；同时按 [dark] 设置状态栏/导航栏图标反色，
 * 避免启动瞬间状态栏图标颜色与启动页底色不一致。
 */
@Composable
internal fun LaunchSplashOverlay(visible: Boolean, dark: Boolean, onFinished: () -> Unit) {
    val currentOnFinished by rememberUpdatedState(onFinished)
    val view = LocalView.current
    SideEffect {
        val window = (view.context as? Activity)?.window ?: return@SideEffect
        val ctrl = WindowCompat.getInsetsController(window, view)
        ctrl.isAppearanceLightStatusBars = !dark
        ctrl.isAppearanceLightNavigationBars = !dark
    }
    LaunchedEffect(Unit) {
        delay(LAUNCH_SPLASH_MS)
        currentOnFinished()
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(120)),
        exit = fadeOut(tween(150)),
    ) {
        CouiTheme(darkTheme = dark) {
            val cs = CouiTheme.colorScheme
            val iconAnim = remember { Animatable(0f) }
            val titleAnim = remember { Animatable(0f) }
            LaunchedEffect(Unit) {
                launch { iconAnim.animateTo(1f, tween(190, easing = FastOutSlowInEasing)) }
                launch {
                    delay(40)
                    titleAnim.animateTo(1f, tween(170, easing = FastOutSlowInEasing))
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
                            .size(96.dp)
                            .graphicsLayer {
                                val p = iconAnim.value
                                scaleX = 0.86f + 0.14f * p
                                scaleY = 0.86f + 0.14f * p
                                alpha = p
                            }
                            .clip(CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            painter = painterResource(R.mipmap.ic_launcher_background),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                        Image(
                            painter = painterResource(R.mipmap.ic_launcher_foreground),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    Spacer(Modifier.height(16.dp))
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
}
