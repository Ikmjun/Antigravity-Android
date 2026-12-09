package com.agyapp.client

import android.app.Application
import android.content.Context
import android.os.PowerManager

/**
 * 进程级单例托管会话与控机 Bridge：
 * 极速省电模式：待机零驻留，Bridge 仅在 App 前台 / 任务执行中 / 虚拟屏开启时监听；
 * CLI 不做启动预热，仅在用户发消息时按需冷启动并在空闲后自动回收。
 */
class AgyApp : Application() {

    lateinit var bridge: PhoneBridgeServer
        private set

    val session: AgySession by lazy { AgySession(this) }

    @Volatile
    private var appForeground = false

    @Volatile
    private var taskRunning = false

    @Volatile
    private var vdispActive = false

    override fun onCreate() {
        super.onCreate()
        AppPrefs.init(this)
        SecurityAuditStore.init(this)
        bridge = PhoneBridgeServer(this) {
            session.refreshRuntime()
        }
    }

    fun setForeground(fg: Boolean) {
        appForeground = fg
        syncBridgeState()
    }

    fun setTaskRunning(running: Boolean) {
        taskRunning = running
        syncBridgeState()
    }

    fun setVirtualDisplayActive(active: Boolean) {
        vdispActive = active
        syncBridgeState()
    }

    @Synchronized
    fun syncBridgeState() {
        if (appForeground || taskRunning || vdispActive) {
            bridge.start()
        } else {
            bridge.stop()
        }
    }
}

fun isPowerSaveMode(ctx: Context): Boolean = runCatching {
    (ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isPowerSaveMode == true
}.getOrDefault(false)

fun isScreenInteractive(ctx: Context): Boolean = runCatching {
    (ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isInteractive != false
}.getOrDefault(true)
