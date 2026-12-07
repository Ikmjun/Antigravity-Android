package com.agyapp.client

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.dp
import com.itos.coui.backdrop.couiBackdrop
import com.itos.coui.backdrop.rememberCouiBackdrop
import com.itos.coui.button.Button
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.Dialog
import com.itos.coui.icons.CouiIcons
import com.itos.coui.layout.Divider
import com.itos.coui.scroll.rememberCouiOverscrollEffect
import com.itos.coui.search.SearchBar
import com.itos.coui.search.rememberCouiSearchBarState
import com.itos.coui.shape.CouiShape
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme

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
    val errorColor = MaterialTheme.colorScheme.error
    var query by remember { mutableStateOf("") }
    var searchExpanded by remember { mutableStateOf(false) }
    val searchBarState = rememberCouiSearchBarState(searchExpanded)
    val searchBackdrop = rememberCouiBackdrop()
    var showArchived by remember { mutableStateOf(false) }
    var menuSession by remember { mutableStateOf<Session?>(null) }
    val shown = s.sessions
        .filter { showArchived || !it.archived }
        .filter {
            query.isBlank() ||
                it.title.contains(query, true) ||
                it.turns.any { t -> t.text.contains(query, true) }
        }
        .sortedByDescending { it.pinned }

    Box(
        Modifier
            .fillMaxSize()
            .clip(CouiShape(24.dp, 3f)),
    ) {
        Box(
            Modifier
                .matchParentSize()
                .couiBackdrop(searchBackdrop)
                .background(cs.background),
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
                    .padding(horizontal = 16.dp, vertical = 10.dp),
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
            if (archivedCount > 0) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = if (showArchived) "隐藏已归档 ($archivedCount)" else "显示已归档 ($archivedCount)",
                        kind = CouiTextKind.GroupFooter,
                        color = cs.accent,
                        modifier = Modifier.clickable { showArchived = !showArchived },
                    )
                }
            }

            if (shown.isEmpty()) {
                Text(
                    text = if (query.isBlank()) "还没有会话" else "没有匹配的会话",
                    kind = CouiTextKind.GroupFooter,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                )
            } else {
                val overscroll = rememberCouiOverscrollEffect()
                LazyColumn(Modifier.weight(1f), overscrollEffect = overscroll) {
                    items(shown, key = { it.id }) { item ->
                        val active = item.id == s.currentId
                        val busy = s.runningSessions.contains(item.id)
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 3.dp)
                                .clip(CouiShape(14.dp, 3f))
                                .background(if (active) cs.accent.copy(alpha = 0.12f) else Color.Transparent)
                                .combinedClickable(
                                    onClick = { onPick(item) },
                                    onLongClick = { menuSession = item },
                                )
                                .animateContentSize(spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow))
                                .padding(start = 12.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val prefix = when {
                                item.pinned -> "置顶 · "
                                item.archived -> "归档 · "
                                else -> ""
                            }
                            Text(
                                text = prefix + item.title.ifBlank { "（无标题）" },
                                kind = CouiTextKind.ItemSummary,
                                color = if (active) cs.accent else cs.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (busy) "运行中" else turnCount(item),
                                kind = CouiTextKind.GroupFooter,
                                color = if (busy) cs.accent else cs.onSurfaceVariant,
                            )
                            Spacer(Modifier.width(4.dp))
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CouiShape(10.dp, 3f))
                                    .clickable { menuSession = item },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = CouiIcons.Outlined.More,
                                    contentDescription = "更多操作",
                                    tint = cs.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }

            Divider()
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onSettings() }
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = CouiIcons.Outlined.Setting,
                    contentDescription = "设置",
                    tint = cs.onSurface,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(10.dp))
                Text(text = "设置", kind = CouiTextKind.ItemTitle, color = cs.onSurface)
            }
        }
    }

    menuSession?.let { target ->
        val busy = s.runningSessions.contains(target.id)
        Dialog(
            onDismissRequest = { menuSession = null },
            title = target.title.ifBlank { "（无标题）" },
            confirmAction = CouiDialogAction("取消", onClick = { menuSession = null }),
        ) {
            Column(Modifier.fillMaxWidth()) {
                DrawerActionRow(
                    text = if (target.pinned) "取消置顶" else "置顶",
                    color = cs.onSurface,
                    onClick = {
                        menuSession = null
                        s.togglePinSession(target.id)
                    },
                )
                DrawerActionRow(
                    text = if (target.archived) "取消归档" else "归档",
                    color = cs.onSurface,
                    onClick = {
                        menuSession = null
                        s.toggleArchiveSession(target.id)
                    },
                )
                if (!busy) {
                    DrawerActionRow(
                        text = "改名",
                        color = cs.onSurface,
                        onClick = {
                            menuSession = null
                            onRename(target)
                        },
                    )
                }
                DrawerActionRow(
                    text = "分支",
                    color = cs.onSurface,
                    onClick = {
                        menuSession = null
                        onFork(target)
                    },
                )
                DrawerActionRow(
                    text = "删除",
                    color = errorColor,
                    onClick = {
                        menuSession = null
                        onDelete(target)
                    },
                )
            }
        }
    }
}

@Composable
private fun DrawerActionRow(
    text: String,
    color: Color,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(CouiShape(12.dp, 3f))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            kind = CouiTextKind.ItemTitle,
            color = color,
        )
    }
}

private fun turnCount(session: Session): String = session.turns.size.toString() + " 条消息"
