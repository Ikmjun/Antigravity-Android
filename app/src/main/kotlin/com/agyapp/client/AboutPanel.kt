package com.agyapp.client

import com.itos.coui.shape.CouiShape
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import com.itos.coui.button.Button
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.Dialog
import com.itos.coui.layout.Group
import com.itos.coui.icons.CouiIcons
import com.itos.coui.layout.Divider
import com.itos.coui.progressbar.ProgressBar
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
internal fun AboutPanel(s: AgySession, pad: PaddingValues) {
    val cs = CouiTheme.colorScheme
    val ctx = LocalContext.current
    val versionText = remember { appVersion(ctx) }

    val ossSheet = remember { mutableStateOf(false) }
    val ackSheet = remember { mutableStateOf(false) }
    var diagBusy by remember { mutableStateOf(false) }
    val diagScope = rememberCoroutineScope()

    // ---- 检查更新 / 应用内下载安装 ----
    var checking by remember { mutableStateOf(false) }
    var updateState by remember { mutableStateOf<UpdateResult?>(null) }
    var updateDialog by remember { mutableStateOf(false) }
    var downloading by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0f) }
    var dlgMsg by remember { mutableStateOf("") }
    var readyApk by remember { mutableStateOf<String?>(null) }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    fun openUrl(url: String) {
        runCatching {
            ctx.startActivity(
                android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    fun runCheck(auto: Boolean) {
        checking = true
        readyApk = null
        dlgMsg = ""
        Thread {
            var r = checkLatestVersion(versionText) { s.openHttpConnection(it) }
            if (r is UpdateResult.Failed) {
                val direct = checkLatestVersion(versionText)
                if (direct !is UpdateResult.Failed) r = direct
            }
            AppUpdateCheck.recordResult(ctx, r)
            mainHandler.post {
                updateState = r
                checking = false
                if (!auto || r is UpdateResult.Available) updateDialog = true
            }
        }.apply { isDaemon = true }.start()
    }

    LaunchedEffect(Unit) {
        if (!checking && updateState == null) runCheck(true)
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
                    title = "检查更新",
                    value = if (checking) "检查中…" else "检查更新",
                    valueColor = cs.accent,
                    icon = CouiIcons.Filled.AppUpdate,
                    showArrow = true,
                    onClick = {
                        if (checking) return@SettingItem
                        updateState = null
                        runCheck(false)
                    },
                )
                updateState?.let { st ->
                    if (st is UpdateResult.Available && !updateDialog) {
                        Divider()
                        SettingItem(
                            title = "发现新版本 ${st.latest}",
                            value = "查看",
                            valueColor = cs.accent,
                            showArrow = true,
                            onClick = { updateDialog = true },
                        )
                    }
                }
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

    if (updateDialog) {
        val st = updateState
        if (st != null) {
            val closeDialog = { updateDialog = false }
            when (st) {
                is UpdateResult.Available -> Dialog(
                    onDismissRequest = closeDialog,
                    title = "发现新版本 ${st.latest}",
                    dismissAction = CouiDialogAction("稍后", onClick = closeDialog),
                    neutralAction = CouiDialogAction(
                        text = "更新日志",
                        style = CouiButtonStyle.Secondary,
                        onClick = { openUrl(st.pageUrl) },
                    ),
                    confirmAction = CouiDialogAction(
                        text = if (downloading) "下载中…" else if (readyApk != null) "安装" else "立即更新",
                        style = CouiButtonStyle.Primary,
                        enabled = !downloading,
                        onClick = {
                            if (!downloading) {
                                if (ctx.packageName != MAIN_PACKAGE) {
                                    android.widget.Toast.makeText(
                                        ctx,
                                        "自改版不支持应用内更新，请查看更新日志手动下载",
                                        android.widget.Toast.LENGTH_SHORT,
                                    ).show()
                                    openUrl(st.pageUrl)
                                } else {
                                    val apk = readyApk
                                    if (apk != null) {
                                        if (Build.VERSION.SDK_INT >= 26 &&
                                            !ctx.packageManager.canRequestPackageInstalls()
                                        ) {
                                            runCatching {
                                                ctx.startActivity(
                                                    Intent(
                                                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                                        Uri.parse("package:${ctx.packageName}"),
                                                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                                )
                                            }
                                            android.widget.Toast.makeText(
                                                ctx,
                                                "请允许安装未知应用，授权后返回再点安装",
                                                android.widget.Toast.LENGTH_LONG,
                                            ).show()
                                        } else if (!installApk(ctx, apk)) {
                                            android.widget.Toast.makeText(
                                                ctx,
                                                "无法打开安装器",
                                                android.widget.Toast.LENGTH_SHORT,
                                            ).show()
                                        }
                                    } else {
                                        downloading = true
                                        progress = 0f
                                        dlgMsg = ""
                                        Thread {
                                            val r = downloadApk(
                                                ctx,
                                                st.latest,
                                                openConn = { s.openHttpConnection(it) },
                                            ) { p -> mainHandler.post { progress = p } }
                                            mainHandler.post {
                                                downloading = false
                                                r.onSuccess {
                                                    readyApk = it
                                                    dlgMsg = ""
                                                }.onFailure {
                                                    dlgMsg = "下载失败：${it.message ?: it.javaClass.simpleName}"
                                                }
                                            }
                                        }.apply { isDaemon = true }.start()
                                    }
                                }
                            }
                        },
                    ),
                ) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 24.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "当前版本 $versionText → 新版本 ${st.latest}",
                            kind = CouiTextKind.ItemSummary,
                            color = cs.onSurfaceVariant,
                        )
                        if (st.notes.isNotBlank()) {
                            Text(
                                text = st.notes,
                                kind = CouiTextKind.ItemSummary,
                                color = cs.onSurfaceVariant,
                                modifier = Modifier
                                    .heightIn(max = 260.dp)
                                    .verticalScroll(rememberScrollState()),
                            )
                        }
                        if (downloading) {
                            ProgressBar(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(40.dp),
                                progress = progress.coerceIn(0f, 1f),
                                playing = true,
                                onSeek = null,
                            )
                            Text(
                                text = "正在下载 ${(progress * 100).toInt()}%",
                                kind = CouiTextKind.ItemSummary,
                                color = cs.accent,
                            )
                        } else if (dlgMsg.isNotEmpty()) {
                            Text(
                                text = dlgMsg,
                                kind = CouiTextKind.ItemSummary,
                                color = CouiDestructive,
                            )
                        } else if (readyApk != null) {
                            Text(
                                text = "已下载完成，点「安装」拉起系统安装器",
                                kind = CouiTextKind.ItemSummary,
                                color = cs.accent,
                            )
                        }
                    }
                }
                is UpdateResult.UpToDate -> Dialog(
                    onDismissRequest = closeDialog,
                    title = "检查更新",
                    confirmAction = CouiDialogAction(
                        text = "好的",
                        style = CouiButtonStyle.Primary,
                        onClick = closeDialog,
                    ),
                ) {
                    Text(
                        text = "当前已是最新版本（${st.latest}）",
                        kind = CouiTextKind.ItemSummary,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                    )
                }
                is UpdateResult.Failed -> Dialog(
                    onDismissRequest = closeDialog,
                    title = "检查更新失败",
                    confirmAction = CouiDialogAction(
                        text = "好的",
                        style = CouiButtonStyle.Primary,
                        onClick = closeDialog,
                    ),
                ) {
                    Text(
                        text = "检查失败：${st.reason}",
                        kind = CouiTextKind.ItemSummary,
                        color = CouiDestructive,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                    )
                }
            }
        }
    }
}

/** 检查更新的结果。 */
internal sealed interface UpdateResult {
    /** 已是最新版本。 */
    data class UpToDate(val latest: String) : UpdateResult

    /** 发现新版本。 */
    data class Available(val latest: String, val pageUrl: String, val notes: String = "") : UpdateResult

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
internal fun checkLatestVersion(
    current: String,
    openConn: (String) -> HttpURLConnection = { URL(it).openConnection() as HttpURLConnection },
): UpdateResult = runCatching {
    val conn = openConn(RELEASES_ATOM)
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

        val notes = Regex("<content[^>]*>(.*?)</content>", RegexOption.DOT_MATCHES_ALL)
            .find(entry)?.groupValues?.getOrNull(1)
            ?.let { parseReleaseNotes(it) }.orEmpty()

        if (compareVersion(tag, current) > 0) {
            UpdateResult.Available(tag, page, notes)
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
internal object AppUpdateCheck {
    private const val PREFS = "agy"
    private const val KEY_AT = "update_check_at"
    private const val KEY_LATEST = "update_latest"
    private const val INTERVAL_MS = 24 * 3600_000L

    fun latest(ctx: Context): String =
        ctx.getSharedPreferences(PREFS, 0).getString(KEY_LATEST, "").orEmpty()

    fun recordResult(ctx: Context, r: UpdateResult) {
        val sp = ctx.getSharedPreferences(PREFS, 0)
        sp.edit().putLong(KEY_AT, System.currentTimeMillis()).apply()
        if (r is UpdateResult.Available) sp.edit().putString(KEY_LATEST, r.latest).apply()
        else if (r is UpdateResult.UpToDate) sp.edit().remove(KEY_LATEST).apply()
    }

    /** 后台静默检查：最多 24 小时一次，不弹窗，只把结果写进 prefs。 */
    fun maybeRun(ctx: Context) {
        val sp = ctx.getSharedPreferences(PREFS, 0)
        val last = sp.getLong(KEY_AT, 0L)
        if (System.currentTimeMillis() - last < INTERVAL_MS) return
        val r = checkLatestVersion(appVersion(ctx))
        recordResult(ctx, r)
    }
}

internal fun compareVersion(a: String, b: String): Int {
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

