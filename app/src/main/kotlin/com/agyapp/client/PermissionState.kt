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
