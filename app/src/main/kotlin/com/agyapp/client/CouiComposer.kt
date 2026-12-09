package com.agyapp.client

import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itos.coui.messageinput.MessageInputBar
import com.itos.coui.shape.CouiShape

/**
 * 聊天输入栏（COUI 原厂 [MessageInputBar]）。
 *
 * 为了让外观与改造前一致，尺寸按原输入栏对齐：
 * - 文本行 `minHeight` 43dp（原 10dp 上下内边距 + 23dp 行高）
 * - 外壳外边距 12/10dp（原 composer 的外边距）
 * - 操作按钮行（附件 / 上下文 / 发送）由调用方通过 [footer] 传入，保持两行布局与按钮尺寸
 */
@RequiresApi(34)
@Composable
internal fun CouiChatComposer(
    modifier: Modifier = Modifier,
    state: TextFieldState,
    placeholder: String,
    footer: @Composable () -> Unit,
    onSubmit: () -> Unit,
) {
    MessageInputBar(
        modifier = modifier,
        state = state,
        onSubmit = onSubmit,
        shape = CouiShape(24.dp, 3f),
        textStyle = TextStyle(fontSize = 16.sp, lineHeight = 23.sp),
        placeholderStyle = TextStyle(fontSize = 16.sp, lineHeight = 23.sp),
        lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 1, maxHeightInLines = 6),
        placeholder = placeholder,
        minHeight = 43.dp,
        textPadding = 10.dp,
        surfacePadding = PaddingValues(start = 12.dp, top = 10.dp, end = 12.dp, bottom = 10.dp),
        footer = footer,
    )
}
