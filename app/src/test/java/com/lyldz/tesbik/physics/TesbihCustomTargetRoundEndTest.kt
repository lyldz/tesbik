package com.lyldz.tesbik.physics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TesbihCustomTargetRoundEndTest {

    private fun stepFor(
        engine: TesbihPhysicsEngine,
        seconds: Float = 2f,
        dt: Float = 1f / 60f
    ): List<PhysicsEvent> {
        val events = ArrayList<PhysicsEvent>()
        var elapsed = 0f
        while (elapsed < seconds) {
            events += engine.step(dt)
            elapsed += dt
        }
        return events
    }

    private fun landOneBead(engine: TesbihPhysicsEngine): PhysicsEvent {
        engine.triggerTapAdvance()
        return stepFor(engine).single { it.kind == PhysicsEventKind.COUNT_CHANGED }
    }

    @Test
    fun customTargetOneCompletesRoundOnTheBeadAfterReachingTarget() {
        val engine = TesbihPhysicsEngine()
        engine.configure(0, 0, 1)

        val first = landOneBead(engine)
        assertEquals(1, first.newCounter)
        assertEquals(0, first.newCompletedRounds)
        assertFalse("bead 1 reaches the target but closes on the next bead", first.isRoundComplete)
        assertEquals(1, engine.snapshot.counter)
        assertEquals(0, engine.snapshot.completedRounds)

        val second = landOneBead(engine)
        assertEquals(1, second.newCounter)
        assertEquals(1, second.newCompletedRounds)
        assertTrue("bead 2 is the actual round boundary for target 1", second.isRoundComplete)
        assertEquals(1, second.delta)
        assertEquals(1, engine.snapshot.counter)
        assertEquals(1, engine.snapshot.completedRounds)
    }

    @Test
    fun customTarget99KeepsNonCountedImameRule() {
        val engine = TesbihPhysicsEngine()
        engine.configure(98, 0, 99)

        val at99 = landOneBead(engine)
        assertEquals(99, at99.newCounter)
        assertEquals(0, at99.newCompletedRounds)
        assertFalse("99 itself is still a counted bead", at99.isRoundComplete)

        engine.configure(99, 0, 99)
        val imame = landOneBead(engine)
        assertEquals(0, imame.newCounter)
        assertEquals(1, imame.newCompletedRounds)
        assertEquals("99 imame is not counted", 0, imame.delta)
        assertTrue(imame.isRoundComplete)
        assertTrue(imame.isMilestone)
        assertEquals(0, engine.snapshot.counter)
        assertEquals(1, engine.snapshot.completedRounds)
    }

    @Test
    fun customTarget100CountsImameAndCompletesOnPosition100() {
        val engine = TesbihPhysicsEngine()
        engine.configure(99, 0, 100)

        val imame = landOneBead(engine)
        assertEquals(0, imame.newCounter)
        assertEquals(1, imame.newCompletedRounds)
        assertEquals("100 imame is counted", 1, imame.delta)
        assertTrue(imame.isRoundComplete)
        assertTrue(imame.isMilestone)
        assertEquals(0, engine.snapshot.counter)
        assertEquals(1, engine.snapshot.completedRounds)
    }

    @Test
    fun customTarget10000CompletesRoundOnTheBeadAfterReachingTarget() {
        val engine = TesbihPhysicsEngine()
        engine.configure(9999, 0, 10_000)

        val atTarget = landOneBead(engine)
        assertEquals(10_000, atTarget.newCounter)
        assertEquals(0, atTarget.newCompletedRounds)
        assertEquals(1, atTarget.delta)
        assertFalse("reaching 10000 does not close until the next bead", atTarget.isRoundComplete)
        assertEquals(10_000, engine.snapshot.counter)
        assertEquals(0, engine.snapshot.completedRounds)

        val nextRound = landOneBead(engine)
        assertEquals(1, nextRound.newCounter)
        assertEquals(1, nextRound.newCompletedRounds)
        assertEquals(1, nextRound.delta)
        assertTrue("bead 10001 opens the new round and bumps completedRounds", nextRound.isRoundComplete)
        assertEquals(1, engine.snapshot.counter)
        assertEquals(1, engine.snapshot.completedRounds)
    }

    @Test
    fun customTargetsRespectPlainTargetCounterBounds() {
        assertEquals(1, com.lyldz.tesbik.domain.TesbihRoundModel.maxCounterForTarget(1))
        assertEquals(33, com.lyldz.tesbik.domain.TesbihRoundModel.maxCounterForTarget(33))
        assertEquals(99, com.lyldz.tesbik.domain.TesbihRoundModel.maxCounterForTarget(99))
        assertEquals(99, com.lyldz.tesbik.domain.TesbihRoundModel.maxCounterForTarget(100))
        assertEquals(10_000, com.lyldz.tesbik.domain.TesbihRoundModel.maxCounterForTarget(10_000))
    }
}
