package com.agyapp.client

import java.util.Locale

/**
 * 最底层金融/支付物理安全红线：
 * 命中银行、支付、钱包、收银台、付款码、转账或红包界面/包名时，一律拦截操作。
 */
object SecurityGuard {

    private val targetKeywords = listOf(
        "alipay", "支付宝", "unionpay", "云闪付", "dcep", "数字人民币",
        "paypal", "venmo", "cashapp",
        "spay", "samsungpay", "samsung.android.spay", "samsung.android.samsungpass",
        "mipay", "wallet", "钱包",
        "bank", "银行", "ebank", "mbank", "pbank", "chinamworld",
        "icbc", "abchina", "cmbchina", "cmb.pb", "boc.bocsoft", "psbc",
        "citic", "pingan", "cib.cibmb", "cebbank", "spdb", "cmbc",
        "hxb", "cgb", "cgbchina", "ccb", "mybank", "webank",
        "网商", "微众", "农行", "工行", "建行", "中行", "招行", "交行",
        "邮储", "平安口袋", "中信", "浦发", "民生", "兴业", "光大", "华夏", "广发",
        "tenpay", "wxpay", "paybridge", "cashier", "payment", "remittance",
        "mallindexui", "offlineentrance", "luckymoney", "redpacket",
        "收银台", "付款码", "转账", "余额宝", "花呗", "白条", "支付密码",
    )

    private val screenTextKeywords = listOf(
        "收银台", "付款码", "支付密码", "输入密码", "确认支付",
        "确认付款", "立即支付", "立即付款", "转账金额", "免密支付",
    )

    fun isBlockedTarget(raw: String?): Boolean {
        if (raw.isNullOrBlank()) return false
        val low = raw.lowercase(Locale.ROOT)
        val hit = targetKeywords.any { low.contains(it) }
        if (hit) SecurityAuditStore.record("目标拦截", raw)
        return hit
    }

    fun isBlockedScreenText(raw: String?): Boolean {
        if (raw.isNullOrBlank() || raw.length > 48) return false
        val low = raw.lowercase(Locale.ROOT)
        val hit = screenTextKeywords.any { low.contains(it) }
        if (hit) SecurityAuditStore.record("界面文本拦截", raw)
        return hit
    }
}
