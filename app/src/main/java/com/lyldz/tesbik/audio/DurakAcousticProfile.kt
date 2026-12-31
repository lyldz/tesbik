package com.lyldz.tesbik.audio

import com.lyldz.tesbik.data.BeadMaterial

/**
 * Pure acoustic trim applied to the shared CC0 durak clips (33/66/99 seams and
 * the independent separator landing). The three original `durak_hit_*.ogg`
 * recordings are never modified; each material family simply re-voices them
 * with a distinct pitch and gain so a walnut, pearl, amber or turquoise tesbih
 * gets its own divider ring.
 */
data class DurakAcousticProfile(
    val playbackRateMultiplier: Float,
    val volumeMultiplier: Float,
)

object DurakAcousticProfiles {

    const val MIN_PLAYBACK_RATE_MULTIPLIER = 0.5f
    const val MAX_PLAYBACK_RATE_MULTIPLIER = 2.0f
    const val MIN_VOLUME_MULTIPLIER = 0.0f
    const val MAX_VOLUME_MULTIPLIER = 1.0f

    /** Deep warm bronze/wood family: Kuka 0.88x, Abanoz 0.84x. */
    val KUKA_PROFILE = DurakAcousticProfile(playbackRateMultiplier = 0.88f, volumeMultiplier = 0.94f)
    val ABANOZ_PROFILE = DurakAcousticProfile(playbackRateMultiplier = 0.84f, volumeMultiplier = 0.90f)

    /** Soft pearl: Inci 0.97x. */
    val INCI_PROFILE = DurakAcousticProfile(playbackRateMultiplier = 0.97f, volumeMultiplier = 0.95f)

    /** Glassy amber / fire amber: Kehribar 1.03x, Ates Kehribar 1.07x. */
    val KEHRIBAR_PROFILE = DurakAcousticProfile(playbackRateMultiplier = 1.03f, volumeMultiplier = 0.98f)
    val ATES_KEHRIBAR_PROFILE = DurakAcousticProfile(playbackRateMultiplier = 1.07f, volumeMultiplier = 1.00f)

    /** Crisp stone family: Oltu 1.10x, Yesim 1.13x, Firuze 1.17x. */
    val OLTU_PROFILE = DurakAcousticProfile(playbackRateMultiplier = 1.10f, volumeMultiplier = 0.97f)
    val YESIM_PROFILE = DurakAcousticProfile(playbackRateMultiplier = 1.13f, volumeMultiplier = 0.93f)
    val FIRUZE_PROFILE = DurakAcousticProfile(playbackRateMultiplier = 1.17f, volumeMultiplier = 0.91f)

    /** Exhaustive per-material durak trim over all eight materials. */
    fun profileFor(material: BeadMaterial): DurakAcousticProfile = when (material) {
        BeadMaterial.KEHRIBAR -> KEHRIBAR_PROFILE
        BeadMaterial.ATES_KEHRIBAR -> ATES_KEHRIBAR_PROFILE
        BeadMaterial.INCI -> INCI_PROFILE
        BeadMaterial.OLTU -> OLTU_PROFILE
        BeadMaterial.KUKA -> KUKA_PROFILE
        BeadMaterial.ABANOZ -> ABANOZ_PROFILE
        BeadMaterial.YESIM -> YESIM_PROFILE
        BeadMaterial.FIRUZE -> FIRUZE_PROFILE
    }

    /**
     * Applies the material durak trim to a selector result without touching
     * the selector's deck or +/-2% drift contract. Rate is clamped to 0.5..2.0
     * and volume to 0..1 before reaching SoundPool.
     */
    fun applyToSelection(
        selection: BeadSampleSelector.Selection,
        material: BeadMaterial,
    ): BeadSampleSelector.Selection {
        val profile = profileFor(material)
        return selection.copy(
            playbackRate = clampPlaybackRate(selection.playbackRate * profile.playbackRateMultiplier),
            volume = clampVolume(selection.volume * profile.volumeMultiplier),
        )
    }

    fun clampPlaybackRate(rate: Float): Float {
        if (!rate.isFinite()) return 1.0f
        return rate.coerceIn(MIN_PLAYBACK_RATE_MULTIPLIER, MAX_PLAYBACK_RATE_MULTIPLIER)
    }

    fun clampVolume(volume: Float): Float {
        if (!volume.isFinite()) return 1.0f
        return volume.coerceIn(MIN_VOLUME_MULTIPLIER, MAX_VOLUME_MULTIPLIER)
    }
}
