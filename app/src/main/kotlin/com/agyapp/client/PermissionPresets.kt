package com.agyapp.client

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.Dialog
import com.itos.coui.icons.CouiIcons
import com.itos.coui.layout.Divider
import com.itos.coui.layout.Item
import com.itos.coui.motion.couiPressMotion
import com.itos.coui.motion.rememberCouiPressMotion
import com.itos.coui.shape.CouiShape
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme

/**
 * 工具权限预设（参照 DeepSeek Harness 的权限预设：具名档位 + 一句说明 + 危险档位需二次确认）。
 *
 * key 直接对应 CLI settings.json 的 toolPermission：
 * - strict：只读严格
 * - request-review：每次工具调用前弹窗审批
 * - proceed-in-sandbox：沙箱内自动放行
 * - always-proceed：完全权限（所有工具直接执行）
 */
internal data class PermissionPreset(
    val key: String,
    val label: String,
    val desc: String,
    /** 是否需要二次确认（危险档位） */
    val confirm: Boolean = false,
    /** 当前选中时用警示色提示 */
    val danger: Boolean = false,
)

internal object PermissionPresets {
    val all: List<PermissionPreset> = listOf(
        PermissionPreset(
            key = "strict",
            label = "仅可查看",
            desc = "只读，写文件与执行命令都会被拒绝",
        ),
        PermissionPreset(
            key = "request-review",
            label = "每次审批",
            desc = "每次工具调用前都弹窗确认",
        ),
        PermissionPreset(
            key = "proceed-in-sandbox",
            label = "沙箱内自动",
            desc = "沙箱内的操作自动放行，越界操作仍需确认",
        ),
        PermissionPreset(
            key = "always-proceed",
            label = "完全权限",
            desc = "所有工具直接执行，不再弹窗确认",
            confirm = true,
            danger = true,
        ),
    )

    fun of(key: String): PermissionPreset =
        all.firstOrNull { it.key == key } ?: all.first { it.key == "request-review" }

    /** 每个权限档位对应的图标。 */
    @Composable
    fun iconOf(key: String): ImageVector = when (key) {
        "strict" -> CouiIcons.Filled.SquareEyeClosed
        "request-review" -> CouiIcons.Filled.ShieldCheck
        "proceed-in-sandbox" -> CouiIcons.Filled.SafeBox
        "always-proceed" -> CouiIcons.Filled.ShieldFlash
        else -> CouiIcons.Filled.ShieldCheck
    }
}

/** 一行权限选项（COUI Item）：左侧图标 + 标题/说明 + 右侧「当前」。 */
@Composable
internal fun PermissionOptionRow(
    icon: ImageVector,
    label: String,
    desc: String,
    selected: Boolean,
    danger: Boolean = false,
    onClick: () -> Unit,
) {
    val cs = CouiTheme.colorScheme
    val dark = CouiTheme.isDark
    val tint = when {
        selected && danger -> ThemeTokens.warning(dark)
        selected -> cs.accent
        else -> cs.onSurfaceVariant
    }
    Item(
        icon = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(22.dp),
            )
        },
        iconSize = 22.dp,
        title = {
            Text(text = label, kind = CouiTextKind.ItemTitle, color = cs.onSurface)
        },
        summary = {
            Text(
                text = desc,
                kind = CouiTextKind.ItemSummary,
                color = if (danger && selected) ThemeTokens.warning(dark) else cs.onSurfaceVariant,
            )
        },
        trailing = {
            if (selected) {
                Text(text = "当前", kind = CouiTextKind.ItemValue, color = cs.accent)
            }
        },
        onClick = onClick,
    )
}

/** 输入栏旁的当前会话权限切换控件：图标+文字的胶囊按钮，点开选择（仅作用当前会话）。 */
@Composable
internal fun SessionPermissionControl(s: AgySession, modifier: Modifier = Modifier) {
    val sess = s.current() ?: return
    val eff = s.effectivePermission(sess)
    val preset = PermissionPresets.of(eff)
    val cs = CouiTheme.colorScheme
    val dark = CouiTheme.isDark
    var showPicker by remember { mutableStateOf(false) }
    var pendingConfirm by remember { mutableStateOf<String?>(null) }

    val fg = if (preset.danger) ThemeTokens.warning(dark) else cs.onSurface
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val press = rememberCouiPressMotion()
    val pillShape = CouiShape(999.dp, 2f)
    Box(
        modifier = modifier
            .graphicsLayer {
                val scale = press.scale.value
                scaleX = scale
                scaleY = scale
            },
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .height(32.dp)
                .clip(pillShape)
                .background(cs.onSurface.copy(alpha = if (pressed) 0.12f else 0.06f))
                .border(0.8.dp, cs.outlineVariant.copy(alpha = 0.55f), pillShape)
                .couiPressMotion(press)
                .clickable(interactionSource = interaction, indication = null, onClick = { showPicker = true })
                .semantics { contentDescription = "当前会话权限：${preset.label}" }
                .padding(horizontal = 10.dp),
        ) {
            Icon(
                imageVector = PermissionPresets.iconOf(eff),
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(14.dp),
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = preset.label,
                kind = CouiTextKind.GroupFooter,
                color = fg,
                maxLines = 1,
            )
        }
    }

    if (showPicker) {
        Dialog(
            onDismissRequest = { showPicker = false },
            title = "当前会话权限",
            confirmAction = CouiDialogAction("关闭", style = CouiButtonStyle.Primary, onClick = { showPicker = false }),
        ) {
            Column(Modifier.fillMaxWidth()) {
                // 第一行：把当前会话的权限覆盖清掉，回到跟随全局
                val follow = sess.permission == null
                PermissionOptionRow(
                    icon = CouiIcons.Filled.Setting,
                    label = "跟随全局设置",
                    desc = "全局默认：${PermissionPresets.of(s.toolPermission).label}",
                    selected = follow,
                    onClick = {
                        if (!follow) s.setSessionPermission(sess.id, null)
                        showPicker = false
                    },
                )
                Divider()
                PermissionPresets.all.forEach { p ->
                    PermissionOptionRow(
                        icon = PermissionPresets.iconOf(p.key),
                        label = p.label,
                        desc = p.desc,
                        selected = sess.permission == p.key,
                        danger = p.danger,
                        onClick = {
                            if (sess.permission == p.key) {
                                showPicker = false
                            } else if (p.confirm) {
                                showPicker = false
                                pendingConfirm = p.key
                            } else {
                                s.setSessionPermission(sess.id, p.key)
                                showPicker = false
                            }
                        },
                    )
                }
            }
        }
    }

    pendingConfirm?.let { key ->
        val p = PermissionPresets.of(key)
        Dialog(
            onDismissRequest = { pendingConfirm = null },
            title = "切换到${p.label}？",
            message = "当前会话的所有工具会直接执行，不再弹窗确认。工具可以改文件、跑命令，请只在信任当前任务时开启。",
            dismissAction = CouiDialogAction("取消", onClick = { pendingConfirm = null }),
            confirmAction = CouiDialogAction(
                text = "确定开启",
                style = CouiButtonStyle.Primary,
                onClick = {
                    pendingConfirm = null
                    s.setSessionPermission(sess.id, key)
                },
            ),
        )
    }
}
