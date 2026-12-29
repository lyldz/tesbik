package com.lyldz.tesbik.audio

import com.lyldz.tesbik.data.BeadMaterial
import java.util.Random
import kotlin.math.pow

/**
 * Pure-JVM clip picker for the real CC0 bead recordings.
 *
 * Each material and the durak event own an independent shuffled deck, so all
 * clips are used evenly and the same clip index can never play twice in a row.
 * Every draw also gets a subtle +/-2% playback-rate drift and a +/-1 dB level
 * variation on top of the impact-speed driven volume curve.
 */
class BeadSampleSelector(
    private val random: Random = Random()
) {

    data class Selection(
        val clipIndex: Int,
        val playbackRate: Float,
        val volume: Float
    )

    private class DeckState(
        val count: Int,
        val order: IntArray,
        var cursor: Int = 0,
        var lastIndex: Int = -1
    )

    private val lock = Any()
    private val decks = HashMap<String, DeckState>()

    /**
     * Picks the next bead clip for [material]. [impactSpeedNormalized] is the
     * 0..1 collision speed reported by the physics engine; higher speeds map to
     * louder hits while remaining inside [MIN_VOLUME, MAX_VOLUME].
     */
    fun selectBead(
        material: BeadMaterial,
        impactSpeedNormalized: Float,
        clipCount: Int
    ): Selection = synchronized(lock) {
        select(
            key = "bead:${material.name}",
            impactSpeedNormalized = impactSpeedNormalized,
            clipCount = clipCount,
            isDurak = false,
            isDurakLanded = false
        )
    }

    /**
     * Picks the next milestone / round-complete clip. Durak hits use a higher
     * baseline volume so 33/66/99 stops and round transitions stay distinct
     * from normal bead clicks.
     */
    fun selectDurak(
        impactSpeedNormalized: Float,
        clipCount: Int
    ): Selection = synchronized(lock) {
        select(
            key = "durak",
            impactSpeedNormalized = impactSpeedNormalized,
            clipCount = clipCount,
            isDurak = true,
            isDurakLanded = false
        )
    }

    /**
     * Picks a noticeably softer durak clip for the independent separator's
     * later landing. It shares the durak deck so the same clip never repeats
     * back-to-back with the milestone bead hit.
     */
    fun selectDurakLanded(
        impactSpeedNormalized: Float,
        clipCount: Int
    ): Selection = synchronized(lock) {
        select(
            key = "durak",
            impactSpeedNormalized = impactSpeedNormalized,
            clipCount = clipCount,
            isDurak = false,
            isDurakLanded = true
        )
    }

    private fun select(
        key: String,
        impactSpeedNormalized: Float,
        clipCount: Int,
        isDurak: Boolean,
        isDurakLanded: Boolean
    ): Selection {
        require(clipCount > 0) { "clipCount must be positive" }
        val clipIndex = nextIndex(key, clipCount)
        val playbackRate = MIN_PLAYBACK_RATE +
            random.nextFloat() * (MAX_PLAYBACK_RATE - MIN_PLAYBACK_RATE)

        val impact = if (impactSpeedNormalized.isFinite()) {
            impactSpeedNormalized.coerceIn(0f, 1f)
        } else {
            DEFAULT_IMPACT
        }
        val baseVolume = when {
            isDurakLanded -> DURAK_LANDED_MIN_BASE_VOLUME + DURAK_LANDED_VOLUME_SPAN * impact
            isDurak -> DURAK_MIN_BASE_VOLUME + DURAK_VOLUME_SPAN * impact
            else -> MIN_VOLUME + BEAD_VOLUME_SPAN * impact
        }
        val variationDb = MIN_LEVEL_VARIATION_DB +
            random.nextFloat() * (MAX_LEVEL_VARIATION_DB - MIN_LEVEL_VARIATION_DB)
        val rawVolume = baseVolume * 10f.pow(variationDb / 20f)
        val volume = if (isDurakLanded) {
            rawVolume.coerceIn(MIN_VOLUME, DURAK_LANDED_MAX_VOLUME)
        } else {
            rawVolume.coerceIn(MIN_VOLUME, MAX_VOLUME)
        }

        return Selection(
            clipIndex = clipIndex,
            playbackRate = playbackRate.coerceIn(MIN_PLAYBACK_RATE, MAX_PLAYBACK_RATE),
            volume = volume
        )
    }

    private fun nextIndex(key: String, count: Int): Int {
        var state = decks[key]
        if (state == null || state.count != count) {
            state = DeckState(count = count, order = IntArray(count) { it })
            decks[key] = state
        }
        if (state.cursor >= state.count) {
            shuffle(state.order)
            if (state.count > 1 && state.order[0] == state.lastIndex) {
                val swapIndex = 1 + random.nextInt(state.count - 1)
                val first = state.order[0]
                state.order[0] = state.order[swapIndex]
                state.order[swapIndex] = first
            }
            state.cursor = 0
        }
        val next = state.order[state.cursor]
        state.cursor++
        state.lastIndex = next
        return next
    }

    private fun shuffle(order: IntArray) {
        for (i in order.size - 1 downTo 1) {
            val j = random.nextInt(i + 1)
            val tmp = order[i]
            order[i] = order[j]
            order[j] = tmp
        }
    }

    companion object {
        const val MIN_PLAYBACK_RATE = 0.98f
        const val MAX_PLAYBACK_RATE = 1.02f
        const val MIN_VOLUME = 0.25f
        const val MAX_VOLUME = 1.0f

        private const val DEFAULT_IMPACT = 0.5f
        private const val BEAD_VOLUME_SPAN = 0.70f // 0.25 .. 0.95 before variation
        private const val DURAK_MIN_BASE_VOLUME = 0.80f
        private const val DURAK_VOLUME_SPAN = 0.18f // 0.80 .. 0.98 before variation
        const val DURAK_LANDED_MIN_BASE_VOLUME = 0.36f
        const val DURAK_LANDED_VOLUME_SPAN = 0.14f // 0.36 .. 0.50 before variation
        const val DURAK_LANDED_MAX_VOLUME = 0.58f
        private const val MIN_LEVEL_VARIATION_DB = -1.0f
        private const val MAX_LEVEL_VARIATION_DB = 1.0f
    }
}
