package com.agyapp.client

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.view.View
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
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
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
    val shape = RoundedCornerShape(12.dp)
    var expanded by remember(html) { mutableStateOf(false) }
    var reloadKey by remember(html) { mutableStateOf(0) }
    val wvRef = remember { mutableStateOf<WebView?>(null) }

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
            .padding(top = 6.dp, bottom = 8.dp)
            .clip(shape)
            .background(color.copy(alpha = 0.055f))
            .border(1.dp, muted.copy(alpha = 0.22f), shape),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .background(color.copy(alpha = 0.045f))
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "可视化 · WebView",
                color = muted,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium,
            )
            Spacer(Modifier.weight(1f))
            Chip(text = if (expanded) "收起" else "放大", muted = muted) { expanded = !expanded }
            Spacer(Modifier.width(6.dp))
            Chip(text = "刷新", muted = muted) { reloadKey++ }
            Spacer(Modifier.width(6.dp))
            Chip(text = "复制", accent = accent) { onCopy() }
        }
        Box(
            Modifier
                .fillMaxWidth()
                .height(0.5.dp)
                .background(muted.copy(alpha = 0.18f)),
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
                    settings.builtInZoomControls = false
                    settings.displayZoomControls = false
                    settings.mediaPlaybackRequiresUserGesture = true
                    settings.cacheMode = WebSettings.LOAD_DEFAULT
                    setBackgroundColor(AndroidColor.TRANSPARENT)
                    isVerticalScrollBarEnabled = false
                    isHorizontalScrollBarEnabled = false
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
                val key = "$reloadKey#" + html.hashCode()
                if (w.tag != key) {
                    w.tag = key
                    w.loadDataWithBaseURL(null, ensureViewport(html), "text/html", "utf-8", null)
                }
            },
        )
    }
}

@Composable
private fun Chip(text: String, accent: Color? = null, muted: Color = Color.Unspecified, onClick: () -> Unit) {
    val fg = accent ?: muted
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(fg.copy(alpha = 0.12f))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = fg,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

/** 给没有 viewport meta 的页面补上 meta：否则 WebView 会按 980px 布局再整体缩放，字会很小。 */
internal fun ensureViewport(html: String): String {
    if (html.contains("name=\"viewport\"", ignoreCase = true) ||
        html.contains("name='viewport'", ignoreCase = true) ||
        html.contains("name=viewport", ignoreCase = true)
    ) {
        return html
    }
    val meta = "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">"
    return if (html.contains("<head", ignoreCase = true)) {
        html.replace(Regex("<head[^>]*>", RegexOption.IGNORE_CASE)) { it.value + meta }
    } else {
        meta + html
    }
}
