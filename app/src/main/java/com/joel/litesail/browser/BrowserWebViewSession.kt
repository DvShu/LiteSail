package com.joel.litesail.browser

import android.annotation.SuppressLint
import android.app.Activity
import android.content.res.Configuration
import android.os.Bundle
import android.os.Parcel
import android.view.ContextThemeWrapper
import android.view.View
import android.view.ViewGroup
import android.webkit.WebSettings
import android.webkit.WebView
import android.widget.FrameLayout
import android.widget.Toast
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewFeature
import com.joel.litesail.R

/** Owns the single live WebView and its document-start debug script. */
internal class BrowserWebViewSession(
    private val activity: Activity,
    private val container: () -> FrameLayout,
    private val configureCallbacks: (WebView) -> Unit,
    private val onRelease: () -> Unit
) {
    var current: WebView? = null
        private set
    private var debugScript: ScriptHandler? = null

    fun obtain(
        darkMode: Boolean,
        attachIncognitoProfile: ((WebView) -> Boolean)?,
        debugEnabled: Boolean
    ): WebView? {
        current?.let { return it }
        if (attachIncognitoProfile == null && BrowserData.isClearing) return null
        IncognitoProfile.clearPreviousSessionsIfNeeded(activity)
        val theme = if (darkMode) R.style.ThemeOverlay_LiteSail_WebView_Dark
            else R.style.ThemeOverlay_LiteSail_WebView_Light
        val context = ContextThemeWrapper(activity, theme).apply {
            // Web content follows the system font scale independently of the app UI.
            applyOverrideConfiguration(Configuration().apply {
                fontScale = activity.application.resources.configuration.fontScale
            })
        }
        val view = WebView(context)
        if (attachIncognitoProfile != null) {
            if (!attachIncognitoProfile(view)) {
                view.destroy()
                Toast.makeText(activity, R.string.browser_incognito_open_failed, Toast.LENGTH_LONG).show()
                return null
            }
            view.importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS
        }

        current = view
        try {
            configureSettings(view)
            configureCallbacks(view)
            if (attachIncognitoProfile == null && debugEnabled) updateDebugScript(true)
            container().addView(
                view, 0, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            )
        } catch (error: RuntimeException) {
            runCatching { release() }.exceptionOrNull()?.let(error::addSuppressed)
            throw error
        }
        return view
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun configureSettings(view: WebView) = with(view) {
        // The theme supplies prefers-color-scheme. The website controls its own colors.
        isForceDarkAllowed = false
        setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, true)
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            loadWithOverviewMode = true
            useWideViewPort = true
            builtInZoomControls = true
            displayZoomControls = false
        }
    }

    fun saveHistory(expectedUrl: String?): Bundle? {
        val view = current ?: return null
        if (expectedUrl == null || view.url != expectedUrl) return null
        val history = Bundle()
        if (view.saveState(history)?.currentItem?.url != expectedUrl) return null
        // The byte budget, not the entry count, keeps the per-window state Binder-safe.
        val parcel = Parcel.obtain()
        return try {
            parcel.writeBundle(history)
            history.takeIf { parcel.dataSize() <= MAX_HISTORY_BYTES }
        } finally {
            parcel.recycle()
        }
    }

    fun updateDebugScript(enabled: Boolean) {
        val view = current ?: return
        if (enabled) {
            if (debugScript == null) debugScript = Eruda.registerAtDocumentStart(view)
        } else {
            val script = debugScript
            if (script != null && WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                script.remove()
            }
            debugScript = null
        }
    }

    fun resume() {
        current?.onResume()
    }

    fun pause() {
        current?.onPause()
    }

    fun release(stopLoading: Boolean = true) {
        val view = current ?: return
        current = null
        debugScript = null
        try {
            onRelease()
            if (stopLoading) {
                view.webChromeClient = null
                view.setDownloadListener(null)
                view.stopLoading()
            }
        } finally {
            (view.parent as? ViewGroup)?.removeView(view)
            view.destroy()
        }
    }

    private companion object {
        const val MAX_HISTORY_BYTES = 24 * 1024
    }
}
