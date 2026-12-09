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
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

class MainActivity : ComponentActivity() {

    private val askNotifications =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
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
        setContent {
            var onboardingDone by remember { mutableStateOf(prefs.getBoolean("onboarding_done", false)) }
            var showSettings by remember { mutableStateOf(false) }
            BackHandler(enabled = showSettings) {
                showSettings = false
            }
            if (!onboardingDone) {
                OnboardingScreen(session) {
                    prefs.edit().putBoolean("onboarding_done", true).apply()
                    onboardingDone = true
                }
            } else {
                AnimatedContent(
                    targetState = showSettings,
                    transitionSpec = {
                        if (targetState) {
                            (slideInHorizontally(tween(240)) { it / 3 } + fadeIn(tween(200))) togetherWith
                                (slideOutHorizontally(tween(220)) { -it / 5 } + fadeOut(tween(180)))
                        } else {
                            (slideInHorizontally(tween(240)) { -it / 5 } + fadeIn(tween(200))) togetherWith
                                (slideOutHorizontally(tween(220)) { it / 3 } + fadeOut(tween(180)))
                        }
                    },
                    label = "mainSettingsNav",
                ) { inSettings ->
                    if (inSettings) {
                        SettingsScreen(session) { showSettings = false }
                    } else {
                        AgyScreen(session, onOpenSettings = { showSettings = true })
                    }
                }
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
