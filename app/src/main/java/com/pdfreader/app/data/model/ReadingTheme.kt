package com.pdfreader.app.data.model

import android.graphics.Color
import com.pdfreader.app.ui.base.L

/** The paper of a PDF page. A light colour also tints the page itself (see ScanFilter); a dark one is the area around it. */
enum class ReadingTheme(
    private val icon: String,
    private val en: String,
    private val ar: String,
    val backgroundColor: Int,
    val nightFilterColor: Int = Color.TRANSPARENT
) {
    WHITE(    "☀️", "White",      "أبيض",       Color.WHITE),
    CREAM(    "🍦", "Cream",      "كريمي",      Color.parseColor("#FBF4E2")),
    SEPIA(    "📜", "Sepia",      "بني فاتح",   Color.parseColor("#F4ECD8")),
    SAND(     "🏜", "Sand",       "رملي",       Color.parseColor("#EBDDC1")),
    MINT(     "🌿", "Mint",       "نعناعي",     Color.parseColor("#E4F1E6")),
    MIST(     "🌫", "Mist",       "ضبابي",      Color.parseColor("#E6EDF3")),
    BLUSH(    "🌸", "Blush",      "وردي",       Color.parseColor("#F8E8E8")),
    DARK(     "🌑", "Dark",       "داكن",       Color.parseColor("#1E1E1E")),
    NIGHT(    "🌚", "Night",      "ليلي",       Color.parseColor("#0D0D0D")),
    BLACK(    "⬛", "Black",      "أسود",       Color.BLACK),
    NO_BLUE(  "🟠", "No Blue",    "بلا ضوء أزرق", Color.parseColor("#2A1A00"), Color.parseColor("#99FF8C00")),
    GREEN(    "🟢", "Eye Care",   "راحة العين", Color.parseColor("#0D1A0D"), Color.parseColor("#33004400"));

    val label: String get() = icon + " " + L.t(en, ar)
}
