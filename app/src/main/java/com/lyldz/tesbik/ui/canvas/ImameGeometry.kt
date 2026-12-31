package com.lyldz.tesbik.ui.canvas

import com.lyldz.tesbik.data.BeadCut
import kotlin.math.abs

/**
 * One cubic outline segment of the imame in bead-diameter units, centred on
 * the imame centre (`(0, 0)`), with `x` horizontal half-width and `y` vertical
 * offset. The imame spans exactly `-HALF_HEIGHT_D .. +HALF_HEIGHT_D`, matching
 * `TesbihPhysicsEngine.DURAK_IMAME_HALF_D` (0.86 D) so drawing and collision
 * envelopes stay strictly synchronized.
 */
data class ImameCubic(
    val startX: Float,
    val startY: Float,
    val control1X: Float,
    val control1Y: Float,
    val control2X: Float,
    val control2Y: Float,
    val endX: Float,
    val endY: Float,
)

/**
 * Pure-Kotlin, cut-aware silhouette and turned-feature spec for the imame.
 * Ratios are in bead diameters. `KURE` gives a fuller softly rounded belly,
 * `ARPA` a sleeker spindle/almond shoulder flow, `KAPSUL` a crisp
 * cylindrical barrel with bevelled shoulders, and `DAMLA` a tapered teardrop
 * flow settling into a lower belly.
 */
data class ImameSpec(
    val cut: BeadCut,
    val bellyHalfWidthD: Float,
    val collarHalfWidthD: Float,
    val finialHalfWidthD: Float,
    val neckBandHalfWidthD: Float,
    val baseBandHalfWidthD: Float,
    val collarBandTopY: Float,
    val collarBandHeight: Float,
    val baseBandTopY: Float,
    val baseBandHeight: Float,
    val cubics: List<ImameCubic>,
) {
    val maxHalfWidthD: Float get() = maxOf(bellyHalfWidthD, collarHalfWidthD)
}

object ImameGeometry {
    const val HEIGHT_RATIO = 1.72f
    const val HALF_HEIGHT_D = 0.86f
    const val MAX_HALF_WIDTH_D = 0.50f

    private fun mirroredClosed(right: List<ImameCubic>): List<ImameCubic> {
        val result = ArrayList<ImameCubic>(right.size * 2)
        result.addAll(right)
        for (index in right.indices.reversed()) {
            val segment = right[index]
            result.add(
                ImameCubic(
                    startX = -segment.endX,
                    startY = segment.endY,
                    control1X = -segment.control2X,
                    control1Y = segment.control2Y,
                    control2X = -segment.control1X,
                    control2Y = segment.control1Y,
                    endX = -segment.startX,
                    endY = segment.startY,
                )
            )
        }
        return result
    }

    private fun finialSegments(): List<ImameCubic> = listOf(
        ImameCubic(0f, -HALF_HEIGHT_D, 0.040f, -HALF_HEIGHT_D, 0.075f, -0.823f, 0.075f, -0.775f),
        ImameCubic(0.075f, -0.775f, 0.075f, -0.742f, 0.056f, -0.735f, 0.055f, -0.70f),
    )

    private fun baseSegments(collarX: Float): List<ImameCubic> = listOf(
        ImameCubic(
            collarX, 0.60f,
            collarX - 0.02f, 0.66f,
            0.31f, 0.66f,
            0.29f, 0.73f,
        ),
        ImameCubic(0.29f, 0.73f, 0.285f, 0.78f, 0.24f, 0.82f, 0.20f, 0.83f),
        ImameCubic(0.20f, 0.83f, 0.14f, 0.855f, 0.06f, HALF_HEIGHT_D, 0f, HALF_HEIGHT_D),
    )

    private fun kureRightSide(): List<ImameCubic> {
        val collarX = 0.42f
        return finialSegments() + listOf(
            ImameCubic(0.055f, -0.70f, 0.055f, -0.64f, 0.078f, -0.60f, 0.11f, -0.52f),
            ImameCubic(0.11f, -0.52f, 0.20f, -0.36f, 0.42f, -0.22f, 0.42f, 0.02f),
            ImameCubic(0.42f, 0.02f, 0.42f, 0.22f, 0.395f, 0.36f, 0.38f, 0.44f),
            ImameCubic(0.38f, 0.44f, 0.405f, 0.46f, collarX, 0.48f, collarX, 0.52f),
            ImameCubic(collarX, 0.52f, collarX, 0.56f, collarX, 0.58f, collarX, 0.60f),
        ) + baseSegments(collarX)
    }

    private fun arpaRightSide(): List<ImameCubic> {
        val collarX = 0.37f
        return finialSegments() + listOf(
            ImameCubic(0.055f, -0.70f, 0.055f, -0.65f, 0.070f, -0.62f, 0.085f, -0.54f),
            ImameCubic(0.085f, -0.54f, 0.14f, -0.38f, 0.38f, -0.28f, 0.38f, -0.02f),
            ImameCubic(0.38f, -0.02f, 0.38f, 0.22f, 0.34f, 0.38f, 0.32f, 0.48f),
            ImameCubic(0.32f, 0.48f, 0.35f, 0.50f, collarX, 0.52f, collarX, 0.55f),
            ImameCubic(collarX, 0.55f, collarX, 0.57f, collarX, 0.59f, collarX, 0.60f),
        ) + baseSegments(collarX)
    }

    private fun kapsulRightSide(): List<ImameCubic> {
        val barrelX = 0.36f
        val collarX = 0.35f
        return finialSegments() + listOf(
            ImameCubic(0.055f, -0.70f, 0.055f, -0.65f, 0.075f, -0.61f, 0.10f, -0.56f),
            // Crisp bevelled top shoulder into the barrel.
            ImameCubic(0.10f, -0.56f, 0.17f, -0.50f, barrelX, -0.45f, barrelX, -0.34f),
            // Straight parallel barrel wall.
            ImameCubic(barrelX, -0.34f, barrelX, -0.10f, barrelX, 0.14f, barrelX, 0.36f),
            // Clean lower bevel into the collar.
            ImameCubic(barrelX, 0.36f, barrelX, 0.42f, collarX, 0.46f, collarX, 0.50f),
            ImameCubic(collarX, 0.50f, collarX, 0.54f, collarX, 0.57f, collarX, 0.60f),
        ) + baseSegments(collarX)
    }

    private fun damlaRightSide(): List<ImameCubic> {
        val bellyX = 0.40f
        val collarX = 0.39f
        return finialSegments() + listOf(
            ImameCubic(0.055f, -0.70f, 0.055f, -0.64f, 0.068f, -0.58f, 0.085f, -0.50f),
            // Slender teardrop neck flaring smoothly into the lower belly.
            ImameCubic(0.085f, -0.50f, 0.12f, -0.26f, bellyX, -0.06f, bellyX, 0.18f),
            // Plump rounded transition into the collar ring.
            ImameCubic(bellyX, 0.18f, bellyX, 0.34f, 0.37f, 0.42f, 0.36f, 0.46f),
            ImameCubic(0.36f, 0.46f, 0.38f, 0.48f, collarX, 0.50f, collarX, 0.53f),
            ImameCubic(collarX, 0.53f, collarX, 0.56f, collarX, 0.58f, collarX, 0.60f),
        ) + baseSegments(collarX)
    }

    val KURE_SPEC: ImameSpec = ImameSpec(
        cut = BeadCut.KURE,
        bellyHalfWidthD = 0.42f,
        collarHalfWidthD = 0.42f,
        finialHalfWidthD = 0.075f,
        neckBandHalfWidthD = 0.085f,
        baseBandHalfWidthD = 0.345f,
        collarBandTopY = 0.445f,
        collarBandHeight = 0.175f,
        baseBandTopY = 0.630f,
        baseBandHeight = 0.085f,
        cubics = mirroredClosed(kureRightSide()),
    )

    val ARPA_SPEC: ImameSpec = ImameSpec(
        cut = BeadCut.ARPA,
        bellyHalfWidthD = 0.38f,
        collarHalfWidthD = 0.37f,
        finialHalfWidthD = 0.070f,
        neckBandHalfWidthD = 0.078f,
        baseBandHalfWidthD = 0.305f,
        collarBandTopY = 0.490f,
        collarBandHeight = 0.150f,
        baseBandTopY = 0.635f,
        baseBandHeight = 0.080f,
        cubics = mirroredClosed(arpaRightSide()),
    )

    val KAPSUL_SPEC: ImameSpec = ImameSpec(
        cut = BeadCut.KAPSUL,
        bellyHalfWidthD = 0.36f,
        collarHalfWidthD = 0.35f,
        finialHalfWidthD = 0.075f,
        neckBandHalfWidthD = 0.085f,
        baseBandHalfWidthD = 0.29f,
        collarBandTopY = 0.480f,
        collarBandHeight = 0.150f,
        baseBandTopY = 0.625f,
        baseBandHeight = 0.085f,
        cubics = mirroredClosed(kapsulRightSide()),
    )

    val DAMLA_SPEC: ImameSpec = ImameSpec(
        cut = BeadCut.DAMLA,
        bellyHalfWidthD = 0.40f,
        collarHalfWidthD = 0.39f,
        finialHalfWidthD = 0.072f,
        neckBandHalfWidthD = 0.080f,
        baseBandHalfWidthD = 0.32f,
        collarBandTopY = 0.465f,
        collarBandHeight = 0.160f,
        baseBandTopY = 0.630f,
        baseBandHeight = 0.082f,
        cubics = mirroredClosed(damlaRightSide()),
    )

    /** Returns the immutable spec for [cut] (exhaustive `when`). */
    fun specFor(cut: BeadCut): ImameSpec = when (cut) {
        BeadCut.KURE -> KURE_SPEC
        BeadCut.ARPA -> ARPA_SPEC
        BeadCut.KAPSUL -> KAPSUL_SPEC
        BeadCut.DAMLA -> DAMLA_SPEC
    }

    /** Pre-allocated closed cubic outline used by the allocation-free draw path. */
    fun normalizedCubics(cut: BeadCut): List<ImameCubic> = specFor(cut).cubics

    /**
     * Samples the closed normalized imame boundary in bead-diameter units for
     * geometry invariant tests (bounds, width profile, symmetry, cut identity).
     */
    fun sampleBoundary(
        cut: BeadCut,
        stepsPerSegment: Int = 24,
    ): List<Pair<Float, Float>> {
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

    /** Signed horizontal half-width of the sampled outline at [yD]. */
    fun widthAtY(cut: BeadCut, yD: Float, stepsPerSegment: Int = 48): Float {
        val points = sampleBoundary(cut, stepsPerSegment)
        var maxAbsX = 0f
        for (i in points.indices) {
            val (x1, y1) = points[i]
            val (x2, y2) = points[(i + 1) % points.size]
            if ((y1 - yD) * (y2 - yD) <= 0f && abs(y2 - y1) > 1e-9f) {
                val t = (yD - y1) / (y2 - y1)
                val x = x1 + t * (x2 - x1)
                if (abs(x) > maxAbsX) maxAbsX = abs(x)
            }
        }
        return maxAbsX
    }
}
