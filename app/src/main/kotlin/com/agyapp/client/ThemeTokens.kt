package com.agyapp.client

import androidx.annotation.ColorInt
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

    // 深色主题柔和变体（降一档饱和度，避免刺眼）
    val DangerDark = Color(0xFFEF5350)
    val SuccessDark = Color(0xFF66BB6A)
    val WarningDark = Color(0xFFFFCA58)
    val InfoDark = Color(0xFF7E8CE0)

    // 深色卡片容器色（#1C1C1E 级，避免浅灰底配白字）
    val DarkCardSurface = Color(0xFF1C1C1E)
    val DarkTextPrimary = Color(0xFFF2F2F5)

    fun danger(isDark: Boolean): Color = if (isDark) DangerDark else Danger
    fun success(isDark: Boolean): Color = if (isDark) SuccessDark else Success
    fun warning(isDark: Boolean): Color = if (isDark) WarningDark else Warning
    fun info(isDark: Boolean): Color = if (isDark) InfoDark else Info
    fun cardBg(isDark: Boolean, lightFallback: Color): Color = if (isDark) DarkCardSurface else lightFallback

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
    val CodeFunctionDark = Color(0xFF82AAFF)
    val CodeFunctionLight = Color(0xFF2563EB)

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

    /** Android 原生 View（RunService / OverlayController）使用的 @ColorInt 常量。 */
    object ViewColors {
        @ColorInt const val PILL_BG: Int = 0xEB18191C.toInt()
        @ColorInt const val OVERLAY_CARD_BG: Int = 0xF5171A1F.toInt()
        @ColorInt const val BTN_DARK_BG: Int = 0xFF2B2D31.toInt()
        @ColorInt const val RULE_BG: Int = 0xFF262B33.toInt()
        @ColorInt const val BRASS: Int = 0xFFC8A24B.toInt()
        @ColorInt const val TEXT_LIGHT: Int = 0xFFF1EFEA.toInt()
        @ColorInt const val TEXT_WARM: Int = 0xFFE7E4DE.toInt()
        @ColorInt const val TEXT_MUTED: Int = 0xFFB6BCC6.toInt()
        @ColorInt const val TEXT_INK: Int = 0xFF101215.toInt()
        @ColorInt const val ALLOW_GREEN: Int = 0xFF66BB6A.toInt()
        @ColorInt const val DENY_RED: Int = 0xFFE53935.toInt()
    }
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
