package com.agyapp.client

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.itos.coui.icon.Icon
import com.itos.coui.icons.CouiIcons
import com.itos.coui.layout.Divider
import com.itos.coui.menu.CouiMenuItem
import com.itos.coui.segmentbutton.SegmentedControl
import com.itos.coui.shape.CouiShape
import com.itos.coui.switch.Switch
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme

/**
 * 聊天「+」面板：顶部「工作模式」三档分段控件 + 「双阶段编排」开关卡片，分隔线以下是附件项。
 * COUI Menu 只支持纯文本 headerText，没有自定义 header 槽，所以这里自绘 Popup 面板；
 * 锚定在「+」按钮上方，点外部 / 返回键走 Popup 自己的 dismiss（同步把 showAttachMenu 置 false）。
 */
/** #237：「工作模式」分段标签只算一次，别在每次重组里 map。 */
private val WORK_MODE_LABELS = WorkMode.entries.map { it.label }

@Composable
internal fun AttachMenuPopup(
    expanded: Boolean,
    onDismiss: () -> Unit,
    workMode: WorkMode,
    onWorkModeChange: (WorkMode) -> Unit,
    orchestrator: Boolean,
    onOrchestratorChange: (Boolean) -> Unit,
    orchestratorSupported: Boolean = true,
    items: List<CouiMenuItem<String>>,
    onPick: (String) -> Unit,
) {
    if (!expanded) return
    val cs = CouiTheme.colorScheme
    val positionProvider = remember {
        object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize,
            ): IntOffset {
                val margin = 12
                val maxX = (windowSize.width - popupContentSize.width - margin).coerceAtLeast(margin)
                val x = anchorBounds.left.coerceIn(margin, maxX)
                val y = (anchorBounds.top - popupContentSize.height - margin)
                    .coerceAtLeast(margin)
                    .coerceAtMost((windowSize.height - popupContentSize.height - margin).coerceAtLeast(margin))
                return IntOffset(x, y)
            }
        }
    }
    Popup(
        popupPositionProvider = positionProvider,
        onDismissRequest = onDismiss,
        properties = PopupProperties(
            focusable = true,
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
        ),
    ) {
        val panelShape = CouiShape(20.dp, 3f)
        Column(
            modifier = Modifier
                .width(300.dp)
                // #235：小屏/横屏面板高度上限 520dp，超出可滚动
                .heightIn(max = 520.dp)
                .verticalScroll(rememberScrollState())
                .clip(panelShape)
                .background(cs.menuSurface)
                .border(1.dp, cs.outlineVariant, panelShape)
                .padding(vertical = 12.dp),
        ) {
            // 工作模式标题 + 当前模式说明
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(text = "工作模式", kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
                Spacer(Modifier.weight(1f))
                Text(text = workMode.desc, kind = CouiTextKind.GroupFooter, color = cs.onSurfaceVariant)
            }
            Spacer(Modifier.height(8.dp))
            SegmentedControl(
                labels = WORK_MODE_LABELS,
                selectedIndex = WorkMode.entries.indexOf(workMode).coerceAtLeast(0),
                onSelected = { idx -> WorkMode.entries.getOrNull(idx)?.let(onWorkModeChange) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            )
            Spacer(Modifier.height(10.dp))
            // 双阶段编排开关卡片
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .clip(CouiShape(14.dp, 3f))
                    .background(cs.accent.copy(alpha = if (orchestratorSupported) 0.10f else 0.05f))
                    // #236：整行是唯一开关入口（Switch 自身不再命中，避免重复回调）
                    .toggleable(
                        value = orchestrator,
                        enabled = orchestratorSupported,
                        role = Role.Switch,
                        onValueChange = onOrchestratorChange,
                    )
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = CouiIcons.Outlined.LayoutSpliced,
                    contentDescription = null,
                    tint = if (orchestratorSupported) cs.accent else cs.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "双阶段编排",
                        kind = CouiTextKind.ItemTitle,
                        color = if (orchestratorSupported) cs.onSurface else cs.onSurfaceVariant,
                    )
                    Text(
                        text = if (orchestratorSupported) "先只读规划，再交接执行" else "仅 OpenAI 兼容后端生效（当前后端走自己的流程）",
                        kind = CouiTextKind.ItemSummary,
                        color = cs.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Switch(
                    checked = orchestrator,
                    onCheckedChange = null,
                    enabled = orchestratorSupported,
                )
            }
            Spacer(Modifier.height(6.dp))
            Divider(startIndent = 12.dp, endIndent = 12.dp)
            // 附件项（相册 / 文件 / 拍照 / 粘贴图片）
            for (item in items) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPick(item.value) }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    item.icon?.let { ic ->
                        Icon(
                            imageVector = ic,
                            contentDescription = null,
                            tint = cs.onSurface,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(12.dp))
                    }
                    Text(text = item.text, kind = CouiTextKind.ItemTitle, color = cs.onSurface)
                }
            }
        }
    }
}
