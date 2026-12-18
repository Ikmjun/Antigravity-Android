package com.agyapp.client

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.itos.coui.layout.Divider
import com.itos.coui.layout.Group
import com.itos.coui.layout.Item
import com.itos.coui.sheet.BottomSheet
import com.itos.coui.sheet.CouiSheetButton
import com.itos.coui.shape.CouiShape
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme

/** 会员额度面板：COUI BottomSheet + Group/Item，刷新按钮放在面板顶栏右侧。 */
@Composable
internal fun QuotaBottomSheet(
    visible: androidx.compose.runtime.MutableState<Boolean>,
    quotaText: String,
    detail: QuotaDetail = QuotaDetail(),
    onRefresh: (onDone: () -> Unit) -> Unit,
) {
    val cs = CouiTheme.colorScheme
    val isDark = CouiTheme.isDark
    var refreshing by remember { mutableStateOf(false) }
    val fallbackGemini = remember(quotaText) {
        Regex("G\\s*(\\d+)%").find(quotaText)?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(0, 100)
    }
    val fallbackClaude = remember(quotaText) {
        Regex("C\\s*(\\d+)%").find(quotaText)?.groupValues?.get(1)?.toIntOrNull()?.coerceIn(0, 100)
    }
    val cWeekly = detail.claudeWeeklyPct ?: fallbackClaude
    val gWeekly = detail.geminiWeeklyPct ?: fallbackGemini

    BottomSheet(
        visible = visible,
        onDismissRequest = { visible.value = false },
        showDragHandle = true,
        material = null,
        titleContent = {
            Text(
                text = "会员额度",
                kind = CouiTextKind.SheetTitle,
                color = cs.onSurface,
            )
        },
        trailingButton = CouiSheetButton(
            label = if (refreshing) "刷新中…" else "刷新",
            enabled = !refreshing,
            onClick = {
                if (!refreshing) {
                    refreshing = true
                    onRefresh { refreshing = false }
                }
            },
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 24.dp),
        ) {
            QuotaGroup(
                title = "Claude / GPT 模型组",
                fiveHourPct = detail.claude5hPct,
                fiveHourReset = detail.claude5hReset,
                weeklyPct = cWeekly,
                weeklyReset = detail.claudeWeeklyReset,
                isDark = isDark,
                // CLI 对当前套餐不含的模型组也会返回 100%，但两个重置时间都为空
                unavailable = detail.claude5hReset.isBlank() && detail.claudeWeeklyReset.isBlank(),
            )
            QuotaGroup(
                title = "Gemini 模型组",
                fiveHourPct = detail.gemini5hPct,
                fiveHourReset = detail.gemini5hReset,
                weeklyPct = gWeekly,
                weeklyReset = detail.geminiWeeklyReset,
                isDark = isDark,
                unavailable = detail.gemini5hReset.isBlank() && detail.geminiWeeklyReset.isBlank(),
            )
        }
    }
}

/** 一组模型额度：COUI Group 卡片，内含 5 小时与每周两条。 */
@Composable
private fun QuotaGroup(
    title: String,
    fiveHourPct: Int?,
    fiveHourReset: String,
    weeklyPct: Int?,
    weeklyReset: String,
    isDark: Boolean,
    unavailable: Boolean = false,
) {
    if (unavailable) {
        // 当前套餐不含该模型组：只显示一句说明，不再画两个无意义的 100%
        Group(title = title) {
            Item(
                title = {
                    Text(
                        text = "当前套餐不包含此模型组",
                        kind = CouiTextKind.ItemSummary,
                        color = CouiTheme.colorScheme.onSurfaceVariant,
                    )
                },
            )
        }
        return
    }
    Group(title = title) {
        QuotaItem(
            label = "5 小时刷新额度",
            resetHint = fiveHourReset,
            pct = fiveHourPct,
            isDark = isDark,
        )
        Divider()
        QuotaItem(
            label = "每周总额度",
            resetHint = weeklyReset,
            pct = weeklyPct,
            isDark = isDark,
        )
    }
}

/** 单条额度：COUI Item，左侧标题与重置时间，右侧百分比，下方进度条。 */
@Composable
private fun QuotaItem(
    label: String,
    resetHint: String,
    pct: Int?,
    isDark: Boolean,
) {
    val cs = CouiTheme.colorScheme
    val barColor = when {
        pct == null -> cs.accent
        pct >= 50 -> ThemeTokens.success(isDark)
        pct >= 20 -> ThemeTokens.warning(isDark)
        else -> ThemeTokens.danger(isDark)
    }
    Item(
        title = {
            Text(text = label, kind = CouiTextKind.ItemTitle, color = cs.onSurface)
        },
        summary = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (resetHint.isNotBlank()) {
                    Text(text = resetHint, kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
                }
                QuotaBar(pct = pct, color = barColor)
            }
        },
        trailing = {
            Text(
                text = if (pct != null) "$pct%" else "--",
                kind = CouiTextKind.ItemTitle,
                color = if (pct != null) barColor else cs.onSurfaceVariant,
            )
        },
    )
}

/** 额度进度条：圆角轨道 + 按剩余百分比填充。 */
@Composable
private fun QuotaBar(pct: Int?, color: Color) {
    val cs = CouiTheme.colorScheme
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(6.dp)
            .clip(CouiShape(3.dp, 3f))
            .background(cs.outlineVariant.copy(alpha = 0.35f)),
    ) {
        if (pct != null && pct > 0) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth((pct / 100f).coerceAtLeast(0.03f))
                    .clip(CouiShape(3.dp, 3f))
                    .background(color),
            )
        }
    }
}
