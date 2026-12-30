package com.lyldz.tesbik.audio

import com.lyldz.tesbik.data.BeadMaterial

/**
 * Broad acoustic surface families used to shape the shared fallback clips.
 * Every [BeadMaterial] is listed explicitly so a new material cannot compile
 * without choosing a profile.
 */
enum class BeadAcousticClass {
    WOOD_MATTE,
    STONE_BRIGHT
}

/**
 * Pure acoustic trim applied on top of a [BeadSampleSelector.Selection] for
 * the fallback clips introduced with #17. The five original recorded
 * materials keep an identity trim so their recordings stay untouched.
 */
data class BeadAcousticProfile(
    val playbackRateMultiplier: Float,
    val volumeMultiplier: Float
) {
    companion object {
        val IDENTITY = BeadAcousticProfile(
            playbackRateMultiplier = 1.0f,
            volumeMultiplier = 1.0f
        )
    }
}

/**
 * Pure-JVM acoustic shaping rules for bead collision clips.
 *
 * The 43 original OGG recordings and [BeadSampleSelector]'s +/-2% variation
 * contract are never modified. Trims are applied only to fallback clips
 * (`isFallbackClip == true`, i.e. the #17 materials that borrow one of the
 * five recorded sets) and only to normal bead collisions; durak/round clips
 * are intentionally outside this profile.
 */
object BeadAcousticProfiles {

    const val MIN_PLAYBACK_RATE_MULTIPLIER = 0.5f
    const val MAX_PLAYBACK_RATE_MULTIPLIER = 2.0f
    const val MIN_VOLUME_MULTIPLIER = 0.0f
    const val MAX_VOLUME_MULTIPLIER = 1.0f

    const val WOOD_MATTE_PLAYBACK_RATE = 0.95f
    const val WOOD_MATTE_VOLUME = 0.94f
    const val STONE_BRIGHT_PLAYBACK_RATE = 1.03f
    const val STONE_BRIGHT_VOLUME = 1.0f

    private val WOOD_MATTE_PROFILE = BeadAcousticProfile(
        playbackRateMultiplier = WOOD_MATTE_PLAYBACK_RATE,
        volumeMultiplier = WOOD_MATTE_VOLUME
    )
    private val STONE_BRIGHT_PROFILE = BeadAcousticProfile(
        playbackRateMultiplier = STONE_BRIGHT_PLAYBACK_RATE,
        volumeMultiplier = STONE_BRIGHT_VOLUME
    )

    /** Comprehensive mapping over all eight materials (exhaustive `when`). */
    fun acousticClassFor(material: BeadMaterial): BeadAcousticClass = when (material) {
        BeadMaterial.KUKA,
        BeadMaterial.OLTU,
        BeadMaterial.ABANOZ -> BeadAcousticClass.WOOD_MATTE

        BeadMaterial.KEHRIBAR,
        BeadMaterial.ATES_KEHRIBAR,
        BeadMaterial.INCI,
        BeadMaterial.YESIM,
        BeadMaterial.FIRUZE -> BeadAcousticClass.STONE_BRIGHT
    }

    /**
     * True only for the #17 materials that reuse one of the five recorded
     * clip sets instead of owning their own recording. The five original
     * recordings always report false, so their playback is never trimmed.
     */
    fun isFallbackClip(material: BeadMaterial): Boolean = when (material) {
        BeadMaterial.KEHRIBAR,
        BeadMaterial.INCI,
        BeadMaterial.OLTU,
        BeadMaterial.KUKA,
        BeadMaterial.YESIM -> false

        BeadMaterial.ATES_KEHRIBAR,
        BeadMaterial.FIRUZE,
        BeadMaterial.ABANOZ -> true
    }

    /** Returns the acoustic trim for [material]; identity for real recordings. */
    fun profileFor(material: BeadMaterial): BeadAcousticProfile {
        if (!isFallbackClip(material)) return BeadAcousticProfile.IDENTITY
        return when (acousticClassFor(material)) {
            BeadAcousticClass.WOOD_MATTE -> WOOD_MATTE_PROFILE
            BeadAcousticClass.STONE_BRIGHT -> STONE_BRIGHT_PROFILE
        }
    }

    /**
     * Applies the material profile to a bead collision selection without
     * touching the selector itself. Playback rate is clamped to 0.5..2.0 and
     * volume to 0..1 so a corrupt/out-of-range input can never reach
     * [android.media.SoundPool.play] unsafely.
     */
    fun applyToSelection(
        selection: BeadSampleSelector.Selection,
        material: BeadMaterial
    ): BeadSampleSelector.Selection {
        val profile = profileFor(material)
        return selection.copy(
            playbackRate = clampPlaybackRate(
                selection.playbackRate * profile.playbackRateMultiplier
            ),
            volume = clampVolume(selection.volume * profile.volumeMultiplier)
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
