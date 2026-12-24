package com.agyapp.client

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.os.Build
import android.view.MotionEvent
import android.view.View
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.calculateTargetValue
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import com.itos.coui.icon.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.itos.coui.icons.CouiIcons
import com.itos.coui.layout.Scaffold
import com.itos.coui.theme.CouiTheme
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.textfield.UnderlinedTextField
import com.itos.coui.topappbar.TopAppBar
import com.itos.coui.topappbar.TopAppBarButton
import kotlinx.coroutines.launch
import kotlin.math.abs

/** pointerInteropFilter 的纵向手势状态（与 InlineWebView.kt 里同一套做法）。 */
private class ZoomGestureState {
    var downX = 0f
    /** 该 AndroidView 节点在 Compose 根坐标系里的 top（onGloballyPositioned 更新），用来把局部 y 还原成稳定屏幕坐标。 */
    var nodeTop = 0f
    /** 上一帧手指的「屏幕 Y」= ev.y + nodeTop。 */
    var lastFingerY = 0f
    var downFingerY = 0f
    var handedToScroll = false
    var vertical = false
    var lastTime = 0L
    var velY = 0f
}

/**
 * WebView 卡片的「放大」二级页面。
 *
 * 滚动用 COUI 的原生滚动：正文是【不可滚的、高度=实测 HTML 内容高度的 WebView】，装在 COUI LazyColumn 里；
 * 顶栏用 COUI TopAppBar(useCouiBlur=true)，其 backdrop 由 COUI Scaffold 录制（正文从顶栏下滚过 → 真·原生模糊）。
 * 不能用「WebView 自己滚 + 页面内 CSS 模糊」那套：WebView 像素进不了 COUI 采样层，CSS 实时模糊又太贵会卡。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun WebViewZoomScreen(html: String, title: String, onBack: () -> Unit) {
    val cs = CouiTheme.colorScheme
    val isDark = CouiTheme.isDark
    val displayTitle = remember(title, html) {
        title.trim().ifBlank {
            Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                .find(html)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        }.ifBlank { "可视化图表" }
    }
    val density = LocalDensity.current
    val screenHeightDp = LocalConfiguration.current.screenHeightDp
    var reloadKey by remember(html) { mutableStateOf(0) }
    var contentHeightDp by remember(html) { mutableStateOf(0) }
    val htmlWithViewport = remember(html, isDark) {
        ensureViewport(rewriteCdnToLocal(adaptHtmlForTheme(html, isDark)))
    }
    val wvRef = remember { mutableStateOf<WebView?>(null) }
    val clipboard = LocalClipboardManager.current
    var textZoom by remember(html) { mutableStateOf(100) }
    var showFind by remember(html) { mutableStateOf(false) }
    var findQuery by remember(html) { mutableStateOf("") }
    var findTotal by remember(html) { mutableStateOf(0) }
    var findIdx by remember(html) { mutableStateOf(0) }
    val listState = rememberLazyListState()
    val gesture = remember { ZoomGestureState() }
    val scope = rememberCoroutineScope()
    val touchSlop = LocalViewConfiguration.current.touchSlop
    // 未测到内容高度前先给个屏幕高的占位，量到后按内容高撑开
    val wvHeightDp = if (contentHeightDp > 0) contentHeightDp.coerceIn(120, 20000) else screenHeightDp

    BackHandler { onBack() }

    LaunchedEffect(textZoom) {
        contentHeightDp = 0
        wvRef.value?.let { w ->
            w.settings.textZoom = textZoom
            w.reload()
        }
    }

    LaunchedEffect(showFind, findQuery) {
        val w = wvRef.value ?: return@LaunchedEffect
        if (!showFind || findQuery.isBlank()) {
            w.clearMatches()
            findTotal = 0
            findIdx = 0
        } else {
            w.findAllAsync(findQuery)
        }
    }

    DisposableEffect(html) {
        onDispose {
            runCatching {
                wvRef.value?.let { w ->
                    w.stopLoading()
                    w.loadUrl("about:blank")
                    w.destroy()
                }
            }
            wvRef.value = null
        }
    }

    Scaffold(
        containerColor = cs.background,
        topBar = {
            TopAppBar(
                useCouiBlur = true,
                title = { ScreenTitle(text = displayTitle) },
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
                                .clickable(onClick = onBack),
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
                actions = {
                    InlineCardMore(
                        listOf(
                            "字号 －" to { textZoom = (textZoom - 10).coerceAtLeast(70) },
                            "字号 ＋" to { textZoom = (textZoom + 10).coerceAtMost(160) },
                            "查找文字" to { showFind = !showFind },
                            "复制原文" to { clipboard.setText(AnnotatedString(html)) },
                        ),
                    )
                },
            )
        },
    ) { pad ->
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = pad.calculateTopPadding(), bottom = pad.calculateBottomPadding()),
        ) {
            if (showFind) {
                item(key = "findbar") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        UnderlinedTextField(
                            modifier = Modifier.weight(1f),
                            value = findQuery,
                            onValueChange = { findQuery = it },
                            placeholder = "在页面中查找",
                            clearable = findQuery.isNotEmpty(),
                        )
                        Spacer(Modifier.size(8.dp))
                        Text(
                            text = "${if (findTotal > 0) findIdx else 0}/$findTotal",
                            kind = CouiTextKind.GroupFooter,
                            color = cs.onSurfaceVariant,
                        )
                        Text(
                            text = "下一个",
                            kind = CouiTextKind.ItemValue,
                            color = cs.accent,
                            modifier = Modifier
                                .clickable { wvRef.value?.findNext(true) }
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                        )
                        Text(
                            text = "关闭",
                            kind = CouiTextKind.ItemValue,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier
                                .clickable {
                                    showFind = false
                                    findQuery = ""
                                    wvRef.value?.clearMatches()
                                }
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                        )
                    }
                }
            }
            item(key = "html") {
                AndroidView(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(wvHeightDp.dp)
                        .onGloballyPositioned { gesture.nodeTop = it.positionInRoot().y }
                        .pointerInteropFilter { ev ->
                            val w = wvRef.value ?: return@pointerInteropFilter false
                            when (ev.actionMasked) {
                                MotionEvent.ACTION_DOWN -> {
                                    gesture.downX = ev.x
                                    // 注意：pointerInteropFilter 的 MotionEvent 是 Compose 从 PointerEvent 重构的，
                                    // rawY == 局部 y（不是屏幕坐标）；必须用 nodeTop 把局部 y 还原成稳定的屏幕 Y。
                                    val fy = ev.y + gesture.nodeTop
                                    gesture.downFingerY = fy
                                    gesture.lastFingerY = fy
                                    gesture.handedToScroll = false
                                    gesture.vertical = false
                                    gesture.lastTime = ev.eventTime
                                    gesture.velY = 0f
                                    w.dispatchTouchEvent(ev)
                                    true
                                }
                                MotionEvent.ACTION_MOVE -> {
                                    val fingerY = ev.y + gesture.nodeTop
                                    val dyStep = fingerY - gesture.lastFingerY
                                    gesture.lastFingerY = fingerY
                                    val nowMs = ev.eventTime
                                    val dtMs = nowMs - gesture.lastTime
                                    if (dtMs > 0L) {
                                        val inst = dyStep / dtMs * 1000f
                                        gesture.velY = gesture.velY * 0.6f + inst * 0.4f
                                    }
                                    gesture.lastTime = nowMs
                                    if (!gesture.vertical) {
                                        val dx = abs(ev.x - gesture.downX)
                                        val dyAbs = abs(fingerY - gesture.downFingerY)
                                        if (dyAbs > touchSlop && dyAbs > dx * 1.2f) gesture.vertical = true
                                    }
                                    when {
                                        !gesture.vertical -> {
                                            w.dispatchTouchEvent(ev)
                                            true
                                        }
                                        gesture.handedToScroll -> {
                                            listState.dispatchRawDelta(-dyStep)
                                            true
                                        }
                                        else -> {
                                            val dir = if (dyStep < 0f) 1 else -1
                                            if (w.canScrollVertically(dir)) {
                                                w.dispatchTouchEvent(ev)
                                            } else {
                                                gesture.handedToScroll = true
                                                val cancel = MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }
                                                w.dispatchTouchEvent(cancel)
                                                cancel.recycle()
                                                listState.dispatchRawDelta(-dyStep)
                                            }
                                            true
                                        }
                                    }
                                }
                                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                                    if (ev.actionMasked == MotionEvent.ACTION_UP && gesture.handedToScroll) {
                                        val v = gesture.velY
                                        if (abs(v) > 80f) {
                                            val decay = exponentialDecay<Float>()
                                            val dist = decay.calculateTargetValue(0f, -v)
                                            if (abs(dist) > 4f) {
                                                scope.launch { listState.animateScrollBy(dist) }
                                            }
                                        }
                                    }
                                    if (!gesture.handedToScroll) w.dispatchTouchEvent(ev)
                                    gesture.handedToScroll = false
                                    gesture.vertical = false
                                    true
                                }
                                else -> {
                                    if (!gesture.handedToScroll) w.dispatchTouchEvent(ev)
                                    true
                                }
                            }
                        },
                    factory = { ctx ->
                        WebView(ctx).apply {
                            setBackgroundColor(cs.background.toArgb())
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = false
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            settings.setSupportZoom(false)
                            settings.useWideViewPort = true
                            settings.loadWithOverviewMode = false
                            settings.builtInZoomControls = false
                            settings.displayZoomControls = false
                            settings.mediaPlaybackRequiresUserGesture = true
                            settings.cacheMode = WebSettings.LOAD_DEFAULT
                            isVerticalScrollBarEnabled = false
                            overScrollMode = View.OVER_SCROLL_NEVER
                            webViewClient = object : WebViewClient() {
                                override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? =
                                    serveLocalAsset(view, request?.url?.toString())
                                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean = true
                                @Deprecated("Deprecated in Java")
                                override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean = true

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    super.onPageFinished(view, url)
                                    val w = view ?: return
                                    fun probe(delayMs: Long) {
                                        w.postDelayed({
                                            if (!w.isAttachedToWindow) return@postDelayed
                                            w.evaluateJavascript(if (isDark) DARK_LIFT_JS else LIGHT_DIM_JS, null)
                                            w.evaluateJavascript(MEASURE_HEIGHT_JS) { raw ->
                                                val px = raw?.trim('"')?.toFloatOrNull() ?: 0f
                                                // CSS px == dp（viewport width=device-width）
                                                if (px >= 60f) contentHeightDp = px.toInt()
                                            }
                                        }, delayMs)
                                    }
                                    probe(120)
                                    probe(500)
                                    probe(1200)
                                }
                            }
                            setFindListener { ordinal, total, _ ->
                                findIdx = ordinal
                                findTotal = total
                            }
                            wvRef.value = this
                        }
                    },
                    update = { w ->
                        if (w.settings.textZoom != textZoom) w.settings.textZoom = textZoom
                        val key = "$reloadKey|" + htmlWithViewport.hashCode()
                        if (w.tag != key) {
                            w.tag = key
                            w.loadDataWithBaseURL(null, htmlWithViewport, "text/html", "utf-8", null)
                        }
                    },
                )
                // 底部留白（放在 item 内，随 LazyColumn 一起滚）
                Spacer(
                    Modifier
                        .fillMaxWidth()
                        .height(pad.calculateBottomPadding() + 12.dp)
                        .navigationBarsPadding(),
                )
            }
        }
    }
}
