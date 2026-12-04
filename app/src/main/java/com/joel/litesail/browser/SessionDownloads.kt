package com.joel.litesail.browser

import android.app.DownloadManager
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.ContentUris
import android.content.Context
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore.Downloads
import android.webkit.CookieManager
import android.webkit.URLUtil
import android.widget.Toast
import com.joel.litesail.R
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.ThreadLocalRandom

/** The journal contains only display metadata. Each job's exact request credentials stay in scheduler memory. */
internal class SessionDownloads(context: Context) {
    private val app = context.applicationContext
    private val prefs = app.getSharedPreferences("session_downloads", Context.MODE_PRIVATE)
    private val scheduler = app.getSystemService(JobScheduler::class.java).forNamespace("session_downloads")
    private val storage = BrowserSavedDownloads(app)

    fun enqueue(url: String, cookie: String, agent: String?, disposition: String?, type: String?, privateCookies: CookieManager?) {
        val name = downloadFileName(URLUtil.guessFileName(url, disposition, type))
        val request = Bundle().apply {
            putString("url", url)
            putString("cookie", cookie)
            putString("agent", agent)
            putString("disposition", disposition)
            putString("type", type)
        }
        enqueueWorker.execute {
            val queued = runCatching { schedule(request, name, type, privateCookies) }.getOrDefault(false)
            Handler(Looper.getMainLooper()).post {
                Toast.makeText(app, if (queued) R.string.download_queued else R.string.download_enqueue_failed,
                    Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun schedule(request: Bundle, name: String, type: String?, privateCookies: CookieManager?): Boolean =
        synchronized(lock) {
            var id: Int
            do {
                id = ThreadLocalRandom.current().nextInt(1, Int.MAX_VALUE)
            } while (prefs.contains(id.toString()) || scheduler.getPendingJob(id) != null)
            val target = storage.reserve(name, type)
            val mediaId = ContentUris.parseId(target)
            val entry = JSONObject().put("mediaId", mediaId).put("name", name).put("time", System.currentTimeMillis())
            try {
                if (!prefs.edit().putString(id.toString(), entry.toString()).commit()) throw IOException("Journal unavailable")
                if (privateCookies != null) {
                    privateManagers[id] = privateCookies
                    request.putBoolean("private", true)
                }
                request.putLong("mediaId", mediaId)
                val network = NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
                    .build()
                val job = JobInfo.Builder(id, ComponentName(app, SessionDownloadService::class.java))
                    .setUserInitiated(true)
                    .setRequiredNetwork(network)
                    .setTransientExtras(request)
                    .build()
                if (scheduler.schedule(job) != JobScheduler.RESULT_SUCCESS) throw IOException("Job not scheduled")
                true
            } catch (_: Exception) {
                fail(id, entry)
                false
            }
        }

    fun redirectCookies(id: Int, privateSession: Boolean): CookieManager? =
        if (privateSession) synchronized(lock) { privateManagers[id] } else CookieManager.getInstance()

    fun finish(id: Int, success: Boolean) = synchronized(lock) {
        val entry = prefs.getString(id.toString(), null)?.let(::JSONObject) ?: return@synchronized
        if (success) {
            prefs.edit().remove(id.toString()).commit()
            privateManagers.remove(id)
            notifyList()
        } else {
            fail(id, entry)
        }
    }

    private fun fail(id: Int, entry: JSONObject) {
        privateManagers.remove(id)
        prefs.edit().putString(id.toString(), entry.put("failed", true).toString()).commit()
        deletePending(entry.getLong("mediaId"))
        notifyList()
    }

    private fun deletePending(mediaId: Long) {
        val uri = ContentUris.withAppendedId(BrowserSavedDownloads.collection, mediaId)
        runCatching { app.contentResolver.delete(uri, "${Downloads.IS_PENDING} = 1", null) }
    }

    private fun notifyList() {
        runCatching { app.contentResolver.notifyChange(BrowserSavedDownloads.collection, null, 0) }
    }

    fun queryHistory(hidden: Set<String>): List<BrowserDownloadRecord>? = synchronized(lock) {
        val published = storage.query() ?: return null
        val entries = prefs.all
        if (entries.isEmpty()) return published
        val completedIds = published.mapTo(HashSet(), BrowserDownloadRecord::id)
        val jobs = scheduler.allPendingJobs.mapTo(HashSet(), JobInfo::getId)
        buildList {
            addAll(published)
            for ((key, value) in entries) {
                val id = key.toInt()
                val entry = JSONObject(value as String)
                val mediaId = entry.getLong("mediaId")
                val recordId = -mediaId - 1
                if (recordId in completedIds) {
                    prefs.edit().remove(key).apply()
                    privateManagers.remove(id)
                    continue
                }
                if (!entry.optBoolean("failed") && id !in jobs) fail(id, entry)
                val failed = entry.optBoolean("failed")
                if (failed && recordId.toString() in hidden) {
                    deletePending(mediaId)
                    prefs.edit().remove(key).apply()
                    continue
                }
                val status = when {
                    failed -> DownloadManager.STATUS_FAILED
                    SessionDownloadService.isRunning(id) -> DownloadManager.STATUS_RUNNING
                    else -> DownloadManager.STATUS_PENDING
                }
                add(BrowserDownloadRecord(recordId, entry.getString("name"), status, 0L, -1L, entry.getLong("time")))
            }
        }
    }

    private companion object {
        val lock = Any()
        val enqueueWorker = Executors.newSingleThreadExecutor()
        val privateManagers = mutableMapOf<Int, CookieManager>()
    }
}
