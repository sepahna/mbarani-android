package com.v2ray.ang.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.URL
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import com.v2ray.ang.AppConfig
import com.v2ray.ang.R
import com.v2ray.ang.ui.base.BaseComponentActivity
import com.v2ray.ang.ui.compose.AppTopBar

class QuickAccessActivity : BaseComponentActivity() {

    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val callback = filePathCallback
        filePathCallback = null
        callback?.onReceiveValue(
            WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data)
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
    }

    override fun onPause() {
        CookieManager.getInstance().flush()
        super.onPause()
    }

    fun launchFileChooser(
        callback: ValueCallback<Array<Uri>>?,
        params: WebChromeClient.FileChooserParams?
    ) {
        filePathCallback?.onReceiveValue(null)
        filePathCallback = callback
        val intent = params?.createIntent() ?: Intent(Intent.ACTION_GET_CONTENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        runCatching { fileChooserLauncher.launch(intent) }.onFailure {
            filePathCallback = null
            callback?.onReceiveValue(null)
        }
    }

    fun openMediaExternally(url: String) {
        if (url.isBlank()) return
        val open = {
            val uri = Uri.parse(url)
            val mime = guessVideoMime(url)
            val view = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, mime)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val fallback = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching {
                startActivity(Intent.createChooser(view, getString(R.string.title_site_video)))
            }.recoverCatching {
                startActivity(Intent.createChooser(fallback, getString(R.string.title_site_video)))
            }.recoverCatching {
                startActivity(fallback)
            }
            Unit
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            open()
        } else {
            Handler(Looper.getMainLooper()).post(open)
        }
    }

    @Composable
    override fun ScreenContent() {
        val requested = intent.getStringExtra(EXTRA_URL).orEmpty()
        val startUrl = if (Uri.parse(requested).let { it.scheme == "https" && it.host in listOf("mbarani.ir", "www.mbarani.ir") }) {
            requested
        } else {
            AppConfig.SITE_URL
        }
        val title = intent.getStringExtra(EXTRA_TITLE).orEmpty()
            .ifBlank { stringResource(R.string.title_quick_access) }
        SiteScreen(
            startUrl = startUrl,
            title = title,
            onBackClick = { finish() },
            onHomeClick = { finish() },
            onOpenMedia = ::openMediaExternally
        )
    }

    companion object {
        const val EXTRA_URL = "extra_url"
        const val EXTRA_TITLE = "extra_title"
    }
}

private fun guessVideoMime(url: String): String {
    val path = Uri.parse(url).path.orEmpty().lowercase()
    return when {
        path.endsWith(".mp4") || path.endsWith(".m4v") -> "video/mp4"
        path.endsWith(".webm") -> "video/webm"
        // Many Android players reject video/quicktime even when they can play the file.
        path.endsWith(".mov") || path.endsWith(".qt") -> "video/*"
        path.endsWith(".mkv") -> "video/*"
        else -> "video/*"
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun SiteScreen(
    startUrl: String,
    title: String,
    onBackClick: () -> Unit,
    onHomeClick: () -> Unit,
    onOpenMedia: (String) -> Unit
) {
    var progress by remember { mutableIntStateOf(0) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var exitFullscreen by remember { mutableStateOf<(() -> Unit)?>(null) }

    fun goBack() {
        exitFullscreen?.let { it(); return }
        val page = webView
        if (page != null && page.canGoBack()) page.goBack() else onBackClick()
    }

    BackHandler { goBack() }

    Scaffold(
        contentWindowInsets = WindowInsets(0),
        topBar = {
            AppTopBar(
                title = title,
                onBackClick = { goBack() },
                navigationIcon = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onHomeClick) {
                            Icon(
                                painterResource(R.drawable.ic_home_24dp),
                                contentDescription = stringResource(R.string.acc_home)
                            )
                        }
                        IconButton(onClick = { goBack() }) {
                            Icon(
                                painterResource(R.drawable.ic_chevron_left_24dp),
                                contentDescription = stringResource(R.string.acc_back)
                            )
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (progress in 1..99) {
                LinearProgressIndicator(
                    progress = { progress / 100f },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            AndroidView(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                onRelease = { view ->
                    exitFullscreen?.invoke()
                    view.stopLoading()
                    view.destroy()
                    webView = null
                },
                factory = { context ->
                    WebView(context).apply {
                        val cookies = CookieManager.getInstance()
                        cookies.setAcceptCookie(true)
                        cookies.setAcceptThirdPartyCookies(this, true)
                        setBackgroundColor(Color.parseColor("#07111F"))
                        setLayerType(View.LAYER_TYPE_HARDWARE, null)
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.databaseEnabled = true
                        settings.loadsImagesAutomatically = true
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = false
                        settings.mediaPlaybackRequiresUserGesture = false
                        settings.javaScriptCanOpenWindowsAutomatically = false
                        settings.setSupportMultipleWindows(false)
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            settings.isAlgorithmicDarkeningAllowed = false
                        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            @Suppress("DEPRECATION")
                            settings.forceDark = WebSettings.FORCE_DARK_OFF
                        }
                        webChromeClient = object : WebChromeClient() {
                            private var customView: View? = null
                            private var customCallback: CustomViewCallback? = null

                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                progress = newProgress
                            }

                            override fun getDefaultVideoPoster(): Bitmap {
                                return Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
                            }

                            override fun onPermissionRequest(request: PermissionRequest?) {
                                request?.deny()
                            }

                            override fun onShowFileChooser(
                                webView: WebView?,
                                filePathCallback: ValueCallback<Array<Uri>>?,
                                fileChooserParams: FileChooserParams?
                            ): Boolean {
                                val host = context as? QuickAccessActivity
                                if (host == null) {
                                    filePathCallback?.onReceiveValue(null)
                                    return false
                                }
                                host.launchFileChooser(filePathCallback, fileChooserParams)
                                return true
                            }

                            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                                if (view == null) return
                                onHideCustomView()
                                exitFullscreen = { onHideCustomView() }
                                customView = view
                                customCallback = callback
                                (context as? Activity)?.addContentView(
                                    view,
                                    FrameLayout.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT
                                    )
                                )
                            }

                            override fun onHideCustomView() {
                                val shown = customView ?: return
                                (shown.parent as? ViewGroup)?.removeView(shown)
                                customCallback?.onCustomViewHidden()
                                exitFullscreen = null
                                customView = null
                                customCallback = null
                            }
                        }
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                view: WebView,
                                request: WebResourceRequest
                            ): Boolean {
                                val target = request.url?.toString().orEmpty()
                                val scheme = request.url.scheme.orEmpty()
                                if (scheme == "http" || scheme == "https") return false
                                if (!request.isForMainFrame || !request.hasGesture() || scheme !in listOf("tel", "mailto", "tg", "v2rayng")) return true
                                runCatching {
                                    view.context.startActivity(
                                        Intent(Intent.ACTION_VIEW, request.url)
                                    )
                                }
                                return true
                            }
                        }
                        setDownloadListener { url, _, _, _, _ ->
                            if (Uri.parse(url).scheme == "https") runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                        }
                        loadUrl(startUrl)
                        webView = this
                    }
                }
            )
        }
    }
}
