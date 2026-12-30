package com.agyapp.client

import android.widget.Toast
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.decode.SvgDecoder
import coil.request.ImageRequest
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.chip.Chip
import com.itos.coui.chip.CouiChipDefaults
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.Dialog
import com.itos.coui.icon.Icon
import com.itos.coui.icons.CouiIcons
import com.itos.coui.layout.Divider
import com.itos.coui.layout.Group
import com.itos.coui.layout.Item
import com.itos.coui.segmentbutton.SegmentedControl
import com.itos.coui.shape.CouiShape
import com.itos.coui.switch.Switch
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.textfield.UnderlinedTextField
import com.itos.coui.theme.CouiTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 插件市场英文分组 → 常用中文标签，未命中则保留原文。 */
internal fun marketCategoryLabel(raw: String): String = when (raw.trim().lowercase()) {
    "全部" -> "全部"
    "cloud" -> "云服务"
    "databases", "database" -> "数据库"
    "design" -> "设计"
    "developer tools", "development", "devtools" -> "开发工具"
    "devops", "infrastructure" -> "运维部署"
    "productivity" -> "效率办公"
    "communication", "messaging" -> "通讯协作"
    "analytics", "data" -> "数据分析"
    "security" -> "安全"
    "ai", "ai & ml", "machine learning" -> "人工智能"
    "finance", "payments" -> "金融支付"
    "marketing" -> "营销"
    "monitoring", "observability" -> "监控可观测"
    "testing", "qa" -> "测试"
    "storage" -> "存储"
    "documentation", "docs" -> "文档"
    "project management" -> "项目管理"
    "commerce", "e-commerce" -> "电商"
    "media" -> "媒体"
    "search" -> "搜索"
    "utilities", "tools" -> "实用工具"
    else -> raw
}

/**
 * 插件市场（COUI 原生布局）：
 * 顶部原生 SegmentedControl（市场 / 已安装）→ 搜索 → 分类筛选 → 精选卡片 → 单列 Group 分组列表。
 */
@Composable
internal fun PluginMarketPanel(s: AgySession, pad: PaddingValues = PaddingValues(vertical = 8.dp)) {
    val cs = CouiTheme.colorScheme
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val post: (() -> Unit) -> Unit = remember { { block -> s.main.post { runCatching(block) } } }

    var catalog by remember { mutableStateOf<List<MarketplacePlugin>>(emptyList()) }
    var installed by remember { mutableStateOf<Map<String, PluginEntry>>(emptyMap()) }
    var query by remember { mutableStateOf("") }
    var tab by remember { mutableStateOf(0) } // 0 = 市场，1 = 已安装
    var selectedCategory by remember { mutableStateOf("全部") }
    var loading by remember { mutableStateOf(true) }
    var refreshingSources by remember { mutableStateOf(false) }
    var showSourcesDialog by remember { mutableStateOf(false) }
    var curatedEnabled by remember { mutableStateOf(PluginMarketSources.isCuratedEnabled(ctx)) }
    var customUrls by remember { mutableStateOf(PluginMarketSources.loadCustomUrls(ctx)) }
    var newSourceUrl by remember { mutableStateOf("") }
    var installing by remember { mutableStateOf<String?>(null) }
    var stage by remember { mutableStateOf("") }
    var busyPlugin by remember { mutableStateOf<String?>(null) }
    val authVisible = remember { mutableStateOf(false) }
    var authPlugin by remember { mutableStateOf<String?>(null) }
    var health by remember { mutableStateOf<Map<String, PluginHealth>>(emptyMap()) }
    var checkingHealth by remember { mutableStateOf(false) }
    var detailPlugin by remember { mutableStateOf<MarketplacePlugin?>(null) }
    var installedDetail by remember { mutableStateOf<PluginEntry?>(null) }
    var uninstallTarget by remember { mutableStateOf<String?>(null) }

    fun toast(msg: String) {
        Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
    }

    /** 逐个跑健康检查（较慢，全部在 IO 线程；结果按插件名回填）。 */
    fun runHealthCheck(names: List<String>) {
        if (names.isEmpty()) return
        checkingHealth = true
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                names.associateWith { name ->
                    PluginHealthCheck.invalidate(name)
                    runCatching { PluginHealthCheck.check(name, s.proxyUrl) }
                        .getOrDefault(PluginHealth.Broken("状态检查失败"))
                }
            }
            post { health = health + result; checkingHealth = false }
        }
    }

    fun reloadInstalled() {
        scope.launch {
            val got = withContext(Dispatchers.IO) {
                runCatching { parsePluginLines(s.pluginList()) }.getOrDefault(emptyList())
            }
            post {
                val map = got.associateBy { it.name }
                installed = map
                installedDetail = installedDetail?.let { map[it.name] }
            }
            runHealthCheck(got.map { it.name })
        }
    }

    fun toggleInstalled(entry: PluginEntry, enable: Boolean) {
        if (busyPlugin != null) return
        busyPlugin = entry.name
        val action = if (enable) "enable" else "disable"
        scope.launch {
            val (ok, msg) = withContext(Dispatchers.IO) { s.pluginAction(action, entry.name) }
            post {
                busyPlugin = null
                if (ok) toast(if (enable) "已启用 ${entry.displayName}" else "已停用 ${entry.displayName}")
                else toast("${if (enable) "启用" else "停用"}失败：$msg")
            }
            reloadInstalled()
        }
    }

    fun repairInstalled(name: String) {
        if (busyPlugin != null) return
        busyPlugin = name
        scope.launch {
            val msg = withContext(Dispatchers.IO) {
                runCatching {
                    val appCtx = AppCtx.get() ?: ctx.applicationContext
                    PluginNet.writeResolvConf(appCtx)
                    val patched = PluginNet.patchPlugin(appCtx, name)
                    PluginHealthCheck.invalidate(name)
                    if (patched) "已修正网络路径并重写 DNS 配置" else "DNS 配置已重写（二进制无需改动）"
                }.getOrElse { "修复失败：${it.message}" }
            }
            post {
                busyPlugin = null
                toast(msg)
            }
            runHealthCheck(listOf(name))
        }
    }

    // SVG 图标需要单独的解码器，否则大量 SVG logo 全是空白
    val imageLoader = remember(ctx) {
        ImageLoader.Builder(ctx)
            .components { add(SvgDecoder.Factory()) }
            .crossfade(true)
            .build()
    }

    fun syncRemoteSources(showToast: Boolean = false) {
        if (refreshingSources) return
        refreshingSources = true
        scope.launch {
            val (ok, fail, updated) = PluginMarket.refreshRemote(ctx, s.proxyUrl)
            post {
                catalog = updated
                refreshingSources = false
                if (showToast) {
                    toast(
                        when {
                            ok == 0 && fail == 0 -> "未启用远程市场源"
                            fail == 0 -> "已更新 $ok 个远程市场源"
                            else -> "已更新 $ok 个源，失败 $fail 个"
                        },
                    )
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        val loaded = withContext(Dispatchers.IO) {
            runCatching { PluginMarket.load(ctx) }.getOrDefault(emptyList())
        }
        post { catalog = loaded; loading = false }
        reloadInstalled()
        syncRemoteSources(showToast = false)
    }

    val catalogByName = remember(catalog) { catalog.associateBy { it.name } }

    fun startInstall(p: MarketplacePlugin) {
        if (installing != null) return
        installing = p.id
        stage = "准备中…"
        scope.launch {
            val result = PluginMarket.install(s, p) { st -> post { stage = st } }
            post {
                installing = null
                stage = ""
                toast(result)
            }
            PluginHealthCheck.invalidate(p.name)
            reloadInstalled()
        }
    }

    /** 市场卡片与精选卡片统一入口：未安装弹说明再装；已安装按类型走授权或提示已接入。 */
    fun onMarketPluginTap(p: MarketplacePlugin) {
        if (installed.containsKey(p.name)) {
            if (McpPluginBridge.isRemoteMcp(p.name)) {
                toast("${p.displayName} 已接入，首次在对话中调用时会自动发起登录")
            } else {
                authPlugin = p.name
                authVisible.value = true
            }
        } else {
            detailPlugin = p
        }
    }

    val q = query.trim()
    val filtered = remember(catalog, q) {
        if (q.isEmpty()) catalog else catalog.filter {
            it.displayName.contains(q, true) ||
                it.name.contains(q, true) ||
                it.description.contains(q, true) ||
                it.group.contains(q, true) ||
                marketCategoryLabel(it.group).contains(q, true) ||
                it.keywords.any { k -> k.contains(q, true) }
        }
    }
    val categories = remember(catalog) {
        listOf("全部") + catalog.map { it.group }.distinct().sorted()
    }
    // 搜索时跨全部分类检索，避免用户在某个分类里搜不到其他分类插件
    val byCategory = remember(filtered, selectedCategory, q) {
        if (q.isNotEmpty() || selectedCategory == "全部") filtered
        else filtered.filter { it.group == selectedCategory }
    }
    val groups = remember(byCategory, selectedCategory, q) {
        if (q.isNotEmpty() || selectedCategory == "全部") {
            byCategory.groupBy { it.group }.toList()
                .sortedWith(
                    compareBy(
                        {
                            when (it.first) {
                                "精选中文推荐" -> 0
                                "Google Workspace" -> 1
                                RESTRICTED_GROUP_LABEL -> 99
                                else -> 2
                            }
                        },
                        { it.first },
                    ),
                )
        } else {
            listOf(selectedCategory to byCategory)
        }
    }
    val installedFiltered = remember(installed, q) {
        val list = installed.values.toList()
        if (q.isEmpty()) list
        else list.filter {
            it.displayName.contains(q, true) || it.name.contains(q, true) ||
                it.description.contains(q, true)
        }
    }
    // 精选推荐：优先从「可直接使用 + 开源 / 精选中文源」里挑，不再随机抽冷门合作方插件
    val featured = remember(catalog) {
        catalog.firstOrNull { it.marketplace == CURATED_MARKET_LABEL }
            ?: catalog.firstOrNull { it.readiness == PluginReadiness.Ready && !it.isProprietary }
            ?: catalog.firstOrNull { it.readiness != PluginReadiness.NeedsOAuthSetup }
    }

    SettingsLazyList(pad) {
        // ── 顶部切换（去掉多余的「插件」副标题，改用原生 COUI SegmentedControl）──
        item {
            SegmentedControl(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                labels = listOf("市场", "已安装（${installed.size}）"),
                selectedIndex = tab,
                onSelected = { tab = it },
            )
        }

        // ── 搜索 + 市场源入口 ──
        item {
            Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                UnderlinedTextField(
                    modifier = Modifier.fillMaxWidth(),
                    value = query,
                    onValueChange = { query = it },
                    placeholder = if (tab == 0) "搜索插件、分类或关键词…" else "搜索已安装插件…",
                    clearable = query.isNotEmpty(),
                    maxLines = 1,
                )
            }
            if (tab == 0) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (refreshingSources) "正在同步 GitHub 市场…" else "精选中文源已启用 · SHA256 校验",
                        kind = CouiTextKind.GroupFooter,
                        color = cs.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Text(
                            text = if (refreshingSources) "同步中…" else "刷新",
                            kind = CouiTextKind.ItemValue,
                            color = if (refreshingSources) cs.onSurfaceVariant else cs.accent,
                            modifier = Modifier.clickable(enabled = !refreshingSources) { syncRemoteSources(showToast = true) },
                        )
                        Text(
                            text = "市场源",
                            kind = CouiTextKind.ItemValue,
                            color = cs.accent,
                            modifier = Modifier.clickable { showSourcesDialog = true },
                        )
                    }
                }
            }
        }

        // ── 分类横向筛选（搜索时隐藏，因为搜索已跨全部分类）──
        if (tab == 0 && q.isEmpty() && categories.size > 1) {
            item {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    categories.forEach { cat ->
                        val on = cat == selectedCategory
                        Chip(
                            onClick = { selectedCategory = cat },
                            colors = CouiChipDefaults.colors().copy(
                                container = if (on) cs.accent.copy(alpha = 0.16f) else cs.onSurface.copy(alpha = 0.06f),
                                content = if (on) cs.accent else cs.onSurfaceVariant,
                            ),
                        ) {
                            Text(
                                text = marketCategoryLabel(cat),
                                kind = CouiTextKind.Chip,
                                color = if (on) cs.accent else cs.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }

        if (installing != null) {
            item {
                Row(
                    Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CouiSmallSpinner(size = 13.dp, strokeWidth = 1.5.dp, color = cs.accent)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "$stage ${catalog.firstOrNull { it.id == installing }?.displayName.orEmpty()}",
                        kind = CouiTextKind.GroupFooter,
                        color = cs.onSurfaceVariant,
                    )
                }
            }
        }

        if (loading && tab == 0) {
            item {
                Text(
                    text = "正在读取本地市场缓存…",
                    kind = CouiTextKind.ItemSummary,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }

        // ── 精选卡片（适配深浅色，点击逻辑与列表统一）──
        if (tab == 0 && q.isEmpty() && selectedCategory == "全部" && featured != null) {
            item {
                val isInst = installed.containsKey(featured.name)
                val isRemote = isInst && McpPluginBridge.isRemoteMcp(featured.name)
                FeaturedCard(
                    plugin = featured,
                    isInstalled = isInst,
                    isRemoteMcp = isRemote,
                    isInstalling = installing == featured.id,
                    imageLoader = imageLoader,
                    onClick = { onMarketPluginTap(featured) },
                )
            }
        }

        // ── 市场单列分组卡片（解决双列截断成 Google ... 的问题）──
        if (tab == 0) {
            if (!loading && groups.isEmpty()) {
                item {
                    Group(title = "搜索结果") {
                        Item(
                            title = {
                                Text(
                                    text = "没有匹配的插件",
                                    kind = CouiTextKind.ItemSummary,
                                    color = cs.onSurfaceVariant,
                                )
                            },
                        )
                    }
                }
            } else {
                groups.forEach { (groupName, plugins) ->
                    item(key = "grp_$groupName") {
                        Spacer(Modifier.height(8.dp))
                        Group(
                            title = "${marketCategoryLabel(groupName)}（${plugins.size}）",
                            footer = when (groupName) {
                                "精选中文推荐" -> "来自 GitHub 开源仓库 Ikmjun/agyapp-marketplace，安装前强制校验 SHA256"
                                "Google Workspace" -> "日历可直接使用；其余含受限权限的插件已归到「需自建 OAuth」"
                                RESTRICTED_GROUP_LABEL -> "这些插件申请了 Google 受限权限，默认授权报 403；普通用户无需安装"
                                else -> null
                            },
                        ) {
                            plugins.forEachIndexed { idx, p ->
                                if (idx > 0) Divider()
                                val isInst = installed.containsKey(p.name)
                                val isRemote = isInst && McpPluginBridge.isRemoteMcp(p.name)
                                PluginMarketRow(
                                    plugin = p,
                                    isInstalled = isInst,
                                    isRemoteMcp = isRemote,
                                    isInstalling = installing == p.id,
                                    imageLoader = imageLoader,
                                    onClick = { onMarketPluginTap(p) },
                                )
                            }
                        }
                    }
                }
            }
            item(key = "safety_footer") {
                Spacer(Modifier.height(8.dp))
                Group(
                    title = "安全提示",
                    footer = "请勿在聊天正文粘贴 API Key 或密码；仅安装可信来源的插件与 MCP 服务。",
                ) {
                    Item(
                        title = { Text(text = "管理自定义市场源", kind = CouiTextKind.ItemTitle, color = cs.accent) },
                        summary = {
                            Text(
                                text = "默认已接入 Ikmjun/agyapp-marketplace，可自由添加其他 GitHub marketplace.json 源",
                                kind = CouiTextKind.ItemSummary,
                                color = cs.onSurfaceVariant,
                            )
                        },
                        onClick = { showSourcesDialog = true },
                    )
                }
            }
        }

        // ── 已安装（补齐 Logo、Switch 启停开关、健康状态与详情操作）──
        if (tab == 1) {
            if (installed.isNotEmpty()) {
                item(key = "inst_header") {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        val ok = health.values.count { it is PluginHealth.Usable || it is PluginHealth.RemoteMcp }
                        val bad = health.values.count { it is PluginHealth.Broken || it is PluginHealth.Blocked }
                        Text(
                            text = if (checkingHealth) "正在检查状态…" else "健康检查：$ok 可用 · $bad 异常",
                            kind = CouiTextKind.GroupTitle,
                            color = cs.onSurfaceVariant,
                        )
                        Text(
                            text = if (checkingHealth) "检查中…" else "重新检查",
                            kind = CouiTextKind.ItemValue,
                            color = if (checkingHealth) cs.onSurfaceVariant else cs.accent,
                            modifier = Modifier.clickable(enabled = !checkingHealth) {
                                PluginHealthCheck.invalidate()
                                runHealthCheck(installed.keys.toList())
                            },
                        )
                    }
                }
            }
            item(key = "inst_group") {
                Group(
                    footer = if (installedFiltered.isNotEmpty()) "开关控制启用/停用；点击行查看详情、授权、修复或卸载" else null,
                ) {
                    when {
                        installed.isEmpty() -> Item(
                            title = {
                                Text(
                                    text = "尚未安装插件，可在「市场」中选择。",
                                    kind = CouiTextKind.ItemSummary,
                                    color = cs.onSurfaceVariant,
                                )
                            },
                        )
                        installedFiltered.isEmpty() -> Item(
                            title = {
                                Text(
                                    text = "没有匹配的已安装插件",
                                    kind = CouiTextKind.ItemSummary,
                                    color = cs.onSurfaceVariant,
                                )
                            },
                        )
                        else -> {
                            val sorted = installedFiltered.sortedBy { health[it.name]?.rank ?: 3 }
                            sorted.forEachIndexed { idx, entry ->
                                if (idx > 0) Divider()
                                InstalledRow(
                                    entry = entry,
                                    logoUrl = catalogByName[entry.name]?.logo.orEmpty(),
                                    imageLoader = imageLoader,
                                    health = health[entry.name],
                                    checking = checkingHealth && health[entry.name] == null,
                                    busy = busyPlugin == entry.name,
                                    onToggle = { enable -> toggleInstalled(entry, enable) },
                                    onClick = { installedDetail = entry },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // ── 已安装插件详情与操作弹窗 ──
    installedDetail?.let { entry ->
        val isRemote = remember(entry.name) { McpPluginBridge.isRemoteMcp(entry.name) }
        val h = health[entry.name]
        val isBusy = busyPlugin == entry.name
        Dialog(
            onDismissRequest = { installedDetail = null },
            title = entry.displayName,
            confirmAction = CouiDialogAction("关闭", style = CouiButtonStyle.Primary, onClick = { installedDetail = null }),
        ) {
            SettingsDialogBody {
                Group(title = "状态信息") {
                    Item(
                        title = { Text(text = entry.name, kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
                        summary = {
                            val info = listOfNotNull(
                                entry.version.takeIf { it.isNotBlank() }?.let { "版本 v$it" },
                                entry.source.takeIf { it.isNotBlank() }?.let { "来源 $it" },
                                h?.let { "状态：${it.label}" },
                            ).joinToString(" · ")
                            Text(
                                text = listOfNotNull(info.ifBlank { null }, h?.detail).joinToString("\n").ifBlank { "暂无额外信息" },
                                kind = CouiTextKind.ItemSummary,
                                color = cs.onSurfaceVariant,
                            )
                        },
                    )
                }
                Group(title = "管理") {
                    Item(
                        title = { Text(text = "启用此插件", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
                        summary = {
                            Text(
                                text = if (entry.enabled) "已启用，新会话可用" else "已停用，点击开关重新启用",
                                kind = CouiTextKind.ItemSummary,
                                color = if (entry.enabled) cs.onSurfaceVariant else CouiDestructive,
                            )
                        },
                        trailing = {
                            Switch(
                                checked = entry.enabled,
                                enabled = !isBusy,
                                onCheckedChange = { enable -> toggleInstalled(entry, enable) },
                            )
                        },
                        onClick = { if (!isBusy) toggleInstalled(entry, !entry.enabled) },
                    )
                    Divider()
                    Item(
                        title = { Text(text = "授权与登录状态", kind = CouiTextKind.ItemTitle, color = cs.accent) },
                        summary = {
                            Text(
                                text = if (isRemote) "远程 MCP 插件，首次在对话中调用时会自动发起登录"
                                else "打开授权弹层，查看状态或执行 OAuth 登录",
                                kind = CouiTextKind.ItemSummary,
                                color = cs.onSurfaceVariant,
                            )
                        },
                        onClick = {
                            if (isRemote) {
                                toast("${entry.displayName} 已接入，首次在对话中调用时会自动登录")
                            } else {
                                installedDetail = null
                                authPlugin = entry.name
                                authVisible.value = true
                            }
                        },
                    )
                    if (!isRemote) {
                        Divider()
                        Item(
                            title = { Text(text = if (isBusy) "正在修复…" else "修复网络路径", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
                            summary = { Text(text = "修补 resolv.conf 并重写 DNS 后重跑健康检查", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant) },
                            onClick = { if (!isBusy) repairInstalled(entry.name) },
                        )
                    }
                    Divider()
                    Item(
                        title = { Text(text = "卸载插件", kind = CouiTextKind.ItemTitle, color = CouiDestructive) },
                        summary = { Text(text = "同时清理其注册的 MCP 配置", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant) },
                        onClick = {
                            val name = entry.name
                            installedDetail = null
                            uninstallTarget = name
                        },
                    )
                }
            }
        }
    }

    uninstallTarget?.let { target ->
        Dialog(
            onDismissRequest = { uninstallTarget = null },
            title = "卸载插件",
            message = "确定卸载插件「$target」吗？",
            dismissAction = CouiDialogAction("取消", onClick = { uninstallTarget = null }),
            confirmAction = dangerAction(text = "确认卸载") {
                uninstallTarget = null
                scope.launch {
                    val (ok, msg) = withContext(Dispatchers.IO) {
                        // 先摘掉它注册的 MCP 服务器，再卸载插件，避免 mcp_config.json 残留死配置
                        runCatching { McpPluginBridge.unregister(s, target) }
                        s.pluginAction("uninstall", target)
                    }
                    post { toast(if (ok) "已卸载 $target" else "卸载失败：$msg") }
                    PluginHealthCheck.invalidate(target)
                    reloadInstalled()
                }
            },
        )
    }

    // 装之前的说明：能做什么、许可证、源码在不在——看过再决定装不装
    detailPlugin?.let { p ->
        Dialog(
            onDismissRequest = { detailPlugin = null },
            title = p.displayName,
            dismissAction = CouiDialogAction("取消", style = CouiButtonStyle.Secondary, onClick = { detailPlugin = null }),
            confirmAction = CouiDialogAction("安装", style = CouiButtonStyle.Primary, onClick = {
                detailPlugin = null
                startInstall(p)
            }),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (p.description.isNotBlank()) {
                    Text(text = p.description, kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant)
                }
                p.briefLines().forEach { line ->
                    Text(
                        text = line,
                        kind = CouiTextKind.GroupFooter,
                        color = if (line.startsWith("许可证：") && p.isProprietary) {
                            CouiDestructive.copy(alpha = 0.85f)
                        } else cs.onSurfaceVariant,
                    )
                }
            }
        }
    }

    authPlugin?.let { name ->
        PluginAuthSheet(
            pluginName = name,
            proxyUrl = s.proxyUrl,
            visibleState = authVisible,
            onDismiss = { authVisible.value = false; reloadInstalled() },
            onFinished = { msg -> toast(msg); reloadInstalled() },
        )
    }

    // ── 市场源管理弹窗（默认 GitHub 精选源 + 自定义 HTTPS marketplace.json 源）──
    if (showSourcesDialog) {
        val trimmedInput = newSourceUrl.trim()
        val inputInvalid = trimmedInput.isNotEmpty() && !trimmedInput.startsWith("https://")
        Dialog(
            onDismissRequest = { showSourcesDialog = false },
            title = "市场源管理",
            confirmAction = CouiDialogAction(
                text = if (trimmedInput.isNotEmpty()) "添加并刷新" else "立即刷新",
                style = CouiButtonStyle.Primary,
                enabled = !inputInvalid,
                onClick = {
                    if (trimmedInput.isNotEmpty()) {
                        customUrls = (customUrls + trimmedInput).distinct()
                        PluginMarketSources.saveCustomUrls(ctx, customUrls)
                        newSourceUrl = ""
                    }
                    showSourcesDialog = false
                    syncRemoteSources(showToast = true)
                },
            ),
            dismissAction = CouiDialogAction("关闭", onClick = { showSourcesDialog = false }),
        ) {
            SettingsDialogBody {
                Group(
                    title = "内置精选市场",
                    footer = "仓库：Ikmjun/agyapp-marketplace",
                ) {
                    Item(
                        title = {
                            Text(
                                text = "精选中文市场",
                                kind = CouiTextKind.ItemTitle,
                                color = cs.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        summary = {
                            Text(
                                text = "严格 SHA256 校验 · 开箱即用",
                                kind = CouiTextKind.ItemSummary,
                                color = cs.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        trailing = {
                            Switch(
                                checked = curatedEnabled,
                                onCheckedChange = { on ->
                                    curatedEnabled = on
                                    PluginMarketSources.setCuratedEnabled(ctx, on)
                                    catalog = PluginMarket.load(ctx)
                                },
                            )
                        },
                        onClick = {
                            val next = !curatedEnabled
                            curatedEnabled = next
                            PluginMarketSources.setCuratedEnabled(ctx, next)
                            catalog = PluginMarket.load(ctx)
                        },
                    )
                }
                Group(
                    title = "自定义市场源（${customUrls.size}）",
                    footer = if (inputInvalid) "仅支持 https:// 开头的 marketplace.json 地址"
                    else "支持 GitHub raw 或任意 HTTPS 清单",
                ) {
                    customUrls.forEachIndexed { idx, url ->
                        if (idx > 0) Divider()
                        val host = remember(url) { runCatching { java.net.URL(url).host }.getOrDefault(url) }
                        val path = remember(url) { runCatching { java.net.URL(url).path.ifBlank { "/" } }.getOrDefault("") }
                        Item(
                            title = {
                                Text(
                                    text = host,
                                    kind = CouiTextKind.ItemTitle,
                                    color = cs.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            summary = {
                                Text(
                                    text = path,
                                    kind = CouiTextKind.ItemSummary,
                                    color = cs.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            },
                            trailing = {
                                Text(
                                    text = "删除",
                                    kind = CouiTextKind.ItemValue,
                                    color = CouiDestructive,
                                    modifier = Modifier.clickable {
                                        customUrls = customUrls - url
                                        PluginMarketSources.saveCustomUrls(ctx, customUrls)
                                        catalog = PluginMarket.load(ctx)
                                    },
                                )
                            },
                        )
                    }
                    if (customUrls.isNotEmpty()) Divider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 12.dp, top = 4.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        UnderlinedTextField(
                            value = newSourceUrl,
                            onValueChange = { newSourceUrl = it },
                            title = "添加源地址",
                            placeholder = "粘贴 marketplace.json 链接",
                            clearable = newSourceUrl.isNotEmpty(),
                            maxLines = 1,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = "粘贴",
                            kind = CouiTextKind.ItemValue,
                            color = cs.accent,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                                    val clip = cm?.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString()?.trim().orEmpty()
                                    if (clip.isEmpty()) toast("剪贴板为空") else newSourceUrl = clip
                                }
                                .padding(horizontal = 8.dp, vertical = 10.dp),
                        )
                    }
                }
            }
        }
    }
}

/* ───────────────────────── 组件 ───────────────────────── */

/** 顶部精选卡片：使用 COUI 主题色适应深浅模式，点击逻辑与列表一致。 */
@Composable
private fun FeaturedCard(
    plugin: MarketplacePlugin,
    isInstalled: Boolean,
    isRemoteMcp: Boolean,
    isInstalling: Boolean,
    imageLoader: ImageLoader,
    onClick: () -> Unit,
) {
    val cs = CouiTheme.colorScheme
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(CouiShape(20.dp, 3f))
            .background(
                Brush.linearGradient(
                    listOf(
                        cs.accent.copy(alpha = 0.16f),
                        cs.accent.copy(alpha = 0.08f),
                        cs.surface,
                    ),
                ),
            )
            .border(1.dp, cs.outlineVariant.copy(alpha = 0.5f), CouiShape(20.dp, 3f))
            .clickable(enabled = !isInstalling) { onClick() },
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(84.dp)) {
                listOf(
                    Triple(0.08f, 0.08f, 22.dp),
                    Triple(0.64f, 0.04f, 20.dp),
                    Triple(0.04f, 0.64f, 20.dp),
                    Triple(0.68f, 0.66f, 18.dp),
                ).forEach { (fx, fy, size) ->
                    Box(
                        Modifier
                            .align(Alignment.TopStart)
                            .padding(start = (84 * fx).dp, top = (84 * fy).dp)
                            .size(size)
                            .clip(CouiShape(7.dp, 3f))
                            .background(cs.onSurface.copy(alpha = 0.06f)),
                    )
                }
                Box(
                    Modifier
                        .size(44.dp)
                        .align(Alignment.Center)
                        .clip(CouiShape(12.dp, 3f))
                        .background(cs.surface)
                        .border(1.dp, cs.outlineVariant.copy(alpha = 0.7f), CouiShape(12.dp, 3f)),
                    contentAlignment = Alignment.Center,
                ) {
                    PluginLogo(plugin.logo, plugin.displayName, 26.dp, imageLoader)
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(text = "精选推荐", kind = CouiTextKind.GroupFooter, color = cs.accent)
                Spacer(Modifier.height(2.dp))
                Text(
                    text = plugin.displayName,
                    kind = CouiTextKind.SheetTitle,
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = plugin.description,
                    kind = CouiTextKind.GroupFooter,
                    color = cs.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(10.dp))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(if (isInstalled) cs.onSurface.copy(alpha = 0.08f) else cs.accent)
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val fg = if (isInstalled) cs.accent else Color.White
                        if (isInstalling) {
                            CouiSmallSpinner(size = 11.dp, strokeWidth = 1.4.dp, color = fg)
                            Spacer(Modifier.width(6.dp))
                        } else if (!isInstalled) {
                            Icon(
                                imageVector = CouiIcons.Outlined.Add,
                                contentDescription = null,
                                tint = fg,
                                modifier = Modifier.size(14.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                        }
                        Text(
                            text = when {
                                isInstalling -> "安装中"
                                isRemoteMcp -> "已接入"
                                isInstalled -> "去授权"
                                else -> "查看并添加"
                            },
                            kind = CouiTextKind.GroupFooter,
                            color = fg,
                        )
                    }
                }
            }
        }
    }
}

/** 市场单列条目：完整标题 + 最多 2 行描述 + 右侧清晰动作标签。 */
@Composable
private fun PluginMarketRow(
    plugin: MarketplacePlugin,
    isInstalled: Boolean,
    isRemoteMcp: Boolean,
    isInstalling: Boolean,
    imageLoader: ImageLoader,
    onClick: () -> Unit,
) {
    val cs = CouiTheme.colorScheme
    Item(
        iconSize = 40.dp,
        icon = {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(CouiShape(10.dp, 3f))
                    .background(cs.onSurface.copy(alpha = 0.05f)),
                contentAlignment = Alignment.Center,
            ) {
                PluginLogo(plugin.logo, plugin.displayName, 24.dp, imageLoader)
            }
        },
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = plugin.displayName,
                    kind = CouiTextKind.ItemTitle,
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.width(6.dp))
                val (badgeColor, badgeText) = when (plugin.readiness) {
                    PluginReadiness.Ready -> ThemeTokens.Success to plugin.readiness.label
                    PluginReadiness.NeedsAccount -> cs.accent to plugin.readiness.label
                    PluginReadiness.NeedsOAuthSetup -> CouiDestructive to plugin.readiness.label
                }
                Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(badgeColor.copy(alpha = 0.12f))
                        .padding(horizontal = 6.dp, vertical = 1.dp),
                ) {
                    Text(text = badgeText, kind = CouiTextKind.GroupFooter, color = badgeColor)
                }
            }
        },
        summary = {
            Text(
                text = plugin.description,
                kind = CouiTextKind.ItemSummary,
                color = cs.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
        trailing = {
            when {
                isInstalling -> CouiSmallSpinner(size = 16.dp, strokeWidth = 1.6.dp, color = cs.accent)
                isRemoteMcp -> Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(cs.accent.copy(alpha = 0.12f))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(text = "已接入", kind = CouiTextKind.GroupFooter, color = cs.accent)
                }
                isInstalled -> Box(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(cs.accent.copy(alpha = 0.12f))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(text = "授权", kind = CouiTextKind.GroupFooter, color = cs.accent)
                }
                else -> Icon(
                    imageVector = CouiIcons.Outlined.Add,
                    contentDescription = "添加",
                    tint = cs.accent,
                    modifier = Modifier.size(20.dp),
                )
            }
        },
        onClick = { if (!isInstalling) onClick() },
    )
}

@Composable
private fun PluginLogo(
    url: String,
    fallbackName: String,
    size: androidx.compose.ui.unit.Dp,
    loader: ImageLoader,
) {
    val cs = CouiTheme.colorScheme
    if (url.isBlank()) {
        Box(
            Modifier.size(size),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = fallbackName.trim().take(1).uppercase().ifEmpty { "P" },
                kind = CouiTextKind.ItemTitle,
                color = cs.accent,
            )
        }
        return
    }
    AsyncImage(
        model = ImageRequest.Builder(LocalContext.current).data(url).crossfade(true).build(),
        imageLoader = loader,
        contentDescription = null,
        contentScale = ContentScale.Fit,
        modifier = Modifier.size(size),
    )
}

/** 已安装列表条目：补齐 Logo、健康状态徽章、原生 Switch 启停开关。 */
@Composable
private fun InstalledRow(
    entry: PluginEntry,
    logoUrl: String,
    imageLoader: ImageLoader,
    health: PluginHealth?,
    checking: Boolean,
    busy: Boolean,
    onToggle: (Boolean) -> Unit,
    onClick: () -> Unit,
) {
    val cs = CouiTheme.colorScheme
    val statusColor = when (health) {
        is PluginHealth.Usable -> ThemeTokens.Success
        is PluginHealth.NeedsAuth -> ThemeTokens.Warning
        is PluginHealth.Broken -> CouiDestructive
        is PluginHealth.Blocked -> cs.onSurfaceVariant
        is PluginHealth.RemoteMcp -> cs.accent
        null -> cs.onSurfaceVariant
    }
    Item(
        iconSize = 40.dp,
        icon = {
            Box(
                Modifier
                    .size(40.dp)
                    .clip(CouiShape(10.dp, 3f))
                    .background(cs.onSurface.copy(alpha = 0.05f)),
                contentAlignment = Alignment.Center,
            ) {
                PluginLogo(logoUrl, entry.displayName, 24.dp, imageLoader)
            }
        },
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = entry.displayName,
                    kind = CouiTextKind.ItemTitle,
                    color = if (entry.enabled) cs.onSurface else cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.width(6.dp))
                when {
                    !entry.enabled -> Box(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(CouiDestructive.copy(alpha = 0.12f))
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    ) {
                        Text(text = "已停用", kind = CouiTextKind.GroupFooter, color = CouiDestructive)
                    }
                    checking -> {
                        CouiSmallSpinner(size = 9.dp, strokeWidth = 1.2.dp, color = cs.onSurfaceVariant)
                        Spacer(Modifier.width(4.dp))
                        Text(text = "检查中", kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
                    }
                    health != null -> Box(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(statusColor.copy(alpha = 0.12f))
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    ) {
                        Text(text = health.label, kind = CouiTextKind.GroupFooter, color = statusColor)
                    }
                }
            }
        },
        summary = {
            val detailText = health?.detail?.lines()?.firstOrNull()
                ?: listOfNotNull(
                    entry.version.takeIf { it.isNotBlank() }?.let { "v$it" },
                    entry.source.takeIf { it.isNotBlank() },
                    entry.description.takeIf { it.isNotBlank() },
                ).joinToString(" · ").ifBlank { "来源未知" }
            Text(
                text = detailText,
                kind = CouiTextKind.ItemSummary,
                color = if (health is PluginHealth.Broken && entry.enabled) statusColor.copy(alpha = 0.9f) else cs.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
        trailing = {
            Switch(
                checked = entry.enabled,
                enabled = !busy,
                onCheckedChange = onToggle,
            )
        },
        onClick = onClick,
    )
}

/** 轻量级纯 Compose 加载指示器，替代 material3 CircularProgressIndicator。 */
@Composable
internal fun CouiSmallSpinner(
    size: androidx.compose.ui.unit.Dp = 14.dp,
    strokeWidth: androidx.compose.ui.unit.Dp = 1.5.dp,
    color: Color = CouiTheme.colorScheme.accent,
) {
    val transition = rememberInfiniteTransition(label = "coui_spinner")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "coui_spinner_angle",
    )
    Canvas(modifier = Modifier.size(size)) {
        val stroke = Stroke(width = strokeWidth.toPx(), cap = StrokeCap.Round)
        drawArc(
            color = color.copy(alpha = 0.2f),
            startAngle = 0f,
            sweepAngle = 360f,
            useCenter = false,
            style = stroke,
        )
        drawArc(
            color = color,
            startAngle = angle,
            sweepAngle = 100f,
            useCenter = false,
            style = stroke,
        )
    }
}
