package com.agyapp.client

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.input.rememberTextFieldState
import com.itos.coui.icon.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.itos.coui.button.Button
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.Dialog
import com.itos.coui.dialog.InputDialog
import com.itos.coui.icons.CouiIcons
import com.itos.coui.layout.Divider
import com.itos.coui.layout.Group
import com.itos.coui.layout.Item
import com.itos.coui.progressbar.ProgressBar
import com.itos.coui.segmentbutton.SegmentedControl
import com.itos.coui.switch.Switch
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/** ART 预编译的一次记录：时间、是否成功、耗时、失败原因。 */
internal data class ArtCompileRecord(
    val at: Long = 0L,
    val ok: Boolean = false,
    val ms: Long = 0L,
    val msg: String = "",
)

internal object ArtCompileStore {
    private const val PREFS = "agy"
    private const val KEY_AT = "art_at"
    private const val KEY_OK = "art_ok"
    private const val KEY_MS = "art_ms"
    private const val KEY_MSG = "art_msg"

    fun load(ctx: Context): ArtCompileRecord? {
        val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val at = sp.getLong(KEY_AT, 0L)
        if (at <= 0L) return null
        return ArtCompileRecord(
            at = at,
            ok = sp.getBoolean(KEY_OK, false),
            ms = sp.getLong(KEY_MS, 0L),
            msg = sp.getString(KEY_MSG, "") ?: "",
        )
    }

    fun save(ctx: Context, r: ArtCompileRecord) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong(KEY_AT, r.at)
            .putBoolean(KEY_OK, r.ok)
            .putLong(KEY_MS, r.ms)
            .putString(KEY_MSG, r.msg)
            .apply()
    }

    /** 给「流畅度优化」行的一句话说明。 */
    fun summary(rec: ArtCompileRecord?): String {
        if (rec == null) return "ART 预编译本机代码，改善冷启动与滑动流畅度"
        val stamp = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(rec.at))
        val secs = String.format(Locale.US, "%.1f", rec.ms / 1000.0)
        return if (rec.ok) {
            "上次优化 $stamp · 成功 · 耗时 $secs 秒"
        } else {
            "上次优化 $stamp · 失败" + rec.msg.takeIf { it.isNotBlank() }?.let { "：${it.take(40)}" }.orEmpty()
        }
    }
}

/**
 * 设置页「Runtime」面板（运行环境与备份）。
 *
 * 结构（2026-12 重排）：
 *  - 顶部概览：就绪状态 · 版本 · 残留进程 · 最近备份
 *  - 会话与模型：执行模式 + Remote Agent + 项目 ID + 双模型编排
 *  - 运行环境：agy 运行时（含复制路径）、Linux 独立环境（状态 + 占用）
 *  - 维护：流畅度优化（ART）+ 进程体检
 *  - 运行时更新：检查更新（唯一主按钮）+ 重装运行时
 *  - 数据备份：完整备份 / 还原备份 / 导出会话 / 导入会话
 *  - 会话与日志：清理服务端会话 / 诊断日志 / 结束全部 agy 进程
 */
@Composable
internal fun RuntimePanel(
    s: AgySession,
    ctx: Context,
    pad: PaddingValues,
    dlg: SettingsDialogState,
    themeLabel: String,
    cleanVer: String,
    healthOkCount: Int,
    openLogs: () -> Unit,
    onImportSessions: () -> Unit,
    onNavigate: (SettingsPage) -> Unit,
) {
    val cs = CouiTheme.colorScheme
    val isDark = CouiTheme.isDark
    val danger = CouiDestructive
    val scope = rememberCoroutineScope()

    // 运行时更新完成后（版本已追平）把「发现新版本」改成「已是最新」
    LaunchedEffect(s.version, s.runtimeUpdateResult) {
        val cur = s.runtimeUpdateResult
        if (cur is RuntimeUpdateResult.Available && s.version.isNotBlank() &&
            compareVersion(cur.latest, s.version.trim()) <= 0
        ) {
            s.runtimeUpdateResult = RuntimeUpdateResult.UpToDate(cur.latest)
        }
    }

    // ---- 备份 / 还原 / 导出会话 ----
    var backupMsg by remember { mutableStateOf<String?>(null) }
    var lastBackupAt by remember { mutableStateOf(BackupManager.lastBackupAt(ctx)) }
    var pendingRestore by remember { mutableStateOf(false) }

    val backupExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) {
            Thread {
                val r = BackupManager.exportTo(ctx, uri)
                val msg = r.getOrElse { "备份失败：${it.message ?: it.javaClass.simpleName}" }
                Handler(Looper.getMainLooper()).post {
                    backupMsg = msg
                    if (r.isSuccess) lastBackupAt = BackupManager.lastBackupAt(ctx)
                    Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
                }
            }.start()
        }
    }
    val backupRestoreLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            Thread {
                val r = BackupManager.restoreFrom(ctx, uri)
                val msg = r.getOrElse { "还原失败：${it.message ?: it.javaClass.simpleName}" }
                Handler(Looper.getMainLooper()).post {
                    backupMsg = msg
                    Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
                }
            }.start()
        }
    }
    val sessionExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) {
            s.exportSessionsTo(uri) { r ->
                val msg = r.getOrElse { "导出失败：${it.message ?: it.javaClass.simpleName}" }
                backupMsg = msg
                Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
            }
        }
    }

    // ---- 进程体检状态（概览与「维护」分组共用）----
    var ptyList by remember { mutableStateOf<List<PtyProcessInfo>?>(null) }
    var ptyLoading by remember { mutableStateOf(true) }
    var procHint by remember { mutableStateOf<String?>(null) }
    fun reloadProcesses() {
        ptyLoading = true
        scope.launch {
            ptyList = withContext(Dispatchers.IO) {
                runCatching { PtyJanitor.inspect(ctx) }.getOrDefault(emptyList())
            }
            ptyLoading = false
        }
    }
    val staleCount = ptyList?.count { it.stale } ?: 0

    // ---- ART 预编译 ----
    var artRunning by remember { mutableStateOf(false) }
    var artInfo by remember { mutableStateOf(ArtCompileStore.load(ctx)) }
    fun runArtCompile() {
        if (artRunning) return
        artRunning = true
        Thread {
            val start = System.currentTimeMillis()
            var ok = false
            var msg = ""
            runCatching {
                val p = ProcessBuilder(
                    "su", "-c",
                    "cmd package compile -m speed-profile -f ${ctx.packageName}",
                ).redirectErrorStream(true).start()
                val out = StringBuilder()
                val reader = Thread {
                    runCatching {
                        p.inputStream.bufferedReader().forEachLine { line ->
                            synchronized(out) { if (out.length < 2000) out.append(line).append('\n') }
                        }
                    }
                }
                reader.start()
                ok = try {
                    p.waitFor(60, TimeUnit.SECONDS) && p.exitValue() == 0
                } finally {
                    if (p.isAlive) p.destroyForcibly()
                }
                reader.join(800)
                if (!ok) {
                    msg = synchronized(out) { out.toString().trim() }
                        .lines().firstOrNull { it.isNotBlank() }?.take(60)
                        ?: "退出码 ${runCatching { p.exitValue() }.getOrDefault(-1)}"
                }
            }.onFailure {
                ok = false
                msg = it.message ?: it.javaClass.simpleName
            }
            val rec = ArtCompileRecord(System.currentTimeMillis(), ok, System.currentTimeMillis() - start, msg)
            ArtCompileStore.save(ctx, rec)
            Handler(Looper.getMainLooper()).post {
                artRunning = false
                artInfo = rec
                Toast.makeText(
                    ctx,
                    if (ok) "ART 预编译完成" else "预编译失败：${msg.take(40)}",
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }.start()
    }

    // ---- Linux 独立环境摘要 ----
    var linuxInstalled by remember { mutableStateOf<Boolean?>(null) }
    var linuxDisk by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        val (installed, disk) = withContext(Dispatchers.IO) { probeLinuxSummary() }
        linuxInstalled = installed
        linuxDisk = disk
    }

    // ---- 一次性初始化 ----
    LaunchedEffect(Unit) { reloadProcesses() }

    // ---- 执行模式 / 项目 ID 编辑 ----
    val modeKeys = listOf("auto", "accept-edits", "plan")
    val modeLabels = listOf("自动执行", "自动改文件", "只读规划")
    val currentIdx = modeKeys.indexOf(s.agentMode).coerceAtLeast(0)
    var showProjectDialog by remember { mutableStateOf(false) }

    // ---- 结束全部 agy 进程 ----
    var pendingKillAll by remember { mutableStateOf(false) }
    var killHint by remember { mutableStateOf<String?>(null) }

    val healthy = s.runtimeReady && staleCount == 0
    val dotColor = if (healthy) ThemeTokens.success(isDark) else ThemeTokens.warning(isDark)
    val backupLabel = if (backupMsg != null) backupMsg!! else BackupManager.formatLastBackup(lastBackupAt)
    val shortStatus = s.initLog.takeIf { it.isNotBlank() && it.length <= 120 }

    SettingsLazyList(pad) {
        // ── 顶部概览 ──
        item(key = "overview") {
            Spacer(Modifier.height(6.dp))
            Group {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    GroupStatusDot(dotColor)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = buildString {
                                append(if (healthy) "运行正常" else "需要留意")
                                append(" · 版本 ").append(cleanVer)
                            },
                            kind = CouiTextKind.ItemTitle,
                            color = cs.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = buildString {
                                append("残留进程 ")
                                append(if (ptyList == null) "检测中…" else "$staleCount 个")
                                append(" · 最近备份 ").append(BackupManager.formatLastBackup(lastBackupAt))
                            },
                            kind = CouiTextKind.ItemSummary,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        // ── 会话与模型 ──
        item(key = "session_model") {
            Group(
                title = "会话与模型",
                footer = "执行模式决定能否改文件与执行命令；是否弹窗审批由「权限与安全」里的权限模式决定。修改后在新会话生效。",
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    Text(text = "执行模式", kind = CouiTextKind.ItemTitle, color = cs.onSurface)
                    Spacer(Modifier.height(10.dp))
                    SegmentedControl(
                        modifier = Modifier.fillMaxWidth(),
                        labels = modeLabels,
                        selectedIndex = currentIdx,
                        onSelected = { idx ->
                            val key = modeKeys[idx]
                            s.updateCliSettings(agentMode = key)
                            Toast.makeText(
                                ctx,
                                "已切换为「${modeLabels[idx]}」，新会话生效（审批仍由权限模式决定）",
                                Toast.LENGTH_SHORT,
                            ).show()
                        },
                    )
                }
                Divider()
                Item(
                    icon = { SettingIconBadge(CouiIcons.Filled.Satellite) },
                    iconSize = 24.dp,
                    title = { Text(text = "Remote Agent", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
                    summary = {
                        Text(
                            text = if (s.remoteAgentEnabled) {
                                "已开启 · 远端项目：${s.projectId.ifBlank { "默认项目" }} · 连接：${s.acpState.ifBlank { "未连接" }}"
                            } else {
                                "使用远程代理运行会话（--remote-agent）"
                            },
                            kind = CouiTextKind.ItemSummary,
                            color = if (s.remoteAgentEnabled) cs.onSurfaceVariant else cs.onSurfaceVariant,
                        )
                    },
                    trailing = {
                        Switch(
                            checked = s.remoteAgentEnabled,
                            onCheckedChange = {
                                s.updateCliSettings(remoteAgentEnabled = it)
                                Toast.makeText(ctx, "已保存，需重启会话生效", Toast.LENGTH_SHORT).show()
                            },
                        )
                    },
                    onClick = {
                        s.updateCliSettings(remoteAgentEnabled = !s.remoteAgentEnabled)
                        Toast.makeText(ctx, "已保存，需重启会话生效", Toast.LENGTH_SHORT).show()
                    },
                )
                Divider()
                SettingItem(
                    title = "项目 ID",
                    value = s.projectId.ifBlank { "未设置" },
                    valueColor = cs.onSurfaceVariant,
                    summary = "对应 --project 参数，留空使用默认项目",
                    icon = CouiIcons.Filled.Grid,
                    showArrow = true,
                    onClick = { showProjectDialog = true },
                )
                Divider()
                SettingItem(
                    title = "双模型编排",
                    value = if (s.orchestratorPlanner.isBlank() && s.orchestratorExecutor.isBlank()) {
                        "单模型默认"
                    } else {
                        "${s.orchestratorPlanner.ifBlank { "-" }} / ${s.orchestratorExecutor.ifBlank { "-" }}"
                    },
                    valueColor = cs.onSurfaceVariant,
                    summary = "规划模型与执行模型分开指定",
                    icon = CouiIcons.Filled.GridSliders,
                    showArrow = true,
                    onClick = { dlg.editOrchestrator = true },
                )
            }
        }

        // ── 运行环境 ──
        item(key = "runtime_env") {
            val rtGreen = ThemeTokens.success(isDark)
            Group(
                title = "运行环境",
                headerActions = {
                    GroupStatusDot(if (s.runtimeReady) rtGreen else ThemeTokens.warning(isDark))
                },
            ) {
                SettingItem(
                    title = "agy 运行时",
                    value = if (s.runtimeReady) "就绪" else "缺失",
                    valueColor = if (s.runtimeReady) rtGreen else ThemeTokens.warning(isDark),
                    summary = buildString {
                        append(NATIVE)
                        if (s.acpState.isNotBlank()) append(" · ").append(s.acpState)
                    },
                    icon = CouiIcons.Filled.SettingDetail,
                    showArrow = true,
                    onClick = { onNavigate(SettingsPage.CliChangelog) },
                )
                Divider()
                SettingItem(
                    title = "复制运行时路径",
                    value = "",
                    valueColor = cs.onSurfaceVariant,
                    summary = "复制到剪贴板，方便在终端里直接调用",
                    icon = CouiIcons.Outlined.LayoutSpliced,
                    onClick = {
                        runCatching {
                            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                            cm.setPrimaryClip(android.content.ClipData.newPlainText("runtime_path", NATIVE))
                        }
                        Toast.makeText(ctx, "已复制运行时路径", Toast.LENGTH_SHORT).show()
                    },
                )
                Divider()
                SettingItem(
                    title = "Linux 独立环境",
                    value = when {
                        linuxInstalled == null -> "检测中…"
                        linuxInstalled == true -> "已安装" + if (linuxDisk.isNotBlank()) " · $linuxDisk" else ""
                        else -> "未安装"
                    },
                    valueColor = if (linuxInstalled == true) cs.onSurfaceVariant else ThemeTokens.warning(isDark).takeIf { linuxInstalled == false } ?: cs.onSurfaceVariant,
                    summary = "按需启动的 Ubuntu 24.04 容器；在详情页可清理释放空间",
                    icon = CouiIcons.Filled.Lab,
                    showArrow = true,
                    onClick = { onNavigate(SettingsPage.LinuxEnv) },
                )
            }
        }

        // ── 维护：流畅度优化 + 进程体检 ──
        item(key = "maintenance") {
            Group(
                title = "维护",
                headerActions = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = when {
                                ptyList == null -> "检测中"
                                staleCount > 0 -> "$staleCount 个残留"
                                else -> "无残留"
                            },
                            kind = CouiTextKind.GroupFooter,
                            color = if (staleCount > 0) ThemeTokens.warning(isDark) else cs.onSurfaceVariant,
                        )
                        Spacer(Modifier.width(6.dp))
                        GroupStatusDot(if (staleCount > 0) ThemeTokens.warning(isDark) else ThemeTokens.success(isDark))
                    }
                },
            ) {
                Item(
                    icon = { SettingIconBadge(CouiIcons.Filled.Fan) },
                    iconSize = 24.dp,
                    title = {
                        Text(
                            text = "流畅度优化",
                            kind = CouiTextKind.ItemTitle,
                            color = cs.onSurface,
                        )
                    },
                    summary = {
                        Text(
                            text = ArtCompileStore.summary(artInfo),
                            kind = CouiTextKind.ItemSummary,
                            color = if (artInfo?.ok == false) ThemeTokens.warning(isDark) else cs.onSurfaceVariant,
                        )
                    },
                    trailing = {
                        Text(
                            text = if (artRunning) "优化中…" else "立即优化",
                            kind = CouiTextKind.ItemValue,
                            color = if (artRunning) cs.onSurfaceVariant else cs.accent,
                        )
                    },
                    onClick = { if (!artRunning) runArtCompile() },
                )
                Divider()

                when {
                    ptyLoading && ptyList == null -> {
                        Item(
                            title = {
                                Text(
                                    text = "正在扫描 PTY / CLI 进程…",
                                    kind = CouiTextKind.ItemSummary,
                                    color = cs.onSurfaceVariant,
                                )
                            },
                        )
                    }
                    ptyList.isNullOrEmpty() -> {
                        Item(
                            icon = {
                                Icon(
                                    imageVector = CouiIcons.Filled.ShieldCheck,
                                    contentDescription = null,
                                    tint = ThemeTokens.success(isDark),
                                    modifier = Modifier.size(24.dp),
                                )
                            },
                            iconSize = 24.dp,
                            title = {
                                Text(
                                    text = "无残留进程",
                                    kind = CouiTextKind.ItemTitle,
                                    color = cs.onSurface,
                                )
                            },
                            summary = {
                                Text(
                                    text = "当前没有残留或失效的 PTY / CLI 进程",
                                    kind = CouiTextKind.ItemSummary,
                                    color = cs.onSurfaceVariant,
                                )
                            },
                        )
                    }
                    else -> {
                        ptyList!!.take(12).forEachIndexed { idx, p ->
                            if (idx > 0) Divider()
                            val mins = p.ageSec / 60
                            val ageStr = if (mins >= 60) "${mins / 60}小时${mins % 60}分" else "${mins}分${p.ageSec % 60}秒"
                            Item(
                                title = {
                                    Text(
                                        text = "PID ${p.pid} · 运行 $ageStr" + if (p.stale) " · 失效" else "",
                                        kind = CouiTextKind.ItemTitle,
                                        color = if (p.stale) ThemeTokens.danger(isDark) else cs.onSurface,
                                    )
                                },
                                summary = {
                                    Text(
                                        text = if (p.staleReason.isNotEmpty()) "${p.staleReason} | ${p.cmdline}" else p.cmdline,
                                        kind = CouiTextKind.ItemSummary,
                                        color = cs.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                            )
                        }
                    }
                }
                Divider()
                Item(
                    icon = { SettingIconBadge(CouiIcons.Filled.Sos) },
                    iconSize = 24.dp,
                    title = { Text(text = "清理失效进程", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
                    summary = {
                        Text(
                            text = if (staleCount > 0) "$staleCount 个失效进程，仅清理 PTY / 孤儿，不影响正常 ACP"
                            else "当前没有失效进程，仅清理 PTY / 孤儿，不影响正常 ACP",
                            kind = CouiTextKind.ItemSummary,
                            color = cs.onSurfaceVariant,
                        )
                    },
                    onClick = {
                        scope.launch {
                            val res = withContext(Dispatchers.IO) {
                                val regKilled = PtyJanitor.cleanRegistry(ctx)
                                val staleRes = PtyJanitor.cleanStale(ctx)
                                regKilled + staleRes.killed.size
                            }
                            procHint = if (res > 0) "已清理 $res 个失效进程" else "无需清理，当前无失效进程"
                            reloadProcesses()
                        }
                    },
                )
                Divider()
                Item(
                    icon = { SettingIconBadge(CouiIcons.Outlined.Scan) },
                    iconSize = 24.dp,
                    title = { Text(text = "重新扫描", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
                    summary = procHint?.let {
                        { Text(text = it, kind = CouiTextKind.ItemSummary, color = cs.accent) }
                    },
                    trailing = {
                        Text(
                            text = if (ptyLoading) "扫描中…" else "",
                            kind = CouiTextKind.ItemValue,
                            color = cs.onSurfaceVariant,
                        )
                    },
                    onClick = { if (!ptyLoading) reloadProcesses() },
                )
            }
        }

        // ── 更新（应用 + 运行时统一入口） ──
        item(key = "runtime_update") {
            Group(title = "更新") {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        modifier = Modifier.fillMaxWidth(),
                        text = if (s.updateChecking) "检查中…" else "检查更新",
                        onClick = { s.checkUpdates() },
                        enabled = !s.updateChecking && !s.initializing,
                        style = CouiButtonStyle.Primary,
                    )
                    if (s.initializing || s.downloadProgress != null) {
                        ProgressBar(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(40.dp),
                            progress = (s.downloadProgress ?: 0f).coerceIn(0f, 1f),
                            playing = true,
                            onSeek = null,
                        )
                    }
                }
                s.appUpdateResult?.let { st ->
                    Divider()
                    when (st) {
                        is UpdateResult.UpToDate -> SettingItem(
                            title = "应用版本 ${appVersion(ctx)}",
                            value = "已是最新（${st.latest}）",
                            valueColor = cs.onSurfaceVariant,
                        )
                        is UpdateResult.Available -> SettingItem(
                            title = "发现应用新版本 ${st.latest}",
                            value = "查看更新日志",
                            valueColor = cs.accent,
                            summary = "当前 ${appVersion(ctx)} · 点击打开 Release 页面看更新日志并下载",
                            showArrow = true,
                            onClick = {
                                runCatching {
                                    ctx.startActivity(
                                        Intent(Intent.ACTION_VIEW, Uri.parse(st.pageUrl))
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                    )
                                }
                            },
                        )
                        is UpdateResult.Failed -> SettingItem(
                            title = "应用检查失败",
                            value = "失败",
                            valueColor = danger,
                            summary = st.reason,
                        )
                    }
                }
                s.runtimeUpdateResult?.let { st ->
                    Divider()
                    when (st) {
                        is RuntimeUpdateResult.UpToDate -> SettingItem(
                            title = "运行时版本 ${s.version.ifBlank { "未知" }}",
                            value = "已是最新（${st.latest}）",
                            valueColor = cs.onSurfaceVariant,
                        )
                        is RuntimeUpdateResult.Available -> {
                            SettingItem(
                                title = "发现运行时新版本 ${st.latest}",
                                value = "更新",
                                valueColor = cs.accent,
                                summary = "重新下载并覆盖运行时（约 33 MB），保留登录态；会弹出二次确认",
                                showArrow = true,
                                onClick = { if (!s.initializing) dlg.pendingReinstallRuntime = true },
                            )
                            Divider()
                            SettingItem(
                                title = "查看更新日志",
                                value = "",
                                valueColor = cs.onSurfaceVariant,
                                showArrow = true,
                                onClick = { onNavigate(SettingsPage.CliChangelog) },
                            )
                        }
                        is RuntimeUpdateResult.Failed -> SettingItem(
                            title = "运行时检查失败",
                            value = "失败",
                            valueColor = danger,
                            summary = st.reason,
                        )
                    }
                }
                Divider()
                SettingItem(
                    title = "更新日志",
                    value = "CLI 版本记录",
                    valueColor = cs.onSurfaceVariant,
                    summary = "查看 agy CLI 各版本的更新说明",
                    showArrow = true,
                    onClick = { onNavigate(SettingsPage.CliChangelog) },
                )
                Divider()
                Item(
                    icon = { SettingIconBadge(CouiIcons.Filled.AppUpdate, tint = danger) },
                    iconSize = 24.dp,
                    title = { Text(text = "重装运行时", kind = CouiTextKind.ItemTitle, color = danger) },
                    summary = {
                        Text(
                            text = when {
                                s.downloadProgress != null -> "正在下载 ${(s.downloadProgress!! * 100).toInt()}%…"
                                s.initializing -> "处理中…"
                                else -> "重新下载并覆盖运行时（约 33 MB），保留登录态；会弹出二次确认"
                            },
                            kind = CouiTextKind.ItemSummary,
                            color = if (s.initializing) cs.accent else cs.onSurfaceVariant,
                        )
                    },
                    trailing = {
                        Icon(
                            imageVector = CouiIcons.Outlined.Next,
                            contentDescription = null,
                            tint = danger.copy(alpha = 0.7f),
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    onClick = { if (!s.initializing) dlg.pendingReinstallRuntime = true },
                )
            }
        }

        // ── 数据备份 ──
        item(key = "data_backup") {
            Group(
                title = "数据备份",
                headerActions = {
                    GroupStatusDot(
                        if (lastBackupAt > 0) ThemeTokens.success(isDark) else cs.onSurfaceVariant.copy(alpha = 0.5f),
                    )
                },
                footer = listOfNotNull(backupMsg, shortStatus).joinToString(" · ").ifBlank { null },
            ) {
                Item(
                    icon = { SettingIconBadge(CouiIcons.Filled.SafeBox) },
                    iconSize = 24.dp,
                    title = { Text(text = "完整备份", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
                    summary = {
                        Text(
                            text = "设置、会话、记忆、账号列表与定时任务，用于换机迁移（不含登录凭据）· 上次 " +
                                BackupManager.formatLastBackup(lastBackupAt),
                            kind = CouiTextKind.ItemSummary,
                            color = cs.onSurfaceVariant,
                        )
                    },
                    trailing = {
                        Icon(
                            imageVector = CouiIcons.Outlined.Next,
                            contentDescription = null,
                            tint = cs.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    onClick = {
                        val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
                        backupExportLauncher.launch("agyapp-backup-$stamp.json")
                    },
                )
                Divider()
                Item(
                    icon = { SettingIconBadge(CouiIcons.Filled.Transfer, tint = danger) },
                    iconSize = 24.dp,
                    title = { Text(text = "还原备份", kind = CouiTextKind.ItemTitle, color = danger) },
                    summary = {
                        Text(
                            text = "从备份文件恢复；会覆盖当前设置、会话、记忆与账号列表，确认后执行",
                            kind = CouiTextKind.ItemSummary,
                            color = cs.onSurfaceVariant,
                        )
                    },
                    trailing = {
                        Icon(
                            imageVector = CouiIcons.Outlined.Next,
                            contentDescription = null,
                            tint = danger.copy(alpha = 0.7f),
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    onClick = { pendingRestore = true },
                )
                Divider()
                Item(
                    icon = { SettingIconBadge(CouiIcons.Filled.ScanDocument) },
                    iconSize = 24.dp,
                    title = { Text(text = "导出会话", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
                    summary = {
                        Text(
                            text = "仅把全部会话导出为一个 JSON 文件（自选保存位置），不含设置与记忆",
                            kind = CouiTextKind.ItemSummary,
                            color = cs.onSurfaceVariant,
                        )
                    },
                    trailing = {
                        Icon(
                            imageVector = CouiIcons.Outlined.Next,
                            contentDescription = null,
                            tint = cs.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    onClick = {
                        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
                        sessionExportLauncher.launch("agy-sessions-$stamp.json")
                    },
                )
                Divider()
                Item(
                    icon = { SettingIconBadge(CouiIcons.Outlined.AddCircle) },
                    iconSize = 24.dp,
                    title = { Text(text = "导入会话", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
                    summary = {
                        Text(
                            text = "从导出的会话 JSON 合并导入（相同 ID 的会话会被跳过）",
                            kind = CouiTextKind.ItemSummary,
                            color = cs.onSurfaceVariant,
                        )
                    },
                    trailing = {
                        Icon(
                            imageVector = CouiIcons.Outlined.Next,
                            contentDescription = null,
                            tint = cs.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    onClick = { onImportSessions() },
                )
            }
        }

        // ── 会话与日志 ──
        item(key = "session_log") {
            Group(title = "会话与日志") {
                Item(
                    icon = { SettingIconBadge(CouiIcons.Filled.CloudData, tint = danger) },
                    iconSize = 24.dp,
                    title = { Text(text = "清理服务端会话", kind = CouiTextKind.ItemTitle, color = danger) },
                    summary = {
                        Text(
                            text = s.serverSessionCount?.let { "服务端共 $it 条会话记录；本机历史保留" }
                                ?: "删除服务端保存的会话记录，本机历史保留",
                            kind = CouiTextKind.ItemSummary,
                            color = cs.onSurfaceVariant,
                        )
                    },
                    trailing = {
                        Icon(
                            imageVector = CouiIcons.Outlined.Next,
                            contentDescription = null,
                            tint = danger.copy(alpha = 0.7f),
                            modifier = Modifier.size(16.dp),
                        )
                    },
                    onClick = { dlg.pendingCleanServer = true },
                )
                Divider()
                SettingItem(
                    title = "诊断与崩溃日志",
                    value = "查看",
                    valueColor = cs.accent,
                    summary = "查看最近的运行日志与崩溃记录",
                    icon = CouiIcons.Outlined.Search,
                    showArrow = true,
                    onClick = openLogs,
                )
                Divider()
                Item(
                    icon = { SettingIconBadge(CouiIcons.Filled.ShieldFlash, tint = danger) },
                    iconSize = 24.dp,
                    title = { Text(text = "结束全部 agy 进程", kind = CouiTextKind.ItemTitle, color = danger) },
                    summary = {
                        Text(
                            text = killHint ?: "强制结束所有 CLI / ACP 进程并断开连接，等价于重启 ACP；卡死时使用",
                            kind = CouiTextKind.ItemSummary,
                            color = if (killHint != null) cs.accent else cs.onSurfaceVariant,
                        )
                    },
                    onClick = { pendingKillAll = true },
                )
            }
        }
    }

    // ── 对话框 ──
    if (showProjectDialog) {
        val state = rememberTextFieldState(s.projectId)
        InputDialog(
            state = state,
            onDismissRequest = { showProjectDialog = false },
            title = "项目 ID",
            placeholder = "留空使用默认项目",
            dismissAction = CouiDialogAction("取消", onClick = { showProjectDialog = false }),
            confirmAction = CouiDialogAction(
                text = "保存",
                style = CouiButtonStyle.Primary,
                onClick = {
                    s.updateCliSettings(projectId = state.text.toString().trim())
                    showProjectDialog = false
                    Toast.makeText(ctx, "项目 ID 已保存，需重启会话生效", Toast.LENGTH_SHORT).show()
                },
            ),
        )
    }

    if (pendingRestore) {
        Dialog(
            onDismissRequest = { pendingRestore = false },
            title = "还原备份",
            message = "将用备份文件覆盖当前的设置、会话、记忆与账号列表，无法撤销。确定继续？",
            dismissAction = CouiDialogAction("取消", onClick = { pendingRestore = false }),
            confirmAction = CouiDialogAction(
                text = "选择备份文件",
                style = CouiButtonStyle.Primary,
                onClick = {
                    pendingRestore = false
                    backupRestoreLauncher.launch(arrayOf("*/*"))
                },
            ),
        )
    }

    if (pendingKillAll) {
        Dialog(
            onDismissRequest = { pendingKillAll = false },
            title = "结束全部 agy 进程",
            message = "将强制结束所有 CLI / ACP 进程并断开连接；正在运行的任务会被中断，下次发消息时自动重连。确定继续？",
            dismissAction = CouiDialogAction("取消", onClick = { pendingKillAll = false }),
            confirmAction = CouiDialogAction(
                text = "结束进程",
                style = CouiButtonStyle.Primary,
                onClick = {
                    pendingKillAll = false
                    s.killAllAgyProcesses { msg ->
                        killHint = msg
                        Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
                        reloadProcesses()
                    }
                },
            ),
        )
    }
}
