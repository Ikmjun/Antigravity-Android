package com.agyapp.client

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.itos.coui.icons.CouiIcons
import com.itos.coui.layout.Item
import com.itos.coui.scroll.rememberCouiOverscrollEffect
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.textfield.UnderlinedTextField
import com.itos.coui.theme.CouiTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 插件市场：像电脑端那样，看到列表点一下就装。
 *
 * 列表来自运行时缓存在本机的两个 marketplace.json（官方 28 + 合作方 91）。
 * 安装走 PluginMarket.install：下载 → 校 sha256 → 解压 → plugin install 目录。
 */
@Composable
internal fun PluginMarketPanel(s: AgySession, pad: PaddingValues = PaddingValues(vertical = 8.dp)) {
    val cs = CouiTheme.colorScheme
    val scope = rememberCoroutineScope()
    var catalog by remember { mutableStateOf<List<MarketplacePlugin>>(emptyList()) }
    var installed by remember { mutableStateOf<Set<String>>(emptySet()) }
    var query by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var installing by remember { mutableStateOf<String?>(null) }
    var stage by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    val post: (() -> Unit) -> Unit = remember { { block -> s.main.post { runCatching(block) } } }

    fun reloadInstalled() {
        scope.launch {
            val got = withContext(Dispatchers.IO) {
                runCatching {
                    s.pluginList().mapNotNull { line ->
                        line.trim().substringAfter("- ", "").substringBefore(" ").takeIf { it.isNotBlank() }
                    }.toSet()
                }.getOrDefault(emptySet())
            }
            post { installed = got }
        }
    }

    LaunchedEffect(Unit) {
        val loaded = withContext(Dispatchers.IO) {
            runCatching { PluginMarket.load() }.getOrDefault(emptyList())
        }
        post {
            catalog = loaded
            loading = false
        }
        reloadInstalled()
    }

    val filtered = remember(catalog, query) {
        val q = query.trim()
        if (q.isEmpty()) catalog
        else catalog.filter {
            it.displayName.contains(q, true) || it.name.contains(q, true) ||
                it.description.contains(q, true)
        }
    }
    val official = filtered.filter { it.marketplace == "官方" }
    val partners = filtered.filter { it.marketplace == "合作方" }

    LazyColumn(
        modifier = Modifier.fillMaxWidth(),
        overscrollEffect = rememberCouiOverscrollEffect(),
        contentPadding = PaddingValues(
            top = pad.calculateTopPadding() + 4.dp,
            bottom = pad.calculateBottomPadding() + 28.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        item {
            Column(Modifier.padding(horizontal = 16.dp)) {
                Text(
                    text = "插件市场 · ${catalog.size} 个可安装",
                    kind = CouiTextKind.GroupTitle,
                    color = cs.onSurface,
                )
                Spacer(Modifier.height(6.dp))
                UnderlinedTextField(
                    modifier = Modifier.fillMaxWidth(),
                    value = query,
                    onValueChange = { query = it },
                    placeholder = "搜索插件（名字或功能）",
                    clearable = query.isNotEmpty(),
                )
                if (message != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = message!!,
                        kind = CouiTextKind.GroupFooter,
                        color = if (message!!.startsWith("安装成功")) cs.accent else CouiDestructive,
                    )
                }
                if (installing != null) {
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 1.6.dp,
                            color = cs.accent,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "$stage ${installing!!}",
                            kind = CouiTextKind.GroupFooter,
                            color = cs.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
        }

        if (loading) {
            item {
                Text(
                    text = "正在读取本地市场缓存…",
                    kind = CouiTextKind.ItemSummary,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }
        } else if (catalog.isEmpty()) {
            item {
                Text(
                    text = "没找到市场缓存。运行时需要先联网拉一次插件目录。",
                    kind = CouiTextKind.ItemSummary,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }
        }

        if (official.isNotEmpty()) {
            item {
                Text(
                    text = "官方 · ${official.size}",
                    kind = CouiTextKind.GroupTitle,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp),
                )
            }
            items(official, key = { it.id }) { p ->
                PluginRow(
                    plugin = p,
                    isInstalled = installed.contains(p.name),
                    isInstalling = installing == p.id,
                    onInstall = {
                        installing = p.id
                        stage = "准备中…"
                        message = null
                        scope.launch {
                            val result = PluginMarket.install(s, p) { st -> post { stage = st } }
                            post {
                                installing = null
                                stage = ""
                                message = result
                            }
                            reloadInstalled()
                        }
                    },
                )
            }
        }

        if (partners.isNotEmpty()) {
            item {
                Text(
                    text = "合作方 · ${partners.size}",
                    kind = CouiTextKind.GroupTitle,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(start = 16.dp, top = 14.dp, bottom = 4.dp),
                )
            }
            items(partners, key = { it.id }) { p ->
                PluginRow(
                    plugin = p,
                    isInstalled = installed.contains(p.name),
                    isInstalling = installing == p.id,
                    onInstall = {
                        installing = p.id
                        stage = "准备中…"
                        message = null
                        scope.launch {
                            val result = PluginMarket.install(s, p) { st -> post { stage = st } }
                            post {
                                installing = null
                                stage = ""
                                message = result
                            }
                            reloadInstalled()
                        }
                    },
                )
            }
        }
    }
}

@Composable
private fun PluginRow(
    plugin: MarketplacePlugin,
    isInstalled: Boolean,
    isInstalling: Boolean,
    onInstall: () -> Unit,
) {
    val cs = CouiTheme.colorScheme
    Item(
        title = {
            Text(
                text = plugin.displayName,
                kind = CouiTextKind.ItemTitle,
                color = cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        summary = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = plugin.description.ifBlank { "（无描述）" },
                    kind = CouiTextKind.ItemSummary,
                    color = cs.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = buildString {
                        append(plugin.marketplace)
                        if (plugin.version.isNotBlank()) append(" · v${plugin.version}")
                        if (plugin.author.isNotBlank()) append(" · ${plugin.author}")
                    },
                    kind = CouiTextKind.GroupFooter,
                    color = cs.onSurfaceVariant.copy(alpha = 0.75f),
                )
            }
        },
        trailing = {
            when {
                isInstalling -> Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 1.6.dp,
                        color = cs.accent,
                    )
                }
                isInstalled -> Text(
                    text = "已安装",
                    kind = CouiTextKind.ItemValue,
                    color = cs.accent.copy(alpha = 0.8f),
                )
                else -> Box(Modifier.padding(start = 6.dp)) {
                    com.itos.coui.button.Button(
                        text = "安装",
                        style = com.itos.coui.button.CouiButtonStyle.Primary,
                        onClick = onInstall,
                    )
                }
            }
        },
        onClick = null,
    )
}
