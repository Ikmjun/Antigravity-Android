package com.agyapp.client

import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import androidx.compose.runtime.rememberCoroutineScope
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
import com.itos.coui.icon.Icon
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
    var skillQuery by remember { mutableStateOf("") }
    SettingsLazyList(pad) {
                        // 市场入口放最上面：下面已装列表一长就把它顶出屏幕了
                        item {
                            Group(title = "插件市场") {
                                SettingItem(
                                    title = "浏览插件市场",
                                    summary = "浏览可安装的插件，点一下即装；装完点卡片可授权",
                                    value = "",
                                    valueColor = cs.onSurfaceVariant,
                                    showArrow = true,
                                    onClick = { onNavigate(SettingsPage.PluginMarket) },
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                        }

                        item { PluginManagerPanel(s) }

                        // 内置技能：默认收起成一张卡片，点开支持搜索筛选与启停
                        item {
                            Spacer(Modifier.height(8.dp))
                            val enabledSkills = s.skillList.count { it.second }
                            val filteredSkills = remember(s.skillList, skillQuery) {
                                val q = skillQuery.trim().lowercase()
                                if (q.isEmpty()) s.skillList
                                else s.skillList.filter { it.first.lowercase().contains(q) }
                            }
                            Group(
                                title = "内置技能（${s.skillList.size}）",
                                footer = if (skillsExpanded) "切换启用 / 停用后会重连运行时生效" else "展开可搜索并启用 / 停用单个技能",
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
                                            text = "运行时自带技能，已启用 $enabledSkills / ${s.skillList.size} 个",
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
                                                    text = "暂无已加载技能",
                                                    kind = CouiTextKind.ItemSummary,
                                                    color = cs.onSurfaceVariant,
                                                )
                                            },
                                            onClick = { s.refreshExtras() },
                                        )
                                    } else {
                                        Divider(color = cs.outlineVariant.copy(alpha = 0.4f))
                                        UnderlinedTextField(
                                            value = skillQuery,
                                            onValueChange = { skillQuery = it },
                                            placeholder = "搜索技能名称…",
                                            maxLines = 1,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 16.dp, vertical = 10.dp),
                                        )
                                        if (filteredSkills.isEmpty()) {
                                            Divider(color = cs.outlineVariant.copy(alpha = 0.4f))
                                            Item(
                                                title = {
                                                    Text(
                                                        text = "没有匹配的技能",
                                                        kind = CouiTextKind.ItemSummary,
                                                        color = cs.onSurfaceVariant,
                                                    )
                                                },
                                            )
                                        } else {
                                            filteredSkills.forEach { (name, enabled) ->
                                                Divider(color = cs.outlineVariant.copy(alpha = 0.4f))
                                                Item(
                                                    title = {
                                                        Text(
                                                            text = name,
                                                            kind = CouiTextKind.ItemTitle,
                                                            color = if (enabled) cs.onSurface else cs.onSurfaceVariant,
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
    var health by remember { mutableStateOf(McpHealthStore.load(ctx)) }
    var checking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    SettingsLazyList(pad) {
                        item {
                            Group(title = "MCP 服务") {
                                SettingItem(
                                    title = "MCP 服务状态",
                                    value = s.mcpCount.ifEmpty { "读取中…" },
                                    valueColor = cs.onSurfaceVariant,
                                    onClick = { s.refreshExtras() },
                                )
                                SettingItem(
                                    title = "检测 MCP 连通性",
                                    summary = "对带 URL 的服务测连通与延迟",
                                    value = if (checking) "检测中…" else "健康检查",
                                    valueColor = cs.accent,
                                    onClick = {
                                        if (!checking) {
                                            checking = true
                                            val list = s.mcpServers.toList()
                                            scope.launch {
                                                try {
                                                    val r = runCatching {
                                                        withContext(Dispatchers.IO) { McpHealthStore.checkAll(ctx, list) }
                                                    }.getOrNull()
                                                    if (r != null) health = r
                                                } finally {
                                                    checking = false
                                                }
                                            }
                                        }
                                    },
                                )
                                s.mcpServers.forEach { mcp ->
                                    Divider()
                                    val mcpParts = mcp.split(Regex("\\s{2,}")).filter { it.isNotBlank() }
                                    val h = health[mcpParts.firstOrNull().orEmpty()]
                                    SettingItem(
                                        title = mcpParts.firstOrNull().orEmpty(),
                                        summary = listOfNotNull(
                                            mcpParts.drop(1).joinToString(" · ").ifBlank { null },
                                            h,
                                        ).joinToString(" · ").ifBlank { null },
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
                                    onClick = { onNavigate(SettingsPage.AddMcp) },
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
    // 定时任务页已换成移植自 Eta 的实现（scheduler 包 + scheduled 包），
    // 旧的 CronScheduler 界面由它取代；参数保留是为了不改调用方。
    @Suppress("UNUSED_EXPRESSION")
    s.hashCode()
    com.agyapp.client.scheduled.ScheduledTasksScreen(pad)
}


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
    MemoryPanelContent(
        s = s,
        ctx = ctx,
        pad = pad,
        dlg = dlg,
        onNavigate = onNavigate,
    )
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
                                    onClick = { onNavigate(SettingsPage.AddPersona) },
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



/** MCP 健康检查：提取服务配置里的 URL 测连通与延迟，结果存 prefs `mcp_health`。 */
internal object McpHealthStore {
    private const val PREFS = "agy"
    private const val KEY = "mcp_health"
    private val urlRe = Regex("https?://[^\\s\"']+")

    fun load(ctx: Context): Map<String, String> {
        val raw = ctx.getSharedPreferences(PREFS, 0).getString(KEY, null).orEmpty()
        if (raw.isBlank()) return emptyMap()
        return runCatching {
            val o = org.json.JSONObject(raw)
            buildMap {
                val it = o.keys()
                while (it.hasNext()) {
                    val k = it.next()
                    put(k, o.optString(k))
                }
            }
        }.getOrDefault(emptyMap())
    }

    fun checkAll(ctx: Context, servers: List<String>): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        for (raw in servers) {
            val name = raw.trim().split(Regex("\\s+")).firstOrNull().orEmpty()
            if (name.isEmpty()) continue
            val url = urlRe.find(raw)?.value.orEmpty()
            if (url.isEmpty()) {
                out[name] = "✗ 无 URL"
                continue
            }
            out[name] = runCatching {
                val t0 = System.currentTimeMillis()
                val c = java.net.URL(url).openConnection() as java.net.HttpURLConnection
                c.connectTimeout = 4000
                c.readTimeout = 4000
                c.requestMethod = "GET"
                c.instanceFollowRedirects = false
                val code = c.responseCode
                c.disconnect()
                val ms = System.currentTimeMillis() - t0
                if (code in 200..499) "✓ ${ms}ms" else "✗ HTTP $code"
            }.getOrElse { "✗ ${it.javaClass.simpleName}" }
        }
        val arr = org.json.JSONObject()
        out.forEach { (k, v) -> arr.put(k, v) }
        ctx.getSharedPreferences(PREFS, 0).edit().putString(KEY, arr.toString()).apply()
        return out
    }
}
