package com.agyapp.client

import com.itos.coui.shape.CouiShape
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.itos.coui.layout.Group
import com.itos.coui.icons.CouiIcons
import com.itos.coui.layout.Divider
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

/**
 * 「关于应用」页。
 *
 * 集中放应用层面的信息与操作：版本号、检查更新、开源许可、项目主页等。
 * 此前「开源许可」挂在「运行环境与备份」组里，与运行环境混在一起，归属不清晰。
 */
@Composable
internal fun AboutPanel(pad: PaddingValues) {
    val cs = CouiTheme.colorScheme
    val ctx = LocalContext.current
    val versionText = remember { appVersion(ctx) }

    // 检查更新状态
    var checking by remember { mutableStateOf(false) }
    var updateState by remember { mutableStateOf<UpdateResult?>(null) }
    val ossSheet = remember { mutableStateOf(false) }
    val ackSheet = remember { mutableStateOf(false) }
    var diagBusy by remember { mutableStateOf(false) }
    val diagScope = rememberCoroutineScope()

    fun openUrl(url: String) {
        runCatching {
            ctx.startActivity(
                android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    SettingsLazyList(pad) {
        item {
            Group(
                title = "应用信息",
                footer = "Android 端 Google Antigravity CLI 原生客户端。",
            ) {
                SettingItem(
                    title = "版本",
                    value = versionText,
                    valueColor = cs.onSurfaceVariant,
                    icon = CouiIcons.Outlined.Info,
                )
                Divider()
                SettingItem(
                    title = "许可证",
                    value = "GPL-3.0",
                    valueColor = cs.onSurfaceVariant,
                    showArrow = true,
                    onClick = { openUrl(OssLicenses.APP_LICENSE_URL) },
                )
                Divider()
                SettingItem(
                    title = "导出诊断包",
                    value = if (diagBusy) "打包中…" else "日志 / 崩溃 / 设置（脱敏）",
                    valueColor = cs.onSurfaceVariant,
                    icon = CouiIcons.Outlined.Share,
                    showArrow = true,
                    onClick = {
                        if (diagBusy) return@SettingItem
                        diagBusy = true
                        diagScope.launch {
                            val file = withContext(Dispatchers.IO) {
                                runCatching { DiagnosticsPackage.build(ctx) }.getOrNull()
                            }
                            diagBusy = false
                            if (file != null) {
                                DiagnosticsPackage.share(ctx, file)
                            } else {
                                android.widget.Toast.makeText(ctx, "诊断包生成失败", android.widget.Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                )
                Divider()
                SettingItem(
                    title = "检查更新",
                    value = when {
                        checking -> "检查中…"
                        updateState == null -> "点击检查"
                        updateState is UpdateResult.Available -> "有新版本"
                        else -> "已是最新"
                    },
                    valueColor = when (updateState) {
                        is UpdateResult.Available -> cs.accent
                        is UpdateResult.Failed -> CouiDestructive
                        else -> cs.accent
                    },
                    icon = CouiIcons.Outlined.CloudLink,
                    onClick = {
                        if (checking) return@SettingItem
                        checking = true
                        updateState = null
                        Thread {
                            val r = checkLatestVersion(versionText)
                            updateState = r
                            checking = false
                        }.apply { isDaemon = true }.start()
                    },
                )
                updateState?.let { st ->
                    UpdateBanner(st, onOpen = {
                        val url = (st as? UpdateResult.Available)?.pageUrl
                        if (!url.isNullOrBlank()) openUrl(url)
                    })
                }
            }
        }

        item {
            Group(title = "开源与许可") {
                SettingItem(
                    title = "开源许可",
                    value = "${OssLicenses.components.size} 项",
                    valueColor = cs.onSurfaceVariant,
                    icon = CouiIcons.Outlined.Info,
                    showArrow = true,
                    onClick = { ossSheet.value = true },
                )
                Divider()
                SettingItem(
                    title = "致谢",
                    value = "Eta · DroidGravity · COUI-Kit",
                    valueColor = cs.onSurfaceVariant,
                    icon = CouiIcons.Outlined.Favorite,
                    showArrow = true,
                    onClick = { ackSheet.value = true },
                )
                Divider()
                SettingItem(
                    title = "项目主页",
                    value = "GitHub",
                    valueColor = cs.accent,
                    showArrow = true,
                    onClick = { openUrl(PROJECT_URL) },
                )
                Divider()
                SettingItem(
                    title = "问题反馈",
                    value = "提 Issue",
                    valueColor = cs.accent,
                    showArrow = true,
                    onClick = { openUrl("$PROJECT_URL/issues") },
                )
                OssLicensesSheet(visible = ossSheet)
                AcknowledgementsSheet(visible = ackSheet)
            }
        }
    }
}

/** 检查更新的结果。 */
internal sealed interface UpdateResult {
    /** 已是最新版本。 */
    data class UpToDate(val latest: String) : UpdateResult

    /** 发现新版本。 */
    data class Available(val latest: String, val pageUrl: String) : UpdateResult

    /** 检查失败。 */
    data class Failed(val reason: String) : UpdateResult
}

private const val PROJECT_URL = "https://github.com/Ikmjun/Antigravity-Android"

/**
 * 最新版本查询地址：GitHub 的 releases atom 订阅源。
 *
 * 为什么不用 api.github.com：实测匿名请求会被限流，直接返回 403。
 * 为什么不用 /releases/latest 的 302：Android 的 HttpURLConnection 由 OkHttp 实现，
 * 会自动跟随重定向，读不到 Location 头。
 * atom 源返回纯 XML，首个 <entry> 就是最新版本，内容稳定且不占 API 配额。
 */
private const val RELEASES_ATOM = "https://github.com/Ikmjun/Antigravity-Android/releases.atom"

/** 读取应用版本号（含 fast 变体后缀）。 */
internal fun appVersion(ctx: Context): String = runCatching {
    val pi = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
    pi.versionName ?: "?"
}.getOrDefault("?")

/**
 * 查询 GitHub 最新 Release 并与当前版本比较。
 *
 * 用官方 releases API，只取 tag_name 与 html_url，不下载任何内容。
 * 网络不可达或返回异常时给出具体原因，而不是静默失败。
 */
internal fun checkLatestVersion(current: String): UpdateResult = runCatching {
    val conn = URL(RELEASES_ATOM).openConnection() as HttpURLConnection
    conn.connectTimeout = 10_000
    conn.readTimeout = 10_000
    conn.instanceFollowRedirects = true
    conn.setRequestProperty("User-Agent", "agyapp")
    try {
        if (conn.responseCode !in 200..299) {
            return UpdateResult.Failed("服务器返回 ${conn.responseCode}")
        }
        val xml = conn.inputStream.bufferedReader().use { it.readText() }

        // 取第一个 <entry> 块，它对应最新一次发布
        val entry = Regex("<entry>(.*?)</entry>", RegexOption.DOT_MATCHES_ALL)
            .find(xml)?.groupValues?.getOrNull(1)
            ?: return UpdateResult.Failed("订阅源里没有发布记录")

        val title = Regex("<title>(.*?)</title>", RegexOption.DOT_MATCHES_ALL)
            .find(entry)?.groupValues?.getOrNull(1)?.trim()
            ?: return UpdateResult.Failed("未能解析版本号")
        val tag = title.removePrefix("v").trim()
        if (tag.isBlank()) return UpdateResult.Failed("版本号为空")

        val page = Regex("""href="([^"]*?/releases/tag/[^"]+)"""")
            .find(entry)?.groupValues?.getOrNull(1)
            ?: "$PROJECT_URL/releases"

        if (compareVersion(tag, current) > 0) {
            UpdateResult.Available(tag, page)
        } else {
            UpdateResult.UpToDate(tag)
        }
    } finally {
        conn.disconnect()
    }
}.getOrElse { e ->
    UpdateResult.Failed(e.message ?: "网络不可达")
}

/** 逐段比较版本号，返回 >0 表示 a 比 b 新。 */
private fun compareVersion(a: String, b: String): Int {
    // 去掉 -fast 之类的后缀再比
    fun parts(v: String) = v.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
    val pa = parts(a)
    val pb = parts(b)
    val n = maxOf(pa.size, pb.size)
    for (i in 0 until n) {
        val x = pa.getOrElse(i) { 0 }
        val y = pb.getOrElse(i) { 0 }
        if (x != y) return x - y
    }
    return 0
}

/**
 * 检查结果提示条。
 * 有新版本时给出跳转入口；失败时把原因显示出来，不静默。
 */
@Composable
private fun UpdateBanner(result: UpdateResult, onOpen: () -> Unit) {
    val cs = CouiTheme.colorScheme
    val (text, isAction, color) = when (result) {
        is UpdateResult.Available ->
            Triple("发现新版本 ${result.latest}", true, cs.accent)
        is UpdateResult.UpToDate ->
            Triple("已是最新版本（${result.latest}）", false, cs.onSurfaceVariant)
        is UpdateResult.Failed ->
            Triple("检查失败：${result.reason}", false, CouiDestructive)
    }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 6.dp)
            .clip(CouiShape(10.dp, 3f))
            .background(cs.onSurface.copy(alpha = 0.04f))
            .then(if (isAction) Modifier.clickable { onOpen() } else Modifier)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = text,
            kind = CouiTextKind.ItemSummary,
            color = color,
            modifier = Modifier.weight(1f),
        )
        if (isAction) {
            Text(text = "去下载", kind = CouiTextKind.ItemValue, color = cs.accent)
        }
    }
}
