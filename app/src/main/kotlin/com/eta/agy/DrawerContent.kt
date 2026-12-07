package com.eta.agy

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.unit.dp
import com.itos.coui.backdrop.couiBackdrop
import com.itos.coui.backdrop.rememberCouiBackdrop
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
 * 左侧抽屉：搜索 + 会话历史（可改名/删除）+ 新建 + 设置。
 */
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
    var query by remember { mutableStateOf("") }
    var searchExpanded by remember { mutableStateOf(false) }
    val searchBarState = rememberCouiSearchBarState(searchExpanded)
    val searchBackdrop = rememberCouiBackdrop()
    var showArchived by remember { mutableStateOf(false) }
    val shown = s.sessions
        .filter { showArchived || !it.archived }
        .filter {
            query.isBlank() ||
                it.title.contains(query, true) ||
                it.turns.any { t -> t.text.contains(query, true) }
        }
        .sortedByDescending { it.pinned }

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.28f))
                .clickable { onClose() },
        )
        Box(
            Modifier
                .fillMaxHeight()
                .widthIn(max = 340.dp)
                .fillMaxWidth(0.86f)
                .clip(RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp)),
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
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(cs.accent.copy(alpha = 0.12f))
                        .clickable { onNew() }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = CouiIcons.Outlined.Add,
                        contentDescription = "新对话",
                        tint = cs.accent,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(text = "新对话", kind = CouiTextKind.ItemTitle, color = cs.accent)
                }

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
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 3.dp)
                                .clip(CouiShape(14.dp, 3f))
                                .background(if (active) cs.accent.copy(alpha = 0.12f) else Color.Transparent)
                                .clickable { onPick(item) }
                                .animateContentSize(spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow))
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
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
                            }
                            if (active) {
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
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Text(
                                        text = if (item.pinned) "取消置顶" else "置顶",
                                        kind = CouiTextKind.GroupFooter,
                                        color = cs.onSurfaceVariant,
                                        modifier = Modifier.clickable { s.togglePinSession(item.id) },
                                    )
                                    Text(
                                        text = if (item.archived) "取消归档" else "归档",
                                        kind = CouiTextKind.GroupFooter,
                                        color = cs.onSurfaceVariant,
                                        modifier = Modifier.clickable { s.toggleArchiveSession(item.id) },
                                    )
                                    if (!busy) {
                                        Text(
                                            text = "改名",
                                            kind = CouiTextKind.GroupFooter,
                                            color = cs.onSurfaceVariant,
                                            modifier = Modifier.clickable { onRename(item) },
                                        )
                                    }
                                    Text(
                                        text = "分支",
                                        kind = CouiTextKind.GroupFooter,
                                        color = cs.onSurfaceVariant,
                                        modifier = Modifier.clickable { onFork(item) },
                                    )
                                    Text(
                                        text = "删除",
                                        kind = CouiTextKind.GroupFooter,
                                        color = Color(0xFFE53935),
                                        modifier = Modifier.clickable { onDelete(item) },
                                    )
                                }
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
    }
}

private fun turnCount(session: Session): String = session.turns.size.toString() + " 条消息"
