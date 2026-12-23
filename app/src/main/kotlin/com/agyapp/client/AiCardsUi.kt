package com.agyapp.client

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text as M3Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.FileOutputStream
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.itos.coui.layout.CouiPageDefaults
import com.itos.coui.layout.Divider
import com.itos.coui.shape.CouiShape
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text as CouiText
import com.itos.coui.theme.CouiColor
import com.itos.coui.theme.CouiTheme
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.dialog.CouiDialogAction
import com.itos.coui.dialog.Dialog

@Composable
internal fun AiPill(text: String, tone: Color) {
    Box(
        Modifier
            .clip(CouiShape(50.dp, 3f))
            .background(tone.copy(alpha = 0.12f))
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        CouiText(text = text, kind = CouiTextKind.GroupFooter, color = tone)
    }
}

@Composable
internal fun AiAction(text: String, onClick: () -> Unit) = InlineCardButton(text = text, onClick = onClick)

@Composable
internal fun AiBullets(items: List<String>, bulletColor: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        items.forEach { line ->
            Row(verticalAlignment = Alignment.Top) {
                Box(
                    Modifier
                        .padding(top = 6.dp)
                        .width(5.dp)
                        .height(5.dp)
                        .clip(CircleShape)
                        .background(bulletColor),
                )
                Spacer(Modifier.width(8.dp))
                CouiText(
                    text = line,
                    kind = CouiTextKind.ItemSummary,
                    color = CouiTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
internal fun AiKV(label: String, value: String, valueColor: Color = CouiTheme.colorScheme.onSurface) {
    Row(Modifier.fillMaxWidth()) {
        CouiText(
            text = label,
            kind = CouiTextKind.GroupFooter,
            color = CouiTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.widthIn(min = 72.dp),
        )
        CouiText(
            text = value,
            kind = CouiTextKind.ItemSummary,
            color = valueColor,
            modifier = Modifier
                .weight(1f)
                .padding(start = 8.dp),
        )
    }
}

internal val AiCardSpring: SpringSpec<Float> = spring(dampingRatio = 1f, stiffness = 322.2728f)

internal val AiCardSpringSize: SpringSpec<IntSize> = spring(dampingRatio = 1f, stiffness = 322.2728f)

@Composable
internal fun AiCardHead(
    card: AiCardSpec,
    expanded: Boolean,
    canExpand: Boolean,
    favorite: Boolean,
    showActions: Boolean = true,
    onToggle: () -> Unit,
    onFavorite: () -> Unit,
    onCopy: () -> Unit,
    onShare: () -> Unit,
) {
    val cs = CouiTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(start = CouiPageDefaults.rowPadding, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CouiText(
            text = card.title.ifBlank { aiTypeLabel(card.type) },
            kind = CouiTextKind.ItemTitle,
            color = cs.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (showActions) {
            AiAction(if (favorite) "已收藏" else "收藏", onFavorite)
            InlineCardMore(
                buildList {
                    add("复制" to onCopy)
                    add("分享" to onShare)
                    if (canExpand) add((if (expanded) "收起" else "展开") to onToggle)
                },
            )
        }
    }
    Divider()
}

@Composable
internal fun AiSkeletonCard(card: AiCardSpec, modifier: Modifier = Modifier) {
    val cs = CouiTheme.colorScheme
    InlineCard(modifier) {
        CouiText(
            text = card.title.ifBlank { aiTypeLabel(card.type) },
            kind = CouiTextKind.ItemTitle,
            color = cs.onSurface,
            modifier = Modifier.padding(start = CouiPageDefaults.rowPadding, end = CouiPageDefaults.rowPadding, top = 12.dp),
        )
        Column(
            Modifier
                .fillMaxWidth()
                .padding(CouiPageDefaults.rowPadding),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            repeat(3) { i ->
                Box(
                    Modifier
                        .fillMaxWidth(if (i == 2) 0.6f else 1f)
                        .height(12.dp)
                        .clip(CouiShape(6.dp, 3f))
                        .background(cs.onSurface.copy(alpha = 0.08f)),
                )
            }
        }
    }
}

@Composable
internal fun AiStateCard(
    card: AiCardSpec,
    label: String,
    message: String,
    tone: Color,
    onCopy: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = CouiTheme.colorScheme
    InlineCard(modifier) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(CouiPageDefaults.rowPadding),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CouiText(
                    text = card.title.ifBlank { aiTypeLabel(card.type) },
                    kind = CouiTextKind.ItemTitle,
                    color = cs.onSurface,
                    modifier = Modifier.weight(1f),
                )
                AiPill(label, tone)
            }
            CouiText(text = message, kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant)
            AiAction("复制", { onCopy(aiCardToText(card)) })
        }
    }
}

@Composable
internal fun AiUnknownCard(card: AiCardSpec, onCopy: (String) -> Unit, modifier: Modifier = Modifier) {
    val cs = CouiTheme.colorScheme
    InlineCard(modifier) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(CouiPageDefaults.rowPadding),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CouiText(
                    text = card.title.ifBlank { "未知卡片 · ${card.rawType}" },
                    kind = CouiTextKind.ItemTitle,
                    color = cs.onSurface,
                    modifier = Modifier.weight(1f),
                )
                AiAction("复制", { onCopy(aiCardToText(card)) })
            }
            if (card.description.isNotBlank()) {
                CouiText(text = card.description, kind = CouiTextKind.ItemSummary, color = cs.onSurface)
            }
            CouiText(
                text = card.raw.take(300),
                kind = CouiTextKind.GroupFooter,
                color = cs.onSurfaceVariant,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

// ───────────────────────────── 入口与状态机 ─────────────────────────────

/** 适合并排的紧凑卡片类型；宽屏自动 2/3 列，手机单列。 */
internal val AI_COMPACT_TYPES = setOf("statistic", "feature", "action", "summary", "profile")

@Composable
internal fun AiCardList(cards: List<AiCardSpec>, onCopy: (String) -> Unit) {
    if (cards.isEmpty()) return
    // 显式横向布局（卡片 metadata.layout = "horizontal" 且多张卡）→ 横向滚动
    if (cards.size > 1 && cards.first().metadata.aiStr("layout") == "horizontal") {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            cards.forEach { c -> Box(Modifier.width(300.dp)) { AiCardItem(c, onCopy) } }
        }
        return
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val maxCols = when {
            maxWidth >= 840.dp -> 3
            maxWidth >= 600.dp -> 2
            else -> 1
        }
        if (maxCols == 1) {
            Column(Modifier.fillMaxWidth()) {
                cards.forEachIndexed { idx, card ->
                    AiCardItem(card, onCopy, Modifier.padding(top = if (idx == 0) 6.dp else 8.dp, bottom = if (idx == cards.lastIndex) 8.dp else 0.dp))
                }
            }
        } else {
            // 宽屏：连续的同组紧凑卡按 maxCols 并排，其它卡占满整行
            val rows = ArrayList<List<AiCardSpec>>()
            var i = 0
            while (i < cards.size) {
                val c = cards[i]
                if (c.type in AI_COMPACT_TYPES && c.status == "success") {
                    val group = ArrayList<AiCardSpec>()
                    while (i < cards.size && group.size < maxCols && cards[i].type in AI_COMPACT_TYPES && cards[i].status == "success") {
                        group.add(cards[i]); i++
                    }
                    rows.add(group)
                } else { rows.add(listOf(c)); i++ }
            }
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                rows.forEachIndexed { ri, group ->
                    Row(Modifier.fillMaxWidth().padding(top = if (ri == 0) 6.dp else 0.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        group.forEach { c ->
                            Box(Modifier.weight(1f)) { AiCardItem(c, onCopy) }
                        }
                        repeat(maxCols - group.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

@Composable
internal fun AiCardItem(card: AiCardSpec, onCopy: (String) -> Unit, modifier: Modifier = Modifier) {
    val cs = CouiTheme.colorScheme
    val ctx = LocalContext.current
    val cardSource = LocalCardSource.current
    // 分享截图用：深色主题卡片底色半透明（card=10%白）→ 录出的位图透明底，白字在相册白底上消失；
    // 截帧时先铺「卡片色合成到页面背景色」得到的不透明底色。
    val shareBg = cs.card.compositeOver(cs.background)
    var favorite by remember(card.raw, CardFavorites.version) { mutableStateOf(CardFavorites.isFavorite(ctx, card)) }
    var pendingFav by remember(card.raw) { mutableStateOf<Boolean?>(null) }
    var expanded by remember(card.raw) { mutableStateOf(false) }
    val graphicsLayer = rememberGraphicsLayer()
    var capturing by remember { mutableStateOf(false) }
    var sharing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val shareCardText: () -> Unit = {
        runCatching {
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, aiCardToText(card))
            }
            ctx.startActivity(Intent.createChooser(send, "分享卡片").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        Unit
    }
    val share: () -> Unit = {
        if (!sharing) {
            sharing = true
            scope.launch {
                capturing = true
                var bmp: android.graphics.Bitmap? = null
                try {
                    // 等两帧：capturing=true 让卡片头隐藏动作按钮，下一帧绘制录进 graphicsLayer
                    withFrameNanos { }
                    withFrameNanos { }
                    bmp = graphicsLayer.toImageBitmap().asAndroidBitmap()
                } catch (_: Throwable) {
                    bmp = null
                }
                capturing = false
                sharing = false
                val shared = bmp?.let { b ->
                    withContext(Dispatchers.IO) {
                        runCatching {
                            val dir = File(ctx.cacheDir, "card_share").apply { mkdirs() }
                            val f = File(dir, "card_" + System.currentTimeMillis() + ".png")
                            FileOutputStream(f).use { outs ->
                                b.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, outs)
                            }
                            val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", f)
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "image/png"
                                putExtra(Intent.EXTRA_STREAM, uri)
                                putExtra(Intent.EXTRA_TEXT, card.title.ifBlank { aiTypeLabel(card.type) })
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            ctx.startActivity(Intent.createChooser(send, "分享卡片").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            true
                        }.getOrDefault(false)
                    }
                } ?: false
                if (!shared) shareCardText()
            }
        }
    }
    when (card.status) {
        "loading" -> {
            AiSkeletonCard(card, modifier)
            return
        }
        "error" -> {
            AiStateCard(
                card,
                "加载失败",
                card.data.aiStr("message").ifBlank { card.description.ifBlank { "卡片生成失败" } },
                aiToneColor("red"),
                onCopy,
                modifier,
            )
            return
        }
        "empty" -> {
            AiStateCard(
                card,
                "暂无数据",
                card.description.ifBlank { "这张卡片没有可展示的数据" },
                cs.onSurfaceVariant,
                onCopy,
                modifier,
            )
            return
        }
    }
    if (card.type == "unknown") {
        AiUnknownCard(card, onCopy, modifier)
        return
    }
    val canExpand = (card.type == "expandable" && (card.data.aiArr("details")?.length() ?: 0) > 0) ||
        (card.type == "research" && (card.data.aiArr("sections")?.length() ?: 0) > 0) ||
        (card.type == "code" && card.data.aiStr("code").lines().size > 12)
    InlineCard(
        modifier.drawWithContent {
            // 注意：不能在 graphicsLayer.record 块内拿块的 this(GraphicsLayerScope) 当 Density 调 createOutline，
            // 否则会踩 CanvasDrawScope/LayoutNodeDrawScope 的 getDensity 无限递归 → StackOverflowError 闪退。
            // 轮廓在录制块外用显式 Density 预先算好，失败则退回 drawRect 兜底。
            val outline = try {
                if (size.minDimension > 0f) {
                    InlineCardShape.createOutline(size, layoutDirection, Density(density, fontScale))
                } else {
                    null
                }
            } catch (_: Throwable) {
                null
            }
            graphicsLayer.record {
                // 按卡片圆角轮廓铺不透明底；不能 drawRect 整块（会把圆角外四角盖成直角）
                if (outline != null) drawOutline(outline, shareBg) else drawRect(shareBg)
                this@drawWithContent.drawContent()
            }
            drawLayer(graphicsLayer)
        },
    ) {
        AiCardHead(
            card,
            expanded,
            canExpand,
            favorite,
            showActions = !capturing,
            onToggle = { expanded = !expanded },
            onFavorite = { pendingFav = favorite },
            onCopy = { onCopy(aiCardToText(card)) },
            onShare = share,
        )
        Column(Modifier.fillMaxWidth()) {
            when (card.type) {
                "hero" -> AiHeroBody(card)
                "statistic" -> AiStatisticBody(card)
                "comparison" -> AiComparisonBody(card)
                "ranking" -> AiRankingBody(card)
                "progress" -> AiProgressBody(card)
                "warning" -> AiWarningBody(card)
                "summary" -> AiSummaryBody(card)
                "timeline" -> AiTimelineBody(card)
                "sources" -> AiSourcesBody(card)
                "expandable" -> AiExpandableBody(card, expanded)
                "chart" -> AiChartBody(card)
                "table" -> AiTableBody(card)
                "prediction" -> AiPredictionBody(card)
                "research" -> AiResearchBody(card, expanded)
                "evidence" -> AiEvidenceBody(card)
                "proscons" -> AiProsConsBody(card)
                "decision" -> AiDecisionBody(card)
                "workflow" -> AiWorkflowBody(card)
                "dashboard" -> AiDashboardBody(card)
                "profile" -> AiProfileBody(card)
                "feature" -> AiFeatureBody(card)
                "recommendation" -> AiRecommendationBody(card)
                "code" -> AiCodeBody(card, expanded, onCopy)
                "file" -> AiFileBody(card, onCopy)
                "media" -> AiMediaBody(card, onCopy)
                "calendar" -> AiCalendarBody(card)
                "map" -> AiMapBody(card)
                "form" -> AiFormBody(card, onCopy)
                "bento" -> AiBentoBody(card)
                else -> AiGenericBody(card)
            }
        }
    }
    pendingFav?.let { willRemove ->
        if (willRemove) {
            Dialog(
                onDismissRequest = { pendingFav = null },
                title = "取消收藏",
                message = "从收藏中删除这张卡片？",
                dismissAction = CouiDialogAction("取消", onClick = { pendingFav = null }),
                confirmAction = dangerAction(text = "删除") {
                    favorite = false
                    CardFavorites.setFavorite(ctx, card, false, cardSource)
                    pendingFav = null
                },
            )
        } else {
            Dialog(
                onDismissRequest = { pendingFav = null },
                title = "收藏卡片",
                message = "收藏这张卡片？可在「收藏卡片」页查看。",
                dismissAction = CouiDialogAction("取消", onClick = { pendingFav = null }),
                confirmAction = CouiDialogAction("收藏", style = CouiButtonStyle.Primary, onClick = {
                    favorite = true
                    CardFavorites.setFavorite(ctx, card, true, cardSource)
                    pendingFav = null
                }),
            )
        }
    }
}

// ───────────────────────────── 10 种核心卡片 body ─────────────────────────────

@Composable
internal fun AiPendingPlaceholder(final: Boolean) {
    val cs = CouiTheme.colorScheme
    if (!final) {
        InlineCard {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(CouiPageDefaults.rowPadding),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CouiText(text = "卡片生成中…", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant)
                repeat(3) { i ->
                    Box(
                        Modifier
                            .fillMaxWidth(if (i == 2) 0.6f else 1f)
                            .height(12.dp)
                            .clip(CouiShape(6.dp, 3f))
                            .background(cs.onSurface.copy(alpha = 0.08f)),
                    )
                }
            }
        }
    } else {
        InlineCard {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(CouiPageDefaults.rowPadding),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                CouiText(text = "卡片未完成", kind = CouiTextKind.ItemTitle, color = cs.onSurface)
                CouiText(text = "卡片围栏没有闭合，内容未渲染。", kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun AiCardParseErrorCard(message: String, raw: String, onCopy: (String) -> Unit) {
    val cs = CouiTheme.colorScheme
    InlineCard {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(CouiPageDefaults.rowPadding),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CouiText(
                    modifier = Modifier.weight(1f),
                    text = "卡片数据异常",
                    kind = CouiTextKind.ItemTitle,
                    color = cs.onSurface,
                )
                AiAction("复制原文") { onCopy(raw) }
            }
            CouiText(text = message, kind = CouiTextKind.ItemSummary, color = cs.onSurfaceVariant)
            CouiText(
                text = raw,
                kind = CouiTextKind.GroupFooter,
                color = cs.onSurfaceVariant,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

// ───────────────────────────── 第二批：9 种组合卡片 body ─────────────────────────────
