package com.agyapp.client

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itos.coui.theme.CouiTheme

val ScreenTitleStyle = TextStyle(
    fontSize = 30.sp,
    fontWeight = FontWeight.SemiBold,
    letterSpacing = (-0.2).sp,
    lineHeight = 38.sp,
)

/**
 * 顶栏标题：必须继承 COUI 顶栏通过 ProvideCouiContent 下发的 LocalCouiTextStyle，
 * 否则 LargeTopAppBar 的「大标题 → 小标题」缩放/收起不会生效（规格要求 title 槽继承组件样式）。
 */
@Composable
fun ScreenTitle(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = CouiTheme.colorScheme.onSurface,
) {
    val style = com.itos.coui.theme.LocalCouiTextStyle.current
    Text(
        text = text,
        modifier = modifier,
        style = if (style.fontSize == androidx.compose.ui.unit.TextUnit.Unspecified) ScreenTitleStyle else style,
        color = color,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

/**
 * 设计 token：仪表盘式配色。
 * 只有一个强调色（黄铜），只出现在「正在运行」和发送键上，别处一律不用。
 */
object Agy {
    val Ink = ThemeTokens.Ink
    val Panel = ThemeTokens.Panel
    val Rule = ThemeTokens.Rule
    val Text = ThemeTokens.WarmText
    val Mute = ThemeTokens.Mute
    val Brass = ThemeTokens.Brass

    val body = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 16.sp,
        lineHeight = 25.sp,
        color = Text,
    )
    val mono = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontSize = 13.sp,
        lineHeight = 20.sp,
        color = Text,
    )
    val meta = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontSize = 11.sp,
        lineHeight = 16.sp,
        color = Mute,
        letterSpacing = 0.4.sp,
    )
    val trace = 28.dp  // 时间轴竖线的 x
}
