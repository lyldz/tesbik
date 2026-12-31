package com.lyldz.tesbik.ui.canvas

import com.lyldz.tesbik.data.BeadCut
import com.lyldz.tesbik.physics.TesbihPhysicsEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * Locks the redesigned turned imame geometry: exact vertical symmetry and
 * physics synchronization (0.86 D half-height), strict horizontal containment,
 * closed C1 pole joints, and distinct silhouettes for each bead cut.
 */
class ImameGeometryTest {

    @Test
    fun imameHeightMatchesPhysicsHalfHeightExactly() {
        assertEquals(0.86f, TesbihPhysicsEngine.DURAK_IMAME_HALF_D, 0f)
        assertEquals(0.86f, ImameGeometry.HALF_HEIGHT_D, 0f)
        assertEquals(0.86f, ImameGeometry.HEIGHT_RATIO * 0.5f, 1e-6f)
        assertEquals(
            ImameGeometry.HEIGHT_RATIO,
            ImameGeometry.HALF_HEIGHT_D * 2f,
            1e-6f,
        )
        for (cut in BeadCut.values()) {
            val boundary = ImameGeometry.sampleBoundary(cut, 24)
            var minY = Float.POSITIVE_INFINITY
            var maxY = Float.NEGATIVE_INFINITY
            for ((_, y) in boundary) {
                if (y < minY) minY = y
                if (y > maxY) maxY = y
            }
            assertEquals("$cut top must be -0.86 D", -0.86f, minY, 1e-4f)
            assertEquals("$cut bottom must be +0.86 D", 0.86f, maxY, 1e-4f)
            assertEquals(
                "$cut must be vertically symmetric around cy",
                -minY,
                maxY,
                1e-4f,
            )
        }
    }

    @Test
    fun imameStaysInsideHorizontalAndVerticalEnvelope() {
        assertTrue(
            "imame half-width cap ${ImameGeometry.MAX_HALF_WIDTH_D} D must stay <= 0.50 D",
            ImameGeometry.MAX_HALF_WIDTH_D <= 0.50f,
        )
        for (cut in BeadCut.values()) {
            val spec = ImameGeometry.specFor(cut)
            assertTrue(
                "$cut belly ${spec.bellyHalfWidthD} D must stay <= 0.50 D",
                spec.bellyHalfWidthD <= 0.50f,
            )
            assertTrue(
                "$cut collar ${spec.collarHalfWidthD} D must stay <= 0.50 D",
                spec.collarHalfWidthD <= 0.50f,
            )
            assertTrue(
                "$cut body must be substantial next to 1.0 D beads",
                spec.bellyHalfWidthD in 0.36f..0.44f,
            )
            val boundary = ImameGeometry.sampleBoundary(cut, 24)
            var maxAbsX = 0f
            var maxAbsY = 0f
            for ((x, y) in boundary) {
                assertTrue("$cut x=$x exceeds ±0.50 D", abs(x) <= 0.50f + 1e-4f)
                assertTrue("$cut y=$y exceeds ±0.86 D", abs(y) <= 0.86f + 1e-4f)
                if (abs(x) > maxAbsX) maxAbsX = abs(x)
                if (abs(y) > maxAbsY) maxAbsY = abs(y)
            }
            assertEquals("$cut must reach its designed max half-width", spec.maxHalfWidthD, maxAbsX, 0.005f)
            assertEquals("$cut must span the full height", 0.86f, maxAbsY, 1e-4f)
            // Strict X symmetry.
            for ((x, y) in boundary) {
                assertTrue(
                    "$cut outline must be X-symmetric at ($x,$y)",
                    boundary.any { (mx, my) -> abs(mx + x) <= 1e-3f && abs(my - y) <= 1e-3f },
                )
            }
        }
    }

    @Test
    fun fourCutsHaveDistinctTurnedSilhouettes() {
        val specs = BeadCut.values().map { ImameGeometry.specFor(it) }
        assertEquals(4, specs.size)
        assertEquals("all four cut silhouettes must differ in belly width", 4, specs.map { it.bellyHalfWidthD }.distinct().size)
        val kure = ImameGeometry.specFor(BeadCut.KURE)
        val arpa = ImameGeometry.specFor(BeadCut.ARPA)
        val kapsul = ImameGeometry.specFor(BeadCut.KAPSUL)
        val damla = ImameGeometry.specFor(BeadCut.DAMLA)
        assertEquals("Kure imame full width", 0.84f, kure.bellyHalfWidthD * 2f, 1e-4f)
        assertEquals("Damla imame full width", 0.80f, damla.bellyHalfWidthD * 2f, 1e-4f)
        assertEquals("Arpa imame full width", 0.76f, arpa.bellyHalfWidthD * 2f, 1e-4f)
        assertEquals("Kapsul imame full width", 0.72f, kapsul.bellyHalfWidthD * 2f, 1e-4f)
        assertEquals(0.35f, kapsul.collarHalfWidthD, 1e-4f)
        assertEquals(0.29f, kapsul.baseBandHalfWidthD, 1e-4f)
        assertTrue(
            "Imame widths must follow Kure > Damla > Arpa > Kapsul hierarchy",
            kure.bellyHalfWidthD > damla.bellyHalfWidthD &&
                damla.bellyHalfWidthD > arpa.bellyHalfWidthD &&
                arpa.bellyHalfWidthD > kapsul.bellyHalfWidthD,
        )
        assertTrue(
            "Damla imame must stay narrower at top shoulder than lower belly",
            ImameGeometry.widthAtY(BeadCut.DAMLA, -0.30f) <
                ImameGeometry.widthAtY(BeadCut.DAMLA, 0.18f) - 0.12f,
        )
        // Keep each imame proportional to its strand bead cut; the slim
        // capsule imame must not look bulky (0.72D vs 0.62D bead = 1.16x).
        val kureRatio = (kure.bellyHalfWidthD * 2f) / BeadCutGeometry.widthRatio(BeadCut.KURE)
        val arpaRatio = (arpa.bellyHalfWidthD * 2f) / BeadCutGeometry.widthRatio(BeadCut.ARPA)
        val kapsulRatio = (kapsul.bellyHalfWidthD * 2f) / BeadCutGeometry.widthRatio(BeadCut.KAPSUL)
        assertEquals(0.84f, kureRatio, 1e-3f)
        assertEquals(0.76f / 0.70f, arpaRatio, 1e-3f)
        assertEquals(0.72f / 0.62f, kapsulRatio, 1e-3f)
        assertTrue(
            "Kapsul imame ratio $kapsulRatio must stay sleek next to 0.62D beads",
            kapsulRatio in 1.05f..1.20f,
        )
        assertTrue(
            "Arpa must be sleeker than Kure",
            ImameGeometry.widthAtY(BeadCut.ARPA, -0.30f) <
                ImameGeometry.widthAtY(BeadCut.KURE, -0.30f) - 0.01f,
        )
        assertTrue(
            "Kapsul bevel/barrel shoulder must be broader than Arpa near the shoulder",
            ImameGeometry.widthAtY(BeadCut.KAPSUL, -0.45f) >
                ImameGeometry.widthAtY(BeadCut.ARPA, -0.45f) + 0.12f,
        )
        // Kapsul has a genuine straight barrel mid-section.
        for (y in listOf(-0.25f, 0f, 0.25f)) {
            assertEquals(
                "Kapsul barrel width at y=$y must stay parallel",
                kapsul.bellyHalfWidthD,
                ImameGeometry.widthAtY(BeadCut.KAPSUL, y),
                1e-3f,
            )
        }
        // KAPSUL's collar -> base transition must taper cleanly without a
        // sudden step while staying resolved inside ±0.50D.
        val baseWidths = listOf(0.60f, 0.65f, 0.70f, 0.73f)
            .map { y -> ImameGeometry.widthAtY(BeadCut.KAPSUL, y) }
        for (i in 1 until baseWidths.size) {
            assertTrue(
                "Kapsul base transition must stay monotonic: $baseWidths",
                baseWidths[i] <= baseWidths[i - 1] + 1e-3f,
            )
            assertTrue(
                "Kapsul base transition must not step abruptly: $baseWidths",
                baseWidths[i - 1] - baseWidths[i] <= 0.06f,
            )
        }
        assertTrue(
            "Kapsul base band ${kapsul.baseBandHalfWidthD} must fit inside silhouette",
            kapsul.baseBandHalfWidthD <= baseWidths.last() + 0.01f,
        )
        // Kure/Arpa are rounded/turned, not plain straight cylinders.
        assertTrue(
            "Kure shoulder must taper smoothly into the belly",
            ImameGeometry.widthAtY(BeadCut.KURE, -0.25f) <
                ImameGeometry.widthAtY(BeadCut.KURE, 0.05f) - 0.05f,
        )
        assertTrue(
            "Arpa must taper smoothly toward its top shoulder",
            ImameGeometry.widthAtY(BeadCut.ARPA, -0.25f) <
                ImameGeometry.widthAtY(BeadCut.ARPA, -0.05f) - 0.04f,
        )
    }

    @Test
    fun imameOutlineIsClosedAndSmoothAtJoints() {
        for (cut in BeadCut.values()) {
            val cubics = ImameGeometry.normalizedCubics(cut)
            assertTrue("$cut must have closed cubic segments", cubics.size >= 8)
            val first = cubics.first()
            val last = cubics.last()
            assertEquals(0f, first.startX, 1e-5f)
            assertEquals(-0.86f, first.startY, 1e-5f)
            assertEquals(0f, last.endX, 1e-5f)
            assertEquals(-0.86f, last.endY, 1e-5f)
            for (i in cubics.indices) {
                val current = cubics[i]
                val next = cubics[(i + 1) % cubics.size]
                assertEquals("$cut joint $i x", current.endX, next.startX, 1e-5f)
                assertEquals("$cut joint $i y", current.endY, next.startY, 1e-5f)
                assertTrue("$cut joint $i finite", current.endX.isFinite() && current.endY.isFinite())
            }
            // Horizontal tangent at both poles where the two mirrored halves
            // meet, so the finial and base read as smoothly turned caps.
            assertEquals("$cut top pole tangent", first.startY, first.control1Y, 1e-5f)
            assertEquals("$cut bottom pole tangent", last.endY, last.control2Y, 1e-5f)
        }
    }
}
