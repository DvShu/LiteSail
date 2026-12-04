package com.joel.litesail.scan

import com.joel.litesail.browser.BrowserAddress

/** Resolves scanned QR content into what the result page should show and offer. */
internal data class QrScanResolution(val webAddress: String?, val displayText: String) {
    val isWebsite get() = webAddress != null

    companion object {
        fun resolve(content: String): QrScanResolution {
            val address = BrowserAddress.scannedWebUrl(content)
            return QrScanResolution(address, address ?: content)
        }
    }
}
