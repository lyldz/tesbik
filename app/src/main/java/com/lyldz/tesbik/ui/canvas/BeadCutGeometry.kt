package com.lyldz.tesbik.ui.canvas

import com.lyldz.tesbik.data.BeadCut
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan
import kotlin.math.tanh

/**
 * Pure-Kotlin geometry for the four bead cuts. Coordinates are normalized to
 * the bead radius `r` (the bead's half-height is `1r = 0.5D`), with the rope
 * axis on the local Y axis. Every silhouette stays inside the existing
 * 1.0D x 1.0D bead envelope so physics, collision constraints and all fixed
 * layout constants remain unchanged.
 */
object BeadCutGeometry {
    const val HEIGHT_RATIO = 1.00f
    const val KURE_WIDTH_RATIO = 1.00f
    const val ARPA_WIDTH_RATIO = 0.70f
    const val KAPSUL_WIDTH_RATIO = 0.62f
    const val DAMLA_WIDTH_RATIO = 0.76f

    /** Normalized Y coordinate of the teardrop's widest belly (below equator). */
    const val DAMLA_BELLY_Y_R = 0.34f

    /**
     * Height of the short rounded shoulder cap at each pole of the capsule
     * cut, in bead-radius units. The remaining 1.20 r (60% of the bead
     * height) is a genuinely straight, parallel cylinder wall.
     */
    const val KAPSUL_SHOULDER_HEIGHT_R = 0.40f

    /**
     * Soft upper bound for the rope-tangent tilt applied to beads, imame and
     * divider disks. Keeping every piece close to the strand axis makes the
     * row read as beads strung on a taut cord instead of independently
     * dangling weights, while shallow bends still orient the pieces naturally.
     */
    const val MAX_BEAD_TILT_DEG = 8f

    private const val KAPPA = 0.5522848f
    private const val KAPSUL_SHOULDER_KAPPA = KAPPA * 0.85f

    private val ARPA_CUBICS: List<CutCubic> = run {
        val hw = ARPA_WIDTH_RATIO
        listOf(
            CutCubic(0f, -1f, hw * 0.22f, -1f, hw, -0.42f, hw, 0f),
            CutCubic(hw, 0f, hw, 0.42f, hw * 0.22f, 1f, 0f, 1f),
            CutCubic(0f, 1f, -hw * 0.22f, 1f, -hw, 0.42f, -hw, 0f),
            CutCubic(-hw, 0f, -hw, -0.42f, -hw * 0.22f, -1f, 0f, -1f),
        )
    }

    private val KAPSUL_CUBICS: List<CutCubic> = run {
        val hw = KAPSUL_WIDTH_RATIO
        val shoulder = KAPSUL_SHOULDER_HEIGHT_R
        val shoulderTop = -1f + shoulder
        val shoulderBottom = 1f - shoulder
        val straight = shoulderBottom - shoulderTop
        val shoulderHandleY = KAPSUL_SHOULDER_KAPPA * shoulder
        val shoulderHandleX = KAPSUL_SHOULDER_KAPPA * hw
        listOf(
            CutCubic(
                -hw, shoulderTop,
                -hw, shoulderTop - shoulderHandleY,
                -shoulderHandleX, -1f,
                0f, -1f,
            ),
            CutCubic(
                0f, -1f,
                shoulderHandleX, -1f,
                hw, shoulderTop - shoulderHandleY,
                hw, shoulderTop,
            ),
            // Exact straight parallel wall: both control points lie on x = hw
            // and divide y linearly, so the cubic degenerates to a line.
            CutCubic(
                hw, shoulderTop,
                hw, shoulderTop + straight / 3f,
                hw, shoulderTop + straight * 2f / 3f,
                hw, shoulderBottom,
            ),
            CutCubic(
                hw, shoulderBottom,
                hw, shoulderBottom + shoulderHandleY,
                shoulderHandleX, 1f,
                0f, 1f,
            ),
            CutCubic(
                0f, 1f,
                -shoulderHandleX, 1f,
                -hw, shoulderBottom + shoulderHandleY,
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

    private val DAMLA_CUBICS: List<CutCubic> = run {
        val hw = DAMLA_WIDTH_RATIO
        val bellyY = DAMLA_BELLY_Y_R
        val bottomKappaY = (1f - bellyY) * KAPPA
        val bottomKappaX = hw * KAPPA
        listOf(
            // Top-right graceful teardrop taper from narrow top pole to lower belly.
            CutCubic(0f, -1f, hw * 0.12f, -1f, hw, -0.18f, hw, bellyY),
            // Bottom-right plump rounded base back to bottom pole.
            CutCubic(hw, bellyY, hw, bellyY + bottomKappaY, bottomKappaX, 1f, 0f, 1f),
            // Bottom-left mirrored rounded base.
            CutCubic(0f, 1f, -bottomKappaX, 1f, -hw, bellyY + bottomKappaY, -hw, bellyY),
            // Top-left mirrored graceful teardrop taper back to top pole.
            CutCubic(-hw, bellyY, -hw, -0.18f, -hw * 0.12f, -1f, 0f, -1f),
        )
    }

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
        BeadCut.DAMLA -> DAMLA_WIDTH_RATIO
    }

    /** Height of the cut in bead diameters; fixed at 1.00D for every cut. */
    fun heightRatio(cut: BeadCut): Float = HEIGHT_RATIO

    /**
     * Horizontal scale applied to unit-circle wear marks so they never spill
     * outside the narrower silhouette. [BeadCut.KURE] keeps 1.0f unchanged.
     */
    fun wearScaleX(cut: BeadCut): Float = widthRatio(cut)

    /**
     * Horizontal scale of the recessed thread-hole bore at a pole. The
     * narrower cuts taper to a smaller tip, so their pole bores shrink with
     * the silhouette instead of spilling outside the tip.
     */
    fun poleBoreScale(cut: BeadCut): Float = when (cut) {
        BeadCut.KURE -> 1.00f
        BeadCut.ARPA -> 0.78f
        BeadCut.KAPSUL -> 0.84f
        BeadCut.DAMLA -> 0.81f
    }

    /**
     * Pole-aware thread-hole bore scale so asymmetric cuts like
     * [BeadCut.DAMLA] keep a slimmer bore at the narrow top tip and a fuller
     * bore at the rounded lower base.
     */
    fun poleBoreScale(cut: BeadCut, isTopPole: Boolean): Float = when (cut) {
        BeadCut.DAMLA -> if (isTopPole) 0.72f else 0.90f
        else -> poleBoreScale(cut)
    }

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
        BeadCut.ARPA -> ARPA_CUBICS
        BeadCut.KAPSUL -> KAPSUL_CUBICS
        BeadCut.DAMLA -> DAMLA_CUBICS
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
