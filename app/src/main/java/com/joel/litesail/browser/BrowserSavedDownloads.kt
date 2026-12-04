package com.joel.litesail.browser

import android.app.DownloadManager
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.provider.MediaStore.Downloads
import java.io.IOException
import java.io.OutputStream

internal class BrowserSavedDownloads(context: Context) {
    private val resolver = context.contentResolver
    private val packageName = context.packageName

    fun create(name: String, mimeType: String?): PendingFile {
        val uri = reserve(name, mimeType)
        try {
            val stream = resolver.openOutputStream(uri) ?: throw IOException("Unable to open download")
            return PendingFile(resolver, uri, stream.buffered())
        } catch (error: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw error
        }
    }

    fun reserve(name: String, mimeType: String?): Uri {
        val values = ContentValues().apply {
            put(Downloads.DISPLAY_NAME, name)
            put(Downloads.MIME_TYPE, mimeType?.substringBefore(';')?.trim()?.takeIf { '/' in it }
                ?: "application/octet-stream")
            put(Downloads.RELATIVE_PATH, DIRECTORY)
            put(Downloads.IS_PENDING, 1)
        }
        return resolver.insert(collection, values) ?: throw IOException("Unable to reserve download")
    }

    fun query(): List<BrowserDownloadRecord>? = resolver.query(
        collection,
        arrayOf(Downloads._ID, Downloads.DISPLAY_NAME, Downloads.SIZE, Downloads.DATE_MODIFIED),
        "${Downloads.RELATIVE_PATH} = ? AND ${Downloads.OWNER_PACKAGE_NAME} = ? AND ${Downloads.IS_PENDING} = 0",
        arrayOf(DIRECTORY, packageName),
        null
    )?.use { cursor ->
        buildList {
            while (cursor.moveToNext()) {
                val id = cursor.getLong(0)
                val title = cursor.getString(1)
                val size = cursor.getLong(2)
                add(BrowserDownloadRecord(
                    id = -id - 1,
                    title = title,
                    status = DownloadManager.STATUS_SUCCESSFUL,
                    downloadedBytes = size,
                    totalBytes = size,
                    updatedAt = cursor.getLong(3) * 1000,
                    localPath = title?.let { DIRECTORY + it }
                ))
            }
        }
    }

    class PendingFile(
        private val resolver: ContentResolver,
        private val uri: Uri,
        val output: OutputStream
    ) : AutoCloseable {
        private var published = false

        fun publish() {
            output.close()
            val values = ContentValues().apply { put(Downloads.IS_PENDING, 0) }
            if (resolver.update(uri, values, null, null) != 1) throw IOException("Unable to publish download")
            published = true
            // Notify the Downloads observer after the completed row is queryable, regardless of provider routing.
            runCatching { resolver.notifyChange(collection, null, ContentResolver.NOTIFY_UPDATE) }
        }

        override fun close() {
            if (published) return
            try {
                output.close()
            } finally {
                resolver.delete(uri, null, null)
            }
        }
    }

    companion object {
        private val DIRECTORY = "${Environment.DIRECTORY_DOWNLOADS}/LiteSail/"
        val collection: Uri get() = Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

        fun fileUri(id: Long): Uri = ContentUris.withAppendedId(collection, -(id + 1))
    }
}
