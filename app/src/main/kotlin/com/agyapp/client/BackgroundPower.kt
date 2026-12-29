package com.agyapp.client

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.withContext

internal val hasXiaomiPowerPolicy = Build.MANUFACTURER.orEmpty().lowercase() in setOf("xiaomi", "redmi", "poco")
internal val healthTotal = if (hasXiaomiPowerPolicy) 7 else 6
internal const val POWER_HINT = "在应用信息中打开「省电策略」，选择「无限制」，减少后台任务中断。可能增加耗电。"

internal enum class BackgroundPolicy(val label: String) {
    UNKNOWN("去核对"), LIMITED("未设为无限制"), ALLOWED("无限制")
}

internal fun parseBackgroundPolicy(raw: String) = when (raw.trim()) {
    "noRestrict" -> BackgroundPolicy.ALLOWED
    "miuiAuto", "restrictBg", "restrictBgActivity" -> BackgroundPolicy.LIMITED
    else -> BackgroundPolicy.UNKNOWN
}

@Composable
internal fun rememberBackgroundPolicy(): State<BackgroundPolicy> {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    return produceState(BackgroundPolicy.UNKNOWN, owner, ctx) {
        if (!hasXiaomiPowerPolicy) return@produceState
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            value = withContext(Dispatchers.IO) {
                if (!RuntimeEnv.rootMode) return@withContext BackgroundPolicy.UNKNOWN
                // 仅查询本应用当前用户的策略。无 Root 或系统版本不支持时保留手动核对。
                val user = android.os.Process.myUid() / 100000
                val sql = "SELECT bgControl FROM userTable WHERE userId=$user AND pkgName='${ctx.packageName}' LIMIT 1"
                val db = "/data/user/0/com.miui.powerkeeper/databases/user_configure.db"
                // HyperOS 会隔离应用挂载空间。仅在 Root 模式下读取当前包的省电策略。
                val query = "/system/bin/sqlite3 -readonly $db ${shq(sql)}"
                val command = "if [ -x /system/bin/nsenter ]; then /system/bin/nsenter -t 1 -m -- $query; else $query; fi"
                parseBackgroundPolicy(runSuDirect(command, 5L))
            }
            awaitCancellation()
        }
    }
}

internal fun openBackgroundPolicy(ctx: Context) {
    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))
    runCatching { ctx.startActivity(intent) }
        .onFailure { android.widget.Toast.makeText(ctx, POWER_HINT, android.widget.Toast.LENGTH_LONG).show() }
}

internal fun openBatteryPolicy(ctx: Context, granted: Boolean) {
    val intent = if (granted) Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        else Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}"))
    runCatching { ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        .onFailure { openBackgroundPolicy(ctx) }
}
