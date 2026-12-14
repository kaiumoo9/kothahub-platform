package com.example.ui.components

import android.Manifest
import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Environment
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.example.model.DiscoveredNavRoutes
import com.example.ui.WebViewCommand
import com.example.webview.CapturedWebNotification
import com.example.webview.KothaHubJsInterface
import com.example.webview.KothaHubScriptBridge
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.collectLatest

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun KothaHubWebView(
    initialUrl: String,
    isHiddenForOffline: Boolean,
    isRefreshing: Boolean,
    commands: SharedFlow<WebViewCommand>,
    isInternalHost: (String?) -> Boolean,
    onPageStarted: (String?) -> Unit,
    onPageFinished: (String?) -> Unit,
    onProgressChanged: (Int) -> Unit,
    onMainFrameError: () -> Unit,
    onPullToRefresh: () -> Unit,
    onLaunchFilePicker: (
        allowMultiple: Boolean,
        preferCamera: Boolean,
        callback: ValueCallback<Array<Uri>>
    ) -> Unit,
    onWebPermissionRequest: (PermissionRequest) -> Unit,
    onWebNotificationReceived: (CapturedWebNotification) -> Unit,
    onBadgeSnapshotReceived: (
        titleCount: Int,
        alertCount: Int,
        msgCount: Int,
        items: List<CapturedWebNotification>,
        navRoutes: DiscoveredNavRoutes
    ) -> Unit,
    onCanGoBackChanged: (Boolean) -> Unit,
    onWebViewReady: (WebView) -> Unit,
    modifier: Modifier = Modifier
) {
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var swipeRefreshRef by remember { mutableStateOf<SwipeRefreshLayout?>(null) }
    var customView by remember { mutableStateOf<View?>(null) }
    var customViewCallback by remember { mutableStateOf<WebChromeClient.CustomViewCallback?>(null) }
    val latestInitialUrl by rememberUpdatedState(initialUrl)

    LaunchedEffect(commands, webViewRef) {
        val wv = webViewRef ?: return@LaunchedEffect
        commands.collectLatest { cmd ->
            when (cmd) {
                is WebViewCommand.LoadUrl -> {
                    if (wv.url != cmd.url) {
                        wv.loadUrl(cmd.url)
                    } else {
                        wv.reload()
                    }
                }
                WebViewCommand.ReloadLastValid -> {
                    val current = wv.url
                    if (current.isNullOrBlank() || current == "about:blank") {
                        wv.loadUrl(latestInitialUrl)
                    } else {
                        wv.reload()
                    }
                }
                WebViewCommand.TriggerJsScan -> {
                    wv.evaluateJavascript(
                        "if(window.__kothaHubScan){window.__kothaHubScan();}" +
                            "if(window.__kothaHubOptimizeMedia){window.__kothaHubOptimizeMedia();}",
                        null
                    )
                }
            }
        }
    }

    LaunchedEffect(isRefreshing, swipeRefreshRef) {
        swipeRefreshRef?.isRefreshing = isRefreshing && !isHiddenForOffline
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { CookieManager.getInstance().flush() }
            webViewRef?.destroy()
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { context ->
            val rootFrame = FrameLayout(context).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            }

            val fullscreenContainer = FrameLayout(context).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                visibility = View.GONE
            }

            val swipeRefresh = SwipeRefreshLayout(context).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                setColorSchemeColors(0xFF166FE5.toInt(), 0xFF0EA5E9.toInt())
            }

            val webView = WebView(context).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                setLayerType(View.LAYER_TYPE_HARDWARE, null)

                val cookieManager = CookieManager.getInstance()
                cookieManager.setAcceptCookie(true)
                cookieManager.setAcceptThirdPartyCookies(this, true)

                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    databaseEnabled = true
                    loadsImagesAutomatically = true
                    allowFileAccess = false
                    allowContentAccess = true
                    mediaPlaybackRequiresUserGesture = false
                    offscreenPreRaster = true
                    javaScriptCanOpenWindowsAutomatically = false
                    setSupportMultipleWindows(false)
                    useWideViewPort = true
                    loadWithOverviewMode = true
                    builtInZoomControls = false
                    displayZoomControls = false
                    mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                    cacheMode = WebSettings.LOAD_DEFAULT
                    userAgentString = "$userAgentString KothaHubApp/1.0"
                }

                val jsInterface = KothaHubJsInterface(
                    onWebNotificationReceived = onWebNotificationReceived,
                    onBadgeUpdateReceived = onBadgeSnapshotReceived
                )
                addJavascriptInterface(jsInterface, KothaHubScriptBridge.BRIDGE_NAME)

                setDownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
                    handleSafeDownload(context, url, userAgent, contentDisposition, mimeType)
                }

                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?
                    ): Boolean {
                        val uri = request?.url ?: return false
                        val urlStr = uri.toString()
                        val scheme = uri.scheme?.lowercase().orEmpty()

                        if (scheme == "http" || scheme == "https") {
                            if (isInternalHost(urlStr)) {
                                return false
                            }
                            openExternalSafely(context, uri)
                            return true
                        }

                        openExternalSafely(context, uri)
                        return true
                    }

                    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                        super.onPageStarted(view, url, favicon)
                        onPageStarted(url)
                        onCanGoBackChanged(view?.canGoBack() == true)
                    }

                    override fun onPageCommitVisible(view: WebView?, url: String?) {
                        super.onPageCommitVisible(view, url)
                        if (url != null && url != "about:blank" && isInternalHost(url)) {
                            view?.evaluateJavascript(KothaHubScriptBridge.MEDIA_OPTIMIZER_SCRIPT, null)
                        }
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        super.onPageFinished(view, url)
                        runCatching { CookieManager.getInstance().flush() }
                        onCanGoBackChanged(view?.canGoBack() == true)
                        if (url != null && url != "about:blank" && isInternalHost(url)) {
                            view?.evaluateJavascript(KothaHubScriptBridge.INJECTION_SCRIPT, null)
                        }
                        onPageFinished(url)
                    }

                    override fun onReceivedError(
                        view: WebView?,
                        request: WebResourceRequest?,
                        error: WebResourceError?
                    ) {
                        if (request?.isForMainFrame == true) {
                            view?.stopLoading()
                            view?.loadUrl("about:blank")
                            onMainFrameError()
                        }
                    }

                    override fun onReceivedHttpError(
                        view: WebView?,
                        request: WebResourceRequest?,
                        errorResponse: WebResourceResponse?
                    ) {
                        if (request?.isForMainFrame == true && (errorResponse?.statusCode ?: 0) >= 500) {
                            view?.stopLoading()
                            view?.loadUrl("about:blank")
                            onMainFrameError()
                        }
                    }

                    override fun onRenderProcessGone(
                        view: WebView?,
                        detail: RenderProcessGoneDetail?
                    ): Boolean {
                        onMainFrameError()
                        return true
                    }
                }

                webChromeClient = object : WebChromeClient() {
                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                        onProgressChanged(newProgress)
                    }

                    override fun onPermissionRequest(request: PermissionRequest?) {
                        if (request == null) return
                        val requested = request.resources ?: emptyArray()
                        val needCamera = PermissionRequest.RESOURCE_VIDEO_CAPTURE in requested
                        val needMic = PermissionRequest.RESOURCE_AUDIO_CAPTURE in requested

                        val hasCam = !needCamera || ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.CAMERA
                        ) == PackageManager.PERMISSION_GRANTED
                        val hasMic = !needMic || ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.RECORD_AUDIO
                        ) == PackageManager.PERMISSION_GRANTED

                        if (hasCam && hasMic) {
                            request.grant(requested)
                        } else {
                            onWebPermissionRequest(request)
                        }
                    }

                    override fun onShowFileChooser(
                        webView: WebView?,
                        filePathCallback: ValueCallback<Array<Uri>>?,
                        fileChooserParams: FileChooserParams?
                    ): Boolean {
                        if (filePathCallback == null) return false
                        val allowMultiple =
                            fileChooserParams?.mode == FileChooserParams.MODE_OPEN_MULTIPLE
                        val preferCamera = fileChooserParams?.isCaptureEnabled == true
                        onLaunchFilePicker(allowMultiple, preferCamera, filePathCallback)
                        return true
                    }

                    override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                        if (customView != null) {
                            callback?.onCustomViewHidden()
                            return
                        }
                        customView = view
                        customViewCallback = callback
                        fullscreenContainer.addView(
                            view,
                            FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                        )
                        fullscreenContainer.visibility = View.VISIBLE
                        swipeRefresh.visibility = View.GONE
                    }

                    override fun onHideCustomView() {
                        customView?.let { fullscreenContainer.removeView(it) }
                        customView = null
                        customViewCallback?.onCustomViewHidden()
                        customViewCallback = null
                        fullscreenContainer.visibility = View.GONE
                        if (!isHiddenForOffline) {
                            swipeRefresh.visibility = View.VISIBLE
                        }
                    }
                }
            }

            swipeRefresh.setOnChildScrollUpCallback { _, _ ->
                webView.scrollY > 0 || webView.canScrollVertically(-1)
            }
            swipeRefresh.setOnRefreshListener {
                onPullToRefresh()
            }

            swipeRefresh.addView(webView)
            rootFrame.addView(swipeRefresh)
            rootFrame.addView(fullscreenContainer)

            swipeRefreshRef = swipeRefresh
            webViewRef = webView
            onWebViewReady(webView)

            if (!isHiddenForOffline) {
                webView.loadUrl(initialUrl)
            }

            rootFrame
        },
        update = { rootFrame ->
            val swipeRefresh = swipeRefreshRef
            if (swipeRefresh != null && customView == null) {
                swipeRefresh.visibility = if (isHiddenForOffline) View.GONE else View.VISIBLE
            }
            rootFrame.visibility = if (isHiddenForOffline) View.GONE else View.VISIBLE
        }
    )
}

private fun openExternalSafely(context: Context, uri: Uri) {
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}

private fun handleSafeDownload(
    context: Context,
    url: String?,
    userAgent: String?,
    contentDisposition: String?,
    mimeType: String?
) {
    if (url.isNullOrBlank()) return
    runCatching {
        val request = DownloadManager.Request(Uri.parse(url)).apply {
            setMimeType(mimeType)
            val cookies = CookieManager.getInstance().getCookie(url)
            if (!cookies.isNullOrBlank()) {
                addRequestHeader("Cookie", cookies)
            }
            if (!userAgent.isNullOrBlank()) {
                addRequestHeader("User-Agent", userAgent)
            }
            setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            val fileName = URLUtil.guessFileName(url, contentDisposition, mimeType)
            setTitle(fileName)
            setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
        }
        val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        dm.enqueue(request)
    }.onFailure {
        openExternalSafely(context, Uri.parse(url))
    }
}
