package com.lyldz.tesbik.domain

/**
 * Pure structural model for the tesbih round layout and the bottom checkpoint
 * indicators. It keeps the 99+1 imame indexing, the 33/66 divider seams and
 * the 1..100 checkpoint states in one testable place, independent of Android
 * rendering or the physics engine.
 *
 * Round layouts:
 *  - 33 mode: 33 counted beads, with a small divider disk after bead 33.
 *  - 99 mode: 99 counted beads + 1 non-counted imame at position 100. The
 *    imame is a strand slot after bead 99; passing it completes the round
 *    without incrementing the bead counter.
 *  - 100 mode: 99 counted beads + 1 counted imame at position 100.
 *  - Serbest: unlimited counted beads, no separators.
 */
data class RoundCheckpoints(
    val blocks: Int,
    val filled: Int,
    val glowing: Boolean,
    val completedRound: Boolean,
    val milestone100: Boolean
) {
    companion object {
        val NONE = RoundCheckpoints(
            blocks = 0,
            filled = 0,
            glowing = false,
            completedRound = false,
            milestone100 = false
        )
    }
}

object TesbihRoundModel {

    const val CHECKPOINT_INTERVAL = 33
    const val MAX_BEADS = 99
    const val IMAME_POSITION = 100
    const val ROUND_100_POSITIONS = 100
    const val DIVIDER_AFTER_FIRST = 33
    const val DIVIDER_AFTER_SECOND = 66
    const val MAX_CUSTOM_CHECKPOINT_BLOCKS = 5

    /**
     * True when the round layout carries a big imame slot after the 99 beads.
     * Both the 99 mode (imame is not counted) and the 100 mode (imame is
     * counted as position 100) have the imame at [IMAME_POSITION].
     */
    fun hasImameSlot(target: Int?): Boolean =
        target == MAX_BEADS || target == IMAME_POSITION

    /**
     * True for position 100 of the 99 and 100 modes. Positions 1..99 are
     * ordinary beads in both layouts.
     */
    fun isImamePosition(target: Int?, position: Int): Boolean =
        hasImameSlot(target) && position == IMAME_POSITION

    /**
     * True only in the maximum (100) mode, where passing the imame also counts
     * as position 100. In 99 mode the imame is a non-counted separator: it
     * closes the round without adding a count.
     */
    fun isImameCounted(target: Int?): Boolean = target == IMAME_POSITION

    /**
     * Number of strand slots in one round cycle. The 99 mode cycles through
     * 1..99 beads plus the imame at 100, exactly like the 100 mode layout, so
     * the imame is always visible right after bead 99.
     */
    fun strandCycleForTarget(target: Int?): Int? = when {
        target == null || target <= 0 -> null
        hasImameSlot(target) -> IMAME_POSITION
        else -> target
    }

    /** Number of ordinary counted beads in a round (99/100 have 99 beads). */
    fun beadCountForTarget(target: Int?): Int? = when {
        target == null || target <= 0 -> null
        hasImameSlot(target) -> MAX_BEADS
        else -> target
    }

    /**
     * Number of counted positions in a round. The 100 mode counts the imame as
     * position 100; the 99 mode imame is not counted.
     */
    fun positionCountForTarget(target: Int?): Int? =
        target?.takeIf { it > 0 }

    /**
     * Divider disks (pul / nisane) are threaded directly on the cord after
     * bead 33 and bead 66 only. Position 99 in the 99/100 modes is followed by
     * the big imame, not by a divider disk.
     */
    fun shouldShowDividerAfter(target: Int?, position: Int): Boolean =
        target != null && target > 0 &&
            position <= target &&
            (position == DIVIDER_AFTER_FIRST || position == DIVIDER_AFTER_SECOND)

    /**
     * Largest legal counter value for a finite [target]. The 99/100 layouts
     * count at most 99 beads (the imame at position 100 closes the round and
     * resets the counter to 0); other finite targets stop at the target.
     * Returns null for free mode (unbounded counter).
     */
    fun maxCounterForTarget(target: Int?): Int? = when {
        target == null || target <= 0 -> null
        hasImameSlot(target) -> MAX_BEADS
        else -> target
    }

    /** Clamps a persisted/restored counter to the range legal for [target]. */
    fun sanitizeCounterForTarget(counter: Int, target: Int?): Int {
        val safe = counter.coerceAtLeast(0)
        val max = maxCounterForTarget(target) ?: return safe
        return safe.coerceAtMost(max)
    }

    /**
     * Bottom checkpoint state for the current round.
     *
     * The original 33, 99 and 100 modes keep their exact contract:
     * - 1..32: 0 filled
     * - 33..65: 1 filled
     * - 66..99: 2 filled
     * - 100 (or a completed 100 round, which resets counter to 0 and bumps
     *   completedRounds): all 3 filled and glowing warmly with the
     *   BUGUN YUZ milestone cue.
     *
     * Other finite targets (including targets above 165, where the block count
     * is capped at five) fill proportionally to [target], so a counter below
     * the target never shows all blocks filled. All arithmetic uses Long to
     * stay overflow-safe for large targets.
     */
    fun checkpoints(
        target: Int?,
        counter: Int,
        completedRounds: Int
    ): RoundCheckpoints {
        if (target == null || target <= 0) return RoundCheckpoints.NONE
        val safeCounter = counter.coerceAtLeast(0)
        val blocks = when (target) {
            IMAME_POSITION -> 3
            else -> (
                (target.toLong() + CHECKPOINT_INTERVAL - 1) / CHECKPOINT_INTERVAL
                ).toInt().coerceIn(1, MAX_CUSTOM_CHECKPOINT_BLOCKS)
        }
        val completed = completedRounds > 0 && safeCounter == 0
        val reachedTarget = safeCounter >= target
        if (completed || reachedTarget) {
            return RoundCheckpoints(
                blocks = blocks,
                filled = blocks,
                glowing = true,
                completedRound = true,
                milestone100 = target == IMAME_POSITION
            )
        }
        val filled = if (target == IMAME_POSITION) {
            // 100 mode: 33/65 boundaries, with the final block reached at 100.
            var count = 0
            for (i in 0 until blocks) {
                val boundary = if (i == blocks - 1) {
                    target
                } else {
                    minOf((i + 1) * CHECKPOINT_INTERVAL, target)
                }
                if (safeCounter >= boundary) count++
            }
            count
        } else {
            (
                safeCounter.toLong() * blocks.toLong() / target.toLong()
                ).toInt()
        }
        return RoundCheckpoints(
            blocks = blocks,
            filled = filled.coerceIn(0, blocks - 1),
            glowing = false,
            completedRound = false,
            milestone100 = false
        )
    }

    /**
     * Visual checkpoints for the custom-target series mode. The number of
     * sections is capped at five and the fill boundaries are proportional to
     * the target instead of the 33/66 physics thresholds. Completion still
     * follows the same filled/glowing cue, but never uses the 100-mode
     * milestone flag.
     */
    fun customCheckpoints(
        target: Int?,
        counter: Int,
        completedRounds: Int
    ): RoundCheckpoints {
        if (target == null || target <= 0) return RoundCheckpoints.NONE
        val blocks = (
            (target.toLong() + CHECKPOINT_INTERVAL - 1) / CHECKPOINT_INTERVAL
            ).toInt().coerceIn(1, MAX_CUSTOM_CHECKPOINT_BLOCKS)
        val safeCounter = counter.coerceAtLeast(0)
        val completed = completedRounds > 0 && safeCounter == 0
        val reachedTarget = safeCounter >= target
        if (completed || reachedTarget) {
            return RoundCheckpoints(
                blocks = blocks,
                filled = blocks,
                glowing = true,
                completedRound = true,
                milestone100 = false
            )
        }
        val filled = (
            safeCounter.toLong() * blocks.toLong() / target.toLong()
            ).toInt().coerceIn(0, blocks - 1)
        return RoundCheckpoints(
            blocks = blocks,
            filled = filled,
            glowing = false,
            completedRound = false,
            milestone100 = false
        )
    }
}
