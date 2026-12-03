package com.joel.litesail.ui

import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import com.joel.litesail.BuildConfig
import com.joel.litesail.R
import com.joel.litesail.databinding.ItemSettingsRowBinding
import com.joel.litesail.databinding.ItemSettingsSectionBinding
import com.joel.litesail.databinding.ViewSettingsBinding

internal class SettingsPage(
    private val activity: AppearanceActivity,
    private val binding: ViewSettingsBinding,
    onBack: () -> Unit,
    private val onAppearanceChanged: () -> Unit,
    onOpenFontSettings: () -> Unit,
    onOpenThemeSettings: () -> Unit,
    onCheckUpdate: () -> Unit,
    onClearData: () -> Unit,
    onRestoreDefaults: () -> Unit,
    private val onOpenProject: () -> Unit
) {
    private val appearance = activity.appearance
    private val fontRow: ItemSettingsRowBinding
    private val themeRow: ItemSettingsRowBinding
    private var dialog: BottomSheetDialog? = null

    val root get() = binding.root

    init {
        with(binding.settingsHeader) {
            root.setBackgroundResource(R.color.settings_surface)
            settingsBack.setOnClickListener { onBack() }
        }

        val display = addSection(R.string.settings_appearance)
        fontRow = display.addRow(R.string.settings_font_size, action = onOpenFontSettings)
        display.addDivider()
        display.addView(Switch(activity).apply {
            setText(R.string.browser_menu_night_mode)
            setTextColor(activity.getColor(R.color.settings_text))
            textSize = 17f
            minHeight = dp(60)
            activity.obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground)).use {
                background = it.getDrawable(0)
            }
            setPaddingRelative(dp(16), dp(12), dp(16), dp(12))
            isChecked = appearance.darkMode
            setOnCheckedChangeListener { _, checked ->
                appearance.darkMode = checked
                onAppearanceChanged()
            }
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        themeRow = display.addRow(R.string.settings_theme, action = onOpenThemeSettings)

        val app = addSection(R.string.settings_app_info)
        app.addRow(R.string.settings_about, action = ::showAbout)
        app.addRow(R.string.settings_check_update, onCheckUpdate).setValue(
            activity.getString(R.string.settings_version, BuildConfig.VERSION_NAME)
        )

        val data = addSection(R.string.settings_data)
        data.addRow(R.string.settings_clear_data) {
            confirm(
                R.string.settings_clear_data_confirm,
                R.string.settings_clear_data_hint,
                R.string.settings_clear_data,
                onClearData
            )
        }.rowLabel.setTextColor(activity.getColor(R.color.settings_destructive))
        data.addRow(R.string.settings_restore_defaults) {
            confirm(
                R.string.settings_restore_defaults_confirm,
                R.string.settings_restore_defaults_hint,
                R.string.settings_restore_defaults,
                onRestoreDefaults
            )
        }
        refreshValues()
    }

    fun refreshValues() {
        fontRow.setValue(activity.getText(appearance.textSizeLabel))
        val brand = appearance.brand
        themeRow.setValue(activity.getString(brand.label))
        themeRow.rowValue.setCompoundDrawablesRelative(brand.createSwatch(activity, 12), null, null, null)
    }

    fun close() {
        dialog?.dismiss()
    }

    private fun addSection(title: Int): LinearLayout {
        val section = ItemSettingsSectionBinding.inflate(activity.layoutInflater, binding.settingsSections, true)
        section.sectionTitle.setText(title)
        return section.sectionRows
    }

    private fun LinearLayout.addRow(label: Int, action: () -> Unit): ItemSettingsRowBinding {
        if (childCount > 0) addDivider()
        return ItemSettingsRowBinding.inflate(activity.layoutInflater, this, true).apply {
            rowLabel.setText(label)
            root.setOnClickListener { action() }
        }
    }

    private fun LinearLayout.addDivider() {
        addView(View(context).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            setBackgroundColor(activity.getColor(R.color.settings_divider))
        }, LinearLayout.LayoutParams(MATCH_PARENT, dp(1)).apply {
            marginStart = dp(16)
            marginEnd = dp(16)
        })
    }

    private fun ItemSettingsRowBinding.setValue(value: CharSequence) {
        rowValue.text = value
        rowValue.visibility = View.VISIBLE
    }

    private fun showAbout() {
        val sheet = BottomSheetDialog(activity, R.string.settings_about)
        val version = activity.getString(R.string.app_update_current_version, BuildConfig.VERSION_NAME)
        sheet.setBody(message(activity.getString(R.string.settings_about_app, version)))
        sheet.addAction(R.string.settings_project_page, onClick = onOpenProject)
        show(sheet)
    }

    private fun confirm(title: Int, description: Int, action: Int, onConfirm: () -> Unit) {
        val sheet = BottomSheetDialog(activity, title)
        sheet.setBody(message(activity.getText(description)))
        sheet.addAction(R.string.cancel)
        sheet.addAction(action, onClick = onConfirm)
        show(sheet)
    }

    private fun show(sheet: BottomSheetDialog) {
        close()
        dialog = sheet
        sheet.setOnDismissListener { if (dialog === sheet) dialog = null }
        sheet.show()
    }

    private fun message(message: CharSequence) = TextView(activity).apply {
        text = message
        textSize = 15f
        setTextColor(activity.getColor(R.color.start_page_search_text))
        setPaddingRelative(dp(24), dp(8), dp(24), dp(8))
    }

    private fun dp(value: Int): Int =
        (value * activity.resources.displayMetrics.density + 0.5f).toInt()
}
