package com.agyapp.client

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.itos.coui.button.Button
import com.itos.coui.button.CouiButtonColors
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.checkbox.Checkbox
import com.itos.coui.chip.Chip
import com.itos.coui.chip.CouiChipDefaults
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.Dialog
import com.itos.coui.icon.Icon
import com.itos.coui.icons.CouiIcons
import com.itos.coui.layout.Scaffold
import com.itos.coui.menu.CouiMenuItem
import com.itos.coui.menu.Menu
import com.itos.coui.menu.rememberCouiMenuAnchor
import com.itos.coui.scroll.rememberCouiOverscrollEffect
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.textfield.UnderlinedTextField
import com.itos.coui.theme.CouiTheme
import com.itos.coui.topappbar.TopAppBar
import com.itos.coui.topappbar.TopAppBarButton

@Composable
internal fun CardFavoritesScreen(
    onBack: () -> Unit,
    onOpenEntry: (FavEntry) -> Unit = {},
) {
    val cs = CouiTheme.colorScheme
    val ctx = LocalContext.current
    val overscroll = rememberCouiOverscrollEffect()
    val entries = remember(CardFavorites.version) { CardFavorites.loadEntries(ctx) }
    var query by remember { mutableStateOf("") }
    var filterType by remember { mutableStateOf("") }
    var manage by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var backupMenu by remember { mutableStateOf(false) }
    val backupAnchor = rememberCouiMenuAnchor(8.dp)
    val selected = remember { mutableStateListOf<String>() }

    fun copyText(text: String) {
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("card", text))
        Toast.makeText(ctx, "已复制内容", Toast.LENGTH_SHORT).show()
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) {
            val res = runCatching {
                ctx.contentResolver.openOutputStream(uri)?.use { o ->
                    o.write(CardFavorites.exportJson(ctx).toByteArray(Charsets.UTF_8))
                }
            }
            Toast.makeText(
                ctx,
                if (res.isSuccess) "已导出 ${entries.size} 条收藏" else "导出失败",
                Toast.LENGTH_SHORT,
            ).show()
        }
    }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            val text = runCatching {
                ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            }.getOrNull()
            if (text == null) {
                Toast.makeText(ctx, "读取文件失败", Toast.LENGTH_SHORT).show()
            } else {
                val n = CardFavorites.importJson(ctx, text)
                Toast.makeText(ctx, "已导入 $n 条收藏", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val filtered = remember(entries, query, filterType) {
        val q = query.trim().lowercase()
        entries.filter { e ->
            val hay = (e.title + " " + e.sessionTitle + " " + (e.card?.raw ?: e.mdText)).lowercase()
            val okQ = q.isEmpty() || hay.contains(q)
            val tp = e.card?.type ?: "md"
            val okT = filterType.isEmpty() || filterType == tp
            okQ && okT
        }
    }
    val typeCounts = remember(entries) {
        val map = LinkedHashMap<String, Int>()
        entries.forEach { e ->
            val tp = e.card?.type ?: "md"
            map[tp] = (map[tp] ?: 0) + 1
        }
        map
    }
    val typeOptions = remember(typeCounts) { listOf("") + typeCounts.keys.toList() }
    val allVisibleSelected = filtered.isNotEmpty() && filtered.all { selected.contains(it.key) }

    BackHandler(enabled = manage) {
        manage = false
        selected.clear()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                useCouiBlur = true,
                title = {
                    ScreenTitle(
                        text = if (manage && selected.isNotEmpty()) "已选 ${selected.size} 张" else "收藏卡片",
                    )
                },
                navigationIcon = {
                    CardTopAction(
                        onClick = {
                            if (manage) {
                                manage = false
                                selected.clear()
                            } else onBack()
                        },
                    ) {
                        Icon(
                            imageVector = CouiIcons.Outlined.Back,
                            contentDescription = "返回",
                            tint = Color.Unspecified,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                },
                actions = {
                    if (manage) {
                        CardTopAction(
                            onClick = {
                                if (allVisibleSelected) {
                                    filtered.forEach { selected.remove(it.key) }
                                } else {
                                    filtered.forEach { e ->
                                        if (!selected.contains(e.key)) selected.add(e.key)
                                    }
                                }
                            },
                        ) {
                            Text(
                                text = if (allVisibleSelected) "取消全选" else "全选",
                                kind = CouiTextKind.ItemValue,
                                color = cs.accent,
                            )
                        }
                        CardTopAction(
                            onClick = {
                                manage = false
                                selected.clear()
                            },
                        ) {
                            Text(
                                text = "完成",
                                kind = CouiTextKind.ItemValue,
                                color = cs.onSurface,
                            )
                        }
                    } else {
                        Box {
                            CardTopAction(onClick = { backupMenu = true }) {
                                Icon(
                                    imageVector = CouiIcons.Outlined.More,
                                    contentDescription = "更多操作",
                                    tint = Color.Unspecified,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            if (backupMenu) {
                                val menuItems = buildList {
                                    if (entries.isNotEmpty()) add(CouiMenuItem("manage", "管理收藏"))
                                    add(CouiMenuItem("export", "导出收藏（JSON）"))
                                    add(CouiMenuItem("import", "导入收藏（JSON）"))
                                }
                                Menu(
                                    expanded = true,
                                    onDismissRequest = { backupMenu = false },
                                    anchor = backupAnchor,
                                    items = menuItems,
                                    onItemClick = { clicked ->
                                        backupMenu = false
                                        when (clicked.value) {
                                            "manage" -> {
                                                manage = true
                                                selected.clear()
                                            }
                                            "export" -> exportLauncher.launch("card-favorites.json")
                                            "import" -> importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                                        }
                                    },
                                )
                            }
                        }
                    }
                },
            )
        },
    ) { pad ->
        Box(Modifier.fillMaxSize()) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                overscrollEffect = overscroll,
                contentPadding = PaddingValues(
                    top = pad.calculateTopPadding() + 4.dp,
                    bottom = pad.calculateBottomPadding() + 16.dp + if (manage && selected.isNotEmpty()) 68.dp else 0.dp,
                ),
            ) {
                item(key = "search") {
                    UnderlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = "搜索标题、内容或来源会话…",
                        clearable = query.isNotEmpty(),
                        maxLines = 1,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
                if (typeOptions.size > 1) {
                    item(key = "filters") {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            typeOptions.forEach { tp ->
                                val count = if (tp.isEmpty()) entries.size else (typeCounts[tp] ?: 0)
                                val label = when (tp) {
                                    "" -> "全部 $count"
                                    "md" -> "原生卡片 $count"
                                    else -> "${aiTypeLabel(tp)} $count"
                                }
                                val on = filterType == tp
                                Chip(
                                    onClick = { filterType = tp },
                                    colors = CouiChipDefaults.colors().copy(
                                        container = if (on) cs.accent.copy(alpha = 0.16f) else cs.surface,
                                        content = if (on) cs.accent else cs.onSurfaceVariant,
                                    ),
                                ) {
                                    Text(
                                        text = label,
                                        kind = CouiTextKind.Chip,
                                        color = if (on) cs.accent else cs.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
                if (entries.isEmpty()) {
                    item(key = "empty") {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .padding(top = 120.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "还没有收藏的卡片\n在对话卡片右上角点「收藏」就会出现在这里",
                                kind = CouiTextKind.ItemSummary,
                                color = cs.onSurfaceVariant,
                            )
                        }
                    }
                } else if (filtered.isEmpty()) {
                    item(key = "nomatch") {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .padding(top = 60.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "没有匹配的收藏",
                                kind = CouiTextKind.ItemSummary,
                                color = cs.onSurfaceVariant,
                            )
                        }
                    }
                } else {
                    itemsIndexed(filtered, key = { i, e -> "${e.key}#$i" }) { _, e ->
                        val isSel = selected.contains(e.key)
                        val toggleSelection = {
                            if (isSel) selected.remove(e.key) else selected.add(e.key)
                            Unit
                        }
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp)
                                .then(if (manage) Modifier.clickable(onClick = toggleSelection) else Modifier),
                        ) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(CircleShape)
                                    .clickable(enabled = manage || e.sessionId.isNotBlank()) {
                                        if (manage) toggleSelection()
                                        else onOpenEntry(e)
                                    }
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (manage) {
                                    Checkbox(
                                        checked = isSel,
                                        modifier = Modifier.padding(end = 8.dp),
                                    )
                                }
                                val host = e.sessionTitle.ifBlank { "来源会话" }
                                Text(
                                    text = "来自「$host」",
                                    kind = CouiTextKind.GroupFooter,
                                    color = cs.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                if (!manage && e.sessionId.isNotBlank()) {
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = "查看原对话",
                                        kind = CouiTextKind.GroupFooter,
                                        color = cs.accent,
                                    )
                                    Icon(
                                        imageVector = CouiIcons.Outlined.Next,
                                        contentDescription = null,
                                        tint = cs.accent,
                                        modifier = Modifier.size(13.dp),
                                    )
                                }
                            }
                            if (e.card != null) {
                                AiCardList(listOf(e.card), onCopy = { copyText(it) })
                            } else {
                                MarkdownBody(
                                    text = e.mdText,
                                    color = cs.onSurface,
                                    muted = cs.onSurfaceVariant,
                                    accent = cs.accent,
                                    onCopy = { copyText(it) },
                                )
                            }
                        }
                    }
                    item(key = "tail") { Spacer(Modifier.height(12.dp)) }
                }
            }
            if (manage && selected.isNotEmpty()) {
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(cs.background.copy(alpha = 0.96f))
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                ) {
                    Button(
                        style = CouiButtonStyle.Primary,
                        modifier = Modifier.fillMaxWidth(),
                        colors = CouiButtonColors(
                            CouiDestructive,
                            Color.White,
                            CouiDestructive.copy(alpha = 0.4f),
                            Color.White.copy(alpha = 0.7f),
                        ),
                        onClick = { confirmDelete = true },
                    ) {
                        Text(
                            text = "删除所选（${selected.size}）",
                            kind = CouiTextKind.Button,
                            color = Color.White,
                        )
                    }
                }
            }
        }
    }

    if (confirmDelete) {
        Dialog(
            onDismissRequest = { confirmDelete = false },
            title = "删除所选收藏",
            message = "确定删除选中的 ${selected.size} 张卡片吗？删除后无法恢复。",
            dismissAction = CouiDialogAction("取消", onClick = { confirmDelete = false }),
            confirmAction = dangerAction(text = "删除") {
                CardFavorites.deleteKeys(ctx, selected.toSet())
                selected.clear()
                manage = false
                confirmDelete = false
            },
        )
    }
}

@Composable
private fun CardTopAction(
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    if (Build.VERSION.SDK_INT >= 34) {
        TopAppBarButton(onClick = onClick) { content() }
    } else {
        Box(
            modifier = Modifier
                .padding(horizontal = 2.dp)
                .clip(CircleShape)
                .clickable(onClick = onClick)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) { content() }
    }
}
