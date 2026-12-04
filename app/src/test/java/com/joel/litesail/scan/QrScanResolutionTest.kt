package com.joel.litesail.scan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QrScanResolutionTest {
    @Test
    fun webContentResolvesToAddress() {
        val resolution = QrScanResolution.resolve("https://example.org/docs")
        assertTrue(resolution.isWebsite)
        assertEquals("https://example.org/docs", resolution.webAddress)
        assertEquals("https://example.org/docs", resolution.displayText)
    }

    @Test
    fun bareHostResolvesToAddress() {
        val resolution = QrScanResolution.resolve("example.org")
        assertTrue(resolution.isWebsite)
        assertEquals("https://example.org", resolution.webAddress)
    }

    @Test
    fun plainTextFallsBackToItself() {
        val resolution = QrScanResolution.resolve("你好 LiteSail")
        assertFalse(resolution.isWebsite)
        assertEquals(null, resolution.webAddress)
        assertEquals("你好 LiteSail", resolution.displayText)
    }

    @Test
    fun otherSchemesAreNotAddresses() {
        val resolution = QrScanResolution.resolve("javascript:alert(1)")
        assertFalse(resolution.isWebsite)
        assertEquals("javascript:alert(1)", resolution.displayText)
    }
}
