package com.joel.litesail.ui

import android.graphics.Insets
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager

internal fun WindowInsets.contentInsets(includeIme: Boolean = false): Insets {
    val systemTypes = WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
    return getInsets(if (includeIme) systemTypes or WindowInsets.Type.ime() else systemTypes)
}

internal fun View.applyWindowInsets(includeIme: Boolean = false, onApplied: ((WindowInsets) -> Unit)? = null) {
    setOnApplyWindowInsetsListener { view, insets ->
        val padding = insets.contentInsets(includeIme)
        view.setPadding(padding.left, padding.top, padding.right, padding.bottom)
        onApplied?.invoke(insets)
        insets
    }
    rootWindowInsets?.let(::dispatchApplyWindowInsets)
    requestApplyInsets()
}

internal fun View.hideKeyboard() {
    context.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(windowToken, 0)
}
