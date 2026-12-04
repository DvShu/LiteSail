package com.joel.litesail.browser

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager.LayoutParams.FLAG_SECURE
import android.view.inputmethod.EditorInfo
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.Toast
import com.joel.litesail.R
import com.joel.litesail.databinding.ActivityBrowserLibraryBinding
import com.joel.litesail.databinding.ItemBrowserBookmarkBinding
import com.joel.litesail.databinding.ItemBrowserVisitBinding
import com.joel.litesail.databinding.ViewLibrarySiteIconBinding
import com.joel.litesail.ui.AppearanceActivity
import com.joel.litesail.ui.BottomSheetDialog
import com.joel.litesail.ui.BottomSheetHost
import com.joel.litesail.ui.ListDateHeader
import com.joel.litesail.ui.applyWindowInsets
import com.joel.litesail.ui.groupRowsByDate
import com.joel.litesail.ui.hideKeyboard
import java.time.LocalDate
import java.time.ZoneId
import java.util.Date

class BrowserLibraryActivity : AppearanceActivity() {
    private lateinit var binding: ActivityBrowserLibraryBinding
    private lateinit var adapter: LibraryAdapter
    private val bookmarks by lazy { BrowserBookmarks(this) }
    private var savedPages = emptyList<BrowserBookmark>()
    private var historyRows = emptyList<BrowserLibraryRow>()
    private val historyFavicons = mutableMapOf<String, ByteArray>()
    private var nextHistoryPage: BrowserHistoryPageKey? = null
    private var historyHasEntries = false
    private var historyEmptyMessage = R.string.browser_history_loading
    private var historyRequestId = 0
    private var historyLoading = false
    private var resumed = false
    private var clearingHistory = false
    private val bottomSheet = BottomSheetHost()
    private var faviconObserver: AutoCloseable? = null
    private val loadHistorySearch = Runnable { loadHistoryPage() }

    private val showingBookmarks get() = binding.libraryTabs.checkedRadioButtonId == R.id.library_bookmarks

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityBrowserLibraryBinding.inflate(layoutInflater)
        if (intent.getBooleanExtra(INCOGNITO, false)) {
            window.addFlags(FLAG_SECURE)
            binding.root.isSaveFromParentEnabled = false
            with(binding.librarySearch) {
                imeOptions = imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            }
        }
        setContentView(binding.root)
        binding.root.applyWindowInsets(includeIme = true)
        adapter = LibraryAdapter()
        binding.libraryList.itemsCanFocus = true
        binding.libraryList.emptyView = binding.libraryMessage
        binding.libraryList.adapter = adapter
        binding.libraryList.setOnItemClickListener { _, _, position, _ ->
            val row = adapter.getItem(position) as? BrowserLibraryRow.Visit ?: return@setOnItemClickListener
            openPage(row.entry.url)
        }
        binding.libraryList.setOnScrollListener(object : AbsListView.OnScrollListener {
            override fun onScrollStateChanged(view: AbsListView, scrollState: Int) = Unit

            override fun onScroll(view: AbsListView, firstVisibleItem: Int, visibleItemCount: Int, totalItemCount: Int) {
                if (visibleItemCount > 0 && firstVisibleItem + visibleItemCount >= totalItemCount - HISTORY_PREFETCH_ROWS) {
                    nextHistoryPage?.let(::loadHistoryPage)
                }
            }
        })
        binding.libraryBack.setOnClickListener { finish() }
        binding.clearBrowsingHistory.setOnClickListener { confirmClearHistory() }
        binding.libraryTabs.check(
            if (savedInstanceState?.getBoolean(BOOKMARKS_SELECTED) == true) R.id.library_bookmarks else R.id.library_history
        )
        binding.libraryTabs.setOnCheckedChangeListener { _, _ ->
            loadSelectedTab()
            binding.libraryList.setSelection(0)
        }
        binding.librarySearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                if (showingBookmarks) {
                    renderList()
                    return
                }
                resetHistory()
                renderList()
                binding.libraryList.setSelection(0)
                if (resumed) binding.librarySearch.postDelayed(loadHistorySearch, HISTORY_SEARCH_DELAY_MS)
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        binding.librarySearch.setOnEditorActionListener { _, action, _ ->
            if (action != EditorInfo.IME_ACTION_SEARCH) return@setOnEditorActionListener false
            binding.root.hideKeyboard()
            true
        }
        renderList()
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        faviconObserver = bookmarks.observeFavicons {
            BrowserFavicon.invalidateCachedIcons()
            if (showingBookmarks) renderList()
        }
        loadSelectedTab()
    }

    override fun onPause() {
        resumed = false
        invalidateHistoryLoad()
        faviconObserver?.close()
        faviconObserver = null
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(BOOKMARKS_SELECTED, showingBookmarks)
    }

    override fun onDestroy() {
        bottomSheet.dismiss()
        super.onDestroy()
    }

    private fun loadSelectedTab() {
        resetHistory()
        if (showingBookmarks) {
            refreshBookmarks()
        } else {
            loadHistoryPage()
            renderList()
        }
    }

    private fun invalidateHistoryLoad() {
        binding.librarySearch.removeCallbacks(loadHistorySearch)
        historyRequestId++
        historyLoading = false
    }

    private fun resetHistory() {
        invalidateHistoryLoad()
        historyRows = emptyList()
        historyFavicons.clear()
        nextHistoryPage = null
        historyHasEntries = false
        historyEmptyMessage = R.string.browser_history_loading
    }

    private fun loadHistoryPage(before: BrowserHistoryPageKey? = null) {
        if (!resumed || showingBookmarks || historyLoading || clearingHistory) return
        historyLoading = true
        val requestId = ++historyRequestId
        val query = binding.librarySearch.text.toString().trim()
        BrowserHistory.readPage(this, query, before) { page ->
            if (requestId != historyRequestId || isFinishing || isDestroyed) return@readPage
            historyLoading = false
            if (page == null && before != null) {
                Toast.makeText(this, R.string.browser_history_unavailable, Toast.LENGTH_SHORT).show()
                return@readPage
            }
            if (page == null) {
                historyEmptyMessage = R.string.browser_history_unavailable
            } else {
                val zone = ZoneId.systemDefault()
                val previousVisit = (historyRows.lastOrNull() as? BrowserLibraryRow.Visit)?.entry
                val previousDay = previousVisit?.let { browserVisitDate(it.visitedAt, zone) }
                historyRows = historyRows + browserHistoryRows(page.visits, zone, previousDay)
                historyFavicons.putAll(page.favicons)
                nextHistoryPage = page.next
                historyHasEntries = page.hasHistory
                historyEmptyMessage = if (historyHasEntries) {
                    R.string.browser_library_no_matches
                } else {
                    R.string.browser_history_empty
                }
            }
            renderList()
        }
    }

    private fun refreshBookmarks() {
        savedPages = bookmarks.entries()
        renderList()
    }

    private fun renderList() {
        val query = binding.librarySearch.text.toString().trim()
        val isBookmarks = showingBookmarks
        binding.librarySearch.setHint(if (isBookmarks) R.string.browser_bookmark_search else R.string.browser_history_search)
        binding.clearBrowsingHistory.visibility = if (isBookmarks) View.GONE else View.VISIBLE
        binding.clearBrowsingHistory.isEnabled = historyHasEntries && !clearingHistory
        val rows = if (isBookmarks) {
            savedPages.filter { matchesPage(it.title, it.url, query) }.map { BrowserLibraryRow.Bookmark(it) }
        } else {
            historyRows
        }
        val message = when {
            isBookmarks && savedPages.isEmpty() -> R.string.browser_bookmark_empty
            !isBookmarks -> historyEmptyMessage
            else -> R.string.browser_library_no_matches
        }
        binding.libraryMessage.setText(message)
        adapter.replaceRows(rows)
    }

    private fun openPage(url: String) {
        setResult(RESULT_OK, Intent().putExtra(SELECTED_URL, url))
        finish()
    }

    private fun confirmClearHistory() {
        binding.root.hideKeyboard()
        val dialog = BottomSheetDialog(this, R.string.browser_history_confirm_clear)
        dialog.addAction(R.string.cancel)
        dialog.addAction(R.string.clear_search_history) {
            clearingHistory = true
            invalidateHistoryLoad()
            renderList()
            BrowserHistory.clear(this) { cleared ->
                if (isFinishing || isDestroyed) return@clear
                clearingHistory = false
                if (cleared) {
                    resetHistory()
                    historyEmptyMessage = R.string.browser_history_empty
                    renderList()
                } else {
                    Toast.makeText(this, R.string.browser_history_clear_failed, Toast.LENGTH_SHORT).show()
                    loadSelectedTab()
                }
            }
        }
        bottomSheet.show(dialog)
    }

    private fun ViewLibrarySiteIconBinding.bindIcon(url: String, encoded: ByteArray?) {
        val icon = encoded?.let { BrowserFavicon.decodeCached(url, it) }
        siteFavicon.setImageBitmap(icon)
        siteInitial.visibility = if (icon == null) View.VISIBLE else View.GONE
        if (icon == null) {
            siteInitial.text = Uri.parse(url).host?.removePrefix("www.")?.firstOrNull()?.uppercaseChar()?.toString()
        }
    }

    private inner class LibraryAdapter : BaseAdapter() {
        private var rows = emptyList<BrowserLibraryRow>()
        private val dateHeader = ListDateHeader(layoutInflater)
        private val timeFormat = android.text.format.DateFormat.getTimeFormat(this@BrowserLibraryActivity)

        fun replaceRows(newRows: List<BrowserLibraryRow>) {
            rows = newRows
            notifyDataSetChanged()
        }

        override fun getCount() = rows.size
        override fun getItem(position: Int) = rows[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun areAllItemsEnabled() = false
        override fun isEnabled(position: Int) = when (rows.getOrNull(position)) {
            is BrowserLibraryRow.Visit, is BrowserLibraryRow.Bookmark -> true
            else -> false
        }
        override fun getViewTypeCount() = 3
        override fun getItemViewType(position: Int) = when (getItem(position)) {
            is BrowserLibraryRow.Day -> 0
            is BrowserLibraryRow.Visit -> 1
            is BrowserLibraryRow.Bookmark -> 2
        }

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View = when (val row = getItem(position)) {
            is BrowserLibraryRow.Day -> {
                val today = LocalDate.now()
                val label = when (row.date) {
                    today -> getString(R.string.browser_history_today)
                    today.minusDays(1) -> getString(R.string.browser_history_yesterday)
                    else -> null
                }
                dateHeader.bind(row.date, convertView, parent, label)
            }
            is BrowserLibraryRow.Visit -> {
                val item = convertView?.let(ItemBrowserVisitBinding::bind)
                    ?: ItemBrowserVisitBinding.inflate(layoutInflater, parent, false)
                val visit = row.entry
                item.visitTitle.text = visit.title
                item.visitUrl.text = visit.url
                item.visitTime.text = timeFormat.format(Date(visit.visitedAt))
                item.visitIcon.bindIcon(visit.url, historyFavicons[visit.url])
                item.root
            }
            is BrowserLibraryRow.Bookmark -> {
                val item = convertView?.let(ItemBrowserBookmarkBinding::bind)
                    ?: ItemBrowserBookmarkBinding.inflate(layoutInflater, parent, false).also { it.root.clipToOutline = true }
                val bookmark = row.entry
                item.bookmarkIcon.bindIcon(bookmark.url, bookmarks.favicon(bookmark.url))
                item.bookmarkTitle.text = bookmark.title
                item.bookmarkAddress.text = bookmark.url
                item.bookmarkAddress.visibility = if (bookmark.title == bookmark.url) View.GONE else View.VISIBLE
                item.bookmarkDetails.setOnClickListener { openPage(bookmark.url) }
                item.editBookmark.contentDescription = getString(R.string.browser_bookmark_edit_named, bookmark.title)
                item.editBookmark.setOnClickListener {
                    bottomSheet.show(BookmarkEditorDialog(this@BrowserLibraryActivity, bookmarks, bookmark, ::refreshBookmarks))
                }
                item.root
            }
        }
    }

    companion object {
        internal const val SELECTED_URL = "selected_library_url"
        internal const val INCOGNITO = "library_incognito"
        private const val BOOKMARKS_SELECTED = "library_bookmarks_selected"
        private const val HISTORY_PREFETCH_ROWS = 8
        private const val HISTORY_SEARCH_DELAY_MS = 150L
    }
}

internal sealed interface BrowserLibraryRow {
    data class Day(val date: LocalDate) : BrowserLibraryRow
    data class Visit(val entry: BrowserVisit) : BrowserLibraryRow
    data class Bookmark(val entry: BrowserBookmark) : BrowserLibraryRow
}

internal fun browserHistoryRows(
    visits: List<BrowserVisit>, zone: ZoneId, previousDay: LocalDate? = null
): List<BrowserLibraryRow> = groupRowsByDate(
    entries = visits,
    previousDay = previousDay,
    dateOf = { browserVisitDate(it.visitedAt, zone) },
    dayRow = { BrowserLibraryRow.Day(it) },
    entryRow = { BrowserLibraryRow.Visit(it) }
)
