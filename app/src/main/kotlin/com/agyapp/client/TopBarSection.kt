package com.agyapp.client

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itos.coui.icons.CouiIcons
import com.itos.coui.menu.CouiMenuItem
import com.itos.coui.menu.Menu
import com.itos.coui.shape.CouiShape
import com.itos.coui.theme.CouiTheme

/**
 * 顶栏：一行三段式。
 * 左＝抽屉圆钮；中＝会话胶囊（标题 + 模型名，点开换模型）；右＝额度小胶囊 + 更多圆钮。
 * 不再有 30sp 大字标题，也不再单独占一行放额度。
 */
@Composable
internal fun ChatTopBarSection(
    modifier: Modifier = Modifier,
    title: String,
    modelName: String,
    quotaText: String,
    dark: Boolean,
    showTopMenu: Boolean,
    onOpenDrawer: () -> Unit,
    onOpenModelPicker: () -> Unit,
    onShowTopMenuChange: (Boolean) -> Unit,
    onNewSession: () -> Unit,
    onOpenTerminal: () -> Unit,
    onOpenBrowser: () -> Unit,
    onOpenQuotaSheet: () -> Unit,
) {
    val cs = CouiTheme.colorScheme
    Column(
        modifier
            .fillMaxWidth()
            .background(cs.background)
            .statusBarsPadding(),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(60.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BarRoundButton(
                icon = CouiIcons.Outlined.ListFilter,
                description = "会话抽屉",
                tint = cs.onSurface,
                background = cs.surface.copy(alpha = 0.55f),
                onClick = onOpenDrawer,
            )
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.Center,
            ) {
                SessionPill(
                    title = title,
                    modelName = modelName,
                    onClick = onOpenModelPicker,
                )
            }
            QuotaPill(
                quotaText = quotaText,
                modelName = modelName,
                dark = dark,
                onClick = onOpenQuotaSheet,
            )
            Spacer(Modifier.width(6.dp))
            Box {
                BarRoundButton(
                    icon = CouiIcons.Outlined.More,
                    description = "更多",
                    tint = cs.onSurface,
                    background = cs.surface.copy(alpha = 0.55f),
                    onClick = { onShowTopMenuChange(true) },
                )
                Menu(
                    expanded = showTopMenu,
                    onDismissRequest = { onShowTopMenuChange(false) },
                    items = listOf(
                        CouiMenuItem(onNewSession, "新建对话"),
                        CouiMenuItem(onOpenTerminal, "打开终端"),
                        CouiMenuItem(onOpenBrowser, "打开浏览器"),
                    ),
                    onItemClick = {
                        onShowTopMenuChange(false)
                        it.value()
                    },
                )
            }
        }
    }
}

/** 会话胶囊：第一行标题，第二行模型名 + 下拉箭头，整块点击打开模型选择。 */
@Composable
private fun SessionPill(
    title: String,
    modelName: String,
    onClick: () -> Unit,
) {
    val cs = CouiTheme.colorScheme
    Column(
        modifier = Modifier
            .clip(CouiShape(20.dp, 3f))
            .background(cs.surface.copy(alpha = 0.92f))
            .clickable { onClick() }
            .padding(horizontal = 18.dp, vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = title.ifBlank { "新对话" },
            fontSize = 17.sp,
            fontWeight = FontWeight.SemiBold,
            color = cs.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = modelName.ifBlank { "选择模型" },
                fontSize = 12.sp,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(
                imageVector = CouiIcons.Outlined.Next,
                contentDescription = null,
                tint = cs.onSurfaceVariant.copy(alpha = 0.85f),
                modifier = Modifier
                    .size(12.dp)
                    .graphicsLayer { rotationZ = 90f },
            )
        }
    }
}

/** 额度小胶囊：一个状态点 + 百分比，只显示当前模型所属档位那条额度。 */
@Composable
private fun QuotaPill(
    quotaText: String,
    modelName: String,
    dark: Boolean,
    onClick: () -> Unit,
) {
    val cs = CouiTheme.colorScheme
    val quota = remember(quotaText, modelName) { parseQuota(quotaText, modelName) }
    val dotColor = when {
        quota == null -> cs.onSurfaceVariant.copy(alpha = 0.5f)
        quota >= 50 -> ThemeTokens.success(dark)
        quota >= 20 -> ThemeTokens.warning(dark)
        else -> ThemeTokens.danger(dark)
    }
    Row(
        modifier = Modifier
            .clip(CouiShape(16.dp, 3f))
            .background(cs.surface)
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(dotColor),
        )
        Text(
            text = if (quota == null) "--" else "$quota%",
            fontSize = 12.sp,
            color = if (quota == null) cs.onSurfaceVariant else cs.onSurface,
            maxLines = 1,
        )
    }
}

/** 圆底图标按钮：视觉 40dp，触控区 48dp。 */
@Composable
private fun BarRoundButton(
    icon: ImageVector,
    description: String,
    tint: Color,
    background: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable { onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(background),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = description,
                tint = tint,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/**
 * 从 `G 69% · C 78%` 里取当前模型对应那一条：Gemini 取 G，Claude/GPT 取 C；
 * 缺一侧时回落到存在的那条。解析不到就返回 null（显示 `--`）。
 */
internal fun parseQuota(quotaText: String, modelName: String): Int? {
    val g = Regex("G\\s*(\\d+)%").find(quotaText)?.groupValues?.get(1)?.toIntOrNull()
    val c = Regex("C\\s*(\\d+)%").find(quotaText)?.groupValues?.get(1)?.toIntOrNull()
    val low = modelName.lowercase()
    val preferClaude = low.contains("claude") || low.contains("gpt") || low.contains("sonnet") || low.contains("opus")
    return if (preferClaude) c ?: g else g ?: c
}
