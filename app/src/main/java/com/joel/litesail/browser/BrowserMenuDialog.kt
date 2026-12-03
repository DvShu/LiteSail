package com.joel.litesail.browser

import android.content.Context
import android.os.Bundle
import com.joel.litesail.R
import com.joel.litesail.databinding.ViewBrowserMenuBinding
import com.joel.litesail.ui.BottomSheetDialog

internal class BrowserMenuDialog(
    context: Context,
    private val isDarkMode: Boolean,
    private val onSwitchDisplayMode: () -> Unit,
    private val isWebDebugEnabled: () -> Boolean,
    private val onWebDebugChanged: (Boolean) -> Unit,
    private val isAdBlockingEnabled: () -> Boolean,
    private val onAdBlockingChanged: (Boolean) -> Unit,
    private val currentPageUrl: () -> String?,
    private val onPageQrCode: (String) -> Unit,
    private val onSharePage: (String) -> Unit,
    private val onLibrary: () -> Unit,
    private val onDownloads: () -> Unit,
    private val onSettings: () -> Unit,
    private val onWindows: () -> Unit,
    private val isIncognito: () -> Boolean,
    private val onToggleIncognito: () -> Unit,
    private val onExit: () -> Unit
) : BottomSheetDialog(context, R.string.browser_menu) {
    private lateinit var binding: ViewBrowserMenuBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setHeaderForeground(context.getColorStateList(R.color.browser_menu_foreground))
        binding = ViewBrowserMenuBinding.inflate(layoutInflater)
        setBody(binding.root)
        binding.closeMenu.setOnClickListener { dismiss() }
        binding.exitBrowser.setOnClickListener { onExit() }
        binding.toggleNightMode.isChecked = isDarkMode
        binding.toggleNightMode.setOnClickListener {
            dismiss()
            onSwitchDisplayMode()
        }
        binding.openDownloads.setOnClickListener {
            dismiss()
            onDownloads()
        }
        binding.openSettings.setOnClickListener {
            dismiss()
            onSettings()
        }
        binding.openLibrary.setOnClickListener {
            dismiss()
            onLibrary()
        }
        binding.openWindows.setOnClickListener {
            dismiss()
            onWindows()
        }
        binding.toggleIncognito.setOnClickListener {
            dismiss()
            onToggleIncognito()
        }
        binding.pageQrCode.setOnClickListener {
            val url = currentPageUrl() ?: return@setOnClickListener
            dismiss()
            onPageQrCode(url)
        }
        binding.sharePage.setOnClickListener {
            val url = currentPageUrl() ?: return@setOnClickListener
            dismiss()
            onSharePage(url)
        }
    }

    override fun onStart() {
        super.onStart()
        val incognito = isIncognito()
        binding.toggleIncognito.isEnabled = incognito || IncognitoProfile.isSupported
        binding.toggleIncognito.isChecked = incognito
        val hasCurrentPage = currentPageUrl() != null
        binding.pageQrCode.isEnabled = hasCurrentPage
        binding.sharePage.isEnabled = hasCurrentPage
        binding.webDebug.setOnCheckedChangeListener(null)
        binding.webDebug.isEnabled = !incognito
        binding.webDebug.isChecked = !incognito && isWebDebugEnabled()
        binding.webDebug.setOnCheckedChangeListener { _, checked -> onWebDebugChanged(checked) }
        binding.adBlock.setOnCheckedChangeListener(null)
        binding.adBlock.isChecked = isAdBlockingEnabled()
        binding.adBlock.setOnCheckedChangeListener { _, checked -> onAdBlockingChanged(checked) }
    }
}
