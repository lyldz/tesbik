package com.lyldz.tesbik.physics

import com.lyldz.tesbik.data.BeadCut
import com.lyldz.tesbik.ui.canvas.BeadCutGeometry
import com.lyldz.tesbik.ui.canvas.StrandHitTargets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs

class BeadRotationPhysicsTest {

    @Test
    fun dragSpinTracksThumbOneToOneAndHandlesReversals() {
        val state = BeadRotationState()
        val r = 100f
        val kureW = BeadCutGeometry.widthRatio(BeadCut.KURE)
        state.updateDragSpin(beadNumber = 5, displacementPx = 50f, beadRadiusPx = r, widthRatio = kureW)
        val expected = BeadRotationState.displacementToDeltaYaw(50f, r, kureW)
        assertEquals(expected, state.yawOf(5), 1e-5f)
        // Other beads remain completely stationary.
        assertEquals(0f, state.yawOf(4), 0f)
        assertEquals(0f, state.yawOf(6), 0f)

        // Reverse direction maps from touch-down anchor (zero drift).
        state.updateDragSpin(beadNumber = 5, displacementPx = -50f, beadRadiusPx = r, widthRatio = kureW)
        assertEquals(-expected, state.yawOf(5), 1e-5f)

        // Narrower cuts roll faster per pixel like thinner beads under the thumb.
        val kapsulW = BeadCutGeometry.widthRatio(BeadCut.KAPSUL)
        val kapsulDelta = BeadRotationState.displacementToDeltaYaw(50f, r, kapsulW)
        assertTrue("kapsul must spin faster per px than kure", kapsulDelta > expected * 1.4f)
    }

    @Test
    fun releaseMomentumDampsIdenticallyAt60And120HzToExactZero() {
        val results = ArrayList<Float>()
        for (hz in listOf(60, 120)) {
            val dt = 1f / hz
            val state = BeadRotationState()
            state.updateDragSpin(1, 20f, 100f, 1f)
            state.endDragSpin(1, 1400f, 100f, 1f)
            assertTrue(state.isAnySpinning())
            val startYaw = state.yawOf(1)
            var elapsed = 0f
            while (elapsed < 0.25f) {
                state.step(dt)
                elapsed += dt
            }
            assertTrue("spinning bead must have rotated after release", abs(state.yawOf(1) - startYaw) > 0.2f)
            results.add(state.yawOf(1))

            while (elapsed < 2.5f) {
                state.step(dt)
                elapsed += dt
            }
            assertEquals("settled bead must stop with exact zero velocity (${hz}Hz)", 0f, state.omegaOf(1), 0f)
            assertFalse("no bead should still report spinning (${hz}Hz)", state.isAnySpinning())
        }
        assertEquals(
            "exact exponential decay must keep 60Hz and 120Hz yaw aligned",
            results[0],
            results[1],
            0.08f,
        )
    }

    @Test
    fun projectionWrapsSmoothlyAcrossHorizonWithoutPopping() {
        // Front center (yaw = 0, phi = 0)
        assertEquals(0f, BeadRotationState.projectedSin(0f, 0f), 1e-5f)
        assertEquals(1f, BeadRotationState.projectedCos(0f, 0f), 1e-5f)
        assertEquals(1f, BeadRotationState.limbFade(1f), 1e-5f)

        // Back center (yaw = PI, phi = 0) is strictly hidden.
        val backZ = BeadRotationState.projectedCos(0f, PI.toFloat())
        assertEquals(-1f, backZ, 1e-5f)
        assertEquals(0f, BeadRotationState.limbFade(backZ), 0f)

        // Limb (yaw = PI/2) is right at fade == 0.
        val limbZ = BeadRotationState.projectedCos(0f, (PI * 0.5).toFloat())
        assertEquals(0f, BeadRotationState.limbFade(limbZ), 1e-5f)

        // Mid-transition limb fade is strictly between 0 and 1.
        val midFade = BeadRotationState.limbFade(BeadRotationState.LIMB_FADE_END_Z * 0.5f)
        assertTrue(midFade in 0.4f..0.6f)
    }

    @Test
    fun nonFiniteInputsAndExtremeVelocitiesStaySafe() {
        val state = BeadRotationState()
        state.updateDragSpin(1, Float.NaN, 100f, 1f)
        state.endDragSpin(1, Float.POSITIVE_INFINITY, 100f, 1f)
        assertEquals(0f, state.yawOf(1), 0f)
        assertEquals(0f, state.omegaOf(1), 0f)

        state.endDragSpin(2, 1_000_000f, 50f, 0.5f)
        assertEquals(BeadRotationState.MAX_SPIN_VELOCITY, state.omegaOf(2), 1e-5f)
        state.step(1000f)
        assertTrue(state.yawOf(2).isFinite())
        assertTrue(state.omegaOf(2).isFinite())
        assertTrue(state.omegaOf(2) < BeadRotationState.MAX_SPIN_VELOCITY)
    }

    @Test
    fun rotationIsIsolatedFromCountingAndPersistsAcrossPulls() {
        val engine = TesbihPhysicsEngine()
        engine.configure(0, 0, 99)
        engine.beadRotation.updateDragSpin(beadNumber = 1, displacementPx = 120f, beadRadiusPx = 100f, widthRatio = 1f)
        val rotatedYaw = engine.beadRotation.yawOf(1)
        engine.beadRotation.endDragSpin(beadNumber = 1, velocityPxPerSec = 0f, beadRadiusPx = 100f, widthRatio = 1f)

        val events = ArrayList<PhysicsEvent>()
        repeat(60) { events += engine.step(1f / 60f) }
        assertTrue("bead rotation alone must emit no physics events", events.isEmpty())
        assertEquals(0, engine.snapshot.counter)

        // Pulling bead 1 down keeps its rotated angle intact.
        engine.triggerTapAdvance()
        repeat(120) { engine.step(1f / 60f) }
        assertEquals(1, engine.snapshot.counter)
        assertEquals(rotatedYaw, engine.beadRotation.yawOf(1), 1e-5f)
    }

    @Test
    fun strandHitTargetsDistinguishBeadsImameAndOpenGap() {
        val targets = StrandHitTargets()
        targets.add(cx = 200f, cy = 200f, hitHalfW = 70f, hitHalfH = 60f, number = 12)
        targets.add(cx = 200f, cy = 480f, hitHalfW = 70f, hitHalfH = 60f, number = 11)

        // Center of upper bead hits bead 12.
        assertEquals(12, targets.hitTest(200f, 200f))
        // Slightly off-center thumb still grabs bead 12.
        assertEquals(12, targets.hitTest(245f, 215f))
        // Center of lower bead hits bead 11.
        assertEquals(11, targets.hitTest(200f, 480f))
        // Open silk gap between beads returns NO_HIT so rope sway still works.
        assertEquals(StrandHitTargets.NO_HIT, targets.hitTest(200f, 340f))
        // Empty margin far from strand returns NO_HIT.
        assertEquals(StrandHitTargets.NO_HIT, targets.hitTest(350f, 200f))
        // Non-finite query returns NO_HIT.
        assertEquals(StrandHitTargets.NO_HIT, targets.hitTest(Float.NaN, 200f))
    }
}
