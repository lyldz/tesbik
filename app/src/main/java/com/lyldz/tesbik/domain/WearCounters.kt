package com.lyldz.tesbik.domain

import com.lyldz.tesbik.data.BeadMaterial

/**
 * Permanent per-material wear ledger. `lifetimeTotals` and `seeds` are kept
 * outside the resettable counter snapshot so counter resets and wear toggles
 * can never erase them.
 */
data class WearCounters(
    val lifetimeTotals: Map<BeadMaterial, Long> = emptyMap(),
    val seeds: Map<BeadMaterial, Long> = emptyMap()
) {
    fun lifetimeTotal(material: BeadMaterial): Long =
        (lifetimeTotals[material] ?: 0L).coerceAtLeast(0L)

    fun seed(material: BeadMaterial): Long = seeds[material] ?: 0L

    val hasAnyLifetime: Boolean
        get() = lifetimeTotals.values.any { it > 0L }

    /**
     * Applies one accepted count event for [material]. Only positive counts
     * add lifetime wear; undo pulls never remove permanent aging. The seed is
     * fixed on the first positive count and never regenerated afterwards.
     */
    fun withAcceptedCount(
        material: BeadMaterial,
        delta: Int,
        seedCandidate: Long = 0L
    ): WearCounters {
        if (delta <= 0) return this
        val currentSeed = seed(material)
        val nextSeed = when {
            currentSeed != 0L -> currentSeed
            seedCandidate != 0L -> seedCandidate
            else -> 0L
        }
        val currentLifetime = lifetimeTotal(material)
        val nextLifetime = incrementLifetimeTotal(currentLifetime, delta)
        val nextLifetimes = if (nextLifetime != currentLifetime) {
            lifetimeTotals + (material to nextLifetime)
        } else {
            lifetimeTotals
        }
        val nextSeeds = if (nextSeed != currentSeed) {
            seeds + (material to nextSeed)
        } else {
            seeds
        }
        return copy(lifetimeTotals = nextLifetimes, seeds = nextSeeds)
    }

    /** Fills a missing seed for persisted lifetime wear from an older install. */
    fun withMissingSeed(material: BeadMaterial, candidate: Long): WearCounters {
        if (candidate == 0L || seed(material) != 0L) return this
        return copy(seeds = seeds + (material to candidate))
    }

    /** Counter/daily reset never alters permanent wear counters. */
    fun afterCounterReset(): WearCounters = this

    /** Hiding the visual wear layer never alters lifetime or seed. */
    fun afterWearToggle(): WearCounters = this

    companion object {
        fun incrementLifetimeTotal(current: Long, delta: Int): Long {
            val base = current.coerceAtLeast(0L)
            val increment = delta.coerceAtLeast(0).toLong()
            return if (base > Long.MAX_VALUE - increment) {
                Long.MAX_VALUE
            } else {
                base + increment
            }
        }
    }
}
