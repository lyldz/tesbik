package com.lyldz.tesbik.physics

import com.lyldz.tesbik.domain.TesbihRoundModel

/**
 * Pure vertical strand layout shared by the physics engine and the canvas.
 *
 * Coordinates are bead-diameter units from the gap centre (the same frame as
 * [DurakState.yFromGapCenterD]): upper slot 0 rests at -1.2D, lower slot 0 at
 * +1.2D. Keeping one implementation guarantees the drawn bead positions, the
 * separator seats and the engine's rope-drive heights never drift apart.
 *
 * Rules mirrored by the collision invariant:
 *  - stationary slots are 1.0D apart plus any separator seam extra (0.4D);
 *  - a moving bead crosses only the free open gap (1.4D) from its source slot
 *    and is clamped at progress 1 (contact, centre distance >= 1.0D);
 *  - [slideOffsetD] is a uniform post-collision seating shift applied to every
 *    item, so relative spacing is unchanged while the stacks slide 1.0D into
 *    their new rest slots after a landing.
 */
object StrandLayoutMath {

    const val SEAM_EXTRA_D = TesbihPhysicsEngine.DURAK_SEAM_EXTRA_D

    fun upperNumber(target: Int?, counter: Int, index: Int): Int {
        val cycle = TesbihRoundModel.strandCycleForTarget(target)
        return if (cycle != null) {
            Math.floorMod(counter + index, cycle) + 1
        } else {
            counter + 1 + index
        }
    }

    fun lowerNumber(target: Int?, counter: Int, index: Int): Int {
        val cycle = TesbihRoundModel.strandCycleForTarget(target)
        return if (cycle != null) {
            Math.floorMod(counter - 1 - index, cycle) + 1
        } else {
            counter - index
        }
    }

    fun seamsExtraAfterD(target: Int?, number: Int): Float {
        val safeTarget = target?.takeIf { it > 0 } ?: return 0f
        return if (
            (TesbihRoundModel.hasImameSlot(safeTarget) &&
                (number == TesbihRoundModel.MAX_BEADS ||
                    number == TesbihRoundModel.IMAME_POSITION)) ||
            TesbihRoundModel.shouldShowDividerAfter(safeTarget, number)
        ) {
            SEAM_EXTRA_D
        } else {
            0f
        }
    }

    fun dragDirection(dragProgress: Float): Int = when {
        dragProgress > DRAG_EPSILON -> 1
        dragProgress < -DRAG_EPSILON -> -1
        else -> 0
    }

    fun dragBeadNumber(
        target: Int?,
        counter: Int,
        inFlightDirections: IntArray,
        inFlightCount: Int,
        direction: Int,
    ): Int {
        val cycle = TesbihRoundModel.strandCycleForTarget(target)
        return if (direction > 0) {
            var pendingDown = 0
            for (i in 0 until inFlightCount) {
                if (inFlightDirections[i] > 0) pendingDown++
            }
            if (cycle != null) {
                Math.floorMod(counter + pendingDown, cycle) + 1
            } else {
                counter + pendingDown + 1
            }
        } else {
            var pendingUp = 0
            for (i in 0 until inFlightCount) {
                if (inFlightDirections[i] < 0) pendingUp++
            }
            if (counter > 0) {
                (counter - pendingUp).coerceAtLeast(1)
            } else if (cycle != null) {
                (cycle - pendingUp).coerceAtLeast(0)
            } else {
                0
            }
        }
    }

    /**
     * Fills caller-owned probe arrays with the engine in-flight beads followed
     * by the finger-held bead (when not already represented as in flight).
     * Probe progress is always the 0..1 free-gap travel fraction.
     */
    fun fillProbes(
        target: Int?,
        counter: Int,
        inFlightNumbers: IntArray,
        inFlightDirections: IntArray,
        inFlightProgress: FloatArray,
        inFlightCount: Int,
        dragProgress: Float,
        outNumbers: IntArray,
        outDirections: IntArray,
        outProgress: FloatArray,
    ): Int {
        var count = 0
        val capacity = minOf(outNumbers.size, outDirections.size, outProgress.size)
        for (i in 0 until inFlightCount) {
            if (count >= capacity) break
            outNumbers[count] = inFlightNumbers[i]
            outDirections[count] = inFlightDirections[i]
            outProgress[count] = inFlightProgress[i].coerceIn(0f, 1f)
            count++
        }
        val dragDir = dragDirection(dragProgress)
        if (dragDir != 0) {
            val dragNumber = dragBeadNumber(
                target = target,
                counter = counter,
                inFlightDirections = inFlightDirections,
                inFlightCount = inFlightCount,
                direction = dragDir,
            )
            var dragIsInFlight = false
            for (i in 0 until inFlightCount) {
                if (inFlightDirections[i] == dragDir && inFlightNumbers[i] == dragNumber) {
                    dragIsInFlight = true
                    break
                }
            }
            if (!dragIsInFlight && count < capacity) {
                outNumbers[count] = dragNumber
                outDirections[count] = dragDir
                outProgress[count] = TesbihPhysicsEngine.dragToGapProgress(dragProgress)
                count++
            }
        }
        return count
    }

    /** Upper-stack slot centre Y (bead-diameter units from gap centre). */
    fun upperSlotYD(
        target: Int?,
        counter: Int,
        probeNumbers: IntArray,
        probeDirections: IntArray,
        probeProgress: FloatArray,
        probeCount: Int,
        slot: Int,
        slideOffsetD: Float,
    ): Float {
        var upperExtra = 0f
        val incomingUpper = nextLandingIndex(probeDirections, probeProgress, probeCount, -1)
        if (incomingUpper >= 0) {
            upperExtra += seamsExtraAfterD(target, probeNumbers[incomingUpper]) *
                probeProgress[incomingUpper].coerceIn(0f, 1f)
        }
        var y = 0f
        var i = 0
        while (i <= slot) {
            val number = upperNumber(target, counter, i)
            y = TesbihPhysicsEngine.DURAK_SLOT_UPPER_Y_D - i - upperExtra
            if (i == slot) break
            val seam = seamsExtraAfterD(target, number)
            if (seam > 0f) {
                val leave = leavingProgress(
                    probeNumbers = probeNumbers,
                    probeDirections = probeDirections,
                    probeProgress = probeProgress,
                    probeCount = probeCount,
                    numberA = number,
                    numberB = upperNumber(target, counter, i + 1),
                    leavingDirection = 1,
                )
                upperExtra += seam * (1f - leave)
            }
            i++
        }
        return y + slideOffsetD
    }

    /** Lower-stack slot centre Y (bead-diameter units from gap centre). */
    fun lowerSlotYD(
        target: Int?,
        counter: Int,
        probeNumbers: IntArray,
        probeDirections: IntArray,
        probeProgress: FloatArray,
        probeCount: Int,
        slot: Int,
        slideOffsetD: Float,
    ): Float {
        var lowerExtra = 0f
        val incomingDown = nextLandingIndex(probeDirections, probeProgress, probeCount, 1)
        val slot0Number = lowerNumber(target, counter, 0)
        if (incomingDown >= 0) {
            val seam0 = seamsExtraAfterD(target, slot0Number)
            if (seam0 > 0f) {
                lowerExtra += seam0 * probeProgress[incomingDown].coerceIn(0f, 1f)
            }
        }
        var y = 0f
        var j = 0
        while (j <= slot) {
            val number = lowerNumber(target, counter, j)
            if (j > 0) {
                val seam = seamsExtraAfterD(target, number)
                if (seam > 0f) {
                    val leave = leavingProgress(
                        probeNumbers = probeNumbers,
                        probeDirections = probeDirections,
                        probeProgress = probeProgress,
                        probeCount = probeCount,
                        numberA = lowerNumber(target, counter, j - 1),
                        numberB = number,
                        leavingDirection = -1,
                    )
                    lowerExtra += seam * (1f - leave)
                }
            }
            y = TesbihPhysicsEngine.DURAK_SLOT_LOWER_Y_D + j + lowerExtra
            j++
        }
        return y + slideOffsetD
    }

    fun upperSlotIndex(target: Int?, counter: Int, beadNumber: Int): Int {
        val cycle = TesbihRoundModel.strandCycleForTarget(target)
        return if (cycle != null) {
            Math.floorMod(beadNumber - 1 - counter, cycle)
        } else {
            beadNumber - 1 - counter
        }
    }

    fun lowerSlotIndex(target: Int?, counter: Int, beadNumber: Int): Int {
        val cycle = TesbihRoundModel.strandCycleForTarget(target)
        return if (cycle != null) {
            Math.floorMod(counter - beadNumber, cycle)
        } else {
            counter - beadNumber
        }
    }

    fun movingItemYD(baseRestYD: Float, direction: Int, gapProgress: Float): Float =
        baseRestYD + direction * gapProgress.coerceIn(0f, 1f) *
            TesbihPhysicsEngine.GAP_TO_DIAMETER_RATIO

    /**
     * Hard contact clamp for a moving bead/imame against one obstacle.
     *
     * The moving item starts at [baseYD] and travels along [direction] (+1
     * down, -1 up). Obstacles on its destination side of the source slot can
     * never be crossed: the returned Y keeps centre distance >=
     * [movingHalfD] + [neighborHalfD]. Obstacles already behind the source
     * are ignored, so a bead is never pushed backwards by its own previous
     * stack slot.
     */
    fun constrainMovingYD(
        proposedYD: Float,
        movingHalfD: Float,
        direction: Int,
        baseYD: Float,
        neighborYD: Float,
        neighborHalfD: Float,
    ): Float {
        val required = movingHalfD + neighborHalfD
        return if (direction > 0) {
            if (neighborYD > baseYD + CONTACT_EPSILON_D) {
                maxOf(baseYD, minOf(proposedYD, neighborYD - required))
            } else {
                proposedYD
            }
        } else {
            if (neighborYD < baseYD - CONTACT_EPSILON_D) {
                minOf(baseYD, maxOf(proposedYD, neighborYD + required))
            } else {
                proposedYD
            }
        }
    }

    private const val CONTACT_EPSILON_D = 1e-4f

    private fun nextLandingIndex(
        directions: IntArray,
        progress: FloatArray,
        count: Int,
        direction: Int,
    ): Int {
        var best = -1
        var bestProgress = -1f
        for (i in 0 until count) {
            if (directions[i] == direction && bestProgress < progress[i]) {
                best = i
                bestProgress = progress[i]
            }
        }
        return best
    }

    private fun leavingProgress(
        probeNumbers: IntArray,
        probeDirections: IntArray,
        probeProgress: FloatArray,
        probeCount: Int,
        numberA: Int,
        numberB: Int,
        leavingDirection: Int,
    ): Float {
        var progress = 0f
        for (i in 0 until probeCount) {
            if (
                probeDirections[i] == leavingDirection &&
                (probeNumbers[i] == numberA || probeNumbers[i] == numberB) &&
                probeProgress[i] > progress
            ) {
                progress = probeProgress[i]
            }
        }
        return progress.coerceIn(0f, 1f)
    }

    private const val DRAG_EPSILON = 0.001f
}
