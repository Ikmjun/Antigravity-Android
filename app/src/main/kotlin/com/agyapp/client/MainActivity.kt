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
import android.widget.Toast
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.navigation3.runtime.NavEntry
import com.itos.coui.menu.ProvideCouiMenuBackdrop
import com.itos.coui.navigation3.CouiBackPreset
import com.itos.coui.navigation3.PredictiveBackNavDisplay
import com.itos.coui.theme.CouiTheme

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
            val backStack = remember { mutableStateListOf<String>("chat") }
            var settingsInitialPage by remember { mutableStateOf(SettingsPage.Home) }
            var pendingWebZoom by remember { mutableStateOf<WebViewZoomRequest?>(null) }
            var pendingJumpTurn by remember { mutableStateOf<Int?>(null) }
            val dark = session.resolveDarkTheme(isSystemInDarkTheme())

            fun pushRoute(route: String) {
                if (backStack.lastOrNull() != route) backStack.add(route)
            }

            fun popRoute() {
                if (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
            }

            if (!onboardingDone) {
                OnboardingScreen(session) {
                    prefs.edit().putBoolean("onboarding_done", true).apply()
                    onboardingDone = true
                }
            } else {
                CouiTheme(darkTheme = dark) {
                    val entries = backStack.map { route ->
                        when (route) {
                            "settings" -> NavEntry("settings") {
                                SettingsScreen(session, initialPage = settingsInitialPage) { popRoute() }
                            }
                            "favcards" -> NavEntry("favcards") {
                                ProvideCouiMenuBackdrop(isolateContent = false) { backdropMod ->
                                    Box(Modifier.fillMaxSize().then(backdropMod)) {
                                        CardFavoritesScreen(
                                            onBack = { popRoute() },
                                            onOpenEntry = { entry ->
                                                val sid = entry.sessionId
                                                val targetSession = session.sessions.firstOrNull { it.id == sid }
                                                if (sid.isBlank() || targetSession == null) {
                                                    Toast.makeText(this@MainActivity, "原对话已不存在", Toast.LENGTH_SHORT).show()
                                                } else {
                                                    val targetIdx = findFavoriteTurnIndex(targetSession.turns, entry)
                                                    if (sid != session.currentId) session.select(sid)
                                                    if (targetIdx != null) {
                                                        pendingJumpTurn = targetIdx
                                                    } else {
                                                        Toast.makeText(this@MainActivity, "已打开原对话，未定位到原卡片", Toast.LENGTH_SHORT).show()
                                                    }
                                                    popRoute()
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                            "terminal" -> NavEntry("terminal") {
                                TerminalScreen(onBack = { popRoute() })
                            }
                            "webzoom" -> NavEntry("webzoom") {
                                val req = pendingWebZoom
                                if (req != null) {
                                    WebViewZoomScreen(html = req.html, title = req.title, onBack = { popRoute() })
                                } else {
                                    LaunchedEffect(Unit) { popRoute() }
                                }
                            }
                            else -> NavEntry("chat") {
                                AgyScreen(
                                    session,
                                    onOpenSettings = {
                                        settingsInitialPage = SettingsPage.Home
                                        pushRoute("settings")
                                    },
                                    onOpenFavorites = { pushRoute("favcards") },
                                    onOpenTerminal = { pushRoute("terminal") },
                                    onOpenWebZoom = { html, title ->
                                        pendingWebZoom = WebViewZoomRequest(html, title)
                                        pushRoute("webzoom")
                                    },
                                    externalJumpTurn = pendingJumpTurn,
                                    onExternalJumpConsumed = { pendingJumpTurn = null },
                                )
                            }
                        }
                    }
                    // COUI 原生 PredictiveBackNavDisplay：真实双页面视差 + 跟手预测性返回 + 设备圆角卡片
                    PredictiveBackNavDisplay(
                        modifier = Modifier.fillMaxSize(),
                        entries = entries,
                        preset = CouiBackPreset.AOSP,
                        backHandlerEnabled = backStack.size > 1,
                        onBack = { popRoute() },
                    )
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
