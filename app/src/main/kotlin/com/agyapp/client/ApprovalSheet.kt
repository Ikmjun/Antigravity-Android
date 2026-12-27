package com.agyapp.client
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

import android.view.Surface
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import com.itos.coui.icon.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.itos.coui.button.Button
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.sheet.BottomSheet
import com.itos.coui.icons.CouiIcons
import com.itos.coui.shape.CouiShape
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme


@Composable
internal fun PermissionBottomSheet(
    perm: PermRequest,
    s: AgySession,
    onCopy: (String) -> Unit,
) {
    val cs = CouiTheme.colorScheme
    val sheetVisible = remember(perm.requestId) { mutableStateOf(true) }
    var submitting by remember(perm.requestId) { mutableStateOf(false) }
    val allow = perm.options.firstOrNull { isAllowOption(it.first) }?.first
    val deny = perm.options.firstOrNull { isDenyOption(it.first) && it.first != allow }?.first
    val toolLabel = perm.tool.ifBlank { "工具调用" }
    val cmdText = perm.title.ifBlank { toolLabel }

    BottomSheet(
        visible = sheetVisible,
        sheetHeight = (LocalConfiguration.current.screenHeightDp * 0.56f).coerceIn(320f, 520f).dp,
        showDragHandle = true,
        material = null,
        titleContent = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "需要批准",
                    kind = CouiTextKind.SheetTitle,
                    color = cs.onSurface,
                )
                Text(
                    text = toolLabel,
                    kind = CouiTextKind.ItemSummary,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(cs.surface)
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 12.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .heightIn(max = 320.dp)
                    .clip(CouiShape(12.dp, 3f))
                    .background(cs.background)
                    .border(0.8.dp, cs.outlineVariant.copy(alpha = 0.45f), CouiShape(12.dp, 3f))
                    .padding(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = toolLabel,
                        kind = CouiTextKind.ItemSummary,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .clickable { onCopy(cmdText) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = CouiIcons.Outlined.LayoutSpliced,
                            contentDescription = "复制命令",
                            tint = Color.Unspecified,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .horizontalScroll(rememberScrollState()),
                ) {
                    androidx.compose.material3.Text(
                        text = cmdText,
                        color = cs.onSurface,
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        fontFamily = FontFamily.Monospace,
                        softWrap = false,
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    text = if (submitting) "处理中…" else "拒绝",
                    enabled = !submitting && deny != null,
                    onClick = {
                        val opt = deny
                        if (opt != null) {
                            submitting = true
                            runCatching { s.approvePerm(opt, perm.requestId) }
                                .onFailure { submitting = false }
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp),
                )
                Button(
                    text = if (submitting) "处理中…" else "允许",
                    style = CouiButtonStyle.Primary,
                    enabled = !submitting && allow != null,
                    onClick = {
                        val opt = allow
                        if (opt != null) {
                            submitting = true
                            runCatching { s.approvePerm(opt, perm.requestId) }
                                .onFailure { submitting = false }
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp),
                )
            }
        }
    }
}


