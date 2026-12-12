package com.dgmltn.shiphappens.source.webview

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.dgmltn.shiphappens.source.webview.debug.NoOpScrapeTracer
import com.dgmltn.shiphappens.source.webview.debug.ScrapeTracer
import com.dgmltn.shiphappens.source.webview.debug.WebScrapeDebug
import kotlinx.serialization.json.Json

/**
 * Shared WebView wiring for BOTH the visible More-details/login screens and the headless
 * scraper, so cookies, UA, and extraction behave identically everywhere.
 *
 * Threading: [onPayload] fires on the WebView's JavaBridge thread and [onEvent] on the main
 * thread — callers must hop to their own scope (ViewModels use viewModelScope.launch).
 */
object WebSessions {

    // The settle delay ([WebProviderSpec.settle]) MUST be scheduled on a main-Looper Handler, not view.postDelayed: the
    // headless scraper's WebView is never attached to a window, and View.postDelayed on an
    // unattached view parks the runnable in a RunQueue that only drains on window-attach (which
    // never happens headless) — so the extraction runner would never fire and every headless
    // scrape would time out, discarding even a successfully captured API payload.
    private val mainHandler = Handler(Looper.getMainLooper())

    private val json = Json { ignoreUnknownKeys = true }

    /** Decodes a bridge payload just far enough to route it to the right tracer event. Gated so no
     *  parsing happens when tracing is off. */
    private fun trace(sourceId: String, tracer: ScrapeTracer, rawPayload: String) {
        if (!WebScrapeDebug.enabled) return
        val payload = runCatching { json.decodeFromString<BridgePayload>(rawPayload) }.getOrNull()
        if (payload == null) {
            tracer.payloadUnparseable(sourceId, rawPayload)
            return
        }
        when (payload.kind) {
            "api" -> tracer.apiCaptured(sourceId, payload.url, payload.body)
            "dom" -> tracer.domResult(sourceId, payload.body)
            else -> tracer.payloadUnparseable(sourceId, rawPayload)
        }
    }

    private class Bridge(
        private val sourceId: String,
        private val tracer: ScrapeTracer,
        private val onPayload: (String) -> Unit,
    ) {
        @JavascriptInterface
        fun postMessage(message: String) {
            trace(sourceId, tracer, message)
            onPayload(message)
        }
    }

    @SuppressLint("SetJavaScriptEnabled", "AddJavascriptInterface")
    /**
     * A visible host may load this before the real page (see PlatformWebView.android.kt). Its
     * navigation is ignored below: no lifecycle events, and never an extraction pass, which
     * would otherwise route a not-found result into the parcel.
     */
    const val BLANK_URL = "about:blank"

    fun configure(
        webView: WebView,
        spec: WebProviderSpec,
        onPayload: (String) -> Unit,
        onEvent: (PageEvent) -> Unit,
        tracer: ScrapeTracer = NoOpScrapeTracer,
        phoneLast4: String? = null,
    ) {
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)

        // Bridge object: same JS call shape (shipBridge.postMessage) on every WebView version.
        webView.addJavascriptInterface(Bridge(spec.sourceId, tracer, onPayload), BridgeScripts.BRIDGE_NAME)

        // A provider with no apiUrlPatterns gets NO capture script at all — not an empty-pattern
        // wrapper. The wrapped fetch/XHR is what fedex.com's bot defense keys on (QA 2026-08-19:
        // hooks present → every tracking lookup lands on the "system-error" page; hooks absent →
        // the page renders normally), and a DOM-only provider gains nothing from the hooks.
        val injectCapture = spec.apiUrlPatterns.isNotEmpty()
        val captureJs = BridgeScripts.captureScript(spec.apiUrlPatterns)
        val documentStartSupported = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
        if (injectCapture && documentStartSupported) {
            WebViewCompat.addDocumentStartJavaScript(webView, captureJs, spec.allowedOriginRules().toSet())
        }
        tracer.sessionConfigured(spec.sourceId, spec.apiUrlPatterns, documentStartSupported)

        webView.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                if (url == BLANK_URL) return
                onEvent(PageEvent.Started(url.orEmpty()))
                // Fallback when document-start injection isn't available: inject ASAP at page
                // start. Racy against very early page requests, but the DOM extractor still
                // provides coverage when the capture layer misses.
                if (injectCapture && !documentStartSupported) view.evaluateJavascript(captureJs, null)
            }

            override fun onPageFinished(view: WebView, url: String) {
                if (url == BLANK_URL) return
                tracer.pageFinished(spec.sourceId, url)
                onEvent(PageEvent.Finished(url))
                view.evaluateJavascript(spec.isLoggedInJs) { value ->
                    val loggedIn = value == "true"
                    tracer.loginState(spec.sourceId, loggedIn)
                    onEvent(PageEvent.LoggedIn(loggedIn))
                }
                mainHandler.postDelayed({
                    // The view may be destroyed (headless teardown) before this fires; there is no
                    // public "is destroyed" check, so runCatching absorbs the post-destroy call.
                    runCatching { view.evaluateJavascript(BridgeScripts.extractionRunner(spec, phoneLast4), null) }
                }, spec.settle.inWholeMilliseconds)
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame) {
                    tracer.pageLoadFailed(spec.sourceId, error.description?.toString())
                    onEvent(PageEvent.LoadFailed(error.description?.toString()))
                }
            }
        }
    }
}
