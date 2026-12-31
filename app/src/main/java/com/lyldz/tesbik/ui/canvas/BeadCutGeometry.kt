package com.lyldz.tesbik.ui.canvas

import com.lyldz.tesbik.data.BeadCut
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan
import kotlin.math.tanh

/**
 * Pure-Kotlin geometry for the three bead cuts. Coordinates are normalized to
 * the bead radius `r` (the bead's half-height is `1r = 0.5D`), with the rope
 * axis on the local Y axis. Every silhouette stays inside the existing
 * 1.0D x 1.0D bead envelope so physics, collision constraints and all fixed
 * layout constants remain unchanged.
 */
object BeadCutGeometry {
    const val HEIGHT_RATIO = 1.00f
    const val KURE_WIDTH_RATIO = 1.00f
    const val ARPA_WIDTH_RATIO = 0.78f
    const val KAPSUL_WIDTH_RATIO = 0.74f

    /**
     * Soft upper bound for the rope-tangent tilt applied to beads, imame and
     * divider disks. Keeping every piece close to the strand axis makes the
     * row read as beads strung on a taut cord instead of independently
     * dangling weights, while shallow bends still orient the pieces naturally.
     */
    const val MAX_BEAD_TILT_DEG = 8f

    private const val KAPPA = 0.5522848f

    /** One cubic Bezier segment in normalized bead-radius coordinates. */
    data class CutCubic(
        val startX: Float,
        val startY: Float,
        val control1X: Float,
        val control1Y: Float,
        val control2X: Float,
        val control2Y: Float,
        val endX: Float,
        val endY: Float,
    )

    /** Width of the cut in bead diameters; always <= 1.00D. */
    fun widthRatio(cut: BeadCut): Float = when (cut) {
        BeadCut.KURE -> KURE_WIDTH_RATIO
        BeadCut.ARPA -> ARPA_WIDTH_RATIO
        BeadCut.KAPSUL -> KAPSUL_WIDTH_RATIO
    }

    /** Height of the cut in bead diameters; fixed at 1.00D for every cut. */
    fun heightRatio(cut: BeadCut): Float = HEIGHT_RATIO

    /**
     * Horizontal scale applied to unit-circle wear marks so they never spill
     * outside the narrower silhouette. [BeadCut.KURE] keeps 1.0f unchanged.
     */
    fun wearScaleX(cut: BeadCut): Float = widthRatio(cut)

    fun safeTiltDegrees(tiltDeg: Float): Float =
        if (tiltDeg.isFinite()) tiltDeg else 0f

    /**
     * Softly clamps a raw rope tangent tilt to ±[MAX_BEAD_TILT_DEG]. Small
     * angles pass through almost unchanged; steep local bends saturate
     * smoothly so neighbouring pieces never fan out like hinged pendants.
     */
    fun dampedTiltDegrees(rawTiltDeg: Float): Float {
        val safe = safeTiltDegrees(rawTiltDeg)
        return MAX_BEAD_TILT_DEG * tanh(safe / MAX_BEAD_TILT_DEG)
    }

    /**
     * Slope `dx/dy` matching a (damped) tilt so pole positions derived from
     * [com.lyldz.tesbik.physics.RopeCurveMath.tangentPoleDeltaX]/Y stay
     * exactly aligned with the rotated silhouette and wear marks.
     */
    fun tangentSlopeForTiltDegrees(tiltDeg: Float): Float =
        tan(Math.toRadians(safeTiltDegrees(tiltDeg).toDouble())).toFloat()

    /**
     * Screen-space y-down rotation (positive = clockwise) that maps the local
     * bead +Y axis onto the rope tangent sampled at [tiltDeg]. The tangent
     * pole displacement in [com.lyldz.tesbik.physics.RopeCurveMath] is
     * `(-sin(tilt), -cos(tilt)) * r`, which corresponds to `-tiltDeg` in the
     * standard y-down rotation matrix.
     */
    fun rotationDegrees(tiltDeg: Float): Float = -safeTiltDegrees(tiltDeg)

    /** X of a normalized local point after aligning it with the rope tilt. */
    fun rotatedX(x: Float, y: Float, tiltDeg: Float): Float {
        val rad = Math.toRadians(rotationDegrees(tiltDeg).toDouble())
        return (x * cos(rad) - y * sin(rad)).toFloat()
    }

    /** Y of a normalized local point after aligning it with the rope tilt. */
    fun rotatedY(x: Float, y: Float, tiltDeg: Float): Float {
        val rad = Math.toRadians(rotationDegrees(tiltDeg).toDouble())
        return (x * sin(rad) + y * cos(rad)).toFloat()
    }

    /**
     * Cubic outline segments for [cut] in bead-radius units. KURE is a plain
     * circle and therefore has no cubic list (the canvas uses an oval path).
     */
    fun normalizedCubics(cut: BeadCut): List<CutCubic> = when (cut) {
        BeadCut.KURE -> emptyList()
        BeadCut.ARPA -> {
            val hw = ARPA_WIDTH_RATIO
            listOf(
                CutCubic(0f, -1f, hw * 0.62f, -0.72f, hw, -0.32f, hw, 0f),
                CutCubic(hw, 0f, hw, 0.32f, hw * 0.62f, 0.72f, 0f, 1f),
                CutCubic(0f, 1f, -hw * 0.62f, 0.72f, -hw, 0.32f, -hw, 0f),
                CutCubic(-hw, 0f, -hw, -0.32f, -hw * 0.62f, -0.72f, 0f, -1f),
            )
        }

        BeadCut.KAPSUL -> {
            val hw = KAPSUL_WIDTH_RATIO
            val shoulderTop = -1f + hw
            val shoulderBottom = 1f - hw
            val straight = shoulderBottom - shoulderTop
            listOf(
                CutCubic(
                    -hw, shoulderTop,
                    -hw, shoulderTop - KAPPA * hw,
                    -KAPPA * hw, -1f,
                    0f, -1f,
                ),
                CutCubic(
                    0f, -1f,
                    KAPPA * hw, -1f,
                    hw, shoulderTop - KAPPA * hw,
                    hw, shoulderTop,
                ),
                CutCubic(
                    hw, shoulderTop,
                    hw, shoulderTop + straight / 3f,
                    hw, shoulderTop + straight * 2f / 3f,
                    hw, shoulderBottom,
                ),
                CutCubic(
                    hw, shoulderBottom,
                    hw, shoulderBottom + KAPPA * hw,
                    KAPPA * hw, 1f,
                    0f, 1f,
                ),
                CutCubic(
                    0f, 1f,
                    -KAPPA * hw, 1f,
                    -hw, shoulderBottom + KAPPA * hw,
                    -hw, shoulderBottom,
                ),
                CutCubic(
                    -hw, shoulderBottom,
                    -hw, shoulderBottom - straight / 3f,
                    -hw, shoulderBottom - straight * 2f / 3f,
                    -hw, shoulderTop,
                ),
            )
        }
    }

    /**
     * Samples the normalized outline for envelope/rotation safety tests.
     * KURE samples its unit circle; the other cuts sample their cubic Beziers.
     */
    fun sampleNormalizedBoundary(
        cut: BeadCut,
        stepsPerSegment: Int = 24,
    ): List<Pair<Float, Float>> {
        if (cut == BeadCut.KURE) {
            val steps = (stepsPerSegment * 4).coerceAtLeast(16)
            return List(steps) { index ->
                val angle = index.toDouble() / steps * Math.PI * 2.0
                cos(angle).toFloat() to sin(angle).toFloat()
            }
        }
        val steps = stepsPerSegment.coerceAtLeast(2)
        val points = ArrayList<Pair<Float, Float>>()
        for (segment in normalizedCubics(cut)) {
            for (step in 0..steps) {
                val t = step.toFloat() / steps
                val mt = 1f - t
                val mt2 = mt * mt
                val t2 = t * t
                val x = mt2 * mt * segment.startX +
                    3f * mt2 * t * segment.control1X +
                    3f * mt * t2 * segment.control2X +
                    t2 * t * segment.endX
                val y = mt2 * mt * segment.startY +
                    3f * mt2 * t * segment.control1Y +
                    3f * mt * t2 * segment.control2Y +
                    t2 * t * segment.endY
                points.add(x to y)
            }
        }
        return points
    }
}
