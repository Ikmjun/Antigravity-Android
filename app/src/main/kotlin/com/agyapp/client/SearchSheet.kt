package com.agyapp.client

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itos.coui.scroll.rememberCouiOverscrollEffect
import com.itos.coui.sheet.BottomSheet
import com.itos.coui.sheet.CouiSheetButton
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.textfield.UnderlinedTextField
import com.itos.coui.theme.CouiTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private data class SearchHit(
    val turnIndex: Int,
    val snippet: String,
    val matchStart: Int,
    val matchLen: Int,
    val fromUser: Boolean,
    val timeLabel: String,
)

/**
 * 当前对话内搜索（从右上角「更多」进入）。
 *
 * 只搜当前这个会话的消息正文（含思考正文），命中后直接在当前会话里滚到那一条；
 * 跨会话的检索仍然交给抽屉里的「搜索会话」（按标题过滤）。
 */
@Composable
internal fun ChatSearchSheet(
    visible: MutableState<Boolean>,
    session: Session?,
    onJump: (Int) -> Unit,
) {
    val cs = CouiTheme.colorScheme
    var query by remember { mutableStateOf("") }
    var hits by remember { mutableStateOf<List<SearchHit>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    // 放到后台算：大会话正文有几 MB，边输入边在主线程扫会直接卡住输入法
    LaunchedEffect(session?.id, query) {
        val q = query.trim()
        if (q.isEmpty()) {
            hits = emptyList()
            searching = false
            return@LaunchedEffect
        }
        searching = true
        delay(150)
        val found = withContext(Dispatchers.Default) { searchTurns(session?.turns.orEmpty(), q) }
        hits = found
        searching = false
    }

    BottomSheet(
        visible = visible,
        sheetHeight = (LocalConfiguration.current.screenHeightDp * 0.82f).dp,
        showDragHandle = true,
        material = null,
        leadingButton = CouiSheetButton(label = "关闭", onClick = { visible.value = false }),
        titleContent = { Text(text = "搜索当前对话", kind = CouiTextKind.SheetTitle) },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(top = 6.dp, bottom = 12.dp),
        ) {
            UnderlinedTextField(
                modifier = Modifier.fillMaxWidth(),
                value = query,
                onValueChange = { query = it },
                placeholder = "搜索这个对话里的消息…",
                clearable = query.isNotEmpty(),
            )
            Spacer(Modifier.height(8.dp))
            when {
                query.isBlank() -> Text(
                    text = "只搜当前对话；输入关键词，会在每条消息正文和思考内容里找。",
                    kind = CouiTextKind.GroupFooter,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
                searching && hits.isEmpty() -> Text(
                    text = "搜索中…",
                    kind = CouiTextKind.GroupFooter,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
                hits.isEmpty() -> Text(
                    text = "没有匹配的消息",
                    kind = CouiTextKind.GroupFooter,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
                else -> {
                    Text(
                        text = "匹配消息 · ${hits.size}",
                        kind = CouiTextKind.GroupTitle,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                    val overscroll = rememberCouiOverscrollEffect()
                    // 面板内容槽高度是无界的，列表必须自己限高，否则 LazyColumn 会崩在
                    // checkScrollableContainerConstraints（上一版就是这么崩的）
                    LazyColumn(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.52f).dp),
                        overscrollEffect = overscroll,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        items(hits, key = { it.turnIndex }) { hit ->
                            SearchHitRow(hit) {
                                onJump(hit.turnIndex)
                                visible.value = false
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun searchTurns(turns: List<Turn>, q: String): List<SearchHit> = buildList {
    turns.forEachIndexed { idx, turn ->
        val src = when {
            turn.text.contains(q, ignoreCase = true) -> turn.text
            turn.thoughtText.contains(q, ignoreCase = true) -> turn.thoughtText
            else -> null
        } ?: return@forEachIndexed
        if (size >= 100) return@forEachIndexed
        add(buildSearchHit(idx, turn, src, q))
    }
}

/** 取关键词前后的片段，压掉换行和 markdown 标记，并记住命中位置用于高亮。 */
private fun buildSearchHit(idx: Int, turn: Turn, src: String, q: String): SearchHit {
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
        turnIndex = idx,
        snippet = lead + body + tail,
        matchStart = lead.length + (at - start),
        matchLen = q.length,
        fromUser = turn.role == Role.User,
        timeLabel = turn.meta.removePrefix("你 · ").removePrefix("agy · ").ifBlank { "—" },
    )
}

@Composable
private fun SearchHitRow(hit: SearchHit, onClick: () -> Unit) {
    val cs = CouiTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // 不再写「你 / agy」署名：用时间戳的颜色区分方向，用户发的偏主色，回复偏中性
            Text(
                text = hit.timeLabel,
                kind = CouiTextKind.GroupFooter,
                color = if (hit.fromUser) cs.accent.copy(alpha = 0.85f) else cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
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

private data class GlobalHit(
    val sessionId: String,
    val sessionTitle: String,
    val turnIndex: Int,
    val snippet: String,
    val matchStart: Int,
    val matchLen: Int,
    val fromUser: Boolean,
    val timeLabel: String,
)

private fun searchAllSessions(sessions: List<Session>, q: String): List<GlobalHit> = buildList {
    for (sess in sessions) {
        if (size >= 40) break
        val sessionTitle = sess.title.ifBlank { "（无标题）" }
        sess.turns.forEachIndexed { idx, turn ->
            if (size >= 40) return@forEachIndexed
            val src = when {
                turn.text.contains(q, ignoreCase = true) -> turn.text
                turn.thoughtText.contains(q, ignoreCase = true) -> turn.thoughtText
                else -> null
            } ?: return@forEachIndexed
            val clean = src
                .replace(Regex("\\[([^\\]]+)]\\([^)]*\\)"), "$1")
                .replace("**", "")
                .replace("`", "")
                .replace('\r', ' ')
            val at = clean.indexOf(q, ignoreCase = true).coerceAtLeast(0)
            val start = (at - 30).coerceAtLeast(0)
            val end = (at + q.length + 70).coerceAtMost(clean.length)
            val body = clean.substring(start, end).replace('\n', ' ')
            val lead = if (start > 0) "…" else ""
            val tail = if (end < clean.length) "…" else ""
            val snippet = lead + body + tail
            add(
                GlobalHit(
                    sessionId = sess.id,
                    sessionTitle = sessionTitle,
                    turnIndex = idx,
                    snippet = snippet,
                    matchStart = lead.length + (at - start),
                    matchLen = q.length,
                    fromUser = turn.role == Role.User,
                    timeLabel = turn.meta.removePrefix("你 · ").removePrefix("agy · ").ifBlank { "—" },
                ),
            )
        }
    }
}

/** 跨会话全局搜索：搜所有会话的消息正文与思考内容，点命中跳到对应会话的那一条。 */
@Composable
internal fun GlobalSearchSheet(
    visible: MutableState<Boolean>,
    s: AgySession,
    onOpen: (String, Int) -> Unit,
) {
    val cs = CouiTheme.colorScheme
    var query by remember { mutableStateOf("") }
    var hits by remember { mutableStateOf<List<GlobalHit>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    LaunchedEffect(visible.value, query) {
        val q = query.trim()
        if (!visible.value || q.isEmpty()) {
            hits = emptyList()
            searching = false
            return@LaunchedEffect
        }
        searching = true
        delay(150)
        val found = withContext(Dispatchers.Default) { searchAllSessions(s.sessions.toList(), q) }
        hits = found
        searching = false
    }
    BottomSheet(
        visible = visible,
        sheetHeight = (LocalConfiguration.current.screenHeightDp * 0.86f).dp,
        showDragHandle = true,
        material = null,
        leadingButton = CouiSheetButton(label = "关闭", onClick = { visible.value = false }),
        titleContent = { Text(text = "全局搜索", kind = CouiTextKind.SheetTitle) },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(top = 6.dp, bottom = 12.dp),
        ) {
            UnderlinedTextField(
                modifier = Modifier.fillMaxWidth(),
                value = query,
                onValueChange = { query = it },
                placeholder = "搜索全部会话的消息…",
                clearable = query.isNotEmpty(),
            )
            Spacer(Modifier.height(8.dp))
            when {
                query.isBlank() -> Text(
                    text = "输入关键词，搜索全部会话的消息。",
                    kind = CouiTextKind.GroupFooter,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
                searching && hits.isEmpty() -> Text(
                    text = "搜索中…",
                    kind = CouiTextKind.GroupFooter,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
                hits.isEmpty() -> Text(
                    text = "没有命中",
                    kind = CouiTextKind.GroupFooter,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
                else -> {
                    Text(
                        text = "命中 · ${hits.size}${if (hits.size >= 40) "（最多显示 40 条）" else ""}",
                        kind = CouiTextKind.GroupTitle,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                    val overscroll = rememberCouiOverscrollEffect()
                    LazyColumn(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(max = (LocalConfiguration.current.screenHeightDp * 0.56f).dp),
                        overscrollEffect = overscroll,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        items(hits, key = { it.sessionId + "#" + it.turnIndex }) { hit ->
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        onOpen(hit.sessionId, hit.turnIndex)
                                        visible.value = false
                                    }
                                    .padding(vertical = 8.dp),
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = hit.sessionTitle,
                                        kind = CouiTextKind.ItemTitle,
                                        color = cs.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = hit.timeLabel,
                                        kind = CouiTextKind.GroupFooter,
                                        color = if (hit.fromUser) cs.accent.copy(alpha = 0.85f) else cs.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                }
                                Spacer(Modifier.height(3.dp))
                                androidx.compose.material3.Text(
                                    text = buildAnnotatedString {
                                        append(hit.snippet)
                                        val st = hit.matchStart.coerceIn(0, hit.snippet.length)
                                        val en = (st + hit.matchLen).coerceAtMost(hit.snippet.length)
                                        if (en > st) {
                                            addStyle(
                                                SpanStyle(color = cs.accent, background = cs.accent.copy(alpha = 0.16f)),
                                                st,
                                                en,
                                            )
                                        }
                                    },
                                    color = cs.onSurfaceVariant,
                                    fontSize = 13.sp,
                                    lineHeight = 19.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
