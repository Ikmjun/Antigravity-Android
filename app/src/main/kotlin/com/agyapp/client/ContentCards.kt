package com.agyapp.client

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.itos.coui.layout.CouiPageDefaults
import com.itos.coui.layout.Divider
import com.itos.coui.shape.CouiShape
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme

/** 消息内联内容块的统一形状（对齐 COUI 分组卡片）。 */
internal val InlineCardShape: Shape = CouiPageDefaults.shape

/** 消息内联图片/附件的统一形状。 */
internal val InlineMediaShape: Shape = CouiShape(16.dp, 3f)

@Composable
internal fun InlineCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(InlineCardShape)
            .background(CouiTheme.colorScheme.card),
        content = content,
    )
}

/** 卡片头部：左标签 + 右操作（操作放 COUI Button）。底边自带 1px COUI Divider。 */
@Composable
internal fun InlineCardHeader(
    title: String,
    showDivider: Boolean = true,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val cs = CouiTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = CouiPageDefaults.rowPadding, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            kind = CouiTextKind.GroupTitle,
            color = cs.onSurfaceVariant,
            textAlign = TextAlign.Start,
            modifier = Modifier.weight(1f),
        )
        actions()
    }
    if (showDivider) Divider()
}

/** 卡片内的轻量文字动作：COUI 排版 + 强调色，可点区域补足高度，不画胶囊底。 */
@Composable
internal fun InlineCardButton(text: String, onClick: () -> Unit) {
    val cs = CouiTheme.colorScheme
    Box(
        modifier = Modifier
            .clip(CouiShape(8.dp, 3f))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = text, kind = CouiTextKind.GroupFooter, color = cs.accent)
    }
}

/** Markdown 原生块（callout / compare / sources / webview / 表格）的「收藏」文字动作。 */
@Composable
internal fun MdFavoriteAction(mdText: String, title: String) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val source = LocalCardSource.current
    val st = androidx.compose.runtime.remember(mdText, CardFavorites.version) {
        androidx.compose.runtime.mutableStateOf(CardFavorites.isFavoriteMd(ctx, mdText))
    }
    InlineCardButton(text = if (st.value) "已收藏" else "收藏") {
        val next = !st.value
        st.value = next
        CardFavorites.setFavoriteMd(ctx, mdText, title, next, source)
    }
}

/** Markdown 原生块 / WebView 卡片的「分享」文字动作（纯文本分享）。 */
@Composable
internal fun MdShareTextAction(text: String, title: String) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    InlineCardButton(text = "分享") {
        runCatching {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, text)
            }
            ctx.startActivity(Intent.createChooser(send, title.ifBlank { "分享" }).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
