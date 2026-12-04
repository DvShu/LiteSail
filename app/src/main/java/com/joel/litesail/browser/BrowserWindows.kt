package com.joel.litesail.browser

import android.graphics.Bitmap
import android.os.Bundle

internal class BrowserWindows {
    class LoadedPage(val url: String?, val title: () -> String?)

    data class PageMemory(val rememberVisuals: Boolean, val saveHistory: Boolean, val historyUrl: String?) {
        fun shouldCapturePreview(requested: Boolean, incognito: Boolean, isLoading: () -> Boolean): Boolean =
            rememberVisuals && requested && !incognito && !isLoading()
    }

    class HistoryCheckpoint<T>(private val address: String?, private val state: T) {
        fun forAddress(address: String?): T? = state.takeIf { this.address == address }
    }

    class Window {
        var home = true
        var url: String? = null
            private set
        val savedUrl: String? get() = url?.takeIf { it.length <= MAX_URL_LENGTH }
        var title: String? = null
            private set
        private var checkpoint: HistoryCheckpoint<Bundle>? = null
        val history: Bundle? get() = checkpoint?.forAddress(url)
        var favicon: Bitmap? = null
            private set
        var preview: Bitmap? = null

        fun rememberPage(
            pageState: BrowserPageState, hasBrowserPage: Boolean, loadedPage: LoadedPage?, saveHistory: Boolean
        ): PageMemory {
            home = !hasBrowserPage
            val address = pageState.url ?: url
            val matchingPage = loadedPage?.takeIf { pageState.failedUrl == null && it.url == address }
            val title = if (matchingPage != null) matchingPage.title() else this.title.takeIf { url == address }
            rememberAddress(address, title)
            return PageMemory(
                rememberVisuals = !home && matchingPage != null && savedUrl == address,
                saveHistory = saveHistory && loadedPage != null,
                historyUrl = pageState.url.takeUnless { pageState.failedUrl != null }
            )
        }

        fun rememberAddress(url: String?, title: String?) {
            if (this.url != url) {
                favicon = null
                preview = null
            }
            this.url = url
            this.title = title?.take(MAX_TITLE_LENGTH)
        }

        fun rememberHistory(address: String?, history: Bundle) {
            checkpoint = HistoryCheckpoint(address, history)
        }

        fun takeHistory(): Bundle? = history.also { checkpoint = null }

        fun rememberFavicon(icon: Bitmap) {
            favicon = BrowserFavicon.thumbnail(icon)
        }

        fun clear() {
            url = null
            title = null
            checkpoint = null
            favicon = null
            preview = null
        }

        // Favicons are left out of the saved state: parceled bitmaps across 12 windows can
        // approach the Binder transaction limit, and icons regenerate after the page reloads.
        fun save(): Bundle = Bundle().apply {
            putBoolean("home", home)
            putString("url", savedUrl)
            putString("title", title)
            putBundle(CURRENT_HISTORY, history)
        }
    }

    private val entries = mutableListOf(Window())
    val items: List<Window> get() = entries
    var selectedIndex = 0
        private set
    val selected: Window get() = entries[selectedIndex]

    fun add(): Boolean {
        if (entries.size >= LIMIT) return false
        entries.add(Window())
        selectedIndex = entries.lastIndex
        return true
    }

    fun select(index: Int): Boolean {
        if (index !in entries.indices || index == selectedIndex) return false
        selectedIndex = index
        return true
    }

    /** Returns whether the active window changed. */
    fun close(index: Int): Boolean {
        if (index !in entries.indices) return false
        val closedActive = index == selectedIndex
        entries.removeAt(index).clear()
        if (entries.isEmpty()) entries.add(Window())
        if (index < selectedIndex) selectedIndex--
        selectedIndex = selectedIndex.coerceAtMost(entries.lastIndex)
        return closedActive
    }

    fun closeAll() {
        entries.forEach(Window::clear)
        entries.clear()
        entries.add(Window())
        selectedIndex = 0
    }

    fun save(): Bundle = Bundle().apply {
        putInt("selected", selectedIndex)
        putParcelableArrayList("windows", ArrayList(entries.map(Window::save)))
    }

    fun restore(state: Bundle) {
        val saved = state.getParcelableArrayList("windows", Bundle::class.java).orEmpty()
        if (saved.isEmpty()) return
        entries.clear()
        saved.take(LIMIT).forEach { data ->
            entries.add(Window().apply {
                home = data.getBoolean("home", true)
                rememberAddress(data.getString("url"), data.getString("title"))
                // Older bundles could pair a stale checkpoint with the latest address.
                data.getBundle(CURRENT_HISTORY)?.let { rememberHistory(url, it) }
            })
        }
        selectedIndex = state.getInt("selected").coerceIn(entries.indices)
    }

    companion object {
        const val LIMIT = 12
        private const val CURRENT_HISTORY = "current_history"
        private const val MAX_URL_LENGTH = 8_192
        private const val MAX_TITLE_LENGTH = 256
    }
}
