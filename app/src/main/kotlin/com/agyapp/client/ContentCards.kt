package com.agyapp.client

import androidx.compose.foundation.background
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
import androidx.compose.ui.unit.dp
import com.itos.coui.button.Button
import com.itos.coui.button.CouiButtonStyle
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
            modifier = Modifier.weight(1f),
        )
        actions()
    }
    if (showDivider) Divider()
}

@Composable
internal fun InlineCardButton(text: String, onClick: () -> Unit) =
    Button(text = text, style = CouiButtonStyle.Transparent, onClick = onClick)
