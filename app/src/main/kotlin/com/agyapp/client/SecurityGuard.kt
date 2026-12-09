package com.agyapp.client

/**
 * 金融/支付拦截已按要求移除：所有检查恒为 false，不再阻断任何界面或操作。
 * 保留 object 与函数签名，避免改动全部调用点。
 */
object SecurityGuard {

    fun isBlockedTarget(raw: String?): Boolean = false

    fun isBlockedScreenText(raw: String?): Boolean = false
}
