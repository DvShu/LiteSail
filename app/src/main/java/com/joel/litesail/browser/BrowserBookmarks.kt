package com.joel.litesail.browser

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.util.Base64
import java.util.concurrent.Executors

internal data class BrowserBookmark(val url: String, val title: String)

internal class BrowserBookmarks(context: Context) {
    private val preferences = context.getSharedPreferences("browser_bookmarks", Context.MODE_PRIVATE)
    private val faviconPreferences = context.getSharedPreferences("bookmark_favicons", Context.MODE_PRIVATE)

    init {
        migrateFavicons()
    }

    // Favicons used to share the title file, where entries() had to deserialize every Base64 icon.
    private fun migrateFavicons() {
        val stored = preferences.all.entries.filter { it.key.startsWith(FAVICON_KEY_PREFIX) }
        if (stored.isEmpty()) return
        val moved = faviconPreferences.edit()
        val removed = preferences.edit()
        for (entry in stored) {
            val value = entry.value
            if (value is String) moved.putString(entry.key.removePrefix(FAVICON_KEY_PREFIX), value)
            removed.remove(entry.key)
        }
        moved.apply()
        removed.apply()
    }

    fun entries(): List<BrowserBookmark> = preferences.all.mapNotNull { (url, title) ->
        if (title is String && BrowserAddress.isWebUrl(url)) BrowserBookmark(url, title) else null
    }.sortedWith(compareBy<BrowserBookmark, String>(String.CASE_INSENSITIVE_ORDER) { it.title }.thenBy { it.url })

    fun contains(url: String): Boolean = preferences.contains(url)

    operator fun get(url: String): BrowserBookmark? =
        preferences.getString(url, null)?.let { BrowserBookmark(url, it) }

    fun add(url: String, title: String?, favicon: Bitmap?): Boolean {
        if (!BrowserAddress.isWebUrl(url) || contains(url)) return false
        preferences.edit().putString(url, displayName(url, title)).apply()
        if (favicon != null) updateFavicon(url, favicon)
        return true
    }

    fun rename(url: String, title: String) {
        if (contains(url)) preferences.edit().putString(url, displayName(url, title)).apply()
    }

    fun remove(url: String) {
        pendingFavicons.remove(url)
        preferences.edit().remove(url).apply()
        faviconPreferences.edit().remove(url).apply()
    }

    fun updateFavicon(url: String, icon: Bitmap) {
        if (!contains(url)) return
        val request = Any()
        pendingFavicons[url] = request
        faviconWorker.execute {
            val encoded = BrowserFavicon.encode(icon)?.let { Base64.encodeToString(it, Base64.NO_WRAP) }
            main.post {
                if (pendingFavicons[url] !== request) return@post
                pendingFavicons.remove(url)
                if (encoded != null && faviconPreferences.getString(url, null) != encoded) {
                    faviconPreferences.edit().putString(url, encoded).apply()
                }
            }
        }
    }

    fun favicon(url: String): ByteArray? {
        val encoded = faviconPreferences.getString(url, null) ?: return null
        return try {
            Base64.decode(encoded, Base64.NO_WRAP)
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun displayName(url: String, title: String?): String =
        sanitizePageTitle(title) ?: url

    fun observeFavicons(onChanged: () -> Unit): AutoCloseable {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key != null) onChanged()
        }
        faviconPreferences.registerOnSharedPreferenceChangeListener(listener)
        return AutoCloseable { faviconPreferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    private companion object {
        const val FAVICON_KEY_PREFIX = "favicon:"
        val faviconWorker = Executors.newSingleThreadExecutor()
        val main = Handler(Looper.getMainLooper())
        val pendingFavicons = mutableMapOf<String, Any>()
    }
}
