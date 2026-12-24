package com.agyapp.client

import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import com.itos.coui.icon.Icon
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itos.coui.button.Button
import com.itos.coui.chip.Chip
import com.itos.coui.chip.CouiChipDefaults
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.icons.CouiIcons
import com.itos.coui.layout.Scaffold
import com.itos.coui.shape.CouiShape
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme
import com.itos.coui.topappbar.TopAppBar
import com.itos.coui.topappbar.TopAppBarButton
import com.itos.coui.button.CouiButtonColors
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.Dialog
import com.itos.coui.menu.CouiMenuItem
import com.itos.coui.menu.Menu

@Composable
internal fun CardFavoritesScreen(onBack: () -> Unit, onOpenSession: (String) -> Unit = {}) {
    val cs = CouiTheme.colorScheme
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val entries = remember(CardFavorites.version) { CardFavorites.loadEntries(ctx) }
    var query by remember { mutableStateOf("") }
    var filterType by remember { mutableStateOf("") }
    var manage by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var backupMenu by remember { mutableStateOf(false) }
    val selected = remember { mutableStateListOf<String>() }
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
                Toast.makeText(ctx, "导入 $n 条", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val filtered = remember(entries, query, filterType) {
        val q = query.trim().lowercase()
        entries.filter { e ->
            val hay = (e.title + " " + (e.card?.raw ?: e.mdText)).lowercase()
            val okQ = q.isEmpty() || hay.contains(q)
            val tp = e.card?.type ?: "md"
            val okT = filterType.isEmpty() || filterType == tp
            okQ && okT
        }
    }
    val typeOptions = remember(entries) {
        val set = LinkedHashSet<String>()
        entries.forEach { e -> set.add(e.card?.type ?: "md") }
        listOf("") + set.toList()
    }

    BackHandler { if (manage) manage = false else onBack() }

    Scaffold(
        topBar = {
            TopAppBar(
                useCouiBlur = true,
                title = { ScreenTitle(text = "收藏卡片") },
                navigationIcon = {
                    if (Build.VERSION.SDK_INT >= 34) {
                        TopAppBarButton(onClick = { if (manage) manage = false else onBack() }) {
                            Icon(
                                imageVector = CouiIcons.Outlined.Back,
                                contentDescription = "返回",
                                tint = Color.Unspecified,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .clickable { if (manage) manage = false else onBack() },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = CouiIcons.Outlined.Back,
                                contentDescription = "返回",
                                tint = Color.Unspecified,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                },
                actions = {
                    Box {
                        if (Build.VERSION.SDK_INT >= 34) {
                            TopAppBarButton(onClick = { backupMenu = true }) {
                                androidx.compose.material3.Text(
                                    text = "备份",
                                    color = CouiTheme.colorScheme.onSurface,
                                    fontSize = 14.sp,
                                )
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .padding(end = 4.dp)
                                    .clip(CircleShape)
                                    .clickable { backupMenu = true }
                                    .padding(8.dp),
                            ) {
                                androidx.compose.material3.Text(
                                    text = "备份",
                                    color = CouiTheme.colorScheme.onSurface,
                                    fontSize = 14.sp,
                                )
                            }
                        }
                        if (backupMenu) {
                            Menu(
                                expanded = true,
                                onDismissRequest = { backupMenu = false },
                                items = listOf(
                                    CouiMenuItem("export", "导出收藏"),
                                    CouiMenuItem("import", "导入收藏"),
                                ),
                                onItemClick = { clicked ->
                                    backupMenu = false
                                    when (clicked.value) {
                                        "export" -> exportLauncher.launch("card-favorites.json")
                                        "import" -> importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                                    }
                                },
                            )
                        }
                    }
                    if (entries.isNotEmpty()) {
                        if (Build.VERSION.SDK_INT >= 34) {
                            TopAppBarButton(onClick = {
                                manage = !manage
                                if (!manage) selected.clear()
                            }) {
                                androidx.compose.material3.Text(
                                    text = if (manage) "完成" else "管理",
                                    color = CouiTheme.colorScheme.onSurface,
                                    fontSize = 14.sp,
                                )
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .padding(end = 8.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        manage = !manage
                                        if (!manage) selected.clear()
                                    }
                                    .padding(8.dp),
                            ) {
                                androidx.compose.material3.Text(
                                    text = if (manage) "完成" else "管理",
                                    color = CouiTheme.colorScheme.onSurface,
                                    fontSize = 14.sp,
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
                contentPadding = PaddingValues(
                    top = pad.calculateTopPadding() + 4.dp,
                    bottom = pad.calculateBottomPadding() + 12.dp + if (manage && selected.isNotEmpty()) 56.dp else 0.dp,
                ),
            ) {
                item(key = "search") {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                            .clip(CouiShape(12.dp, 3f))
                            .background(cs.surface)
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                    ) {
                        if (query.isEmpty()) {
                            Text(text = "搜索收藏", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant)
                        }
                        BasicTextField(
                            value = query,
                            onValueChange = { query = it },
                            singleLine = true,
                            textStyle = TextStyle(fontSize = 14.sp, color = cs.onSurface),
                            cursorBrush = SolidColor(cs.accent),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
                if (typeOptions.size > 1) {
                    item(key = "filters") {
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            typeOptions.forEach { tp ->
                                val label = when (tp) { "" -> "全部"; "md" -> "原生卡片"; else -> aiTypeLabel(tp) }
                                val on = filterType == tp
                                Chip(
                                    onClick = { filterType = tp },
                                    colors = CouiChipDefaults.colors().copy(
                                        container = if (on) cs.accent.copy(alpha = 0.14f) else cs.surface,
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
                        Box(Modifier.fillMaxWidth().padding(top = 120.dp), contentAlignment = Alignment.Center) {
                            Text(
                                text = "还没有收藏的卡片\n在卡片右上角点「收藏」就会出现在这里",
                                kind = CouiTextKind.ItemSummary,
                                color = cs.onSurfaceVariant,
                            )
                        }
                    }
                } else if (filtered.isEmpty()) {
                    item(key = "nomatch") {
                        Box(Modifier.fillMaxWidth().padding(top = 60.dp), contentAlignment = Alignment.Center) {
                            Text(text = "没有匹配的收藏", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant)
                        }
                    }
                } else {
                    itemsIndexed(filtered, key = { i, e -> "${e.key}#$i" }) { _, e ->
                        val isSel = selected.contains(e.key)
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp)
                                .then(
                                    if (manage) Modifier.clickable {
                                        if (isSel) selected.remove(e.key) else selected.add(e.key)
                                    } else Modifier,
                                ),
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (manage) {
                                    Box(
                                        Modifier
                                            .padding(end = 8.dp)
                                            .size(18.dp)
                                            .clip(CircleShape)
                                            .background(if (isSel) cs.accent else cs.onSurfaceVariant.copy(alpha = 0.25f)),
                                    )
                                }
                                val host = e.sessionTitle.ifBlank { "来源会话" }
                                Text(
                                    text = "来自「$host」",
                                    kind = CouiTextKind.GroupFooter,
                                    color = cs.onSurfaceVariant,
                                    modifier = Modifier
                                        .weight(1f)
                                        .then(
                                            if (e.sessionId.isNotBlank()) Modifier.clickable { onOpenSession(e.sessionId) } else Modifier,
                                        ),
                                )
                            }
                            if (e.card != null) {
                                AiCardList(listOf(e.card), onCopy = { clipboard.setText(AnnotatedString(it)) })
                            } else {
                                MarkdownBody(
                                    text = e.mdText,
                                    color = cs.onSurface,
                                    muted = cs.onSurfaceVariant,
                                    accent = cs.accent,
                                    onCopy = { clipboard.setText(AnnotatedString(it)) },
                                )
                            }
                        }
                    }
                    item(key = "tail") { Spacer(Modifier.height(12.dp)) }
                }
            }
            if (manage && selected.isNotEmpty()) {
                Row(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .background(cs.background)
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Button(
                        text = "删除所选（${selected.size}）",
                        style = CouiButtonStyle.Primary,
                        colors = CouiButtonColors(
                            Color.Transparent,
                            CouiDestructive,
                            Color.Transparent,
                            CouiDestructive.copy(alpha = 0.4f),
                        ),
                        onClick = { confirmDelete = true },
                    )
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
