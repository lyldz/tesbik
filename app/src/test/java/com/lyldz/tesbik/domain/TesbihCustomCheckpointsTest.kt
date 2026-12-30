package com.lyldz.tesbik.domain

import com.lyldz.tesbik.data.SeriesMode
import com.lyldz.tesbik.data.checkpointsForSeriesMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TesbihCustomCheckpointsTest {

    @Test
    fun customModeUsesAtMostFiveProportionalBlocks() {
        for (target in listOf(129, 313, 500, 1000, 10_000)) {
            val checkpoints = TesbihRoundModel.customCheckpoints(target, 0, 0)
            assertTrue("target $target blocks", checkpoints.blocks in 1..5)
            assertEquals("target $target", 0, checkpoints.filled)
            assertFalse(checkpoints.glowing)
        }
        assertEquals(4, TesbihRoundModel.customCheckpoints(129, 0, 0).blocks)
        assertEquals(5, TesbihRoundModel.customCheckpoints(313, 0, 0).blocks)
        assertEquals(5, TesbihRoundModel.customCheckpoints(10_000, 0, 0).blocks)
    }

    @Test
    fun customBlocksFillProportionallyWithoutUsing33Thresholds() {
        // Target 313 has 5 sections with proportional boundaries
        // 63, 126, 188, 251, 313 (not the physics 33/66/99/132/165 seams).
        assertEquals(0, TesbihRoundModel.customCheckpoints(313, 62, 0).filled)
        assertEquals(1, TesbihRoundModel.customCheckpoints(313, 63, 0).filled)
        assertEquals(1, TesbihRoundModel.customCheckpoints(313, 125, 0).filled)
        assertEquals(2, TesbihRoundModel.customCheckpoints(313, 126, 0).filled)
        assertEquals(2, TesbihRoundModel.customCheckpoints(313, 187, 0).filled)
        assertEquals(3, TesbihRoundModel.customCheckpoints(313, 188, 0).filled)
        assertEquals(3, TesbihRoundModel.customCheckpoints(313, 250, 0).filled)
        assertEquals(4, TesbihRoundModel.customCheckpoints(313, 251, 0).filled)
        assertEquals(4, TesbihRoundModel.customCheckpoints(313, 312, 0).filled)

        val reached = TesbihRoundModel.customCheckpoints(313, 313, 0)
        assertEquals(5, reached.filled)
        assertTrue(reached.glowing)
        assertTrue(reached.completedRound)
        assertFalse(reached.milestone100)

        // 10000 also remains capped at five proportional sections.
        assertEquals(0, TesbihRoundModel.customCheckpoints(10_000, 1999, 0).filled)
        assertEquals(1, TesbihRoundModel.customCheckpoints(10_000, 2000, 0).filled)
        assertEquals(2, TesbihRoundModel.customCheckpoints(10_000, 5000, 0).filled)
        assertEquals(5, TesbihRoundModel.customCheckpoints(10_000, 10_000, 0).filled)
    }

    @Test
    fun customCompletedRoundAndInvalidTargetStates() {
        val completed = TesbihRoundModel.customCheckpoints(99, 0, 1)
        assertEquals(3, completed.blocks)
        assertEquals(3, completed.filled)
        assertTrue(completed.glowing)
        assertTrue(completed.completedRound)
        assertFalse("OZEL never shows the 100-mode milestone cue", completed.milestone100)

        val none = TesbihRoundModel.customCheckpoints(null, 10, 0)
        assertEquals(RoundCheckpoints.NONE, none)
        assertEquals(RoundCheckpoints.NONE, TesbihRoundModel.customCheckpoints(0, 10, 0))
    }

    @Test
    fun originalModesKeepExistingCheckpointBehaviorWhileOzelUsesProportional() {
        assertEquals(
            TesbihRoundModel.checkpoints(33, 32, 0),
            checkpointsForSeriesMode(SeriesMode.M33, 33, 32, 0)
        )
        assertEquals(
            TesbihRoundModel.checkpoints(99, 66, 0),
            checkpointsForSeriesMode(SeriesMode.M99, 99, 66, 0)
        )
        assertEquals(
            TesbihRoundModel.checkpoints(100, 0, 1),
            checkpointsForSeriesMode(SeriesMode.M100, 100, 0, 1)
        )
        assertEquals(
            TesbihRoundModel.checkpoints(50, 30, 0),
            checkpointsForSeriesMode(SeriesMode.SERBEST, 50, 30, 0)
        )
        // OZEL target 100 is proportional and never sets milestone100.
        val ozel100 = checkpointsForSeriesMode(SeriesMode.OZEL, 100, 100, 0)
        assertEquals(4, ozel100.blocks)
        assertFalse(ozel100.milestone100)
        assertTrue(ozel100.completedRound)
    }
}
