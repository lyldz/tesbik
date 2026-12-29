package com.lyldz.tesbik.data

object TesbihPresets {
    val PRESETS: List<ZikirItem> = listOf(
        ZikirItem(
            id = "estagfirullah",
            name = "Estağfirullah",
            arabic = "أَسْتَغْفِرُ اللَّهَ",
            defaultTarget = 99
        ),
        ZikirItem(
            id = "subhanallah",
            name = "Sübhanallah",
            arabic = "سُبْحَانَ اللَّهِ",
            defaultTarget = 33
        ),
        ZikirItem(
            id = "elhamdulillah",
            name = "Elhamdülillah",
            arabic = "الْحَمْدُ لِلَّهِ",
            defaultTarget = 33
        ),
        ZikirItem(
            id = "allahuekber",
            name = "Allahu Ekber",
            arabic = "اللَّهُ أَكْبَرُ",
            defaultTarget = 33
        ),
        ZikirItem(
            id = "salavat",
            name = "Salavat",
            arabic = "اللَّهُمَّ صَلِّ عَلَى مُحَمَّدٍ",
            defaultTarget = 99
        ),
        ZikirItem(
            id = "lailaheillallah",
            name = "Lâ ilâhe illallah",
            arabic = "لَا إِلَهَ إِلَّا اللَّهُ",
            defaultTarget = 100
        )
    )

    /** Convenience alias for callers that prefer a descriptive name. */
    val defaultZikirs: List<ZikirItem> get() = PRESETS
}
