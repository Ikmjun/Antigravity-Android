package com.agyapp.client

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.itos.coui.dialog.CouiDialogDefaults
import com.itos.coui.theme.CouiTheme

/**
 * COUI 体系里的破坏性 / 错误色。
 *
 * `MaterialTheme.colorScheme.error` 是 Material 调色板，跟本应用的 COUI 主题不是一套颜色，
 * 混用会出现「同一个界面两种红」。这里统一取 COUI 弹窗组件自身的 destructive 语义色
 * （浅色 #DB382C / 深色 #FF6C61）。
 */
internal val CouiDestructive: Color
    @Composable get() = CouiDialogDefaults.themeColors(CouiTheme.isDark).destructive
