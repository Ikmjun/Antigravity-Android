package com.agyapp.client

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import android.content.Intent
import android.os.Bundle
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen

class MainActivity : ComponentActivity() {

    @Volatile
    private var composeReady = false

    private val askNotifications =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        splashScreen.setKeepOnScreenCondition { !composeReady }
        super.onCreate(savedInstanceState)

        // 请求屏幕支持的最高刷新率（如 120Hz），避免动画或非滑动场景掉回 60Hz
        runCatching {
            val disp = if (Build.VERSION.SDK_INT >= 30) display else @Suppress("DEPRECATION") windowManager.defaultDisplay
            val cur = disp?.mode
            val best = disp?.supportedModes
                ?.filter { cur == null || (it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight) }
                ?.maxByOrNull { it.refreshRate }
            if (best != null && cur != null && best.modeId != cur.modeId) {
                window.attributes = window.attributes.apply {
                    preferredDisplayModeId = best.modeId
                }
            }
        }

        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        val session = (application as AgyApp).session
        intent?.getStringExtra("sessionId")?.takeIf { it.isNotEmpty() }?.let { session.select(it) }
        val prefs = getSharedPreferences("agy", 0)
        val coldStart = savedInstanceState == null
        setContent {
            LaunchedEffect(Unit) {
                withFrameNanos { }
                composeReady = true
            }
            var showSplash by remember { mutableStateOf(coldStart) }
            val splashDark = run {
                val m = prefs.getInt("theme_mode", 0)
                when (m) { 1 -> true; 2 -> false; else -> isSystemInDarkTheme() }
            }
            Box(Modifier.fillMaxSize()) {
            var onboardingDone by remember { mutableStateOf(prefs.getBoolean("onboarding_done", false)) }
            var showSettings by remember { mutableStateOf(false) }
            var settingsInitialPage by remember { mutableStateOf(SettingsPage.Home) }
            BackHandler(enabled = showSettings) {
                showSettings = false
            }
            if (!onboardingDone) {
                OnboardingScreen(session) {
                    prefs.edit().putBoolean("onboarding_done", true).apply()
                    onboardingDone = true
                }
            } else {
                // 显式 fillMaxSize：AnimatedContent 过渡时会按内容尺寸测量，子页面里是 LazyColumn
                // （聊天正文 / 抽屉）时可能拿到无界高度而崩在 checkScrollableContainerConstraints。
                AnimatedContent(
                    targetState = showSettings,
                    modifier = Modifier.fillMaxSize(),
                    // COUI 视差导航转场：前进新页在上层(z=1)滑入，返回旧页在上层滑出(新页 z=-1)
                    transitionSpec = {
                        if (targetState) {
                            val spec = tween<androidx.compose.ui.unit.IntOffset>(
                                CouiMotion.FORWARD_MS, easing = CouiMotion.ForwardEasing,
                            )
                            val fade = tween<Float>(CouiMotion.FORWARD_MS, easing = CouiMotion.ForwardEasing)
                            androidx.compose.animation.ContentTransform(
                                targetContentEnter = slideInHorizontally(spec) { it },
                                initialContentExit = slideOutHorizontally(spec) { -it / 4 } + fadeOut(fade, targetAlpha = 0.85f),
                                targetContentZIndex = 1f,
                            )
                        } else {
                            val spec = tween<androidx.compose.ui.unit.IntOffset>(
                                CouiMotion.BACK_MS, easing = CouiMotion.BackEasing,
                            )
                            val fade = tween<Float>(CouiMotion.BACK_MS, easing = CouiMotion.BackEasing)
                            androidx.compose.animation.ContentTransform(
                                targetContentEnter = slideInHorizontally(spec) { -it / 4 } + fadeIn(fade, initialAlpha = 0.85f),
                                initialContentExit = slideOutHorizontally(spec) { it },
                                targetContentZIndex = -1f,
                            )
                        }
                    },
                    label = "mainSettingsNav",
                ) { inSettings ->
                    if (inSettings) {
                        SettingsScreen(session, initialPage = settingsInitialPage) { showSettings = false }
                    } else {
                        AgyScreen(
                            session,
                            onOpenSettings = {
                                settingsInitialPage = SettingsPage.Home
                                showSettings = true
                            },
                        )
                    }
                }
            }
            LaunchSplashOverlay(
                visible = showSplash,
                dark = splashDark,
                onFinished = { showSplash = false },
            )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra("sessionId")?.takeIf { it.isNotEmpty() }?.let {
            (application as AgyApp).session.select(it)
        }
    }

    override fun onStart() {
        super.onStart()
        (application as AgyApp).setForeground(true)
    }

    override fun onStop() {
        (application as AgyApp).setForeground(false)
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        (application as AgyApp).session.refreshRuntime()
    }
}
