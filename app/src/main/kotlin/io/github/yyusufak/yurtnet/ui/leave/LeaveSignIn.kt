package io.github.yyusufak.yurtnet.ui.leave

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.view.View
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.yyusufak.yurtnet.R
import io.github.yyusufak.yurtnet.core.BizClient
import io.github.yyusufak.yurtnet.ui.YurtIcons
import io.github.yyusufak.yurtnet.ui.components.PillButton
import io.github.yyusufak.yurtnet.ui.theme.YurtNetTheme

/** Cookies and page storage of the sign-in page: the app has no other WebView. */
fun clearSignInBrowser() {
    runCatching { // throws on a phone without a WebView, which then has nothing to forget
        CookieManager.getInstance().removeAllCookies(null)
        WebStorage.getInstance().deleteAllData()
    }
}

@SuppressLint("SetJavaScriptEnabled") // the sign-in page does not work without scripts; nothing of ours is exposed to it
private fun signInWebView(
    context: Context,
    url: String,
    onToken: (String) -> Unit,
    onStart: (host: String) -> Unit,
    onFinish: () -> Unit,
    onError: () -> Unit,
    onGone: () -> Unit,
): WebView = WebView(context).apply {
    settings.javaScriptEnabled = true
    settings.domStorageEnabled = true
    settings.allowFileAccess = false
    settings.allowContentAccess = false
    settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
    webViewClient = object : WebViewClient() {
        private var done = false

        /** True when [address] is the end of the sign-in: its page must not run, the token is for the app. */
        private fun taken(address: String): Boolean {
            val value = BizClient.signInToken(address) ?: return false
            if (!done) {
                done = true
                onToken(value)
            }
            return true
        }

        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
            (request.isForMainFrame && taken(request.url.toString())) || request.url.scheme != "https"

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            if (taken(url)) view.stopLoading() else onStart(Uri.parse(url).host.orEmpty())
        }

        override fun onPageFinished(view: WebView, url: String) = onFinish()

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame && !done) onError()
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            onGone() // this view can never load a page again
            return true
        }
    }
    loadUrl(url)
}

/**
 * The official e-Devlet sign-in page. The app adds no script and no bridge to it, so it cannot see what is typed;
 * all it takes is the token in the address the sign-in ends on. The host on top lets the student check where they are.
 */
@Composable
fun LeaveSignIn(url: String, onToken: (String) -> Unit, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val token by rememberUpdatedState(onToken)
    val close by rememberUpdatedState(onClose)
    var host by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var noWebView by remember { mutableStateOf(false) }
    var web by remember { mutableStateOf<WebView?>(null) }
    BackHandler { web?.takeIf { it.canGoBack() }?.goBack() ?: onClose() }

    Column(modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 8.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            val back = stringResource(R.string.nav_back)
            Surface(
                onClick = onClose,
                shape = RoundedCornerShape(24.dp),
                color = Color.Transparent,
                modifier = Modifier.size(48.dp).semantics { contentDescription = back },
            ) {
                Box(contentAlignment = Alignment.Center) { Icon(YurtIcons.Back, contentDescription = null, Modifier.size(24.dp)) }
            }
            Icon(YurtIcons.Lock, contentDescription = null, Modifier.size(16.dp), tint = YurtNetTheme.colors.text2)
            Text(host, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1)
            if (loading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { context ->
                    // Creating one throws while the phone has no WebView, for example during its update.
                    runCatching {
                        signInWebView(
                            context, url,
                            onToken = { token(it) },
                            onStart = { host = it; loading = true },
                            onFinish = { loading = false },
                            onError = { failed = true },
                            onGone = { close() },
                        )
                    }.onSuccess { web = it }.getOrElse {
                        noWebView = true
                        loading = false
                        View(context)
                    }
                },
                onRelease = {
                    web = null
                    (it as? WebView)?.destroy()
                },
            )
            if (failed || noWebView) {
                Column(
                    Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(stringResource(if (noWebView) R.string.leave_no_webview else R.string.leave_offline), style = MaterialTheme.typography.bodyMedium)
                    if (!noWebView) PillButton(stringResource(R.string.leave_retry), { failed = false; web?.loadUrl(url) })
                }
            }
        }
    }
}
