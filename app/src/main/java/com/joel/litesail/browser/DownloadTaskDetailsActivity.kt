package com.joel.litesail.browser

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.format.Formatter
import android.view.WindowInsets
import com.joel.litesail.R
import com.joel.litesail.databinding.ActivityDownloadTaskDetailsBinding
import com.joel.litesail.ui.AppearanceActivity

internal class DownloadTaskDetailsActivity : AppearanceActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val binding = ActivityDownloadTaskDetailsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        binding.root.setOnApplyWindowInsetsListener { view, insets ->
            val padding = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            view.setPadding(padding.left, padding.top, padding.right, padding.bottom)
            insets
        }
        binding.downloadTaskBack.setOnClickListener { finish() }

        val path = intent.getStringExtra(EXTRA_PATH)
        val name = path?.substringAfterLast('/')?.takeIf(String::isNotBlank)
            ?: intent.getStringExtra(EXTRA_NAME)?.takeIf(String::isNotBlank)
        val size = intent.getLongExtra(EXTRA_SIZE, -1L)
        binding.taskName.text = name ?: getString(R.string.download_history_untitled)
        binding.taskSize.text = if (size >= 0) Formatter.formatFileSize(this, size) else getString(R.string.download_task_unknown)
        binding.taskPath.text = path ?: getString(R.string.download_task_no_path)
        binding.taskLink.text = intent.getStringExtra(EXTRA_LINK) ?: getString(R.string.download_task_no_link)
    }

    companion object {
        private const val EXTRA_NAME = "download_name"
        private const val EXTRA_SIZE = "download_size"
        private const val EXTRA_PATH = "download_path"
        private const val EXTRA_LINK = "download_link"

        fun createIntent(context: Context, record: BrowserDownloadRecord) =
            Intent(context, DownloadTaskDetailsActivity::class.java)
                .putExtra(EXTRA_NAME, record.title)
                .putExtra(EXTRA_SIZE, record.totalBytes)
                .putExtra(EXTRA_PATH, record.localPath)
                .putExtra(EXTRA_LINK, record.sourceUrl)
    }
}
