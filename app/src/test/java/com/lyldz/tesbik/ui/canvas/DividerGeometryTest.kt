package com.lyldz.tesbik.ui.canvas

import com.lyldz.tesbik.physics.DurakPhase
import com.lyldz.tesbik.physics.DurakStack
import com.lyldz.tesbik.physics.TesbihPhysicsEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Locks the 33/66 divider proportions from v0.6.1: the disk must stay clearly
 * smaller than a bead and sit centred in the separator seam with a clean gap
 * above and below, so it never looks bulky or welded to the adjacent bead.
 */
class DividerGeometryTest {

    @Test
    fun dividerDiskIsSmallerThanBeadAndLeavesCleanSeamGapOnBothSides() {
        assertTrue(
            "divider RX ${DIVIDER_RX_RATIO} D must stay in 0.34..0.36",
            DIVIDER_RX_RATIO in 0.34f..0.36f
        )
        assertTrue(
            "divider RY ${DIVIDER_RY_RATIO} D must stay in 0.10..0.12",
            DIVIDER_RY_RATIO in 0.10f..0.12f
        )
        assertTrue(
            "divider width (${DIVIDER_RX_RATIO * 2f} D) must be clearly smaller than bead diameter (1 D)",
            DIVIDER_RX_RATIO * 2f <= 0.72f
        )
        assertTrue(
            "divider height (${DIVIDER_RY_RATIO * 2f} D) must be far thinner than bead diameter",
            DIVIDER_RY_RATIO * 2f <= 0.24f
        )

        // The engine seats the disk at the seam centre with the bead half-height
        // plus half the 0.40 D separator seam (0.5 + 0.2 = 0.7 D). That leaves
        // (seam - disk height) / 2 clearance to each neighbouring bead surface.
        val seamExtra = TesbihPhysicsEngine.DURAK_SEAM_EXTRA_D
        val clearance = (seamExtra - 2f * DIVIDER_RY_RATIO) * 0.5f
        assertTrue(
            "clean gap between divider disk and neighbouring bead, was $clearance D",
            clearance >= 0.08f
        )
        val seatOffset = TesbihPhysicsEngine.DURAK_BEAD_HALF_D + seamExtra * 0.5f
        val lowerBeadCenterY = TesbihPhysicsEngine.DURAK_SLOT_LOWER_Y_D
        val lowerBeadTopY = lowerBeadCenterY - TesbihPhysicsEngine.DURAK_BEAD_HALF_D
        val seatedCenterY = lowerBeadCenterY - seatOffset
        val diskBottomY = seatedCenterY + DIVIDER_RY_RATIO
        assertEquals(
            "engine seat must leave exactly the same clear gap above the lower bead",
            clearance,
            lowerBeadTopY - diskBottomY,
            1e-4f
        )
    }

    @Test
    fun settledDurakStateCentersDiskBetweenItsBeads() {
        val engine = TesbihPhysicsEngine()
        engine.configure(32, 0, 99)
        engine.triggerTapAdvance()
        repeat(360) {
            engine.step(1f / 120f)
        }
        val state = engine.snapshot.duraks.first { it.beadNumber == 33 }
        assertEquals(DurakPhase.SEATED, state.phase)
        assertEquals(DurakStack.LOWER, state.stack)
        assertTrue("durak should be landed", state.landed)
        val expectedSeat = TesbihPhysicsEngine.DURAK_SLOT_LOWER_Y_D -
            (TesbihPhysicsEngine.DURAK_BEAD_HALF_D + TesbihPhysicsEngine.DURAK_SEAM_EXTRA_D * 0.5f)
        assertEquals(expectedSeat, state.yFromGapCenterD, 1e-3f)
        val lowerBeadTop = TesbihPhysicsEngine.DURAK_SLOT_LOWER_Y_D -
            TesbihPhysicsEngine.DURAK_BEAD_HALF_D
        val diskBottom = state.yFromGapCenterD + DIVIDER_RY_RATIO
        assertTrue(
            "settled divider must not sink into the lower bead (gap=${lowerBeadTop - diskBottom})",
            lowerBeadTop - diskBottom >= 0.08f
        )
    }
}
