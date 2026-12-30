package com.lyldz.tesbik.audio

import com.lyldz.tesbik.data.BeadMaterial

/**
 * Maps every bead material to one of the existing CC0 recorded clip sets in
 * `res/raw`. New materials share the closest existing set instead of adding
 * synthetic or duplicate audio files.
 */
internal enum class BeadSoundFamily(val key: String) {
    KEHRIBAR("kehribar"),
    INCI("inci"),
    OLTU("oltu"),
    KUKA("kuka"),
    YESIM("yesim"),
}

internal object BeadSoundCatalog {
    const val CLIPS_PER_BEAD_SET = 8
    const val DURAK_CLIPS = 3

    fun familyFor(material: BeadMaterial): BeadSoundFamily = when (material) {
        BeadMaterial.KEHRIBAR, BeadMaterial.ATES_KEHRIBAR -> BeadSoundFamily.KEHRIBAR
        BeadMaterial.INCI -> BeadSoundFamily.INCI
        BeadMaterial.OLTU -> BeadSoundFamily.OLTU
        BeadMaterial.KUKA, BeadMaterial.ABANOZ -> BeadSoundFamily.KUKA
        // Firuze is a natural stone: the fuller stone-on-stone Yeşim set is
        // closer to its mineral timbre than the shorter black-marble Oltu set.
        BeadMaterial.YESIM, BeadMaterial.FIRUZE -> BeadSoundFamily.YESIM
    }

    /** All 43 existing raw OGG files (5 bead sets x 8 + 3 durak clips). */
    fun rawClipNames(): List<String> = buildList {
        for (family in BeadSoundFamily.values()) {
            for (index in 0 until CLIPS_PER_BEAD_SET) {
                add("bead_${family.key}_$index.ogg")
            }
        }
        for (index in 0 until DURAK_CLIPS) {
            add("durak_hit_$index.ogg")
        }
    }
}
