package com.joel.litesail.ui

import android.content.res.Configuration
import android.os.Bundle
import android.util.TypedValue
import android.view.WindowInsets
import android.widget.SeekBar
import com.joel.litesail.R
import com.joel.litesail.databinding.ActivityFontSettingsBinding

internal class FontSettingsActivity : AppearanceActivity() {
    private lateinit var binding: ActivityFontSettingsBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityFontSettingsBinding.inflate(layoutInflater)
        window.setBackgroundDrawableResource(R.color.settings_background)
        binding.root.setOnApplyWindowInsetsListener { view, insets ->
            val padding = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            view.setPadding(padding.left, padding.top, padding.right, padding.bottom)
            insets
        }
        setContentView(binding.root)
        binding.settingsHeader.settingsTitle.setText(R.string.settings_font_title)
        binding.settingsHeader.settingsBack.setOnClickListener { finish() }

        binding.fontScale.max = AppTextSize.entries.lastIndex
        binding.fontScale.progress = appearance.textSize.ordinal
        binding.fontScale.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                appearance.textSize = AppTextSize.entries[progress]
                renderPreview()
            }

            override fun onStartTrackingTouch(seekBar: SeekBar) = Unit

            override fun onStopTrackingTouch(seekBar: SeekBar) = Unit
        })
        binding.fontFollowSystem.isChecked = appearance.followSystemTextSize
        binding.fontFollowSystem.setOnCheckedChangeListener { _, checked ->
            appearance.followSystemTextSize = checked
            renderPreview()
        }
        renderPreview()
    }

    private fun renderPreview() {
        val followSystem = appearance.followSystemTextSize
        val description = getText(appearance.textSizeLabel)
        val previewScale = appearance.fontScaleOverride ?: application.resources.configuration.fontScale
        val previewResources = if (previewScale == resources.configuration.fontScale) {
            resources
        } else {
            createConfigurationContext(Configuration().apply { fontScale = previewScale }).resources
        }
        binding.fontPreview.setTextSize(
            TypedValue.COMPLEX_UNIT_PX,
            previewResources.getDimension(R.dimen.settings_font_preview_size)
        )
        binding.fontScale.isEnabled = !followSystem
        binding.fontScaleControls.alpha = if (followSystem) 0.5f else 1f
        binding.fontScale.stateDescription = description
        binding.fontScaleValue.text = description
    }
}
