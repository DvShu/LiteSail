package com.joel.litesail.ui

/** Owns the single bottom sheet belonging to a page or feature. */
internal class BottomSheetHost {
    private var current: BottomSheetDialog? = null

    fun show(sheet: BottomSheetDialog) {
        dismiss()
        current = sheet
        sheet.setOnDismissListener { if (current === sheet) current = null }
        sheet.show()
    }

    fun dismiss() {
        val sheet = current
        current = null
        sheet?.dismiss()
    }
}
