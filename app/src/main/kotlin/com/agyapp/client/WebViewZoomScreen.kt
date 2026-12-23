package com.agyapp.client

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.os.Build
import android.view.View
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.itos.coui.icons.CouiIcons
import com.itos.coui.layout.Scaffold
import com.itos.coui.theme.CouiTheme
import com.itos.coui.topappbar.TopAppBar
import com.itos.coui.topappbar.TopAppBarButton

/** WebView 卡片的「放大」二级页面：全屏显示该 HTML，可正常上下滚动查看。 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun WebViewZoomScreen(html: String, title: String, onBack: () -> Unit) {
    val isDark = CouiTheme.isDark
    val displayTitle = remember(title, html) {
        title.trim().ifBlank {
            Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                .find(html)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        }.ifBlank { "可视化图表" }
    }
    var reloadKey by remember(html) { mutableStateOf(0) }
    val htmlWithViewport = remember(html, isDark) { ensureViewport(rewriteCdnToLocal(adaptHtmlForTheme(html, isDark))) }
    val wvRef = remember { mutableStateOf<WebView?>(null) }
    val clipboard = LocalClipboardManager.current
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

    Scaffold(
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
            Modifier
                .fillMaxSize()
                .padding(pad)
                .navigationBarsPadding(),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                InlineCardButton(text = "A-", onClick = { textZoom = (textZoom - 10).coerceAtLeast(70) })
                InlineCardButton(text = "A+", onClick = { textZoom = (textZoom + 10).coerceAtMost(160) })
                InlineCardButton(text = "复制原文", onClick = { clipboard.setText(AnnotatedString(html)) })
            }
            AndroidView(
                modifier = Modifier.fillMaxWidth().weight(1f),
                factory = { ctx ->
                    WebView(ctx).apply {
                        setBackgroundColor(AndroidColor.TRANSPARENT)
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
        }
    }
}
