package com.agyapp.client

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itos.coui.icons.CouiIcons
import com.itos.coui.messageinput.CouiMessageInputAction
import com.itos.coui.messageinput.MessageInputBar
import com.itos.coui.shape.CouiShape

/**
 * 聊天输入栏（COUI 原厂 [MessageInputBar]）。
 *
 * 组件要求 API 34+，低版本由调用方回退到旧的自绘输入栏。
 * 外观参数按原输入栏对齐：圆角 24dp、正文 16sp/行高 23sp、最多 6 行。
 * 背景模糊与顶部渐变由组件自己处理（读取所在 COUI Scaffold 的正文背景源）。
 */
@RequiresApi(34)
@Composable
internal fun CouiChatComposer(
    modifier: Modifier = Modifier,
    state: TextFieldState,
    placeholder: String,
    running: Boolean,
    onSubmit: () -> Unit,
    onStop: () -> Unit,
    onAttach: () -> Unit,
    onContext: () -> Unit,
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
        leadingAction = CouiMessageInputAction(
            icon = rememberVectorPainter(CouiIcons.Outlined.Add),
            contentDescription = "添加附件",
            onClick = onAttach,
        ),
        trailingAction = CouiMessageInputAction(
            icon = rememberVectorPainter(CouiIcons.Outlined.SliderCustom),
            contentDescription = "上下文用量",
            onClick = onContext,
        ),
        primaryAction = if (running) {
            CouiMessageInputAction(
                icon = rememberVectorPainter(CouiIcons.Outlined.Close),
                contentDescription = "停止",
                onClick = onStop,
            )
        } else {
            CouiMessageInputAction(
                icon = rememberVectorPainter(CouiIcons.Outlined.Send),
                contentDescription = "发送",
                onClick = onSubmit,
                enabled = state.text.isNotBlank(),
            )
        },
    )
}
