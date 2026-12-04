package com.joel.litesail.browser

/** Tracks the address, load error and visit of the currently selected browser page. */
internal class BrowserPageState {
    var url: String? = null
        private set
    var failedUrl: String? = null
        private set
    private var recordedVisit: BrowserVisit? = null

    fun reset() {
        url = null
        failedUrl = null
        recordedVisit = null
    }

    fun updateAddress(address: String?): Boolean {
        if (url == address) return false
        url = address
        return true
    }

    fun matchesCurrentAddress(address: String?): Boolean =
        address != null && address == url && failedUrl == null

    fun pageStarted() {
        clearLoadError()
        clearRecordedVisit()
    }

    fun clearLoadError() {
        failedUrl = null
    }

    fun markLoadError(address: String) {
        failedUrl = address
    }

    fun finishedAddress(loadedUrl: String?, reportedUrl: String): String = failedUrl ?: loadedUrl ?: reportedUrl

    fun clearRecordedVisit() {
        recordedVisit = null
    }

    fun shouldRecordSameDocumentVisit(isReload: Boolean): Boolean = !isReload && recordedVisit != null

    fun recordedVisitFor(address: String): BrowserVisit? = recordedVisit?.takeIf { it.url == address }

    fun recordVisit(
        address: String, loadedUrl: String?, title: String?, visitedAt: Long, recordingAllowed: Boolean
    ): VisitChange? {
        if (!recordingAllowed || failedUrl != null || loadedUrl != address || !BrowserAddress.isWebUrl(address)) return null
        if (recordedVisitFor(address) != null) {
            return updateVisitTitle(address, title)?.let { VisitChange.TitleChanged(it) }
        }
        val visit = BrowserVisit(address, sanitizePageTitle(title) ?: address, visitedAt)
        recordedVisit = visit
        return VisitChange.Recorded(visit)
    }

    fun updateVisitTitle(address: String, title: String?): BrowserVisit? {
        val visit = recordedVisitFor(address) ?: return null
        val name = sanitizePageTitle(title)?.takeUnless { it == visit.title } ?: return null
        return visit.copy(title = name).also { recordedVisit = it }
    }

    sealed interface VisitChange {
        data class Recorded(val visit: BrowserVisit) : VisitChange
        data class TitleChanged(val visit: BrowserVisit) : VisitChange
    }
}
