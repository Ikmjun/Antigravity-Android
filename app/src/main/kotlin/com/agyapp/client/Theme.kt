package com.agyapp.client

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 设计 token：仪表盘式配色。
 * 只有一个强调色（黄铜），只出现在「正在运行」和发送键上，别处一律不用。
 */
object Agy {
    val Ink = Color(0xFF101215)      // 底
    val Panel = Color(0xFF171A1F)    // 输入条面
    val Rule = Color(0xFF262B33)     // 1dp 分割线
    val Text = Color(0xFFE7E4DE)     // 正文（暖白，不用纯白）
    val Mute = Color(0xFF8A9099)     // 次级信息
    val Brass = Color(0xFFC8A24B)    // 唯一强调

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
