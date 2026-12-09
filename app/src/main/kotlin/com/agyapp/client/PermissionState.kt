package com.agyapp.client

import android.content.Context
import android.content.pm.PackageManager
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

@Composable
fun rememberOverlayGranted(): State<Boolean> {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val state = remember(ctx) { mutableStateOf(Settings.canDrawOverlays(ctx)) }
    DisposableEffect(owner, ctx) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) {
                state.value = Settings.canDrawOverlays(ctx)
            }
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    return state
}

@Composable
fun rememberBatteryWhitelisted(): State<Boolean> {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    fun check(): Boolean = runCatching {
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager
        pm?.isIgnoringBatteryOptimizations(ctx.packageName) == true
    }.getOrDefault(false)
    val state = remember(ctx) { mutableStateOf(check()) }
    DisposableEffect(owner, ctx) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) {
                state.value = check()
            }
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    return state
}

@Composable
fun rememberPermissionGranted(permission: String): State<Boolean> {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    fun check(): Boolean = runCatching {
        ContextCompat.checkSelfPermission(ctx, permission) == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)
    val state = remember(ctx, permission) { mutableStateOf(check()) }
    DisposableEffect(owner, ctx, permission) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) {
                state.value = check()
            }
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    return state
}

/**
 * 本应用的无障碍服务是否被系统启用；返回前台时重读。
 * 以前这行读的是会话里的 `a11yReady`，只有 refreshRuntime() 才更新，
 * 用户去系统里开完权限回来仍显示「未开启」。
 */
@Composable
fun rememberA11yGranted(): State<Boolean> {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    fun check(): Boolean = runCatching {
        val enabled = Settings.Secure.getInt(ctx.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 0) == 1
        val services = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
        enabled && services.split(':').any {
            it.startsWith(ctx.packageName) && it.contains(AgyAccessibilityService::class.java.simpleName)
        }
    }.getOrDefault(false)
    val state = remember(ctx) { mutableStateOf(check()) }
    DisposableEffect(owner, ctx) {
        val obs = LifecycleEventObserver { _, e ->
            if (e == Lifecycle.Event.ON_RESUME) state.value = check()
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    return state
}
