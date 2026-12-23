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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInteropFilter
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
import com.itos.coui.topappbar.TopAppBar
import com.itos.coui.topappbar.TopAppBarButton
import kotlin.math.abs

/** pointerInteropFilter 的纵向手势状态（与 InlineWebView.kt 里同一套做法）。 */
private class ZoomGestureState {
    var downX = 0f
    var downY = 0f
    var lastY = 0f
    var handedToScroll = false
    var vertical = false
    /** 上次事件以来我们施加给列表的滚动量（用于抵消节点局部坐标的位移污染）。 */
    var scrollCarry = 0f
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
    val listState = rememberLazyListState()
    val gesture = remember { ZoomGestureState() }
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
            item(key = "html") {
                AndroidView(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(wvHeightDp.dp)
                        .pointerInteropFilter { ev ->
                            val w = wvRef.value ?: return@pointerInteropFilter false
                            when (ev.actionMasked) {
                                MotionEvent.ACTION_DOWN -> {
                                    gesture.downX = ev.x
                                    gesture.downY = ev.y
                                    gesture.lastY = ev.y
                                    gesture.handedToScroll = false
                                    gesture.vertical = false
                                    gesture.scrollCarry = 0f
                                    w.dispatchTouchEvent(ev)
                                    true
                                }
                                MotionEvent.ACTION_MOVE -> {
                                    // pointerInteropFilter 的 MotionEvent 是节点局部坐标：上一帧我们滚了列表，节点自己也会跟着移，
                                    // 下一帧的 ev.y 里就被扣掉了这段位移 → 真实手指位移要减掉上次施加的滚动量 scrollCarry。
                                    val localDelta = ev.y - gesture.lastY
                                    gesture.lastY = ev.y
                                    val dyStep = localDelta - gesture.scrollCarry
                                    gesture.scrollCarry = 0f
                                    if (!gesture.vertical) {
                                        val dx = abs(ev.x - gesture.downX)
                                        val dyAbs = abs(ev.y - gesture.downY)
                                        if (dyAbs > touchSlop && dyAbs > dx * 1.2f) gesture.vertical = true
                                    }
                                    when {
                                        !gesture.vertical -> {
                                            // 还没判方向（含横向滑动）：交给 WebView
                                            w.dispatchTouchEvent(ev)
                                            true
                                        }
                                        gesture.handedToScroll -> {
                                            // 已交给 LazyColumn：按像素滚列表（dispatchRawDelta 自己夹紧边界）
                                            gesture.scrollCarry = listState.dispatchRawDelta(-dyStep)
                                            true
                                        }
                                        else -> {
                                            // 纵向：WebView 内部还能滚就让它滚，否则取消它的手势并交给 LazyColumn
                                            val dir = if (dyStep < 0f) 1 else -1
                                            if (w.canScrollVertically(dir)) {
                                                w.dispatchTouchEvent(ev)
                                            } else {
                                                gesture.handedToScroll = true
                                                val cancel = MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }
                                                w.dispatchTouchEvent(cancel)
                                                cancel.recycle()
                                                gesture.scrollCarry = listState.dispatchRawDelta(-dyStep)
                                            }
                                            true
                                        }
                                    }
                                }
                                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                                    if (!gesture.handedToScroll) w.dispatchTouchEvent(ev)
                                    gesture.handedToScroll = false
                                    gesture.vertical = false
                                    gesture.scrollCarry = 0f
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
