package com.agyapp.client

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import com.itos.coui.swipereveal.CouiSwipeRevealDefaults
import kotlinx.coroutines.launch
import androidx.compose.ui.unit.dp
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import com.itos.coui.backdrop.rememberCouiBackdrop
import com.itos.coui.button.Button
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.dialog.CouiSingleChoiceItem
import com.itos.coui.dialog.SingleChoiceDialog
import com.itos.coui.icons.CouiIcons
import com.itos.coui.layout.Divider
import com.itos.coui.layout.Group
import com.itos.coui.menu.CouiMenuItem
import com.itos.coui.menu.Menu
import com.itos.coui.menu.ProvideCouiMenuBackdrop
import com.itos.coui.scroll.rememberCouiOverscrollEffect
import com.itos.coui.search.SearchBar
import com.itos.coui.search.rememberCouiSearchBarState
import com.itos.coui.shape.CouiShape
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme
import java.util.Calendar

/**
 * 左侧抽屉：搜索 + 会话历史（操作菜单：置顶/归档/改名/分支/删除）+ 新建 + 设置。
 * 遮罩层由外部容器（ChatScreen）独立渲染与动画，本组件仅渲染抽屉面板本身。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DrawerContent(
    s: AgySession,
    onPick: (Session) -> Unit,
    onDelete: (Session) -> Unit,
    onRename: (Session) -> Unit,
    onFork: (Session) -> Unit,
    onNew: () -> Unit,
    onSettings: () -> Unit,
    onClose: () -> Unit,
) {
    val cs = CouiTheme.colorScheme
    val ctx = LocalContext.current
    val savedAccounts = remember(s.accounts, s.activeAccountId) { AccountVault.load(ctx) }
    val activeAccount = remember(savedAccounts, s.activeAccountId) {
        savedAccounts.firstOrNull { it.id == s.activeAccountId } ?: savedAccounts.firstOrNull()
    }
    var query by remember { mutableStateOf("") }
    var searchExpanded by remember { mutableStateOf(false) }
    val searchBarState = rememberCouiSearchBarState(searchExpanded)
    val searchBackdrop = rememberCouiBackdrop()
    var showArchived by remember { mutableStateOf(false) }
    var showAccountPicker by remember { mutableStateOf(false) }
    var menuSessionId by remember { mutableStateOf<String?>(null) }
    // 侧滑露出快捷操作：同一时间只允许一项打开
    var revealedId by remember { mutableStateOf<String?>(null) }
    val revealScope = rememberCoroutineScope()
    val revealPx = with(LocalDensity.current) { 168.dp.toPx() }
    val shown = s.sessions
        .filter { showArchived || !it.archived }
        .filter {
            query.isBlank() ||
                it.title.contains(query, true) ||
                it.turns.any { t -> t.text.contains(query, true) }
        }
    val grouped = remember(shown) { groupSessionsByTime(shown) }

    ProvideCouiMenuBackdrop(searchBackdrop) {
    Box(
        Modifier
            .fillMaxSize()
            .clip(CouiShape(24.dp, 3f)),
    ) {
        Box(
            Modifier
                .matchParentSize()
                .background(cs.surface),
        )
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            Button(
                text = "新对话",
                style = CouiButtonStyle.Primary,
                onClick = onNew,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp)
                    .height(44.dp),
            )

            SearchBar(
                state = searchBarState,
                query = query,
                onQueryChange = { query = it },
                onExpandedChange = { expanded ->
                    searchExpanded = expanded
                    if (!expanded) query = ""
                },
                placeholder = "搜索会话",
                cancelText = "取消",
                clearDescription = "清空搜索",
                backdrop = searchBackdrop,
            )

            Spacer(Modifier.height(6.dp))
            val archivedCount = s.sessions.count { it.archived }

            if (shown.isEmpty()) {
                Text(
                    text = if (query.isBlank()) "还没有会话" else "没有匹配的会话",
                    kind = CouiTextKind.GroupFooter,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                )
            } else {
                val overscroll = rememberCouiOverscrollEffect()
                LazyColumn(
                    Modifier.weight(1f),
                    overscrollEffect = overscroll,
                    contentPadding = PaddingValues(bottom = 8.dp),
                ) {
                    grouped.forEach { (groupTitle, groupItems) ->
                        item(key = "group_$groupTitle") {
                            Group(title = groupTitle) {
                                groupItems.forEachIndexed { idx, item ->
                                    if (idx > 0) {
                                        Box(
                                            Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 16.dp)
                                                .height(0.33.dp)
                                                .background(cs.outlineVariant.copy(alpha = 0.5f)),
                                        )
                                    }
                                    val active = item.id == s.currentId
                                    val busy = s.runningSessions.contains(item.id)
                                    val revealed = revealedId == item.id
                                    val swipeOffset = remember(item.id) { Animatable(0f) }
                                    LaunchedEffect(revealed) {
                                        swipeOffset.animateTo(
                                            targetValue = if (revealed) -revealPx else 0f,
                                            animationSpec = CouiSwipeRevealDefaults.itemSettleSpec,
                                        )
                                    }
                                    Box(Modifier.fillMaxWidth()) {
                                        if (revealed) {
                                            Row(
                                                Modifier
                                                    .matchParentSize()
                                                    .padding(end = 6.dp),
                                                horizontalArrangement = Arrangement.End,
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                SwipeAction(if (item.pinned) "取消置顶" else "置顶") {
                                                    s.togglePinSession(item.id)
                                                    revealedId = null
                                                }
                                                SwipeAction(if (item.archived) "取消归档" else "归档") {
                                                    s.toggleArchiveSession(item.id)
                                                    revealedId = null
                                                }
                                                SwipeAction("删除", destructive = true) {
                                                    revealedId = null
                                                    onDelete(item)
                                                }
                                            }
                                        }
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 56.dp)
                                            .graphicsLayer { translationX = swipeOffset.value }
                                            .background(if (active) cs.accent.copy(alpha = 0.12f) else Color.Transparent)
                                            .pointerInput(item.id) {
                                                detectHorizontalDragGestures(
                                                    onHorizontalDrag = { change, drag ->
                                                        change.consume()
                                                        revealScope.launch {
                                                            swipeOffset.snapTo(
                                                                (swipeOffset.value + drag).coerceIn(-revealPx, 0f),
                                                            )
                                                        }
                                                    },
                                                    onDragEnd = {
                                                        revealedId =
                                                            if (swipeOffset.value < -revealPx * 0.45f) item.id else null
                                                    },
                                                    onDragCancel = { revealedId = null },
                                                )
                                            }
                                            .combinedClickable(
                                                onClick = {
                                                    if (revealedId != null) revealedId = null else onPick(item)
                                                },
                                                onLongClick = { menuSessionId = item.id },
                                            )
                                            .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        val prefix = buildString {
                                            if (item.pinned) append("📌 ")
                                            if (item.archived) append("归档 · ")
                                        }
                                        val subText = if (busy) {
                                            "运行中"
                                        } else {
                                            val n = item.turns.size
                                            if (n > 0) "$n 条消息" else ""
                                        }
                                        // 标题独占整行宽度、副标题下移一行：原来「n 条消息」和 ⋮ 挤在同一行，
                                        // 标题只剩一百多 dp，会话名几乎全被省略号截断。
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                text = prefix + item.title.ifBlank { "（无标题）" },
                                                kind = CouiTextKind.ItemTitle,
                                                color = if (active) cs.accent else cs.onSurface,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.fillMaxWidth(),
                                            )
                                            if (subText.isNotEmpty()) {
                                                Text(
                                                    text = subText,
                                                    kind = CouiTextKind.GroupFooter,
                                                    color = if (busy) cs.accent else cs.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.fillMaxWidth(),
                                                )
                                            }
                                        }
                                        Box(
                                            modifier = Modifier
                                                .size(44.dp)
                                                .clip(CouiShape(12.dp, 3f))
                                                .clickable { menuSessionId = item.id },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                imageVector = CouiIcons.Outlined.More,
                                                contentDescription = "更多操作",
                                                tint = if (active) cs.accent else cs.onSurfaceVariant,
                                                modifier = Modifier.size(20.dp),
                                            )
                                            if (menuSessionId == item.id) {
                                                val menuItems = remember(item.id, item.pinned, item.archived, busy) {
                                                    buildList {
                                                        add(CouiMenuItem("pin", if (item.pinned) "取消置顶" else "置顶"))
                                                        add(CouiMenuItem("archive", if (item.archived) "取消归档" else "归档"))
                                                        if (!busy) add(CouiMenuItem("rename", "改名"))
                                                        add(CouiMenuItem("fork", "分支"))
                                                        add(CouiMenuItem("export_md", "导出为 Markdown (.md)", dividerBefore = true))
                                                        add(CouiMenuItem("export_txt", "导出为纯文本 (.txt)"))
                                                        add(CouiMenuItem("delete", "删除", dividerBefore = true))
                                                    }
                                                }
                                                Menu(
                                                    expanded = true,
                                                    onDismissRequest = { if (menuSessionId == item.id) menuSessionId = null },
                                                    items = menuItems,
                                                onItemClick = { clicked ->
                                                    menuSessionId = null
                                                    when (clicked.value) {
                                                        "pin" -> s.togglePinSession(item.id)
                                                        "archive" -> s.toggleArchiveSession(item.id)
                                                        "rename" -> onRename(item)
                                                        "fork" -> onFork(item)
                                                        "export_md" -> {
                                                            val res = exportSessionToFile(ctx, item, asMarkdown = true)
                                                            Toast.makeText(
                                                                ctx,
                                                                res.fold(
                                                                    onSuccess = { "已导出到 ${it.name}" },
                                                                    onFailure = { "导出失败: ${it.message}" },
                                                                ),
                                                                Toast.LENGTH_SHORT,
                                                            ).show()
                                                        }
                                                        "export_txt" -> {
                                                            val res = exportSessionToFile(ctx, item, asMarkdown = false)
                                                            Toast.makeText(
                                                                ctx,
                                                                res.fold(
                                                                    onSuccess = { "已导出到 ${it.name}" },
                                                                    onFailure = { "导出失败: ${it.message}" },
                                                                ),
                                                                Toast.LENGTH_SHORT,
                                                            ).show()
                                                        }
                                                        "delete" -> onDelete(item)
                                                    }
                                                },
                                            )
                                            }
                                        }
                                    }
                                    }
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                        }
                    }
                    if (archivedCount > 0) {
                        item(key = "archived_entry") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { showArchived = !showArchived }
                                    .padding(horizontal = 20.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = if (showArchived) "收起已归档 $archivedCount" else "已归档 $archivedCount",
                                    kind = CouiTextKind.ItemSummary,
                                    color = cs.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                )
                                Icon(
                                    imageVector = CouiIcons.Outlined.Next,
                                    contentDescription = null,
                                    tint = Color.Unspecified,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
            }

            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .height(0.33.dp)
                    .background(cs.outlineVariant.copy(alpha = 0.5f)),
            )
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (activeAccount != null) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(CouiShape(14.dp, 3f))
                            .clickable { showAccountPicker = true }
                            .padding(vertical = 6.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AccountAvatar(account = activeAccount, size = 40.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = activeAccount.displayName.ifBlank { activeAccount.email.substringBefore("@").ifBlank { "已登录账号" } },
                                kind = CouiTextKind.ItemTitle,
                                color = cs.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (activeAccount.email.isNotBlank()) {
                                Text(
                                    text = activeAccount.email,
                                    kind = CouiTextKind.ItemSummary,
                                    color = cs.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CouiShape(12.dp, 3f))
                            .clickable { onSettings() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = CouiIcons.Outlined.Setting,
                            contentDescription = "设置",
                            tint = Color.Unspecified,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(CouiShape(14.dp, 3f))
                            .clickable { onSettings() }
                            .padding(vertical = 10.dp, horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = CouiIcons.Outlined.Setting,
                            contentDescription = "设置",
                            tint = Color.Unspecified,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(text = "设置", kind = CouiTextKind.ItemTitle, color = cs.onSurface)
                    }
                }
            }
            if (showAccountPicker && savedAccounts.isNotEmpty()) {
                SingleChoiceDialog(
                    visible = true,
                    title = "切换账号",
                    items = savedAccounts.map { acc ->
                        CouiSingleChoiceItem(
                            value = acc.id,
                            text = acc.displayName.ifBlank { acc.email.ifBlank { acc.id } },
                        )
                    },
                    selectedValue = activeAccount?.id ?: "",
                    onItemSelected = { id ->
                        showAccountPicker = false
                        s.switchAccount(id)
                    },
                    onDismissRequest = { showAccountPicker = false },
                )
            }
        }
    }
    }
}

private fun groupSessionsByTime(sessions: List<Session>): List<Pair<String, List<Session>>> {
    if (sessions.isEmpty()) return emptyList()
    val cal = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    val todayStart = cal.timeInMillis
    val yesterdayStart = todayStart - 86_400_000L

    val pinned = mutableListOf<Session>()
    val today = mutableListOf<Session>()
    val yesterday = mutableListOf<Session>()
    val earlier = mutableListOf<Session>()

    val sorted = sessions.sortedByDescending { if (it.updatedAt > 0L) it.updatedAt else it.createdAt }
    for (item in sorted) {
        val ts = if (item.updatedAt > 0L) item.updatedAt else item.createdAt
        when {
            item.pinned -> pinned += item
            ts >= todayStart -> today += item
            ts >= yesterdayStart -> yesterday += item
            else -> earlier += item
        }
    }
    return buildList {
        if (pinned.isNotEmpty()) add("置顶" to pinned)
        if (today.isNotEmpty()) add("今天" to today)
        if (yesterday.isNotEmpty()) add("昨天" to yesterday)
        if (earlier.isNotEmpty()) add("更早" to earlier)
    }
}

private fun turnCount(session: Session): String = session.turns.size.toString() + " 条消息"

/** 会话项侧滑露出的快捷按钮。 */
@Composable
private fun SwipeAction(
    label: String,
    destructive: Boolean = false,
    onClick: () -> Unit,
) {
    val cs = CouiTheme.colorScheme
    val bg = if (destructive) CouiDestructive.copy(alpha = 0.16f) else cs.onSurface.copy(alpha = 0.06f)
    val fg = if (destructive) CouiDestructive else cs.onSurfaceVariant
    Box(
        modifier = Modifier
            .padding(start = 6.dp)
            .size(width = 52.dp, height = 44.dp)
            .clip(CouiShape(12.dp, 3f))
            .background(bg)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = label, kind = CouiTextKind.GroupFooter, color = fg, maxLines = 1)
    }
}
