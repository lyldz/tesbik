package com.lyldz.tesbik.physics

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/**
 * Pure-Kotlin per-bead axial rotation simulation (`yaw` around the silk cord).
 *
 * When a thumb slides horizontally across a specific bead, that bead rolls in
 * place around its vertical silk axis like a real turned tesbih bead. On
 * release the horizontal thumb velocity becomes angular momentum that damps
 * smoothly via exact exponential viscous friction, making 60 Hz, 90 Hz and
 * 120 Hz trajectories mathematically consistent.
 *
 * All storage is fixed primitive arrays (zero allocations per frame).
 */
class BeadRotationState {

    companion object {
        /** Number of unique bead slots (1..99 beads + 100 imame). */
        const val SLOT_COUNT = 100

        /**
         * Roll factor relating thumb travel to rotation angle:
         * `deltaYaw = (dxPx / (radiusPx * widthRatio)) * ROLL_SENSITIVITY`.
         * Sliding across one full bead width turns the bead ~137 degrees.
         */
        const val ROLL_SENSITIVITY = 1.2f

        /** Viscous silk-cord friction (1/sec) applied in exact exp decay. */
        const val SPIN_DAMPING = 5.2f

        /** Maximum angular velocity accepted from a release flick (rad/sec). */
        const val MAX_SPIN_VELOCITY = 28f

        /** Velocity threshold below which spin snaps to exact zero (no jitter). */
        const val SETTLE_OMEGA_RAD_PER_SEC = 0.03f

        /** Largest frame delta accepted per step (matches physics engine). */
        const val MAX_DT_SEC = 0.032f

        /** Depth zone over which projected surface features fade at the limb. */
        const val LIMB_FADE_END_Z = 0.28f

        private const val TWO_PI = (PI * 2.0).toFloat()
        private const val PI_F = PI.toFloat()

        /** Maps any bead/imame number onto a stable 0..99 slot key. */
        fun slotForBeadNumber(beadNumber: Int): Int =
            Math.floorMod(beadNumber - 1, SLOT_COUNT)

        /** Wraps any finite angle into `(-PI, PI]`; non-finite becomes `0f`. */
        fun wrapAngleRad(angleRad: Float): Float {
            if (!angleRad.isFinite()) return 0f
            var a = angleRad % TWO_PI
            if (a > PI_F) a -= TWO_PI
            if (a <= -PI_F) a += TWO_PI
            return a
        }

        /** Normalized horizontal X projection `sin(phi + yaw)` on a unit cylinder. */
        fun projectedSin(phiRad: Float, yawRad: Float): Float =
            sin(wrapAngleRad(phiRad + yawRad))

        /** Depth facing viewer `cos(phi + yaw)` (`+1` center, `0` limb, `-1` back). */
        fun projectedCos(phiRad: Float, yawRad: Float): Float =
            cos(wrapAngleRad(phiRad + yawRad))

        /**
         * Smooth limb fade alpha for a feature at depth `z = cos(alpha)`:
         * strictly `0f` on the hidden back hemisphere (`z <= 0`), smoothly
         * ramping to `1f` by `z = LIMB_FADE_END_Z` so nothing pops at the edge.
         */
        fun limbFade(z: Float): Float {
            if (!z.isFinite() || z <= 0f) return 0f
            if (z >= LIMB_FADE_END_Z) return 1f
            val t = z / LIMB_FADE_END_Z
            return t * t * (3f - 2f * t)
        }

        /** Converts a horizontal finger displacement into an axial yaw delta. */
        fun displacementToDeltaYaw(
            displacementPx: Float,
            beadRadiusPx: Float,
            widthRatio: Float,
        ): Float {
            if (!displacementPx.isFinite() || !beadRadiusPx.isFinite() || !widthRatio.isFinite()) {
                return 0f
            }
            val effectiveRadius = (beadRadiusPx * widthRatio).coerceAtLeast(1f)
            return (displacementPx / effectiveRadius) * ROLL_SENSITIVITY
        }

        /** Converts a horizontal release velocity into a clamped angular speed. */
        fun velocityToOmega(
            velocityPxPerSec: Float,
            beadRadiusPx: Float,
            widthRatio: Float,
        ): Float {
            if (!velocityPxPerSec.isFinite() || !beadRadiusPx.isFinite() || !widthRatio.isFinite()) {
                return 0f
            }
            val effectiveRadius = (beadRadiusPx * widthRatio).coerceAtLeast(1f)
            val raw = (velocityPxPerSec / effectiveRadius) * ROLL_SENSITIVITY
            return raw.coerceIn(-MAX_SPIN_VELOCITY, MAX_SPIN_VELOCITY)
        }
    }

    private val yaw = FloatArray(SLOT_COUNT)
    private val omega = FloatArray(SLOT_COUNT)

    var activeDragSlot: Int = -1
        private set
    private var dragStartYaw: Float = 0f

    /** Current wrapped yaw angle (radians, `(-PI, PI]`) of [beadNumber]. */
    fun yawOf(beadNumber: Int): Float = yaw[slotForBeadNumber(beadNumber)]

    /** Current angular velocity (rad/sec) of [beadNumber]. */
    fun omegaOf(beadNumber: Int): Float = omega[slotForBeadNumber(beadNumber)]

    /** True if any bead currently holds non-zero spin velocity. */
    fun isAnySpinning(): Boolean {
        for (i in 0 until SLOT_COUNT) {
            if (omega[i] != 0f) return true
        }
        return false
    }

    /**
     * Begins or updates an interactive horizontal roll on [beadNumber].
     * [displacementPx] is the full horizontal displacement from touch-down, so
     * direction reversals track 1:1 with zero drift.
     */
    fun updateDragSpin(
        beadNumber: Int,
        displacementPx: Float,
        beadRadiusPx: Float,
        widthRatio: Float,
    ) {
        if (!displacementPx.isFinite()) return
        val slot = slotForBeadNumber(beadNumber)
        if (activeDragSlot != slot) {
            activeDragSlot = slot
            dragStartYaw = yaw[slot]
            omega[slot] = 0f
        }
        val delta = displacementToDeltaYaw(displacementPx, beadRadiusPx, widthRatio)
        yaw[slot] = wrapAngleRad(dragStartYaw + delta)
        omega[slot] = 0f
    }

    /**
     * Ends an interactive roll on [beadNumber] and imparts the finger's
     * horizontal release speed as angular momentum.
     */
    fun endDragSpin(
        beadNumber: Int,
        velocityPxPerSec: Float,
        beadRadiusPx: Float,
        widthRatio: Float,
    ) {
        val slot = slotForBeadNumber(beadNumber)
        if (activeDragSlot == slot) {
            activeDragSlot = -1
        }
        val imparted = velocityToOmega(velocityPxPerSec, beadRadiusPx, widthRatio)
        omega[slot] = if (abs(imparted) < SETTLE_OMEGA_RAD_PER_SEC) 0f else imparted
    }

    /** Cancels an active roll drag, keeping the bead at its current angle. */
    fun cancelDragSpin() {
        val slot = activeDragSlot
        if (slot in 0 until SLOT_COUNT) {
            omega[slot] = 0f
        }
        activeDragSlot = -1
    }

    /**
     * Advances free-spinning beads using exact exponential viscous damping.
     * The currently dragged bead is skipped while held by the thumb.
     */
    fun step(dtSec: Float) {
        if (!dtSec.isFinite() || dtSec <= 0f) return
        val dt = dtSec.coerceIn(0f, MAX_DT_SEC)
        val decay = exp(-SPIN_DAMPING * dt)
        // Integral of omega(t) * dt over [0, dt] for omega(t) = omega0 * exp(-c*t):
        // deltaYaw = omega0 * (1 - exp(-c*dt)) / c. This makes the swept angle
        // completely independent of frame rate (60 Hz vs 120 Hz).
        val travelFactor = (1f - decay) / SPIN_DAMPING
        for (i in 0 until SLOT_COUNT) {
            if (i == activeDragSlot) continue
            val w = omega[i]
            if (w == 0f) continue
            if (!w.isFinite()) {
                omega[i] = 0f
                continue
            }
            val nextYaw = wrapAngleRad(yaw[i] + w * travelFactor)
            val nextOmega = w * decay
            yaw[i] = nextYaw
            omega[i] = if (abs(nextOmega) < SETTLE_OMEGA_RAD_PER_SEC) 0f else nextOmega
        }
    }

    /** Resets all bead angles, velocities and active drag state. */
    fun reset() {
        yaw.fill(0f)
        omega.fill(0f)
        activeDragSlot = -1
        dragStartYaw = 0f
    }
}
