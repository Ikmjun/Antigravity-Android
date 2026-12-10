package com.agyapp.client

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
import com.itos.coui.backdrop.couiBackdrop
import com.itos.coui.backdrop.rememberCouiBackdrop
import com.itos.coui.chip.ChipTabRow
import com.itos.coui.chip.CouiChipTabItem
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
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
    val backdrop = rememberCouiBackdrop()
    var loading by remember { mutableStateOf(true) }
    var installing by remember { mutableStateOf<String?>(null) }
    var stage by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }

    // SVG 图标要单独的解码器，否则 77 个 SVG logo 全是空白
    val imageLoader = remember(ctx) {
        ImageLoader.Builder(ctx)
            .components { add(SvgDecoder.Factory()) }
            .crossfade(true)
            .build()
    }

    fun reloadInstalled() {
        scope.launch {
            val got = withContext(Dispatchers.IO) {
                runCatching { parsePluginLines(s.pluginList()) }.getOrDefault(emptyList())
            }
            post { installed = got.associateBy { it.name } }
        }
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

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        overscrollEffect = rememberCouiOverscrollEffect(),
        contentPadding = PaddingValues(
            top = pad.calculateTopPadding() + 4.dp,
            bottom = pad.calculateBottomPadding() + 28.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(0.dp),
    ) {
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

        // ── 分类横向滑块（COUI ChipTabRow）──
        if (tab == 0 && categories.size > 1) {
            item {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .couiBackdrop(backdrop),
                ) {
                    if (android.os.Build.VERSION.SDK_INT >= 34) {
                        ChipTabRow(
                            modifier = Modifier.fillMaxWidth().align(Alignment.Center),
                            items = categories.map { CouiChipTabItem(it, it) },
                            selectedKey = selectedCategory,
                            onSelectedKeyChange = { selectedCategory = it as String },
                            backdrop = backdrop,
                            itemSpacing = 8.dp,
                        )
                    } else {
                        // API 34 以下退回可横滚的自绘胶囊
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            categories.forEach { cat ->
                                val on = cat == selectedCategory
                                Box(
                                    Modifier
                                        .clip(RoundedCornerShape(50))
                                        .background(if (on) cs.accent else cs.onSurface.copy(alpha = 0.07f))
                                        .clickable { selectedCategory = cat }
                                        .padding(horizontal = 14.dp, vertical = 7.dp),
                                ) {
                                    Text(
                                        text = cat,
                                        kind = CouiTextKind.GroupFooter,
                                        color = if (on) Color.White else cs.onSurfaceVariant,
                                    )
                                }
                            }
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
                    CircularProgressIndicator(Modifier.size(13.dp), strokeWidth = 1.5.dp, color = cs.accent)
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
                                    onAdd = { startInstall(p) },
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
            if (installed.isEmpty()) {
                item {
                    Text(
                        text = "还没有安装任何插件。切到「市场」挑一个试试。",
                        kind = CouiTextKind.ItemSummary,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp),
                    )
                }
            } else {
                items(installed.values.toList(), key = { "inst_" + it.name }) { entry ->
                    InstalledRow(
                        entry = entry,
                        onToggle = {
                            scope.launch {
                                val action = "disable"
                                withContext(Dispatchers.IO) { s.pluginAction(action, entry.name) }
                                reloadInstalled()
                            }
                        },
                        onUninstall = {
                            scope.launch {
                                withContext(Dispatchers.IO) { s.pluginAction("uninstall", entry.name) }
                                reloadInstalled()
                            }
                        },
                    )
                }
            }
        }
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
            .clip(RoundedCornerShape(20.dp))
            .background(
                Brush.linearGradient(
                    listOf(
                        Color(0xFF1B2A4A),
                        Color(0xFF243B63),
                        Color(0xFF1A2340),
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
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.White.copy(alpha = 0.10f)),
                    )
                }
                Box(
                    Modifier
                        .size(46.dp)
                        .align(Alignment.Center)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color.White.copy(alpha = 0.14f))
                        .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(12.dp)),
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
                            .background(if (isInstalled) Color.White.copy(alpha = 0.12f) else Color(0xFF4C8DFF))
                            .clickable(enabled = !isInstalled && !isInstalling) { onAdd() }
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (isInstalling) {
                                CircularProgressIndicator(
                                    Modifier.size(11.dp),
                                    strokeWidth = 1.4.dp,
                                    color = Color.White,
                                )
                                Spacer(Modifier.width(6.dp))
                            } else if (!isInstalled) {
                                androidx.compose.material3.Icon(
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
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = !isInstalled && !isInstalling) { onAdd() }
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(10.dp))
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
            isInstalling -> CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 1.4.dp, color = cs.accent)
            isInstalled -> Text(
                text = "已装",
                kind = CouiTextKind.GroupFooter,
                color = cs.accent.copy(alpha = 0.85f),
            )
            else -> androidx.compose.material3.Icon(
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

/** 已安装列表的一行 */
@Composable
private fun InstalledRow(entry: PluginEntry, onToggle: () -> Unit, onUninstall: () -> Unit) {
    val cs = CouiTheme.colorScheme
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
                .clip(RoundedCornerShape(10.dp))
                .background(cs.onSurface.copy(alpha = 0.05f)),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(text = entry.displayName, kind = CouiTextKind.ItemTitle, color = cs.onSurface)
            Text(
                text = listOfNotNull(
                    entry.version.takeIf { it.isNotBlank() }?.let { "v$it" },
                    entry.source.takeIf { it.isNotBlank() },
                    entry.description.takeIf { it.isNotBlank() },
                ).joinToString(" · ").ifBlank { "来源未知" },
                kind = CouiTextKind.GroupFooter,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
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
