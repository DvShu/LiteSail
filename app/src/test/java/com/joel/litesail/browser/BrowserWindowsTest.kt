package com.joel.litesail.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserWindowsTest {
    @Test
    fun checkpointOnlySuppliesHistoryForItsSavedAddress() {
        val firstUrl = "https://example.org/first"
        val latestUrl = "https://example.org/latest"
        val oldCheckpoint = BrowserWindows.HistoryCheckpoint(firstUrl, "saved history")

        assertNull(oldCheckpoint.forAddress(latestUrl))
        assertEquals("saved history", oldCheckpoint.forAddress(firstUrl))
    }

    @Test
    fun remembersTheLoadedPageAndCapturesPreviewsOnlyWhenAllowed() {
        val url = "https://example.org/"
        val window = BrowserWindows().selected
        val page = BrowserPageState().apply { updateAddress(url) }
        val memory = window.rememberPage(
            page, hasBrowserPage = true, loadedPage = BrowserWindows.LoadedPage(url) { "Page title" }, saveHistory = true
        )
        assertFalse(window.home)
        assertEquals(url, window.url)
        assertEquals("Page title", window.title)
        assertTrue(memory.rememberVisuals)
        assertTrue(memory.saveHistory)
        assertEquals(url, memory.historyUrl)
        assertTrue(memory.shouldCapturePreview(requested = true, incognito = false) { false })
        assertFalse(memory.shouldCapturePreview(requested = true, incognito = false) { true })
        assertFalse(memory.shouldCapturePreview(requested = true, incognito = true) { error("Incognito does not capture previews") })
        assertFalse(memory.shouldCapturePreview(requested = false, incognito = false) { error("No preview was requested") })
    }

    @Test
    fun keepsTheSavedTitleWhenTheLivePageIsMissingStaleOrFailed() {
        val url = "https://example.org/"
        val window = BrowserWindows().selected
        val page = BrowserPageState().apply { updateAddress(url) }
        window.rememberAddress(url, "Saved title")
        val stale = window.rememberPage(
            page, hasBrowserPage = true,
            loadedPage = BrowserWindows.LoadedPage("https://example.org/other") { error("Stale title") }, saveHistory = true
        )
        assertEquals("Saved title", window.title)
        assertFalse(stale.rememberVisuals)

        page.markLoadError(url)
        val failed = window.rememberPage(
            page, hasBrowserPage = true,
            loadedPage = BrowserWindows.LoadedPage(url) { error("Failed page title") }, saveHistory = true
        )
        assertEquals("Saved title", window.title)
        assertFalse(failed.rememberVisuals)
        assertTrue(failed.saveHistory)
        assertNull(failed.historyUrl)

        val withoutWebView = window.rememberPage(page, hasBrowserPage = false, loadedPage = null, saveHistory = true)
        assertTrue(window.home)
        assertEquals("Saved title", window.title)
        assertFalse(withoutWebView.rememberVisuals)
        assertFalse(withoutWebView.saveHistory)
    }

    @Test
    fun switchingBackToALongAddressWithoutACheckpointKeepsItsReloadUrl() {
        val url = "https://example.org/" + "x".repeat(9_000)
        val windows = BrowserWindows()
        val window = windows.selected
        val page = BrowserPageState().apply { updateAddress(url) }
        val memory = window.rememberPage(
            page, hasBrowserPage = true, loadedPage = BrowserWindows.LoadedPage(url) { "Page title" }, saveHistory = false
        )
        assertTrue(windows.add())
        assertTrue(windows.select(0))
        assertFalse(windows.selected.home)
        assertNull(windows.selected.history)
        assertEquals(url, windows.selected.url)
        assertNull(windows.selected.savedUrl)
        assertFalse(memory.rememberVisuals)
        assertFalse(memory.saveHistory)
    }

    @Test
    fun capsWindowCountAndKeepsSelectionWhenFull() {
        val windows = BrowserWindows()
        repeat(BrowserWindows.LIMIT - 1) { assertTrue(windows.add()) }
        val last = windows.selected

        assertFalse(windows.add())
        assertEquals(BrowserWindows.LIMIT, windows.items.size)
        assertSame(last, windows.selected)
    }

    @Test
    fun closingOtherWindowsKeepsTheSameActiveWindow() {
        val windows = BrowserWindows()
        repeat(2) { windows.add() }
        val selected = windows.selected

        assertFalse(windows.close(0))
        assertEquals(1, windows.selectedIndex)
        assertSame(selected, windows.selected)
    }

    @Test
    fun closingActiveWindowSelectsNeighborAndClosingLastReturnsHome() {
        val windows = BrowserWindows()
        val first = windows.selected
        windows.add()
        windows.add()
        val third = windows.selected
        assertTrue(windows.select(1))

        assertTrue(windows.close(1))
        assertSame(third, windows.selected)
        assertTrue(windows.close(1))
        assertSame(first, windows.selected)
        assertTrue(windows.close(0))
        assertEquals(1, windows.items.size)
        assertNotSame(first, windows.selected)
        assertTrue(windows.selected.home)
    }

    @Test
    fun retainsSmallAddressesAndBoundsLargeMetadata() {
        val window = BrowserWindows().selected
        window.rememberAddress("https://example.org/", "x".repeat(1_000))
        assertEquals("https://example.org/", window.savedUrl)
        assertEquals(256, window.title?.length)

        window.rememberAddress("https://example.org/" + "x".repeat(9_000), null)
        assertNull(window.savedUrl)
    }

    @Test
    fun closingAllWindowsClearsAddressDataAndLeavesOneHomeWindow() {
        val windows = BrowserWindows()
        windows.selected.rememberAddress("https://example.org/first", "First")
        assertTrue(windows.add())
        windows.selected.rememberAddress("https://example.org/second", "Second")
        val closed = windows.items.toList()

        windows.closeAll()

        assertEquals(1, windows.items.size)
        assertEquals(0, windows.selectedIndex)
        assertTrue(windows.selected.home)
        assertNull(windows.selected.url)
        closed.forEach {
            assertNull(it.url)
            assertNull(it.title)
        }
    }

    @Test
    fun repeatedWindowOperationsKeepCountBoundedAndClearClosedRecords() {
        val windows = BrowserWindows()
        repeat(1_000) {
            repeat(BrowserWindows.LIMIT - 1) { index ->
                assertTrue(windows.add())
                windows.selected.rememberAddress("https://example.org/$index", "Window $index")
            }
            assertFalse(windows.add())
            assertTrue(windows.select(0))
            assertTrue(windows.select(BrowserWindows.LIMIT - 1))

            while (windows.items.size > 1) {
                val closing = windows.selected
                assertTrue(windows.close(windows.selectedIndex))
                assertNull(closing.url)
                assertNull(closing.title)
            }
            assertEquals(1, windows.items.size)
            assertTrue(windows.selected.home)
        }
    }
}
