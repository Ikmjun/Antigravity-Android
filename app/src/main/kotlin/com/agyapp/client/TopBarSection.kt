package com.agyapp.client

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.itos.coui.icons.CouiIcons
import com.itos.coui.menu.CouiMenuItem
import com.itos.coui.menu.Menu
import com.itos.coui.shape.CouiCapsuleShape
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme
import com.itos.coui.topappbar.CouiTopAppBarButtonDefaults
import com.itos.coui.topappbar.CouiTopAppBarDefaults
import com.itos.coui.topappbar.TopAppBarButton
import com.itos.coui.topappbar.TopAppBarSurface

/** `CouiTopAppBarDefaults.horizontalPadding`（12dp）在库里是 internal，这里按其值复刻。 */
private val TopBarHorizontalPadding = 12.dp

/**
 * 顶栏：套 COUI `TopAppBarSurface`（渐进模糊 + 渐变由库负责），内部用 COUI 的
 * 高度 / 水平边距 / 标题排版 token 自排一行。
 *
 * 左＝抽屉按钮；中＝会话胶囊（标题 + 模型名，点开换模型）；右＝更多菜单。
 * 额度不再占独立胶囊，收进「更多」菜单里（`账号额度 · G 3% · C 78%`）。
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
    val titleStyle = CouiTopAppBarDefaults.titleTextStyle()
    Box(
        modifier = modifier
            .fillMaxWidth()
            // COUI 的渐进模糊在本机只走了渐变、实际遮罩很弱，正文一滚过来就压在标题上变成叠字。
            // 这里补一层页面同色实底，只在最后 10dp 渐隐：既不透字，也不会出现"被切一刀"的硬边。
            .drawBehind {
                val fade = 10.dp.toPx().coerceAtMost(size.height)
                val solid = size.height - fade
                drawRect(cs.background, size = Size(size.width, solid))
                if (fade > 0f) {
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(cs.background, cs.background.copy(alpha = 0f)),
                            startY = solid,
                            endY = size.height,
                        ),
                        topLeft = Offset(0f, solid),
                        size = Size(size.width, fade),
                    )
                }
            },
    ) {
    TopAppBarSurface(
        modifier = Modifier.fillMaxWidth(),
        gradientColor = cs.background,
        useCouiBlur = true,
        dark = dark,
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(CouiTopAppBarDefaults.windowInsets)
                .height(CouiTopAppBarDefaults.height)
                .padding(horizontal = TopBarHorizontalPadding),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChatBarButton(
                icon = CouiIcons.Outlined.ListFilter,
                description = "会话抽屉",
                dark = dark,
                onClick = onOpenDrawer,
            )
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart,
            ) {
                SessionPill(
                    title = title,
                    modelName = modelName,
                    titleStyle = titleStyle,
                    onClick = onOpenModelPicker,
                )
            }
            Box {
                ChatBarButton(
                    icon = CouiIcons.Outlined.More,
                    description = "更多",
                    dark = dark,
                    onClick = { onShowTopMenuChange(true) },
                )
                Menu(
                    expanded = showTopMenu,
                    onDismissRequest = { onShowTopMenuChange(false) },
                    items = listOf(
                        CouiMenuItem(onNewSession, "新建对话"),
                        CouiMenuItem(onOpenTerminal, "打开终端"),
                        CouiMenuItem(onOpenBrowser, "打开浏览器"),
                        CouiMenuItem(
                            onOpenQuotaSheet,
                            "账号额度 · ${quotaText.ifBlank { "读取中…" }}",
                            dividerBefore = true,
                        ),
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
}

/**
 * 顶栏圆钮：API 34+ 直接用 COUI `TopAppBarButton`（自带两层混色材质、边光与按压反馈）；
 * 低版本退到同形状的轻量按钮，避免 `@RequiresApi(34)` 的崩溃。
 */
@Composable
private fun ChatBarButton(
    icon: ImageVector,
    description: String,
    dark: Boolean,
    onClick: () -> Unit,
) {
    val cs = CouiTheme.colorScheme
    if (Build.VERSION.SDK_INT >= 34) {
        TopAppBarButton(
            onClick = onClick,
            style = CouiTopAppBarButtonDefaults.style(dark = dark),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = description,
                tint = Color.Unspecified,
                modifier = Modifier.size(20.dp),
            )
        }
    } else {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CouiCapsuleShape)
                .background(cs.surface.copy(alpha = 0.55f))
                .clickable { onClick() },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = description,
                tint = Color.Unspecified,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}

/** 会话胶囊：标题走 COUI 顶栏排版 token（18sp），模型名走 GroupFooter（12sp）。 */
@Composable
private fun SessionPill(
    title: String,
    modelName: String,
    titleStyle: androidx.compose.ui.text.TextStyle,
    onClick: () -> Unit,
) {
    val cs = CouiTheme.colorScheme
    // COUI 顶栏标题是「左对齐标题 + 次行说明」，不用居中胶囊底：
    // 胶囊又宽又高、半透明还会让正文滚过时透出字
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(vertical = 2.dp),
        horizontalAlignment = Alignment.Start,
    ) {
        BasicText(
            text = title.ifBlank { "新对话" },
            style = titleStyle.copy(color = cs.onSurface),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = modelName.ifBlank { "选择模型" },
                kind = CouiTextKind.GroupFooter,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(
                imageVector = CouiIcons.Outlined.Next,
                contentDescription = null,
                tint = cs.onSurfaceVariant.copy(alpha = 0.85f),
                modifier = Modifier
                    .size(16.dp)
                    .graphicsLayer { rotationZ = 90f },
            )
        }
    }
}
