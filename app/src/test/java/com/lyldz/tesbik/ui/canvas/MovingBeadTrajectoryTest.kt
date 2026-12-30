package com.lyldz.tesbik.ui.canvas

import com.lyldz.tesbik.physics.PhysicsEvent
import com.lyldz.tesbik.physics.PhysicsEventKind
import com.lyldz.tesbik.physics.TesbihPhysicsEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression tests for the moving-bead trajectory: each bead must depend only
 * on its own progress (d + openGap travel), never on the summed shift of other
 * moving beads, so rapid double pulls cannot push the first bead into the fixed
 * lower stack.
 */
class MovingBeadTrajectoryTest {

    private val d = 280f
    private val openGap = d * BEAD_OPEN_GAP_RATIO
    private val gapCenterY = 1200f
    private val gapTop = gapCenterY - openGap * 0.5f
    private val gapBottom = gapCenterY + openGap * 0.5f
    private val r = d * 0.5f
    private val upperSlot0Y = gapTop - r
    private val lowerSlot0Y = gapBottom + r
    private val cycle = 100

    private fun travel(progress: Float): Float = progress * (d + openGap)

    private fun upperSlotFor(beadNumber: Int, counter: Int): Int =
        Math.floorMod(beadNumber - 1 - counter, cycle)

    private fun forwardMovingY(beadNumber: Int, progress: Float, counter: Int): Float {
        val slot = upperSlotFor(beadNumber, counter)
        val baseY = upperSlot0Y - slot * d
        return movingStrandItemY(baseY, 1, progress, d, openGap)
    }

    @Test
    fun singleBeadTrajectoryMatchesGapTravelInBothDirections() {
        assertEquals(gapTop - r, movingStrandItemY(upperSlot0Y, 1, 0f, d, openGap), 1e-3f)
        assertEquals(lowerSlot0Y, movingStrandItemY(upperSlot0Y, 1, 1f, d, openGap), 1e-3f)
        assertEquals(lowerSlot0Y, movingStrandItemY(lowerSlot0Y, -1, 0f, d, openGap), 1e-3f)
        assertEquals(gapTop - r, movingStrandItemY(lowerSlot0Y, -1, 1f, d, openGap), 1e-3f)
        // Monotonic and clamped at both ends.
        val mid = movingStrandItemY(upperSlot0Y, 1, 0.5f, d, openGap)
        assertTrue(mid > upperSlot0Y && mid < lowerSlot0Y)
        assertEquals(movingStrandItemY(upperSlot0Y, 1, 1f, d, openGap), movingStrandItemY(upperSlot0Y, 1, 1.5f, d, openGap), 1e-4f)
    }

    @Test
    fun firstBeadDoesNotOverflowLowerFixedSlotWhenSecondPullStartsMidFlight() {
        val engine = TesbihPhysicsEngine()
        engine.configure(0, 0, 99)
        engine.triggerTapAdvance()
        val dt = 1f / 120f
        var elapsed = 0f
        var launchedSecondPull = false
        while (elapsed < 1f) {
            val snap = engine.snapshot
            val first = snap.inFlightBeads.firstOrNull { it.beadNumber == 1 && it.direction > 0 }
            if (first != null && first.progress >= 0.85f) {
                // Second pull starts while bead 1 is still descending.
                engine.updateDrag(0.7f)
                val midSnap = engine.snapshot
                val bead1 = midSnap.inFlightBeads.first { it.beadNumber == 1 }
                val counter = midSnap.counter
                val y1 = forwardMovingY(1, bead1.progress.coerceIn(0f, 1f), counter)
                // Drag bead number: counter + pendingDown + 1 = 2 (slot 1).
                val dragNumber = Math.floorMod(counter + 1, cycle) + 1
                val dragSlot = upperSlotFor(dragNumber, counter)
                val yDrag = movingStrandItemY(
                    upperSlot0Y - dragSlot * d,
                    1,
                    midSnap.dragProgress.coerceIn(0f, 1f),
                    d,
                    openGap,
                )
                assertTrue("bead 1 must stay above the fixed lower slot, y=$y1", y1 <= lowerSlot0Y + 1e-3f)
                assertTrue("second dragged bead must stay above the fixed lower slot, y=$yDrag", yDrag <= lowerSlot0Y + 1e-3f)
                assertTrue("bead 1 should be near landing, progress=${bead1.progress}", y1 > upperSlot0Y + travel(0.8f))
                assertEquals(
                    "dragProgress must not leak into bead 1's own trajectory",
                    upperSlot0Y + travel(bead1.progress.coerceIn(0f, 1f)),
                    y1,
                    1e-3f,
                )
                // Sanity check that the old summed-totalShift formula would have
                // overflowed in this exact scenario (regression guard).
                val oldFormulaY = upperSlot0Y +
                    (bead1.progress.coerceIn(0f, 1f) + midSnap.dragProgress) * d +
                    bead1.progress.coerceIn(0f, 1f) * openGap
                assertTrue(
                    "scenario must reproduce the old overflow (old=$oldFormulaY limit=$lowerSlot0Y)",
                    oldFormulaY > lowerSlot0Y,
                )
                launchedSecondPull = true
                break
            }
            engine.step(dt)
            elapsed += dt
        }
        assertTrue("bead 1 should reach >=85% while still in flight", launchedSecondPull)
    }

    @Test
    fun rapidDoubleTapNeverPushesEitherMovingBeadIntoTheFixedStack() {
        val engine = TesbihPhysicsEngine()
        engine.configure(0, 0, 99)
        engine.triggerTapAdvance()
        engine.triggerTapAdvance()
        val dt = 1f / 120f
        var sawTwoMoving = false
        var counts = 0
        var maxY = Float.NEGATIVE_INFINITY
        repeat(240) {
            val snap = engine.snapshot
            if (snap.inFlightBeads.size >= 2) sawTwoMoving = true
            for (bead in snap.inFlightBeads) {
                assertTrue("forward beads only in this scenario", bead.direction > 0)
                val y = forwardMovingY(bead.beadNumber, bead.progress.coerceIn(0f, 1f), snap.counter)
                assertTrue("moving bead ${bead.beadNumber} finite", y.isFinite())
                assertTrue(
                    "moving bead ${bead.beadNumber} (counter=${snap.counter}, p=${bead.progress}) " +
                        "must not cross the fixed lower slot boundary $lowerSlot0Y, y=$y",
                    y <= lowerSlot0Y + 1e-3f,
                )
                if (y > maxY) maxY = y
            }
            val events: List<PhysicsEvent> = engine.step(dt)
            counts += events.count { it.kind == PhysicsEventKind.COUNT_CHANGED }
        }
        assertTrue("both rapid taps should be observed moving together", sawTwoMoving)
        assertEquals("two taps count exactly two beads", 2, counts)
        assertEquals(2, engine.snapshot.counter)
        assertTrue("in-flight beads should clear", engine.snapshot.inFlightBeads.isEmpty())
        assertTrue("moving beads must approach the fixed lower slot boundary", maxY > lowerSlot0Y - d * 0.5f)
        assertFalse("maxY must remain bounded", maxY > lowerSlot0Y + 1e-3f)
    }
}
