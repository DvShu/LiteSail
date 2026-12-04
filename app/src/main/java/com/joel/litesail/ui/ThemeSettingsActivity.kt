package com.joel.litesail.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.RadioButton
import com.joel.litesail.R
import com.joel.litesail.databinding.ActivityThemeSettingsBinding
import com.joel.litesail.databinding.ItemThemeOptionBinding
import kotlin.math.roundToInt

internal class ThemeSettingsActivity : AppearanceActivity() {
    private lateinit var binding: ActivityThemeSettingsBinding
    private lateinit var selectedBrand: Brand
    private val cards = mutableMapOf<Brand, ItemThemeOptionBinding>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val savedSelection = savedInstanceState?.getString(SELECTED_BRAND)
        selectedBrand = Brand.entries.firstOrNull { it.key == savedSelection } ?: appearance.brand
        binding = ActivityThemeSettingsBinding.inflate(layoutInflater)
        window.setBackgroundDrawableResource(R.color.settings_background)
        binding.root.applyWindowInsets()
        setContentView(binding.root)
        binding.settingsHeader.settingsTitle.setText(R.string.settings_theme)
        with(binding.settingsHeader.settingsBack) {
            background = RippleDrawable(
                getColorStateList(R.color.start_page_search_ripple),
                rounded(getColor(R.color.settings_divider), 24),
                null
            )
            imageTintList = getColorStateList(R.color.settings_text)
            setOnClickListener { finish() }
        }

        for (brand in Brand.entries) {
            addPalette(brand)
        }
        binding.applyTheme.setOnClickListener {
            appearance.brand = selectedBrand
            finish()
        }
        renderSelection()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(SELECTED_BRAND, selectedBrand.key)
    }

    private fun addPalette(brand: Brand) {
        val themeContext = ContextThemeWrapper(this, brand.theme)
        val card = ItemThemeOptionBinding.inflate(LayoutInflater.from(themeContext), binding.themeOptions, true)
        cards[brand] = card
        val accent = getColor(brand.accent)
        val surface = getColor(R.color.settings_surface)
        card.themeName.setText(brand.label)
        card.themeSample.background = rounded(themeContext.getColor(R.color.start_page_glow), 17)
        card.themeLogo.background = rounded(accent, 30)
        card.themeSliderTrack.background = rounded(getColor(R.color.settings_divider), 5)
        card.themeSliderFill.background = rounded(accent, 5)
        card.themeSliderThumb.background = rounded(surface, 12, accent)
        card.root.foreground = RippleDrawable(
            themeContext.getColorStateList(R.color.start_page_search_ripple),
            null,
            rounded(Color.WHITE, 22)
        )
        card.root.contentDescription = getText(brand.label)
        card.root.accessibilityDelegate = object : View.AccessibilityDelegate() {
            @Suppress("DEPRECATION")
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                info.className = RadioButton::class.java.name
                info.isCheckable = true
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                    val checkedState = if (host.isSelected) AccessibilityNodeInfo.CHECKED_STATE_TRUE
                        else AccessibilityNodeInfo.CHECKED_STATE_FALSE
                    info.setChecked(checkedState)
                } else {
                    info.isChecked = host.isSelected
                }
            }
        }
        card.root.setOnClickListener {
            if (selectedBrand == brand) return@setOnClickListener
            selectedBrand = brand
            renderSelection()
        }
    }

    private fun renderSelection() {
        val surface = getColor(R.color.settings_surface)
        for ((brand, card) in cards) {
            val checked = brand == selectedBrand
            val accent = getColor(brand.accent)
            card.root.isSelected = checked
            card.root.background = rounded(surface, 22, if (checked) accent else null)
            card.themeSelected.background = rounded(if (checked) accent else Color.TRANSPARENT, 12, accent)
            card.themeSelected.setImageResource(if (checked) R.drawable.ic_theme_selected else 0)
        }
        val themeContext = cards.getValue(selectedBrand).root.context
        val onAccent = themeContext.getColor(R.color.start_page_on_accent)
        binding.applyTheme.setTextColor(onAccent)
        binding.applyTheme.background = RippleDrawable(
            ColorStateList.valueOf(onAccent).withAlpha(38),
            rounded(getColor(selectedBrand.accent), 27),
            null
        )
    }

    private fun rounded(fill: Int, radiusDp: Int, stroke: Int? = null) = GradientDrawable().apply {
        cornerRadius = dp(radiusDp)
        setColor(fill)
        if (stroke != null) setStroke(dp(2).roundToInt(), stroke)
    }

    private fun dp(value: Int) =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics)

    private companion object {
        const val SELECTED_BRAND = "selected_brand"
    }
}

internal fun Brand.createSwatch(context: Context, sizeDp: Int): GradientDrawable {
    val size = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, sizeDp.toFloat(), context.resources.displayMetrics
    ).roundToInt()
    return GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(context.getColor(accent))
        setBounds(0, 0, size, size)
    }
}
