package com.agyapp.client

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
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

    private var pendingNewChat by mutableStateOf(false)

    private fun wantsNewChat(intent: Intent?): Boolean =
        intent != null && (intent.action == ACTION_NEW_CHAT || intent.getBooleanExtra("new_chat", false))

    private val askNotifications =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        val session = (application as AgyApp).session
        val prefs = getSharedPreferences("agy", 0)
        val onboardingDoneAtLaunch = prefs.getBoolean("onboarding_done", false)
        // 系统启动遮罩一直盖到会话数据加载完、首屏会话滚到底画好再退场，
        // 这样用户直接看到恢复好的会话，不会看到中间的「正在恢复会话…」占位。
        splashScreen.setKeepOnScreenCondition {
            !composeReady || (onboardingDoneAtLaunch &&
                (!session.sessionsLoaded || !session.startupChatReady))
        }
        // 超时兜底：加载异常时最多 5 秒也必须退出启动遮罩
        Handler(Looper.getMainLooper()).postDelayed({
            runCatching { splashScreen.setKeepOnScreenCondition { false } }
        }, 5_000L)
        super.onCreate(savedInstanceState)
        registerShortcuts()
        if (wantsNewChat(intent)) pendingNewChat = true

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

        selectSessionIfExists(session, intent?.getStringExtra("sessionId"))
        setContent {
            LaunchedEffect(Unit) {
                withFrameNanos { }
                composeReady = true
            }
            LaunchedEffect(session.sessionsLoaded, pendingNewChat) {
                if (pendingNewChat && session.sessionsLoaded) {
                    session.newSession()
                    pendingNewChat = false
                }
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
            }
        }
    }


    /** 用运行时包名注册「新会话」动态快捷方式，主版/自改版等变体各归各的包。 */
    private fun registerShortcuts() {
        runCatching {
            val info = ShortcutInfoCompat.Builder(this, "new_chat")
                .setShortLabel(getString(R.string.shortcut_new_chat))
                .setLongLabel(getString(R.string.shortcut_new_chat_long))
                .setIcon(IconCompat.createWithResource(this, R.mipmap.ic_launcher))
                .setIntent(
                    Intent(this, MainActivity::class.java)
                        .setAction(ACTION_NEW_CHAT)
                        .putExtra("new_chat", true),
                )
                .setCategories(setOf("android.shortcut.conversation"))
                .build()
            ShortcutManagerCompat.setDynamicShortcuts(this, listOf(info))
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val session = (application as AgyApp).session
        if (!getSharedPreferences("agy", 0).getBoolean("onboarding_done", false)) return
        selectSessionIfExists(session, intent.getStringExtra("sessionId"))
        if (wantsNewChat(intent)) {
            if (session.sessionsLoaded) session.newSession() else pendingNewChat = true
        }
    }

    /** 只切到确实存在的会话，避免外部 intent 带错 id 切出空会话。 */
    private fun selectSessionIfExists(session: AgySession, id: String?) {
        if (id.isNullOrEmpty()) return
        if (session.sessions.any { it.id == id }) session.select(id)
    }

    companion object {
        const val ACTION_NEW_CHAT = "com.agyapp.client.NEW_CHAT"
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
