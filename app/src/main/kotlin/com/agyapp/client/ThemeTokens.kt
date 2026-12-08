package com.agyapp.client

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 全工程统一设计 token：语义色（含深色柔和变体）、语法高亮、蒙层、圆角与间距。
 * 除纯黑/纯白与透明蒙层外，业务页面禁止再散落硬编码 Color(0x…)。
 */
object ThemeTokens {
    // 语义色（浅色基准）
    val Danger = Color(0xFFE53935)
    val Success = Color(0xFF4CAF50)
    val Warning = Color(0xFFFFB300)
    val Info = Color(0xFF5C6BC0)

    // 深色主题柔和变体
    val DangerDark = Color(0xFFEF6C6A)
    val SuccessDark = Color(0xFF66BB6A)
    val WarningDark = Color(0xFFFFCA58)
    val InfoDark = Color(0xFF7E8CE0)

    fun danger(isDark: Boolean): Color = if (isDark) DangerDark else Danger
    fun success(isDark: Boolean): Color = if (isDark) SuccessDark else Success
    fun warning(isDark: Boolean): Color = if (isDark) WarningDark else Warning
    fun info(isDark: Boolean): Color = if (isDark) InfoDark else Info

    // 仪表盘基础色
    val Ink = Color(0xFF101215)
    val Panel = Color(0xFF171A1F)
    val Rule = Color(0xFF262B33)
    val WarmText = Color(0xFFE7E4DE)
    val Mute = Color(0xFF8A9099)
    val Brass = Color(0xFFC8A24B)

    // 代码语法高亮色
    val CodeKeywordDark = Color(0xFFC792EA)
    val CodeKeywordLight = Color(0xFF7C3AED)
    val CodeStringDark = Color(0xFFA5D6A7)
    val CodeStringLight = Color(0xFF15803D)
    val CodeCommentDark = Color(0xFF7F8C9B)
    val CodeCommentLight = Color(0xFF6B7280)
    val CodeNumberDark = Color(0xFFF78C6C)
    val CodeNumberLight = Color(0xFFD97706)

    // 遮罩与叠加层
    val ScrimHeavy = Color(0xEB000000)
    val ScrimDark = Color(0xCC000000)
    val ScrimMedium = Color(0x73000000)
    val OverlayBorder = Color(0x33FFFFFF)
    val OverlayTextMuted = Color(0x99FFFFFF)
    val OverlayTextSub = Color(0xBBFFFFFF)
    val OverlayChipBg = Color(0x26FFFFFF)
    val OverlayChipBorder = Color(0x22FFFFFF)
    val OverlayActionBg = Color(0x24FFFFFF)

    val radii = Radii()
    val spacings = Spacings()
}

data class Radii(
    val panel: Dp = 24.dp,
    val chip: Dp = 16.dp,
    val tag: Dp = 12.dp,
)

data class Spacings(
    val xs: Dp = 4.dp,
    val sm: Dp = 8.dp,
    val md: Dp = 12.dp,
    val lg: Dp = 16.dp,
)
