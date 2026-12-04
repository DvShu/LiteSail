package com.joel.litesail.main

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.text.Selection
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager.LayoutParams.FLAG_SECURE
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.CookieManager
import android.webkit.WebChromeClient.CustomViewCallback
import android.webkit.WebView
import android.widget.Button
import android.widget.ImageView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.viewbinding.ViewBinding
import com.joel.litesail.R
import com.joel.litesail.browser.BookmarkEditorDialog
import com.joel.litesail.browser.BrowserAddress
import com.joel.litesail.browser.BrowserBlobDownloads
import com.joel.litesail.browser.BrowserBookmark
import com.joel.litesail.browser.BrowserBookmarks
import com.joel.litesail.browser.BrowserData
import com.joel.litesail.browser.BrowserDownloads
import com.joel.litesail.browser.BrowserFileChooser
import com.joel.litesail.browser.BrowserHistory
import com.joel.litesail.browser.BrowserLibraryActivity
import com.joel.litesail.browser.BrowserMenuDialog
import com.joel.litesail.browser.BrowserMenuDialog.Action as BrowserMenuAction
import com.joel.litesail.browser.BrowserPageState
import com.joel.litesail.browser.BrowserPageState.VisitChange
import com.joel.litesail.browser.BrowserPageSecurity
import com.joel.litesail.browser.BrowserRequestFilter
import com.joel.litesail.browser.PageSecurity
import com.joel.litesail.browser.PageSecurityUpdate
import com.joel.litesail.browser.BrowserVideoFullscreen
import com.joel.litesail.browser.BrowserWebViewCallbacks
import com.joel.litesail.browser.BrowserWebViewSession
import com.joel.litesail.browser.BrowserWindowManager
import com.joel.litesail.browser.BrowserWindows
import com.joel.litesail.browser.DownloadsActivity
import com.joel.litesail.browser.Eruda
import com.joel.litesail.browser.IncognitoProfile
import com.joel.litesail.browser.WebPageQrCodeShare
import com.joel.litesail.databinding.ActivityMainBinding
import com.joel.litesail.databinding.ViewBrowserBinding
import com.joel.litesail.databinding.ViewBrowserNavigationBinding
import com.joel.litesail.databinding.ViewBrowserToolbarBinding
import com.joel.litesail.databinding.ViewBrowserWindowsBinding
import com.joel.litesail.databinding.ViewQrResultBinding
import com.joel.litesail.databinding.ViewSearchPageBinding
import com.joel.litesail.databinding.ViewSettingsBinding
import com.joel.litesail.databinding.ViewStartPageBinding
import com.joel.litesail.main.MainNavigation.BackAction
import com.joel.litesail.main.MainNavigation.Background
import com.joel.litesail.main.MainNavigation.DownloadAction
import com.joel.litesail.main.MainNavigation.Page
import com.joel.litesail.main.MainNavigation.ShellVisibility
import com.joel.litesail.main.MainNavigation.Title
import com.joel.litesail.scan.QrScanResolution
import com.joel.litesail.scan.ui.QrScanActivity
import com.joel.litesail.search.SearchAddressEditor
import com.joel.litesail.search.SearchHistory
import com.joel.litesail.search.SearchHistoryAdapter
import com.joel.litesail.ui.AppearanceActivity
import com.joel.litesail.ui.BottomSheetDialog
import com.joel.litesail.ui.BottomSheetHost
import com.joel.litesail.ui.FontSettingsActivity
import com.joel.litesail.ui.SettingsPage
import com.joel.litesail.ui.ThemeSettingsActivity
import com.joel.litesail.ui.applyWindowInsets
import com.joel.litesail.ui.hideKeyboard
import com.joel.litesail.update.AppUpdates
import com.joel.litesail.weather.HomeWeather
import java.text.NumberFormat

private const val ACTIVE_PAGE = "active_page"
private const val BROWSER_URL = "browser_url"
private const val SEARCH_FROM_BROWSER = "search_from_browser"
private const val START_PAGE_VISIBLE = "start_page_visible"
private const val BROWSER_WINDOWS_STATE = "browser_windows"
private const val WINDOW_MANAGER_VISIBLE = "window_manager_visible"
private const val SETTINGS_VISIBLE = "settings_visible"
private const val MAX_WINDOW_PREVIEW_SIDE = 320
private const val QR_CONTENT = "qr_content"
private const val WEB_DEBUG_ENABLED = "web_debug_enabled"
private const val AD_BLOCK_ENABLED = "ad_block_enabled"
private const val VIDEO_LANDSCAPE_ENABLED = "video_landscape_enabled"
private const val EXIT_HINT_FADE_MS = 150L

class MainActivity : AppearanceActivity() {
    private class IncognitoSession {
        val windows = BrowserWindows()
        var retainedUi: MainNavigation.IncognitoUiState? = null
        private val profiles = mutableMapOf<BrowserWindows.Window, IncognitoProfile>()

        fun attach(view: WebView): Boolean {
            val profile = profiles.getOrPut(windows.selected) {
                IncognitoProfile.create(view.context) ?: return false
            }
            return profile.attach(view)
        }

        fun clearProfile(window: BrowserWindows.Window) {
            profiles.remove(window)?.clear()
        }

        fun downloadCookies(): CookieManager? = profiles[windows.selected]?.downloadCookies()

        fun clearProfiles() {
            profiles.values.forEach(IncognitoProfile::clear)
            profiles.clear()
        }
    }

    private class RetainedIncognitoSession : ViewModel() {
        var session: IncognitoSession? = null

        override fun onCleared() {
            session?.clearProfiles()
            session = null
        }
    }

    private enum class ConnectionStatus(val icon: Int, val description: Int) {
        ENCRYPTED(R.drawable.ic_connection_encrypted, R.string.browser_connection_encrypted),
        UNENCRYPTED(R.drawable.ic_connection_unencrypted, R.string.browser_connection_unencrypted)
    }

    private lateinit var layout: ActivityMainBinding
    private val browserView: Lazy<ViewBrowserBinding> = lazy(LazyThreadSafetyMode.NONE) {
        ViewBrowserBinding.bind(layout.browserStub.inflate()).also(::bindBrowserControls)
    }
    private val binding by browserView
    private val startView = lazy(LazyThreadSafetyMode.NONE) {
        ViewStartPageBinding.bind(layout.startPageStub.inflate()).also(::bindStartControls)
    }
    private val searchView = lazy(LazyThreadSafetyMode.NONE) {
        ViewSearchPageBinding.bind(layout.searchPageStub.inflate()).also { search ->
            search.root.applyWindowInsets(includeIme = true)
            bindSearchControls(search)
            updateSearchIncognitoAppearance(search)
            search.currentPageIcon.setPageIcon(siteIcon)
        }
    }
    private val searchPage by searchView
    private val qrResultView = lazy(LazyThreadSafetyMode.NONE) {
        ViewQrResultBinding.bind(layout.qrResultStub.inflate()).also { result ->
            result.root.applyWindowInsets()
            result.closeQrResult.setOnClickListener { showStartPage() }
        }
    }
    private val qrResultPage by qrResultView
    private val settingsView = lazy(LazyThreadSafetyMode.NONE) {
        val settings = ViewSettingsBinding.bind(layout.settingsStub.inflate())
        settings.root.applyWindowInsets()
        settings.root.accessibilityPaneTitle = getString(R.string.browser_menu_settings)
        SettingsPage(
            this,
            settings,
            onBack = ::closeSettings,
            onAppearanceChanged = ::recreateForAppearance,
            onOpenFontSettings = { startActivity(Intent(this, FontSettingsActivity::class.java)) },
            onOpenThemeSettings = { startActivity(Intent(this, ThemeSettingsActivity::class.java)) },
            onCheckUpdate = updates::checkManually,
            onClearData = ::clearBrowsingData,
            onRestoreDefaults = ::restoreDefaults,
            onOpenProject = {
                if (!BrowserData.isClearing) {
                    closeSettings()
                    open("https://github.com/DvShu/LiteSail")
                }
            }
        )
    }
    private val navigation = MainNavigation()
    private val settingsOpen get() = navigation.settingsOpen
    private val toolbarView = lazy(LazyThreadSafetyMode.NONE) {
        ViewBrowserToolbarBinding.bind(layout.browserToolbarStub.inflate()).also(::bindToolbarControls)
    }
    private val toolbar by toolbarView
    private val navigationView = lazy(LazyThreadSafetyMode.NONE) {
        ViewBrowserNavigationBinding.bind(toolbar.browserNavigationStub.inflate()).also { navigation ->
            navigation.back.setOnClickListener { goBackFromBrowserPage() }
            navigation.forward.setOnClickListener { webView?.takeIf(WebView::canGoForward)?.goForward() }
            navigation.home.setOnClickListener { showStartPage() }
        }
    }
    private val windowsView = lazy(LazyThreadSafetyMode.NONE) {
        val windows = ViewBrowserWindowsBinding.bind(layout.windowManagerStub.inflate())
        windows.root.applyWindowInsets()
        BrowserWindowManager(
            windows,
            onBack = ::hideWindows,
            onSelect = ::selectWindow,
            onClose = ::closeWindow,
            onAdd = ::addWindow,
            onCloseAll = ::confirmCloseAllWindows,
            onModeChange = { incognito -> if (incognito != isIncognito) toggleIncognito() }
        )
    }
    private val isWindowManagerShowing get() = windowsView.ifInitialized()?.isShowing == true
    private val exitHint by lazy(LazyThreadSafetyMode.NONE) { layout.exitHintStub.inflate() }
    private val searchHistory by lazy(LazyThreadSafetyMode.NONE) { SearchHistory(this) }
    private val historyAdapter by lazy(LazyThreadSafetyMode.NONE) {
        SearchHistoryAdapter(
            this,
            onOpen = ::submitQuery,
            onDelete = { entry ->
                searchHistory.remove(entry)
                refreshSearchHistory()
            }
        )
    }
    private val activePage get() = navigation.page
    private var weather: HomeWeather? = null
    private var resumed = false
    private val regularWindows = BrowserWindows()
    private var incognitoSession: IncognitoSession? = null
    private val retainedIncognito by lazy(LazyThreadSafetyMode.NONE) {
        ViewModelProvider(this, viewModelFactory { initializer { RetainedIncognitoSession() } })
            .get(RetainedIncognitoSession::class.java)
    }
    private val isIncognito get() = incognitoSession != null
    private val windows get() = incognitoSession?.windows ?: regularWindows
    private val downloads = BrowserDownloads(this)
    private val updates = AppUpdates(this, downloads)
    private val pageQrShare = WebPageQrCodeShare(this)
    private val blobDownloads by lazy { BrowserBlobDownloads(this) }
    private val fileChooser = BrowserFileChooser(this)
    private val qrScanner = registerPageResult(QrScanActivity.RESULT_CONTENT, onResult = ::handleScanResult)
    private val incognitoQrScanner = registerPageResult(
        QrScanActivity.RESULT_CONTENT,
        fromIncognito = true,
        onResult = ::handleScanResult
    )
    private val library = registerPageResult(BrowserLibraryActivity.SELECTED_URL, onResult = ::handleLibraryResult)
    private val incognitoLibrary = registerPageResult(
        BrowserLibraryActivity.SELECTED_URL,
        fromIncognito = true,
        onResult = ::handleLibraryResult
    )
    private val locationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        updateHomeWeather()
    }
    private val videoFullscreen = BrowserVideoFullscreen(this) { layout.root }
    private val bookmarks by lazy { BrowserBookmarks(this) }
    private val closeWindowsSheet = BottomSheetHost()
    private val bookmarkEditorSheet = BottomSheetHost()
    private val pageState = BrowserPageState()
    private val webSession = BrowserWebViewSession(
        activity = this,
        container = { binding.webContent },
        configureCallbacks = ::configureWebViewCallbacks,
        onRelease = {
            videoFullscreen.exit()
            fileChooser.cancel()
            blobDownloads.cancel()
            pageState.clearRecordedVisit()
        }
    )
    private val webView: WebView? get() = webSession.current
    private var siteIcon: Bitmap? = null
    private var connectionStatus: ConnectionStatus? = null
    private val searchFromBrowser get() = navigation.searchFromBrowser
    private var scannedContent: String? = null
    private var menuDialog: BrowserMenuDialog? = null
    private val clearSearchHistorySheet = BottomSheetHost()
    private val incognitoDownloadSheet = BottomSheetHost()
    private val hideExitHint = Runnable { clearExitConfirmation() }
    private val browserPreferences by lazy { getSharedPreferences("browser_settings", MODE_PRIVATE) }
    private val requestFilter by lazy {
        BrowserRequestFilter(browserPreferences.getBoolean(AD_BLOCK_ENABLED, true))
    }
    private val webDebugEnabled get() = browserPreferences.getBoolean(WEB_DEBUG_ENABLED, false)
    private val videoLandscapeEnabled get() = browserPreferences.getBoolean(VIDEO_LANDSCAPE_ENABLED, true)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        incognitoSession = retainedIncognito.session
        retainedIncognito.session = null
        val retainedUi = incognitoSession?.retainedUi
        incognitoSession?.retainedUi = null
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = handleSystemBack()
        })
        navigation.settingsOpen = savedInstanceState?.getBoolean(SETTINGS_VISIBLE) == true
        layout = ActivityMainBinding.inflate(layoutInflater)
        updateIncognitoAppearance()
        layout.browserShell.applyWindowInsets(includeIme = true)
        setContentView(layout.root)
        val windowState = savedInstanceState?.getBundle(BROWSER_WINDOWS_STATE)
        val savedBrowserUrl = savedInstanceState?.getString(BROWSER_URL)
        if (windowState != null) {
            regularWindows.restore(windowState)
        } else {
            regularWindows.selected.rememberAddress(savedBrowserUrl, null)
        }
        val legacyBrowserVisible = savedInstanceState?.getBoolean(START_PAGE_VISIBLE, savedBrowserUrl == null) == false
        val savedPage = MainNavigation.restorePage(
            savedName = savedInstanceState?.getString(ACTIVE_PAGE),
            legacyBrowserVisible = legacyBrowserVisible,
            retainedPage = retainedUi?.page,
            searchFromBrowser = savedInstanceState?.getBoolean(SEARCH_FROM_BROWSER) == true
        )
        val legacyState = savedInstanceState.takeIf { windowState == null }
        val restored = savedPage.needsWebView && restoreWindowContent(legacyState)
        val initialPage = savedPage.afterWebViewRestore(restored)
        when (initialPage.page) {
            Page.SEARCH -> {
                showSearchPage(fromBrowser = initialPage.searchFromBrowser)
                retainedUi?.draft?.let { draft ->
                    val query = searchPage.query
                    query.setText(draft.text)
                    if (draft.selectionStart >= 0 && draft.selectionEnd >= 0) {
                        query.setSelection(
                            draft.selectionStart.coerceAtMost(query.length()),
                            draft.selectionEnd.coerceAtMost(query.length())
                        )
                    }
                }
            }
            Page.QR_RESULT -> {
                val content = if (retainedUi != null) retainedUi.qrContent else savedInstanceState?.getString(QR_CONTENT)
                content?.let(::showQrResult) ?: showStartPage()
            }
            else -> showPage(initialPage.page)
        }
        if (retainedUi?.windowsShowing ?: (savedInstanceState?.getBoolean(WINDOW_MANAGER_VISIBLE) == true)) showWindows()
        updates.checkAfterFirstFrame(layout.root, automatic = !settingsOpen)
    }

    private fun <T> Lazy<T>.ifInitialized(): T? = if (isInitialized()) value else null

    private fun Lazy<ViewBinding>.showWhen(visible: Boolean) {
        if (visible) value.root.visibility = View.VISIBLE else ifInitialized()?.root?.visibility = View.GONE
    }

    private fun obtainWebView(): WebView? = webSession.obtain(
        darkMode = isDarkMode,
        attachIncognitoProfile = incognitoSession?.let { it::attach },
        debugEnabled = webDebugEnabled
    )

    private fun configureWebViewCallbacks(view: WebView) {
        BrowserWebViewCallbacks(
            filter = requestFilter,
            isCurrent = { it === webView },
            isIncognito = { isIncognito },
            events = webViewEvents
        ).attach(view, blobDownloads, fileChooser)
    }

    private val webViewEvents = object : BrowserWebViewCallbacks.Events {
        override fun onDownload(
            view: WebView, url: String?, userAgent: String?, disposition: String?, mimeType: String?
        ) = startWebDownload(view, url, userAgent, disposition, mimeType)

        override fun onPageStarted(url: String) {
            fileChooser.cancel()
            blobDownloads.cancel()
            pageState.pageStarted()
            setSiteIcon(null)
            setConnectionStatus(null)
            binding.pageError.visibility = View.GONE
            binding.progress.progress = 0
            setLoading(true)
            updateAddress(url)
            updateNavigationButtons()
        }

        override fun onHistoryUpdated(view: WebView, url: String, isReload: Boolean) {
            updateAddress(url)
            // Same-document navigation can change the URL without starting a new page load.
            if (pageState.shouldRecordSameDocumentVisit(isReload)) recordBrowserVisit(view, url)
            restoreSiteIcon(view)
            updateNavigationButtons()
        }

        override fun onPageFinished(view: WebView, url: String) {
            updateAddress(pageState.finishedAddress(view.url, url))
            recordBrowserVisit(view, url)
            restoreSiteIcon(view)
            updateNavigationButtons()
            enableWebDebugIfReady(view, url)
        }

        override fun onPageCommitted(view: WebView, url: String) {
            recordBrowserVisit(view, url)
            if (navigation.hasBrowserPage && pageState.matchesCurrentAddress(url)) {
                checkpointWindowHistory(windows.selected, url)
            }
            updateCommittedConnection(view, url)
            updateBookmarkButton()
            updateNavigationButtons()
            // Restored history pages can skip onPageFinished.
            enableWebDebugIfReady(view, url)
        }

        override fun onPageError(url: String) = showPageLoadError(url)

        override fun onRendererGone() {
            videoFullscreen.exit(notifyPage = false)
            webSession.release(stopLoading = false)
            val url = pageState.url
            if (url == null) showStartPage() else showPageLoadError(url)
        }

        override fun onShowCustomView(view: View, callback: CustomViewCallback) {
            if (activePage != Page.BROWSER || settingsOpen || isWindowManagerShowing) {
                callback.onCustomViewHidden()
                return
            }
            videoFullscreen.show(view, callback, landscape = videoLandscapeEnabled)
        }

        override fun onHideCustomView() {
            videoFullscreen.exit(notifyPage = false)
        }

        override fun onProgressChanged(progress: Int) {
            binding.progress.progress = progress
            if (progress == 100) setLoading(false)
        }

        override fun onTitleReceived(view: WebView, title: String?) {
            val pageTitle = title?.takeIf(String::isNotBlank)
            val url = view.url
            if (url != null && pageState.matchesCurrentAddress(url)) {
                updateAddressLabel(pageTitle)
                updateBrowserVisitTitle(url, pageTitle)
            }
            if (!isIncognito && activePage == Page.BROWSER && !isWindowManagerShowing && !settingsOpen) {
                this@MainActivity.title = pageTitle ?: getString(R.string.app_name)
            }
            refreshCurrentPageCard()
            refreshManagedWindow()
        }

        override fun onIconReceived(url: String, icon: Bitmap) {
            if (pageState.matchesCurrentAddress(url)) showPageFavicon(url, icon)
        }
    }

    private fun startWebDownload(
        view: WebView,
        url: String?,
        userAgent: String?,
        disposition: String?,
        mimeType: String?
    ) {
        val session = incognitoSession
        val window = windows.selected
        val pageUrl = view.copyBackForwardList().currentItem?.url ?: view.url
        val isBlob = url?.startsWith("blob:", ignoreCase = true) == true
        val cookies = when {
            isBlob -> null
            session != null -> session.downloadCookies()
            else -> CookieManager.getInstance()
        }
        val start = {
            if (isBlob) {
                if (view === webView) blobDownloads.start(view, pageUrl, url, disposition, mimeType)
            } else {
                downloads.start(url, userAgent, disposition, mimeType, pageUrl, cookies, incognito = session != null)
            }
        }
        if (session == null) {
            start()
        } else {
            confirmIncognitoDownload {
                if (incognitoSession === session && windows.selected === window) start()
            }
        }
        if (!isBlob) finishDownloadNavigation(view, url)
    }

    private fun finishDownloadNavigation(view: WebView, url: String?) {
        val action = navigation.afterDownload(pageState.matchesCurrentAddress(url)) {
            view.copyBackForwardList().currentItem?.url
        } ?: return
        setLoading(false)
        when (action) {
            is DownloadAction.RestorePage -> {
                updateAddress(action.url)
                restoreSiteIcon(view)
                updateCommittedConnection(view, action.url)
            }
            is DownloadAction.DiscardPage -> {
                // An entered file URL has no committed page to restore on window switches.
                webSession.release()
                pageState.updateAddress(null)
                windows.selected.rememberAddress(null, null)
                updateAddressLabel()
                navigation.clearSearchOrigin()
                refreshCurrentPageCard()
                if (action.showHome) showStartPage()
            }
        }
        updateNavigationButtons()
    }

    private fun bindStartControls(page: ViewStartPageBinding) = with(page) {
        weather = HomeWeather(this@MainActivity, startWeather, requestLocationPermission = {
            locationPermission.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
        }) {
            open(BrowserAddress.bingSearchUrl(getString(R.string.home_weather_search)))
        }
        startSearchBox.clipToOutline = true
        search.setOnClickListener { showSearchPage() }
        startLibrary.setOnClickListener { openLibrary() }
        startDownloads.setOnClickListener { openDownloads() }
        startSettings.setOnClickListener { openSettings() }
        startBing.setOnClickListener { open(BrowserAddress.HOME) }
        scanQr.setOnClickListener {
            val launcher = if (isIncognito) incognitoQrScanner else qrScanner
            launcher.launch(Intent(this@MainActivity, QrScanActivity::class.java))
        }
    }

    private fun bindBrowserControls(page: ViewBrowserBinding) = with(page) {
        browserHeader.clipToOutline = true
        addressBar.setOnClickListener {
            clearSearchInput()
            showSearchPage(fromBrowser = true)
        }
        bookmark.setOnClickListener {
            currentWebPageUrl()?.takeIf(BrowserAddress::isWebUrl)?.let(::bookmarkPage)
        }
        retry.setOnClickListener { pageState.failedUrl?.let(::open) }
        reload.setOnClickListener { pageState.failedUrl?.let(::open) ?: webView?.reload() }
    }

    private fun bindToolbarControls(controls: ViewBrowserToolbarBinding) = with(controls) {
        root.clipToOutline = true
        windows.accessibilityDelegate = object : View.AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = Button::class.java.name
            }
        }
        windows.setOnClickListener { showWindows() }
        openMenu.setOnClickListener {
            dismissKeyboard()
            clearExitConfirmation()
            val dialog = menuDialog ?: BrowserMenuDialog(
                this@MainActivity,
                readState = ::readBrowserMenuState,
                onAction = ::handleBrowserMenuAction
            ).also { created ->
                created.setOnDismissListener { openMenu.isActivated = created.isShowing }
                menuDialog = created
            }
            dialog.show()
            openMenu.isActivated = true
        }
    }

    private fun readBrowserMenuState() = BrowserMenuDialog.State(
        isDarkMode = isDarkMode,
        isWebDebugEnabled = webDebugEnabled,
        isAdBlockingEnabled = requestFilter.adBlockingEnabled,
        isVideoLandscapeEnabled = videoLandscapeEnabled,
        isIncognito = isIncognito,
        currentPageUrl = currentWebPageUrl()
    )

    private fun handleBrowserMenuAction(action: BrowserMenuAction) {
        when (action) {
            BrowserMenuAction.ToggleDisplayMode -> {
                appearance.darkMode = !isDarkMode
                recreateForAppearance()
            }
            is BrowserMenuAction.SetWebDebug -> setWebDebugEnabled(action.enabled)
            is BrowserMenuAction.SetAdBlocking -> {
                requestFilter.adBlockingEnabled = action.enabled
                browserPreferences.edit().putBoolean(AD_BLOCK_ENABLED, action.enabled).apply()
            }
            is BrowserMenuAction.SetVideoLandscape -> {
                browserPreferences.edit().putBoolean(VIDEO_LANDSCAPE_ENABLED, action.enabled).apply()
            }
            is BrowserMenuAction.ShowPageQrCode -> pageQrShare.show(action.url)
            is BrowserMenuAction.SharePage -> shareWebPage(action.url)
            BrowserMenuAction.OpenLibrary -> openLibrary()
            BrowserMenuAction.OpenDownloads -> openDownloads()
            BrowserMenuAction.OpenSettings -> openSettings()
            BrowserMenuAction.OpenWindows -> showWindows()
            BrowserMenuAction.ToggleIncognito -> toggleIncognito()
            BrowserMenuAction.Exit -> exitBrowser()
        }
    }

    private fun openLibrary() {
        val launcher = if (isIncognito) incognitoLibrary else library
        val intent = Intent(this, BrowserLibraryActivity::class.java)
            .putExtra(BrowserLibraryActivity.INCOGNITO, isIncognito)
        launcher.launch(intent)
    }

    private fun openDownloads() {
        startActivity(Intent(this, DownloadsActivity::class.java))
    }

    private fun openSettings() {
        navigation.settingsOpen = true
        showPage(activePage)
    }

    private fun closeSettings() {
        if (BrowserData.isClearing) {
            Toast.makeText(this, R.string.settings_clearing_data, Toast.LENGTH_SHORT).show()
            return
        }
        navigation.settingsOpen = false
        showPage(activePage)
    }

    private fun recreateForAppearance() {
        recreate()
    }

    private fun clearBrowsingData() {
        if (BrowserData.isClearing) return
        regularWindows.closeAll()
        if (!isIncognito) switchToSelectedWindow()
        BrowserData.clear(this)
        if (searchView.isInitialized()) refreshSearchHistory()
        Toast.makeText(this, R.string.settings_clearing_data, Toast.LENGTH_SHORT).show()
    }

    private fun restoreDefaults() {
        appearance.reset()
        if (webDebugEnabled) setWebDebugEnabled(false)
        browserPreferences.edit()
            .remove(WEB_DEBUG_ENABLED)
            .remove(AD_BLOCK_ENABLED)
            .remove(VIDEO_LANDSCAPE_ENABLED)
            .apply()
        requestFilter.adBlockingEnabled = true
        Toast.makeText(this, R.string.settings_defaults_restored, Toast.LENGTH_SHORT).show()
        if (appearanceChanged) {
            recreateForAppearance()
        } else {
            settingsView.ifInitialized()?.refreshValues()
        }
    }

    private fun currentWebPageUrl(): String? {
        if (activePage != Page.BROWSER) return null
        return webView?.url?.takeIf {
            pageState.matchesCurrentAddress(it) && BrowserAddress.isWebScheme(Uri.parse(it).scheme)
        }
    }

    private fun shareWebPage(url: String) {
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, url)
            currentWebTitle()?.let { putExtra(Intent.EXTRA_TITLE, it) }
        }
        startActivity(Intent.createChooser(shareIntent, null))
    }

    private fun recordBrowserVisit(view: WebView, url: String) {
        val change = pageState.recordVisit(
            address = url,
            loadedUrl = view.url,
            title = view.title,
            visitedAt = System.currentTimeMillis(),
            recordingAllowed = !isIncognito && activePage == Page.BROWSER
        )
        when (change) {
            is VisitChange.Recorded -> {
                BrowserHistory.record(this, change.visit)
                if (url == pageState.url) siteIcon?.let { BrowserHistory.updateFavicon(this, change.visit, it) }
            }
            is VisitChange.TitleChanged -> BrowserHistory.updateTitle(this, change.visit)
            null -> Unit
        }
    }

    private fun updateBrowserVisitTitle(url: String, title: String?) {
        pageState.updateVisitTitle(url, title)?.let { BrowserHistory.updateTitle(this, it) }
    }

    private fun bookmarkPage(url: String) {
        if (isIncognito) {
            Toast.makeText(this, R.string.browser_incognito_bookmark_unavailable, Toast.LENGTH_SHORT).show()
            return
        }

        val saved = bookmarks[url]
        if (saved != null) {
            editBookmark(saved)
        } else if (bookmarks.add(url, currentWebTitle(), siteIcon)) {
            updateBookmarkButton()
            Toast.makeText(this, R.string.browser_bookmark_saved, Toast.LENGTH_SHORT).show()
        }
    }

    private fun editBookmark(bookmark: BrowserBookmark) {
        bookmarkEditorSheet.show(BookmarkEditorDialog(this, bookmarks, bookmark, ::updateBookmarkButton))
    }

    private fun updateBookmarkButton() {
        val button = browserView.ifInitialized()?.bookmark ?: return
        val url = currentWebPageUrl()?.takeIf(BrowserAddress::isWebUrl)
        button.isEnabled = url != null
        button.isSelected = url?.let(bookmarks::contains) == true
        val label = getString(
            when {
                isIncognito -> R.string.browser_incognito_bookmark_unavailable
                button.isSelected -> R.string.browser_bookmark_edit
                else -> R.string.browser_menu_bookmark
            }
        )
        button.contentDescription = label
        button.tooltipText = label
    }

    private fun toggleIncognito() {
        if (isIncognito) {
            exitIncognito()
            return
        }
        if (!IncognitoProfile.isSupported) {
            renderWindows()
            return
        }
        dismissKeyboard()
        rememberActiveWindow(saveHistory = true, capturePreview = !isWindowManagerShowing)
        webSession.release()
        incognitoSession = IncognitoSession()
        updateIncognitoAppearance()
        switchToSelectedWindow()
    }

    private fun exitIncognito() {
        val session = incognitoSession ?: return
        dismissKeyboard()
        incognitoDownloadSheet.dismiss()
        webSession.release()
        incognitoSession = null
        session.clearProfiles()
        switchToSelectedWindow()
        updateIncognitoAppearance()
    }

    private fun updateIncognitoAppearance() {
        layout.root.isSaveFromParentEnabled = !isIncognito
        if (isIncognito) window.addFlags(FLAG_SECURE) else window.clearFlags(FLAG_SECURE)
        searchView.ifInitialized()?.let(::updateSearchIncognitoAppearance)
    }

    private fun updateSearchIncognitoAppearance(search: ViewSearchPageBinding) = with(search.query) {
        setHint(if (isIncognito) R.string.browser_incognito_search else R.string.start_search_hint)
        imeOptions = if (isIncognito) {
            imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        } else {
            imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING.inv()
        }
    }

    private fun confirmIncognitoDownload(onConfirm: () -> Unit) {
        val dialog = BottomSheetDialog(this, R.string.browser_incognito_download)
        dialog.addAction(R.string.cancel)
        dialog.addAction(R.string.download_history_start, onClick = onConfirm)
        incognitoDownloadSheet.show(dialog)
    }

    private fun showWindows() {
        if (isWindowManagerShowing) return
        dismissKeyboard()
        rememberActiveWindow(saveHistory = false, capturePreview = true)
        windowsView.value.show()
        renderWindows()
        showPage(activePage)
    }

    private fun hideWindows() {
        closeWindowsSheet.dismiss()
        windowsView.ifInitialized()?.hide()
        showPage(activePage)
        restoreSelectedWindowIfNeeded()
    }

    private fun selectWindow(index: Int) {
        if (index != windows.selectedIndex) {
            rememberActiveWindow(saveHistory = true)
            if (windows.select(index)) switchToSelectedWindow()
        }
        hideWindows()
    }

    private fun addWindow() {
        rememberActiveWindow(saveHistory = true)
        if (!windows.add()) return
        switchToSelectedWindow()
        hideWindows()
    }

    private fun closeWindow(index: Int) {
        val window = windows.items.getOrNull(index) ?: return
        val session = incognitoSession
        if (session != null && windows.items.size == 1) {
            exitIncognito()
            return
        }
        val activeWindowChanged = windows.close(index)
        if (activeWindowChanged) {
            switchToSelectedWindow()
        } else {
            updateWindowCount()
            renderWindows()
        }
        session?.clearProfile(window)
    }

    private fun confirmCloseAllWindows() {
        val dialog = BottomSheetDialog(this, R.string.browser_window_confirm_close_all)
        dialog.addAction(R.string.cancel)
        dialog.addAction(R.string.browser_window_close_all) {
            if (isIncognito) {
                exitIncognito()
            } else {
                windows.closeAll()
                switchToSelectedWindow()
            }
        }
        closeWindowsSheet.show(dialog)
    }

    private fun renderWindows() {
        val manager = windowsView.ifInitialized() ?: return
        if (!manager.isShowing) return
        manager.render(windows, regularWindows.items.size, isIncognito, isIncognito || IncognitoProfile.isSupported)
    }

    private fun refreshManagedWindow() {
        if (!isWindowManagerShowing || activePage != Page.BROWSER) return
        rememberActiveWindow(saveHistory = false)
        renderWindows()
    }

    private fun switchToSelectedWindow() {
        webSession.release()
        clearSearchInput()
        pageState.reset()
        updateAddressLabel()
        browserView.ifInitialized()?.pageError?.visibility = View.GONE
        setLoading(false)
        setSiteIcon(null)
        setConnectionStatus(null)
        val selected = windows.selected
        if (!selected.home && (selected.url != null || selected.history != null)) {
            selected.url?.let(::updateAddress)
            showPage(Page.BROWSER)
            if (!isWindowManagerShowing) restoreSelectedWindowIfNeeded()
        } else {
            showPage(Page.START)
        }
        updateWindowCount()
        updateNavigationButtons()
        renderWindows()
    }

    private fun restoreSelectedWindowIfNeeded() {
        if (activePage != Page.BROWSER || webView != null || pageState.failedUrl != null) return
        if (!restoreWindowContent()) showPage(Page.START)
        updateNavigationButtons()
    }

    private fun updateWindowCount() {
        val controls = toolbarView.ifInitialized() ?: return
        val count = windows.items.size
        controls.windowCount.text = NumberFormat.getIntegerInstance(resources.configuration.locales[0]).format(count)
        controls.windows.contentDescription = getString(R.string.browser_window_count, count)
    }

    private fun rememberActiveWindow(saveHistory: Boolean, capturePreview: Boolean = false) {
        val view = webView
        val window = windows.selected
        val memory = window.rememberPage(
            pageState = pageState,
            hasBrowserPage = navigation.hasBrowserPage,
            loadedPage = view?.let { BrowserWindows.LoadedPage(it.url) { it.title } },
            saveHistory = saveHistory
        )
        if (view != null && memory.rememberVisuals) {
            siteIcon?.let(window::rememberFavicon)
            val takePreview = memory.shouldCapturePreview(capturePreview, isIncognito) {
                binding.progress.visibility == View.VISIBLE
            }
            if (takePreview) {
                drawWindowPreview(view)?.let { window.preview = it }
            }
        }
        if (memory.saveHistory) {
            checkpointWindowHistory(window, memory.historyUrl)
        }
    }

    private fun checkpointWindowHistory(window: BrowserWindows.Window, url: String?) {
        if (url == null) return
        webSession.saveHistory(url)?.let { window.rememberHistory(url, it) }
    }

    private fun drawWindowPreview(view: WebView): Bitmap? {
        if (view.width <= 0 || view.height <= 0) return null
        val height = minOf(view.height, view.width)
        val scale = minOf(1f, MAX_WINDOW_PREVIEW_SIDE.toFloat() / view.width)
        val preview = Bitmap.createBitmap(
            (view.width * scale).toInt().coerceAtLeast(1),
            (height * scale).toInt().coerceAtLeast(1),
            Bitmap.Config.ARGB_8888
        )
        return try {
            Canvas(preview).apply {
                drawColor(getColor(R.color.start_page_search_surface))
                scale(scale, scale)
                view.draw(this)
            }
            preview
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun restoreWindowContent(legacyState: Bundle? = null): Boolean {
        val window = windows.selected
        val url = window.url
        if (url == null && window.history == null && legacyState == null) return false
        val view = obtainWebView() ?: return false
        val history = window.takeHistory() ?: legacyState
        val restored = history?.let(view::restoreState)?.currentItem
        if (restored != null) {
            updateAddress(restored.url)
            restored.favicon?.let { showPageFavicon(restored.url, it) }
        } else {
            loadPage(url ?: BrowserAddress.HOME)
        }
        return true
    }

    private fun showPageLoadError(url: String) {
        pageState.markLoadError(url)
        setSiteIcon(null)
        setConnectionStatus(null)
        binding.pageError.visibility = View.VISIBLE
        updateAddress(url)
        updateNavigationButtons()
        setLoading(false)
        refreshManagedWindow()
    }

    private fun setWebDebugEnabled(enabled: Boolean) {
        if (isIncognito) return
        browserPreferences.edit().putBoolean(WEB_DEBUG_ENABLED, enabled).apply()
        val view = webView ?: return
        webSession.updateDebugScript(enabled)
        if (!enabled || (activePage == Page.BROWSER && pageState.failedUrl == null)) {
            Eruda.setEnabled(view, enabled)
        }
    }

    private fun enableWebDebugIfReady(view: WebView, url: String) {
        // Covers older WebViews and loads that were already in progress when debugging was enabled.
        if (!isIncognito && webDebugEnabled && pageState.failedUrl == null && url == view.url) {
            Eruda.setEnabled(view, true)
        }
    }

    private fun bindSearchControls(page: ViewSearchPageBinding) = with(page) {
        closeSearch.setOnClickListener { closeSearchPage() }
        submitSearch.setOnClickListener { submitQuery(query.text.toString()) }
        copyPageLink.setOnClickListener {
            pageState.url?.let { copyText(R.string.page_link, it) }
        }
        editPageLink.setOnClickListener {
            val url = pageState.url ?: return@setOnClickListener
            query.error = null
            query.setText(url)
            query.setSelection(query.length())
            focusSearchInput()
        }
        shortcutCursorLeft.setOnClickListener { moveSearchCursor(towardLeft = true) }
        shortcutCursorRight.setOnClickListener { moveSearchCursor(towardLeft = false) }
        listOf(shortcutHttps, shortcutHttp).forEach { shortcut ->
            shortcut.setOnClickListener { setSearchProtocol(shortcut.text.toString()) }
        }
        shortcutWww.setOnClickListener { addWwwPrefix(shortcutWww.text.toString()) }
        listOf(shortcutCom, shortcutCn, shortcutSlash, shortcutDot).forEach { shortcut ->
            shortcut.setOnClickListener { insertSearchText(shortcut.text.toString()) }
        }
        query.setOnEditorActionListener { _, actionId, _ ->
            if (actionId != EditorInfo.IME_ACTION_SEARCH) return@setOnEditorActionListener false
            submitQuery(query.text.toString())
            true
        }
        history.itemsCanFocus = true
        history.emptyView = emptyHistory
        history.adapter = historyAdapter
        clearHistory.setOnClickListener { confirmClearSearchHistory() }
    }

    private fun showSearchPage(fromBrowser: Boolean = false) {
        showPage(Page.SEARCH, fromBrowserSearch = fromBrowser)
        refreshSearchHistory()
        refreshCurrentPageCard()
        focusSearchInput()
    }

    private fun closeSearchPage() {
        if (searchFromBrowser) clearSearchInput()
        dismissKeyboard()
        showPage(navigation.searchReturnPage)
    }

    private fun clearSearchInput() {
        val query = searchView.ifInitialized()?.query ?: return
        query.error = null
        query.text.clear()
    }

    private fun refreshCurrentPageCard() {
        if (activePage != Page.SEARCH) return
        val url = pageState.url.takeIf { searchFromBrowser }
        searchPage.currentPageCard.visibility = if (url == null) View.GONE else View.VISIBLE
        if (url == null) return

        val pageTitle = currentWebTitle()
        searchPage.currentPageTitle.text = pageTitle ?: getString(R.string.current_web_page)
        searchPage.currentPageUrl.text = url
    }

    private fun refreshSearchHistory() {
        val entries = if (isIncognito) emptyList() else searchHistory.entries()
        historyAdapter.replaceEntries(entries)
        searchPage.emptyHistory.setText(if (isIncognito) R.string.browser_incognito_no_history else R.string.empty_search_history)
        searchPage.clearHistory.visibility = if (entries.isEmpty()) View.INVISIBLE else View.VISIBLE
    }

    private fun confirmClearSearchHistory() {
        dismissKeyboard()
        val dialog = BottomSheetDialog(this, R.string.confirm_clear_search_history)
        dialog.addAction(R.string.cancel)
        dialog.addAction(R.string.clear_search_history) {
            searchHistory.clear()
            refreshSearchHistory()
        }
        clearSearchHistorySheet.show(dialog)
    }

    private fun focusSearchInput() {
        val query = searchPage.query
        query.requestFocus()
        query.post {
            if (activePage == Page.SEARCH && query.hasFocus()) {
                getSystemService(InputMethodManager::class.java)
                    ?.showSoftInput(query, 0)
            }
        }
    }

    private fun moveSearchCursor(towardLeft: Boolean) {
        focusSearchInput()
        val query = searchPage.query
        val layout = query.layout ?: return
        if (towardLeft) {
            Selection.moveLeft(query.text, layout)
        } else {
            Selection.moveRight(query.text, layout)
        }
    }

    private fun setSearchProtocol(protocol: String) = editSearchInput { input, _, end ->
        SearchAddressEditor.replaceProtocol(input, end, protocol)
    }

    private fun addWwwPrefix(prefix: String) = editSearchInput { input, _, end ->
        SearchAddressEditor.addWwwPrefix(input, end, prefix)
    }

    private fun insertSearchText(value: String) = editSearchInput { input, start, end ->
        SearchAddressEditor.replaceSelection(input, start, end, value)
    }

    private fun editSearchInput(createEdit: (CharSequence, Int, Int) -> SearchAddressEditor.Edit?) {
        focusSearchInput()
        val query = searchPage.query
        val edit = createEdit(query.text, query.selectionStart, query.selectionEnd) ?: return
        query.text.replace(edit.start, edit.end, edit.replacement)
        query.setSelection(edit.cursor.coerceIn(0, query.length()))
    }

    private fun showStartPage() {
        dismissKeyboard()
        showPage(Page.START)
    }

    private fun registerPageResult(
        extra: String,
        fromIncognito: Boolean = false,
        onResult: (String) -> Unit
    ) = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK && (!fromIncognito || isIncognito)) {
            result.data?.getStringExtra(extra)?.let(onResult)
        }
    }

    private fun handleScanResult(content: String) {
        if (content.isNotBlank()) showQrResult(content)
    }

    private fun handleLibraryResult(url: String) {
        if (BrowserAddress.isWebUrl(url)) open(url)
    }

    private fun showQrResult(content: String) {
        val resolution = QrScanResolution.resolve(content)
        val resultText = resolution.displayText
        val resultType = if (resolution.isWebsite) R.string.qr_result_website else R.string.qr_result_text
        scannedContent = content
        with(qrResultPage) {
            qrContentType.setText(resultType)
            qrContent.text = resultText
            qrContent.textDirection = if (resolution.isWebsite) View.TEXT_DIRECTION_LTR else View.TEXT_DIRECTION_FIRST_STRONG
            qrContentScroll.scrollTo(0, 0)
            qrCopyResult.setOnClickListener {
                copyText(resultType, resultText)
            }
            qrResultAction.setText(if (resolution.isWebsite) R.string.qr_visit_now else R.string.qr_search_now)
            qrResultAction.setOnClickListener {
                if (!resolution.isWebsite && !isIncognito) searchHistory.record(content.trim())
                open(resolution.webAddress ?: BrowserAddress.bingSearchUrl(content))
            }
        }
        showPage(Page.QR_RESULT)
    }

    private fun copyText(label: Int, text: String) {
        val clipboard = getSystemService(ClipboardManager::class.java) ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText(getString(label), text))
    }

    private fun showPage(page: Page, fromBrowserSearch: Boolean = searchFromBrowser) {
        clearExitConfirmation()
        navigation.show(page, fromBrowserSearch)
        val display = navigation.displayState(isWindowManagerShowing, isIncognito)
        if (!display.keepQrContent) scannedContent = null
        layout.browserShell.visibility = when (display.shellVisibility) {
            ShellVisibility.GONE -> View.GONE
            ShellVisibility.INVISIBLE -> View.INVISIBLE
            ShellVisibility.VISIBLE -> View.VISIBLE
        }
        startView.showWhen(display.showStart)
        updateHomeWeather()
        searchView.showWhen(display.showSearch)
        qrResultView.showWhen(display.showQrResult)
        if (display.showSettings) settingsView.value.root.visibility = View.VISIBLE
        else settingsView.ifInitialized()?.root?.visibility = View.GONE
        browserView.showWhen(display.showBrowser)
        navigationView.showWhen(display.showBrowser)
        if (display.showToolbar) {
            val controls = toolbar.root
            val toolbarWidth = if (display.showBrowser) ViewGroup.LayoutParams.MATCH_PARENT else ViewGroup.LayoutParams.WRAP_CONTENT
            val params = controls.layoutParams
            if (params.width != toolbarWidth) {
                params.width = toolbarWidth
                controls.layoutParams = params
            }
            updateWindowCount()
        }
        if (display.showBrowser) {
            updateAddressLabel()
            updateNavigationButtons()
        }
        title = when (display.title) {
            Title.SETTINGS -> getString(R.string.browser_menu_settings)
            Title.WINDOWS -> getString(R.string.browser_windows_page)
            Title.INCOGNITO_WINDOWS -> getString(R.string.browser_incognito_windows)
            Title.INCOGNITO -> getString(R.string.browser_menu_incognito)
            Title.WEB_PAGE -> webView?.title?.takeIf(String::isNotBlank) ?: getString(R.string.app_name)
            Title.APP -> getString(R.string.app_name)
        }
        updateBookmarkButton()
        window.setBackgroundDrawableResource(
            when (display.background) {
                Background.SETTINGS -> R.color.settings_background
                Background.WINDOWS -> R.drawable.window_manager_surface
                Background.START -> R.drawable.start_page_surface
                Background.BROWSER -> R.color.start_page_search_surface
                Background.DEFAULT -> R.color.start_page_background
            }
        )
    }

    private fun submitQuery(input: String) {
        val query = input.trim()
        val url = BrowserAddress.resolve(query, BrowserAddress.BING_SEARCH_URL_PREFIX)
        if (url == null) {
            searchPage.query.error = getString(R.string.invalid_search_input)
            return
        }
        if (!isIncognito) searchHistory.record(query)
        clearSearchInput()
        open(url)
    }

    private fun open(url: String) {
        dismissKeyboard()
        if (activePage != Page.BROWSER) {
            if (!navigation.hasBrowserPage) {
                webSession.release()
                windows.selected.clear()
                pageState.updateAddress(null)
                updateNavigationButtons()
            }
            showPage(Page.BROWSER)
        }
        binding.root.requestFocus()
        loadPage(url)
    }

    private fun loadPage(url: String) {
        val view = obtainWebView() ?: run {
            showStartPage()
            return
        }
        val saved = windows.selected.takeHistory()
        if (view.url == null && saved != null) view.restoreState(saved)
        pageState.clearLoadError()
        binding.pageError.visibility = View.GONE
        setSiteIcon(null)
        setConnectionStatus(null)
        updateAddress(url)
        view.loadUrl(url)
    }

    private fun dismissKeyboard() = window.decorView.hideKeyboard()

    private fun updateAddress(url: String) {
        if (pageState.updateAddress(url)) setSiteIcon(null)
        updateAddressLabel()
        updateBookmarkButton()
        refreshCurrentPageCard()
    }

    private fun currentWebTitle(): String? = webView?.takeIf { pageState.matchesCurrentAddress(it.url) }
        ?.title?.takeIf(String::isNotBlank)

    private fun updateAddressLabel(pageTitle: String? = currentWebTitle()) {
        val browser = browserView.ifInitialized() ?: return
        val label = pageTitle ?: pageState.url.orEmpty()
        with(browser.address) {
            textDirection = if (pageTitle == null) View.TEXT_DIRECTION_LTR else View.TEXT_DIRECTION_FIRST_STRONG
            if (text != label) text = label
        }
        updateAddressDescription()
    }

    private fun updateCommittedConnection(view: WebView, committedUrl: String) {
        val currentUrl = view.url ?: return
        if (!pageState.matchesCurrentAddress(currentUrl)) return
        when (val update = BrowserPageSecurity.evaluate(currentUrl, committedUrl, view.certificate != null)) {
            PageSecurityUpdate.Keep -> return
            PageSecurityUpdate.Hide -> setConnectionStatus(null)
            is PageSecurityUpdate.Show -> setConnectionStatus(
                when (update.security) {
                    PageSecurity.ENCRYPTED -> ConnectionStatus.ENCRYPTED
                    PageSecurity.UNENCRYPTED -> ConnectionStatus.UNENCRYPTED
                }
            )
        }
    }

    private fun setConnectionStatus(status: ConnectionStatus?) {
        if (connectionStatus == status) return
        connectionStatus = status
        val browser = browserView.ifInitialized() ?: return
        browser.connectionBadge.visibility = if (status == null) View.GONE else View.VISIBLE
        if (status != null) browser.connectionBadge.setImageResource(status.icon)
        browser.addressBar.tooltipText = status?.let { getString(it.description) }
        updateAddressDescription()
    }

    private fun updateAddressDescription() {
        binding.addressBar.contentDescription = connectionStatus?.let {
            getString(R.string.browser_address_with_connection, binding.address.text, getString(it.description))
        }
    }

    private fun restoreSiteIcon(view: WebView) {
        if (siteIcon != null || pageState.failedUrl != null) return
        val entry = view.copyBackForwardList().currentItem ?: return
        if (pageState.matchesCurrentAddress(entry.url)) entry.favicon?.let { showPageFavicon(entry.url, it) }
    }

    private fun showPageFavicon(url: String, icon: Bitmap) {
        if (siteIcon === icon) return
        setSiteIcon(icon)
        refreshManagedWindow()
        if (isIncognito) return
        pageState.recordedVisitFor(url)?.let { BrowserHistory.updateFavicon(this, it, icon) }
        bookmarks.updateFavicon(url, icon)
    }

    private fun setSiteIcon(icon: Bitmap?) {
        if (siteIcon === icon) return
        siteIcon = icon
        browserView.ifInitialized()?.addressIcon?.setPageIcon(icon)
        searchView.ifInitialized()?.currentPageIcon?.setPageIcon(icon)
    }

    private fun ImageView.setPageIcon(icon: Bitmap?) {
        if (icon == null) setImageResource(R.drawable.ic_start_search) else setImageBitmap(icon)
    }

    private fun updateNavigationButtons() {
        navigationView.ifInitialized()?.forward?.isEnabled = webView?.canGoForward() == true
    }

    private fun setLoading(active: Boolean) {
        browserView.ifInitialized()?.progress?.visibility = if (active) View.VISIBLE else View.INVISIBLE
    }

    private fun handleHomeBack() {
        if (navigation.confirmExit(SystemClock.elapsedRealtime())) {
            exitBrowser()
            return
        }
        with(exitHint) {
            removeCallbacks(hideExitHint)
            if (visibility != View.VISIBLE) {
                alpha = 0f
                visibility = View.VISIBLE
                animate().alpha(1f).setDuration(EXIT_HINT_FADE_MS).start()
            }
            postDelayed(hideExitHint, MainNavigation.EXIT_CONFIRMATION_MS)
        }
    }

    private fun clearExitConfirmation() {
        if (!navigation.clearExitConfirmation()) return
        with(exitHint) {
            removeCallbacks(hideExitHint)
            animate().cancel()
            visibility = View.INVISIBLE
        }
    }

    private fun exitBrowser() {
        clearExitConfirmation()
        menuDialog?.dismiss()
        closeWindowsSheet.dismiss()
        finish()
    }

    private fun goBackFromBrowserPage() {
        performBackAction(navigation.browserBack(webView?.canGoBack() == true))
    }

    private fun handleSystemBack() {
        if (videoFullscreen.exit()) return
        performBackAction(navigation.systemBack(isWindowManagerShowing, isIncognito) {
            webView?.canGoBack() == true
        })
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) videoFullscreen.hideBars()
    }

    private fun performBackAction(action: BackAction) {
        when (action) {
            BackAction.CLOSE_SETTINGS -> closeSettings()
            BackAction.CLOSE_WINDOWS -> hideWindows()
            BackAction.CLOSE_SEARCH -> closeSearchPage()
            BackAction.EXIT_INCOGNITO -> exitIncognito()
            BackAction.CONFIRM_EXIT -> handleHomeBack()
            BackAction.GO_BACK_IN_WEB_VIEW -> webView?.goBack()
            BackAction.SHOW_HOME -> showStartPage()
        }
    }

    override fun onStart() {
        super.onStart()
        updateBookmarkButton()
        webSession.resume()
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        updateHomeWeather()
        updates.onResume()
        if (appearanceChanged) recreateForAppearance()
        else settingsView.ifInitialized()?.refreshValues()
    }

    override fun onPause() {
        resumed = false
        updateHomeWeather()
        updates.onPause()
        super.onPause()
    }

    override fun onStop() {
        clearExitConfirmation()
        webSession.pause()
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(SETTINGS_VISIBLE, settingsOpen)
        if (isIncognito) {
            val regularPage = if (regularWindows.selected.home) Page.START else Page.BROWSER
            outState.putString(ACTIVE_PAGE, regularPage.name)
        } else {
            outState.putString(ACTIVE_PAGE, activePage.name)
            outState.putBoolean(WINDOW_MANAGER_VISIBLE, isWindowManagerShowing)
            outState.putBoolean(SEARCH_FROM_BROWSER, searchFromBrowser)
            scannedContent?.let { outState.putString(QR_CONTENT, it) }
            rememberActiveWindow(saveHistory = true)
        }
        outState.putBundle(BROWSER_WINDOWS_STATE, regularWindows.save())
    }

    override fun onDestroy() {
        // Keep the in-memory incognito session across recreations (locale, font scale, appearance);
        // the ViewModel drops it when the activity actually finishes.
        if (isChangingConfigurations && isIncognito) {
            rememberActiveWindow(saveHistory = true)
            val draft = searchView.ifInitialized()?.query?.takeIf { activePage == Page.SEARCH }?.let {
                MainNavigation.SearchDraft(it.text.toString(), it.selectionStart, it.selectionEnd)
            }
            incognitoSession?.retainedUi = navigation.retainIncognitoUi(draft, scannedContent, isWindowManagerShowing)
            retainedIncognito.session = incognitoSession
            incognitoSession = null
        }
        weather?.close()
        updates.close()
        menuDialog?.dismiss()
        closeWindowsSheet.dismiss()
        bookmarkEditorSheet.dismiss()
        clearSearchHistorySheet.dismiss()
        incognitoDownloadSheet.dismiss()
        settingsView.ifInitialized()?.close()
        pageQrShare.close()
        webSession.release()
        blobDownloads.close()
        incognitoSession?.clearProfiles()
        super.onDestroy()
    }

    private fun updateHomeWeather() {
        weather?.update(
            visible = !isIncognito,
            foreground = resumed && activePage == Page.START && !isWindowManagerShowing && !settingsOpen
        )
    }
}
