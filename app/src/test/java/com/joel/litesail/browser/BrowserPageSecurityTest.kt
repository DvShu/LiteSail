package com.joel.litesail.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class BrowserPageSecurityTest {
    @Test
    fun httpsWithCertificateShowsEncrypted() {
        assertEquals(
            PageSecurityUpdate.Show(PageSecurity.ENCRYPTED),
            BrowserPageSecurity.evaluate("https://example.org/a", "https://example.org/b", hasCertificate = true)
        )
    }

    @Test
    fun httpsWithoutCertificateHidesBadge() {
        assertEquals(
            PageSecurityUpdate.Hide,
            BrowserPageSecurity.evaluate("https://example.org/", "https://example.org/", hasCertificate = false)
        )
    }

    @Test
    fun httpShowsUnencrypted() {
        assertEquals(
            PageSecurityUpdate.Show(PageSecurity.UNENCRYPTED),
            BrowserPageSecurity.evaluate("http://example.org/", "http://example.org/", hasCertificate = false)
        )
    }

    @Test
    fun differentOriginKeepsBadge() {
        assertEquals(
            PageSecurityUpdate.Keep,
            BrowserPageSecurity.evaluate("https://example.org/", "https://other.org/", hasCertificate = true)
        )
        assertEquals(
            PageSecurityUpdate.Keep,
            BrowserPageSecurity.evaluate("https://example.org/", "http://example.org/", hasCertificate = true)
        )
    }

    @Test
    fun missingOrUnreadableUrlKeepsBadge() {
        assertEquals(PageSecurityUpdate.Keep, BrowserPageSecurity.evaluate(null, "https://example.org/", true))
        assertEquals(PageSecurityUpdate.Keep, BrowserPageSecurity.evaluate("not a url", "https://example.org/", true))
    }

    @Test
    fun nonWebSchemeHidesBadge() {
        assertEquals(
            PageSecurityUpdate.Hide,
            BrowserPageSecurity.evaluate("about:blank", "about:blank", hasCertificate = true)
        )
    }
}
