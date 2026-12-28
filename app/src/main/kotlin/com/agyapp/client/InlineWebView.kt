package com.agyapp.client

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
import android.view.View
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val ChartExpandSpec = spring<Float>(dampingRatio = 1f, stiffness = 322.2728f)
private val ChartExpandSpecSize = spring<IntSize>(dampingRatio = 1f, stiffness = 322.2728f)

/** 实测内容高度缓存：收起→展开、滚回屏幕时直接复用，不再等 WebView 重新测高。 */
private val measuredHeightCache = android.util.LruCache<String, Int>(16)

/** 图表卡片折叠状态（进程内）：LazyColumn 回收 item 后 remember 会丢，这里按卡片内容键记住。 */
private val chartCollapsedKeys = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

/** 滚出视口的图表 WebView 不立刻销毁：按内容键留最近几个，滚回时直接复用，省掉重建 + 重载 HTML/JS。 */
private val webViewPool = object : android.util.LruCache<String, WebView>(3) {
    override fun entryRemoved(evicted: Boolean, key: String, oldValue: WebView, newValue: WebView?) {
        if (evicted) runCatching { oldValue.stopLoading(); oldValue.loadUrl("about:blank"); oldValue.destroy() }
    }
}

/** 只量内容高度（不改装样式）。 */
internal const val MEASURE_HEIGHT_JS = """(function(){try{var h=Math.max(document.documentElement?document.documentElement.scrollHeight:0,document.body?document.body.scrollHeight:0);var b=document.body;if(b){var sy=(window.pageYOffset||0);for(var i=0;i<b.children.length;i++){var r=b.children[i].getBoundingClientRect();h=Math.max(h,Math.round(r.bottom+sy));}}return h;}catch(e){return 0;}})()"""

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
    title: String = "",
    color: Color,
    muted: Color,
    accent: Color,
    onCopy: () -> Unit,
) {
    var reloadKey by remember(html) { mutableStateOf(0) }
    val wvRef = remember { mutableStateOf<WebView?>(null) }
    val openZoom = LocalWebViewZoom.current
    val isDark = com.itos.coui.theme.CouiTheme.isDark
    val density = LocalDensity.current
    val heightCacheKey = remember(html, isDark) { "${isDark}_${html.hashCode()}_${html.length}" }
    var overflow by remember(html) { mutableStateOf(false) }
    var contentHeightDp by remember(html) { mutableStateOf(measuredHeightCache.get(heightCacheKey) ?: 0) }
    val collapseKey = remember(html) { "chart:" + html.hashCode() + ":" + html.length }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("agy_ui_prefs", android.content.Context.MODE_PRIVATE) }
    val collapsePrefKey = remember(collapseKey) { "chart_collapsed_" + collapseKey }
    var collapsed by remember(collapseKey) {
        mutableStateOf(chartCollapsedKeys[collapseKey] ?: prefs.getBoolean(collapsePrefKey, false))
    }
    // 卡片标题：围栏里给的 title > HTML 的 <title> > 兜底「可视化图表」
    val displayTitle = remember(title, html) {
        title.trim().ifBlank {
            Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                .find(html)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        }.ifBlank { "可视化图表" }
    }
    // update lambda 每次重组都会跑：把 hash 记住，别每次重算正则/哈希
    val htmlKey = remember(html, isDark) { html.hashCode() }
    // HTML 预处理（正则改写）移出主线程，结果为空前不加载，等后台算完再 load
    val htmlWithViewport by produceState(initialValue = "", html, isDark) {
        value = withContext(Dispatchers.Default) {
            ensureViewport(rewriteCdnToLocal(adaptHtmlForTheme(html, isDark)))
        }
    }

    val baseH = heightDp.coerceIn(120, 900)
    // 内容实测高度比声明高时自动长到内容高度（上限 1600dp），避免底部被裁
    val targetH = if (contentHeightDp > 0) contentHeightDp.coerceIn(baseH, 1600) else baseH

    val poolKey = heightCacheKey
    DisposableEffect(poolKey) {
        onDispose {
            val w = wvRef.value
            wvRef.value = null
            if (w != null) {
                runCatching { w.stopLoading() }
                webViewPool.put(poolKey, w) // 超容量的旧 WebView 由 entryRemoved 销毁
            }
        }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 8.dp),
    ) {
        InlineCard {
            InlineCardHeader(
                title = displayTitle,
                showDivider = !collapsed,
                actions = {
                    InlineCardButton(text = if (collapsed) "展开" else "收起") {
                        collapsed = !collapsed
                        chartCollapsedKeys[collapseKey] = collapsed
                        prefs.edit().putBoolean(collapsePrefKey, collapsed).apply()
                    }
                    val mdFence = "```webview $heightDp" + (if (title.isNotBlank()) " " + title else "") + "\n" + html + "\n```"
                    val zoom = openZoom
                    MdCardHeaderActions(
                        mdText = mdFence,
                        title = displayTitle,
                        extra = buildList {
                            if (zoom != null) add("放大" to { zoom(WebViewZoomRequest(html, displayTitle)) })
                            add("刷新" to { reloadKey++ })
                            add("复制" to { onCopy() })
                        },
                    )
                },
            )
            AnimatedVisibility(
                visible = !collapsed,
                enter = expandVertically(ChartExpandSpecSize) + fadeIn(ChartExpandSpec),
                exit = shrinkVertically(ChartExpandSpecSize) + fadeOut(ChartExpandSpec),
            ) {
                AndroidView(
                    modifier = Modifier
                        .fillMaxWidth()
                        // 卡片头用 rowPadding 16dp，内容也要跟它对齐；底部留 16dp，内容就不贴卡片下沿（圆角不会切到内容）
                        .padding(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 16.dp)
                        .height(targetH.dp),
                    factory = { ctx ->
                        webViewPool.remove(poolKey)?.let { reused ->
                            wvRef.value = reused
                            reused
                        } ?: WebView(ctx).apply {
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
                            // AndroidView 不一定吃 Compose 的 clip：让 WebView 自己按「下两角圆 24dp」裁轮廓
                            outlineProvider = object : android.view.ViewOutlineProvider() {
                                override fun getOutline(view: View, outline: android.graphics.Outline) {
                                    val r = 24f * view.resources.displayMetrics.density
                                    val p = android.graphics.Path()
                                    p.addRoundRect(
                                        android.graphics.RectF(0f, 0f, view.width.toFloat(), view.height.toFloat()),
                                        floatArrayOf(0f, 0f, 0f, 0f, r, r, r, r),
                                        android.graphics.Path.Direction.CW,
                                    )
                                    outline.setPath(p)
                                }
                            }
                            clipToOutline = true
                            webViewClient = object : WebViewClient() {
                                override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? =
                                    serveLocalAsset(view, request?.url?.toString())
                                // 页面里不许跳走：外链点和点自己都吞掉，卡片只负责展示
                                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean = true
                                @Deprecated("Deprecated in Java")
                                override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean = true

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    super.onPageFinished(view, url)
                                    val w = view ?: return
                                    fun probe(delayMs: Long, applyColor: Boolean = false) {
                                        w.postDelayed({
                                            if (!w.isAttachedToWindow) return@postDelayed
                                            // 色彩矫正只需第一次探测跑一遍（全元素 getComputedStyle 很贵）
                                            if (applyColor) w.evaluateJavascript(if (isDark) DARK_LIFT_JS else LIGHT_DIM_JS, null)
                                            w.evaluateJavascript(MEASURE_HEIGHT_JS) { raw ->
                                                val px = raw?.trim('"')?.toFloatOrNull() ?: 0f
                                                if (px > 0f) {
                                                    // getBoundingClientRect / scrollHeight 返回 CSS px；viewport 是 width=device-width，
                                                    // 1 CSS px 就是 1 dp，不能再除 density（除完只有真值 1/3，coerceIn 下限又被抬回 baseH，自动长高等于没开）
                                                    val dp = px
                                                    if (dp >= 60f) {
                                                        contentHeightDp = dp.toInt()
                                                        overflow = dp > 1600f
                                                        measuredHeightCache.put(heightCacheKey, dp.toInt())
                                                    }
                                                }
                                            }
                                        }, delayMs)
                                    }
                                    probe(120, applyColor = true)
                                    probe(500)
                                    probe(1200)
                                }
                            }
                            wvRef.value = this
                        }
                    },
                    update = { w ->
                        if (htmlWithViewport.isNotEmpty()) {
                            val key = "$reloadKey#$htmlKey"
                            if (w.tag != key) {
                                w.tag = key
                                overflow = false
                                contentHeightDp = 0
                                w.loadDataWithBaseURL(null, htmlWithViewport, "text/html", "utf-8", null)
                            }
                        }
                    },
                )
                if (overflow && openZoom != null) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { openZoom(WebViewZoomRequest(html, displayTitle)) }
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        com.itos.coui.text.Text(
                            text = "内容没显示全 · 点这里放大查看",
                            kind = com.itos.coui.text.CouiTextKind.GroupFooter,
                            color = com.itos.coui.theme.CouiTheme.colorScheme.accent,
                        )
                    }
                }
            }
        }
    }
}

/**
 * 深色模式色彩矫正：模型常写死浅色底+深色字（如 #1f2937），在深色卡片上完全看不清。
 * 逐个元素看计算样式：把暗色文字按原色相提亮到 L>=72%，把亮色背景换成同色相 26% 亮度的深色半透明。
 * 最后 return 文档 scrollHeight，一并用于测高。
 */
internal const val DARK_LIFT_JS = """
(function(){
  function p(s){var m=s&&s.match(/rgba?\(([^)]+)\)/);if(!m)return null;var a=m[1].split(',').map(parseFloat);return{r:a[0],g:a[1],b:a[2],a:a.length>3?a[3]:1};}
  function L(c){return (0.2126*c.r+0.7152*c.g+0.0722*c.b)/255;}
  function hsl(c){var r=c.r/255,g=c.g/255,b=c.b/255,mx=Math.max(r,g,b),mn=Math.min(r,g,b),l=(mx+mn)/2,h=0,s=0;if(mx!==mn){var d=mx-mn;s=l>0.5?d/(2-mx-mn):d/(mx+mn);if(mx===r)h=(g-b)/d+(g<b?6:0);else if(mx===g)h=(b-r)/d+2;else h=(r-g)/d+4;h*=60;}return[h,s*100,l*100];}
  document.querySelectorAll('body,body *').forEach(function(el){
    var cs=getComputedStyle(el);
    var c=p(cs.color);
    if(c&&c.a>0.05&&L(c)<0.55){var q=hsl(c);el.style.setProperty('color','hsl('+q[0].toFixed(0)+','+q[1].toFixed(0)+'%,'+Math.max(q[2],72).toFixed(0)+'%)','important');}
    var bg=p(cs.backgroundColor);
    if(bg&&bg.a>0.05&&L(bg)>0.6){var q2=hsl(bg);el.style.setProperty('background-color','hsla('+q2[0].toFixed(0)+','+q2[1].toFixed(0)+'%,26%,0.5)','important');}
  });
  try{return Math.max(document.documentElement?document.documentElement.scrollHeight:0,document.body?document.body.scrollHeight:0);}catch(e){return 0;}
})()
"""

/**
 * 浅色模式色彩矫正：模型常写死淡色文字（淡青/淡灰），在浅色卡片背景上对比不足。
 * 逐个元素看计算样式：把过浅的文字（亮度 > 0.68）按原色相压到 L=38%。
 */
internal const val LIGHT_DIM_JS = """
(function(){
  function p(s){var m=s&&s.match(/rgba?\(([^)]+)\)/);if(!m)return null;var a=m[1].split(',').map(parseFloat);return{r:a[0],g:a[1],b:a[2],a:a.length>3?a[3]:1};}
  function L(c){return (0.2126*c.r+0.7152*c.g+0.0722*c.b)/255;}
  function hsl(c){var r=c.r/255,g=c.g/255,b=c.b/255,mx=Math.max(r,g,b),mn=Math.min(r,g,b),l=(mx+mn)/2,h=0,s=0;if(mx!==mn){var d=mx-mn;s=l>0.5?d/(2-mx-mn):d/(mx+mn);if(mx===r)h=(g-b)/d+(g<b?6:0);else if(mx===g)h=(b-r)/d+2;else h=(r-g)/d+4;h*=60;}return[h,s*100,l*100];}
  document.querySelectorAll('body,body *').forEach(function(el){
    var cs=getComputedStyle(el);
    var c=p(cs.color);
    if(c&&c.a>0.05&&L(c)>0.68){var q=hsl(c);el.style.setProperty('color','hsl('+q[0].toFixed(0)+','+q[1].toFixed(0)+'%,38%)','important');}
  });
})()
"""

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

private val adaptWhiteBgRe = Regex("""background(-color)?\s*:\s*(#fff\b|#ffffff\b|white\b|rgba?\(\s*255\s*,\s*255\s*,\s*255[^)]*\))""", RegexOption.IGNORE_CASE)
private val adaptDarkTextRe = Regex("""(?<![a-z-])color\s*:\s*(#333\b|#333333\b|#000\b|#000000\b|black\b|#222\b|#111\b|#1a1a1a\b)""", RegexOption.IGNORE_CASE)
private val adaptHeadRe = Regex("<head[^>]*>", RegexOption.IGNORE_CASE)

/**
 * 深/浅色适配：模型常给 HTML 写死 #fff 背景，在深色界面里就是一张白纸。
 * 深色下把硬编码白底改成 transparent、深色文字改成浅灰，并注入基础样式；浅色只保证页面透明。
 */
internal fun adaptHtmlForTheme(html: String, dark: Boolean): String {
    val body = if (!dark) html else adaptDarkTextRe.replace(adaptWhiteBgRe.replace(html, "background:transparent"), "color:#E6E6E6")
    // 去掉 WebView 里点击/聚焦/选中产生的蓝色框：tap 高亮、focus outline、文本选中高亮
    val noChromeCss =
        "*{-webkit-tap-highlight-color:transparent!important;}" +
        "*:focus,*:focus-visible{outline:none!important;}" +
        "*{-webkit-user-select:none!important;user-select:none!important;-webkit-touch-callout:none!important;}" +
        "input,textarea,select{-webkit-user-select:text!important;user-select:text!important;}"
    // COUI 化覆盖：把模型写死的多彩描边/彩色字/小圆角尽量掰回 COUI（单主色、卡白无描边、24px 圆角、黑灰字、中性 chip）
    val couiPrimary = if (dark) "#1A8CFF" else "#0080FF"
    val couiOn = if (dark) "rgba(255,255,255,.9)" else "rgba(0,0,0,.9)"
    val couiMuted = if (dark) "rgba(255,255,255,.56)" else "rgba(0,0,0,.55)"
    val couiCss =
        // 去掉所有彩色/粗描边（只保留无边框观感；若原样式用 border 区分选中的 chip，下面 chip 规则会补回）
        "*,*::before,*::after{box-shadow:none!important;}" +
        // 统一外卡：大圆角 + 无描边；背景在浅色下用白，深色下交给已有的 adaptWhiteBgRe/中性色处理
        ".card,.box,.tile,.column,.era,.dynasty,.node,section.card,div.card{" +
        "border:none!important;border-radius:24px!important;" + (if (dark) "" else "background:#fff!important;") + "}" +
        // 小圆角统一 12px
        "button,.chip,.tag,.pill,.btn,[role=button]{" +
        "border:none!important;border-radius:999px!important;font-weight:500!important;}" +
        // chip / 可点击项：未选中中性浅底灰字；用属性选择器兜选中态（aria-selected/active/selected）
        "button,.chip,.tag,.pill,.btn,[role=button]{" +
        "background:" + (if (dark) "rgba(255,255,255,.08)" else "rgba(0,0,0,.06)") + "!important;" +
        "color:" + couiMuted + "!important;}" +
        "button.active,.chip.active,.tag.active,.pill.active,.btn.active," +
        "[role=button].active,[aria-selected=true],[aria-pressed=true],.selected,.on{" +
        "background:" + (if (dark) "rgba(26,140,255,.22)" else "rgba(0,128,255,.14)") + "!important;" +
        "color:" + couiPrimary + "!important;}" +
        // 链接/强调字统一主色（如果原来是彩色）
        "a{color:" + couiPrimary + "!important;text-decoration:none!important;}" +
        // 页面左右留白（body 已有 padding-top/bottom 的保证不动）
        "body{padding-left:16px!important;padding-right:16px!important;}" +
        // 辅助小字（small/.sub/.muted/.meta）走灰
        "small,.sub,.muted,.meta,.desc,.note{color:" + couiMuted + "!important;}"
    val style = if (dark) "<style>html,body{background:transparent!important;color:#E6E6E6;color-scheme:dark;}$noChromeCss$couiCss</style>"
    else "<style>html,body{background:transparent!important;}$noChromeCss$couiCss</style>"
    return if (adaptHeadRe.containsMatchIn(body)) adaptHeadRe.replace(body) { it.value + style } else style + body
}

/** 模型 HTML 里的 ECharts / Chart.js CDN 地址改写成虚拟域名，由 shouldInterceptRequest 从 assets 本地返回。 */
private val echartsCdnRe = Regex("https?://[^\"'\\s>]*(?i:echarts)[^\"'\\s>]*\\.js[^\"'\\s>]*")
private val chartjsCdnRe = Regex("https?://[^\"'\\s>]*/chart(?:\\.umd)?(?:\\.bundle)?(?:\\.min)?\\.js[^\"'\\s>]*")

internal fun rewriteCdnToLocal(html: String): String {
    var s = chartjsCdnRe.replace(html, "https://agyapp.local/chart.umd.min.js")
    s = echartsCdnRe.replace(s, "https://agyapp.local/echarts.min.js")
    return s
}

/** shouldInterceptRequest：把虚拟域名请求从 assets 读出来（离线可用）。 */
internal fun serveLocalAsset(view: WebView?, url: String?): WebResourceResponse? {
    val ctx = view?.context ?: return null
    val u = url ?: return null
    if (!u.contains("agyapp.local/")) return null
    val name = when {
        u.endsWith("/echarts.min.js") -> "echarts.min.js"
        u.endsWith("/chart.umd.min.js") -> "chart.umd.min.js"
        else -> return null
    }
    val stream = runCatching { ctx.assets.open(name) }.getOrNull() ?: return null
    return WebResourceResponse("application/javascript", "utf-8", stream)
}
