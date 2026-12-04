package com.joel.litesail.browser

import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import android.view.View
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient

internal class BrowserWebViewCallbacks(
    private val filter: BrowserRequestFilter,
    private val isCurrent: (WebView) -> Boolean,
    private val isIncognito: () -> Boolean,
    private val events: Events
) {
    interface Events {
        fun onDownload(view: WebView, url: String?, userAgent: String?, disposition: String?, mimeType: String?)
        fun onPageStarted(url: String)
        fun onHistoryUpdated(view: WebView, url: String, isReload: Boolean)
        fun onPageFinished(view: WebView, url: String)
        fun onPageCommitted(view: WebView, url: String)
        fun onPageError(url: String)
        fun onRendererGone()
        fun onShowCustomView(view: View, callback: WebChromeClient.CustomViewCallback)
        fun onHideCustomView()
        fun onProgressChanged(progress: Int)
        fun onTitleReceived(view: WebView, title: String?)
        fun onIconReceived(url: String, icon: Bitmap)
    }

    fun attach(owner: WebView, blobDownloads: BrowserBlobDownloads, fileChooser: BrowserFileChooser) {
        owner.setDownloadListener { url, userAgent, disposition, mimeType, _ ->
            if (isCurrent(owner)) events.onDownload(owner, url, userAgent, disposition, mimeType)
        }
        blobDownloads.prepare(owner)
        owner.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val scheme = request.url.scheme
                if (!filter.blocksNavigation(scheme)) return false
                if (request.isForMainFrame && isCurrent(view) && !isIncognito()) {
                    val sourceHost = view.url?.let { Uri.parse(it).host } ?: "-"
                    Log.i("LiteSail", "Blocked navigation scheme=${scheme ?: "-"} sourceHost=$sourceHost")
                }
                return true
            }

            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                filter.intercept(request)

            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                if (isCurrent(view)) events.onPageStarted(url)
            }

            override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                if (isCurrent(view)) events.onHistoryUpdated(view, url, isReload)
            }

            override fun onPageFinished(view: WebView, url: String) {
                if (isCurrent(view)) events.onPageFinished(view, url)
            }

            override fun onPageCommitVisible(view: WebView, url: String) {
                if (isCurrent(view)) events.onPageCommitted(view, url)
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (isCurrent(view) && request.isForMainFrame && BrowserAddress.isWebScheme(request.url.scheme)) {
                    events.onPageError(request.url.toString())
                }
            }

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                if (isCurrent(view)) events.onRendererGone()
                return true
            }
        }
        owner.webChromeClient = object : WebChromeClient() {
            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                if (isCurrent(owner)) events.onShowCustomView(view, callback) else callback.onCustomViewHidden()
            }

            override fun onHideCustomView() {
                if (isCurrent(owner)) events.onHideCustomView()
            }

            override fun onShowFileChooser(
                view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams
            ): Boolean = isCurrent(view) && fileChooser.show(params, callback)

            override fun onProgressChanged(view: WebView, newProgress: Int) {
                if (isCurrent(view)) events.onProgressChanged(newProgress)
            }

            override fun onReceivedTitle(view: WebView, title: String?) {
                if (isCurrent(view)) events.onTitleReceived(view, title)
            }

            override fun onReceivedIcon(view: WebView, icon: Bitmap) {
                if (!isCurrent(view)) return
                view.url?.let { events.onIconReceived(it, icon) }
            }
        }
    }
}
