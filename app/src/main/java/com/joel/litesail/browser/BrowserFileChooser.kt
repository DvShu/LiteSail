package com.joel.litesail.browser

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ContentResolver
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Process
import android.webkit.MimeTypeMap
import android.webkit.ValueCallback
import android.webkit.WebChromeClient.FileChooserParams
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.joel.litesail.R

internal class BrowserFileChooser(private val activity: ComponentActivity) {
    private var callback: ValueCallback<Array<Uri>>? = null
    private var picking = false
    private var multiple = false
    private val picker = activity.registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
        ::handleResult
    )

    fun show(request: FileChooserParams, result: ValueCallback<Array<Uri>>): Boolean {
        if (picking || request.mode !in setOf(FileChooserParams.MODE_OPEN, FileChooserParams.MODE_OPEN_MULTIPLE)) {
            result.onReceiveValue(null)
            return true
        }

        multiple = request.mode == FileChooserParams.MODE_OPEN_MULTIPLE
        val types = request.acceptTypes.flatMap { it.split(',') }.mapNotNull { value ->
            val type = value.trim().lowercase()
            when {
                type.startsWith('.') -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(type.drop(1))
                '/' in type -> type
                else -> null
            }
        }.distinct()
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType(types.singleOrNull() ?: "*/*")
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, multiple)
        if (types.size > 1 && "*/*" !in types) {
            intent.putExtra(Intent.EXTRA_MIME_TYPES, types.toTypedArray())
        }
        callback = result
        picking = true
        try {
            picker.launch(intent)
        } catch (_: ActivityNotFoundException) {
            unavailable()
        } catch (_: SecurityException) {
            unavailable()
        }
        return true
    }

    private fun handleResult(picked: ActivityResult) {
        picking = false
        val result = callback ?: return
        callback = null
        val data = picked.data
        if (picked.resultCode != Activity.RESULT_OK || data == null) {
            result.onReceiveValue(null)
            return
        }

        val uris = data.clipData?.let { clip ->
            List(clip.itemCount) { clip.getItemAt(it).uri }
        } ?: listOf(data.data)
        val files = uris.filterNotNull().distinct()
        val valid = files.isNotEmpty() && (multiple || files.size == 1) &&
            uris.none { it == null } && files.all(::hasPickerGrant)
        result.onReceiveValue(if (valid) files.toTypedArray() else null)
        if (!valid) message()
    }

    fun cancel() {
        val result = callback
        callback = null
        result?.onReceiveValue(null)
    }

    private fun hasPickerGrant(uri: Uri): Boolean {
        val authority = uri.authority ?: return false
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) return false
        if (activity.packageManager.resolveContentProvider(authority, 0)?.packageName == activity.packageName) {
            return false
        }
        return activity.checkUriPermission(uri, Process.myPid(), Process.myUid(), Intent.FLAG_GRANT_READ_URI_PERMISSION) ==
            PackageManager.PERMISSION_GRANTED
    }

    private fun unavailable() {
        picking = false
        cancel()
        message()
    }

    private fun message() = Toast.makeText(activity, R.string.upload_file_unavailable, Toast.LENGTH_SHORT).show()
}
