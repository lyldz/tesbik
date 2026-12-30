package com.lyldz.tesbik.domain

import com.lyldz.tesbik.physics.TesbihPhysicsEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TesbihRoundModelTest {

    @Test
    fun mode100Has99BeadsPlusOneImameAtPosition100() {
        assertEquals(99, TesbihRoundModel.beadCountForTarget(100))
        assertEquals(100, TesbihRoundModel.positionCountForTarget(100))
        assertEquals(99, TesbihRoundModel.beadCountForTarget(99))
        assertEquals(33, TesbihRoundModel.beadCountForTarget(33))
        assertEquals(null, TesbihRoundModel.beadCountForTarget(null))

        for (position in 1..99) {
            assertFalse(
                "position $position must be a regular bead",
                TesbihRoundModel.isImamePosition(100, position)
            )
        }
        assertTrue(TesbihRoundModel.isImamePosition(100, 100))
        assertFalse("33 mode has no imame", TesbihRoundModel.isImamePosition(33, 33))
        assertFalse("position 99 is a bead even in 99 mode", TesbihRoundModel.isImamePosition(99, 99))
        assertTrue("99 mode has a non-counted imame at position 100", TesbihRoundModel.isImamePosition(99, 100))
        assertTrue(TesbihRoundModel.hasImameSlot(99))
        assertTrue(TesbihRoundModel.hasImameSlot(100))
        assertFalse(TesbihRoundModel.hasImameSlot(33))
        assertFalse(TesbihRoundModel.hasImameSlot(null))
        assertFalse("99 mode imame is non-counted", TesbihRoundModel.isImameCounted(99))
        assertTrue("100 mode imame is counted", TesbihRoundModel.isImameCounted(100))
        assertEquals("99 mode strand cycle includes the imame slot", 100, TesbihRoundModel.strandCycleForTarget(99))
        assertEquals(100, TesbihRoundModel.strandCycleForTarget(100))
        assertEquals(33, TesbihRoundModel.strandCycleForTarget(33))
        assertEquals(null, TesbihRoundModel.strandCycleForTarget(null))
        assertFalse("serbest has no imame", TesbihRoundModel.isImamePosition(null, 100))
    }

    @Test
    fun engineExposesImameAndDividerIndexingForEveryMode() {
        val engine = TesbihPhysicsEngine()
        engine.configure(0, 0, 100)
        assertTrue(engine.isImameBead(100))
        assertFalse(engine.isImameBead(99))
        assertFalse(engine.isImameBead(1))
        assertTrue(engine.shouldShowDividerAfter(33))
        assertTrue(engine.shouldShowDividerAfter(66))
        assertFalse("99 is followed by the imame, not a divider disk", engine.shouldShowDividerAfter(99))
        assertFalse(engine.shouldShowDividerAfter(100))
        assertFalse(engine.shouldShowDividerAfter(0))

        engine.configure(0, 0, 99)
        assertFalse(engine.isImameBead(99))
        assertTrue("99 mode shows the big imame after bead 99", engine.isImameBead(100))
        assertTrue(engine.shouldShowDividerAfter(33))
        assertTrue(engine.shouldShowDividerAfter(66))
        assertFalse(engine.shouldShowDividerAfter(99))
        assertTrue("99 mode durak seam after bead 99", engine.shouldShowDurakAfter(99))
        assertFalse(engine.shouldShowDividerAfter(100))

        engine.configure(0, 0, 33)
        assertFalse(engine.isImameBead(33))
        assertTrue(engine.shouldShowDividerAfter(33))
        assertFalse(engine.shouldShowDividerAfter(66))

        engine.configure(0, 0, null)
        assertFalse(engine.shouldShowDividerAfter(33))
        assertFalse(engine.shouldShowDividerAfter(66))
        assertFalse(engine.isImameBead(100))

        // 99 -> 100 in the maximum mode flies the single imame at position 100.
        engine.configure(99, 0, 100)
        engine.triggerTapAdvance()
        val flyingImame = engine.snapshot.inFlightBeads.single()
        assertEquals(100, flyingImame.beadNumber)
        assertTrue(engine.isImameBead(flyingImame.beadNumber))

        // Same position in 99 mode is an ordinary bead, not an imame.
        engine.configure(98, 0, 99)
        engine.triggerTapAdvance()
        val flyingBead = engine.snapshot.inFlightBeads.single()
        assertEquals(99, flyingBead.beadNumber)
        assertFalse(engine.isImameBead(flyingBead.beadNumber))
    }

    @Test
    fun mode100CheckpointStatesFollow33And66BoundariesAndGlowOn100() {
        // 1..32 -> 0 filled
        for (counter in 0..32) {
            val state = TesbihRoundModel.checkpoints(100, counter, 0)
            assertEquals(3, state.blocks)
            assertEquals("counter $counter", 0, state.filled)
            assertFalse(state.glowing)
            assertFalse(state.milestone100)
        }
        // 33..65 -> 1 filled
        for (counter in 33..65) {
            val state = TesbihRoundModel.checkpoints(100, counter, 0)
            assertEquals("counter $counter", 1, state.filled)
            assertFalse(state.glowing)
        }
        // 66..99 -> 2 filled
        for (counter in 66..99) {
            val state = TesbihRoundModel.checkpoints(100, counter, 0)
            assertEquals("counter $counter", 2, state.filled)
            assertFalse(state.glowing)
            assertFalse("99 is not yet 100", state.milestone100)
        }
        // 100 directly
        val at100 = TesbihRoundModel.checkpoints(100, 100, 0)
        assertEquals(3, at100.filled)
        assertTrue(at100.glowing)
        assertTrue(at100.completedRound)
        assertTrue(at100.milestone100)

        // Engine resets counter to 0 and bumps completedRounds on 100.
        val completed = TesbihRoundModel.checkpoints(100, 0, 1)
        assertEquals(3, completed.filled)
        assertTrue(completed.glowing)
        assertTrue(completed.completedRound)
        assertTrue(completed.milestone100)

        // Returning to bead 1 clears the completed-round glow.
        val atOne = TesbihRoundModel.checkpoints(100, 1, 1)
        assertEquals(0, atOne.filled)
        assertFalse(atOne.glowing)
        assertFalse(atOne.completedRound)
        assertFalse(atOne.milestone100)
    }

    @Test
    fun mode33And99AndSerbestCheckpointStates() {
        val mode33Before = TesbihRoundModel.checkpoints(33, 32, 0)
        assertEquals(1, mode33Before.blocks)
        assertEquals(0, mode33Before.filled)
        val mode33Done = TesbihRoundModel.checkpoints(33, 0, 1)
        assertEquals(1, mode33Done.blocks)
        assertEquals(1, mode33Done.filled)
        assertTrue(mode33Done.glowing)
        assertFalse("milestone cue is 100-specific", mode33Done.milestone100)
        val mode33At33 = TesbihRoundModel.checkpoints(33, 33, 0)
        assertEquals(1, mode33At33.filled)
        assertTrue(mode33At33.glowing)

        assertEquals(0, TesbihRoundModel.checkpoints(99, 32, 0).filled)
        assertEquals(1, TesbihRoundModel.checkpoints(99, 33, 0).filled)
        assertEquals(1, TesbihRoundModel.checkpoints(99, 65, 0).filled)
        assertEquals(2, TesbihRoundModel.checkpoints(99, 66, 0).filled)
        assertEquals(2, TesbihRoundModel.checkpoints(99, 98, 0).filled)
        val mode99At99 = TesbihRoundModel.checkpoints(99, 99, 0)
        assertEquals(3, mode99At99.blocks)
        assertEquals("all diamonds filled at 99", 3, mode99At99.filled)
        assertTrue(mode99At99.glowing)
        val mode99Done = TesbihRoundModel.checkpoints(99, 0, 1)
        assertEquals(3, mode99Done.blocks)
        assertEquals(3, mode99Done.filled)
        assertTrue(mode99Done.glowing)
        assertFalse(mode99Done.milestone100)

        val free = TesbihRoundModel.checkpoints(null, 42, 2)
        assertEquals(0, free.blocks)
        assertEquals(0, free.filled)
        assertFalse(free.glowing)
    }

    @Test
    fun largeTargetCheckpointBlockCountNeverOverflows() {
        val targets = listOf(
            Int.MAX_VALUE,
            Int.MAX_VALUE - 1,
            2_147_483_616,
            2_147_483_615,
            2_147_483_614
        )
        for (target in targets) {
            val expected = minOf(5, ((target.toLong() + 32L) / 33L).toInt())
            assertEquals(
                "blocks for target $target",
                expected,
                TesbihRoundModel.checkpoints(target, 0, 0).blocks
            )
        }
    }

    @Test
    fun sanitizeCounterForTargetClampsToLegalModeRange() {
        assertEquals(33, TesbihRoundModel.sanitizeCounterForTarget(99, 33))
        assertEquals(99, TesbihRoundModel.sanitizeCounterForTarget(150, 99))
        assertEquals(99, TesbihRoundModel.sanitizeCounterForTarget(100, 100))
        assertEquals(99, TesbihRoundModel.sanitizeCounterForTarget(99, 100))
        assertEquals(7, TesbihRoundModel.sanitizeCounterForTarget(20, 7))
        assertEquals(0, TesbihRoundModel.sanitizeCounterForTarget(-5, 33))
        assertEquals(
            Int.MAX_VALUE,
            TesbihRoundModel.sanitizeCounterForTarget(Int.MAX_VALUE, null)
        )
    }
}
