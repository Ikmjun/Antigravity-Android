package com.eta.agy

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.text.BasicTextField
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itos.coui.icons.CouiIcons
import com.itos.coui.layout.Divider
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
    val shown = if (query.isBlank()) s.sessions
    else s.sessions.filter { it.title.contains(query, true) }

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(cs.surface.copy(alpha = 0.45f))
                .clickable { onClose() },
        )
        Column(
            Modifier
                .fillMaxHeight()
                .widthIn(max = 340.dp)
                .fillMaxWidth(0.86f)
                .clip(RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp))
                .background(cs.background)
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

            BasicTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                textStyle = TextStyle(fontSize = 14.sp, color = cs.onSurface),
                cursorBrush = SolidColor(cs.accent),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(cs.card)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                decorationBox = { inner ->
                    if (query.isEmpty()) {
                        Text(text = "搜索会话", kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
                    }
                    inner()
                },
            )

            Spacer(Modifier.height(8.dp))

            if (shown.isEmpty()) {
                Text(
                    text = if (query.isBlank()) "还没有会话" else "没有匹配的会话",
                    kind = CouiTextKind.GroupFooter,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                )
            } else {
                LazyColumn(Modifier.weight(1f)) {
                    items(shown) { item ->
                        val active = item.id == s.currentId
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 3.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (active) cs.accent.copy(alpha = 0.12f) else Color.Transparent)
                                .clickable { onPick(item) }
                                .padding(start = 12.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = item.title.ifBlank { "（无标题）" },
                                    kind = CouiTextKind.ItemSummary,
                                    color = if (item.id == s.currentId) cs.accent else cs.onSurface,
                                )
                                Text(
                                    text = turnCount(item),
                                    kind = CouiTextKind.GroupFooter,
                                    color = cs.onSurfaceVariant,
                                )
                            }
                            val busy = s.runningSessions.contains(item.id)
                            Text(
                                text = if (busy) "运行中" else "改名",
                                kind = CouiTextKind.GroupFooter,
                                color = if (busy) cs.accent else cs.onSurfaceVariant,
                                modifier = if (busy) Modifier else Modifier.clickable { onRename(item) },
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = "分支",
                                kind = CouiTextKind.GroupFooter,
                                color = cs.onSurfaceVariant,
                                modifier = Modifier.clickable { onFork(item) },
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = "删除",
                                kind = CouiTextKind.GroupFooter,
                                color = cs.accent,
                                modifier = Modifier.clickable { onDelete(item) },
                            )
                        }
                    }
                }
            }

            Divider()
            Row(Modifier.fillMaxWidth().clickable { onSettings() }.padding(horizontal = 20.dp, vertical = 16.dp)) {
                Text(text = "设置", kind = CouiTextKind.ItemTitle, color = cs.onSurface)
            }
        }
    }
}

private fun turnCount(session: Session): String = session.turns.size.toString() + " 条消息"
