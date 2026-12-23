package com.agyapp.client

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Build
import android.os.Environment
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.SslErrorHandler
import android.webkit.URLUtil
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import com.itos.coui.icon.Icon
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.itos.coui.button.Button
import com.itos.coui.button.CouiButtonStyle
import com.itos.coui.icons.CouiIcons
import com.itos.coui.layout.Scaffold
import com.itos.coui.menu.CouiMenuItem
import com.itos.coui.menu.Menu
import com.itos.coui.text.CouiTextKind
import com.itos.coui.text.Text
import com.itos.coui.textfield.UnderlinedTextField
import com.itos.coui.theme.CouiTheme
import com.itos.coui.topappbar.TopAppBar
import com.itos.coui.topappbar.TopAppBarButton
import java.net.URLEncoder

private const val DEFAULT_BROWSER_URL = "https://cn.bing.com/"
private const val BROWSER_SEARCH_URL = "https://cn.bing.com/search?q="

/** 地址栏输入规整：完整 URL 原样；像域名（无空格且含点）补 https://；其余当搜索词走 Bing 搜索。 */
internal fun normalizeBrowserInput(raw: String): String {
    val s = raw.trim()
    if (s.isEmpty()) return ""
    val lower = s.lowercase()
    if (lower.startsWith("http://") || lower.startsWith("https://") ||
        lower.startsWith("about:") || lower.startsWith("data:")
    ) return s
    if (s.none { it.isWhitespace() } && s.contains('.')) return "https://$s"
    return BROWSER_SEARCH_URL + URLEncoder.encode(s, "UTF-8")
}

/** 桌面版 UA：去掉默认 UA 里的 Mobile 标记（多数站点据此返回桌面版页面）。 */
internal fun desktopUserAgent(base: String): String = base.replace(" Mobile", "")

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserScreen(onBack: () -> Unit) {
    val cs = CouiTheme.colorScheme
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("agy", 0) }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current

    var webView by remember { mutableStateOf<WebView?>(null) }
    val initialUrl = remember {
        prefs.getString("browser_last_url", null)?.takeIf { it.startsWith("http") } ?: DEFAULT_BROWSER_URL
    }
    var address by remember { mutableStateOf(initialUrl) }
    var currentUrl by remember { mutableStateOf(initialUrl) }
    var pageTitle by remember { mutableStateOf("") }
    var progress by remember { mutableStateOf(0f) }
    var loading by remember { mutableStateOf(false) }
    var canGoBack by remember { mutableStateOf(false) }
    var canGoForward by remember { mutableStateOf(false) }
    var desktopMode by remember { mutableStateOf(prefs.getBoolean("browser_desktop", false)) }
    var showMenu by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf<String?>(null) }
    val baseUserAgent = remember {
        runCatching { WebSettings.getDefaultUserAgent(ctx) }.getOrDefault("")
    }

    val handleBack: () -> Unit = {
        val wv = webView
        if (wv?.canGoBack() == true) wv.goBack() else onBack()
    }
    BackHandler { handleBack() }

    DisposableEffect(Unit) {
        onDispose {
            webView?.stopLoading()
            webView?.destroy()
            webView = null
        }
    }

    val submitAddress: () -> Unit = {
        val target = normalizeBrowserInput(address)
        if (target.isNotEmpty()) {
            address = target
            loadError = null
            webView?.loadUrl(target)
            focus.clearFocus()
            keyboard?.hide()
        }
        Unit
    }
    val goHome: () -> Unit = {
        loadError = null
        webView?.loadUrl(DEFAULT_BROWSER_URL)
    }
    val openExternal: () -> Unit = {
        runCatching {
            ctx.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(currentUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
        Unit
    }
    val copyLink: () -> Unit = {
        runCatching {
            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("url", currentUrl))
        }
        Toast.makeText(ctx, "已复制链接", Toast.LENGTH_SHORT).show()
        Unit
    }
    val shareLink: () -> Unit = {
        runCatching {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, currentUrl)
            ctx.startActivity(Intent.createChooser(send, "分享链接").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        Unit
    }
    val toggleDesktop: () -> Unit = {
        val next = !desktopMode
        desktopMode = next
        prefs.edit().putBoolean("browser_desktop", next).apply()
        webView?.let { wv ->
            val base = baseUserAgent.ifBlank { wv.settings.userAgentString }
            wv.settings.userAgentString = if (next) desktopUserAgent(base) else base
            wv.reload()
        }
        Unit
    }

    Scaffold(
        topBar = {
            TopAppBar(
                useCouiBlur = true,
                title = { ScreenTitle(text = pageTitle.ifBlank { "浏览器" }) },
                navigationIcon = {
                    if (Build.VERSION.SDK_INT >= 34) {
                        TopAppBarButton(onClick = handleBack) {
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
                                .clickable { handleBack() },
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
                    Box {
                        if (Build.VERSION.SDK_INT >= 34) {
                            TopAppBarButton(onClick = { showMenu = true }) {
                                Icon(
                                    imageVector = CouiIcons.Outlined.More,
                                    contentDescription = "更多",
                                    tint = Color.Unspecified,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .clickable { showMenu = true },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = CouiIcons.Outlined.More,
                                    contentDescription = "更多",
                                    tint = Color.Unspecified,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                        }
                        val items: List<CouiMenuItem<() -> Unit>> = listOf(
                            CouiMenuItem(openExternal, "在外部浏览器打开"),
                            CouiMenuItem(copyLink, "复制链接"),
                            CouiMenuItem(shareLink, "分享链接"),
                            CouiMenuItem(toggleDesktop, "桌面版网站", checked = desktopMode, dividerBefore = true),
                            CouiMenuItem(goHome, "回到首页", dividerBefore = true),
                        )
                        Menu(
                            expanded = showMenu,
                            onDismissRequest = { showMenu = false },
                            items = items,
                            onItemClick = { item ->
                                showMenu = false
                                item.value()
                            },
                        )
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
                .imePadding(),
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { c ->
                        WebView(c).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.setSupportZoom(true)
                            settings.builtInZoomControls = true
                            settings.displayZoomControls = false
                            settings.useWideViewPort = true
                            settings.loadWithOverviewMode = true
                            if (desktopMode) {
                                settings.userAgentString = desktopUserAgent(settings.userAgentString)
                            }
                            CookieManager.getInstance().setAcceptCookie(true)
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                    val uri = request?.url ?: return false
                                    val scheme = uri.scheme?.lowercase().orEmpty()
                                    if (scheme == "http" || scheme == "https" || scheme == "about" ||
                                        scheme == "data" || scheme == "blob" || scheme == "javascript"
                                    ) return false
                                    runCatching {
                                        val intent = if (scheme == "intent") {
                                            Intent.parseUri(uri.toString(), Intent.URI_INTENT_SCHEME)
                                        } else {
                                            Intent(Intent.ACTION_VIEW, uri)
                                        }
                                        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        c.startActivity(intent)
                                    }
                                    return true
                                }

                                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                    if (!url.isNullOrBlank()) {
                                        currentUrl = url
                                        address = url
                                        prefs.edit().putString("browser_last_url", url).apply()
                                    }
                                    loadError = null
                                    loading = true
                                    progress = 0f
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    if (!url.isNullOrBlank()) {
                                        currentUrl = url
                                        address = url
                                    }
                                    loading = false
                                    progress = 1f
                                    canGoBack = view?.canGoBack() == true
                                    canGoForward = view?.canGoForward() == true
                                }

                                override fun onReceivedError(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                    error: WebResourceError?,
                                ) {
                                    if (request?.isForMainFrame == true) {
                                        loadError = error?.description?.toString()?.takeIf { it.isNotBlank() }
                                            ?: "页面加载失败"
                                        loading = false
                                    }
                                }

                                override fun onReceivedSslError(
                                    view: WebView?,
                                    handler: SslErrorHandler?,
                                    error: SslError?,
                                ) {
                                    handler?.cancel()
                                    loadError = "证书错误，已停止加载"
                                    loading = false
                                }
                            }
                            webChromeClient = object : WebChromeClient() {
                                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                    progress = newProgress / 100f
                                    loading = newProgress < 100
                                }

                                override fun onReceivedTitle(view: WebView?, title: String?) {
                                    pageTitle = title.orEmpty()
                                }
                            }
                            setDownloadListener(
                                DownloadListener { url, userAgent, contentDisposition, mimetype, _ ->
                                    val started = runCatching {
                                        val fileName = URLUtil.guessFileName(url, contentDisposition, mimetype)
                                        val req = DownloadManager.Request(Uri.parse(url))
                                            .setMimeType(mimetype)
                                            .setTitle(fileName)
                                            .addRequestHeader("User-Agent", userAgent)
                                            .setNotificationVisibility(
                                                DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED,
                                            )
                                            .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
                                        val dm = c.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                                        dm.enqueue(req)
                                    }.isSuccess
                                    Toast.makeText(
                                        c,
                                        if (started) "已开始下载" else "无法下载该文件",
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                },
                            )
                            loadUrl(initialUrl)
                            webView = this
                        }
                    },
                )
                if (loading) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                            .background(cs.accent.copy(alpha = 0.15f)),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(progress.coerceIn(0.02f, 1f))
                                .height(2.dp)
                                .background(cs.accent),
                        )
                    }
                }
                loadError?.let { err ->
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(cs.background.copy(alpha = 0.96f))
                            .padding(24.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(text = "页面加载失败", kind = CouiTextKind.ItemTitle, color = cs.onSurface)
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = err,
                            kind = CouiTextKind.ItemSummary,
                            color = cs.onSurfaceVariant,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(16.dp))
                        Button(
                            text = "重试",
                            style = CouiButtonStyle.Primary,
                            onClick = {
                                loadError = null
                                webView?.reload()
                            },
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(cs.surface)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    UnderlinedTextField(
                        modifier = Modifier.weight(1f),
                        value = address,
                        onValueChange = { address = it },
                        placeholder = "搜索或输入网址",
                        clearable = address.isNotEmpty(),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                        keyboardActions = KeyboardActions(onGo = { submitAddress() }),
                    )
                    Spacer(Modifier.width(8.dp))
                    Button(
                        text = if (loading) "停止" else "刷新",
                        style = CouiButtonStyle.Secondary,
                        onClick = { if (loading) webView?.stopLoading() else webView?.reload() },
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(
                        text = "后退",
                        style = CouiButtonStyle.Transparent,
                        enabled = canGoBack,
                        onClick = { webView?.goBack() },
                    )
                    Button(
                        text = "前进",
                        style = CouiButtonStyle.Transparent,
                        enabled = canGoForward,
                        onClick = { webView?.goForward() },
                    )
                    Button(text = "主页", style = CouiButtonStyle.Transparent, onClick = goHome)
                }
            }
        }
    }
}
