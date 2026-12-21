package com.pdfreader.app.quran

/**
 * The words of the 15 sajdat al-tilawa that the printed mushaf draws a line above (the small ۩ sign at the end of the ayah stays too).
 * Key = global ayah index of the ayah that HOLDS the words, value = their word positions in that ayah (0-based, as the reader splits it).
 * Where the Hafs numbering puts the sajda sign on the ayah after the words (27:26 and 41:38), the key is the ayah with the words
 * (27:25 and 41:37).
 */
internal object QuranSajda {
    private val words: Map<Int, IntRange> = mapOf(
        1159 to 10..10,   // 7:206   يَسْجُدُونَ
        1721 to 1..1,     // 13:15   يَسْجُدُ
        1950 to 6..6,     // 16:50   يُؤْمَرُونَ
        2137 to 0..1,     // 17:109  وَيَخِرُّونَ لِلْأَذْقَانِ
        2307 to 26..27,   // 19:58   خَرُّوا۟ سُجَّدًا
        2612 to 4..4,     // 22:18   يَسْجُدُ
        2671 to 4..4,     // 22:77   وَٱسْجُدُوا۟
        2914 to 3..3,     // 25:60   ٱسْجُدُوا۟
        3183 to 0..1,     // 27:25   أَلَّا يَسْجُدُوا۟
        3517 to 7..8,     // 32:15   خَرُّوا۟ سُجَّدًا
        3993 to 29..30,   // 38:24   وَخَرَّ رَاكِعًا
        4254 to 11..12,   // 41:37   وَٱسْجُدُوا۟ لِلَّهِ
        4845 to 0..0,     // 53:62   فَٱسْجُدُوا۟
        5904 to 5..5,     // 84:21   يَسْجُدُونَ
        6124 to 3..3      // 96:19   وَٱسْجُدْ
    )

    /** The word positions in ayah [g] to draw the sajda line above, or null. */
    fun words(g: Int): IntRange? = words[g]
}
