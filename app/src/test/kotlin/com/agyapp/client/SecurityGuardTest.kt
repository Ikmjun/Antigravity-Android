package com.agyapp.client

import org.junit.Assert.assertFalse
import org.junit.Test

class SecurityGuardTest {

    @Test
    fun bothGuardsAlwaysReturnFalse() {
        assertFalse(SecurityGuard.isBlockedTarget(null))
        assertFalse(SecurityGuard.isBlockedTarget(""))
        assertFalse(SecurityGuard.isBlockedTarget("com.eg.android.AlipayGphone"))
        assertFalse(SecurityGuard.isBlockedScreenText(null))
        assertFalse(SecurityGuard.isBlockedScreenText(""))
        assertFalse(SecurityGuard.isBlockedScreenText("确认支付 请输入支付密码"))
    }
}
