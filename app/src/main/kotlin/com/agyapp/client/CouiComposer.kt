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
import com.itos.coui.messageinput.CouiMessageInputAction
import com.itos.coui.messageinput.MessageInputBar
import com.itos.coui.shape.CouiShape

/**
 * 聊天输入栏（COUI 原厂 [MessageInputBar]）。
 *
 * 与原厂一致的单行结构：动作全部走 [leadingAction] / [trailingAction] / [primaryAction]，
 * 由库负责 40/48dp 触摸区、24dp 图标、日/夜配色、按压反馈与按钮语义。
 * 宿主不要自己画图标按钮（自带圆底的 Send 再套一层会变双圈），也不要额外加 footer 行——
 * 那会变成两行，和原厂的图标位置就对不上了。
 */
@RequiresApi(34)
@Composable
internal fun CouiChatComposer(
    modifier: Modifier = Modifier,
    state: TextFieldState,
    placeholder: String,
    onSubmit: () -> Unit,
    leadingAction: CouiMessageInputAction? = null,
    trailingAction: CouiMessageInputAction? = null,
    primaryAction: CouiMessageInputAction? = null,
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
        leadingAction = leadingAction,
        trailingAction = trailingAction,
        primaryAction = primaryAction,
    )
}
