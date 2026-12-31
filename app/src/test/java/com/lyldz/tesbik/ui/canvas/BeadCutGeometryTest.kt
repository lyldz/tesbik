package com.lyldz.tesbik.ui.canvas

import com.lyldz.tesbik.data.BeadCut
import com.lyldz.tesbik.physics.RopeCurveMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

class BeadCutGeometryTest {

    @Test
    fun cutsStayInsideTheOneDiameterEnvelope() {
        assertEquals(4, BeadCut.values().size)
        assertEquals(1f, BeadCutGeometry.heightRatio(BeadCut.KURE), 0f)
        assertEquals(1f, BeadCutGeometry.heightRatio(BeadCut.ARPA), 0f)
        assertEquals(1f, BeadCutGeometry.heightRatio(BeadCut.KAPSUL), 0f)
        assertEquals(1f, BeadCutGeometry.heightRatio(BeadCut.DAMLA), 0f)
        assertEquals(1.00f, BeadCutGeometry.widthRatio(BeadCut.KURE), 0f)
        assertEquals(0.76f, BeadCutGeometry.widthRatio(BeadCut.DAMLA), 0f)
        assertEquals(0.70f, BeadCutGeometry.widthRatio(BeadCut.ARPA), 0f)
        assertEquals(0.62f, BeadCutGeometry.widthRatio(BeadCut.KAPSUL), 0f)
        assertTrue(
            BeadCutGeometry.widthRatio(BeadCut.KURE) >
                BeadCutGeometry.widthRatio(BeadCut.DAMLA)
        )
        assertTrue(
            BeadCutGeometry.widthRatio(BeadCut.DAMLA) >
                BeadCutGeometry.widthRatio(BeadCut.ARPA)
        )
        assertTrue(
            BeadCutGeometry.widthRatio(BeadCut.ARPA) >
                BeadCutGeometry.widthRatio(BeadCut.KAPSUL)
        )

        for (cut in BeadCut.values()) {
            val width = BeadCutGeometry.widthRatio(cut)
            val points = BeadCutGeometry.sampleNormalizedBoundary(cut)
            assertTrue("$cut must produce boundary points", points.isNotEmpty())
            var maxAbsX = 0f
            var maxAbsY = 0f
            for ((x, y) in points) {
                assertTrue("$cut x=$x exceeds width envelope $width", abs(x) <= width + 1e-4f)
                assertTrue("$cut y=$y exceeds height envelope 1.0", abs(y) <= 1f + 1e-4f)
                if (abs(x) > maxAbsX) maxAbsX = abs(x)
                if (abs(y) > maxAbsY) maxAbsY = abs(y)
            }
            assertEquals("$cut must reach its full half-width", width, maxAbsX, 0.02f)
            assertEquals("$cut must reach its full height", 1f, maxAbsY, 0.01f)
        }
    }

    @Test
    fun arpaAndKapsulWidthsAreNarrowerThanKure() {
        val unitCircleArea = Math.PI
        val arpaArea = polygonArea(BeadCutGeometry.sampleNormalizedBoundary(BeadCut.ARPA, 32))
        val kapsulArea = polygonArea(BeadCutGeometry.sampleNormalizedBoundary(BeadCut.KAPSUL, 32))
        val kureArea = polygonArea(BeadCutGeometry.sampleNormalizedBoundary(BeadCut.KURE, 32))
        assertTrue("Arpa should be narrower than Kure", arpaArea < kureArea * 0.85)
        assertTrue("Kapsul should be narrower than Kure", kapsulArea < kureArea * 0.85)
        assertTrue("Arpa area $arpaArea should be positive", arpaArea > unitCircleArea * 0.45)
        assertTrue("Kapsul area $kapsulArea should be positive", kapsulArea > unitCircleArea * 0.45)
        assertTrue(
            "Kapsul area $kapsulArea must clearly exceed Arpa area $arpaArea",
            kapsulArea > arpaArea * 1.10,
        )
        assertEquals(kureArea, unitCircleArea, 0.08)
    }

    @Test
    fun threeCutsAreUnmistakablyDistinctInWidthProfile() {
        val kureMid = widthAtY(BeadCut.KURE, 0f)
        val arpaMid = widthAtY(BeadCut.ARPA, 0f)
        val kapsulMid = widthAtY(BeadCut.KAPSUL, 0f)
        assertTrue("Kure must be widest at the equator", kureMid > arpaMid + 0.20f)
        assertTrue("Arpa must be clearly narrower than Kure", arpaMid > kapsulMid + 0.05f)

        // Near the shoulders Kapsul stays wide and parallel while Arpa has
        // already tapered sharply toward its almond poles.
        for (y in listOf(-0.65f, 0.65f)) {
            val arpa = widthAtY(BeadCut.ARPA, y)
            val kapsul = widthAtY(BeadCut.KAPSUL, y)
            assertTrue(
                "at y=$y Kapsul ($kapsul) must be much wider than Arpa ($arpa)",
                kapsul - arpa >= 0.15f,
            )
            val kure = widthAtY(BeadCut.KURE, y)
            assertTrue("at y=$y Kure ($kure) must stay wider than Arpa ($arpa)", kure > arpa)
        }
        // At the very poles Arpa tapers to a fine point while Kapsul's short
        // rounded shoulder is still visibly broader.
        val arpaPole = widthAtY(BeadCut.ARPA, 0.90f)
        val kapsulPole = widthAtY(BeadCut.KAPSUL, 0.90f)
        assertTrue(
            "Arpa pole width $arpaPole must be a small fraction of its belly",
            arpaPole <= BeadCutGeometry.ARPA_WIDTH_RATIO * 0.32f,
        )
        assertTrue(
            "Kapsul shoulder ($kapsulPole) must stay broader than Arpa pole ($arpaPole)",
            kapsulPole > arpaPole * 1.5f,
        )
    }

    @Test
    fun kapsulHasStraightParallelWallsOverAtLeastHalfItsHeight() {
        val hw = BeadCutGeometry.KAPSUL_WIDTH_RATIO
        val barrelYs = listOf(-0.50f, -0.30f, 0f, 0.30f, 0.50f)
        for (y in barrelYs) {
            assertEquals(
                "Kapsul wall at y=$y must be truly parallel",
                hw,
                widthAtY(BeadCut.KAPSUL, y),
                1e-3f,
            )
        }
        // The straight wall is an explicit cubic whose start, end and both
        // control points all sit on x = +hw, spanning 60% of the bead height.
        val straightSegment = BeadCutGeometry.normalizedCubics(BeadCut.KAPSUL)
            .first { abs(it.startX - hw) <= 1e-5f && abs(it.endX - hw) <= 1e-5f && it.endY > it.startY }
        val straightHeight = straightSegment.endY - straightSegment.startY
        assertTrue(
            "Kapsul straight wall height $straightHeight must span >= 50% of the 2r height",
            straightHeight >= 1.0f,
        )
        val expectedStraight = 2f * (1f - BeadCutGeometry.KAPSUL_SHOULDER_HEIGHT_R)
        assertEquals(expectedStraight, straightHeight, 1e-4f)
    }

    @Test
    fun arpaPolesTaperSmoothlyFromBellyToTips() {
        val hw = BeadCutGeometry.ARPA_WIDTH_RATIO
        val widths = listOf(0f, 0.3f, 0.5f, 0.65f, 0.8f, 0.9f, 0.97f)
            .map { y -> widthAtY(BeadCut.ARPA, y) }
        assertEquals(hw, widths.first(), 0.005f)
        for (i in 1 until widths.size) {
            assertTrue(
                "Arpa width must drop monotonically toward the pole: $widths",
                widths[i] < widths[i - 1] - 0.01f,
            )
        }
        // The tip itself is pointed (horizontal tangent at the pole), not a
        // blunt semicircle shoulder like the old 0.78D cut.
        val cubics = BeadCutGeometry.normalizedCubics(BeadCut.ARPA)
        assertEquals(-1f, cubics.first().startY, 0f)
        assertEquals(-1f, cubics.first().control1Y, 0f)
        assertEquals(-1f, cubics.last().control2Y, 0f)
        assertEquals(1f, cubics[1].control2Y, 0f)
        // Vertical tangent at the equator keeps the belly smooth across the
        // mirror seam.
        assertEquals(hw, cubics[0].control2X, 0f)
        assertEquals(hw, cubics[1].control1X, 0f)
        assertEquals(-hw, cubics[2].control2X, 0f)
        assertEquals(-hw, cubics[3].control1X, 0f)
    }

    @Test
    fun cutsAreSymmetricClosedAndSmoothAtPoleAndWallJoints() {
        for (cut in listOf(BeadCut.ARPA, BeadCut.KAPSUL)) {
            val cubics = BeadCutGeometry.normalizedCubics(cut)
            val first = cubics.first()
            val last = cubics.last()
            assertEquals("$cut loop must close in x", first.startX, last.endX, 1e-5f)
            assertEquals("$cut loop must close in y", first.startY, last.endY, 1e-5f)
            // Closed loop and C0 continuity at every joint.
            for (i in cubics.indices) {
                val current = cubics[i]
                val next = cubics[(i + 1) % cubics.size]
                assertEquals("$cut joint $i x", current.endX, next.startX, 1e-5f)
                assertEquals("$cut joint $i y", current.endY, next.startY, 1e-5f)
            }
            // Strict X and Y symmetry of the sampled outline.
            val boundary = BeadCutGeometry.sampleNormalizedBoundary(cut, 24)
            for ((x, y) in boundary) {
                assertTrue(
                    "$cut outline must be X-symmetric at ($x,$y)",
                    boundary.any { (mx, my) -> abs(mx + x) <= 1e-3f && abs(my - y) <= 1e-3f },
                )
                assertTrue(
                    "$cut outline must be Y-symmetric at ($x,$y)",
                    boundary.any { (mx, my) -> abs(mx - x) <= 1e-3f && abs(my + y) <= 1e-3f },
                )
            }
            // Both poles sit exactly on (0, -1) / (0, +1) with horizontal
            // tangents where the two mirrored halves meet.
            val topPoleEnd = cubics.first { abs(it.endX) <= 1e-5f && abs(it.endY + 1f) <= 1e-5f }
            val topPoleStart = cubics.first { abs(it.startX) <= 1e-5f && abs(it.startY + 1f) <= 1e-5f }
            assertEquals("$cut top pole end tangent", topPoleEnd.endY, topPoleEnd.control2Y, 1e-5f)
            assertEquals("$cut top pole start tangent", topPoleStart.startY, topPoleStart.control1Y, 1e-5f)
            val bottomPoleEnd = cubics.first { abs(it.endX) <= 1e-5f && abs(it.endY - 1f) <= 1e-5f }
            val bottomPoleStart = cubics.first { abs(it.startX) <= 1e-5f && abs(it.startY - 1f) <= 1e-5f }
            assertEquals("$cut bottom pole end tangent", bottomPoleEnd.endY, bottomPoleEnd.control2Y, 1e-5f)
            assertEquals("$cut bottom pole start tangent", bottomPoleStart.startY, bottomPoleStart.control1Y, 1e-5f)
        }
        // Kapsul: vertical tangent at both wall/shoulder joints.
        val kapsul = BeadCutGeometry.normalizedCubics(BeadCut.KAPSUL)
        val hw = BeadCutGeometry.KAPSUL_WIDTH_RATIO
        assertEquals(-hw, kapsul[0].control1X, 0f)
        assertEquals(hw, kapsul[1].control2X, 0f)
        assertEquals(hw, kapsul[2].control1X, 0f)
        assertEquals(hw, kapsul[2].control2X, 0f)
        assertEquals(hw, kapsul[3].control1X, 0f)
    }

    @Test
    fun damlaIsTeardropAsymmetricWithNarrowTopAndPlumpLowerBelly() {
        val hw = BeadCutGeometry.DAMLA_WIDTH_RATIO
        val cubics = BeadCutGeometry.normalizedCubics(BeadCut.DAMLA)
        val first = cubics.first()
        val last = cubics.last()
        assertEquals(first.startX, last.endX, 1e-5f)
        assertEquals(first.startY, last.endY, 1e-5f)
        for (i in cubics.indices) {
            val current = cubics[i]
            val next = cubics[(i + 1) % cubics.size]
            assertEquals("DAMLA joint $i x", current.endX, next.startX, 1e-5f)
            assertEquals("DAMLA joint $i y", current.endY, next.startY, 1e-5f)
        }
        // Strictly X-symmetric, intentionally asymmetric top-to-bottom.
        val boundary = BeadCutGeometry.sampleNormalizedBoundary(BeadCut.DAMLA, 32)
        for ((x, y) in boundary) {
            assertTrue(
                "DAMLA outline must be X-symmetric at ($x,$y)",
                boundary.any { (mx, my) -> abs(mx + x) <= 1e-3f && abs(my - y) <= 1e-3f },
            )
        }
        val topNeck = widthAtY(BeadCut.DAMLA, -0.60f)
        val lowerBelly = widthAtY(BeadCut.DAMLA, 0.34f)
        val bottomShoulder = widthAtY(BeadCut.DAMLA, 0.60f)
        assertEquals(hw, lowerBelly, 0.01f)
        assertTrue(
            "DAMLA lower belly ($lowerBelly) must be much wider than top neck ($topNeck)",
            lowerBelly > topNeck + 0.30f,
        )
        assertTrue(
            "DAMLA bottom shoulder ($bottomShoulder) must stay fuller than top neck ($topNeck)",
            bottomShoulder > topNeck + 0.25f,
        )
        assertTrue(
            "DAMLA top bore must be slimmer than bottom bore",
            BeadCutGeometry.poleBoreScale(BeadCut.DAMLA, isTopPole = true) <
                BeadCutGeometry.poleBoreScale(BeadCut.DAMLA, isTopPole = false),
        )
    }

    @Test
    fun poleBoreScaleShrinksOnlyForNarrowerCuts() {
        assertEquals(1f, BeadCutGeometry.poleBoreScale(BeadCut.KURE), 0f)
        assertTrue(BeadCutGeometry.poleBoreScale(BeadCut.ARPA) in 0.6f..0.9f)
        assertTrue(BeadCutGeometry.poleBoreScale(BeadCut.KAPSUL) in 0.6f..0.9f)
        assertTrue(BeadCutGeometry.poleBoreScale(BeadCut.DAMLA) in 0.6f..0.9f)
        assertTrue(
            BeadCutGeometry.poleBoreScale(BeadCut.ARPA) <
                BeadCutGeometry.poleBoreScale(BeadCut.KAPSUL)
        )
    }

    @Test
    fun tiltRotationAlignsShapeAxisWithRopeTangentPole() {
        val slopes = listOf(-4f, -1f, -0.25f, 0f, 0.25f, 1f, 4f)
        for (slope in slopes) {
            val tiltDeg = atan2(slope, 1f) * 57.29578f
            val len = sqrt(1f + slope * slope)
            // Top local tip (0, -1) must match RopeCurveMath's tangent pole.
            val px = BeadCutGeometry.rotatedX(0f, -1f, tiltDeg)
            val py = BeadCutGeometry.rotatedY(0f, -1f, tiltDeg)
            assertEquals("pole x for slope $slope", -slope / len, px, 1e-4f)
            assertEquals("pole y for slope $slope", -1f / len, py, 1e-4f)
            // Bottom tip is the exact mirror.
            val bx = BeadCutGeometry.rotatedX(0f, 1f, tiltDeg)
            val by = BeadCutGeometry.rotatedY(0f, 1f, tiltDeg)
            assertEquals(-px, bx, 1e-4f)
            assertEquals(-py, by, 1e-4f)
        }
    }

    @Test
    fun rotationStaysSafeForAllAnglesAndNonFiniteTilt() {
        for (cut in BeadCut.values()) {
            val width = BeadCutGeometry.widthRatio(cut)
            val maxRadius = sqrt(width * width + 1f)
            for (tilt in listOf(-720f, -180f, -90f, -35f, 0f, 35f, 90f, 180f, 720f)) {
                for ((x, y) in BeadCutGeometry.sampleNormalizedBoundary(cut)) {
                    val rx = BeadCutGeometry.rotatedX(x, y, tilt)
                    val ry = BeadCutGeometry.rotatedY(x, y, tilt)
                    val radius = sqrt(rx * rx + ry * ry)
                    val originalRadius = sqrt(x * x + y * y)
                    assertTrue(
                        "$cut tilt=$tilt point radius $radius must not grow",
                        radius <= originalRadius + 1e-4f
                    )
                    assertTrue(
                        "$cut tilt=$tilt radius $radius exceeds envelope bound $maxRadius",
                        radius <= maxRadius + 1e-4f
                    )
                }
            }
            for (badTilt in listOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY)) {
                assertEquals(0f, BeadCutGeometry.rotationDegrees(badTilt), 0f)
                val rx = BeadCutGeometry.rotatedX(0.3f, -0.4f, badTilt)
                val ry = BeadCutGeometry.rotatedY(0.3f, -0.4f, badTilt)
                assertEquals(0.3f, rx, 1e-5f)
                assertEquals(-0.4f, ry, 1e-5f)
            }
        }
    }

    @Test
    fun dampedTiltIsBoundedAndKeepsPolesAlignedWithCutShapes() {
        assertTrue(
            "bead tilt cap must stay subtle (${BeadCutGeometry.MAX_BEAD_TILT_DEG} deg)",
            BeadCutGeometry.MAX_BEAD_TILT_DEG in 4f..12f,
        )
        assertEquals(0f, BeadCutGeometry.dampedTiltDegrees(0f), 0f)
        assertEquals(0f, BeadCutGeometry.dampedTiltDegrees(Float.NaN), 0f)
        assertEquals(0f, BeadCutGeometry.dampedTiltDegrees(Float.POSITIVE_INFINITY), 0f)
        assertTrue(
            "damping must be softly monotonic",
            BeadCutGeometry.dampedTiltDegrees(60f) > BeadCutGeometry.dampedTiltDegrees(20f),
        )
        assertTrue(
            "steep raw tilts must clamp below the cap",
            abs(BeadCutGeometry.dampedTiltDegrees(80f)) < 80f,
        )

        val r = 140f
        for (rawSlope in listOf(-100f, -4f, -1f, -0.25f, 0f, 0.25f, 1f, 4f, 100f)) {
            val rawTilt = atan2(rawSlope, 1f) * 57.29578f
            val tilt = BeadCutGeometry.dampedTiltDegrees(rawTilt)
            assertTrue(
                "damped tilt ${tilt}deg must stay within ±${BeadCutGeometry.MAX_BEAD_TILT_DEG}",
                abs(tilt) <= BeadCutGeometry.MAX_BEAD_TILT_DEG + 1e-4f,
            )
            val effectiveSlope = BeadCutGeometry.tangentSlopeForTiltDegrees(tilt)
            val poleX = RopeCurveMath.tangentPoleDeltaX(effectiveSlope, r, top = true)
            val poleY = RopeCurveMath.tangentPoleDeltaY(effectiveSlope, r, top = true)
            // The rotated local tip (0,-1) and the tangent pole delta must be
            // computed from the exact same effective tilt for every cut.
            for (cut in BeadCut.values()) {
                assertEquals(
                    "$cut pole x must match rotated tip (slope=$rawSlope)",
                    BeadCutGeometry.rotatedX(0f, -1f, tilt) * r,
                    poleX,
                    1e-3f,
                )
                assertEquals(
                    "$cut pole y must match rotated tip (slope=$rawSlope)",
                    BeadCutGeometry.rotatedY(0f, -1f, tilt) * r,
                    poleY,
                    1e-3f,
                )
            }
        }
    }

    @Test
    fun wearScaleNeverWidensMarks() {
        assertEquals(1f, BeadCutGeometry.wearScaleX(BeadCut.KURE), 0f)
        for (cut in BeadCut.values()) {
            val scale = BeadCutGeometry.wearScaleX(cut)
            assertTrue("$cut wear scale $scale", scale in 0f..1f)
            assertEquals(BeadCutGeometry.widthRatio(cut), scale, 0f)
        }
        for (cut in listOf(BeadCut.ARPA, BeadCut.KAPSUL)) {
            val points = BeadCutGeometry.sampleNormalizedBoundary(cut)
            val scale = BeadCutGeometry.wearScaleX(cut)
            for (i in 0 until 32) {
                val angle = i.toFloat() / 32f * Math.PI.toFloat() * 2f
                val markX = cos(angle) * scale
                val markY = sin(angle)
                val radial = sqrt(markX * markX + markY * markY)
                assertTrue("scaled mark must stay in unit envelope", radial <= 1.0001f)
            }
            assertTrue(points.isNotEmpty())
        }
    }

    private fun polygonArea(points: List<Pair<Float, Float>>): Double {
        if (points.size < 3) return 0.0
        var sum = 0.0
        for (i in points.indices) {
            val (x1, y1) = points[i]
            val (x2, y2) = points[(i + 1) % points.size]
            sum += x1.toDouble() * y2.toDouble() - x2.toDouble() * y1.toDouble()
        }
        return abs(sum) * 0.5
    }

    private fun widthAtY(cut: BeadCut, y: Float): Float {
        val points = BeadCutGeometry.sampleNormalizedBoundary(cut, 64)
        var maxAbsX = 0f
        for (i in points.indices) {
            val (x1, y1) = points[i]
            val (x2, y2) = points[(i + 1) % points.size]
            if ((y1 - y) * (y2 - y) <= 0f && abs(y2 - y1) > 1e-9f) {
                val t = (y - y1) / (y2 - y1)
                val x = x1 + t * (x2 - x1)
                if (abs(x) > maxAbsX) maxAbsX = abs(x)
            }
        }
        return maxAbsX
    }
}
