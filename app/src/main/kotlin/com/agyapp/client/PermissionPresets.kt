package com.agyapp.client

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.Dialog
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
}

/** 输入栏旁的当前会话权限切换控件：小胶囊显示生效模式，点开选择（仅作用当前会话）。 */
@Composable
internal fun SessionPermissionControl(s: AgySession, modifier: Modifier = Modifier) {
    val sess = s.current() ?: return
    val eff = s.effectivePermission(sess)
    val preset = PermissionPresets.of(eff)
    val cs = CouiTheme.colorScheme
    val dark = CouiTheme.isDark
    var showPicker by remember { mutableStateOf(false) }
    var pendingConfirm by remember { mutableStateOf<String?>(null) }

    Box(
        modifier
            .clip(CouiShape(12.dp, 3f))
            .background(cs.onSurface.copy(alpha = if (sess.permission != null) 0.11f else 0.06f))
            .clickable { showPicker = true }
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Text(
            text = preset.label,
            kind = CouiTextKind.GroupFooter,
            color = if (preset.danger) ThemeTokens.warning(dark) else cs.onSurface,
            maxLines = 1,
        )
    }

    if (showPicker) {
        Dialog(
            onDismissRequest = { showPicker = false },
            title = "当前会话权限",
            confirmAction = CouiDialogAction("关闭", style = CouiButtonStyle.Primary, onClick = { showPicker = false }),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp),
            ) {
                val follow = sess.permission == null
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { showPicker = false }
                        .padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(text = "跟随全局设置", kind = CouiTextKind.ItemTitle, color = cs.onSurface)
                        Text(
                            text = "全局默认：${PermissionPresets.of(s.toolPermission).label}",
                            kind = CouiTextKind.ItemSummary,
                            color = cs.onSurfaceVariant,
                        )
                    }
                    if (follow) Text(text = "当前", kind = CouiTextKind.ItemValue, color = cs.accent)
                }
                HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.4f))
                PermissionPresets.all.forEach { p ->
                    val selected = sess.permission == p.key
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable {
                                showPicker = false
                                if (p.confirm) pendingConfirm = p.key
                                else s.setSessionPermission(sess.id, p.key)
                            }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(text = p.label, kind = CouiTextKind.ItemTitle, color = cs.onSurface)
                            Text(text = p.desc, kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant)
                        }
                        if (selected) Text(text = "当前", kind = CouiTextKind.ItemValue, color = cs.accent)
                    }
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
