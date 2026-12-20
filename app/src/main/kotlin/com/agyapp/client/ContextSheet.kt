package com.agyapp.client

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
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

/**
 * 额度面板：COUI BottomSheet + Group/Item，刷新按钮放在面板顶栏右侧。
 * 内容跟着当前 AI 后端走（[backendId]）：
 *  - agy：Gemini / Claude·GPT 两个模型组 + 近 7 天趋势（沿用原样）；
 *  - codex：ChatGPT 套餐的 5 小时 + 每周余量（codex app-server account/rateLimits/read）；
 *  - 其它后端：说明「不提供额度查询」。
 */
@Composable
internal fun QuotaBottomSheet(
    visible: androidx.compose.runtime.MutableState<Boolean>,
    quotaText: String,
    detail: QuotaDetail = QuotaDetail(),
    backendId: String = Backends.DEFAULT_ID,
    note: String = "",
    onRefresh: (onDone: () -> Unit) -> Unit,
) {
    val ctx = LocalContext.current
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
    val backendLabel = remember(backendId) {
        Backends.allSpecs(ctx).firstOrNull { it.id == backendId }?.label ?: backendId
    }

    BottomSheet(
        visible = visible,
        onDismissRequest = { visible.value = false },
        showDragHandle = true,
        material = null,
        titleContent = {
            Text(
                text = when (backendId) {
                    Backends.DEFAULT_ID -> "会员额度"
                    "codex" -> "Codex 额度"
                    "claude" -> "Claude 额度"
                    else -> "额度"
                },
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
            when (backendId) {
                Backends.DEFAULT_ID -> {
                    QuotaGroup(
                        title = "Claude / GPT 模型组",
                        fiveHourPct = detail.claude5hPct,
                        fiveHourReset = detail.claude5hReset,
                        weeklyPct = cWeekly,
                        weeklyReset = detail.claudeWeeklyReset,
                        isDark = isDark,
                        // 套餐不含该模型组时，CLI usage 根本不会输出这一组的行（pct 为 null）
                        unavailable = detail.claude5hPct == null && cWeekly == null,
                    )
                    QuotaGroup(
                        title = "Gemini 模型组",
                        fiveHourPct = detail.gemini5hPct,
                        fiveHourReset = detail.gemini5hReset,
                        weeklyPct = gWeekly,
                        weeklyReset = detail.geminiWeeklyReset,
                        isDark = isDark,
                        unavailable = detail.gemini5hPct == null && gWeekly == null,
                    )
                    QuotaTrendGroup()
                }
                "codex" -> {
                    val hasCodex = detail.codex5hPct != null || detail.codexWeeklyPct != null
                    if (hasCodex) {
                        val title = if (detail.codexPlan.isNotBlank()) {
                            "Codex（ChatGPT ${codexPlanLabel(detail.codexPlan)} 套餐）"
                        } else "Codex（ChatGPT 套餐）"
                        QuotaGroup(
                            title = title,
                            fiveHourPct = detail.codex5hPct,
                            fiveHourReset = detail.codex5hReset,
                            weeklyPct = detail.codexWeeklyPct,
                            weeklyReset = detail.codexWeeklyReset,
                            isDark = isDark,
                        )
                    } else {
                        Group(title = "Codex（ChatGPT 套餐）") {
                            Item(
                                title = {
                                    Text(
                                        text = "暂无额度数据，点右上角「刷新」重新获取（需已用 ChatGPT 账号登录 Codex）",
                                        kind = CouiTextKind.ItemSummary,
                                        color = cs.onSurfaceVariant,
                                    )
                                },
                            )
                        }
                    }
                    Group(
                        title = "说明",
                        footer = "数据来自 codex app-server 的账号限额（account/rateLimits/read）；左侧百分比为「剩余」额度，5 小时窗口滚动刷新、每周窗口按自然周重置。",
                    ) {
                        Item(
                            title = {
                                Text(
                                    text = "当前后端：$backendLabel",
                                    kind = CouiTextKind.ItemSummary,
                                    color = cs.onSurfaceVariant,
                                )
                            },
                        )
                    }
                }
                "claude" -> {
                    val hasCc = detail.cc5hPct != null || detail.ccWeeklyPct != null
                    if (hasCc) {
                        QuotaGroup(
                            title = "Claude（订阅）",
                            fiveHourPct = detail.cc5hPct,
                            fiveHourReset = detail.cc5hReset,
                            weeklyPct = detail.ccWeeklyPct,
                            weeklyReset = detail.ccWeeklyReset,
                            isDark = isDark,
                        )
                        if (detail.ccSonnetWeeklyPct != null) {
                            Group(title = "Claude Sonnet 每周") {
                                QuotaItem(
                                    label = "Sonnet 每周额度",
                                    resetHint = detail.ccWeeklyReset,
                                    pct = detail.ccSonnetWeeklyPct,
                                    isDark = isDark,
                                )
                            }
                        }
                    } else {
                        Group(title = "Claude（订阅）") {
                            Item(
                                title = {
                                    Text(
                                        text = note.ifBlank { "暂无额度数据，点右上角「刷新」重新获取" },
                                        kind = CouiTextKind.ItemSummary,
                                        color = cs.onSurfaceVariant,
                                    )
                                },
                            )
                        }
                    }
                    Group(
                        title = "说明",
                        footer = "数据来自 Claude 订阅用量接口（api.anthropic.com/api/oauth/usage，与 claude CLI 的 /usage 同源）；左侧百分比为「剩余」额度，5 小时窗口为会话限额、每周窗口为周全局限额。只有用 Claude 订阅登录（浏览器登录）才有这份数据，API Key 按量计费没有订阅额度。",
                    ) {
                        Item(
                            title = {
                                Text(
                                    text = "当前后端：$backendLabel",
                                    kind = CouiTextKind.ItemSummary,
                                    color = cs.onSurfaceVariant,
                                )
                            },
                        )
                    }
                }
                else -> {
                    Group(
                        title = "$backendLabel 不提供额度查询",
                        footer = "目前 Antigravity（agy）、Codex、Claude Code 三个后端提供额度查询；其余后端按 API Key / 订阅方式计费，可到对应提供方控制台查看用量。",
                    ) {
                        Item(
                            title = {
                                Text(
                                    text = "当前后端：$backendLabel，暂无额度信息",
                                    kind = CouiTextKind.ItemSummary,
                                    color = cs.onSurfaceVariant,
                                )
                            },
                        )
                    }
                }
            }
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


/** 近 7 天额度变化：用 Canvas 画两条每周余量折线（Gemini / Claude·GPT）。 */
@Composable
private fun QuotaTrendGroup() {
    val ctx = LocalContext.current
    val cs = CouiTheme.colorScheme
    val dark = CouiTheme.isDark
    val history = remember { QuotaStore.loadHistory(ctx) }
    val now = remember { System.currentTimeMillis() }
    val week = 7L * 24 * 3600 * 1000
    val pts = remember(history) { history.filter { it.t >= now - week } }
    val geminiColor = cs.accent
    val claudeColor = ThemeTokens.success(dark)
    val grid = cs.outlineVariant.copy(alpha = 0.35f)

    Group(
        title = "近 7 天额度变化",
        footer = if (pts.size < 2) "记录还不多，多刷新几次额度后会画出趋势" else "纵轴为每周剩余额度（0–100%），横轴为最近 7 天",
    ) {
        if (pts.isEmpty()) {
            Item(
                title = {
                    Text(
                        text = "暂无额度记录",
                        kind = CouiTextKind.ItemSummary,
                        color = cs.onSurfaceVariant,
                    )
                },
            )
        } else {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(110.dp),
                ) {
                    val w = size.width
                    val h = size.height
                    // 0/25/50/75/100 五条参考线
                    for (i in 0..4) {
                        val y = h * i / 4f
                        drawLine(grid, Offset(0f, y), Offset(w, y), strokeWidth = 1f)
                    }
                    val start = now - week
                    fun xOf(t: Long) = ((t - start).toFloat() / week.toFloat()).coerceIn(0f, 1f) * w
                    fun yOf(p: Int) = h * (1f - p.coerceIn(0, 100) / 100f)

                    fun drawSeries(values: List<Pair<Long, Int>>, color: Color) {
                        if (values.isEmpty()) return
                        val path = Path()
                        values.forEachIndexed { i, (t, p) ->
                            val x = xOf(t)
                            val y = yOf(p)
                            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                        }
                        drawPath(path, color, style = Stroke(width = 2.2.dp.toPx(), cap = StrokeCap.Round))
                        values.forEach { (t, p) ->
                            drawCircle(color, radius = 2.6.dp.toPx(), center = Offset(xOf(t), yOf(p)))
                        }
                    }
                    drawSeries(pts.mapNotNull { p -> p.gWeekly?.let { p.t to it } }, geminiColor)
                    drawSeries(pts.mapNotNull { p -> p.cWeekly?.let { p.t to it } }, claudeColor)
                }
                androidx.compose.foundation.layout.Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    TrendLegend(geminiColor, "Gemini 每周")
                    if (pts.any { it.cWeekly != null }) TrendLegend(claudeColor, "Claude / GPT 每周")
                }
            }
        }
    }
}

@Composable
private fun TrendLegend(color: Color, label: String) {
    val cs = CouiTheme.colorScheme
    androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Box(
            Modifier
                .size(8.dp)
                .clip(CouiShape(4.dp, 2f))
                .background(color),
        )
        androidx.compose.foundation.layout.Spacer(Modifier.width(6.dp))
        Text(text = label, kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
    }
}

/** 把 Codex 的 planType（plus / pro / team / free …）翻成中文套餐名。 */
private fun codexPlanLabel(plan: String): String = when (plan.trim().lowercase()) {
    "free" -> "Free"
    "plus" -> "Plus"
    "pro" -> "Pro"
    "team" -> "Team"
    "business" -> "Business"
    "enterprise" -> "Enterprise"
    "edu" -> "Edu"
    else -> plan.trim()
}
