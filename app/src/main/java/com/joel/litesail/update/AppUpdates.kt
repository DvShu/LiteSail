package com.joel.litesail.update

import android.app.Activity
import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.ParcelFileDescriptor
import android.view.View
import android.widget.Toast
import androidx.core.view.OneShotPreDrawListener
import com.joel.litesail.BuildConfig
import com.joel.litesail.R
import com.joel.litesail.browser.BrowserDownloads
import com.joel.litesail.databinding.ViewAppUpdateBinding
import com.joel.litesail.ui.BottomSheetDialog
import java.io.IOException
import java.util.concurrent.Executors

internal class AppUpdates(private val activity: Activity, private val downloads: BrowserDownloads) {
    private data class TrackedDownload(val id: Long, val tag: String, val status: Int)

    private val worker = Executors.newSingleThreadExecutor()
    private val preferences by lazy { activity.getSharedPreferences("app_updates", Context.MODE_PRIVATE) }
    private val manager by lazy { activity.getSystemService(DownloadManager::class.java) }
    private val downloadId get() = preferences.getLong(DOWNLOAD_ID, -1L)
    private var resumed = false
    private var started = false
    private var checking = false
    private var manualCheckRequested = false
    private var availableUpdate: AppUpdate? = null
    private var dialog: BottomSheetDialog? = null

    private val completionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L)
            if (intent.action == DownloadManager.ACTION_DOWNLOAD_COMPLETE && id >= 0 && id == downloadId) {
                checkDownloadCompletion()
            }
        }
    }

    fun checkAfterFirstFrame(content: View, automatic: Boolean) {
        OneShotPreDrawListener.add(content) {
            val check = Runnable {
                if (activity.isFinishing || activity.isDestroyed) return@Runnable
                started = true
                if (resumed) observeDownloadCompletion()
                if (automatic) check()
            }
            if (content.isHardwareAccelerated) {
                content.viewTreeObserver.registerFrameCommitCallback(check)
            } else {
                content.post(check)
            }
        }
    }

    fun checkManually() {
        if (showAvailableUpdate() || dialog?.isShowing == true) return
        if (!manualCheckRequested) message(R.string.app_update_checking)
        manualCheckRequested = true
        check()
    }

    private fun check() {
        if (checking || dialog?.isShowing == true) return
        checking = true
        worker.execute {
            val result = GitHubUpdates.check(BuildConfig.VERSION_NAME)
            activity.runOnUiThread {
                if (activity.isDestroyed || activity.isFinishing) return@runOnUiThread
                val manual = manualCheckRequested
                checking = false
                manualCheckRequested = false
                when (result) {
                    is GitHubUpdates.Result.Available -> {
                        availableUpdate = result.update
                        showAvailableUpdate()
                    }
                    GitHubUpdates.Result.UpToDate -> if (manual) message(R.string.app_update_up_to_date)
                    GitHubUpdates.Result.Unavailable -> if (manual) message(R.string.app_update_check_failed)
                }
            }
        }
    }

    fun onResume() {
        resumed = true
        if (started) observeDownloadCompletion()
    }

    private fun observeDownloadCompletion() {
        val filter = IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE)
        activity.registerReceiver(completionReceiver, filter, COMPLETION_PERMISSION, null, Context.RECEIVER_EXPORTED)
        if (!checkDownloadCompletion()) showAvailableUpdate()
    }

    fun onPause() {
        resumed = false
        if (started) activity.unregisterReceiver(completionReceiver)
    }

    fun close() {
        worker.shutdownNow()
        dialog?.dismiss()
    }

    private fun showAvailableUpdate(): Boolean {
        if (!resumed || activity.isFinishing || dialog?.isShowing == true) return false
        val update = availableUpdate ?: return false
        availableUpdate = null
        val sheet = BottomSheetDialog(activity, R.string.app_update_title)
        val content = ViewAppUpdateBinding.inflate(sheet.layoutInflater)
        content.currentVersion.text = activity.getString(R.string.app_update_current_version, BuildConfig.VERSION_NAME)
        content.latestVersion.text = activity.getString(R.string.app_update_latest_version, update.versionName)
        update.releaseNotes?.let { notes ->
            content.releaseNotes.text = notes
                .replace(RELEASE_NOTES_HEADING, "")
                .replace(RELEASE_NOTES_BULLET, "$1• ")
                .replace(RELEASE_NOTES_BOLD, "$1")
            content.releaseNotes.visibility = View.VISIBLE
        }
        sheet.setBody(content.root)
        sheet.addAction(R.string.app_update_later)
        sheet.addAction(R.string.app_update_download) { startDownload(update) }
        sheet.setOnDismissListener { if (dialog === sheet) dialog = null }
        dialog = sheet
        sheet.show()
        return true
    }

    private fun startDownload(update: AppUpdate) {
        val existing = trackedDownload()?.takeIf { it.tag == update.tag }
        when (existing?.status) {
            DownloadManager.STATUS_PENDING, DownloadManager.STATUS_RUNNING, DownloadManager.STATUS_PAUSED -> {
                message(R.string.app_update_downloading)
                return
            }
            DownloadManager.STATUS_SUCCESSFUL -> {
                if (hasApkHeader(existing.id)) {
                    preferences.edit().putBoolean(COMPLETION_HANDLED, true).apply()
                    downloads.showSystemDownloads()
                    return
                }
                removeDownload(existing.id)
            }
        }
        val id = downloads.startAppUpdate(update.downloadUrl, update.fileName) ?: return
        preferences.edit()
            .putLong(DOWNLOAD_ID, id)
            .putString(DOWNLOAD_TAG, update.tag)
            .putBoolean(COMPLETION_HANDLED, false)
            .apply()
    }

    private fun checkDownloadCompletion(): Boolean {
        if (!resumed || activity.isFinishing || preferences.getBoolean(COMPLETION_HANDLED, false)) return false
        val download = trackedDownload() ?: return false
        if (AppUpdate.fromTag(download.tag, BuildConfig.VERSION_NAME) == null) {
            preferences.edit().putBoolean(COMPLETION_HANDLED, true).apply()
            return false
        }
        when (download.status) {
            DownloadManager.STATUS_SUCCESSFUL -> {
                preferences.edit().putBoolean(COMPLETION_HANDLED, true).apply()
                if (hasApkHeader(download.id)) {
                    dialog?.dismiss()
                    downloads.showSystemDownloads()
                    return true
                }
                removeDownload(download.id)
                message(R.string.app_update_download_failed)
            }
            DownloadManager.STATUS_FAILED -> {
                preferences.edit().putBoolean(COMPLETION_HANDLED, true).apply()
                message(R.string.app_update_download_failed)
            }
        }
        return false
    }

    private fun trackedDownload(): TrackedDownload? {
        val id = downloadId.takeIf { it >= 0L } ?: return null
        return try {
            manager?.query(DownloadManager.Query().setFilterById(id))?.use { cursor ->
                if (!cursor.moveToFirst()) return null
                // Older builds persisted only the task ID. A permanent redirect can also replace its URI.
                val source = cursor.getString(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_URI))
                val title = cursor.getString(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TITLE))
                TrackedDownload(
                    id,
                    AppUpdate.trackedTag(preferences.getString(DOWNLOAD_TAG, null), source, title) ?: return null,
                    cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
                )
            }
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalStateException) {
            null
        }
    }

    private fun hasApkHeader(id: Long): Boolean = try {
        val file = manager?.openDownloadedFile(id)
        // A proxy can return an HTML error page with a successful HTTP status. APKs are ZIP files.
        file != null && ParcelFileDescriptor.AutoCloseInputStream(file).use { stream ->
            stream.read() == 0x50 && stream.read() == 0x4b && stream.read() == 0x03 && stream.read() == 0x04
        }
    } catch (_: IOException) {
        false
    } catch (_: SecurityException) {
        false
    }

    private fun removeDownload(id: Long) {
        try {
            manager?.remove(id)
        } catch (_: SecurityException) {
            // A device may restrict access to the downloads provider.
        } catch (_: IllegalStateException) {
            // The provider can be unavailable even if the app owns the download.
        }
    }

    private fun message(text: Int) = Toast.makeText(activity, text, Toast.LENGTH_SHORT).show()

    private companion object {
        const val COMPLETION_PERMISSION = "android.permission.SEND_DOWNLOAD_COMPLETED_INTENTS"
        const val DOWNLOAD_ID = "download_id"
        const val DOWNLOAD_TAG = "download_tag"
        const val COMPLETION_HANDLED = "completion_handled"
        val RELEASE_NOTES_HEADING = Regex("""(?m)^[ \t]{0,3}#{1,6}[ \t]+""")
        val RELEASE_NOTES_BULLET = Regex("""(?m)^([ \t]*)[-+*][ \t]+""")
        val RELEASE_NOTES_BOLD = Regex("""\*\*([^*\r\n]+)\*\*""")
    }
}
