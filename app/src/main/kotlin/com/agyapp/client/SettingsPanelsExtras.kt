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
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.graphicsLayer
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


/** 设置页扩展/MCP/定时/记忆/人格面板。从 SettingsScreen 的 SettingsPage 分支整段搬出来，布局未改动。 */

/** 设置页「Extensions」面板 */
@Composable
internal fun ExtensionsPanel(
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
    var skillsExpanded by remember { mutableStateOf(false) }
    SettingsLazyList(pad) {
                        // 市场入口放最上面：下面已装列表一长就把它顶出屏幕了
                        item {
                            Group(title = "插件市场") {
                                Item(
                                    title = { Text(text = "浏览插件市场", kind = CouiTextKind.ItemTitle, color = cs.accent) },
                                    summary = {
                                        Text(
                                            text = "119 个可安装插件，点一下即装；装完点卡片可授权",
                                            kind = CouiTextKind.ItemSummary,
                                            color = cs.onSurfaceVariant,
                                        )
                                    },
                                    onClick = { onNavigate(SettingsPage.PluginMarket) },
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                        }

                        item { PluginManagerPanel(s) }

                        // 内置 Skills：默认收起成一张卡片，点开才列出全部
                        item {
                            Spacer(Modifier.height(8.dp))
                            Group(
                                title = "内置 Skills（${s.skillList.size}）",
                                footer = if (skillsExpanded) "点条目可启用 / 停用，切换后会重连" else null,
                            ) {
                                Item(
                                    title = {
                                        Text(
                                            text = if (skillsExpanded) "收起列表" else "展开查看",
                                            kind = CouiTextKind.ItemTitle,
                                            color = cs.accent,
                                        )
                                    },
                                    summary = {
                                        Text(
                                            text = "运行时自带的技能，共 ${s.skillList.size} 个 · " +
                                                "已启用 ${s.skillList.count { it.second }} 个",
                                            kind = CouiTextKind.ItemSummary,
                                            color = cs.onSurfaceVariant,
                                        )
                                    },
                                    trailing = {
                                        // COUI 没有 KeyboardArrow，沿用聊天页的做法：Next 图标旋转成上下箭头
                                        Icon(
                                            imageVector = CouiIcons.Outlined.Next,
                                            contentDescription = null,
                                            tint = cs.onSurfaceVariant,
                                            modifier = Modifier
                                                .size(20.dp)
                                                .graphicsLayer { rotationZ = if (skillsExpanded) -90f else 90f },
                                        )
                                    },
                                    onClick = { skillsExpanded = !skillsExpanded },
                                )
                                if (skillsExpanded) {
                                    if (s.skillList.isEmpty()) {
                                        Divider(color = cs.outlineVariant.copy(alpha = 0.4f))
                                        Item(
                                            title = {
                                                Text(
                                                    text = "暂无已加载 Skills",
                                                    kind = CouiTextKind.ItemSummary,
                                                    color = cs.onSurfaceVariant,
                                                )
                                            },
                                            onClick = { s.refreshExtras() },
                                        )
                                    } else {
                                        s.skillList.forEach { (name, enabled) ->
                                            Divider(color = cs.outlineVariant.copy(alpha = 0.4f))
                                            Item(
                                                title = {
                                                    Text(
                                                        text = name,
                                                        kind = CouiTextKind.ItemTitle,
                                                        color = cs.onSurface,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                },
                                                summary = {
                                                    Text(
                                                        text = if (enabled) "已启用" else "已禁用",
                                                        kind = CouiTextKind.ItemSummary,
                                                        color = if (enabled) cs.onSurfaceVariant else CouiDestructive,
                                                    )
                                                },
                                                trailing = {
                                                    Switch(
                                                        checked = enabled,
                                                        onCheckedChange = { s.toggleSkill(name) },
                                                    )
                                                },
                                                onClick = { s.toggleSkill(name) },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
}

/** 设置页「Mcp」面板 */
@Composable
internal fun McpPanel(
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
                            Group(title = "MCP 服务") {
                                SettingItem(
                                    title = "MCP 服务状态",
                                    value = s.mcpCount.ifEmpty { "读取中…" },
                                    valueColor = cs.onSurfaceVariant,
                                    onClick = { s.refreshExtras() },
                                )
                                s.mcpServers.forEach { mcp ->
                                    Divider()
                                    SettingItem(
                                        title = "MCP · $mcp",
                                        value = "移除",
                                        valueColor = CouiDestructive,
                                        onClick = { dlg.pendingDeleteMcp = mcp },
                                    )
                                }
                                if (s.mcpServers.isEmpty()) {
                                    Divider()
                                    Column(
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 12.dp),
                                    ) {
                                        Text(
                                            text = "还没有配置 MCP 服务",
                                            kind = CouiTextKind.ItemTitle,
                                            color = cs.onSurface,
                                        )
                                        Text(
                                            text = "添加后可把外部工具或自建服务接入会话",
                                            kind = CouiTextKind.ItemSummary,
                                            color = cs.onSurfaceVariant,
                                        )
                                    }
                                }
                                Divider()
                                SettingItem(
                                    title = "添加 MCP 服务",
                                    value = "新增",
                                    valueColor = cs.accent,
                                    onClick = { dlg.newMcp = true },
                                )
                            }
                        }
                    }
}

/** 设置页「Cron」面板 */
@Composable
internal fun CronPanel(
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
                            val fmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()) }
                            Group(title = "定时任务（${s.cronTasks.size}）") {
                                SettingItem(
                                    title = "添加定时任务",
                                    value = "新增",
                                    valueColor = cs.accent,
                                    onClick = { dlg.newCron = true },
                                )
                                s.cronTasks.forEach { task ->
                                    val nextMs = CronScheduler.nextTrigger(task.schedule)
                                    val nextText = if (nextMs != null) {
                                        "下次：${fmt.format(Date(nextMs))}"
                                    } else {
                                        "下次：--"
                                    }
                                    Divider()
                                    SettingItem(
                                        title = task.prompt,
                                        summary = "${task.schedule} · $nextText",
                                        value = "删除",
                                        valueColor = CouiDestructive,
                                        onClick = { s.removeCronTask(task.id) },
                                    )
                                }
                            }
                        }
                        item {
                            CronHistoryCard()
                        }
                    }
}

/** 设置页「Memory」面板 */
@Composable
internal fun MemoryPanel(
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
                            Group(
                                title = "长期记忆",
                                footer = "核心区每次对话都会注入；细节区留在文件里，助手需要时自己读。",
                            ) {
                                SettingItem(
                                    title = "启用记忆注入",
                                    value = if (s.memoryEnabled) "已开启" else "已关闭",
                                    valueColor = if (s.memoryEnabled) cs.accent else cs.onSurfaceVariant,
                                    onClick = { dlg.toggleMemoryEnabled(s) },
                                )
                                SettingItem(
                                    title = "注入字数上限",
                                    value = "${s.memoryBudget} 字",
                                    valueColor = cs.onSurfaceVariant,
                                    onClick = { dlg.editMemoryBudget = true },
                                )
                                SettingItem(
                                    title = "记忆文件",
                                    value = "${s.memoryTotalChars} 字${s.coreCharsLabel}",
                                    valueColor = cs.onSurfaceVariant,
                                    onClick = { dlg.editMemoryFile = true },
                                )
                                SettingItem(
                                    title = "快速追加一条",
                                    value = "新增",
                                    valueColor = cs.accent,
                                    onClick = { dlg.newMemory = true },
                                )
                            }
                        }
                        if (s.memories.isNotEmpty()) {
                            item {
                                Group(title = "核心区条目（${s.memories.size}）") {
                                    s.memories.forEach { mem ->
                                        Divider()
                                        SettingItem(
                                            title = mem.content,
                                            value = "删除",
                                            valueColor = CouiDestructive,
                                            onClick = { s.removeMemory(mem.id) },
                                        )
                                    }
                                }
                            }
                        }
                    }
}

/** 设置页「Personas」面板 */
@Composable
internal fun PersonasPanel(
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
                            Group(
                                title = "角色与提示词预设（${s.personas.size}）",
                                footer = "选中的角色提示词会在新对话首轮自动注入，不影响聊天界面显示。",
                            ) {
                                SettingItem(
                                    title = "新增自定义角色",
                                    value = "新增",
                                    valueColor = cs.accent,
                                    onClick = { dlg.newPersona = true },
                                )
                                s.personas.forEach { persona ->
                                    val selected = persona.id == s.activePersonaId
                                    Divider()
                                    Item(
                                        title = {
                                            Text(
                                                text = persona.name,
                                                kind = CouiTextKind.ItemTitle,
                                                color = if (selected) cs.accent else cs.onSurface,
                                            )
                                        },
                                        summary = {
                                            Text(
                                                text = persona.prompt.ifBlank { "不附加额外角色提示词" },
                                                kind = CouiTextKind.ItemSummary,
                                                color = cs.onSurfaceVariant,
                                            )
                                        },
                                        trailing = {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Text(
                                                    text = if (selected) "当前 ✓" else "选用",
                                                    kind = CouiTextKind.ItemValue,
                                                    color = if (selected) cs.accent else cs.onSurfaceVariant,
                                                )
                                                if (!persona.builtin) {
                                                    Spacer(Modifier.width(12.dp))
                                                    Text(
                                                        text = "删除",
                                                        kind = CouiTextKind.ItemValue,
                                                        color = CouiDestructive,
                                                        modifier = Modifier.clickable { s.removePersona(persona.id) },
                                                    )
                                                }
                                            }
                                        },
                                        onClick = { s.selectPersona(persona.id) },
                                    )
                                }
                            }
                        }
                    }
}
