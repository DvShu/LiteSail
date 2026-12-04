package com.joel.litesail.main

import com.joel.litesail.main.MainNavigation.BackAction
import com.joel.litesail.main.MainNavigation.Background
import com.joel.litesail.main.MainNavigation.DownloadAction
import com.joel.litesail.main.MainNavigation.Page
import com.joel.litesail.main.MainNavigation.ShellVisibility
import com.joel.litesail.main.MainNavigation.Title
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MainNavigationTest {
    @Test
    fun settingsTakeDisplayPriorityOverTheIncognitoWindowManager() {
        val navigation = MainNavigation().apply { show(Page.BROWSER) }
        val windows = navigation.displayState(windowsShowing = true, incognito = true)
        assertEquals(ShellVisibility.INVISIBLE, windows.shellVisibility)
        assertEquals(Title.INCOGNITO_WINDOWS, windows.title)
        assertEquals(Background.WINDOWS, windows.background)
        assertTrue(windows.showBrowser)

        navigation.settingsOpen = true
        val settings = navigation.displayState(windowsShowing = true, incognito = true)
        assertTrue(settings.showSettings)
        assertEquals(ShellVisibility.GONE, settings.shellVisibility)
        assertEquals(Title.SETTINGS, settings.title)
        assertEquals(Background.SETTINGS, settings.background)
    }

    @Test
    fun displaysSearchAndQrContentOnTheirOwnPages() {
        val navigation = MainNavigation()
        val start = navigation.displayState(windowsShowing = false, incognito = false)
        assertTrue(start.showStart)
        assertTrue(start.showToolbar)
        assertEquals(ShellVisibility.VISIBLE, start.shellVisibility)

        navigation.show(Page.SEARCH, fromBrowserSearch = true)
        val search = navigation.displayState(windowsShowing = false, incognito = false)
        assertTrue(search.showSearch)
        assertTrue(navigation.hasBrowserPage)
        assertFalse(search.showBrowser)
        assertFalse(search.showToolbar)
        assertEquals(ShellVisibility.GONE, search.shellVisibility)

        navigation.show(Page.QR_RESULT)
        assertTrue(navigation.displayState(windowsShowing = false, incognito = false).showQrResult)
        navigation.settingsOpen = true
        val coveredQr = navigation.displayState(windowsShowing = false, incognito = false)
        assertTrue(coveredQr.keepQrContent)
        assertFalse(coveredQr.showQrResult)
    }

    @Test
    fun choosesTheCommittedPageOrDiscardsAnUncommittedDownloadAddress() {
        val navigation = MainNavigation().apply { show(Page.BROWSER) }
        assertNull(navigation.afterDownload(matchesCurrentAddress = false) { error("Unexpected WebView history read") })
        assertEquals(
            DownloadAction.RestorePage("https://example.org/"),
            navigation.afterDownload(matchesCurrentAddress = true) { "https://example.org/" }
        )
        assertEquals(
            DownloadAction.DiscardPage(showHome = true),
            navigation.afterDownload(matchesCurrentAddress = true) { null }
        )
        navigation.show(Page.SEARCH, fromBrowserSearch = true)
        assertEquals(
            DownloadAction.DiscardPage(showHome = false),
            navigation.afterDownload(matchesCurrentAddress = true) { null }
        )
    }

    @Test
    fun settingsAndWindowManagerTakePriorityOverPageBack() {
        val navigation = MainNavigation()
        navigation.show(Page.BROWSER)
        navigation.settingsOpen = true

        assertEquals(BackAction.CLOSE_SETTINGS, navigation.systemBack(true, false) { error("Unexpected WebView") })
        navigation.settingsOpen = false
        assertEquals(BackAction.CLOSE_WINDOWS, navigation.systemBack(true, false) { error("Unexpected WebView") })
        assertEquals(Page.BROWSER, navigation.page)
    }

    @Test
    fun toolbarAndSystemBackUseTheSameBrowserHistoryRule() {
        val navigation = MainNavigation()
        navigation.show(Page.BROWSER)

        assertEquals(BackAction.GO_BACK_IN_WEB_VIEW, navigation.systemBack(false, false) { true })
        assertEquals(BackAction.GO_BACK_IN_WEB_VIEW, navigation.browserBack(true))
        assertEquals(BackAction.SHOW_HOME, navigation.systemBack(false, false) { false })
        assertEquals(BackAction.SHOW_HOME, navigation.browserBack(false))
    }

    @Test
    fun searchReturnsToItsOriginAndClearsItWhenLeaving() {
        val navigation = MainNavigation()
        navigation.show(Page.SEARCH)
        assertEquals(BackAction.CLOSE_SEARCH, navigation.systemBack(false, false) { error("Unexpected WebView") })
        assertEquals(Page.START, navigation.searchReturnPage)
        assertFalse(navigation.hasBrowserPage)

        navigation.show(Page.SEARCH, fromBrowserSearch = true)
        assertEquals(Page.BROWSER, navigation.searchReturnPage)
        assertTrue(navigation.hasBrowserPage)
        navigation.settingsOpen = true
        navigation.show(navigation.page)
        assertEquals(Page.BROWSER, navigation.searchReturnPage)

        navigation.show(Page.START)
        navigation.show(Page.SEARCH)
        assertEquals(Page.START, navigation.searchReturnPage)
        assertFalse(navigation.hasBrowserPage)
    }

    @Test
    fun qrAndHomeBackRespectTheCurrentMode() {
        val navigation = MainNavigation()
        navigation.show(Page.QR_RESULT)
        assertEquals(BackAction.SHOW_HOME, navigation.systemBack(false, true) { error("Unexpected WebView") })

        navigation.show(Page.START)
        assertEquals(BackAction.EXIT_INCOGNITO, navigation.systemBack(false, true) { error("Unexpected WebView") })
        assertEquals(BackAction.CONFIRM_EXIT, navigation.systemBack(false, false) { error("Unexpected WebView") })
    }

    @Test
    fun exitConfirmationExpiresAndCanBeCleared() {
        val navigation = MainNavigation()
        assertFalse(navigation.confirmExit(100L))
        assertTrue(navigation.confirmExit(2_099L))
        assertFalse(navigation.confirmExit(2_100L))
        assertTrue(navigation.clearExitConfirmation())
        assertFalse(navigation.clearExitConfirmation())
        assertFalse(navigation.confirmExit(2_200L))
    }

    @Test
    fun restoresBrowserSearchOnlyWhenItsWebViewCanBeRestored() {
        val search = MainNavigation.restorePage("SEARCH", false, null, true)
        assertTrue(search.needsWebView)
        assertEquals(search, search.afterWebViewRestore(true))
        assertEquals(MainNavigation.RestoredPage(Page.SEARCH, false), search.afterWebViewRestore(false))

        val legacy = MainNavigation.restorePage(null, true, null, false)
        assertEquals(Page.BROWSER, legacy.page)
        assertEquals(MainNavigation.RestoredPage(Page.START, false), legacy.afterWebViewRestore(false))
    }

    @Test
    fun configRecreationKeepsIncognitoSearchDraftSelectionAndOrigin() {
        val navigation = MainNavigation().apply { show(Page.SEARCH, fromBrowserSearch = true) }
        val draft = MainNavigation.SearchDraft("地址草稿", selectionStart = 3, selectionEnd = 1)
        val retained = navigation.retainIncognitoUi(draft, qrContent = null, windowsShowing = false)
        val restored = MainNavigation.restorePage("START", false, retained.page, false)

        assertEquals(MainNavigation.RestoredPage(Page.SEARCH, true), restored.afterWebViewRestore(true))
        assertEquals(MainNavigation.RestoredPage(Page.SEARCH, false), restored.afterWebViewRestore(false))
        assertEquals(draft, retained.draft)
        assertFalse(retained.windowsShowing)
        assertNull(retained.qrContent)
    }

    @Test
    fun incognitoQrResultSurvivesRecreationOnlyWhileTheSessionIsRetained() {
        val navigation = MainNavigation().apply { show(Page.QR_RESULT) }
        val retained = navigation.retainIncognitoUi(null, qrContent = "扫码内容", windowsShowing = true)
        assertEquals(Page.QR_RESULT, MainNavigation.restorePage("BROWSER", false, retained.page, false).page)
        assertEquals("扫码内容", retained.qrContent)
        assertNull(retained.draft)
        assertTrue(retained.windowsShowing)
        assertEquals(Page.BROWSER, MainNavigation.restorePage("BROWSER", false, null, false).page)
        assertEquals(
            MainNavigation.RestoredPage(Page.QR_RESULT, false),
            MainNavigation.restorePage("QR_RESULT", true, null, false).afterWebViewRestore(false)
        )
    }
}
