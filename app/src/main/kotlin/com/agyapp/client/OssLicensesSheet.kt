package com.agyapp.client

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.itos.coui.layout.Divider
import com.itos.coui.layout.Group
import com.itos.coui.layout.Item
import com.itos.coui.sheet.BottomSheet
import com.itos.coui.sheet.CouiSheetButton
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme

/**
 * 开源许可弹层：列出应用自身许可证与全部第三方组件。
 * 点击任意条目在浏览器打开对应项目/条款页面。
 */
@Composable
internal fun OssLicensesSheet(visible: MutableState<Boolean>) {
    if (!visible.value) return
    val cs = CouiTheme.colorScheme
    val ctx = LocalContext.current

    fun open(url: String) {
        runCatching {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    BottomSheet(
        visible = visible,
        onDismissRequest = { visible.value = false },
        showDragHandle = true,
        material = null,
        leadingButton = CouiSheetButton(label = "关闭", onClick = { visible.value = false }),
        titleContent = { Text(text = "开源许可", kind = CouiTextKind.SheetTitle) },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(bottom = 24.dp),
        ) {
            Group(
                title = "本应用",
                footer = "本应用以 ${OssLicenses.APP_LICENSE} 发布。",
            ) {
                Item(
                    title = { Text(text = "agyapp", kind = CouiTextKind.ItemTitle, color = cs.onSurface) },
                    summary = {
                        Text(
                            text = "客户端外壳，不包含 Google Antigravity 二进制",
                            kind = CouiTextKind.ItemSummary,
                            color = cs.onSurfaceVariant,
                        )
                    },
                    trailing = {
                        Text(text = OssLicenses.APP_LICENSE, kind = CouiTextKind.ItemValue, color = cs.accent)
                    },
                    onClick = { open(OssLicenses.APP_LICENSE_URL) },
                )
            }

            Group(
                title = "第三方开源组件（${OssLicenses.components.size}）",
                footer = "点击条目可在浏览器查看项目主页或服务条款",
            ) {
                OssLicenses.components.forEachIndexed { index, comp ->
                    if (index > 0) Divider()
                    Item(
                        title = {
                            Text(
                                text = comp.name,
                                kind = CouiTextKind.ItemTitle,
                                color = cs.onSurface,
                            )
                        },
                        summary = {
                            Column {
                                Text(
                                    text = comp.version + if (comp.note.isNotBlank()) "" else "",
                                    kind = CouiTextKind.ItemSummary,
                                    color = cs.onSurfaceVariant,
                                )
                                if (comp.note.isNotBlank()) {
                                    Text(
                                        text = comp.note,
                                        kind = CouiTextKind.ItemSummary,
                                        color = cs.onSurfaceVariant,
                                    )
                                }
                            }
                        },
                        trailing = {
                            Text(
                                text = comp.license,
                                kind = CouiTextKind.ItemValue,
                                color = cs.onSurfaceVariant,
                            )
                        },
                        onClick = { open(comp.url) },
                    )
                }
            }
        }
    }
}
