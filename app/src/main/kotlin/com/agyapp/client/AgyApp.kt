package com.agyapp.client

import android.app.Application

/**
 * 进程级单例托管会话与控机 Bridge：
 * 折叠/展开或进入分屏重建 Activity 时不丢失对话与常驻 ACP 通道。
 */
class AgyApp : Application() {

    lateinit var bridge: PhoneBridgeServer
        private set

    val session: AgySession by lazy { AgySession(this) }

    override fun onCreate() {
        super.onCreate()
        AppPrefs.init(this)
        SecurityAuditStore.init(this)
        bridge = PhoneBridgeServer(this) {
            session.refreshRuntime()
        }
        bridge.start()
        session.warmupAcp()
    }
}
