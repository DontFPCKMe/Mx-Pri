@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.juhao.murexide.ui.webview

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.util.Log
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.BottomAppBar
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.juhao.murexide.browser.BrowserAdBlockEngine
import com.juhao.murexide.browser.BrowserSettings
import com.juhao.murexide.browser.BrowserStorage
import com.juhao.murexide.browser.BrowserUserScriptEngine
import com.juhao.murexide.browser.UserScriptItem
import com.juhao.murexide.ui.icons.AppIcons
import com.juhao.murexide.ui.settings.SettingsActivity
import com.juhao.murexide.ui.theme.MurexideTheme
import com.juhao.murexide.utils.BrowserLauncher
import com.juhao.murexide.utils.UrlSchemeHandler
import com.juhao.murexide.utils.WebDownloadFileResolver
import java.io.ByteArrayInputStream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

class WebViewActivity : ComponentActivity() {
    private val viewModel: WebViewViewModel by viewModels()

    companion object {
        private const val EXTRA_URL = "extra_url"
        private const val EXTRA_TITLE = "extra_title"
        private const val EXTRA_SAVED_URL = "extra_saved_url"

        fun start(context: Context, url: String, title: String? = null) {
            val intent = Intent(context, WebViewActivity::class.java).apply {
                putExtra(EXTRA_URL, url)
                putExtra(EXTRA_TITLE, title)
                if (context !is android.app.Activity) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            context.startActivity(intent)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val url = savedInstanceState?.getString(EXTRA_SAVED_URL)?.takeIf { it.isNotBlank() }
            ?: intent.getStringExtra(EXTRA_URL).orEmpty()
        val title = intent.getStringExtra(EXTRA_TITLE) ?: "加载中..."
        if (url.isBlank()) {
            finish()
            return
        }

        setContent {
            MurexideTheme(windowBackdrop = false) {
                Surface(modifier = Modifier.fillMaxSize()) {
                    WebViewScreen(
                        initialUrl = url,
                        initialTitle = title,
                        viewModel = viewModel,
                        onBack = { finish() }
                    )
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        val currentUrl = viewModel.uiState.value.url.takeIf { it.isNotBlank() }
            ?: intent.getStringExtra(EXTRA_URL)
        if (!currentUrl.isNullOrBlank()) {
            outState.putString(EXTRA_SAVED_URL, currentUrl)
        }
    }
}

@Composable
fun WebViewScreen(
    initialUrl: String,
    initialTitle: String,
    viewModel: WebViewViewModel,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val browserStorage = remember(context.applicationContext) {
        BrowserStorage.getInstance(context.applicationContext)
    }
    val browserSettings by browserStorage.settings.collectAsStateWithLifecycle()
    val userScripts by browserStorage.userScripts.collectAsStateWithLifecycle()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    var webView by remember { mutableStateOf<WebView?>(null) }

    val effectiveAdBlock = uiState.sessionAdBlockOverride ?: browserSettings.adBlockEnabled
    val effectiveDesktop = uiState.sessionDesktopOverride
        ?: (browserSettings.userAgentMode == BrowserSettings.UA_MODE_DESKTOP)

    // Thread-safe mirrors for WebViewClient callbacks (shouldInterceptRequest runs on IO thread)
    val pageUrlRef = remember { AtomicReference(initialUrl) }
    val adBlockEnabledRef = remember { AtomicBoolean(effectiveAdBlock) }
    val settingsRef = remember { AtomicReference(browserSettings) }
    val scriptsRef = remember { AtomicReference(userScripts) }
    val defaultUaRef = remember { AtomicReference<String?>(null) }

    adBlockEnabledRef.set(effectiveAdBlock)
    settingsRef.set(browserSettings)
    scriptsRef.set(userScripts)

    LaunchedEffect(Unit) {
        BrowserAdBlockEngine.ensureInitialized(context.applicationContext)
    }

    LaunchedEffect(initialUrl, initialTitle) {
        viewModel.initialize(initialUrl, initialTitle)
    }

    // Apply live browser settings updates to active WebView
    LaunchedEffect(webView, browserSettings, uiState.sessionDesktopOverride) {
        val wv = webView ?: return@LaunchedEffect
        val baseUa = defaultUaRef.get() ?: wv.settings.userAgentString.also { defaultUaRef.set(it) }
        wv.applyBrowserSettings(
            browserSettings = browserSettings,
            defaultWebViewUa = baseUa,
            sessionDesktopOverride = uiState.sessionDesktopOverride
        )
    }

    BackHandler(enabled = uiState.canGoBack) {
        webView?.goBack()
    }

    DisposableEffect(Unit) {
        onDispose {
            webView?.stopLoading()
            webView?.loadUrl("about:blank")
            webView?.destroy()
            webView = null
        }
    }

    val statusSubtitle = remember(uiState.url, uiState.blockedAdCount, uiState.injectedScriptCount, effectiveAdBlock) {
        val host = runCatching { Uri.parse(uiState.url).host.orEmpty() }.getOrDefault("")
        val parts = ArrayList<String>(3)
        if (host.isNotBlank()) parts.add(host)
        if (effectiveAdBlock && uiState.blockedAdCount > 0) parts.add("已拦截 ${uiState.blockedAdCount}")
        if (uiState.injectedScriptCount > 0) parts.add("脚本 ${uiState.injectedScriptCount}")
        parts.joinToString(" · ")
    }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                text = uiState.title,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (statusSubtitle.isNotBlank()) {
                                Text(
                                    text = statusSubtitle,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = onBack,
                            modifier = Modifier.testTag("webview_close_button")
                        ) {
                            Icon(AppIcons.ArrowBack, contentDescription = "关闭")
                        }
                    },
                    actions = {
                        Box {
                            IconButton(
                                onClick = { viewModel.setMenuVisible(true) },
                                modifier = Modifier.testTag("webview_more_button")
                            ) {
                                Icon(AppIcons.MoreVert, contentDescription = "更多")
                            }
                            DropdownMenu(
                                expanded = uiState.showMenu,
                                onDismissRequest = { viewModel.setMenuVisible(false) }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("刷新") },
                                    onClick = {
                                        viewModel.setMenuVisible(false)
                                        webView?.reload()
                                    },
                                    leadingIcon = { Icon(AppIcons.Refresh, null) }
                                )
                                DropdownMenuItem(
                                    text = {
                                        val suffix = if (effectiveAdBlock) {
                                            if (uiState.blockedAdCount > 0) "（已拦截 ${uiState.blockedAdCount}）" else "（已开启）"
                                        } else {
                                            "（已关闭）"
                                        }
                                        Text("广告拦截$suffix")
                                    },
                                    onClick = {
                                        viewModel.setMenuVisible(false)
                                        viewModel.toggleSessionAdBlock(effectiveAdBlock)
                                        webView?.reload()
                                    },
                                    leadingIcon = { Icon(AppIcons.Shield, null) }
                                )
                                DropdownMenuItem(
                                    text = { Text(if (effectiveDesktop) "切换回移动版网页" else "切换电脑版网页") },
                                    onClick = {
                                        viewModel.setMenuVisible(false)
                                        val nextDesktop = !effectiveDesktop
                                        viewModel.toggleSessionDesktopMode(effectiveDesktop)
                                        webView?.let { wv ->
                                            val baseUa = defaultUaRef.get() ?: wv.settings.userAgentString
                                            wv.applyBrowserSettings(
                                                browserSettings = browserSettings,
                                                defaultWebViewUa = baseUa,
                                                sessionDesktopOverride = nextDesktop
                                            )
                                            wv.reload()
                                        }
                                    },
                                    leadingIcon = { Icon(AppIcons.LaptopChromebook, null) }
                                )
                                DropdownMenuItem(
                                    text = { Text("内置浏览器设置") },
                                    onClick = {
                                        viewModel.setMenuVisible(false)
                                        context.startActivity(
                                            Intent(context, SettingsActivity::class.java).putExtra("page", 14)
                                        )
                                    },
                                    leadingIcon = { Icon(AppIcons.Settings, null) }
                                )
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = { Text("在系统浏览器中打开") },
                                    onClick = {
                                        viewModel.setMenuVisible(false)
                                        if (uiState.url.startsWith("http://") || uiState.url.startsWith("https://")) {
                                            BrowserLauncher.openExternal(context, uiState.url)
                                        } else {
                                            Toast.makeText(context, "当前内容没有可打开的链接", Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    leadingIcon = { Icon(AppIcons.Link, null) }
                                )
                                DropdownMenuItem(
                                    text = { Text("复制链接") },
                                    onClick = {
                                        viewModel.setMenuVisible(false)
                                        if (uiState.url.isNotBlank()) {
                                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                            clipboard.setPrimaryClip(ClipData.newPlainText("url", uiState.url))
                                            Toast.makeText(context, "已复制到剪贴板", Toast.LENGTH_SHORT).show()
                                        } else {
                                            Toast.makeText(context, "当前内容没有可复制的链接", Toast.LENGTH_SHORT).show()
                                        }
                                    },
                                    leadingIcon = { Icon(AppIcons.ContentCopy, null) }
                                )
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = { Text("关闭") },
                                    onClick = {
                                        viewModel.setMenuVisible(false)
                                        onBack()
                                    },
                                    leadingIcon = { Icon(AppIcons.Close, null) }
                                )
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        scrolledContainerColor = MaterialTheme.colorScheme.background
                    )
                )
                if (uiState.progress < 1.0f) {
                    LinearProgressIndicator(
                        progress = { uiState.progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                    )
                }
            }
        },
        bottomBar = {
            BottomAppBar(
                containerColor = MaterialTheme.colorScheme.surface,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)
            ) {
                IconButton(
                    onClick = { webView?.goBack() },
                    enabled = uiState.canGoBack,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(AppIcons.ArrowBack, contentDescription = "后退")
                }
                IconButton(
                    onClick = { webView?.goForward() },
                    enabled = uiState.canGoForward,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(AppIcons.ArrowForward, contentDescription = "前进")
                }
                IconButton(
                    onClick = {
                        if (uiState.progress < 1.0f) {
                            webView?.stopLoading()
                        } else {
                            webView?.reload()
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = if (uiState.progress < 1.0f) AppIcons.Close else AppIcons.Refresh,
                        contentDescription = if (uiState.progress < 1.0f) "停止" else "刷新"
                    )
                }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
        ) {
            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        val initialDefaultUa = settings.userAgentString
                        defaultUaRef.set(initialDefaultUa)
                        applyBrowserSettings(
                            browserSettings = settingsRef.get(),
                            defaultWebViewUa = initialDefaultUa,
                            sessionDesktopOverride = uiState.sessionDesktopOverride
                        )
                        webViewClient = object : WebViewClient() {
                            override fun shouldInterceptRequest(
                                view: WebView?,
                                request: WebResourceRequest?
                            ): WebResourceResponse? {
                                val reqUrl = request?.url?.toString() ?: return null
                                if (adBlockEnabledRef.get()) {
                                    val accept = request.requestHeaders?.get("Accept")
                                        ?: request.requestHeaders?.get("accept")
                                    val blocked = BrowserAdBlockEngine.shouldBlock(
                                        requestUrl = reqUrl,
                                        pageUrl = pageUrlRef.get(),
                                        isMainFrame = request.isForMainFrame,
                                        acceptHeader = accept
                                    )
                                    if (blocked) {
                                        viewModel.incrementBlockedAdCount()
                                        return WebResourceResponse(
                                            "text/plain",
                                            "utf-8",
                                            ByteArrayInputStream(ByteArray(0))
                                        )
                                    }
                                }
                                return super.shouldInterceptRequest(view, request)
                            }

                            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                if (!url.isNullOrBlank()) {
                                    pageUrlRef.set(url)
                                }
                                viewModel.onPageStarted(
                                    url = url,
                                    canGoBack = view?.canGoBack() ?: false,
                                    canGoForward = view?.canGoForward() ?: false
                                )
                                val currentSettings = settingsRef.get()
                                if (view != null && currentSettings.javaScriptEnabled) {
                                    if (adBlockEnabledRef.get()) {
                                        BrowserAdBlockEngine.buildCosmeticInjectionJs(url)?.let { cssJs ->
                                            view.evaluateJavascript(cssJs, null)
                                        }
                                    }
                                    if (currentSettings.forceDarkMode) {
                                        view.evaluateJavascript(
                                            BrowserAdBlockEngine.buildForceDarkInjectionJs(),
                                            null
                                        )
                                    }
                                    if (currentSettings.userScriptsEnabled) {
                                        val startScripts = BrowserUserScriptEngine.getMatchingScripts(
                                            scripts = scriptsRef.get(),
                                            url = url,
                                            runAtStage = UserScriptItem.RUN_AT_START
                                        )
                                        startScripts.forEach { script ->
                                            view.evaluateJavascript(
                                                BrowserUserScriptEngine.buildWrappedInjectionJs(script),
                                                null
                                            )
                                        }
                                        if (startScripts.isNotEmpty()) {
                                            viewModel.addInjectedScriptCount(startScripts.size)
                                        }
                                    }
                                }
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                if (!url.isNullOrBlank()) {
                                    pageUrlRef.set(url)
                                }
                                viewModel.onPageFinished(
                                    url = url,
                                    title = view?.title,
                                    canGoBack = view?.canGoBack() ?: false,
                                    canGoForward = view?.canGoForward() ?: false
                                )
                                val currentSettings = settingsRef.get()
                                if (view != null && currentSettings.javaScriptEnabled) {
                                    if (adBlockEnabledRef.get()) {
                                        BrowserAdBlockEngine.buildCosmeticInjectionJs(url)?.let { cssJs ->
                                            view.evaluateJavascript(cssJs, null)
                                        }
                                    }
                                    if (currentSettings.forceDarkMode) {
                                        view.evaluateJavascript(
                                            BrowserAdBlockEngine.buildForceDarkInjectionJs(),
                                            null
                                        )
                                    }
                                    if (currentSettings.userScriptsEnabled) {
                                        val endScripts = BrowserUserScriptEngine.getMatchingScripts(
                                            scripts = scriptsRef.get(),
                                            url = url,
                                            runAtStage = UserScriptItem.RUN_AT_END
                                        )
                                        endScripts.forEach { script ->
                                            view.evaluateJavascript(
                                                BrowserUserScriptEngine.buildWrappedInjectionJs(script),
                                                null
                                            )
                                        }
                                        if (endScripts.isNotEmpty()) {
                                            viewModel.addInjectedScriptCount(endScripts.size)
                                        }
                                    }
                                }
                            }

                            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                val url = request?.url?.toString() ?: return false
                                if (BrowserLauncher.openInApp(context, url)) {
                                    if (view?.canGoBack() != true) {
                                        onBack()
                                    }
                                    return true
                                }
                                if (!url.startsWith("http://", ignoreCase = true) &&
                                    !url.startsWith("https://", ignoreCase = true)
                                ) {
                                    viewModel.requestExternalJump(url)
                                    return true
                                }
                                if (settingsRef.get().doNotTrack && request.isForMainFrame && view != null) {
                                    view.loadUrl(url, mapOf("DNT" to "1"))
                                    return true
                                }
                                return false
                            }
                        }
                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                viewModel.onProgressChanged(newProgress)
                            }

                            override fun onReceivedTitle(view: WebView?, title: String?) {
                                viewModel.onReceivedTitle(title)
                            }
                        }
                        setDownloadListener { downloadUrl, userAgent, contentDisposition, mimetype, _ ->
                            viewModel.requestDownload(
                                url = downloadUrl,
                                contentDisposition = contentDisposition,
                                mimeType = mimetype,
                                userAgent = userAgent,
                                referer = this.url
                            )
                        }
                        if (settingsRef.get().doNotTrack) {
                            loadUrl(initialUrl, mapOf("DNT" to "1"))
                        } else {
                            loadUrl(initialUrl)
                        }
                        webView = this
                    }
                },
                modifier = Modifier.fillMaxSize(),
                update = { view ->
                    webView = view
                }
            )
        }
    }

    if (uiState.showJumpDialog) {
        AlertDialog(
            onDismissRequest = { viewModel.dismissJumpDialog() },
            title = { Text("外部应用跳转请求") },
            text = {
                Column {
                    Text("该网页请求打开外部应用，是否允许？")
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = uiState.pendingJumpUrl,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val jumpUrl = uiState.pendingJumpUrl
                    viewModel.dismissJumpDialog()
                    if (UrlSchemeHandler.isYunhuScheme(jumpUrl)) {
                        UrlSchemeHandler.handle(context, jumpUrl)
                    } else {
                        BrowserLauncher.openExternal(context, jumpUrl)
                    }
                }) {
                    Text("确定")
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissJumpDialog() }) {
                    Text("忽略")
                }
            }
        )
    }

    if (uiState.showDownloadDialog) {
        val resolvedDownload = remember(
            uiState.pendingDownloadUrl,
            uiState.pendingContentDisposition,
            uiState.pendingMimeType
        ) {
            WebDownloadFileResolver.resolve(
                url = uiState.pendingDownloadUrl,
                contentDisposition = uiState.pendingContentDisposition,
                mimeType = uiState.pendingMimeType
            )
        }
        var editableFileName by remember(resolvedDownload) {
            mutableStateOf(resolvedDownload.fileName)
        }

        AlertDialog(
            onDismissRequest = { viewModel.dismissDownloadDialog() },
            title = { Text("下载文件") },
            text = {
                Column {
                    Text("该网站请求下载文件，是否继续？")
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = editableFileName,
                        onValueChange = { editableFileName = it },
                        label = { Text("文件名") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(onClick = {
                    val downloadUrl = uiState.pendingDownloadUrl
                    val originalMimeType = uiState.pendingMimeType
                    val userAgent = uiState.pendingDownloadUserAgent
                    val referer = uiState.pendingDownloadReferer
                    val finalFileName = WebDownloadFileResolver.sanitizeFileName(editableFileName)
                        .ifBlank { resolvedDownload.fileName }
                    val safeMimeType = WebDownloadFileResolver.resolveSafeMimeTypeForName(
                        fileName = finalFileName,
                        originalMimeType = originalMimeType
                    )
                    viewModel.dismissDownloadDialog()
                    if (!downloadUrl.startsWith("http://", ignoreCase = true) &&
                        !downloadUrl.startsWith("https://", ignoreCase = true)
                    ) {
                        Toast.makeText(context, "不支持该下载链接协议", Toast.LENGTH_LONG).show()
                        return@Button
                    }
                    if (Environment.getExternalStorageState() != Environment.MEDIA_MOUNTED) {
                        Toast.makeText(context, "外部存储不可用", Toast.LENGTH_LONG).show()
                        return@Button
                    }
                    try {
                        val request = DownloadManager.Request(Uri.parse(downloadUrl)).apply {
                            if (!safeMimeType.isNullOrBlank()) {
                                setMimeType(safeMimeType)
                            }
                            runCatching { CookieManager.getInstance().getCookie(downloadUrl) }
                                .getOrNull()
                                ?.takeIf { it.isNotBlank() }
                                ?.let { addRequestHeader("Cookie", it) }
                            userAgent?.takeIf { it.isNotBlank() }?.let {
                                addRequestHeader("User-Agent", it)
                            }
                            referer?.takeIf { it.isNotBlank() }?.let {
                                addRequestHeader("Referer", it)
                            }
                            setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                            setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, finalFileName)
                            setTitle(finalFileName)
                            setDescription("正在下载文件...")
                            setAllowedOverRoaming(true)
                            setAllowedOverMetered(true)
                        }
                        val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                        dm.enqueue(request)
                        Toast.makeText(context, "开始下载: $finalFileName", Toast.LENGTH_SHORT).show()
                    } catch (e: Exception) {
                        Toast.makeText(context, "下载失败: ${e.message}", Toast.LENGTH_LONG).show()
                    }
                }) {
                    Text("下载")
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.dismissDownloadDialog() }) {
                    Text("取消")
                }
            }
        )
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun WebView.applyBrowserSettings(
    browserSettings: BrowserSettings,
    defaultWebViewUa: String,
    sessionDesktopOverride: Boolean?
) {
    settings.apply {
        javaScriptEnabled = browserSettings.javaScriptEnabled
        domStorageEnabled = true
        allowFileAccess = false
        allowContentAccess = false
        useWideViewPort = true
        loadWithOverviewMode = true
        setSupportZoom(true)
        builtInZoomControls = true
        displayZoomControls = false
        mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        cacheMode = WebSettings.LOAD_DEFAULT
        textZoom = browserSettings.textZoom.coerceIn(75, 150)
        loadsImagesAutomatically = !browserSettings.blockImages
        blockNetworkImage = browserSettings.blockImages
        javaScriptCanOpenWindowsAutomatically = !browserSettings.blockPopups
        setSupportMultipleWindows(false)
        userAgentString = BrowserSettings.resolveUserAgent(
            settings = browserSettings,
            defaultWebViewUa = defaultWebViewUa,
            sessionDesktopOverride = sessionDesktopOverride
        )
    }
    try {
        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(this, !browserSettings.blockThirdPartyCookies)
    } catch (e: Exception) {
        Log.w("WebViewActivity", "设置CookieManager失败", e)
    }
}
