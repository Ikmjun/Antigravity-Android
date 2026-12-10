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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class SearchHit(
    val session: Session,
    val turnIndex: Int,
    val snippet: String,
    val matchStart: Int,
    val matchLen: Int,
    val roleLabel: String,
    val timeLabel: String,
)

/**
 * 全文搜索面板（从右上角「更多」进入）。
 *
 * 和抽屉里那个「搜索会话」分开：抽屉只按标题过滤会话，这里搜的是每条消息的正文
 * （含思考正文），命中后可以直接跳到那一条。
 */
@Composable
internal fun ChatSearchSheet(
    visible: MutableState<Boolean>,
    sessions: List<Session>,
    onJump: (Session, Int) -> Unit,
) {
    val cs = CouiTheme.colorScheme
    var query by remember { mutableStateOf("") }
    val hits = remember(sessions, query) {
        val q = query.trim()
        if (q.isEmpty()) emptyList() else buildList {
            sessions.forEach { sess ->
                sess.turns.forEachIndexed { idx, turn ->
                    val src = when {
                        turn.text.contains(q, ignoreCase = true) -> turn.text
                        turn.thoughtText.contains(q, ignoreCase = true) -> turn.thoughtText
                        else -> null
                    } ?: return@forEachIndexed
                    if (size >= 80) return@forEach
                    add(buildSearchHit(sess, idx, turn, src, q))
                }
            }
        }
    }

    BottomSheet(
        visible = visible,
        sheetHeight = (LocalConfiguration.current.screenHeightDp * 0.82f).dp,
        showDragHandle = true,
        material = null,
        leadingButton = CouiSheetButton(label = "关闭", onClick = { visible.value = false }),
        titleContent = { Text(text = "全文搜索", kind = CouiTextKind.SheetTitle) },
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
                placeholder = "搜索所有会话的消息内容…",
                clearable = query.isNotEmpty(),
            )
            Spacer(Modifier.height(8.dp))
            when {
                query.isBlank() -> Text(
                    text = "输入关键词，会在每条消息正文和思考内容里找。",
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
                        items(hits, key = { "${it.session.id}_${it.turnIndex}" }) { hit ->
                            SearchHitRow(hit) {
                                onJump(hit.session, hit.turnIndex)
                                visible.value = false
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 取关键词前后的片段，压掉换行和 markdown 标记，并记住命中位置用于高亮。 */
private fun buildSearchHit(sess: Session, idx: Int, turn: Turn, src: String, q: String): SearchHit {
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
private fun SearchHitRow(hit: SearchHit, onClick: () -> Unit) {
    val cs = CouiTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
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
