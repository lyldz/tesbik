package com.lyldz.tesbik.physics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class TesbihPhysicsWeightedTest {

    private fun stepFor(
        engine: TesbihPhysicsEngine,
        seconds: Float,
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

    private fun pull(engine: TesbihPhysicsEngine, progress: Float, releaseVelocity: Float) {
        engine.updateDrag(progress)
        engine.onDragEnd(releaseVelocity)
    }

    @Test
    fun strongFlickCarriesMomentumAcrossBeadsAndDecelerates() {
        val engine = TesbihPhysicsEngine()
        engine.configure(0, 0, 99)
        pull(engine, 0.5f, 20f)

        val first = engine.snapshot.inFlightBeads.single()
        assertFalse("the directly released bead is not a glide-only bead", first.isGlide)
        assertTrue("flick momentum should be exposed", engine.snapshot.momentum > 0f)

        val counts = ArrayList<PhysicsEvent>()
        var glideSeen = false
        val impacts = ArrayList<Float>()
        var i = 0
        while (i < 600 && counts.size < 20) {
            val events = engine.step(1f / 60f)
            if (engine.snapshot.inFlightBeads.any { it.isGlide }) glideSeen = true
            for (event in events) {
                if (event.kind == PhysicsEventKind.COUNT_CHANGED) {
                    counts.add(event)
                    impacts.add(event.impactSpeedNormalized)
                }
            }
            i++
        }
        assertTrue("flick should glide through multiple beads, got ${counts.size}", counts.size >= 4)
        assertTrue("momentum should spawn glide beads", glideSeen)
        assertEquals(listOf(1, 2, 3), counts.take(3).map { it.newCounter })
        assertTrue(
            "later glide impacts should be lighter than the initial hit",
            impacts.last() < impacts.first()
        )
        assertTrue(
            "momentum should decay as beads land",
            engine.snapshot.momentum < first.velocity
        )
    }

    @Test
    fun strongFlickFrom33GlidesTo66AndSnapsAtDivider() {
        val engine = TesbihPhysicsEngine()
        engine.configure(33, 0, 99)
        pull(engine, 0.5f, 30f)

        val counters = ArrayList<Int>()
        var snapAtDivider = 0f
        var elapsed = 0f
        val dt = 1f / 60f
        while (elapsed < 16f) {
            val events = engine.step(dt)
            elapsed += dt
            for (event in events) {
                if (event.kind == PhysicsEventKind.COUNT_CHANGED) {
                    counters.add(event.newCounter)
                    if (event.newCounter == 66) {
                        snapAtDivider = engine.snapshot.dividerSnap
                    }
                }
            }
            if (engine.snapshot.inFlightBeads.isEmpty() && counters.isNotEmpty() && engine.snapshot.momentum <= 0f) {
                // Give the divider snap spring a moment to settle, then stop.
                if (elapsed > 0.2f) break
            }
        }
        assertEquals("first counted bead after 33 is 34", 34, counters.first())
        assertEquals("glide should stop exactly on the 66 divider", 66, counters.last())
        assertEquals("33 beads from 34..66", 33, counters.size)
        assertTrue("no bead should pass the 66 divider", counters.none { it > 66 })
        assertEquals(66, engine.snapshot.counter)
        assertTrue("divider snap pulse should fire at 66, was $snapAtDivider", snapAtDivider > 0.2f)
        assertTrue("glide chain should end at the divider", engine.snapshot.inFlightBeads.isEmpty())

        // The weighted snap decays smoothly back to rest.
        stepFor(engine, 1.2f, dt)
        assertTrue(
            "divider snap should settle, was ${engine.snapshot.dividerSnap}",
            engine.snapshot.dividerSnap < 0.05f
        )
    }

    @Test
    fun upwardFlickSettlesAtPrevious33Divider() {
        val engine = TesbihPhysicsEngine()
        engine.configure(66, 0, 99)
        pull(engine, -0.5f, -30f)

        val counters = ArrayList<Int>()
        var elapsed = 0f
        val dt = 1f / 60f
        while (elapsed < 16f) {
            val events = engine.step(dt)
            elapsed += dt
            for (event in events) {
                if (event.kind == PhysicsEventKind.COUNT_CHANGED) {
                    counters.add(event.newCounter)
                }
            }
            if (engine.snapshot.inFlightBeads.isEmpty() && counters.isNotEmpty()) break
        }
        assertEquals(65, counters.first())
        assertEquals("upward flick should stop at the 33 divider", 33, counters.last())
        assertEquals(33, engine.snapshot.counter)
        assertTrue(counters.none { it < 33 })
    }

    @Test
    fun slowBidirectionalDragWalks33And99To100To1WithoutBreaking() {
        val engine = TesbihPhysicsEngine()
        engine.configure(33, 0, 99)
        pull(engine, -0.5f, 0f)
        var event = stepFor(engine, 1.5f).single { it.kind == PhysicsEventKind.COUNT_CHANGED }
        assertEquals(-1, event.delta)
        assertEquals(32, event.newCounter)
        assertEquals(32, engine.snapshot.counter)

        pull(engine, 0.5f, 0f)
        event = stepFor(engine, 1.5f).single { it.kind == PhysicsEventKind.COUNT_CHANGED }
        assertEquals(1, event.delta)
        assertEquals(33, event.newCounter)
        assertEquals(33, engine.snapshot.counter)

        // 100 mode: 99 -> 100 (imame) completes the round and rolls to 1,
        // while an upward drag restores 99 and walks back to 98.
        engine.configure(99, 0, 100)
        pull(engine, 0.5f, 0f)
        event = stepFor(engine, 1.5f).single { it.kind == PhysicsEventKind.COUNT_CHANGED }
        assertEquals(1, event.delta)
        assertTrue(event.isRoundComplete)
        assertEquals(0, event.newCounter)
        assertEquals(1, event.newCompletedRounds)

        pull(engine, -0.5f, 0f)
        event = stepFor(engine, 1.5f).single { it.kind == PhysicsEventKind.COUNT_CHANGED }
        assertEquals(-1, event.delta)
        assertEquals(99, event.newCounter)
        assertEquals(0, event.newCompletedRounds)
        assertEquals(99, engine.snapshot.counter)

        pull(engine, -0.5f, 0f)
        event = stepFor(engine, 1.5f).single { it.kind == PhysicsEventKind.COUNT_CHANGED }
        assertEquals(98, event.newCounter)

        // And forward again from 99 completes the second 100 round.
        engine.configure(99, 1, 100)
        pull(engine, 0.5f, 0f)
        event = stepFor(engine, 1.5f).single { it.kind == PhysicsEventKind.COUNT_CHANGED }
        assertEquals(0, event.newCounter)
        assertEquals(2, event.newCompletedRounds)
    }

    @Test
    fun belowFlickThresholdStillCountsOnlyOnce() {
        val engine = TesbihPhysicsEngine()
        engine.configure(0, 0, 99)
        pull(engine, 0.10f, 3.5f)
        assertEquals(0f, engine.snapshot.momentum, 1e-5f)
        val events = stepFor(engine, 2f)
        assertEquals(1, events.count { it.kind == PhysicsEventKind.COUNT_CHANGED })
        assertEquals(1, engine.snapshot.counter)
        assertTrue(abs(engine.snapshot.momentum) < 1e-5f)
    }
}
