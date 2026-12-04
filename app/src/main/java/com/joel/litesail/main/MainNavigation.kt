package com.joel.litesail.main

internal class MainNavigation {
    enum class Page { START, SEARCH, BROWSER, QR_RESULT }

    enum class BackAction {
        CLOSE_SETTINGS, CLOSE_WINDOWS, CLOSE_SEARCH, EXIT_INCOGNITO, CONFIRM_EXIT, GO_BACK_IN_WEB_VIEW, SHOW_HOME
    }

    enum class ShellVisibility { VISIBLE, INVISIBLE, GONE }
    enum class Title { APP, WEB_PAGE, SETTINGS, WINDOWS, INCOGNITO_WINDOWS, INCOGNITO }
    enum class Background { DEFAULT, START, BROWSER, SETTINGS, WINDOWS }

    class DisplayState(page: Page, val showSettings: Boolean, windowsShowing: Boolean, incognito: Boolean) {
        val showStart = page == Page.START
        val showBrowser = page == Page.BROWSER
        val showToolbar = showStart || showBrowser
        val keepQrContent = page == Page.QR_RESULT
        val showSearch = !showSettings && page == Page.SEARCH
        val showQrResult = !showSettings && keepQrContent
        val shellVisibility = when {
            showSettings || !showToolbar -> ShellVisibility.GONE
            windowsShowing -> ShellVisibility.INVISIBLE
            else -> ShellVisibility.VISIBLE
        }
        val title = when {
            showSettings -> Title.SETTINGS
            windowsShowing && incognito -> Title.INCOGNITO_WINDOWS
            windowsShowing -> Title.WINDOWS
            incognito -> Title.INCOGNITO
            showBrowser -> Title.WEB_PAGE
            else -> Title.APP
        }
        val background = when {
            showSettings -> Background.SETTINGS
            windowsShowing -> Background.WINDOWS
            showStart -> Background.START
            showBrowser -> Background.BROWSER
            else -> Background.DEFAULT
        }
    }

    sealed interface DownloadAction {
        data class RestorePage(val url: String) : DownloadAction
        data class DiscardPage(val showHome: Boolean) : DownloadAction
    }

    var page = Page.START
        private set
    var searchFromBrowser = false
        private set
    var settingsOpen = false
    private var exitConfirmationDeadline = 0L

    val searchReturnPage get() = if (searchFromBrowser) Page.BROWSER else Page.START
    val hasBrowserPage get() = page == Page.BROWSER || (page == Page.SEARCH && searchFromBrowser)

    fun show(page: Page, fromBrowserSearch: Boolean = searchFromBrowser) {
        this.page = page
        searchFromBrowser = page == Page.SEARCH && fromBrowserSearch
    }

    fun displayState(windowsShowing: Boolean, incognito: Boolean): DisplayState =
        DisplayState(page, settingsOpen, windowsShowing, incognito)

    fun afterDownload(matchesCurrentAddress: Boolean, committedUrl: () -> String?): DownloadAction? {
        if (!matchesCurrentAddress) return null
        val url = committedUrl()
        return if (url != null) DownloadAction.RestorePage(url)
        else DownloadAction.DiscardPage(showHome = page == Page.BROWSER)
    }

    fun clearSearchOrigin() {
        searchFromBrowser = false
    }

    fun systemBack(windowsShowing: Boolean, incognito: Boolean, canGoBack: () -> Boolean): BackAction = when {
        settingsOpen -> BackAction.CLOSE_SETTINGS
        windowsShowing -> BackAction.CLOSE_WINDOWS
        page == Page.SEARCH -> BackAction.CLOSE_SEARCH
        page == Page.START && incognito -> BackAction.EXIT_INCOGNITO
        page == Page.START -> BackAction.CONFIRM_EXIT
        page == Page.QR_RESULT -> BackAction.SHOW_HOME
        else -> browserBack(canGoBack())
    }

    fun browserBack(canGoBack: Boolean): BackAction =
        if (canGoBack) BackAction.GO_BACK_IN_WEB_VIEW else BackAction.SHOW_HOME

    fun confirmExit(now: Long): Boolean {
        if (now < exitConfirmationDeadline) return true
        exitConfirmationDeadline = now + EXIT_CONFIRMATION_MS
        return false
    }

    fun clearExitConfirmation(): Boolean {
        if (exitConfirmationDeadline == 0L) return false
        exitConfirmationDeadline = 0L
        return true
    }

    data class RestoredPage(val page: Page, val searchFromBrowser: Boolean) {
        val needsWebView get() = page == Page.BROWSER || searchFromBrowser

        fun afterWebViewRestore(restored: Boolean): RestoredPage {
            if (restored || !needsWebView) return this
            return if (page == Page.BROWSER) RestoredPage(Page.START, false)
            else RestoredPage(Page.SEARCH, false)
        }
    }

    data class SearchDraft(val text: String, val selectionStart: Int, val selectionEnd: Int)

    data class IncognitoUiState(
        val page: RestoredPage,
        val draft: SearchDraft?,
        val qrContent: String?,
        val windowsShowing: Boolean
    )

    fun retainIncognitoUi(draft: SearchDraft?, qrContent: String?, windowsShowing: Boolean) = IncognitoUiState(
        RestoredPage(page, searchFromBrowser),
        draft.takeIf { page == Page.SEARCH },
        qrContent.takeIf { page == Page.QR_RESULT },
        windowsShowing
    )

    companion object {
        const val EXIT_CONFIRMATION_MS = 2_000L

        fun restorePage(
            savedName: String?,
            legacyBrowserVisible: Boolean,
            retainedPage: RestoredPage?,
            searchFromBrowser: Boolean
        ): RestoredPage {
            retainedPage?.let { return it }
            val page = Page.entries.firstOrNull { it.name == savedName }
                ?: if (legacyBrowserVisible) Page.BROWSER else Page.START
            return RestoredPage(page, page == Page.SEARCH && searchFromBrowser)
        }
    }
}
