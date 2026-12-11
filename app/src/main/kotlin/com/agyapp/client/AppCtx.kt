package com.agyapp.client

import android.content.Context

/** 进程级 Application Context 持有者（供 PluginNet / PluginAuth 等无 Context 的 object 使用）。 */
internal object AppCtx {
    @Volatile
    private var app: Context? = null
    fun init(ctx: Context) { if (app == null) app = ctx.applicationContext }
    fun get(): Context? = app
}
