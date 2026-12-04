package com.joel.litesail.ui

import android.content.Context
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import com.joel.litesail.R

abstract class AppearanceActivity(private val useAppTheme: Boolean = true) : ComponentActivity() {
    internal lateinit var appearance: AppearancePreferences
        private set
    protected var isDarkMode = false
        private set
    private lateinit var appliedBrand: Brand
    private var appliedFontScale: Float? = null

    protected val appearanceChanged: Boolean
        get() = appearance.fontScaleOverride != appliedFontScale ||
            (useAppTheme && (appearance.brand != appliedBrand || appearance.darkMode != isDarkMode))

    override fun attachBaseContext(newBase: Context) {
        appearance = AppearancePreferences(newBase)
        isDarkMode = appearance.darkMode
        appliedBrand = appearance.brand
        appliedFontScale = appearance.fontScaleOverride
        super.attachBaseContext(newBase)
        applyOverrideConfiguration(Configuration().apply {
            fontScale = appliedFontScale ?: 0f
            if (useAppTheme) {
                uiMode = if (isDarkMode) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
            }
        })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        if (useAppTheme) setTheme(appliedBrand.theme)
        super.onCreate(savedInstanceState)
    }
}

internal enum class Brand(val key: String, val theme: Int, val label: Int, val accent: Int) {
    TEAL("teal", R.style.Theme_LiteSail, R.string.settings_brand_teal, R.color.teal_accent),
    BLUE("blue", R.style.Theme_LiteSail_Blue, R.string.settings_brand_blue, R.color.blue_accent),
    PURPLE("purple", R.style.Theme_LiteSail_Purple, R.string.settings_brand_purple, R.color.purple_accent),
    GREEN("green", R.style.Theme_LiteSail_Green, R.string.settings_brand_green, R.color.green_accent),
    PINK("pink", R.style.Theme_LiteSail_Pink, R.string.settings_brand_pink, R.color.pink_accent),
    ORANGE("orange", R.style.Theme_LiteSail_Orange, R.string.settings_brand_orange, R.color.orange_accent)
}

internal enum class AppTextSize(val percent: Int, val label: Int) {
    SMALL(85, R.string.settings_font_small),
    SLIGHTLY_SMALL(90, R.string.settings_font_slightly_small),
    STANDARD(100, R.string.settings_font_standard),
    SLIGHTLY_LARGE(115, R.string.settings_font_slightly_large),
    LARGE(130, R.string.settings_font_large),
    EXTRA_LARGE(150, R.string.settings_font_extra_large),
    LARGEST(170, R.string.settings_font_largest)
}

internal class AppearancePreferences(context: Context) {
    private val preferences = context.getSharedPreferences("appearance", Context.MODE_PRIVATE)

    var brand: Brand
        get() = preferences.getString("brand", null).let { key ->
            Brand.entries.firstOrNull { it.key == key } ?: Brand.TEAL
        }
        set(value) = preferences.edit().putString("brand", value.key).apply()

    var darkMode: Boolean
        get() = preferences.getBoolean("dark_mode", false)
        set(value) = preferences.edit().putBoolean("dark_mode", value).apply()

    var textSize: AppTextSize
        get() {
            val percent = preferences.getInt(TEXT_SIZE_KEY, AppTextSize.STANDARD.percent)
            return AppTextSize.entries.firstOrNull { it.percent == percent } ?: AppTextSize.STANDARD
        }
        set(value) = preferences.edit().putInt(TEXT_SIZE_KEY, value.percent).apply()

    var followSystemTextSize: Boolean
        get() = preferences.getBoolean("follow_system_text_size", false)
        set(value) = preferences.edit().putBoolean("follow_system_text_size", value).apply()

    val fontScaleOverride: Float?
        get() = if (followSystemTextSize) null else textSize.percent / 100f

    val textSizeLabel: Int
        get() = if (followSystemTextSize) R.string.settings_font_system else textSize.label

    fun reset() = preferences.edit().clear().apply()

    private companion object {
        // Retain the saved size when upgrading from the webpage-only setting.
        const val TEXT_SIZE_KEY = "text_zoom"
    }
}
