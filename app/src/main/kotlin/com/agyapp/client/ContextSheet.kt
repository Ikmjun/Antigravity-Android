package com.agyapp.client
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

import android.view.Surface
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itos.coui.button.Button
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.sheet.BottomSheet
import com.itos.coui.shape.CouiShape
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme


@Composable
internal fun ContextStatsCard(s: AgySession, onDismiss: () -> Unit) {
    val cs = CouiTheme.colorScheme
    val limit = s.contextLimit.coerceAtLeast(1)
    val ratio = (s.contextUsed.toFloat() / limit.toFloat()).coerceIn(0f, 1f)
    val pct = (ratio * 100).toInt()
    val warn = pct >= 75
    val barColor = if (warn) CouiDestructive else cs.accent
    val userRounds = s.turns.count { it.role == Role.User }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .clip(CouiShape(24.dp, 3f))
                .background(cs.card)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {},
                )
                .padding(20.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "上下文与会话统计",
                    kind = CouiTextKind.TopBar,
                    color = cs.onSurface,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = "${pct}%",
                    kind = CouiTextKind.ItemSummary,
                    color = barColor,
                    modifier = Modifier
                        .clip(CouiShape(10.dp, 3f))
                        .background(barColor.copy(alpha = 0.14f))
                        .padding(horizontal = 10.dp, vertical = 3.dp),
                )
            }
            Spacer(Modifier.height(14.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(CircleShape)
                    .background(cs.outlineVariant.copy(alpha = 0.35f)),
            ) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(ratio.coerceAtLeast(if (s.contextUsed > 0) 0.03f else 0f))
                        .clip(CircleShape)
                        .background(barColor),
                )
            }
            Spacer(Modifier.height(16.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(CouiShape(16.dp, 3f))
                    .background(cs.card)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ContextStatRow("Token 用量", "${s.contextUsed / 1000}k / ${limit / 1000}k", if (warn) barColor else cs.onSurface)
                ContextStatRow("当前模型", formatModelLabel(s.model, s.modelDisplayNames), cs.onSurface)
                ContextStatRow("工作区", s.work.label, cs.onSurface)
                ContextStatRow("消息轮数", "${s.turns.size} 条（${userRounds} 轮）", cs.onSurface)
            }
            Spacer(Modifier.height(18.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    text = "关闭",
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                )
                Button(
                    text = if (s.running) "运行中" else "一键压缩上下文",
                    style = CouiButtonStyle.Primary,
                    onClick = {
                        if (!s.running) {
                            s.compactCurrent()
                            onDismiss()
                        }
                    },
                    modifier = Modifier.weight(1.4f),
                )
            }
        }
    }
}

@Composable
internal fun ContextStatRow(label: String, value: String, valueColor: Color) {
    val cs = CouiTheme.colorScheme
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            kind = CouiTextKind.GroupFooter,
            color = cs.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = value,
            kind = CouiTextKind.ItemSummary,
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}


@Composable
internal fun QuotaBottomSheet(
    visible: androidx.compose.runtime.MutableState<Boolean>,
    quotaText: String,
    detail: QuotaDetail = QuotaDetail(),
    onRefresh: (onDone: () -> Unit) -> Unit,
) {
    val cs = CouiTheme.colorScheme
    val isDark = androidx.compose.foundation.isSystemInDarkTheme()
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
        sheetHeight = 460.dp,
        showDragHandle = true,
        material = null,
        titleContent = {
            Text(
                text = "会员额度",
                kind = CouiTextKind.SheetTitle,
                color = cs.onSurface,
            )
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(cs.surface)
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            QuotaGroupCard(
                title = "Claude / GPT 模型组",
                fiveHourPct = detail.claude5hPct,
                fiveHourReset = detail.claude5hReset,
                weeklyPct = cWeekly,
                weeklyReset = detail.claudeWeeklyReset,
                isDark = isDark,
            )
            QuotaGroupCard(
                title = "Gemini 模型组",
                fiveHourPct = detail.gemini5hPct,
                fiveHourReset = detail.gemini5hReset,
                weeklyPct = gWeekly,
                weeklyReset = detail.geminiWeeklyReset,
                isDark = isDark,
            )
            Spacer(Modifier.weight(1f))
            Button(
                text = if (refreshing) "刷新中…" else "刷新",
                style = CouiButtonStyle.Primary,
                onClick = {
                    if (!refreshing) {
                        refreshing = true
                        onRefresh { refreshing = false }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp),
            )
        }
    }
}

@Composable
private fun QuotaGroupCard(
    title: String,
    fiveHourPct: Int?,
    fiveHourReset: String,
    weeklyPct: Int?,
    weeklyReset: String,
    isDark: Boolean,
) {
    val cs = CouiTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(CouiShape(ThemeTokens.radii.chip, 3f))
            .background(cs.background)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = title,
            kind = CouiTextKind.ItemTitle,
            color = cs.onSurface,
        )
        QuotaProgressRow(
            label = "5 小时刷新额度",
            resetHint = fiveHourReset,
            pct = fiveHourPct,
            isDark = isDark,
        )
        QuotaProgressRow(
            label = "每周总额度",
            resetHint = weeklyReset,
            pct = weeklyPct,
            isDark = isDark,
        )
    }
}

@Composable
internal fun QuotaProgressRow(
    label: String,
    resetHint: String = "",
    pct: Int?,
    isDark: Boolean = false,
) {
    val cs = CouiTheme.colorScheme
    val barColor = when {
        pct == null -> cs.accent
        pct >= 50 -> ThemeTokens.success(isDark)
        pct >= 20 -> ThemeTokens.warning(isDark)
        else -> ThemeTokens.danger(isDark)
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = label,
                kind = CouiTextKind.ItemSummary,
                color = cs.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            if (resetHint.isNotBlank()) {
                Text(
                    text = resetHint,
                    kind = CouiTextKind.GroupFooter,
                    color = cs.onSurfaceVariant,
                )
            }
            Text(
                text = if (pct != null) "$pct%" else "--",
                kind = CouiTextKind.ItemTitle,
                color = if (pct != null) barColor else cs.onSurfaceVariant,
            )
        }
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
                        .background(barColor),
                )
            }
        }
    }
}

