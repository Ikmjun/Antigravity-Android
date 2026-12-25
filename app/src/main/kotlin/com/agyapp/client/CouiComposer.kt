package com.agyapp.client

import androidx.annotation.RequiresApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itos.coui.effect.CouiFloatingShadow
import com.itos.coui.messageinput.CouiMessageInputAction
import com.itos.coui.messageinput.MessageInputBar
import com.itos.coui.shape.CouiShape

/**
 * 聊天输入栏（COUI 原厂 [MessageInputBar]）。
 *
 * 附件、发送这类动作通过 [leadingAction] / [primaryAction] 交给库渲染 —— 库保证 40/48dp 触摸区、
 * 24dp 图标、日/夜配色与按压反馈，宿主不要自己画图标按钮（自带圆底的 Send 再套一层会变双圈）。
 * [footer] 只放装饰内容（例如上下文用量环）。运行时若有额外动作（如停止），也放在 footer 里右对齐。
 */
@RequiresApi(34)
@Composable
internal fun CouiChatComposer(
    modifier: Modifier = Modifier,
    state: TextFieldState,
    placeholder: String,
    onSubmit: () -> Unit,
    enterToSend: Boolean = false,
    footerLeadingAction: CouiMessageInputAction? = null,
    footerPrimaryAction: CouiMessageInputAction? = null,
    footer: (@Composable () -> Unit)? = null,
) {
    val keyModifier = if (enterToSend) {
        Modifier.onPreviewKeyEvent { ev ->
            if (ev.type == KeyEventType.KeyDown &&
                (ev.key == Key.Enter || ev.key == Key.NumPadEnter) &&
                !ev.isShiftPressed
            ) {
                onSubmit()
                true
            } else false
        }
    } else Modifier
    MessageInputBar(
        modifier = modifier.then(keyModifier),
        state = state,
        onSubmit = onSubmit,
        shape = CouiShape(24.dp, 3f),
        // 不要输入栏投影（用户要求删掉输入框下面那圈细阴影）
        shadow = CouiFloatingShadow(
            elevation = 0f,
            color = Color.Transparent,
            lightY = 0f,
            lightZ = 0f,
            lightRadius = 0f,
            causticColor = Color.Transparent,
            layout = Rect.Zero,
            sdf = 0f,
        ),
        // 不要输入栏下方的渐变遮罩（用户要求删掉那层细阴影）
        surfaceGradient = false,
        textStyle = TextStyle(fontSize = 16.sp, lineHeight = 23.sp),
        placeholderStyle = TextStyle(fontSize = 16.sp, lineHeight = 23.sp),
        lineLimits = TextFieldLineLimits.MultiLine(minHeightInLines = 1, maxHeightInLines = 6),
        placeholder = placeholder,
        minHeight = 43.dp,
        textPadding = 10.dp,
        surfacePadding = PaddingValues(start = 12.dp, top = 10.dp, end = 12.dp, bottom = 10.dp),
        footerLeadingAction = footerLeadingAction,
        footerPrimaryAction = footerPrimaryAction,
        footer = footer,
    )
}
