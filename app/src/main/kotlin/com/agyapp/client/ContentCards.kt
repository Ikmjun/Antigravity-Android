package com.agyapp.client

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.itos.coui.effect.couiButtonFeedback
import com.itos.coui.layout.CouiPageDefaults
import com.itos.coui.layout.Divider
import com.itos.coui.menu.CouiMenuItem
import com.itos.coui.menu.Menu
import com.itos.coui.shape.CouiShape
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.Dialog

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
            .padding(start = CouiPageDefaults.rowPadding, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            kind = CouiTextKind.ItemTitle,
            color = cs.onSurface,
            textAlign = TextAlign.Start,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        actions()
    }
    if (showDivider) Divider()
}

/** 卡片内的轻量文字动作：COUI 排版 + 正文色，可点区域补足高度，带 COUI 按压反馈。 */
@Composable
internal fun InlineCardButton(text: String, onClick: () -> Unit) {
    val cs = CouiTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = Modifier
            .clip(CouiShape(8.dp, 3f))
            .couiButtonFeedback(dark = CouiTheme.isDark, interactionSource = interaction)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = text, kind = CouiTextKind.GroupFooter, color = cs.onSurface)
    }
}

/** 卡头「⋯」更多菜单：把次要动作收进 COUI Menu。 */
@Composable
internal fun InlineCardMore(actions: List<Pair<String, () -> Unit>>) {
    if (actions.isEmpty()) return
    val cs = CouiTheme.colorScheme
    var open by remember { mutableStateOf(false) }
    Box {
        Box(
            modifier = Modifier
                .clip(CouiShape(8.dp, 3f))
                .clickable { open = true }
                .padding(horizontal = 10.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(text = "⋯", kind = CouiTextKind.GroupFooter, color = cs.onSurface)
        }
        Menu(
            expanded = open,
            onDismissRequest = { open = false },
            items = actions.map { (label, action) -> CouiMenuItem(action, label) },
            onItemClick = { item ->
                open = false
                item.value.invoke()
            },
        )
    }
}

/** 卡头统一动作：收藏 + ⋯（分享 + extra 里的其它动作）。 */
@Composable
internal fun MdCardHeaderActions(
    mdText: String,
    title: String,
    extra: List<Pair<String, () -> Unit>> = emptyList(),
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val source = LocalCardSource.current
    val st = remember(mdText, CardFavorites.version) {
        mutableStateOf(CardFavorites.isFavoriteMd(ctx, mdText))
    }
    var pendingFav by remember(mdText) { mutableStateOf<Boolean?>(null) }
    InlineCardButton(text = if (st.value) "已收藏" else "收藏") {
        pendingFav = st.value
    }
    val menu = buildList {
        add("分享" to {
            runCatching {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, mdText)
                }
                ctx.startActivity(Intent.createChooser(send, title.ifBlank { "分享" }).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            Unit
        })
        addAll(extra)
    }
    InlineCardMore(menu)
    pendingFav?.let { willRemove ->
        if (willRemove) {
            Dialog(
                onDismissRequest = { pendingFav = null },
                title = "取消收藏",
                message = "从收藏中删除这张卡片？",
                dismissAction = CouiDialogAction("取消", onClick = { pendingFav = null }),
                confirmAction = dangerAction(text = "删除") {
                    st.value = false
                    CardFavorites.setFavoriteMd(ctx, mdText, title, false, source)
                    pendingFav = null
                },
            )
        } else {
            Dialog(
                onDismissRequest = { pendingFav = null },
                title = "收藏卡片",
                message = "收藏这张卡片？可在「收藏卡片」页查看。",
                dismissAction = CouiDialogAction("取消", onClick = { pendingFav = null }),
                confirmAction = CouiDialogAction("收藏", style = CouiButtonStyle.Primary, onClick = {
                    st.value = true
                    CardFavorites.setFavoriteMd(ctx, mdText, title, true, source)
                    pendingFav = null
                }),
            )
        }
    }
}
