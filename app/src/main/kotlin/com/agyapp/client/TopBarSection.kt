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
import com.itos.coui.icon.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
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
import com.itos.coui.topappbar.TopAppBarButtonGroup
import com.itos.coui.topappbar.TopAppBarSearch
import com.itos.coui.topappbar.TopAppBarSearchAction
import com.itos.coui.topappbar.TopAppBarSearchButton
import com.itos.coui.topappbar.TopAppBarSurface
import com.itos.coui.topappbar.rememberCouiTopAppBarSearchState
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalSoftwareKeyboardController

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
    modelIcon: (@Composable () -> Unit)? = null,
    quotaText: String,
    dark: Boolean,
    showTopMenu: Boolean,
    onOpenDrawer: () -> Unit,
    onOpenModelPicker: () -> Unit,
    onShowTopMenuChange: (Boolean) -> Unit,
    onNewSession: () -> Unit,
    onOpenTerminal: () -> Unit,
    onOpenQuotaSheet: () -> Unit,
    onOpenSearch: (String) -> Unit,
) {
    val cs = CouiTheme.colorScheme
    val titleStyle = CouiTopAppBarDefaults.titleTextStyle()
    val barContent: @Composable () -> Unit = {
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
            val moreMenu: @Composable () -> Unit = {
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
                            CouiMenuItem(onNewSession, "新建对话", icon = CouiIcons.Outlined.Add),
                            CouiMenuItem(onOpenTerminal, "打开终端", icon = CouiIcons.Outlined.Keyboard),
                            CouiMenuItem(
                                onOpenQuotaSheet,
                                if (quotaText.isNotBlank()) "账号额度 · $quotaText" else "账号额度",
                                icon = CouiIcons.Filled.Wallet,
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
            // COUI 搜索/按钮组依赖 TopAppBarSurface 提供的 LocalCouiToolbarOverlay 作用域；
            // 顶栏始终由 TopAppBarSurface 承载（抽屉拖动/打开时也不再降级布局），该作用域恒存在。
            if (Build.VERSION.SDK_INT >= 34) {
                var searchExpanded by remember { mutableStateOf(false) }
                var searchQuery by remember { mutableStateOf("") }
                var focusPending by remember { mutableStateOf(false) }
                val keyboard = LocalSoftwareKeyboardController.current
                val searchState = rememberCouiTopAppBarSearchState(searchExpanded)
                val closeSearch = {
                    searchExpanded = false
                    focusPending = false
                    // #231：收起搜索清空输入，下次打开不带旧词
                    searchQuery = ""
                    keyboard?.hide()
                    Unit
                }
                BackHandler(enabled = searchExpanded) { closeSearch() }
                TopAppBarSearch(
                    modifier = Modifier.weight(1f),
                    state = searchState,
                    style = CouiTopAppBarButtonDefaults.style(dark = dark, search = true),
                    query = searchQuery,
                    onQueryChange = { searchQuery = it },
                    onSearch = {
                        val q = searchQuery
                        closeSearch()
                        // #231：顶栏输入的关键词带进搜索面板
                        onOpenSearch(q)
                    },
                    placeholder = "搜索当前对话",
                    focusPending = focusPending,
                    onFocused = { focusPending = false },
                    trailingIcon = {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CouiCapsuleShape)
                                .clickable { closeSearch() },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = CouiIcons.Outlined.Close,
                                contentDescription = "关闭搜索",
                                tint = cs.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    },
                ) {
                    SessionPill(
                        title = title,
                        modelName = modelName,
                        modelIcon = modelIcon,
                        titleStyle = titleStyle,
                        dark = dark,
                        onClick = onOpenModelPicker,
                    )
                }
                TopAppBarButtonGroup {
                    TopAppBarSearchAction(state = searchState) {
                        moreMenu()
                    }
                    TopAppBarSearchButton(
                        state = searchState,
                        style = CouiTopAppBarButtonDefaults.style(dark = dark),
                        onClick = {
                            searchExpanded = true
                            focusPending = true
                        },
                        contentDescription = "搜索当前对话",
                    )
                }
            } else {
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    SessionPill(
                        title = title,
                        modelName = modelName,
                        modelIcon = modelIcon,
                        titleStyle = titleStyle,
                        dark = dark,
                        onClick = onOpenModelPicker,
                    )
                }
                moreMenu()
            }
        }
    }
    TopAppBarSurface(
        modifier = modifier.fillMaxWidth(),
        gradientColor = cs.background,
        fadeHeight = 120.dp,
        bottomExtension = 16.dp,
        useCouiBlur = true,
        dark = dark,
    ) { barContent() }
}

/** 多选模式顶栏：左「取消」、中「已选 N 条」、右「复制」。与 [ChatTopBarSection] 同一套 COUI 面材质。 */
@Composable
internal fun MultiSelectTopBarSection(
    modifier: Modifier = Modifier,
    count: Int,
    dark: Boolean,
    onCopy: () -> Unit,
    onCancel: () -> Unit,
) {
    val cs = CouiTheme.colorScheme
    val barContent: @Composable () -> Unit = {
        Row(
            Modifier
                .fillMaxWidth()
                .windowInsetsPadding(CouiTopAppBarDefaults.windowInsets)
                .height(CouiTopAppBarDefaults.height)
                .padding(horizontal = TopBarHorizontalPadding),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // #233：48dp 触控区 + Button 语义
            Box(
                modifier = Modifier
                    .height(48.dp)
                    .clip(CouiCapsuleShape)
                    .clickable { onCancel() }
                    .semantics { role = Role.Button },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "取消",
                    kind = CouiTextKind.ItemTitle,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
            }
            Text(
                text = "已选 $count 条",
                kind = CouiTextKind.ItemTitle,
                color = cs.onSurface,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 8.dp),
            )
            val canCopy = count > 0
            Box(
                modifier = Modifier
                    .height(48.dp)
                    .clip(CouiCapsuleShape)
                    .clickable(enabled = canCopy) { onCopy() }
                    .semantics { role = Role.Button },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "复制",
                    kind = CouiTextKind.ItemTitle,
                    color = if (canCopy) cs.accent else cs.onSurfaceVariant.copy(alpha = 0.45f),
                    modifier = Modifier.padding(horizontal = 12.dp),
                )
            }
        }
    }
    TopAppBarSurface(
        modifier = modifier.fillMaxWidth(),
        gradientColor = cs.background,
        fadeHeight = 120.dp,
        bottomExtension = 16.dp,
        useCouiBlur = true,
        dark = dark,
    ) { barContent() }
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
                .size(48.dp)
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

/**
 * 会话胶囊：标题走 COUI 顶栏排版 token（18sp），模型名走 GroupFooter（12sp）。
 * API 34+ 直接用 COUI 顶栏胶囊按钮 `TopAppBarButton(text = true)`，与顶栏其他按钮同一材质；
 * 低版本退到同形状的轻量胶囊，避免 `@RequiresApi(34)` 的崩溃。
 */
@Composable
private fun SessionPill(
    title: String,
    modelName: String,
    modelIcon: (@Composable () -> Unit)? = null,
    titleStyle: androidx.compose.ui.text.TextStyle,
    dark: Boolean,
    onClick: () -> Unit,
) {
    val cs = CouiTheme.colorScheme
    // #234：合并子节点语义，读屏念「标题，模型，切换模型」
    val a11y = "${title.ifBlank { "新对话" }}，${modelName.ifBlank { "选择模型" }}，切换模型"
    val pillContent: @Composable () -> Unit = {
        Column(
            modifier = Modifier.widthIn(max = 220.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            BasicText(
                text = title.ifBlank { "新对话" },
                style = titleStyle.copy(color = cs.onSurface, lineHeight = 20.sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (modelIcon != null) {
                    modelIcon()
                }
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
                        .size(12.dp)
                        .graphicsLayer { rotationZ = 90f },
                )
            }
        }
    }
    if (Build.VERSION.SDK_INT >= 34) {
        TopAppBarButton(
            modifier = Modifier
                .widthIn(max = 260.dp)
                .semantics(mergeDescendants = true) { contentDescription = a11y },
            text = true,
            style = CouiTopAppBarButtonDefaults.style(dark = dark),
            onClick = onClick,
        ) { pillContent() }
    } else {
        Column(
            modifier = Modifier
                // 上限 260dp：标题再长也当"胶囊"，不能把整条顶栏撑成一块白板。
                .widthIn(max = 260.dp)
                .clip(CouiCapsuleShape)
                .background(cs.surface.copy(alpha = 0.86f))
                .clickable { onClick() }
                .semantics(mergeDescendants = true) {
                    contentDescription = a11y
                    role = Role.Button
                }
                .padding(horizontal = 18.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) { pillContent() }
    }
}
