package com.agyapp.client

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.view.View
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

/**
 * 对话正文里内嵌的 WebView 卡片：模型在回复里用
 *   ```webview 320
 *   <!doctype html>…
 *   ```
 * 围栏包一段 HTML（可以是 ECharts / Chart.js、也可以是纯 SVG/CSS 图表），
 * 这里直接渲染成可交互的图表，而不是把源码当代码块贴出来。
 *
 * 安全：JS 开启（图表库需要），但关掉文件/内容访问、禁止页面内跳转、不注入任何 JavascriptInterface。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun InlineWebViewBlock(
    html: String,
    heightDp: Int,
    color: Color,
    muted: Color,
    accent: Color,
    onCopy: () -> Unit,
) {
    var expanded by remember(html) { mutableStateOf(false) }
    var reloadKey by remember(html) { mutableStateOf(0) }
    val wvRef = remember { mutableStateOf<WebView?>(null) }
    // update lambda 每次重组都会跑：把 hash 和 viewport 包装结果记住，别每次重算正则/哈希
    val htmlKey = remember(html) { html.hashCode() }
    val htmlWithViewport = remember(html) { ensureViewport(html) }

    val screenHeight = LocalConfiguration.current.screenHeightDp
    val collapsedH = heightDp.coerceIn(120, 900)
    val targetH = if (expanded) maxOf(collapsedH, (screenHeight * 0.72f).toInt().coerceIn(320, 1100)) else collapsedH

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

    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 8.dp),
    ) {
        InlineCard {
            InlineCardHeader(
                title = "可视化图表",
                actions = {
                    InlineCardButton(text = if (expanded) "收起" else "放大") { expanded = !expanded }
                    InlineCardButton(text = "刷新") { reloadKey++ }
                    InlineCardButton(text = "复制") { onCopy() }
                },
            )
            AndroidView(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(targetH.dp),
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = false
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        settings.setSupportZoom(false)
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = false
                        isHorizontalScrollBarEnabled = true
                        settings.builtInZoomControls = false
                        settings.displayZoomControls = false
                        settings.mediaPlaybackRequiresUserGesture = true
                        settings.cacheMode = WebSettings.LOAD_DEFAULT
                        setBackgroundColor(AndroidColor.TRANSPARENT)
                        isVerticalScrollBarEnabled = false
                        overScrollMode = View.OVER_SCROLL_NEVER
                        webViewClient = object : WebViewClient() {
                            // 页面里不许跳走：外链点和点自己都吞掉，卡片只负责展示
                            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean = true
                            @Deprecated("Deprecated in Java")
                            override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean = true
                        }
                        wvRef.value = this
                    }
                },
                update = { w ->
                    val key = "$reloadKey#$htmlKey"
                    if (w.tag != key) {
                        w.tag = key
                        w.loadDataWithBaseURL(null, htmlWithViewport, "text/html", "utf-8", null)
                    }
                },
            )
        }
    }
}

/** 给没有 viewport meta 的页面补上 meta：否则 WebView 会按 980px 布局再整体缩放，字会很小。 */
internal fun ensureViewport(html: String): String {
    val clean = html.replace("<\\/", "</")
    if (clean.contains("name=\"viewport\"", ignoreCase = true) ||
        clean.contains("name='viewport'", ignoreCase = true) ||
        clean.contains("name=viewport", ignoreCase = true)
    ) {
        return clean
    }
    val meta = "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">"
    return if (clean.contains("<head", ignoreCase = true)) {
        clean.replace(Regex("<head[^>]*>", RegexOption.IGNORE_CASE)) { it.value + meta }
    } else {
        meta + clean
    }
}
