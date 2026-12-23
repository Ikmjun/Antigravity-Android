package com.agyapp.client

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.itos.coui.button.Button
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.Dialog
import com.itos.coui.layout.Divider
import com.itos.coui.layout.Item
import com.itos.coui.layout.Group
import com.itos.coui.scroll.rememberCouiOverscrollEffect
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

const val AGY_LINUX_SCRIPT = "/data/local/tmp/agy/agy-linux.sh"
private const val AGY_LINUX_DIR = "/data/local/tmp/agy/linux"
const val AGY_LINUX_ROOTFS = "$AGY_LINUX_DIR/rootfs"
const val AGY_LINUX_WORKSPACE = "$AGY_LINUX_DIR/workspace"

/** 统计容器占用：-x 不跨文件系统（跳过 rootfs 里挂着的 proc/sys），awk 只取大小列。 */
private const val LINUX_DISK_CMD = "du -sh -x $AGY_LINUX_DIR 2>/dev/null | awk '{print \$1}'"

/** du -sh 输出应形如 4.2G / 812M；任何异常文本（报错、乱码）一律回落 "--"。 */
internal fun sanitizeDuSize(raw: String): String =
    raw.trim().takeIf { Regex("^[0-9]+([.][0-9]+)?[KMGTP]?$").matches(it) } ?: "--"

data class LinuxEnvInfo(
    val installed: Boolean = false,
    val diskUsage: String = "--",
    val nodeVersion: String = "--",
    val ffmpegVersion: String = "--",
    val pythonVersion: String = "--",
    val studioReady: Boolean = false,
    val testOutput: String = "",
)

fun isAgyLinuxInstalled(): Boolean {
    return File(AGY_LINUX_SCRIPT).exists() && File("$AGY_LINUX_ROOTFS/usr/bin/env").exists()
}

private suspend fun runLinuxProbeCmd(cmd: String, timeoutSec: Long = 8L): String = withContext(Dispatchers.IO) {
    runCatching {
        val p = ProcessBuilder("su", "-c", cmd)
            .redirectError(ProcessBuilder.Redirect.to(File("/dev/null")))
            .start()
        try {
            val out = StringBuilder()
            val reader = Thread {
                runCatching {
                    p.inputStream.bufferedReader().use { r ->
                        val buf = CharArray(4096)
                        while (true) {
                            val n = r.read(buf)
                            if (n < 0) break
                            synchronized(out) { if (out.length < 4096) out.append(buf, 0, n) }
                        }
                    }
                }
            }.apply { isDaemon = true; start() }
            if (!p.waitFor(timeoutSec, TimeUnit.SECONDS)) {
                p.destroyForcibly()
                return@runCatching ""
            }
            reader.join(500)
            synchronized(out) { out.toString().trim() }
        } finally {
            if (p.isAlive) p.destroyForcibly()
        }
    }.getOrDefault("")
}

suspend fun probeLinuxEnv(): LinuxEnvInfo {
    val installed = isAgyLinuxInstalled()
    if (!installed) return LinuxEnvInfo(installed = false)
    val disk = sanitizeDuSize(runLinuxProbeCmd(LINUX_DISK_CMD))
    val raw = runLinuxProbeCmd(
        "sh $AGY_LINUX_SCRIPT /bin/sh -c 'echo NODE=\$(node -v 2>/dev/null); echo FF=\$(ffmpeg -version 2>/dev/null | head -n1 | awk \"{print \\\$3}\"); echo PY=\$(python3 -V 2>/dev/null | awk \"{print \\\$2}\")'",
    )
    var node = "--"
    var ff = "--"
    var py = "--"
    raw.lineSequence().forEach { line ->
        when {
            line.startsWith("NODE=") -> line.removePrefix("NODE=").trim().takeIf { it.isNotEmpty() }?.let { node = it }
            line.startsWith("FF=") -> line.removePrefix("FF=").trim().takeIf { it.isNotEmpty() }?.let { ff = it }
            line.startsWith("PY=") -> line.removePrefix("PY=").trim().takeIf { it.isNotEmpty() }?.let { py = it }
        }
    }
    val studio = File("$AGY_LINUX_WORKSPACE/video-studio/package.json").exists()
    return LinuxEnvInfo(
        installed = true,
        diskUsage = disk,
        nodeVersion = node,
        ffmpegVersion = ff,
        pythonVersion = py,
        studioReady = studio,
    )
}

/** 轻量探测：只查是否安装 + 磁盘占用（运行环境页的卡片用，不启动容器）。 */
suspend fun probeLinuxSummary(): Pair<Boolean, String> = withContext(Dispatchers.IO) {
    val installed = isAgyLinuxInstalled()
    if (!installed) return@withContext (false to "")
    val disk = sanitizeDuSize(runLinuxProbeCmd(LINUX_DISK_CMD))
    installed to disk
}

/** 删除独立 Linux 环境（rootfs、入口脚本、工作区），释放磁盘。返回执行结果文字。 */
fun cleanAgyLinuxEnv(): String = runCatching {
    val p = ProcessBuilder(
        "su", "-c",
        "rm -rf /data/local/tmp/agy/linux /data/local/tmp/agy/agy-linux.sh 2>/dev/null; " +
            "if [ -d /data/local/tmp/agy/linux ]; then echo FAIL; else echo OK; fi",
    ).redirectErrorStream(true).start()
    val out = p.inputStream.bufferedReader().readText().trim()
    p.waitFor(10, TimeUnit.SECONDS)
    if (out.contains("OK")) "已清理 Linux 环境" else "清理失败，请确认 Root 权限"
}.getOrElse { "清理失败：${it.message ?: it.javaClass.simpleName}" }

@Composable
fun LinuxEnvSettingsPanel(pad: PaddingValues) {
    val cs = CouiTheme.colorScheme
    val scope = rememberCoroutineScope()
    var info by remember { mutableStateOf(LinuxEnvInfo(installed = isAgyLinuxInstalled())) }
    var loading by remember { mutableStateOf(true) }
    var testing by remember { mutableStateOf(false) }
    var pendingClean by remember { mutableStateOf(false) }
    var cleanHint by remember { mutableStateOf<String?>(null) }

    fun refresh() {
        scope.launch {
            loading = true
            val prevOut = info.testOutput
            info = probeLinuxEnv().copy(testOutput = prevOut)
            loading = false
        }
    }

    LaunchedEffect(Unit) { refresh() }

    SettingsLazyList(pad) {
        item(key = "linux_status") {
            Group(title = "独立 Linux 容器（Ubuntu 24.04 ARM64）") {
                SettingItem(
                    title = "运行状态",
                    value = when {
                        loading -> "检测中…"
                        info.installed -> "已就绪（按需启动 · 零驻留）"
                        else -> "未安装"
                    },
                    valueColor = if (info.installed) cs.accent else cs.onSurfaceVariant,
                    onClick = { refresh() },
                )
                Divider()
                SettingItem(
                    title = "容器路径",
                    value = "/data/local/tmp/agy/linux",
                    valueColor = cs.onSurfaceVariant,
                )
                Divider()
                SettingItem(
                    title = "磁盘占用",
                    value = info.diskUsage,
                    valueColor = cs.onSurfaceVariant,
                )
                Divider()
                SettingItem(
                    title = "入口脚本",
                    value = "agy-linux.sh",
                    valueColor = cs.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(14.dp))
        }

        item(key = "linux_toolchain") {
            Group(title = "已安装工具链") {
                SettingItem(title = "Node.js", value = info.nodeVersion, valueColor = cs.onSurfaceVariant)
                Divider()
                SettingItem(title = "FFmpeg", value = info.ffmpegVersion, valueColor = cs.onSurfaceVariant)
                Divider()
                SettingItem(title = "Python 3", value = info.pythonVersion, valueColor = cs.onSurfaceVariant)
                Divider()
                SettingItem(
                    title = "视频母版工作区",
                    value = if (info.studioReady) "video-studio 已就绪" else "未初始化",
                    valueColor = if (info.studioReady) cs.accent else cs.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(14.dp))
        }

        item(key = "linux_actions") {
            Group(title = "维护与测试") {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            text = if (loading) "刷新中…" else "刷新状态",
                            onClick = { if (!loading) refresh() },
                            modifier = Modifier.weight(1f),
                        )
                        Button(
                            text = if (testing) "测试中…" else "测试连通性",
                            style = CouiButtonStyle.Primary,
                            onClick = {
                                if (!testing && info.installed) {
                                    testing = true
                                    scope.launch {
                                        val res = runLinuxProbeCmd("sh $AGY_LINUX_SCRIPT uname -a")
                                        info = info.copy(testOutput = res.ifBlank { "执行无输出" })
                                        testing = false
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (info.testOutput.isNotEmpty()) {
                        Text(
                            text = info.testOutput,
                            kind = CouiTextKind.GroupFooter,
                            color = cs.onSurfaceVariant,
                        )
                    }
                }
                Divider()
                Item(
                    title = {
                        Text(
                            text = "清理 Linux 环境",
                            kind = CouiTextKind.ItemTitle,
                            color = if (info.installed) CouiDestructive else cs.onSurfaceVariant,
                        )
                    },
                    summary = {
                        Text(
                            text = cleanHint ?: if (info.installed) "删除容器、入口脚本与工作区，释放 ${info.diskUsage} 空间" else "当前未安装 Linux 环境",
                            kind = CouiTextKind.ItemSummary,
                            color = if (cleanHint != null) cs.accent else cs.onSurfaceVariant,
                        )
                    },
                    onClick = { if (info.installed) pendingClean = true },
                )
            }
        }
    }

    if (pendingClean) {
        Dialog(
            onDismissRequest = { pendingClean = false },
            title = "清理 Linux 环境",
            message = "将删除 /data/local/tmp/agy/linux 与 agy-linux.sh（占用 ${info.diskUsage}），删除后需要重新安装才能使用。",
            dismissAction = CouiDialogAction("取消", onClick = { pendingClean = false }),
            confirmAction = CouiDialogAction(
                text = "清理",
                style = CouiButtonStyle.Primary,
                onClick = {
                    pendingClean = false
                    scope.launch {
                        val msg = withContext(Dispatchers.IO) { cleanAgyLinuxEnv() }
                        cleanHint = msg
                        val prevOut = info.testOutput
                        info = probeLinuxEnv().copy(testOutput = prevOut)
                    }
                },
            ),
        )
    }
}
