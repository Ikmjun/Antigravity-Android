package com.agyapp.client

import com.itos.coui.shape.CouiShape
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.itos.coui.button.Button
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.CouiSingleChoiceItem
import com.itos.coui.dialog.Dialog
import com.itos.coui.dialog.InputDialog
import com.itos.coui.dialog.SingleChoiceDialog
import com.itos.coui.progressbar.ConicGlowProgressBar
import com.itos.coui.icons.CouiIcons
import com.itos.coui.layout.Divider
import com.itos.coui.layout.Group
import com.itos.coui.layout.Item
import com.itos.coui.layout.Scaffold
import com.itos.coui.scroll.rememberCouiOverscrollEffect
import com.itos.coui.segmentbutton.SegmentedControl
import com.itos.coui.slider.Slider
import com.itos.coui.switch.Switch
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.textfield.UnderlinedTextField
import com.itos.coui.theme.CouiTheme
import com.itos.coui.topappbar.TopAppBar
import com.itos.coui.topappbar.TopAppBarButton
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt


/** 设置页权限/运行时面板。从 SettingsScreen 的 SettingsPage 分支整段搬出来，布局未改动。 */

/** 设置页「Permissions」面板 */
@Composable
internal fun PermissionsPanel(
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
    SettingsLazyList(pad) {
                        item {
                            PermissionHealthCard(s = s, ctx = ctx)
                        }

                        item {
                            Group(title = "系统权限与保活") {
                                val a11yGranted by rememberA11yGranted()
                                SettingItem(
                                    title = "无障碍控机",
                                    value = if (a11yGranted) "已开启" else "未开启（去授权）",
                                    valueColor = if (a11yGranted) cs.onSurfaceVariant else cs.accent,
                                    onClick = {
                                        runCatching {
                                            ctx.startActivity(
                                                Intent(AndroidSettings.ACTION_ACCESSIBILITY_SETTINGS)
                                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                            )
                                        }
                                    },
                                )
                                Divider()
                                val overlayGranted by rememberOverlayGranted()
                                val cameraGranted by rememberPermissionGranted(android.Manifest.permission.CAMERA)
                                val localNetGranted by rememberPermissionGranted("android.permission.ACCESS_LOCAL_NETWORK")
                                SettingItem(
                                    title = "悬浮窗权限",
                                    value = if (overlayGranted) "已开启" else "未开启（去授权）",
                                    valueColor = if (overlayGranted) cs.onSurfaceVariant else cs.accent,
                                    onClick = {
                                        runCatching {
                                            ctx.startActivity(
                                                Intent(
                                                    AndroidSettings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                                    Uri.parse("package:" + ctx.packageName),
                                                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                            )
                                        }
                                    },
                                )
                                Divider()
                                SettingItem(
                                    title = "相机权限",
                                    value = if (cameraGranted) "已开启" else "未开启（去授权）",
                                    valueColor = if (cameraGranted) cs.onSurfaceVariant else cs.accent,
                                    onClick = {
                                        runCatching {
                                            ctx.startActivity(
                                                Intent(
                                                    AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                                    Uri.parse("package:" + ctx.packageName),
                                                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                            )
                                        }
                                    },
                                )
                                Divider()
                                SettingItem(
                                    title = "本地网络权限",
                                    value = if (localNetGranted) "已开启" else "未开启（去授权）",
                                    valueColor = if (localNetGranted) cs.onSurfaceVariant else cs.accent,
                                    onClick = {
                                        runCatching {
                                            ctx.startActivity(
                                                Intent(
                                                    AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                                    Uri.parse("package:" + ctx.packageName),
                                                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                            )
                                        }
                                    },
                                )
                                Divider()
                                val batteryWhitelisted by rememberBatteryWhitelisted()
                                SettingItem(
                                    title = "电池优化白名单",
                                    value = if (batteryWhitelisted) "已加入白名单" else "去设置",
                                    valueColor = if (batteryWhitelisted) cs.onSurfaceVariant else cs.accent,
                                    onClick = {
                                        runCatching {
                                            val intent = if (batteryWhitelisted) {
                                                Intent(AndroidSettings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                                            } else {
                                                Intent(
                                                    AndroidSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                                    Uri.parse("package:${ctx.packageName}"),
                                                )
                                            }
                                            ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                        }
                                    },
                                )
                            }
                        }

                        item {
                            Group(title = "CLI 安全策略") {
                                val permModes = listOf("request-review", "always-proceed", "proceed-in-sandbox", "strict")
                                val permLabels = listOf("审批", "自动", "沙箱", "严格")
                                val permLabel = when (s.toolPermission) {
                                    "always-proceed" -> "自动执行"
                                    "proceed-in-sandbox" -> "沙箱内自动"
                                    "strict" -> "只读严格"
                                    else -> "弹窗审批"
                                }
                                if (Build.VERSION.SDK_INT >= 34) {
                                    val permIndex = permModes.indexOf(s.toolPermission).let { if (it < 0) 0 else it }
                                    // 标题行 + 占满整行的分段控件。
                                    // 不要塞进 Item 的 summary：那里会被 trailing 挤窄，
                                    // 分段控件只占左边一段，右侧文字悬空（已还原为此布局）。
                                    Column(
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 12.dp),
                                    ) {
                                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                            Text(
                                                text = "工具权限档位",
                                                kind = CouiTextKind.ItemTitle,
                                                color = cs.onSurface,
                                                modifier = Modifier.weight(1f),
                                            )
                                            Text(
                                                text = permLabel,
                                                kind = CouiTextKind.ItemValue,
                                                color = cs.onSurfaceVariant,
                                            )
                                        }
                                        Spacer(Modifier.height(10.dp))
                                        SegmentedControl(
                                            modifier = Modifier.fillMaxWidth(),
                                            labels = permLabels,
                                            selectedIndex = permIndex,
                                            onSelected = { idx ->
                                                s.updateCliSettings(toolPermission = permModes[idx])
                                            },
                                        )
                                    }
                                } else {
                                    SettingItem(
                                        title = "工具权限档位",
                                        value = "$permLabel（点此切换）",
                                        valueColor = cs.accent,
                                        onClick = {
                                            val next = permModes[(permModes.indexOf(s.toolPermission) + 1) % permModes.size]
                                            s.updateCliSettings(toolPermission = next)
                                        },
                                    )
                                }
                                Divider()
                                Item(
                                    title = { Text(text = "终端沙箱隔离", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
                                    summary = { Text(text = "限制终端命令在安全沙箱内运行", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant) },
                                    trailing = {
                                        Switch(
                                            checked = s.enableTerminalSandbox,
                                            onCheckedChange = { s.updateCliSettings(enableTerminalSandbox = it) },
                                        )
                                    },
                                    onClick = { s.updateCliSettings(enableTerminalSandbox = !s.enableTerminalSandbox) },
                                )
                                Divider()
                                Item(
                                    title = { Text(text = "允许访问工作区外", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
                                    summary = { Text(text = "放开当前工作区目录之外的文件读写", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant) },
                                    trailing = {
                                        Switch(
                                            checked = s.allowNonWorkspaceAccess,
                                            onCheckedChange = { s.updateCliSettings(allowNonWorkspaceAccess = it) },
                                        )
                                    },
                                    onClick = { s.updateCliSettings(allowNonWorkspaceAccess = !s.allowNonWorkspaceAccess) },
                                )
                            }
                        }
                        item {
                            RecentErrorsCard()
                        }
                    }
}

/** 设置页「Runtime」面板 */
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
    SettingsLazyList(pad) {
                        item {
                            Spacer(Modifier.height(8.dp))
                            var compilingArt by remember { mutableStateOf(false) }
                            Group(title = "流畅度优化") {
                                SettingItem(
                                    title = "一键流畅度优化（ART 预编译）",
                                    summary = "提前编译本机机器码，提升冷启动与滑动帧率",
                                    value = if (compilingArt) "优化中…" else "立即优化",
                                    valueColor = cs.accent,
                                    onClick = {
                                        if (!compilingArt) {
                                            compilingArt = true
                                            Thread {
                                                val ok = runCatching {
                                                    val p = ProcessBuilder("su", "-c", "cmd package compile -m speed-profile -f ${ctx.packageName}").start()
                                                    try {
                                                        p.waitFor(60, java.util.concurrent.TimeUnit.SECONDS) && p.exitValue() == 0
                                                    } finally {
                                                        if (p.isAlive) p.destroyForcibly()
                                                    }
                                                }.getOrDefault(false)
                                                android.os.Handler(android.os.Looper.getMainLooper()).post {
                                                    compilingArt = false
                                                    android.widget.Toast.makeText(
                                                        ctx,
                                                        if (ok) "ART 预编译完成，流畅度已优化" else "预编译失败，请确认 Root 权限",
                                                        android.widget.Toast.LENGTH_SHORT,
                                                    ).show()
                                                }
                                            }.start()
                                        }
                                    },
                                )
                            }
                            Spacer(Modifier.height(14.dp))
                        }
                        item {
                            RuntimeModeAndAdvancedCard(s)
                        }
                        item {
                            // 版本 / 就绪状态 / ACP 合并成一行，点一行看 CLI 更新日志（原来三行信息 + 一个独立按钮）
                            Group(title = "运行环境") {
                                SettingItem(
                                    title = "agy",
                                    value = buildString {
                                        append(if (s.runtimeReady) "就绪" else "缺失")
                                        if (s.acpState.isNotBlank()) append(" · ").append(s.acpState)
                                        val ver = cleanVer.takeIf { it.isNotBlank() && !it.contains("读取中") }
                                        if (ver != null) append(" · ").append(ver)
                                    },
                                    valueColor = if (s.runtimeReady) cs.onSurfaceVariant else cs.accent,
                                    onClick = { onNavigate(SettingsPage.CliChangelog) },
                                )
                                Divider()
                                SettingItem(
                                    title = "Linux 独立环境",
                                    value = "管理",
                                    valueColor = cs.accent,
                                    onClick = { onNavigate(SettingsPage.LinuxEnv) },
                                )
                            }
                        }

                        item {
                            // 网络代理在「通用」页已有，这里只留编排
                            Group(title = "模型编排") {
                                val orchLabel = if (s.orchestratorPlanner.isBlank() && s.orchestratorExecutor.isBlank()) {
                                    "单模型默认"
                                } else {
                                    "${s.orchestratorPlanner.ifBlank { "-" }} / ${s.orchestratorExecutor.ifBlank { "-" }}"
                                }
                                SettingItem(
                                    title = "双模型编排",
                                    value = orchLabel,
                                    valueColor = cs.onSurfaceVariant,
                                    onClick = { dlg.editOrchestrator = true },
                                )
                            }
                        }

                        item {
                            // /compact 在输入框就能打，不再单独占一行
                            Group(title = "会话维护") {
                                SettingItem(
                                    title = "清理服务端会话",
                                    value = "清理",
                                    valueColor = cs.accent,
                                    summary = s.serverSessionCount?.let { "服务端共 $it 条会话记录" },
                                    onClick = { dlg.pendingCleanServer = true },
                                )
                                Divider()
                                SettingItem(
                                    title = "诊断与崩溃日志",
                                    value = "查看",
                                    valueColor = cs.accent,
                                    onClick = openLogs,
                                )
                            }
                        }

                        item {
                            // 更新类操作收成两行四颗按钮；不再把 CLI 的原始 stderr 当 footer
                            Group(
                                title = "备份与更新",
                                footer = "运行时位于 /data/local/tmp/agy/bin/antigravity",
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Button(
                                            modifier = Modifier.weight(1f),
                                            text = if (s.initializing) "处理中…" else "检查更新",
                                            onClick = { s.updateRuntime() },
                                            enabled = !s.initializing,
                                            style = CouiButtonStyle.Primary,
                                        )
                                        Button(
                                            modifier = Modifier.weight(1f),
                                            text = when {
                                                s.downloadProgress != null -> "下载 ${(s.downloadProgress!! * 100).toInt()}%"
                                                s.initializing -> "处理中…"
                                                else -> "重装运行时"
                                            },
                                            // 破坏性操作：二次确认后再覆盖运行时
                                            onClick = {
                                                dlg.pendingReinstallRuntime = true
                                            },
                                            enabled = !s.initializing,
                                            style = CouiButtonStyle.Secondary,
                                        )
                                    }
                                    // 下载/重装期间用 COUI 的锥光进度条给出确定进度，不再只靠按钮文字变
                                    if (s.initializing || s.downloadProgress != null) {
                                        ConicGlowProgressBar(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(40.dp),
                                            progress = (s.downloadProgress ?: 0f).coerceIn(0f, 1f),
                                            playing = true,
                                            onSeek = null,
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Button(
                                            modifier = Modifier.weight(1f),
                                            text = "导出会话",
                                            onClick = {
                                                s.exportSessions()
                                                android.widget.Toast.makeText(
                                                    ctx,
                                                    "正在导出到 Download…",
                                                    android.widget.Toast.LENGTH_SHORT,
                                                ).show()
                                            },
                                        )
                                        Button(
                                            modifier = Modifier.weight(1f),
                                            text = "导入会话",
                                            onClick = { onImportSessions() },
                                        )
                                    }
                                    // 上一版把整段 CLI stderr 当 footer 删掉后，这里就没反馈了：
                                    // 只回显短句结果（导出/更新/清理的状态），长日志不往设置页塞。
                                    val status = s.initLog.takeIf { it.isNotBlank() && it.length <= 120 }
                                    if (status != null) {
                                        Text(
                                            text = status,
                                            kind = CouiTextKind.GroupFooter,
                                            color = cs.onSurfaceVariant,
                                            modifier = Modifier.padding(top = 2.dp),
                                        )
                                    }
                                }
                            }
                        }
                        item {
                            ProcessHealthCard()
                        }
                    }
}
