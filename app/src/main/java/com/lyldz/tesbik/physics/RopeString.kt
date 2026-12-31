package com.lyldz.tesbik.physics

import kotlin.math.abs
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Reusable sampled view of the rope centre curve, owned by the engine and
 * refreshed on every [TesbihPhysicsEngine.snapshot] read.
 *
 * - [x] is the absolute lateral centre position in bead-diameter units
 *   (includes the natural rest curve), linearly interpolated between the two
 *   most recent fixed simulation steps.
 * - [slope] is `d(x)/d(s)` in bead-diameter units per unit screen height where
 *   `s` runs from 0 (top edge) to 1 (bottom edge).
 * - [restX] is the natural rest curve at the same nodes.
 *
 * The arrays are reused across frames so drawing never allocates per frame.
 */
class RopeCurveSample(val nodeCount: Int) {
    val x = FloatArray(nodeCount)
    val slope = FloatArray(nodeCount)
    val restX = FloatArray(nodeCount)
    var interpolationAlpha: Float = 0f
        internal set
}

/**
 * Pure Kotlin 1D lateral rope model `x(s, t)`.
 *
 * The rope spans the full screen height with [nodeCount] nodes (24..32) and
 * stores only the lateral deviation from a gentle natural rest curve plus its
 * lateral velocity. Neighbour spring forces are computed from that deviation
 * and integrated with semi-implicit (symplectic) Euler at a fixed
 * [FIXED_DT] = 1/120 s. A frame is split into at most [MAX_SUBSTEPS] fixed
 * steps and long pauses are clamped/dropped so the simulation can never
 * explode or spend unbounded time catching up.
 *
 * Both ends are pinned at lateral position 0 and every interior node is
 * clamped to ±[maxLateralD] so the rope can never leave the screen bounds.
 *
 * Notes on the rest curve: the string carries the weight of the beads, so it
 * hangs almost taut with only a subtle natural S-bow (amplitude
 * [restAmplitudeD] around 0.03 bead diameters). When no force is applied the
 * deviation is exactly zero, so the rope holds the natural curve without any
 * shimmer; after a disturbance the heavily damped waves settle back to that
 * same natural curve.
 */
class RopeString(
    val nodeCount: Int = DEFAULT_NODE_COUNT,
    val springStiffness: Float = DEFAULT_SPRING_STIFFNESS,
    val damping: Float = DEFAULT_DAMPING,
    val nodeMass: Float = DEFAULT_NODE_MASS,
    val restAmplitudeD: Float = DEFAULT_REST_AMPLITUDE_D,
    val maxLateralD: Float = DEFAULT_MAX_LATERAL_D,
) {
    companion object {
        /** Fixed simulation step for the rope (seconds). */
        const val FIXED_DT = 1f / 120f

        /** At most this many fixed rope steps are integrated per rendered frame. */
        const val MAX_SUBSTEPS = 4

        /** Largest frame delta accepted by [stepFrame] (anything longer is clamped). */
        const val MAX_FRAME_DT = FIXED_DT * MAX_SUBSTEPS

        const val MIN_NODE_COUNT = 24
        const val MAX_NODE_COUNT = 32
        const val DEFAULT_NODE_COUNT = 28

        /** Default strand tension: taut but not rigid, ~0.8 s fundamental sway. */
        const val DEFAULT_SPRING_STIFFNESS = 4800f

        /** Stiffest spring covered by the stability contract/tests. */
        const val STIFFEST_SPRING_STIFFNESS = 5200f

        /** Viscous lateral damping: heavy, critically armed settle (~0.6 s). */
        const val DEFAULT_DAMPING = 14f

        const val DEFAULT_NODE_MASS = 1f

        /** Lightest node covered by the stability contract/tests. */
        const val LIGHTEST_NODE_MASS = 0.55f

        /** Subtle natural rest bow in bead-diameter units (taut weighted strand). */
        const val DEFAULT_REST_AMPLITUDE_D = 0.03f

        /** Lateral screen bound in bead-diameter units (keeps the rope on-screen). */
        const val DEFAULT_MAX_LATERAL_D = 0.65f

        /** Largest horizontal drag target accepted from a gesture. */
        const val MAX_HORIZONTAL_DRAG_D = 0.45f

        /** Horizontal finger grab actuator (distributed over 3 nearest nodes). */
        const val GRAB_STIFFNESS = 9000f
        const val GRAB_DAMPING = 95f

        /** Vertical-pull / descending-bead local lateral bend actuator. */
        const val BEND_STIFFNESS = 3200f
        const val BEND_DAMPING = 55f

        /**
         * Amplitude of the local lateral bow caused by a full vertical pull.
         * Tightened from 0.32D to 0.07D so the bead slides along the strand
         * axis and only leaves a faint tension ripple instead of pulling the
         * cord sideways like a dangling weight.
         */
        const val VERTICAL_BEND_D = 0.07f

        const val SETTLE_DEVIATION_D = 0.0005f
        const val SETTLE_VELOCITY_D = 0.01f

        private const val MAX_VELOCITY_D_PER_SEC = 40f
        private const val NEAREST_NODE_COUNT = 3
        private const val WEIGHT_HALF_OFFSET = 0.5f
        private const val TWO_PI = 6.2831855f

        // Explicit semi-implicit Euler stability envelope at FIXED_DT. The
        // documented stiffest/lightest parameters sit inside these ratios; any
        // even more extreme caller input is clamped onto the stable envelope
        // instead of exploding.
        private const val MAX_STABLE_SPRING_RATIO = 10000f
        private const val MAX_STABLE_GRAB_RATIO = 17000f
        private const val MAX_STABLE_BEND_RATIO = 12000f
    }

    init {
        require(nodeCount in MIN_NODE_COUNT..MAX_NODE_COUNT) {
            "Rope node count must be in $MIN_NODE_COUNT..$MAX_NODE_COUNT, was $nodeCount"
        }
        require(springStiffness.isFinite() && springStiffness > 0f) {
            "springStiffness must be positive"
        }
        require(damping.isFinite() && damping >= 0f) {
            "damping must be non-negative"
        }
        require(nodeMass.isFinite() && nodeMass > 0f) {
            "nodeMass must be positive"
        }
        require(maxLateralD.isFinite() && maxLateralD > 0f) {
            "maxLateralD must be positive"
        }
    }

    /** Natural rest lateral centre curve in bead-diameter units. */
    private val restX = FloatArray(nodeCount)
    /** Lateral deviation from [restX], in bead-diameter units. */
    private val deviation = FloatArray(nodeCount)
    /** Deviation before the most recent fixed step, used for drawing interpolation. */
    private val previousDeviation = FloatArray(nodeCount)
    /** Lateral velocity in bead-diameter units per second. */
    private val velocity = FloatArray(nodeCount)
    /** Scratch acceleration buffer; reused every fixed step. */
    private val acceleration = FloatArray(nodeCount)
    /** Scratch 3-node weighted touch distribution. */
    private val touchIndices = IntArray(NEAREST_NODE_COUNT)
    private val touchWeights = FloatArray(NEAREST_NODE_COUNT)

    private var fixedAccumulator = 0f
    private var horizontalActive = false
    private var horizontalTargetD = 0f
    private var horizontalYFraction = 0.5f
    private var verticalBendActive = false
    private var verticalBendTargetD = 0f
    private var verticalBendYFraction = 0.5f

    private val effectiveSpringStiffness =
        springStiffness.coerceAtMost(MAX_STABLE_SPRING_RATIO * nodeMass)
    private val effectiveGrabStiffness =
        GRAB_STIFFNESS.coerceAtMost(MAX_STABLE_GRAB_RATIO * nodeMass)
    private val effectiveBendStiffness =
        BEND_STIFFNESS.coerceAtMost(MAX_STABLE_BEND_RATIO * nodeMass)
    // Damping stability envelope for semi-implicit Euler: c * dt / m must stay
    // below 2 so velocity damping never flips sign and rings or explodes.
    private val maxStableDamping = 1.8f * nodeMass / FIXED_DT
    private val effectiveDamping = damping.coerceAtMost(maxStableDamping)
    private val effectiveGrabDamping = GRAB_DAMPING.coerceAtMost(maxStableDamping)
    private val effectiveBendDamping = BEND_DAMPING.coerceAtMost(maxStableDamping)

    init {
        val span = (nodeCount - 1).toFloat()
        for (i in 0 until nodeCount) {
            if (i == 0 || i == nodeCount - 1) {
                restX[i] = 0f
                continue
            }
            val s = i / span
            // Natural S-bow: dominant sine over the full height with a soft
            // asymmetric bow. Both ends are exactly pinned at zero.
            restX[i] = restAmplitudeD * (
                0.75f * sin(TWO_PI * s) +
                    0.25f * sin((PI * s).toFloat())
                )
        }
    }

    val interpolationAlpha: Float
        get() = (fixedAccumulator / FIXED_DT).coerceIn(0f, 1f)

    /** Current absolute lateral centre position at [index] (rest + deviation). */
    fun currentXD(index: Int): Float = restX[index] + deviation[index]

    /** Current lateral deviation from the natural rest curve at [index]. */
    fun currentDeviationD(index: Int): Float = deviation[index]

    /** Current lateral velocity at [index] in bead-diameter units per second. */
    fun currentVelocityD(index: Int): Float = velocity[index]

    /** Natural rest lateral position at [index]. */
    fun restXD(index: Int): Float = restX[index]

    /** Linearly interpolated deviation between the last two fixed steps. */
    fun sampledDeviationD(index: Int, alpha: Float): Float {
        val a = alpha.coerceIn(0f, 1f)
        return previousDeviation[index] + (deviation[index] - previousDeviation[index]) * a
    }

    /** Linearly interpolated absolute lateral position in bead diameters. */
    fun sampledXD(index: Int, alpha: Float): Float = restX[index] + sampledDeviationD(index, alpha)

    /** Max absolute deviation from the rest curve at the given interpolation alpha. */
    fun maxAbsDeviationD(alpha: Float = 1f): Float {
        var maxValue = 0f
        for (i in 1 until nodeCount - 1) {
            val value = abs(sampledDeviationD(i, alpha))
            if (value > maxValue) maxValue = value
        }
        return maxValue
    }

    /** Max absolute lateral position from the screen centre line at [alpha]. */
    fun maxAbsXD(alpha: Float = 1f): Float {
        var maxValue = 0f
        for (i in 1 until nodeCount - 1) {
            val value = abs(sampledXD(i, alpha))
            if (value > maxValue) maxValue = value
        }
        return maxValue
    }

    /** True once both deviation and velocity have settled below the given epsilons. */
    fun isAtRest(
        deviationEpsilonD: Float = 0.002f,
        velocityEpsilonD: Float = 0.05f,
    ): Boolean {
        for (i in 1 until nodeCount - 1) {
            if (abs(deviation[i]) >= deviationEpsilonD) return false
            if (abs(velocity[i]) >= velocityEpsilonD) return false
        }
        return true
    }

    /** True while a horizontal finger grab force is active. */
    val isHorizontalDragActive: Boolean
        get() = horizontalActive

    /** True while a vertical-pull / flight local bend actuator is active. */
    val isVerticalBendActive: Boolean
        get() = verticalBendActive

    /** Clears all motion, forces and the interpolation history back to rest. */
    fun reset() {
        deviation.fill(0f)
        previousDeviation.fill(0f)
        velocity.fill(0f)
        acceleration.fill(0f)
        fixedAccumulator = 0f
        horizontalActive = false
        horizontalTargetD = 0f
        horizontalYFraction = 0.5f
        verticalBendActive = false
        verticalBendTargetD = 0f
        verticalBendYFraction = 0.5f
    }

    /**
     * Starts/updates the horizontal finger grab. [targetDeviationD] is the
     * finger displacement from the touch-down point in bead-diameter units and
     * [yFraction] is the touched height (0 = top edge, 1 = bottom edge). The
     * force is distributed over the 3 nearest nodes around [yFraction].
     */
    fun applyHorizontalDrag(targetDeviationD: Float, yFraction: Float) {
        if (!targetDeviationD.isFinite() || !yFraction.isFinite()) return
        horizontalActive = true
        horizontalTargetD = targetDeviationD.coerceIn(-MAX_HORIZONTAL_DRAG_D, MAX_HORIZONTAL_DRAG_D)
        horizontalYFraction = yFraction.coerceIn(0f, 1f)
    }

    /**
     * Releases the horizontal grab while keeping the current velocities so the
     * rope swings and settles naturally.
     */
    fun endHorizontalDrag() {
        horizontalActive = false
        horizontalTargetD = 0f
    }

    /** Releases the horizontal grab and stops the rope where it is. */
    fun cancelHorizontalDrag() {
        horizontalActive = false
        horizontalTargetD = 0f
        for (i in 1 until nodeCount - 1) velocity[i] = 0f
    }

    /**
     * Drives a local lateral bow used by vertical pulls and descending beads.
     * The bend follows the touched/active height and is released with
     * [clearVerticalBend] so the rope returns to its natural rest curve.
     */
    fun applyVerticalBend(targetDeviationD: Float, yFraction: Float) {
        if (!targetDeviationD.isFinite() || !yFraction.isFinite()) return
        verticalBendActive = true
        verticalBendTargetD = targetDeviationD.coerceIn(-maxLateralD, maxLateralD)
        verticalBendYFraction = yFraction.coerceIn(0f, 1f)
    }

    fun clearVerticalBend() {
        verticalBendActive = false
        verticalBendTargetD = 0f
    }

    /**
     * Adds a local lateral velocity impulse (bead-diameter units per second)
     * weighted over the 3 nearest nodes at [yFraction]. Used for small local
     * collision recoil and finger-release momentum, never for a whole-column
     * vertical bounce.
     */
    fun addLateralImpulse(yFraction: Float, impulseDPerSec: Float) {
        if (!impulseDPerSec.isFinite() || !yFraction.isFinite()) return
        computeTouchWeights(yFraction, touchIndices, touchWeights)
        for (j in 0 until NEAREST_NODE_COUNT) {
            val index = touchIndices[j]
            val next = velocity[index] + touchWeights[j] * impulseDPerSec
            velocity[index] = next.coerceIn(-MAX_VELOCITY_D_PER_SEC, MAX_VELOCITY_D_PER_SEC)
        }
    }

    /**
     * Writes the weighted 3-node distribution used for a touch at
     * [yFraction] into caller-owned arrays and returns the node count.
     */
    fun touchDistribution(
        yFraction: Float,
        outIndices: IntArray,
        outWeights: FloatArray,
    ): Int {
        if (outIndices.size < NEAREST_NODE_COUNT || outWeights.size < NEAREST_NODE_COUNT) return 0
        computeTouchWeights(yFraction, outIndices, outWeights)
        return NEAREST_NODE_COUNT
    }

    /**
     * Advances the rope by [dtSec] using fixed [FIXED_DT] steps, at most
     * [MAX_SUBSTEPS] per frame. Long frame pauses are clamped and any backlog
     * is dropped so no catch-up spiral is possible. Returns the number of
     * fixed steps executed.
     */
    fun stepFrame(dtSec: Float): Int {
        if (!dtSec.isFinite() || dtSec <= 0f) return 0
        val clamped = dtSec.coerceAtMost(MAX_FRAME_DT)
        fixedAccumulator = (fixedAccumulator + clamped).coerceAtMost(MAX_FRAME_DT)
        var steps = 0
        while (
            fixedAccumulator >= FIXED_DT - 1e-6f &&
            steps < MAX_SUBSTEPS
        ) {
            stepFixed()
            fixedAccumulator -= FIXED_DT
            if (fixedAccumulator < 0f) fixedAccumulator = 0f
            steps++
        }
        // Any residual at/above one step after MAX_SUBSTEPS is stale backlog.
        if (fixedAccumulator >= FIXED_DT) fixedAccumulator = 0f
        return steps
    }

    /** Fills [out] with the interpolation-ready sampled curve at [alpha]. */
    fun fillSample(out: RopeCurveSample, alpha: Float = interpolationAlpha) {
        if (out.nodeCount != nodeCount) return
        out.interpolationAlpha = alpha.coerceIn(0f, 1f)
        for (i in 0 until nodeCount) {
            out.restX[i] = restX[i]
            out.x[i] = sampledXD(i, out.interpolationAlpha)
        }
        val invSpan = (nodeCount - 1).toFloat()
        for (i in 0 until nodeCount) {
            // Matches the derivative of the Catmull-Rom cubic used by the
            // drawn cord: interior nodes use the central difference and the
            // clamped end segments use half of the one-sided difference.
            val slope = when (i) {
                0 -> (out.x[1] - out.x[0]) * (0.5f * invSpan)
                nodeCount - 1 -> (out.x[nodeCount - 1] - out.x[nodeCount - 2]) * (0.5f * invSpan)
                else -> (out.x[i + 1] - out.x[i - 1]) * (0.5f * invSpan)
            }
            out.slope[i] = slope
        }
    }

    private fun stepFixed() {
        // Keep the previous state for drawing interpolation between the last
        // two fixed steps.
        deviation.copyInto(previousDeviation)

        for (i in 0 until nodeCount) acceleration[i] = 0f

        // 1) Neighbour tension springs + viscous lateral damping from the old
        //    state (two-pass semi-implicit Euler: forces first, then integrate).
        val invMass = 1f / nodeMass
        for (i in 1 until nodeCount - 1) {
            val laplacian = deviation[i - 1] - 2f * deviation[i] + deviation[i + 1]
            acceleration[i] =
                (effectiveSpringStiffness * laplacian - effectiveDamping * velocity[i]) * invMass
        }

        // 2) Horizontal finger grab distributed over the 3 nearest nodes.
        if (horizontalActive) {
            applyTouchActuator(
                yFraction = horizontalYFraction,
                targetD = horizontalTargetD,
                stiffness = effectiveGrabStiffness,
                dampingCoefficient = effectiveGrabDamping,
                invMass = invMass,
            )
        }

        // 3) Vertical-pull / descending-bead local lateral bend actuator.
        if (verticalBendActive && abs(verticalBendTargetD) > 1e-6f) {
            applyTouchActuator(
                yFraction = verticalBendYFraction,
                targetD = verticalBendTargetD,
                stiffness = effectiveBendStiffness,
                dampingCoefficient = effectiveBendDamping,
                invMass = invMass,
            )
        }

        // 4) Semi-implicit Euler: update velocity first, then position.
        for (i in 1 until nodeCount - 1) {
            val nextVelocity = (velocity[i] + acceleration[i] * FIXED_DT)
                .coerceIn(-MAX_VELOCITY_D_PER_SEC, MAX_VELOCITY_D_PER_SEC)
            velocity[i] = nextVelocity
            deviation[i] += nextVelocity * FIXED_DT
        }

        // 5) Screen bounds, non-finite guard and rest-state settling. Tiny
        //    residuals are snapped to exact zero so the resting rope never
        //    shimmers.
        for (i in 1 until nodeCount - 1) {
            if (!deviation[i].isFinite() || !velocity[i].isFinite()) {
                deviation[i] = 0f
                velocity[i] = 0f
                continue
            }
            val absoluteX = restX[i] + deviation[i]
            if (absoluteX > maxLateralD) {
                deviation[i] = maxLateralD - restX[i]
                velocity[i] = 0f
            } else if (absoluteX < -maxLateralD) {
                deviation[i] = -maxLateralD - restX[i]
                velocity[i] = 0f
            }
            if (
                abs(deviation[i]) < SETTLE_DEVIATION_D &&
                abs(velocity[i]) < SETTLE_VELOCITY_D
            ) {
                deviation[i] = 0f
                velocity[i] = 0f
            }
        }

        // Both ends stay pinned at the centre line.
        deviation[0] = 0f
        velocity[0] = 0f
        deviation[nodeCount - 1] = 0f
        velocity[nodeCount - 1] = 0f
    }

    private fun applyTouchActuator(
        yFraction: Float,
        targetD: Float,
        stiffness: Float,
        dampingCoefficient: Float,
        invMass: Float,
    ) {
        computeTouchWeights(yFraction, touchIndices, touchWeights)
        var localDeviation = 0f
        var localVelocity = 0f
        for (j in 0 until NEAREST_NODE_COUNT) {
            val index = touchIndices[j]
            localDeviation += touchWeights[j] * deviation[index]
            localVelocity += touchWeights[j] * velocity[index]
        }
        val force =
            stiffness * (targetD - localDeviation) - dampingCoefficient * localVelocity
        for (j in 0 until NEAREST_NODE_COUNT) {
            val index = touchIndices[j]
            acceleration[index] += touchWeights[j] * force * invMass
        }
    }

    private fun computeTouchWeights(
        yFraction: Float,
        outIndices: IntArray,
        outWeights: FloatArray,
    ) {
        val clampedY = if (yFraction.isFinite()) yFraction.coerceIn(0f, 1f) else 0.5f
        val u = clampedY * (nodeCount - 1)
        val center = u.roundToInt().coerceIn(2, nodeCount - 3)
        val first = center - 1
        outIndices[0] = first
        outIndices[1] = center
        outIndices[2] = center + 1
        var sum = 0f
        for (j in 0 until NEAREST_NODE_COUNT) {
            val index = outIndices[j]
            val weight = 1f / (WEIGHT_HALF_OFFSET + abs(u - index))
            outWeights[j] = weight
            sum += weight
        }
        val invSum = 1f / sum
        for (j in 0 until NEAREST_NODE_COUNT) {
            outWeights[j] *= invSum
        }
    }
}
