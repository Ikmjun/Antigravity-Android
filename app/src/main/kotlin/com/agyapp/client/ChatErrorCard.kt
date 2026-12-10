package com.agyapp.client

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.itos.coui.button.Button
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.Dialog
import com.itos.coui.icons.CouiIcons
import com.itos.coui.layout.CouiPageDefaults
import com.itos.coui.shape.CouiShape
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme

/**
 * 会话执行失败时的错误卡片。
 *
 * 服务端错误原本是一段英文正文，直接用正文字号渲染会喧宾夺主；这里收成一张附注级卡片：
 * 图标 + 中文标题 + 一句建议 + 「重试 / 换模型 / 详情」动作。
 *
 * 原始英文不再内联展开（会把这层次要信息撑成正文级），改成点「详情」在看板弹窗里看，
 * 等宽小字 + 限高滚动，复制动作也放在弹窗里，卡片本身始终只有三行高。
 */
@Composable
internal fun ChatErrorCard(
    info: ChatErrorInfo,
    onRetry: (() -> Unit)?,
    onSwitchModel: (() -> Unit)?,
    onCopy: () -> Unit,
) {
    val cs = CouiTheme.colorScheme
    var showDetail by remember(info.raw) { mutableStateOf(false) }

    // 与 COUI 卡片规范一致：连续圆角 + card 底 + 无描边；
    // 错误的语义只体现在图标色和标题色上
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 6.dp)
            .clip(CouiPageDefaults.shape)
            .background(cs.card)
            .padding(horizontal = CouiPageDefaults.rowPadding, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // 卡片内联图标：语义色（错误红）覆盖图标自带的日/夜中性色
            Icon(
                imageVector = CouiIcons.Outlined.Info,
                contentDescription = null,
                tint = CouiDestructive,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                // 标题走 ItemTitle（16sp medium），和下方 13sp 说明拉开层级
                text = info.title,
                kind = CouiTextKind.ItemTitle,
                color = CouiDestructive,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(text = info.detail, kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant)
        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        ) {
            if (info.canSwitchModel && onSwitchModel != null) {
                // 次要操作用无底文字按钮，靠右成组，避免一排大胶囊压住卡片
                Button(text = "换模型", style = CouiButtonStyle.Transparent, onClick = onSwitchModel)
            }
            Button(
                text = "详情",
                style = CouiButtonStyle.Transparent,
                onClick = { showDetail = true },
            )
            if (info.canRetry && onRetry != null) {
                Button(text = "重试", style = CouiButtonStyle.Primary, onClick = onRetry)
            }
        }
    }

    if (showDetail) {
        Dialog(
            onDismissRequest = { showDetail = false },
            title = "原始报错",
            message = "以下为服务端返回的原始内容，仅用于排查问题。",
            dismissAction = CouiDialogAction("关闭", onClick = { showDetail = false }),
            confirmAction = CouiDialogAction(
                text = "复制",
                style = CouiButtonStyle.Primary,
                onClick = {
                    onCopy()
                    showDetail = false
                },
            ),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    // 内容槽不裁剪高度，必须自己限高 + 滚动，否则长报错会顶到按钮下面
                    // 弹窗内容槽的左右内距比标题/说明窄 12dp，补回来让三段左边缘对齐
                    .padding(horizontal = 12.dp)
                    .heightIn(max = 220.dp)
                    .verticalScroll(rememberScrollState())
                    .clip(CouiShape(12.dp, 3f))
                    // onSurface 5% 的浅底：浅色/深色主题下都能看出来，又不会跟卡片白底混成一片
                    .background(cs.onSurface.copy(alpha = 0.05f))
                    .padding(12.dp),
            ) {
                // 走 COUI 的排版档位（13sp 常规），不用等宽字体：
                // 这些报错都是成句的英文，等宽字体的字距会显得散、像打字机
                Text(
                    text = info.raw.take(4000),
                    kind = CouiTextKind.ItemSummary,
                    color = cs.onSurfaceVariant,
                )
            }
        }
    }
}
