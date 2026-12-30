package com.agyapp.client

import com.itos.coui.chip.Chip
import com.itos.coui.chip.CouiChipDefaults
import com.itos.coui.icon.Icon
import com.itos.coui.shape.CouiShape
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.decode.SvgDecoder
import coil.request.ImageRequest
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.Dialog
import com.itos.coui.icons.CouiIcons
import com.itos.coui.scroll.rememberCouiOverscrollEffect
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.textfield.UnderlinedTextField
import com.itos.coui.theme.CouiTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 插件市场（对齐 Google Antigravity 电脑端的 Customizations 页）。
 *
 * 结构：标题 + [市场 / 已安装] 切换 → 搜索 → Featured 大卡片 → 按分类分组的两列网格。
 * 每个条目：图标、名称、一句话说明、右侧「+」安装（已装则显示「已安装」）。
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
    var tab by remember { mutableStateOf(0) }          // 0 = 市场，1 = 已安装
    var selectedCategory by remember { mutableStateOf("全部") }
    var loading by remember { mutableStateOf(true) }
    var installing by remember { mutableStateOf<String?>(null) }
    var stage by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    val authVisible = remember { mutableStateOf(false) }
    var authPlugin by remember { mutableStateOf<String?>(null) }
    // 插件健康状态：装完之后到底能不能用（可用 / 待授权 / 不可用）
    var health by remember { mutableStateOf<Map<String, PluginHealth>>(emptyMap()) }
    var checkingHealth by remember { mutableStateOf(false) }
    // 装之前的说明弹层：点「添加」先看它能做什么、许可证、源码在不在
    var detailPlugin by remember { mutableStateOf<MarketplacePlugin?>(null) }
    var uninstallTarget by remember { mutableStateOf<String?>(null) }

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
            post { installed = got.associateBy { it.name } }
            runHealthCheck(got.map { it.name })
        }
    }

    // SVG 图标要单独的解码器，否则大量 SVG logo 全是空白
    val imageLoader = remember(ctx) {
        ImageLoader.Builder(ctx)
            .components { add(SvgDecoder.Factory()) }
            .crossfade(true)
            .build()
    }

    LaunchedEffect(Unit) {
        val loaded = withContext(Dispatchers.IO) {
            runCatching { PluginMarket.load() }.getOrDefault(emptyList())
        }
        post { catalog = loaded; loading = false }
        reloadInstalled()
    }

    fun startInstall(p: MarketplacePlugin) {
        installing = p.id
        stage = "准备中…"
        message = null
        scope.launch {
            val result = PluginMarket.install(s, p) { st -> post { stage = st } }
            post { installing = null; stage = ""; message = result }
            PluginHealthCheck.invalidate(p.name)
            reloadInstalled()
        }
    }

    val filtered = remember(catalog, query) {
        val q = query.trim()
        if (q.isEmpty()) catalog else catalog.filter {
            it.displayName.contains(q, true) || it.name.contains(q, true) ||
                it.description.contains(q, true) || it.keywords.any { k -> k.contains(q, true) }
        }
    }
    // 分类：横向 chip 筛选（全部 + 各分组）
    val categories = remember(filtered) {
        listOf("全部") + filtered.map { it.group }.distinct().sorted()
    }
    val byCategory = remember(filtered, selectedCategory) {
        if (selectedCategory == "全部") filtered else filtered.filter { it.group == selectedCategory }
    }
    // 选中分类后仍然做两列排布
    val groups = remember(byCategory, selectedCategory) {
        if (selectedCategory == "全部") {
            byCategory.groupBy { it.group }.toList()
                .sortedWith(compareBy({ if (it.first == "Google Workspace") 0 else 1 }, { it.first }))
        } else {
            listOf(selectedCategory to byCategory)
        }
    }
    // 精选：按「当天日期」做种子的随机，同一天稳定、隔天换一个，避免每次进页面都跳
    val featured = remember(catalog) {
        if (catalog.isEmpty()) null
        else {
            val day = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US)
                .format(java.util.Date()).toIntOrNull() ?: 0
            catalog[java.util.Random(day.toLong()).nextInt(catalog.size)]
        }
    }

    SettingsLazyList(pad) {
        // ── 标题 + 市场/已安装 切换 ──
        item {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "插件",
                    kind = CouiTextKind.SheetTitle,
                    color = cs.onSurface,
                    modifier = Modifier.weight(1f),
                )
                SegPill(
                    labels = listOf("市场", "已安装"),
                    selected = tab,
                    onSelect = { tab = it },
                )
            }
        }

        // ── 搜索 ──
        item {
            Box(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                UnderlinedTextField(
                    modifier = Modifier.fillMaxWidth(),
                    value = query,
                    onValueChange = { query = it },
                    placeholder = "搜索插件…",
                    clearable = query.isNotEmpty(),
                )
            }
        }

        // ── 分类横向滑块 ──
        // 不能在这里用 COUI ChipTabRow：它需要 backdrop 采样，而 LazyColumn item 内
        // 自采样会触发 RenderThread 栈溢出（已实测 SIGSEGV）。这里用同风格的横滚胶囊。
        if (tab == 0 && categories.size > 1) {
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
                                container = if (on) cs.accent else cs.onSurface.copy(alpha = 0.06f),
                                content = if (on) Color.White else cs.onSurfaceVariant,
                            ),
                        ) {
                            Text(
                                text = cat,
                                kind = CouiTextKind.Chip,
                                color = if (on) Color.White else cs.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }

        if (message != null) {
            item {
                Text(
                    text = message!!,
                    kind = CouiTextKind.GroupFooter,
                    color = if (message!!.startsWith("安装成功")) cs.accent else CouiDestructive,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                )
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

        if (loading) {
            item {
                Text(
                    text = "正在读取本地市场缓存…",
                    kind = CouiTextKind.ItemSummary,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }

        // ── FEATURED ──
        if (tab == 0 && query.isBlank() && featured != null) {
            item {
                FeaturedCard(
                    plugin = featured,
                    isInstalled = installed.containsKey(featured.name),
                    isInstalling = installing == featured.id,
                    imageLoader = imageLoader,
                    onAdd = { startInstall(featured) },
                )
            }
        }

        // ── 分类网格 ──
        if (tab == 0) {
            groups.forEach { (groupName, plugins) ->
                item(key = "hdr_$groupName") {
                    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 8.dp)) {
                        Text(text = groupName, kind = CouiTextKind.ItemTitle, color = cs.onSurface)
                        if (groupName == "Google Workspace") {
                            Text(
                                text = "连接 Google Workspace：Docs、Sheets、Slides、Drive 和 Calendar",
                                kind = CouiTextKind.GroupFooter,
                                color = cs.onSurfaceVariant,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                    }
                }
                items(plugins.chunked(2), key = { row -> "row_" + row.joinToString("|") { it.id } }) { row ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        row.forEach { p ->
                            Box(Modifier.weight(1f)) {
                                PluginCell(
                                    plugin = p,
                                    isInstalled = installed.containsKey(p.name),
                                    isInstalling = installing == p.id,
                                    imageLoader = imageLoader,
                                    onAdd = {
                                        if (installed.containsKey(p.name)) {
                                            // 远程 MCP 插件没有本机 CLI，开 PluginAuthSheet 只会显示
                                            // 「找不到 CLI」——那是给 Google 那类带二进制的插件用的。
                                            // 这里直接说明它该怎么用，别让用户以为是坏了。
                                            if (McpPluginBridge.isRemoteMcp(p.name)) {
                                                message = "${p.displayName} 已接入。直接在对话里让 Agent 使用即可，" +
                                                    "首次调用时会在对话中发起登录。"
                                            } else {
                                                authPlugin = p.name
                                                authVisible.value = true
                                            }
                                        } else {
                                            // 先弹说明：装之前就知道它能做什么、许可证、源码在不在
                                            detailPlugin = p
                                        }
                                    },
                                )
                            }
                        }
                        if (row.size == 1) Box(Modifier.weight(1f))
                    }
                }
            }
        }

        // ── 已安装 ──
        if (tab == 1) {
            if (installed.isNotEmpty()) {
                item(key = "inst_header") {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = if (checkingHealth) "正在检查状态…" else {
                                val ok = health.values.count { it is PluginHealth.Usable }
                                val bad = health.values.count { it is PluginHealth.Broken || it is PluginHealth.Blocked }
                                "$ok 可用 · $bad 异常"
                            },
                            kind = CouiTextKind.GroupFooter,
                            color = cs.onSurfaceVariant,
                        )
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .clickable(enabled = !checkingHealth) {
                                    // 手动重查：用户改过网络、登录过账号之后，不必退出重进
                                    PluginHealthCheck.invalidate()
                                    runHealthCheck(installed.keys.toList())
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = "重新检查",
                                kind = CouiTextKind.GroupFooter,
                                color = if (checkingHealth) cs.onSurfaceVariant else cs.accent,
                            )
                        }
                    }
                }
            }
            if (installed.isEmpty()) {
                item {
                    Text(
                        text = "尚未安装插件，可在「市场」中选择。",
                        kind = CouiTextKind.ItemSummary,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            } else {
                items(
                    installed.values.sortedBy { health[it.name]?.rank ?: 3 },
                    key = { "inst_" + it.name },
                ) { entry ->
                    InstalledRow(
                        entry = entry,
                        health = health[entry.name],
                        checking = checkingHealth && health[entry.name] == null,
                        onFix = {
                            scope.launch {
                                val msg = withContext(Dispatchers.IO) {
                                    runCatching {
                                        val ctx2 = AppCtx.get()
                                        if (ctx2 == null) "修复失败：上下文丢失" else {
                                            PluginNet.writeResolvConf(ctx2)
                                            val n = PluginNet.patchPlugin(ctx2, entry.name)
                                            PluginHealthCheck.invalidate(entry.name)
                                            if (n) "已修正网络路径并重写 DNS 配置" else "DNS 配置已重写（二进制无需改动）"
                                        }
                                    }.getOrElse { "修复失败：${it.message}" }
                                }
                                message = msg
                                runHealthCheck(listOf(entry.name))
                            }
                        },
                        onToggle = {
                            scope.launch {
                                val action = if (entry.enabled) "disable" else "enable"
                                withContext(Dispatchers.IO) { s.pluginAction(action, entry.name) }
                                reloadInstalled()
                            }
                        },
                        onUninstall = { uninstallTarget = entry.name },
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
                    withContext(Dispatchers.IO) {
                        // 先摘掉它注册的 MCP 服务器，再卸载插件。
                        // 否则 mcp_config.json 里会残留一条指向已卸载服务器的配置，
                        // 之后每次建会话 CLI 都会尝试连它，白白拖慢启动。
                        runCatching { McpPluginBridge.unregister(s, target) }
                        s.pluginAction("uninstall", target)
                    }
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
            onFinished = { msg -> message = msg; reloadInstalled() },
        )
    }
}

/* ───────────────────────── 组件 ───────────────────────── */

/** 市场 / 已安装 的小胶囊切换 */
@Composable
private fun SegPill(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val cs = CouiTheme.colorScheme
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(cs.onSurface.copy(alpha = 0.07f))
            .padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        labels.forEachIndexed { i, label ->
            val on = i == selected
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (on) cs.surface else Color.Transparent)
                    .clickable { onSelect(i) }
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            ) {
                Text(
                    text = label,
                    kind = CouiTextKind.GroupFooter,
                    color = if (on) cs.onSurface else cs.onSurfaceVariant,
                )
            }
        }
    }
}

/** 顶部 Featured 大卡片：左边一堆图标，右边名字 + 说明 + 添加按钮 */
@Composable
private fun FeaturedCard(
    plugin: MarketplacePlugin,
    isInstalled: Boolean,
    isInstalling: Boolean,
    imageLoader: ImageLoader,
    onAdd: () -> Unit,
) {
    val cs = CouiTheme.colorScheme
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(CouiShape(20.dp, 3f))
            .background(
                Brush.linearGradient(
                    listOf(
                        CouiTheme.colorScheme.accent.copy(alpha = 0.18f),
                        CouiTheme.colorScheme.accent.copy(alpha = 0.14f),
                        CouiTheme.colorScheme.surface,
                    ),
                ),
            ),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            // 左侧图标簇：中间一个大的，周围散几个
            Box(Modifier.size(96.dp)) {
                listOf(
                    Triple(0.10f, 0.08f, 26.dp),
                    Triple(0.62f, 0.05f, 22.dp),
                    Triple(0.05f, 0.62f, 22.dp),
                    Triple(0.70f, 0.65f, 20.dp),
                ).forEach { (fx, fy, size) ->
                    Box(
                        Modifier
                            .align(Alignment.TopStart)
                            .padding(start = (96 * fx).dp, top = (96 * fy).dp)
                            .size(size)
                            .clip(CouiShape(8.dp, 3f))
                            .background(Color.White.copy(alpha = 0.10f)),
                    )
                }
                Box(
                    Modifier
                        .size(46.dp)
                        .align(Alignment.Center)
                        .clip(CouiShape(12.dp, 3f))
                        .background(Color.White.copy(alpha = 0.14f))
                        .border(1.dp, Color.White.copy(alpha = 0.25f), CouiShape(12.dp, 3f)),
                    contentAlignment = Alignment.Center,
                ) {
                    PluginLogo(plugin.logo, 26.dp, imageLoader)
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(text = "精选", kind = CouiTextKind.GroupFooter, color = Color.White.copy(alpha = 0.65f))
                Spacer(Modifier.height(2.dp))
                Text(
                    text = plugin.displayName,
                    kind = CouiTextKind.SheetTitle,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = plugin.description,
                    kind = CouiTextKind.GroupFooter,
                    color = Color.White.copy(alpha = 0.72f),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(if (isInstalled) CouiTheme.colorScheme.onSurface.copy(alpha = 0.12f) else CouiTheme.colorScheme.accent)
                            .clickable(enabled = !isInstalling) { onAdd() }
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (isInstalling) {
                                CouiSmallSpinner(
                                    size = 11.dp,
                                    strokeWidth = 1.4.dp,
                                    color = Color.White,
                                )
                                Spacer(Modifier.width(6.dp))
                            } else if (!isInstalled) {
                                com.itos.coui.icon.Icon(
                                    imageVector = CouiIcons.Outlined.Add,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                            }
                            Text(
                                text = if (isInstalled) "已添加" else "添加",
                                kind = CouiTextKind.GroupFooter,
                                color = Color.White,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** 网格里的一格：图标 + 名称 + 说明 + 右侧加号 */
@Composable
private fun PluginCell(
    plugin: MarketplacePlugin,
    isInstalled: Boolean,
    isInstalling: Boolean,
    imageLoader: ImageLoader,
    onAdd: () -> Unit,
) {
    val cs = CouiTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clip(CouiShape(14.dp, 3f))
            .clickable(enabled = !isInstalling) { onAdd() }
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(38.dp)
                .clip(CouiShape(10.dp, 3f))
                .background(cs.onSurface.copy(alpha = 0.05f)),
            contentAlignment = Alignment.Center,
        ) {
            PluginLogo(plugin.logo, 24.dp, imageLoader)
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = plugin.displayName,
                kind = CouiTextKind.ItemTitle,
                color = cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = plugin.description,
                kind = CouiTextKind.GroupFooter,
                color = cs.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(6.dp))
        when {
            isInstalling -> CouiSmallSpinner(size = 14.dp, strokeWidth = 1.4.dp, color = cs.accent)
            isInstalled -> Text(
                text = "授权",
                kind = CouiTextKind.GroupFooter,
                color = cs.accent.copy(alpha = 0.85f),
            )
            else -> com.itos.coui.icon.Icon(
                imageVector = CouiIcons.Outlined.Add,
                contentDescription = "安装",
                tint = cs.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun PluginLogo(url: String, size: androidx.compose.ui.unit.Dp, loader: ImageLoader) {
    if (url.isBlank()) {
        Box(Modifier.size(size))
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

/** 已安装列表的一行；右侧显示健康状态（可用 / 待授权 / 不可用） */
@Composable
private fun InstalledRow(
    entry: PluginEntry,
    health: PluginHealth?,
    checking: Boolean,
    onFix: () -> Unit,
    onToggle: () -> Unit,
    onUninstall: () -> Unit,
) {
    val cs = CouiTheme.colorScheme
    val statusColor = when (health) {
        is PluginHealth.Usable -> ThemeTokens.Success
        is PluginHealth.NeedsAuth -> ThemeTokens.Warning
        is PluginHealth.Broken -> CouiDestructive
        // 无法授权是服务端拒绝，跟本机无关，用中性灰表达「没救了但别当故障」
        is PluginHealth.Blocked -> cs.onSurfaceVariant
        // 远程 MCP 已接入，用主色表达「它是好的」
        is PluginHealth.RemoteMcp -> cs.accent
        null -> cs.onSurfaceVariant
    }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .heightIn(min = 56.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(38.dp)
                .clip(CouiShape(10.dp, 3f))
                .background(cs.onSurface.copy(alpha = 0.05f)),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(text = entry.displayName, kind = CouiTextKind.ItemTitle, color = cs.onSurface)
                Spacer(Modifier.width(6.dp))
                when {
                    checking -> {
                        CouiSmallSpinner(size = 9.dp, strokeWidth = 1.2.dp, color = cs.onSurfaceVariant)
                        Spacer(Modifier.width(4.dp))
                        Text(text = "检查中", kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
                    }
                    health != null -> {
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .background(statusColor.copy(alpha = 0.12f))
                                .padding(horizontal = 6.dp, vertical = 1.dp),
                        ) {
                            Text(text = health.label, kind = CouiTextKind.GroupFooter, color = statusColor)
                        }
                    }
                }
            }
            Text(
                text = health?.detail?.lines()?.firstOrNull()
                    ?: listOfNotNull(
                        entry.version.takeIf { it.isNotBlank() }?.let { "v$it" },
                        entry.source.takeIf { it.isNotBlank() },
                    ).joinToString(" · ").ifBlank { "来源未知" },
                kind = CouiTextKind.GroupFooter,
                color = if (health is PluginHealth.Broken) statusColor.copy(alpha = 0.9f) else cs.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        // 不可用时给一个直接可点的修复入口，而不是让用户自己找设置
        if (health is PluginHealth.Broken) {
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .clickable { onFix() }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text(text = "修复", kind = CouiTextKind.GroupFooter, color = cs.accent)
            }
        }
        Box(
            Modifier
                .clip(RoundedCornerShape(50))
                .clickable { onUninstall() }
                .padding(horizontal = 12.dp, vertical = 6.dp),
        ) {
            Text(text = "卸载", kind = CouiTextKind.GroupFooter, color = CouiDestructive)
        }
    }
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
