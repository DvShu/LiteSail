package com.joel.litesail.browser

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.job.JobParameters
import android.app.job.JobService
import android.content.ContentUris
import android.content.ContentValues
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.MediaStore.Downloads
import android.util.Log
import android.webkit.URLUtil
import android.widget.Toast
import com.joel.litesail.R
import java.io.IOException
import java.io.InterruptedIOException
import java.net.HttpURLConnection
import java.net.ProxySelector
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

class SessionDownloadService : JobService() {
    private class Attempt {
        @Volatile var stopped = false
        fun checkActive() {
            if (stopped) throw InterruptedIOException("Job stopped")
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private val attempts = mutableMapOf<Int, Attempt>()
    private val journal by lazy { SessionDownloads(this) }

    override fun onStartJob(params: JobParameters): Boolean {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.download_history_start),
            NotificationManager.IMPORTANCE_LOW))
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_menu_downloads)
            .setContentTitle(getString(R.string.download_history_running))
            .setOngoing(true)
            .build()
        setNotification(params, params.jobId, notification, JOB_END_NOTIFICATION_POLICY_REMOVE)
        val attempt = Attempt()
        attempts.put(params.jobId, attempt)?.stopped = true
        workers.execute {
            var success = false
            // A stopped attempt can be unblocking a socket while its replacement starts.
            synchronized(fileLocks[params.jobId % fileLocks.size]) {
                if (!attempt.stopped) {
                    running.add(params.jobId)
                    success = try {
                        transfer(params, attempt)
                        true
                    } catch (error: Exception) {
                        // Exception messages may contain the private URL or headers.
                        if (!attempt.stopped) Log.w("SessionDownload", "${error.javaClass.simpleName} at ${error.stackTrace.firstOrNull()}")
                        false
                    } finally {
                        running.remove(params.jobId)
                    }
                    if (!attempt.stopped) journal.finish(params.jobId, success)
                }
            }
            main.post {
                if (attempts[params.jobId] === attempt) {
                    attempts.remove(params.jobId)
                    jobFinished(params, false)
                    Toast.makeText(applicationContext,
                        if (success) R.string.download_saved else R.string.download_history_failed,
                        Toast.LENGTH_SHORT).show()
                }
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        attempts.remove(params.jobId)?.stopped = true
        return params.stopReason != JobParameters.STOP_REASON_USER
    }

    override fun onDestroy() {
        attempts.values.forEach { it.stopped = true }
        attempts.clear()
        super.onDestroy()
    }

    private fun transfer(params: JobParameters, attempt: Attempt) {
        val extras = params.transientExtras
        val uri = ContentUris.withAppendedId(BrowserSavedDownloads.collection, extras.getLong("mediaId"))
        // Publication may already have succeeded just before process death.
        if (!isPending(uri)) return
        val address = extras.getString("url") ?: throw IOException("Missing download URL")
        val original = browserDownloadUri(address) ?: throw IOException("Invalid download URL")
        val network = params.network ?: throw IOException("Network unavailable")
        val connectivity = getSystemService(ConnectivityManager::class.java)
        streamSessionDownload(original, extras.getString("agent"), cookieFor = { url ->
            attempt.checkActive()
            // Only the exact original request was authorized to replay this cookie after process death.
            if (url == address) extras.getString("cookie") else {
                journal.redirectCookies(params.jobId, extras.getBoolean("private"))?.getCookie(url)
            }
        }, openConnection = { target ->
            attempt.checkActive()
            // Network.openConnection(URL) ignores the default network's per-host proxy exclusions.
            val proxy = if (network == connectivity.activeNetwork) ProxySelector.getDefault()?.select(target)?.firstOrNull() else null
            val url = target.toURL()
            (if (proxy == null) network.openConnection(url) else network.openConnection(url, proxy)) as HttpURLConnection
        }) { finalUrl, disposition, receivedType, expected, input ->
            val requestedType = extras.getString("type")
            if (unexpectedDownloadPage(requestedType, receivedType, disposition)) throw IOException("Expected an attachment")
            val type = receivedType ?: requestedType
            val name = downloadFileName(URLUtil.guessFileName(finalUrl.toString(),
                disposition ?: extras.getString("disposition"), type))
            attempt.checkActive()
            val output = contentResolver.openOutputStream(uri, "wt") ?: throw IOException("File unavailable")
            val written = output.buffered().use { stream ->
                val buffer = ByteArray(32 * 1024)
                var total = 0L
                while (true) {
                    attempt.checkActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    stream.write(buffer, 0, count)
                    total += count
                }
                total
            }
            if (expected >= 0 && written != expected) throw IOException("Incomplete download")
            attempt.checkActive()
            val values = ContentValues().apply {
                put(Downloads.DISPLAY_NAME, name)
                type?.substringBefore(';')?.trim()?.takeIf { '/' in it }?.let { put(Downloads.MIME_TYPE, it) }
                put(Downloads.IS_PENDING, 0)
            }
            if (contentResolver.update(uri, values, null, null) != 1) throw IOException("Unable to publish download")
        }
    }

    private fun isPending(uri: Uri): Boolean {
        val arguments = Bundle().apply { putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE) }
        return contentResolver.query(uri, arrayOf(Downloads.IS_PENDING), arguments, null)?.use {
            if (!it.moveToFirst()) throw IOException("Download file missing")
            it.getInt(0) != 0
        } ?: throw IOException("Download storage unavailable")
    }

    internal companion object {
        private const val CHANNEL = "session_downloads"
        private val workers = Executors.newFixedThreadPool(2)
        private val fileLocks = Array(32) { Any() }
        private val running = ConcurrentHashMap.newKeySet<Int>()
        fun isRunning(id: Int) = id in running
    }
}
