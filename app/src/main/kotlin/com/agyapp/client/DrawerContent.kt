package com.agyapp.client

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import com.itos.coui.icon.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.unit.IntOffset
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import android.widget.Toast
import com.itos.coui.backdrop.CouiBackdrop
import com.itos.coui.backdrop.drawCouiBackdrop
import com.itos.coui.backdrop.couiBackdrop
import com.itos.coui.backdrop.rememberCouiBackdrop
import com.itos.coui.button.Button
import com.itos.coui.button.CouiButtonStyle
import androidx.compose.foundation.text.BasicTextField
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.CouiSingleChoiceItem
import com.itos.coui.dialog.Dialog
import com.itos.coui.dialog.SingleChoiceDialog
import com.itos.coui.icons.CouiIcons
import com.itos.coui.layout.Divider
import com.itos.coui.layout.Group
import com.itos.coui.layout.Item
import com.itos.coui.menu.CouiMenuItem
import com.itos.coui.menu.Menu
import com.itos.coui.menu.ProvideCouiMenuBackdrop
import com.itos.coui.scroll.rememberCouiOverscrollEffect
import com.itos.coui.search.SearchBar
import com.itos.coui.search.rememberCouiSearchBarState
import com.itos.coui.shape.CouiShape
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme
import com.itos.coui.topappbar.TopAppBarSurface
import java.util.Calendar

/** 抽屉背景模糊半径：取整页 backdrop 高斯模糊后再盖半透明 surface。 */
private val DrawerBackdropBlur = 24.dp

/** 底栏上方渐进模糊带的高度：从列表清晰渐强到满模糊，止于底栏顶边（Divider）。
 *  模糊只作用在卡片上方这一条窄带里，不再压到账号卡片上。 */
private val DrawerBottomBlur = 40.dp

/** 压色透明度对齐 COUI 菜单材质（暗色 mix 0x99≈0.6，亮色 blend 0xBF≈0.75）。 */
private const val DrawerBackdropTintDark = 0.60f
private const val DrawerBackdropTintLight = 0.74f

/** 抽屉内折叠区的高度动画参数（与「深度思考」「执行轨迹」同一组弹簧）。 */
private val DrawerExpandSpec = spring<Float>(dampingRatio = 1f, stiffness = 322.2728f)
private val DrawerExpandSizeSpec = spring<IntSize>(dampingRatio = 1f, stiffness = 322.2728f)

/**
 * 左侧抽屉：搜索 + 会话历史（操作菜单：置顶/归档/改名/分支/删除）+ 新建 + 设置。
 * 已归档会话单独收在底部「已归档」折叠区里，不再混进正常时间分组。
 * 遮罩层由外部容器（ChatScreen）独立渲染与动画，本组件仅渲染抽屉面板本身。
 */
@Composable
fun DrawerContent(
    s: AgySession,
    backdrop: CouiBackdrop,
    onPick: (Session) -> Unit,
    onDelete: (Session) -> Unit,
    onRename: (Session) -> Unit,
    onFork: (Session) -> Unit,
    onNew: () -> Unit,
    onSettings: () -> Unit,
    onOpenFavorites: () -> Unit = {},
    onOpenGlobalSearch: () -> Unit = {},
    onClose: () -> Unit,
) {
    val cs = CouiTheme.colorScheme
    val ctx = LocalContext.current
    val savedAccounts = remember(s.accounts, s.activeAccountId) { AccountVault.load(ctx) }
    val activeAccount = remember(savedAccounts, s.activeAccountId) {
        savedAccounts.firstOrNull { it.id == s.activeAccountId } ?: savedAccounts.firstOrNull()
    }
    var query by remember { mutableStateOf("") }
    var searchExpanded by remember { mutableStateOf(false) }
    val searchBarState = rememberCouiSearchBarState(searchExpanded)
    val searchBackdrop = rememberCouiBackdrop()
    var showArchived by remember { mutableStateOf(false) }
    var showAccountPicker by remember { mutableStateOf(false) }
    var menuSessionId by remember { mutableStateOf<String?>(null) }

    val isSearching = query.isNotBlank()
    val matches: (Session) -> Boolean = { sess ->
        !isSearching || sess.displayTitle().contains(query, true) || sess.title.contains(query, true) ||
            sess.tags.any { it.contains(query, true) } ||
            sess.turns.any { t -> t.text.contains(query, true) }
    }
    // 正常列表只放未归档会话；归档会话永远单独成组，避免展开后和正常会话混在一起认不出来
    val shown = s.sessions.filter { !it.archived && matches(it) }
    val archivedShown = s.sessions.filter { it.archived && matches(it) }
    val archivedTotal = s.sessions.count { it.archived }
    val grouped = remember(shown) { groupSessionsByTime(shown) }
    // 搜索时命中归档会话也跟着展开；平时由用户点「已归档」展开
    val archivedVisible = showArchived || (isSearching && archivedShown.isNotEmpty())

    ProvideCouiMenuBackdrop(searchBackdrop) {
        val drawerShape = CouiShape(24.dp, 3f)
        val density = LocalDensity.current
        val blurRadiusPx = with(density) { DrawerBackdropBlur.toPx() }
        val dark = CouiTheme.isDark
        val glassTint = cs.surface.copy(
            alpha = if (dark) DrawerBackdropTintDark else DrawerBackdropTintLight,
        )
        // 会话列表铺满整块抽屉，从顶部操作区和底部账号区下面滚过；两个栏位各自用
        // COUI TopAppBarSurface 做渐进模糊，所以先把「玻璃底 + 列表」录成背景源。
        val listBackdrop = rememberCouiBackdrop()
        var headerHeightPx by remember { mutableStateOf(0) }
        var footerHeightPx by remember { mutableStateOf(0) }
        val overscroll = rememberCouiOverscrollEffect()
        val emptyText = when {
            shown.isEmpty() && !archivedVisible && archivedTotal == 0 ->
                if (isSearching) "没有匹配的会话" else "还没有会话"
            shown.isEmpty() && isSearching && !archivedVisible -> "没有匹配的会话"
            else -> null
        }

        Box(
            Modifier
                .fillMaxSize()
                .clip(drawerShape),
        ) {
            // 来源层：玻璃底 + 列表（listBackdrop 从这里采样）
            Box(
                Modifier
                    .fillMaxSize()
                    .couiBackdrop(listBackdrop),
            ) {
                // 抽屉底不画实色：取整页 backdrop 做高斯模糊，再盖一层半透明 surface；
                // 页面内容从抽屉底下透出来是糊的。
                Box(
                    Modifier
                        .matchParentSize()
                        .drawCouiBackdrop(
                            backdrop = backdrop,
                            shape = { drawerShape },
                            effects = { blur(blurRadiusPx) },
                            onDrawSurface = { drawRect(glassTint) },
                        ),
                )
                LazyColumn(
                    Modifier
                        .fillMaxSize()
                        .padding(bottom = with(density) { footerHeightPx.toDp() }),
                    overscrollEffect = overscroll,
                    contentPadding = PaddingValues(
                        top = with(density) { headerHeightPx.toDp() },
                        bottom = DrawerBottomBlur + 8.dp,
                    ),
                ) {
                    if (emptyText != null) {
                        item(key = "empty") {
                            Text(
                                text = emptyText,
                                kind = CouiTextKind.GroupFooter,
                                color = cs.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                            )
                        }
                    } else {
                        grouped.forEach { (groupTitle, groupItems) ->
                            item(key = "group_$groupTitle") {
                                Group(title = groupTitle) {
                                    groupItems.forEachIndexed { idx, item ->
                                        if (idx > 0) Divider()
                                        DrawerSessionRow(
                                            s = s,
                                            item = item,
                                            archivedRow = false,
                                            menuSessionId = menuSessionId,
                                            onMenuChange = { menuSessionId = it },
                                            onPick = onPick,
                                            onDelete = onDelete,
                                            onRename = onRename,
                                            onFork = onFork,
                                        )
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                            }
                        }

                        if (archivedTotal > 0) {
                            // 归档折叠头：始终可见，点一下展开/收起，箭头随状态旋转
                            item(key = "archived_toggle") {
                                val chevron by animateFloatAsState(
                                    targetValue = if (archivedVisible) 90f else 0f,
                                    animationSpec = DrawerExpandSpec,
                                    label = "archivedChevron",
                                )
                                Group {
                                    Item(
                                        title = {
                                            Text(
                                                text = if (archivedVisible) "已归档（展开中）" else "已归档",
                                                kind = CouiTextKind.ItemTitle,
                                                color = cs.onSurfaceVariant,
                                            )
                                        },
                                        summary = {
                                            Text(
                                                text = if (isSearching) "匹配 ${archivedShown.size} / 共 $archivedTotal 个会话"
                                                else "$archivedTotal 个会话 · 点击${if (archivedVisible) "收起" else "展开"}",
                                                kind = CouiTextKind.GroupFooter,
                                                color = cs.onSurfaceVariant,
                                            )
                                        },
                                        trailing = {
                                            Icon(
                                                imageVector = CouiIcons.Outlined.Next,
                                                contentDescription = if (archivedVisible) "收起已归档" else "展开已归档",
                                                tint = cs.onSurfaceVariant,
                                                modifier = Modifier
                                                    .size(16.dp)
                                                    .graphicsLayer { rotationZ = chevron },
                                            )
                                        },
                                        onClick = { showArchived = !archivedVisible },
                                    )
                                }
                            }
                            // 归档会话列表：与正常列表完全分离，带归档图标与「归档」标签
                            item(key = "archived_list") {
                                AnimatedVisibility(
                                    visible = archivedVisible,
                                    enter = expandVertically(DrawerExpandSizeSpec) + fadeIn(DrawerExpandSpec),
                                    exit = shrinkVertically(DrawerExpandSizeSpec) + fadeOut(DrawerExpandSpec),
                                ) {
                                    Column {
                                        if (archivedShown.isEmpty()) {
                                            Group {
                                                Item(
                                                    title = {
                                                        Text(
                                                            text = "没有匹配的归档会话",
                                                            kind = CouiTextKind.ItemSummary,
                                                            color = cs.onSurfaceVariant,
                                                        )
                                                    },
                                                )
                                            }
                                        } else {
                                            Group(title = "已归档的会话（${archivedShown.size}）") {
                                                archivedShown.forEachIndexed { idx, item ->
                                                    if (idx > 0) Divider()
                                                    DrawerSessionRow(
                                                        s = s,
                                                        item = item,
                                                        archivedRow = true,
                                                        menuSessionId = menuSessionId,
                                                        onMenuChange = { menuSessionId = it },
                                                        onPick = onPick,
                                                        onDelete = onDelete,
                                                        onRename = onRename,
                                                        onFork = onFork,
                                                    )
                                                }
                                            }
                                        }
                                        Spacer(Modifier.height(8.dp))
                                    }
                                }
                            }
                        }

                    }
                }
            }

            // 顶栏（新对话 + 搜索）：跟聊天页顶栏同一套 COUI TopAppBarSurface 渐进模糊
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .onSizeChanged { headerHeightPx = it.height },
            ) {
                // tint 用 Color.Transparent：抽屉底是半透明白玻璃（cs.surface），若用
                // cs.background 压色，栏底与下方玻璃之间会露出一道灰白分界（色差）。
                TopAppBarSurface(
                    modifier = Modifier.fillMaxWidth(),
                    backdrop = listBackdrop,
                    gradientColor = Color.Transparent,
                    useCouiBlur = true,
                    dark = dark,
                ) {
                    Column(Modifier.fillMaxWidth().statusBarsPadding()) {
                        Button(
                            text = "新对话",
                            style = CouiButtonStyle.Primary,
                            onClick = onNew,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp)
                                .height(44.dp),
                        )

                        SearchBar(
                            state = searchBarState,
                            query = query,
                            onQueryChange = { query = it },
                            onExpandedChange = { expanded ->
                                searchExpanded = expanded
                                if (!expanded) query = ""
                            },
                            placeholder = "搜索会话",
                            cancelText = "取消",
                            clearDescription = "清空搜索",
                            backdrop = searchBackdrop,
                        )

                        Spacer(Modifier.height(6.dp))
                        Box(Modifier.padding(horizontal = 12.dp, vertical = 2.dp)) {
                            Group {
                                Item(
                                    title = {
                                        Text(
                                            text = if (query.isBlank()) "搜索全部会话消息"
                                            else "在全部会话中搜索 “$query”",
                                            kind = CouiTextKind.ItemTitle,
                                            color = cs.accent,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                    trailing = {
                                        Icon(
                                            imageVector = CouiIcons.Outlined.Next,
                                            contentDescription = null,
                                            tint = cs.accent,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    },
                                    onClick = onOpenGlobalSearch,
                                )
                            }
                        }
                        Spacer(Modifier.height(6.dp))

                    }
                }
            }

            // 底栏（账号 + 设置）：LazyColumn 视口已止于底栏顶边，列表不会滚到卡片或导航栏下方透出；
            // 底栏直接复用来源层的抽屉毛玻璃底，零色差且无白斑。
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .onSizeChanged { footerHeightPx = it.height },
            ) {
                Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
                    Divider()
                    Group {
                        if (activeAccount != null) {
                            val sub = listOfNotNull(
                                activeAccount.email.takeIf { it.isNotBlank() },
                                "切号 · ${s.accounts.size}".takeIf { s.accounts.size > 1 },
                            ).joinToString(" · ")
                            Item(
                                icon = { AccountAvatar(account = activeAccount, size = 40.dp) },
                                iconSize = 40.dp,
                                title = {
                                    Text(
                                        text = activeAccount.displayName.ifBlank { activeAccount.email.substringBefore("@").ifBlank { "已登录账号" } },
                                        kind = CouiTextKind.ItemTitle,
                                        color = cs.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                summary = if (sub.isNotBlank()) {
                                    {
                                        Text(
                                            text = sub,
                                            kind = CouiTextKind.ItemSummary,
                                            color = cs.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                } else null,
                                trailing = {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(
                                            modifier = Modifier
                                                .size(40.dp)
                                                .clip(CouiShape(12.dp, 3f))
                                                .clickable { onOpenFavorites() },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                imageVector = CouiIcons.Outlined.Favorite,
                                                contentDescription = "收藏卡片",
                                                tint = cs.onSurfaceVariant,
                                                modifier = Modifier.size(20.dp),
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .size(40.dp)
                                                .clip(CouiShape(12.dp, 3f))
                                                .clickable { onSettings() },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                imageVector = CouiIcons.Outlined.Setting,
                                                contentDescription = "设置",
                                                tint = cs.onSurfaceVariant,
                                                modifier = Modifier.size(20.dp),
                                            )
                                        }
                                    }
                                },
                                onClick = { showAccountPicker = true },
                            )
                        } else {
                            Item(
                                title = {
                                    Text(text = "设置", kind = CouiTextKind.ItemTitle, color = cs.onSurface)
                                },
                                trailing = {
                                    Icon(
                                        imageVector = CouiIcons.Outlined.Setting,
                                        contentDescription = null,
                                        tint = cs.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp),
                                    )
                                },
                                onClick = { onSettings() },
                            )
                        }
                    }

                }
            }

            // 卡片上方的渐进模糊带：贴在底栏顶边（Divider）之上，顶部清晰、向下渐强到满糊。
            // 不再用翻转的 TopAppBarSurface（方向在真机上出过反例），改成「满模糊层 + 垂直 alpha 遮罩」：
            // 遮罩顶部透明 → 露出下面清晰列表；底部不透明 → 只剩模糊层；统一是上清下糊。
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .offset { IntOffset(0, -footerHeightPx) }
                    .fillMaxWidth()
                    .height(DrawerBottomBlur),
            ) {
                Box(
                    Modifier
                        .matchParentSize()
                        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                        .drawCouiBackdrop(
                            backdrop = listBackdrop,
                            shape = { RectangleShape },
                            effects = { blur(blurRadiusPx) },
                        )
                        .drawWithContent {
                            drawContent()
                            drawRect(
                                brush = Brush.verticalGradient(
                                    0f to Color.Transparent,
                                    1f to Color.Black,
                                ),
                                blendMode = BlendMode.DstIn,
                            )
                        },
                )
            }

                if (showAccountPicker && savedAccounts.isNotEmpty()) {
                    SingleChoiceDialog(
                        visible = true,
                        title = "切换账号",
                        items = savedAccounts.map { acc ->
                            CouiSingleChoiceItem(
                                value = acc.id,
                                text = acc.displayName.ifBlank { acc.email.ifBlank { acc.id } },
                            )
                        },
                        selectedValue = activeAccount?.id ?: "",
                        onItemSelected = { id ->
                            showAccountPicker = false
                            s.switchAccount(id)
                        },
                        onDismissRequest = { showAccountPicker = false },
                    )
                }
        }
    }
}

/**
 * 抽屉里的一条会话：COUI Item + 右侧「更多」菜单。
 * [archivedRow] 为 true 时在图标位放归档图标、标题用弱化色、副标题带「归档」标签，一眼能和普通会话区分。
 */
@Composable
private fun DrawerSessionRow(
    s: AgySession,
    item: Session,
    archivedRow: Boolean,
    menuSessionId: String?,
    onMenuChange: (String?) -> Unit,
    onPick: (Session) -> Unit,
    onDelete: (Session) -> Unit,
    onRename: (Session) -> Unit,
    onFork: (Session) -> Unit,
) {
    val cs = CouiTheme.colorScheme
    val ctx = LocalContext.current
    val active = item.id == s.currentId
    val busy = s.runningSessions.contains(item.id)
    val prefix = if (item.pinned) "置顶 · " else ""
    val n = item.turns.size
    val subText = buildString {
        if (archivedRow) append("归档 · ")
        when {
            busy -> append("运行中")
            n > 0 -> append("$n 条消息")
        }
    }
    // COUI 图标都是 @Composable getter，先在组合期取好再交给 remember
    val pinIcon = if (item.pinned) CouiIcons.Filled.Favorite else CouiIcons.Outlined.Favorite
    val archiveIcon = CouiIcons.Filled.SafeBox
    val penIcon = CouiIcons.Outlined.Pen
    val forkIcon = CouiIcons.Filled.Transfer
    val docIcon = CouiIcons.Filled.ScanDocument
    val shareIcon = CouiIcons.Outlined.Share
    val deleteIcon = CouiIcons.Outlined.Delete
    val dangerColor = CouiDestructive
    var tagTarget by remember { mutableStateOf<Session?>(null) }
    val isCurrentSession = item.id == s.currentId
    val menuItems = remember(
        item.id, item.pinned, item.archived, busy, isCurrentSession,
        pinIcon, archiveIcon, penIcon, forkIcon, docIcon, shareIcon, deleteIcon,
    ) {
        buildList {
            add(CouiMenuItem("pin", if (item.pinned) "取消置顶" else "置顶", icon = pinIcon))
            add(CouiMenuItem("archive", if (item.archived) "取消归档" else "归档", icon = archiveIcon))
            if (!busy) add(CouiMenuItem("rename", "改名", icon = penIcon))
            add(CouiMenuItem("fork", "分支", icon = forkIcon))
            add(CouiMenuItem("tags", "编辑标签", icon = penIcon))
            if (isCurrentSession) add(CouiMenuItem("compact", "压缩上下文", icon = shareIcon))
            add(CouiMenuItem("export_md", "导出为 Markdown (.md)", icon = docIcon, dividerBefore = true))
            add(CouiMenuItem("export_txt", "导出为纯文本 (.txt)", icon = shareIcon))
            add(CouiMenuItem("export_json", "导出为 JSON (.json)", icon = docIcon))
            add(CouiMenuItem("export_html", "导出为 HTML (.html)", icon = docIcon))
            add(CouiMenuItem(
                "delete",
                "删除",
                icon = deleteIcon,
                iconTint = dangerColor,
                dividerBefore = true,
            ))
        }
    }
    Item(
        icon = if (archivedRow) {
            {
                Icon(
                    imageVector = archiveIcon,
                    contentDescription = null,
                    tint = cs.onSurfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier.size(18.dp),
                )
            }
        } else null,
        iconSize = 18.dp,
        title = {
            Text(
                text = prefix + item.displayTitle().ifBlank { "（无标题）" },
                kind = CouiTextKind.ItemTitle,
                color = when {
                    active -> cs.accent
                    archivedRow -> cs.onSurfaceVariant
                    else -> cs.onSurface
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (item.tags.isNotEmpty()) {
                Text(
                    text = item.tags.take(2).joinToString("  ") { "#$it" },
                    kind = CouiTextKind.GroupFooter,
                    color = cs.accent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        },
        summary = if (subText.isNotEmpty()) {
            {
                Text(
                    text = subText,
                    kind = CouiTextKind.GroupFooter,
                    color = if (busy) cs.accent else cs.onSurfaceVariant,
                )
            }
        } else null,
        trailing = {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CouiShape(12.dp, 3f))
                    .clickable { onMenuChange(item.id) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = CouiIcons.Outlined.More,
                    contentDescription = "更多操作",
                    tint = if (active) cs.accent else cs.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
                if (menuSessionId == item.id) {
                    Menu(
                        expanded = true,
                        onDismissRequest = { if (menuSessionId == item.id) onMenuChange(null) },
                        items = menuItems,
                        onItemClick = { clicked ->
                            onMenuChange(null)
                            when (clicked.value) {
                                "pin" -> s.togglePinSession(item.id)
                                "archive" -> s.toggleArchiveSession(item.id)
                                "rename" -> onRename(item)
                                "fork" -> onFork(item)
                                "export_md" -> {
                                    val res = exportSessionToFile(ctx, item, asMarkdown = true)
                                    Toast.makeText(
                                        ctx,
                                        res.fold(
                                            onSuccess = { "已导出到 ${it.name}" },
                                            onFailure = { "导出失败: ${it.message}" },
                                        ),
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                                "tags" -> tagTarget = item
                                "compact" -> s.compactContext { msg ->
                                    Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
                                }
                                "export_json" -> {
                                    val res = exportSessionStructured(ctx, item, asHtml = false)
                                    Toast.makeText(
                                        ctx,
                                        res.fold(
                                            onSuccess = { "已导出到 ${it.name}" },
                                            onFailure = { "导出失败: ${it.message}" },
                                        ),
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                                "export_html" -> {
                                    val res = exportSessionStructured(ctx, item, asHtml = true)
                                    Toast.makeText(
                                        ctx,
                                        res.fold(
                                            onSuccess = { "已导出到 ${it.name}" },
                                            onFailure = { "导出失败: ${it.message}" },
                                        ),
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                                "export_txt" -> {
                                    val res = exportSessionToFile(ctx, item, asMarkdown = false)
                                    Toast.makeText(
                                        ctx,
                                        res.fold(
                                            onSuccess = { "已导出到 ${it.name}" },
                                            onFailure = { "导出失败: ${it.message}" },
                                        ),
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                                "delete" -> onDelete(item)
                            }
                        },
                    )
                }
            }
        },
        onClick = { onPick(item) },
    )
    tagTarget?.let { target ->
        var draft by remember(target.id) { mutableStateOf(target.tags.joinToString("，")) }
        Dialog(
            onDismissRequest = { tagTarget = null },
            title = "编辑标签",
            confirmAction = CouiDialogAction("保存", onClick = {
                s.setSessionTags(
                    target.id,
                    draft.split(',', '，').map { it.trim() }.filter { it.isNotEmpty() },
                )
                tagTarget = null
            }),
        ) {
            Text(
                text = "多个标签用逗号分隔，最多 6 个（可用来搜索会话）",
                kind = CouiTextKind.ItemSummary,
                color = cs.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
            )
            BasicTextField(
                value = draft,
                onValueChange = { draft = it },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 10.dp),
                textStyle = androidx.compose.ui.text.TextStyle(color = cs.onSurface),
            )
        }
    }
}

private fun groupSessionsByTime(sessions: List<Session>): List<Pair<String, List<Session>>> {
    if (sessions.isEmpty()) return emptyList()
    val cal = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    val todayStart = cal.timeInMillis
    val yesterdayStart = todayStart - 86_400_000L

    val pinned = mutableListOf<Session>()
    val today = mutableListOf<Session>()
    val yesterday = mutableListOf<Session>()
    val earlier = mutableListOf<Session>()

    val sorted = sessions.sortedByDescending { if (it.updatedAt > 0L) it.updatedAt else it.createdAt }
    for (item in sorted) {
        val ts = if (item.updatedAt > 0L) item.updatedAt else item.createdAt
        when {
            item.pinned -> pinned += item
            ts >= todayStart -> today += item
            ts >= yesterdayStart -> yesterday += item
            else -> earlier += item
        }
    }
    return buildList {
        if (pinned.isNotEmpty()) add("置顶" to pinned)
        if (today.isNotEmpty()) add("今天" to today)
        if (yesterday.isNotEmpty()) add("昨天" to yesterday)
        if (earlier.isNotEmpty()) add("更早" to earlier)
    }
}

private fun turnCount(session: Session): String = session.turns.size.toString() + " 条消息"
