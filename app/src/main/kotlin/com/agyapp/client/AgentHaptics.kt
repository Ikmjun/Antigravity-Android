package com.agyapp.client

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings

/**
 * 精细触感反馈封装（复刻 Eta 触感语义，零外部依赖）。
 * 优先使用线性马达预定义 primitive，设备不支持时退回系统预定义 effect，全程无异常。
 */
object AgentHaptics {

    fun tap(ctx: Context) {
        perform(ctx) { vibrator ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                vibrator.arePrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_CLICK).firstOrNull() == true
            ) {
                VibrationEffect.startComposition()
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.45f)
                    .compose()
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)
            } else {
                VibrationEffect.createOneShot(12L, VibrationEffect.DEFAULT_AMPLITUDE)
            }
        }
    }

    fun confirm(ctx: Context) {
        perform(ctx) { vibrator ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                vibrator.arePrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_CLICK).firstOrNull() == true
            ) {
                VibrationEffect.startComposition()
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.55f)
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.72f, 60)
                    .compose()
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                VibrationEffect.createPredefined(VibrationEffect.EFFECT_DOUBLE_CLICK)
            } else {
                VibrationEffect.createWaveform(longArrayOf(0L, 14L, 50L, 18L), -1)
            }
        }
    }

    fun warn(ctx: Context) {
        perform(ctx) { vibrator ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                vibrator.arePrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_LOW_TICK).firstOrNull() == true
            ) {
                VibrationEffect.startComposition()
                    .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.75f)
                    .compose()
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK)
            } else {
                VibrationEffect.createOneShot(24L, VibrationEffect.DEFAULT_AMPLITUDE)
            }
        }
    }

    private inline fun perform(ctx: Context, buildEffect: (Vibrator) -> VibrationEffect) {
        if (!isSystemHapticEnabled(ctx)) return
        val vibrator = resolveVibrator(ctx) ?: return
        if (!vibrator.hasVibrator()) return
        runCatching {
            vibrator.vibrate(buildEffect(vibrator))
        }
    }

    @Suppress("DEPRECATION")
    private fun resolveVibrator(ctx: Context): Vibrator? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ctx.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            ctx.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }.getOrNull()

    @Suppress("DEPRECATION")
    private fun isSystemHapticEnabled(ctx: Context): Boolean = runCatching {
        Settings.System.getInt(
            ctx.contentResolver,
            Settings.System.HAPTIC_FEEDBACK_ENABLED,
            1,
        ) != 0
    }.getOrDefault(true)
}
