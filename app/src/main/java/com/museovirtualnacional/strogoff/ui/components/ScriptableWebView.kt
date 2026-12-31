package com.museovirtualnacional.strogoff.ui.components

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.viewinterop.AndroidView
import com.museovirtualnacional.strogoff.data.repository.AdBlocker
import com.museovirtualnacional.strogoff.data.repository.ScriptRepository
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream

@Composable
fun ScriptableWebView(
    url: String,
    scriptRepository: ScriptRepository,
    isReaderMode: Boolean = false,
    readabilityScript: String = "",
    isDarkTheme: Boolean = false,
    readerFont: String = "serif",
    cachedHtml: String? = null,
    onCanGoBackChanged: (Boolean) -> Unit = {},
    onWebViewCreated: (WebView) -> Unit = {},
    onContentExtracted: (String) -> Unit = {}
) {
    val scope = rememberCoroutineScope()

    val currentIsReaderMode by rememberUpdatedState(isReaderMode)
    val currentReadabilityScript by rememberUpdatedState(readabilityScript)
    val currentIsDarkTheme by rememberUpdatedState(isDarkTheme)
    val currentReaderFont by rememberUpdatedState(readerFont)
    val currentOnCanGoBackChanged by rememberUpdatedState(onCanGoBackChanged)
    val currentOnWebViewCreated by rememberUpdatedState(onWebViewCreated)
    val currentOnContentExtracted by rememberUpdatedState(onContentExtracted)

    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var lastLoadedUrl by remember { mutableStateOf<String?>(null) }
    var lastRenderedReaderMode by remember { mutableStateOf(isReaderMode) }
    var lastRenderedDark by remember { mutableStateOf(isDarkTheme) }
    var lastRenderedFont by remember { mutableStateOf(readerFont) }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.let { webView ->
                webView.stopLoading()
                webView.removeAllViews()
                webView.destroy()
            }
            webViewRef = null
        }
    }

    AndroidView(
        factory = { ctx ->
            WebView(ctx).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                // Generic modern User-Agent to reduce block probability
                settings.userAgentString =
                    "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

                CookieManager.getInstance().setAcceptCookie(true)
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)

                webViewClient = object : WebViewClient() {

                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: WebResourceRequest?
                    ): WebResourceResponse? {
                        val requestUrl = request?.url?.toString()
                        val isMainFrame = request?.isForMainFrame ?: false
                        if (requestUrl != null && AdBlocker.isBlocked(requestUrl, isMainFrame)) {
                            return WebResourceResponse(
                                "text/plain",
                                "utf-8",
                                ByteArrayInputStream(ByteArray(0))
                            )
                        }
                        return super.shouldInterceptRequest(view, request)
                    }

                    override fun doUpdateVisitedHistory(
                        view: WebView?,
                        url: String?,
                        isReload: Boolean
                    ) {
                        super.doUpdateVisitedHistory(view, url, isReload)
                        currentOnCanGoBackChanged(view?.canGoBack() ?: false)
                    }

                    override fun onPageCommitVisible(view: WebView?, url: String?) {
                        super.onPageCommitVisible(view, url)
                        try {
                            view?.evaluateJavascript(AdBlocker.COSMETIC_AD_HIDE_JS, null)
                        } catch (_: Exception) {}
                    }

                    override fun onPageFinished(view: WebView?, finishedUrl: String?) {
                        super.onPageFinished(view, finishedUrl)
                        currentOnCanGoBackChanged(view?.canGoBack() ?: false)
                        if (view == null || finishedUrl == null) return

                        // Collapse leftover empty ad containers via cosmetic CSS & delayed re-scan for SPAs
                        try {
                            view.evaluateJavascript(AdBlocker.COSMETIC_AD_HIDE_JS, null)
                            view.postDelayed({
                                try {
                                    view.evaluateJavascript(AdBlocker.COSMETIC_AD_HIDE_JS, null)
                                } catch (_: Exception) {}
                            }, 1200L)
                        } catch (_: Exception) {}

                        scope.launch {
                            try {
                                // 1. Execute User Scripts first so they can modify the DOM
                                val scripts = scriptRepository.getScriptsForUrl(finishedUrl)
                                scripts.forEach { script ->
                                    val safeScript = "(function() { ${script.jsCode} })();"
                                    try {
                                        view.evaluateJavascript(safeScript, null)
                                    } catch (_: Exception) {
                                        // Ignore individual script errors to avoid breaking the flow
                                    }
                                }

                                // 2. Execute Reader Mode AFTER user scripts
                                if (currentIsReaderMode && currentReadabilityScript.isNotEmpty()) {
                                    applyReadabilityToWebView(
                                        webView = view,
                                        readabilityScript = currentReadabilityScript,
                                        isDarkTheme = currentIsDarkTheme,
                                        readerFont = currentReaderFont,
                                        onContentExtracted = currentOnContentExtracted
                                    )
                                }
                            } catch (e: Exception) {
                                e.printStackTrace()
                            }
                        }
                    }
                }

                webViewRef = this
                currentOnWebViewCreated(this)
            }
        },
        update = { webView ->
            if (lastLoadedUrl != url) {
                lastLoadedUrl = url
                lastRenderedReaderMode = isReaderMode
                lastRenderedDark = isDarkTheme
                lastRenderedFont = readerFont

                if (!isNetworkAvailable(webView.context) && isReaderMode && !cachedHtml.isNullOrBlank()) {
                    val fullHtml = buildReaderHtmlDocument(cachedHtml, isDarkTheme, readerFont)
                    webView.loadDataWithBaseURL(url, fullHtml, "text/html", "utf-8", null)
                } else {
                    webView.loadUrl(url)
                }
            } else if (isReaderMode != lastRenderedReaderMode) {
                lastRenderedReaderMode = isReaderMode
                lastRenderedDark = isDarkTheme
                lastRenderedFont = readerFont

                if (!isReaderMode) {
                    webView.loadUrl(url)
                } else if (!isNetworkAvailable(webView.context) && !cachedHtml.isNullOrBlank()) {
                    val fullHtml = buildReaderHtmlDocument(cachedHtml, isDarkTheme, readerFont)
                    webView.loadDataWithBaseURL(url, fullHtml, "text/html", "utf-8", null)
                } else if (readabilityScript.isNotEmpty()) {
                    applyReadabilityToWebView(
                        webView = webView,
                        readabilityScript = readabilityScript,
                        isDarkTheme = isDarkTheme,
                        readerFont = readerFont,
                        onContentExtracted = currentOnContentExtracted
                    )
                }
            } else if (isReaderMode && (isDarkTheme != lastRenderedDark || readerFont != lastRenderedFont)) {
                lastRenderedDark = isDarkTheme
                lastRenderedFont = readerFont
                injectReaderCss(webView, isDarkTheme, readerFont)
            }
        }
    )
}

private fun isNetworkAvailable(context: Context): Boolean {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        ?: return false
    val network = cm.activeNetwork ?: return false
    val capabilities = cm.getNetworkCapabilities(network) ?: return false
    return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
}

private fun resolveReaderFontFamily(readerFont: String): String = when (readerFont) {
    "sans-serif" -> "-apple-system, BlinkMacSystemFont, sans-serif"
    "monospace" -> "ui-monospace, SFMono-Regular, Menlo, monospace"
    else -> "Georgia, 'Times New Roman', serif"
}

private fun buildReaderCss(isDarkTheme: Boolean, readerFont: String): String {
    val bgColor = if (isDarkTheme) "#121212" else "#FAFAFA"
    val textColor = if (isDarkTheme) "#E4E4E7" else "#1F2937"
    val mutedColor = if (isDarkTheme) "#9CA3AF" else "#6B7280"
    val linkColor = if (isDarkTheme) "#60A5FA" else "#2563EB"
    val codeBg = if (isDarkTheme) "#1E293B" else "#F1F5F9"
    val blockquoteBorder = if (isDarkTheme) "#475569" else "#CBD5E1"
    val fontFamily = resolveReaderFontFamily(readerFont)

    return """
        body {
            background-color: $bgColor;
            color: $textColor;
            font-family: $fontFamily;
            line-height: 1.65;
            padding: 24px;
            margin: 0;
        }
        .strogoff-article {
            max-width: 800px;
            margin: 0 auto;
            padding-bottom: 60px;
        }
        .strogoff-article h1 {
            font-family: $fontFamily;
            font-size: 28px;
            margin-bottom: 16px;
            font-weight: 700;
            line-height: 1.3;
        }
        .strogoff-article h2 {
            font-family: $fontFamily;
            font-size: 22px;
            margin-top: 32px;
            margin-bottom: 14px;
            font-weight: 600;
        }
        .strogoff-article p {
            font-size: 18px;
            margin-bottom: 20px;
        }
        .strogoff-article img {
            max-width: 100%;
            height: auto;
            border-radius: 8px;
            margin: 20px auto;
            display: block;
        }
        .strogoff-article figure {
            margin: 20px 0;
        }
        .strogoff-article figcaption {
            font-size: 14px;
            color: $mutedColor;
            text-align: center;
            margin-top: 8px;
        }
        .strogoff-article a {
            color: $linkColor;
            text-decoration: none;
        }
        .strogoff-article blockquote {
            border-left: 4px solid $blockquoteBorder;
            padding-left: 16px;
            margin: 20px 0;
            font-style: italic;
            color: $mutedColor;
        }
        .strogoff-article code {
            background: $codeBg;
            color: $textColor;
            padding: 2px 5px;
            border-radius: 4px;
            font-family: monospace;
            font-size: 0.9em;
        }
        .strogoff-article pre {
            background: $codeBg;
            color: $textColor;
            padding: 16px;
            border-radius: 8px;
            overflow-x: auto;
        }
        .strogoff-article pre code {
            background: transparent;
            padding: 0;
        }
    """.trimIndent()
}

private fun buildReaderHtmlDocument(
    articleHtml: String,
    isDarkTheme: Boolean,
    readerFont: String
): String {
    val css = buildReaderCss(isDarkTheme, readerFont)
    return """
        <!DOCTYPE html>
        <html>
        <head>
            <meta charset="utf-8">
            <meta name="viewport" content="width=device-width, initial-scale=1.0">
            <style data-strogoff="1">$css</style>
        </head>
        <body>$articleHtml<script>${AdBlocker.COSMETIC_AD_HIDE_JS}</script></body>
        </html>
    """.trimIndent()
}

private fun injectReaderCss(webView: WebView, isDarkTheme: Boolean, readerFont: String) {
    val cssJson = JSONObject.quote(buildReaderCss(isDarkTheme, readerFont))
    val script = """
        (function() {
            try {
                document.head.querySelectorAll('style[data-strogoff]').forEach(function(n){ n.remove(); });
                var style = document.createElement('style');
                style.setAttribute('data-strogoff', '1');
                style.innerHTML = $cssJson;
                document.head.appendChild(style);
            } catch (e) { console.error(e); }
        })();
    """.trimIndent()
    try {
        webView.evaluateJavascript(script, null)
    } catch (_: Exception) {}
}

private fun applyReadabilityToWebView(
    webView: WebView,
    readabilityScript: String,
    isDarkTheme: Boolean,
    readerFont: String,
    onContentExtracted: (String) -> Unit
) {
    val parserScript = """
        (function() {
            try {
                if (document.querySelector('.strogoff-article')) { return null; }
                if (typeof Readability === 'undefined') { return null; }
                var docClone = document.cloneNode(true);
                // Strip ad containers, ad iframes, and broken/ad images before Readability parses
                try {
                    docClone.querySelectorAll(
                        'ins.adsbygoogle, [id^="div-gpt-ad"], [id^="google_ads_iframe"], [id^="taboola-"], ' +
                        '.OUTBRAIN, .trc_rbox_container, .mgbox, .teads-inread, amp-ad, amp-embed, ' +
                        '[class*="ad-container"], [class*="ad_container"], [class*="ad-wrapper"], ' +
                        '[class*="wrapperad"], [class*="topleader"], [class*="flower-box"], [class*="slide-player"], ' +
                        '[class*="ad-slot"], [class*="ad-banner"], [class*="publicidad"], [id*="publicidad"], ' +
                        '[class*="anuncio"], [id*="anuncio"], iframe[src*="doubleclick"], ' +
                        'iframe[src*="googlesyndication"], iframe[src*="taboola"], iframe[src*="outbrain"]'
                    ).forEach(function(n){ n.remove(); });
                } catch (ce) {}
                var article = new Readability(docClone).parse();
                return article;
            } catch(e) {
                console.error("Reader check failed", e);
                return null;
            }
        })();
    """.trimIndent()

    try {
        webView.evaluateJavascript("$readabilityScript;\n$parserScript") { value ->
            if (value != null && value != "null" && value != "undefined") {
                val cssJson = JSONObject.quote(buildReaderCss(isDarkTheme, readerFont))
                val injector = """
                    (function(data) {
                        if (!data) return null;
                        try {
                            var title = data.title || document.title || '';
                            var content = data.content || '';

                            document.head.querySelectorAll('style[data-strogoff]').forEach(function(n){ n.remove(); });
                            var style = document.createElement('style');
                            style.setAttribute('data-strogoff', '1');
                            style.innerHTML = $cssJson;
                            document.head.appendChild(style);

                            var meta = document.querySelector('meta[name="viewport"]');
                            if (!meta) {
                                meta = document.createElement('meta');
                                meta.name = 'viewport';
                                document.head.appendChild(meta);
                            }
                            meta.content = 'width=device-width, initial-scale=1.0';

                            var articleHtml = '<div class="strogoff-article"><h1>' + title + '</h1>' + content + '</div>';
                            document.body.innerHTML = articleHtml;
                            window.scrollTo(0, 0);
                            return articleHtml;
                        } catch (e) {
                            console.error(e);
                            return null;
                        }
                    })($value);
                """.trimIndent()

                try {
                    webView.evaluateJavascript(injector) { extractedJson ->
                        try {
                            webView.evaluateJavascript(AdBlocker.COSMETIC_AD_HIDE_JS, null)
                        } catch (_: Exception) {}
                        if (!extractedJson.isNullOrBlank() && extractedJson != "null" && extractedJson != "undefined") {
                            try {
                                val html = JSONArray("[$extractedJson]").getString(0)
                                if (html.isNotBlank()) {
                                    onContentExtracted(html)
                                }
                            } catch (_: Exception) {}
                        }
                    }
                } catch (_: Exception) {}
            }
        }
    } catch (_: Exception) {}
}
