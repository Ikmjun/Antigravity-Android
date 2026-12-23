package com.agyapp.client

import android.annotation.SuppressLint
import android.os.Build
import android.graphics.Color as AndroidColor
import android.view.View
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.itos.coui.backdrop.rememberCouiBackdrop
import com.itos.coui.icons.CouiIcons
import com.itos.coui.theme.CouiTheme
import com.itos.coui.topappbar.CouiTopAppBarDefaults
import com.itos.coui.topappbar.TopAppBar
import com.itos.coui.topappbar.TopAppBarButton

/** WebView 卡片的「放大」二级页面：全屏显示该 HTML，可正常上下滚动查看。 */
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
    var reloadKey by remember(html) { mutableStateOf(0) }
    val statusBarDp = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBarDp = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val topInsetDp = CouiTopAppBarDefaults.height + statusBarDp
    // 注意：HTML 有 viewport width=device-width，1 CSS px == 1 dp；这里必须传 dp 整数，
    // 传物理像素（roundToPx）会被放大 ~3 倍（顶栏模糊条/留白变成三倍高的一大块白区）。
    val topInsetCss = topInsetDp.value.toInt()
    val navInsetCss = navBarDp.value.toInt()
    // 顶栏模糊交给页面内 CSS backdrop-filter（WebView 全屏，滚动/模糊都在 WebView 里完成，不走 Compose 合成）
    val htmlWithViewport = remember(html, isDark, topInsetCss, navInsetCss) {
        injectZoomChrome(ensureViewport(rewriteCdnToLocal(adaptHtmlForTheme(html, isDark))), topInsetCss, navInsetCss, isDark)
    }
    val wvRef = remember { mutableStateOf<WebView?>(null) }
    val clipboard = LocalClipboardManager.current
    val barBackdrop = rememberCouiBackdrop()
    var textZoom by remember(html) { mutableStateOf(100) }

    BackHandler { onBack() }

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

    Box(Modifier.fillMaxSize().background(cs.background)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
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
                    isVerticalScrollBarEnabled = true
                    overScrollMode = View.OVER_SCROLL_ALWAYS
                    webViewClient = object : WebViewClient() {
                        override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? =
                            serveLocalAsset(view, request?.url?.toString())
                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean = true
                        @Deprecated("Deprecated in Java")
                        override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean = true

                        override fun onPageFinished(view: WebView?, url: String?) {
                            super.onPageFinished(view, url)
                            val w = view ?: return
                            if (isDark) {
                                w.postDelayed({
                                    if (w.isAttachedToWindow) w.evaluateJavascript(DARK_LIFT_JS, null)
                                }, 120)
                            }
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
        // COUI 顶栏：透明底色（模糊条在网页里），复用 COUI 的排版/返回钮/间距；
        // 不传真实 backdrop（WebView 像素进不了 Compose 采样层），喂一个空 backdrop 避免 checkNotNull 崩溃和误采样。
        TopAppBar(
            backdrop = barBackdrop,
            useCouiBlur = false,
            colors = CouiTopAppBarDefaults.colors(
                backgroundColor = Color.Transparent,
                titleColor = cs.onSurface,
                navigationIconColor = cs.onSurface,
                actionIconColor = cs.onSurface,
            ),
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
                InlineCardButton(text = "A-", onClick = { textZoom = (textZoom - 10).coerceAtLeast(70) })
                InlineCardButton(text = "A+", onClick = { textZoom = (textZoom + 10).coerceAtMost(160) })
                InlineCardButton(text = "复制", onClick = { clipboard.setText(AnnotatedString(html)) })
            },
        )
    }
}

/**
 * 放大页的「顶栏模糊」：
 *  - body 加 padding-top(状态栏+顶栏高) / padding-bottom(导航栏高)，内容从顶栏下开始；
 *  - 顶部插一条 fixed 的毛玻璃条（backdrop-filter），页面内容滚到它下面时被实时模糊。
 * 模糊由 Chromium 合成，不经过 Compose 的 backdrop 采样层（AndroidView 像素进不去，且逐帧录整屏会掉帧）。
 */
internal fun injectZoomChrome(html: String, topDp: Int, bottomDp: Int, dark: Boolean): String {
    // 参数单位是 dp（HTML 声明 width=device-width 时 1 CSS px == 1 dp），直接写成 px 即可。
    val tint = if (dark) "rgba(22,22,24,0.55)" else "rgba(250,250,250,0.55)"
    val style = "<style>" +
        "body{padding-top:${topDp}px !important;padding-bottom:${bottomDp}px !important;box-sizing:border-box;}" +
        "#agyzoomblur{position:fixed;left:0;right:0;top:0;height:${topDp}px;z-index:2147483647;pointer-events:none;" +
        "background:$tint;-webkit-backdrop-filter:blur(14px);backdrop-filter:blur(14px);}" +
        // 滚动期间关掉 backdrop-filter：实时模糊每帧重算太贵，手机滑动会卡住；停手 180ms 后再恢复
        "#agyzoomblur.agy-noblur{-webkit-backdrop-filter:none !important;backdrop-filter:none !important;}" +
        "</style>"
    val chrome = "<div id=\"agyzoomblur\"></div>" +
        "<script>(function(){var el=document.getElementById('agyzoomblur');if(!el)return;var t=0;" +
        "window.addEventListener('scroll',function(){" +
        "if(!el.classList.contains('agy-noblur'))el.classList.add('agy-noblur');" +
        "clearTimeout(t);t=setTimeout(function(){el.classList.remove('agy-noblur');},180);},{passive:true});" +
        "})();</script>"
    val headRe = Regex("<head[^>]*>", RegexOption.IGNORE_CASE)
    val bodyRe = Regex("<body[^>]*>", RegexOption.IGNORE_CASE)
    val withStyle = if (headRe.containsMatchIn(html)) headRe.replace(html) { it.value + style } else style + html
    return if (bodyRe.containsMatchIn(withStyle)) bodyRe.replace(withStyle) { it.value + chrome } else chrome + withStyle
}
