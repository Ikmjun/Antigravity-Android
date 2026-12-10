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
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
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
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * 左侧抽屉：搜索 + 会话历史（操作菜单：置顶/归档/改名/分支/删除）+ 新建 + 设置。
 * 遮罩层由外部容器（ChatScreen）独立渲染与动画，本组件仅渲染抽屉面板本身。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DrawerContent(
    s: AgySession,
    onPick: (Session) -> Unit,
    onPickTurn: (Session, Int) -> Unit,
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
    val shown = s.sessions
        .filter { showArchived || !it.archived }
        .filter {
            query.isBlank() ||
                it.title.contains(query, true) ||
                it.turns.any { t -> t.text.contains(query, true) }
        }
    val grouped = remember(shown) { groupSessionsByTime(shown) }
    // 全文命中：逐条消息（含思考正文）里找关键词，最多留 60 条结果
    val hits = remember(s.sessions, query, showArchived) {
        val q = query.trim()
        if (q.isEmpty()) emptyList() else buildList {
            s.sessions.forEach { sess ->
                if (!showArchived && sess.archived) return@forEach
                sess.turns.forEachIndexed { idx, turn ->
                    val src = when {
                        turn.text.contains(q, ignoreCase = true) -> turn.text
                        turn.thoughtText.contains(q, ignoreCase = true) -> turn.thoughtText
                        else -> null
                    } ?: return@forEachIndexed
                    if (size >= 60) return@forEach
                    add(buildSearchHit(sess, idx, turn, src, q))
                }
            }
        }
    }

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
                    if (query.isNotBlank()) {
                        if (hits.isNotEmpty()) {
                            item(key = "hit_header") { SearchSectionHeader("匹配消息 · ${hits.size}") }
                            items(hits, key = { "${it.session.id}_${it.turnIndex}" }) { hit ->
                                SearchHitRow(hit) { onPickTurn(hit.session, hit.turnIndex) }
                            }
                        }
                        item(key = "sess_header") { SearchSectionHeader("匹配会话 · ${shown.size}") }
                    }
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
                                    Row(
                                        Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 56.dp)
                                            .background(if (active) cs.accent.copy(alpha = 0.12f) else Color.Transparent)
                                            .combinedClickable(
                                                onClick = { onPick(item) },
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


private data class SearchHit(
    val session: Session,
    val turnIndex: Int,
    val snippet: String,
    val matchStart: Int,
    val matchLen: Int,
    val roleLabel: String,
    val timeLabel: String,
)

/** 取关键词前后的片段，压掉换行，并记住命中位置用于高亮。 */
private fun buildSearchHit(sess: Session, idx: Int, turn: Turn, src: String, q: String): SearchHit {
    // 先把 markdown 语法抹掉，命中片段里才不会出现 [文字](file:///…) 这种原始链接
    val clean = src
        .replace(Regex("\\[([^\\]]+)\\]\\([^)]*\\)"), "$1")
        .replace("**", "")
        .replace("`", "")
        .replace('\r', ' ')
    val at = clean.indexOf(q, ignoreCase = true).coerceAtLeast(0)
    val start = (at - 30).coerceAtLeast(0)
    val end = (at + q.length + 90).coerceAtMost(clean.length)
    val body = clean.substring(start, end).replace('\n', ' ')
    val lead = if (start > 0) "…" else ""
    val tail = if (end < clean.length) "…" else ""
    return SearchHit(
        session = sess,
        turnIndex = idx,
        snippet = lead + body + tail,
        matchStart = lead.length + (at - start),
        matchLen = q.length,
        roleLabel = if (turn.role == Role.User) "你" else "agy",
        timeLabel = turn.meta.removePrefix("你 · ").removePrefix("agy · ")
            .takeIf { it.matches(Regex("\\d{1,2}:\\d{2}")) }
            ?: SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(sess.updatedAt)),
    )
}

@Composable
private fun SearchSectionHeader(text: String) {
    Text(
        text = text,
        kind = CouiTextKind.GroupTitle,
        color = CouiTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 4.dp),
    )
}

@Composable
private fun SearchHitRow(hit: SearchHit, onClick: () -> Unit) {
    val cs = CouiTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "${hit.roleLabel} · ${hit.session.title.ifBlank { "（无标题）" }}",
                kind = CouiTextKind.GroupFooter,
                color = cs.accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Text(text = hit.timeLabel, kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
        }
        Spacer(Modifier.height(3.dp))
        androidx.compose.material3.Text(
            text = buildAnnotatedString {
                append(hit.snippet)
                val s = hit.matchStart.coerceIn(0, hit.snippet.length)
                val e = (s + hit.matchLen).coerceAtMost(hit.snippet.length)
                if (e > s) {
                    addStyle(
                        SpanStyle(color = cs.accent, background = cs.accent.copy(alpha = 0.16f)),
                        s,
                        e,
                    )
                }
            },
            color = cs.onSurface,
            fontSize = 13.sp,
            lineHeight = 19.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
