package com.joel.litesail.browser

import android.content.Context
import android.os.Bundle
import android.view.View
import com.joel.litesail.R
import com.joel.litesail.databinding.ViewBrowserMenuBinding
import com.joel.litesail.ui.BottomSheetDialog

internal class BrowserMenuDialog(
    context: Context,
    private val readState: () -> State,
    private val onAction: (Action) -> Unit
) : BottomSheetDialog(context, R.string.browser_menu) {
    data class State(
        val isDarkMode: Boolean,
        val isWebDebugEnabled: Boolean,
        val isAdBlockingEnabled: Boolean,
        val isVideoLandscapeEnabled: Boolean,
        val isIncognito: Boolean,
        val currentPageUrl: String?
    )

    sealed interface Action {
        data object ToggleDisplayMode : Action
        data class SetWebDebug(val enabled: Boolean) : Action
        data class SetAdBlocking(val enabled: Boolean) : Action
        data class SetVideoLandscape(val enabled: Boolean) : Action
        data class ShowPageQrCode(val url: String) : Action
        data class SharePage(val url: String) : Action
        data object OpenLibrary : Action
        data object OpenDownloads : Action
        data object OpenSettings : Action
        data object OpenWindows : Action
        data object ToggleIncognito : Action
        data object Exit : Action
    }

    private lateinit var binding: ViewBrowserMenuBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setHeaderForeground(context.getColorStateList(R.color.browser_menu_foreground))
        binding = ViewBrowserMenuBinding.inflate(layoutInflater)
        setBody(binding.root)
        binding.closeMenu.setOnClickListener { dismiss() }
        binding.exitBrowser.setOnClickListener { onAction(Action.Exit) }
        binding.toggleNightMode.bindAction(Action.ToggleDisplayMode)
        binding.openDownloads.bindAction(Action.OpenDownloads)
        binding.openSettings.bindAction(Action.OpenSettings)
        binding.openLibrary.bindAction(Action.OpenLibrary)
        binding.openWindows.bindAction(Action.OpenWindows)
        binding.toggleIncognito.bindAction(Action.ToggleIncognito)
        binding.pageQrCode.bindPageAction { Action.ShowPageQrCode(it) }
        binding.sharePage.bindPageAction { Action.SharePage(it) }
    }

    override fun onStart() {
        super.onStart()
        val state = readState()
        val incognito = state.isIncognito
        binding.toggleNightMode.isChecked = state.isDarkMode
        binding.toggleIncognito.isEnabled = incognito || IncognitoProfile.isSupported
        binding.toggleIncognito.isChecked = incognito
        val hasCurrentPage = state.currentPageUrl != null
        binding.pageQrCode.isEnabled = hasCurrentPage
        binding.sharePage.isEnabled = hasCurrentPage
        binding.webDebug.setOnCheckedChangeListener(null)
        binding.webDebug.isEnabled = !incognito
        binding.webDebug.isChecked = !incognito && state.isWebDebugEnabled
        binding.webDebug.setOnCheckedChangeListener { _, checked -> onAction(Action.SetWebDebug(checked)) }
        binding.adBlock.setOnCheckedChangeListener(null)
        binding.adBlock.isChecked = state.isAdBlockingEnabled
        binding.adBlock.setOnCheckedChangeListener { _, checked -> onAction(Action.SetAdBlocking(checked)) }
        binding.videoLandscape.setOnCheckedChangeListener(null)
        binding.videoLandscape.isChecked = state.isVideoLandscapeEnabled
        binding.videoLandscape.setOnCheckedChangeListener { _, checked -> onAction(Action.SetVideoLandscape(checked)) }
    }

    private fun View.bindAction(action: Action) = setOnClickListener {
        dismiss()
        onAction(action)
    }

    private fun View.bindPageAction(createAction: (String) -> Action) = setOnClickListener {
        val url = readState().currentPageUrl ?: return@setOnClickListener
        dismiss()
        onAction(createAction(url))
    }
}
