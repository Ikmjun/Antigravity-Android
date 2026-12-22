package com.agyapp.client

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.itos.coui.icons.CouiIcons
import com.itos.coui.layout.Scaffold
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.theme.CouiTheme
import com.itos.coui.topappbar.TopAppBar
import com.itos.coui.topappbar.TopAppBarButton

@Composable
internal fun CardFavoritesScreen(onBack: () -> Unit) {
    val cs = CouiTheme.colorScheme
    val ctx = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val cards = remember(CardFavorites.version) { CardFavorites.load(ctx) }

    BackHandler { onBack() }

    Scaffold(
        topBar = {
            TopAppBar(
                useCouiBlur = true,
                title = { ScreenTitle(text = "收藏卡片") },
                navigationIcon = {
                    if (Build.VERSION.SDK_INT >= 34) {
                        TopAppBarButton(onClick = onBack) {
                            Icon(
                                imageVector = CouiIcons.Outlined.Back,
                                contentDescription = "返回",
                                tint = Color.Unspecified,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .clickable { onBack() },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = CouiIcons.Outlined.Back,
                                contentDescription = "返回",
                                tint = Color.Unspecified,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                },
            )
        },
    ) { pad ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(pad)
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 8.dp),
        ) {
            if (cards.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(top = 120.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "还没有收藏的卡片\n在卡片右上角点「收藏」就会出现在这里",
                        kind = CouiTextKind.ItemSummary,
                        color = cs.onSurfaceVariant,
                    )
                }
            } else {
                AiCardList(cards, onCopy = { clipboard.setText(AnnotatedString(it)) })
            }
        }
    }
}
