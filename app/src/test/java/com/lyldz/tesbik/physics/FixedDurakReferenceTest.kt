package com.lyldz.tesbik.physics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * Regression tests for the fixed-group reference contract:
 * SEATED / WAITING_UPPER separators must stay anchored to the fixed upper or
 * lower bead group (raw slot Y, no totalShift), while LIFTING continues on its
 * own moving trajectory.
 */
class FixedDurakReferenceTest {

    private fun durak(engine: TesbihPhysicsEngine, number: Int): DurakState =
        engine.snapshot.duraks.first { it.beadNumber == number }

    @Test
    fun seatedDuraksDoNotShiftWhileAnotherBeadIsDraggedOrInFlight() {
        val engine = TesbihPhysicsEngine()
        engine.configure(31, 0, 99)
        val baseline = engine.snapshot.duraks.associate { it.beadNumber to it.yFromGapCenterD }
        assertTrue("33 and 66 must be visible seated separators", baseline.keys.containsAll(listOf(33, 66)))

        // Bead 32 is dragged halfway: no seated separator may drift.
        engine.updateDrag(0.5f)
        for (durak in engine.snapshot.duraks) {
            assertEquals(
                "seated durak ${durak.beadNumber} must stay fixed during drag",
                baseline.getValue(durak.beadNumber),
                durak.yFromGapCenterD,
                1e-4f,
            )
            assertEquals(DurakPhase.SEATED, durak.phase)
        }

        // Bead 32 in flight at ~50%: still no drift on the fixed groups.
        engine.configure(31, 0, 99)
        engine.triggerTapAdvance()
        val dt = 1f / 120f
        var sawMidFlight = false
        var elapsed = 0f
        while (elapsed < 1f) {
            val snap = engine.snapshot
            val flying = snap.inFlightBeads.firstOrNull { it.beadNumber == 32 && it.direction > 0 }
            if (flying != null && flying.progress >= 0.5f) {
                sawMidFlight = true
                for (durak in snap.duraks) {
                    assertEquals(
                        "seated durak ${durak.beadNumber} must stay fixed mid-flight",
                        baseline.getValue(durak.beadNumber),
                        durak.yFromGapCenterD,
                        1e-4f,
                    )
                    assertEquals(DurakPhase.SEATED, durak.phase)
                }
                break
            }
            engine.step(dt)
            elapsed += dt
        }
        assertTrue("bead 32 should be observed at >=50% flight", sawMidFlight)
    }

    @Test
    fun waitingUpperDurakStaysOnFixedUpperReferenceAtHalfProgress() {
        // Drag case: dragProgress = 0.5 moves bead 33 itself across the free
        // gap (progress 0.5 / CONTACT_FRACTION), so its separator waits under
        // the fixed upper slot 1. Raw reference:
        // upper slot1 centre = -1.2D - 1D - 0.4D * (1 - gapProgress)
        // waiting centre = center + 0.5D + 0.2D (no +0.5D totalShift).
        val dragEngine = TesbihPhysicsEngine()
        dragEngine.configure(32, 0, 99)
        dragEngine.updateDrag(0.5f)
        val dragProgress = TesbihPhysicsEngine.dragToGapProgress(0.5f)
        val waitingDrag = durak(dragEngine, 33)
        assertEquals(DurakPhase.WAITING_UPPER, waitingDrag.phase)
        val expectedDrag = TesbihPhysicsEngine.DURAK_SLOT_UPPER_Y_D - 1f -
            TesbihPhysicsEngine.DURAK_SEAM_EXTRA_D * (1f - dragProgress) +
            TesbihPhysicsEngine.DURAK_BEAD_HALF_D +
            TesbihPhysicsEngine.DURAK_CLEARANCE_D
        assertEquals(expectedDrag, waitingDrag.yFromGapCenterD, 1e-4f)
        assertTrue(
            "waiting separator must not carry a +0.5D totalShift (was ${waitingDrag.yFromGapCenterD})",
            waitingDrag.yFromGapCenterD < -1.5f,
        )

        // In-flight case: tap bead 33 and sample around progress = 0.5.
        val flightEngine = TesbihPhysicsEngine()
        flightEngine.configure(32, 0, 99)
        flightEngine.triggerTapAdvance()
        val dt = 1f / 120f
        var checked = false
        var elapsed = 0f
        while (elapsed < 1f) {
            val snap = flightEngine.snapshot
            val flying = snap.inFlightBeads.firstOrNull { it.beadNumber == 33 && it.direction > 0 }
            if (flying != null && flying.progress >= 0.5f) {
                val progress = flying.progress.coerceIn(0f, 1f)
                val waiting = snap.duraks.first { it.beadNumber == 33 }
                assertEquals(DurakPhase.WAITING_UPPER, waiting.phase)
                val expected = TesbihPhysicsEngine.DURAK_SLOT_UPPER_Y_D - 1f -
                    TesbihPhysicsEngine.DURAK_SEAM_EXTRA_D * (1f - progress) +
                    TesbihPhysicsEngine.DURAK_BEAD_HALF_D +
                    TesbihPhysicsEngine.DURAK_CLEARANCE_D
                assertEquals(expected, waiting.yFromGapCenterD, 1e-3f)
                assertTrue(
                    "in-flight waiting separator must not carry totalShift (progress=$progress y=${waiting.yFromGapCenterD})",
                    abs(waiting.yFromGapCenterD - (expected + progress)) > 0.2f,
                )
                checked = true
                break
            }
            flightEngine.step(dt)
            elapsed += dt
        }
        assertTrue("bead 33 should be sampled around 50% flight", checked)
    }

    @Test
    fun liftingDurakFollowsTheMovingBeadOwnTrajectory() {
        val engine = TesbihPhysicsEngine()
        engine.configure(33, 0, 99)
        engine.updateDrag(-0.5f)
        val lifting = durak(engine, 33)
        assertEquals(DurakPhase.LIFTING, lifting.phase)
        val expected = TesbihPhysicsEngine.DURAK_SLOT_LOWER_Y_D -
            0.5f * (1f + TesbihPhysicsEngine.GAP_TO_DIAMETER_RATIO) -
            (TesbihPhysicsEngine.DURAK_BEAD_HALF_D +
                TesbihPhysicsEngine.DURAK_SEAM_EXTRA_D * 0.5f)
        assertEquals(expected, lifting.yFromGapCenterD, 1e-4f)
    }
}
