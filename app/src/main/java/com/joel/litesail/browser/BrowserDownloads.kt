package com.joel.litesail.browser

import android.app.Activity
import android.app.DownloadManager
import android.database.Cursor
import android.content.ActivityNotFoundException
import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import com.joel.litesail.R
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException

internal class BrowserDownloads(private val activity: ComponentActivity) {
    private val manager by lazy { activity.getSystemService(DownloadManager::class.java) }
    private val historyPreferences by lazy { activity.getSharedPreferences("download_history", Activity.MODE_PRIVATE) }
    private val sessionDownloads by lazy { SessionDownloads(activity) }
    private val documentPicker = activity.registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val file = result.data?.data?.takeIf { it.scheme == ContentResolver.SCHEME_CONTENT }
            if (file != null && !openFile(file)) message(R.string.download_file_open_failed)
        }
    }

    fun start(
        url: String?,
        userAgent: String?,
        contentDisposition: String?,
        mimeType: String?,
        pageUrl: String?,
        cookieManager: CookieManager?,
        incognito: Boolean
    ) {
        val uri = url?.let(Uri::parse)?.normalizeScheme()
        if (uri == null || !BrowserAddress.isWebScheme(uri.scheme) || uri.host.isNullOrBlank()) {
            message(R.string.download_unsupported_url)
            return
        }

        val request = browserDownloadUri(uri.toString())
        val origin = browserDownloadUri(pageUrl)?.downloadOrigin()
        val cookies = if (request != null && request.downloadOrigin() == origin) {
            cookieManager?.getCookie(request.toString())?.takeIf(String::isNotBlank)
        } else null
        if (request != null && cookies != null && cookieManager != null) {
            sessionDownloads.enqueue(request.toString(), cookies, userAgent, contentDisposition, mimeType,
                privateCookies = cookieManager.takeIf { incognito })
        } else {
            val name = downloadFileName(URLUtil.guessFileName(uri.toString(), contentDisposition, mimeType))
            enqueue(uri, name, userAgent, mimeType)
        }
    }

    fun startAppUpdate(url: String, name: String): Long? =
        enqueue(Uri.parse(url), name, mimeType = "application/vnd.android.package-archive")

    private fun enqueue(
        url: Uri,
        name: String,
        userAgent: String? = null,
        mimeType: String? = null
    ): Long? {
        val fileName = uniqueDownloadName(name)
        val id = try {
            val request = DownloadManager.Request(url)
                .setTitle(fileName)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            // Android can replay supplied headers across redirects. Session downloads use the guarded client.
            userAgent?.takeIf(String::isNotBlank)?.let { request.addRequestHeader("User-Agent", it) }
            mimeType?.takeIf(String::isNotBlank)?.let(request::setMimeType)
            manager?.enqueue(request) ?: -1L
        } catch (_: IllegalArgumentException) {
            -1L
        } catch (_: IllegalStateException) {
            -1L
        } catch (_: SecurityException) {
            -1L
        }
        message(if (id >= 0L) R.string.download_queued else R.string.download_enqueue_failed)
        return id.takeIf { it >= 0L }
    }

    fun queryHistory(): List<BrowserDownloadRecord>? {
        val (revision, hidden) = synchronized(hiddenHistoryLock) { hiddenHistoryRevision to hiddenDownloadIds() }
        val system = querySystemHistory()
        val saved = try {
            sessionDownloads.queryHistory(hidden)
        } catch (_: RuntimeException) {
            null
        }
        if (system == null && saved == null) return null
        val retained = retainedHiddenDownloadIds(hidden, system, saved)
        if (retained != hidden) {
            synchronized(hiddenHistoryLock) {
                // A query started before a later hide cannot prune the newer preferences.
                if (revision == hiddenHistoryRevision) saveHiddenDownloadIds(retained)
            }
        }
        return visibleHistory(system.orEmpty() + saved.orEmpty())
    }

    private fun querySystemHistory(): List<BrowserDownloadRecord>? = try {
        manager?.query(DownloadManager.Query())?.use { it.readDownloadRecords() }
    } catch (_: RuntimeException) {
        null
    }

    fun visibleHistory(records: List<BrowserDownloadRecord>): List<BrowserDownloadRecord> {
        val hidden = hiddenDownloadIds()
        return records.filterNot { it.id.toString() in hidden }
    }

    fun hideHistory(ids: Set<Long>) {
        if (ids.isEmpty()) return
        val selected = ids.map(Long::toString)
        // DownloadManager.remove deletes partial and completed files, so only hide the records here.
        synchronized(hiddenHistoryLock) {
            val hidden = hiddenDownloadIds()
            val updated = hidden + selected
            if (updated != hidden) saveHiddenDownloadIds(updated)
        }
    }

    // Some Download providers fail instead of renaming when the target file already exists.
    private fun uniqueDownloadName(name: String): String {
        val directory = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        fun exists(candidate: String) = runCatching { File(directory, candidate).exists() }.getOrDefault(false)
        if (!exists(name)) return name
        val dot = name.lastIndexOf('.')
        val stem = if (dot > 0) name.substring(0, dot) else name
        val extension = if (dot > 0) name.substring(dot) else ""
        for (index in 1..99) {
            val candidate = "$stem ($index)$extension"
            if (!exists(candidate)) return candidate
        }
        return name
    }

    private fun hiddenDownloadIds(): Set<String> =
        historyPreferences.getStringSet(HIDDEN_DOWNLOADS, emptySet()).orEmpty()

    private fun saveHiddenDownloadIds(ids: Set<String>) {
        historyPreferences.edit().putStringSet(HIDDEN_DOWNLOADS, ids).apply()
        hiddenHistoryRevision++
    }

    fun isFileMissing(id: Long): Boolean = try {
        if (id < 0) {
            activity.contentResolver.openFileDescriptor(BrowserSavedDownloads.fileUri(id), "r")?.close()
        } else {
            manager?.openDownloadedFile(id)?.close()
        }
        false
    } catch (_: FileNotFoundException) {
        true
    } catch (_: IOException) {
        false
    } catch (_: SecurityException) {
        false
    } catch (_: IllegalStateException) {
        false
    } catch (_: IllegalArgumentException) {
        false
    }

    fun openCompletedDownload(id: Long) {
        val opened = try {
            if (id < 0) {
                openFile(BrowserSavedDownloads.fileUri(id))
            } else {
                val file = manager?.getUriForDownloadedFile(id)
                if (file != null) openFile(file, manager?.getMimeTypeForDownloadedFile(id)) else false
            }
        } catch (_: SecurityException) {
            false
        } catch (_: IllegalArgumentException) {
            false
        } catch (_: IllegalStateException) {
            false
        }
        if (!opened) message(R.string.download_file_open_failed)
    }

    fun showSystemDownloads() {
        if (launch(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS))) return

        val downloadsRoot = DocumentsContract.buildRootUri("com.android.providers.downloads.documents", "downloads")
        if (!openDocumentAt(downloadsRoot)) message(R.string.download_ui_unavailable)
    }

    fun openDownloadDirectory() {
        val directory = DocumentsContract.buildDocumentUri(
            "com.android.externalstorage.documents", "primary:${Environment.DIRECTORY_DOWNLOADS}"
        )
        if (!openDocumentAt(directory)) showSystemDownloads()
    }

    private fun openDocumentAt(location: Uri): Boolean = launch(
        Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*")
            .putExtra(DocumentsContract.EXTRA_INITIAL_URI, location),
        pickDocument = true
    )

    private fun openFile(file: Uri, mimeType: String? = null): Boolean = try {
        val type = mimeType ?: activity.contentResolver.getType(file) ?: "*/*"
        launch(Intent(Intent.ACTION_VIEW).setDataAndType(file, type)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    } catch (_: SecurityException) {
        false
    }

    private fun launch(intent: Intent, pickDocument: Boolean = false): Boolean = try {
        if (pickDocument) documentPicker.launch(intent) else activity.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }

    private fun message(text: Int) = Toast.makeText(activity, text, Toast.LENGTH_SHORT).show()

    private companion object {
        const val HIDDEN_DOWNLOADS = "hidden_download_ids"
        val hiddenHistoryLock = Any()
        var hiddenHistoryRevision = 0L
    }
}

internal data class BrowserDownloadRecord(
    val id: Long,
    val title: String?,
    val status: Int,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val updatedAt: Long,
    val fileMissing: Boolean = false,
    val sourceUrl: String? = null,
    val localPath: String? = null
) {
    val isComplete get() = status == DownloadManager.STATUS_SUCCESSFUL
    val isActive get() = when (status) {
        DownloadManager.STATUS_PENDING, DownloadManager.STATUS_RUNNING, DownloadManager.STATUS_PAUSED -> true
        else -> false
    }
}

internal fun retainedHiddenDownloadIds(
    hidden: Set<String>, system: List<BrowserDownloadRecord>?, saved: List<BrowserDownloadRecord>?
): Set<String> {
    if (hidden.isEmpty()) return hidden
    val systemIds = system?.mapTo(HashSet(), BrowserDownloadRecord::id)
    val savedIds = saved?.mapTo(HashSet(), BrowserDownloadRecord::id)
    return hidden.filterTo(HashSet()) { key ->
        val id = key.toLongOrNull() ?: return@filterTo false
        val knownIds = if (id < 0L) savedIds else systemIds
        knownIds == null || id in knownIds
    }
}

private fun Cursor.readDownloadRecords(): List<BrowserDownloadRecord> {
    val id = getColumnIndexOrThrow(DownloadManager.COLUMN_ID)
    val title = getColumnIndexOrThrow(DownloadManager.COLUMN_TITLE)
    val status = getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)
    val downloaded = getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
    val total = getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
    val updated = getColumnIndexOrThrow(DownloadManager.COLUMN_LAST_MODIFIED_TIMESTAMP)
    val source = getColumnIndexOrThrow(DownloadManager.COLUMN_URI)
    val localUri = getColumnIndex(DownloadManager.COLUMN_LOCAL_URI)
    return buildList {
        while (moveToNext()) {
            add(BrowserDownloadRecord(
                id = getLong(id),
                title = getString(title),
                status = getInt(status),
                downloadedBytes = getLong(downloaded),
                totalBytes = getLong(total),
                updatedAt = getLong(updated),
                sourceUrl = getString(source)?.takeIf { BrowserAddress.isWebScheme(Uri.parse(it).scheme) },
                localPath = localUri.takeIf { it >= 0 }?.let(::getString)
                    ?.let(Uri::parse)?.takeIf { it.scheme == ContentResolver.SCHEME_FILE }?.path
            ))
        }
    }
}

private val unsafeFileNameChars = Regex("[\\p{Cc}<>:\"|?*]")

internal fun downloadFileName(guessedName: String): String {
    val name = guessedName.substringAfterLast('/').substringAfterLast('\\')
        .replace(unsafeFileNameChars, "_")
        .trim { it == '.' || it.isWhitespace() }
        .ifEmpty { "download" }
    if (name.toByteArray().size <= 240) return name

    val stem = name.substringBeforeLast('.').take(64).trimEnd { it.isHighSurrogate() }
    val extension = name.substringAfterLast('.', "").take(12).trimEnd { it.isHighSurrogate() }
    return if (extension.isEmpty()) stem else "$stem.$extension"
}
