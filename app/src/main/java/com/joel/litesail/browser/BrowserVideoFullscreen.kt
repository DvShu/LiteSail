package com.joel.litesail.browser

import android.app.Activity
import android.content.pm.ActivityInfo
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.webkit.WebChromeClient
import android.widget.FrameLayout

internal class BrowserVideoFullscreen(
    private val activity: Activity,
    private val browserContent: () -> View
) {
    private data class Playback(
        val overlay: FrameLayout,
        val content: View,
        val previousAccessibility: Int,
        val previousFocus: View?,
        val previousOrientation: Int?,
        val previousBarsBehavior: Int?,
        val visibleBars: Int,
        val callback: WebChromeClient.CustomViewCallback
    )

    private var playback: Playback? = null

    fun show(view: View, callback: WebChromeClient.CustomViewCallback, landscape: Boolean) {
        val content = browserContent()
        val parent = content.parent as? ViewGroup
        if (playback != null || parent == null || view.parent != null || activity.isFinishing) {
            callback.onCustomViewHidden()
            return
        }

        val controller = activity.window.insetsController
        val insets = content.rootWindowInsets
        val status = WindowInsets.Type.statusBars()
        val navigation = WindowInsets.Type.navigationBars()
        val visibleBars = (if (insets?.isVisible(status) == false) 0 else status) or
            (if (insets?.isVisible(navigation) == false) 0 else navigation)
        val overlay = FrameLayout(activity).apply {
            setBackgroundColor(Color.BLACK)
            isClickable = true
            isFocusableInTouchMode = true
            addView(view, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        }
        val state = Playback(
            overlay, content, content.importantForAccessibility, activity.currentFocus,
            activity.requestedOrientation.takeUnless { activity.isInMultiWindowMode },
            controller?.systemBarsBehavior, visibleBars, callback
        )
        playback = state
        parent.addView(overlay, ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        content.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        overlay.requestFocus()
        controller?.hide(WindowInsets.Type.ime())
        hideBars()
        if (state.previousOrientation != null) {
            activity.requestedOrientation = if (landscape) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
    }

    fun hideBars() {
        if (playback == null) return
        activity.window.insetsController?.apply {
            systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(videoBars)
        }
    }

    fun exit(notifyPage: Boolean = true): Boolean {
        val state = playback ?: return false
        playback = null
        (state.overlay.parent as? ViewGroup)?.removeView(state.overlay)
        state.overlay.removeAllViews()
        state.content.importantForAccessibility = state.previousAccessibility
        state.previousFocus?.takeIf(View::isAttachedToWindow)?.requestFocus()
        state.previousOrientation?.let { activity.requestedOrientation = it }
        activity.window.insetsController?.apply {
            state.previousBarsBehavior?.let { systemBarsBehavior = it }
            if (state.visibleBars != 0) show(state.visibleBars)
            val hiddenBars = videoBars and state.visibleBars.inv()
            if (hiddenBars != 0) hide(hiddenBars)
        }
        if (notifyPage) state.callback.onCustomViewHidden()
        return true
    }

    private companion object {
        const val MATCH_PARENT = ViewGroup.LayoutParams.MATCH_PARENT
        val videoBars = WindowInsets.Type.statusBars() or WindowInsets.Type.navigationBars()
    }
}
