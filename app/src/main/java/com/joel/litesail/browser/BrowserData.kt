package com.joel.litesail.browser

import android.annotation.SuppressLint
import android.content.Context
import android.util.Log
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.WebStorage
import android.webkit.WebView
import android.widget.Toast
import androidx.webkit.WebStorageCompat
import androidx.webkit.WebViewFeature
import com.joel.litesail.R
import com.joel.litesail.search.SearchHistory

// Called on the main thread. Cleanup continues if the activity is recreated.
internal object BrowserData {
    var isClearing = false
        private set

    fun clear(context: Context) {
        if (isClearing) return
        isClearing = true
        val app = context.applicationContext
        SearchHistory(app).clear()
        BrowserHistory.clear(app) { historyCleared ->
            clearSiteData(app) { sitesCleared ->
                isClearing = false
                val message = if (historyCleared && sitesCleared) R.string.settings_data_cleared
                    else R.string.settings_clear_data_failed
                Toast.makeText(app, message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    @SuppressLint("RequiresFeature")
    private fun clearSiteData(context: Context, onResult: (Boolean) -> Unit) {
        try {
            GeolocationPermissions.getInstance().clearAll()
            val storage = WebStorage.getInstance()
            val cookies = CookieManager.getInstance()
            var siteDataCleared = false
            var cookiesCleared = false
            fun complete() {
                if (siteDataCleared && cookiesCleared) onResult(true)
            }
            // deleteBrowsingData covers storage and cache; cookies are cleared explicitly.
            cookies.removeAllCookies {
                cookies.flush()
                cookiesCleared = true
                complete()
            }
            if (WebViewFeature.isFeatureSupported(WebViewFeature.DELETE_BROWSING_DATA)) {
                WebStorageCompat.deleteBrowsingData(storage) {
                    siteDataCleared = true
                    complete()
                }
                return
            }
            // Older providers use the platform APIs for the default profile.
            val view = WebView(context)
            try {
                view.clearCache(true)
            } finally {
                view.destroy()
            }
            storage.deleteAllData()
            siteDataCleared = true
            complete()
        } catch (error: RuntimeException) {
            Log.w("LiteSail", "Unable to clear website data", error)
            onResult(false)
        }
    }
}
