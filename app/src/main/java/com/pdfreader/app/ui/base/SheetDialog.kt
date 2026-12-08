package com.pdfreader.app.ui.base

import android.content.Context
import android.view.Gravity
import android.view.ViewGroup
import androidx.appcompat.app.AlertDialog

/**
 * The app's pop-up dialogs. Same calls as [AlertDialog.Builder]; the look (rounded sheet, choices as cards, palette colours)
 * comes from the theme (Booky.AlertTheme), and here the dialog is anchored to the bottom edge like the Appearance sheet.
 */
object SheetDialog {

    class Builder(context: Context) : AlertDialog.Builder(context) {
        override fun create(): AlertDialog {
            val dlg = super.create()
            dlg.window?.apply {
                setGravity(Gravity.BOTTOM)
                setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            }
            return dlg
        }
    }
}
