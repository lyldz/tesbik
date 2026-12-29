package com.lyldz.tesbik.domain

/**
 * Pure structural model for the tesbih round layout and the bottom checkpoint
 * indicators. It keeps the 99+1 imame indexing, the 33/66 divider seams and
 * the 1..100 checkpoint states in one testable place, independent of Android
 * rendering or the physics engine.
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

    /**
     * True only for the maximum (100) mode's position 100. Positions 1..99
     * are ordinary beads, position 100 is the single imame, so one round has
     * 99 beads + 1 imame = 100 total positions.
     */
    fun isImamePosition(target: Int?, position: Int): Boolean =
        target == IMAME_POSITION && position == IMAME_POSITION

    /** Number of ordinary beads in a round (100 mode has 99 beads + imame). */
    fun beadCountForTarget(target: Int?): Int? = when {
        target == null || target <= 0 -> null
        target == IMAME_POSITION -> MAX_BEADS
        else -> target
    }

    /** Number of counted positions in a round (100 mode includes the imame). */
    fun positionCountForTarget(target: Int?): Int? =
        target?.takeIf { it > 0 }

    /**
     * Divider disks (pul / nisane) are threaded directly on the cord after
     * bead 33 and bead 66 only. Position 99 in the 100 mode is followed by
     * the imame, not by a divider disk.
     */
    fun shouldShowDividerAfter(target: Int?, position: Int): Boolean =
        target != null && target > 0 &&
            position <= target &&
            (position == DIVIDER_AFTER_FIRST || position == DIVIDER_AFTER_SECOND)

    /**
     * Bottom checkpoint state for the current round.
     *
     * - 1..32: 0 filled
     * - 33..65: 1 filled
     * - 66..99: 2 filled
     * - 100 (or a completed 100 round, which resets counter to 0 and bumps
     *   completedRounds): all 3 filled and glowing warmly with the
     *   BUGUN YUZ milestone cue.
     *
     * Targets 33 and 99 keep the same section logic with 1 and 3 blocks.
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
            else -> ((target + CHECKPOINT_INTERVAL - 1) / CHECKPOINT_INTERVAL)
                .coerceIn(1, 5)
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
        var filled = 0
        for (i in 0 until blocks) {
            val boundary = if (target == IMAME_POSITION && i == blocks - 1) {
                target
            } else {
                minOf((i + 1) * CHECKPOINT_INTERVAL, target)
            }
            if (safeCounter >= boundary) filled++
        }
        return RoundCheckpoints(
            blocks = blocks,
            filled = filled.coerceIn(0, blocks),
            glowing = false,
            completedRound = false,
            milestone100 = false
        )
    }
}
