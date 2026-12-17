package com.agyapp.client

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.ImageLoader
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.itos.coui.layout.Divider
import com.itos.coui.layout.Group
import com.itos.coui.layout.Item
import com.itos.coui.sheet.BottomSheet
import com.itos.coui.sheet.CouiSheetButton
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme

/**
 * 致谢弹层：列出给了源码/灵感与组件支持的开源项目，带头像与项目链接。
 * 点击条目在浏览器打开对应项目主页。
 */
@Composable
internal fun AcknowledgementsSheet(visible: MutableState<Boolean>) {
    if (!visible.value) return
    val cs = CouiTheme.colorScheme
    val ctx = LocalContext.current

    fun open(url: String) {
        runCatching {
            ctx.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(url))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    val imageLoader = remember(ctx) {
        ImageLoader.Builder(ctx).crossfade(true).build()
    }

    BottomSheet(
        visible = visible,
        onDismissRequest = { visible.value = false },
        showDragHandle = true,
        material = null,
        leadingButton = CouiSheetButton(label = "关闭", onClick = { visible.value = false }),
        titleContent = { Text(text = "致谢", kind = CouiTextKind.SheetTitle) },
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(bottom = 24.dp),
        ) {
            Group(
                title = "感谢这些开源项目",
                footer = "agyapp 以 GPL-3.0 发布，离不开下面这些项目打下的基础。",
            ) {
                OssLicenses.acknowledgements.forEachIndexed { index, ack ->
                    if (index > 0) Divider()
                    Item(
                        title = {
                            Text(
                                text = "${ack.name} · @${ack.author}",
                                kind = CouiTextKind.ItemTitle,
                                color = cs.onSurface,
                            )
                        },
                        summary = {
                            Column {
                                Text(
                                    text = ack.thanks,
                                    kind = CouiTextKind.ItemSummary,
                                    color = cs.onSurfaceVariant,
                                )
                                Spacer(Modifier.size(2.dp))
                                Text(
                                    text = "${ack.license} · ${ack.url}",
                                    kind = CouiTextKind.GroupFooter,
                                    color = cs.accent,
                                )
                            }
                        },
                        icon = if (ack.avatarUrl.isNotBlank()) {
                            {
                                AsyncImage(
                                    model = ImageRequest.Builder(ctx).data(ack.avatarUrl).build(),
                                    imageLoader = imageLoader,
                                    contentDescription = ack.author,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(CircleShape),
                                )
                            }
                        } else null,
                        onClick = { open(ack.url) },
                    )
                }
            }
        }
    }
}
