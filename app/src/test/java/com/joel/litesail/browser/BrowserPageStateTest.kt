package com.joel.litesail.browser

import com.joel.litesail.browser.BrowserPageState.VisitChange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserPageStateTest {
    private val url = "https://example.org/"
    private val otherUrl = "https://example.org/elsewhere"

    @Test
    fun keepsTheFailedAddressWhenWebViewReportsACompletedLoad() {
        val page = BrowserPageState()
        assertFalse(page.matchesCurrentAddress(null))
        assertTrue(page.updateAddress(url))
        assertFalse(page.updateAddress(url))
        assertTrue(page.matchesCurrentAddress(url))

        page.markLoadError(url)
        assertEquals(url, page.finishedAddress(otherUrl, otherUrl))
        assertFalse(page.matchesCurrentAddress(url))
        page.pageStarted()
        assertEquals(otherUrl, page.finishedAddress(null, otherUrl))
        assertTrue(page.matchesCurrentAddress(url))
    }

    @Test
    fun recordsOncePerLoadAndUpdatesTheOriginalVisitTitle() {
        val page = BrowserPageState()
        assertFalse(page.shouldRecordSameDocumentVisit(isReload = false))
        val original = BrowserVisit(url, url, 10L)
        assertEquals(VisitChange.Recorded(original), page.recordVisit(url, url, "  ", 10L, recordingAllowed = true))
        assertNull(page.recordVisit(url, url, null, 11L, recordingAllowed = true))
        val updated = original.copy(title = "Page title")
        assertEquals(
            VisitChange.TitleChanged(updated),
            page.recordVisit(url, url, " \u0000Page title\n", 12L, recordingAllowed = true)
        )
        assertNull(page.updateVisitTitle(url, " \u0000\n\t "))
        assertEquals(updated, page.recordedVisitFor(url))
        assertNull(page.updateVisitTitle(otherUrl, "Stale event"))
        assertTrue(page.shouldRecordSameDocumentVisit(isReload = false))
        assertFalse(page.shouldRecordSameDocumentVisit(isReload = true))

        val sameDocument = BrowserVisit(otherUrl, "New address", 13L)
        assertEquals(
            VisitChange.Recorded(sameDocument),
            page.recordVisit(otherUrl, otherUrl, "New address", 13L, recordingAllowed = true)
        )
        page.pageStarted()
        assertNull(page.recordedVisitFor(otherUrl))
        assertFalse(page.shouldRecordSameDocumentVisit(isReload = false))
    }

    @Test
    fun skipsHistoryWhenRecordingIsDisabledOrTheLoadIsInvalid() {
        val page = BrowserPageState()
        assertNull(page.recordVisit(url, url, "Private page", 10L, recordingAllowed = false))
        assertNull(page.recordVisit(url, otherUrl, "Stale page", 10L, recordingAllowed = true))
        assertNull(page.recordVisit("about:blank", "about:blank", null, 10L, recordingAllowed = true))
        page.updateAddress(url)
        page.markLoadError(url)
        assertNull(page.recordVisit(url, url, "Load error", 10L, recordingAllowed = true))
        page.reset()
        assertNull(page.url)
        assertNull(page.failedUrl)
        assertNull(page.recordedVisitFor(url))
    }
}
