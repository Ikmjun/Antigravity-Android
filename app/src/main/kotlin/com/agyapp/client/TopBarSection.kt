package com.agyapp.client

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itos.coui.icons.CouiIcons
import com.itos.coui.menu.CouiMenuItem
import com.itos.coui.menu.Menu
import com.itos.coui.shape.CouiShape
import com.itos.coui.theme.CouiTheme
import com.itos.coui.topappbar.CouiTopAppBarDefaults
import com.itos.coui.topappbar.TopAppBar
import com.itos.coui.topappbar.TopAppBarButton

@Composable
internal fun ChatTopBarSection(
    modifier: Modifier = Modifier,
    title: String,
    quotaText: String,
    dark: Boolean,
    showTopMenu: Boolean,
    onOpenDrawer: () -> Unit,
    onShowTopMenuChange: (Boolean) -> Unit,
    onNewSession: () -> Unit,
    onOpenTerminal: () -> Unit,
    onOpenBrowser: () -> Unit,
    onOpenQuotaSheet: () -> Unit,
) {
    val cs = CouiTheme.colorScheme
    // 顶栏整体铺实色底：消息列表滚动时会穿过 Scaffold 的 contentPadding 区域，
    // 第二行（额度胶囊那一行）若透明，正文就会从胶囊周围透上来，看起来像"胶囊浮在正文上"。
    Column(
        modifier
            .fillMaxWidth()
            .background(cs.background),
    ) {
        TopAppBar(
            colors = CouiTopAppBarDefaults.colors(
                backgroundColor = cs.background,
                dark = dark,
            ),
            title = {
                ScreenTitle(
                    text = title,
                    modifier = Modifier.clickable { onOpenDrawer() },
                )
            },
            navigationIcon = {
                if (Build.VERSION.SDK_INT >= 34) {
                    TopAppBarButton(onClick = onOpenDrawer) {
                        Icon(
                            imageVector = CouiIcons.Outlined.ListFilter,
                            contentDescription = "会话抽屉",
                            tint = cs.onSurface,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                } else {
                    Box(
                        Modifier
                            .clip(CircleShape)
                            .clickable { onOpenDrawer() }
                            .padding(8.dp),
                    ) {
                        Icon(
                            imageVector = CouiIcons.Outlined.ListFilter,
                            contentDescription = "会话抽屉",
                            tint = cs.onSurface,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
            },
            actions = {
                Box {
                    if (Build.VERSION.SDK_INT >= 34) {
                        TopAppBarButton(onClick = { onShowTopMenuChange(true) }) {
                            Icon(
                                imageVector = CouiIcons.Outlined.More,
                                contentDescription = "更多",
                                tint = cs.onSurface,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    } else {
                        Box(
                            Modifier
                                .clip(CircleShape)
                                .clickable { onShowTopMenuChange(true) }
                                .padding(8.dp),
                        ) {
                            Icon(
                                imageVector = CouiIcons.Outlined.More,
                                contentDescription = "更多",
                                tint = cs.onSurface,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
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
                Spacer(Modifier.width(8.dp))
            },
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .heightIn(min = 32.dp)
                    .clickable { onOpenQuotaSheet() },
            ) {
                Box(
                    modifier = Modifier
                        .clip(CouiShape(12.dp, 3f))
                        .background(cs.surface)
                        .padding(horizontal = 6.dp, vertical = 3.dp),
                ) {
                    androidx.compose.material3.Text(
                        text = quotaText.ifBlank { "额度 --" },
                        color = cs.onSurfaceVariant,
                        fontSize = 12.sp,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
