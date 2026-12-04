package com.joel.litesail.browser

import java.net.URI

internal enum class PageSecurity { ENCRYPTED, UNENCRYPTED }

/** Decides how a committed navigation affects the address bar security badge. */
internal sealed interface PageSecurityUpdate {
    /** The commit belongs to a different origin or the URL is unreadable; keep the badge as-is. */
    data object Keep : PageSecurityUpdate

    /** The origin matches but carries no badge; hide it. */
    data object Hide : PageSecurityUpdate

    data class Show(val security: PageSecurity) : PageSecurityUpdate
}

internal object BrowserPageSecurity {
    fun evaluate(currentUrl: String?, committedUrl: String, hasCertificate: Boolean): PageSecurityUpdate {
        if (currentUrl == null) return PageSecurityUpdate.Keep
        val current = runCatching { URI(currentUrl) }.getOrNull() ?: return PageSecurityUpdate.Keep
        val committed = runCatching { URI(committedUrl) }.getOrNull() ?: return PageSecurityUpdate.Keep
        if (current.scheme != committed.scheme || current.rawAuthority != committed.rawAuthority) {
            return PageSecurityUpdate.Keep
        }
        return when (current.scheme?.lowercase()) {
            "https" -> if (hasCertificate) PageSecurityUpdate.Show(PageSecurity.ENCRYPTED) else PageSecurityUpdate.Hide
            "http" -> PageSecurityUpdate.Show(PageSecurity.UNENCRYPTED)
            else -> PageSecurityUpdate.Hide
        }
    }
}
