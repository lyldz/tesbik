package com.lyldz.tesbik.ui.canvas

import com.lyldz.tesbik.data.BeadMaterial
import com.lyldz.tesbik.physics.DurakPhase
import com.lyldz.tesbik.physics.DurakStack
import com.lyldz.tesbik.physics.TesbihPhysicsEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Locks the 33/66 divider geometry: every material has a distinct size and
 * craftsmanship style, always clearly smaller than a bead and seated centred
 * in the engine seam with a clean gap on both sides.
 */
class DividerGeometryTest {

    @Test
    fun legacyDefaultRatiosStayInTheSafeRange() {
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
    }

    @Test
    fun everyMaterialHasADistinctDividerStyleThatFitsTheSeam() {
        val styles = DividerStyles.allStyles()
        assertEquals(8, styles.size)
        assertEquals(
            "all eight materials must be covered exactly once",
            BeadMaterial.values().toSet(),
            styles.map { it.material }.toSet(),
        )
        for (style in styles) {
            assertTrue(
                "${style.material} rx ${style.rxRatio} must stay clearly below 0.50 D",
                style.rxRatio in 0.29f..0.44f && style.rxRatio < 0.50f,
            )
            assertTrue(
                "${style.material} ry ${style.ryRatio} must stay safely inside 0.085..0.130 D",
                style.ryRatio in 0.085f..0.130f,
            )
            assertTrue(
                "${style.material} width ${style.widthRatio} D must stay below 1.0 D",
                style.widthRatio < 1.0f,
            )
            val seamExtra = TesbihPhysicsEngine.DURAK_SEAM_EXTRA_D
            val clearance = (seamExtra - style.heightRatio) * 0.5f
            assertTrue(
                "${style.material} clearance $clearance D must be >= 0.07 D on both sides",
                clearance >= 0.07f - 1e-5f,
            )
            // Engine seat offset keeps the same clean gap above the lower bead.
            val seatOffset = TesbihPhysicsEngine.DURAK_BEAD_HALF_D + seamExtra * 0.5f
            val lowerBeadTopY = TesbihPhysicsEngine.DURAK_SLOT_LOWER_Y_D -
                TesbihPhysicsEngine.DURAK_BEAD_HALF_D
            val seatedCenterY = TesbihPhysicsEngine.DURAK_SLOT_LOWER_Y_D - seatOffset
            val diskBottomY = seatedCenterY + style.ryRatio
            assertEquals(
                "${style.material} top/bottom seam gaps must match",
                clearance,
                lowerBeadTopY - diskBottomY,
                1e-4f,
            )
            assertTrue(
                "${style.material} ornament count must be style-appropriate",
                style.ornamentCount >= 2,
            )
        }
        assertEquals(
            "all eight rx ratios must be distinct",
            8,
            styles.map { it.rxRatio }.distinct().size,
        )
        assertEquals(
            "all eight ry ratios must be distinct",
            8,
            styles.map { it.ryRatio }.distinct().size,
        )
        assertEquals(
            "all eight craftsmanship styles must be distinct",
            8,
            styles.map { it.craft }.distinct().size,
        )
    }

    @Test
    fun materialGeometryAndCraftsmanshipAreDistinctBeyondColor() {
        val styles = DividerStyles.allStyles()
        assertTrue(
            "divider widths must vary noticeably across materials",
            styles.maxOf { it.rxRatio } - styles.minOf { it.rxRatio } >= 0.10f,
        )
        assertTrue(
            "divider heights must vary noticeably across materials",
            styles.maxOf { it.ryRatio } - styles.minOf { it.ryRatio } >= 0.03f,
        )
        for (style in styles) {
            val expectedCount = when (style.craft) {
                DividerCraftStyle.REEDED_COIN -> 12
                DividerCraftStyle.STEPPED_COLLAR -> 3
                DividerCraftStyle.TWIN_RING -> 2
                DividerCraftStyle.BEADED_ROSETTE -> 14
                DividerCraftStyle.FACETED_BAND -> 6
                DividerCraftStyle.BRUSHED_FLAT -> 9
                DividerCraftStyle.SCALLOPED_PUL -> 12
                DividerCraftStyle.ENGRAVED_DIAMOND -> 8
            }
            assertEquals(
                "${style.material} ${style.craft} ornament count",
                expectedCount,
                style.ornamentCount,
            )
        }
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
        for (style in DividerStyles.allStyles()) {
            val diskBottom = state.yFromGapCenterD + style.ryRatio
            val gap = lowerBeadTop - diskBottom
            assertTrue(
                "settled ${style.material} divider must not sink into the lower bead (gap=$gap)",
                gap >= 0.07f - 1e-4f,
            )
        }
    }
}
