package com.lyldz.tesbik.physics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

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

    private fun assertSinglePullCountsExactlyOnce(
        target: Int?,
        startCounter: Int,
        progress: Float,
        releaseVelocity: Float,
        expectedDelta: Int = if (progress >= 0f) 1 else -1
    ) {
        val engine = TesbihPhysicsEngine()
        engine.configure(startCounter, 0, target)
        pull(engine, progress, releaseVelocity)
        assertEquals(
            "one pull spawns exactly one bead (target=$target, vel=$releaseVelocity)",
            1,
            engine.snapshot.inFlightBeads.size
        )

        val events = ArrayList<PhysicsEvent>()
        var elapsed = 0f
        val dt = 1f / 60f
        while (elapsed < 6f) {
            events += engine.step(dt)
            elapsed += dt
        }
        val counts = events.filter { it.kind == PhysicsEventKind.COUNT_CHANGED }
        assertEquals(
            "one gesture must count at most one bead (target=$target, vel=$releaseVelocity)",
            1,
            counts.size
        )
        assertEquals("count delta", expectedDelta, counts.single().delta)
        assertTrue(
            "no bead may remain in flight after the single pull settles",
            engine.snapshot.inFlightBeads.isEmpty()
        )
        assertEquals(
            "counter after the single pull (target=$target, vel=$releaseVelocity)",
            startCounter + expectedDelta,
            engine.snapshot.counter
        )
        // Extra idle time must not spawn or count anything further.
        val idle = stepFor(engine, 8f, dt)
        assertTrue(
            "no runaway count after settling (target=$target, vel=$releaseVelocity): $idle",
            idle.none { it.kind == PhysicsEventKind.COUNT_CHANGED }
        )
        assertTrue(engine.snapshot.inFlightBeads.isEmpty())
    }

    @Test
    fun strongFlickSpawnsOnlyOneBeadAndNeverSelfSlides() {
        assertSinglePullCountsExactlyOnce(
            target = 99,
            startCounter = 0,
            progress = 0.5f,
            releaseVelocity = 20f
        )
    }

    @Test
    fun extremeFlickInFreeModeNeverRunsAway() {
        assertSinglePullCountsExactlyOnce(
            target = null,
            startCounter = 0,
            progress = 0.6f,
            releaseVelocity = 100f
        )
        assertSinglePullCountsExactlyOnce(
            target = null,
            startCounter = 10,
            progress = 0.9f,
            releaseVelocity = 500f
        )
    }

    @Test
    fun strongFlickFrom33CountsOnly34AndNeverGlidesTo66() {
        val engine = TesbihPhysicsEngine()
        engine.configure(33, 0, 99)
        pull(engine, 0.5f, 30f)

        val counters = ArrayList<Int>()
        var elapsed = 0f
        val dt = 1f / 60f
        while (elapsed < 10f) {
            val events = engine.step(dt)
            elapsed += dt
            for (event in events) {
                if (event.kind == PhysicsEventKind.COUNT_CHANGED) {
                    counters.add(event.newCounter)
                }
            }
        }
        assertEquals("only the pulled bead 34 is counted", listOf(34), counters)
        assertEquals(34, engine.snapshot.counter)
        assertTrue("no bead may pass on to the 66 divider", counters.none { it > 34 })
        assertTrue("strand must be at rest after the single bead lands", engine.snapshot.inFlightBeads.isEmpty())
        stepFor(engine, 3f, dt)
        assertEquals("counter must stay at 34", 34, engine.snapshot.counter)
    }

    @Test
    fun singleBeadLandingOnDividerStillFiresDampedSnap() {
        val engine = TesbihPhysicsEngine()
        engine.configure(65, 0, 99)
        pull(engine, 0.5f, 30f)

        val counters = ArrayList<Int>()
        var snapAtDivider = 0f
        val dt = 1f / 60f
        var elapsed = 0f
        while (elapsed < 2f) {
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
        }
        assertEquals("one pull from 65 counts only 66", listOf(66), counters)
        assertEquals(66, engine.snapshot.counter)
        assertTrue("divider snap pulse should fire at 66, was $snapAtDivider", snapAtDivider > 0.2f)
        assertTrue("no bead remains after landing", engine.snapshot.inFlightBeads.isEmpty())
        assertTrue("no further counts after landing", counters.none { it > 66 })

        // The weighted snap decays smoothly back to rest.
        stepFor(engine, 1.2f, dt)
        assertTrue(
            "divider snap should settle, was ${engine.snapshot.dividerSnap}",
            engine.snapshot.dividerSnap < 0.05f
        )
    }

    @Test
    fun upwardFlickCountsOnlyOneBeadAndNeverSlidesToPreviousDivider() {
        val engine = TesbihPhysicsEngine()
        engine.configure(66, 0, 99)
        pull(engine, -0.5f, -30f)

        val counters = ArrayList<Int>()
        var elapsed = 0f
        val dt = 1f / 60f
        while (elapsed < 10f) {
            val events = engine.step(dt)
            elapsed += dt
            for (event in events) {
                if (event.kind == PhysicsEventKind.COUNT_CHANGED) {
                    counters.add(event.newCounter)
                }
            }
        }
        assertEquals("only the pulled bead 65 is undone", listOf(65), counters)
        assertEquals(65, engine.snapshot.counter)
        assertTrue("upward flick must not glide down to the 33 divider", counters.none { it < 65 })
        assertTrue(engine.snapshot.inFlightBeads.isEmpty())
        stepFor(engine, 3f, dt)
        assertEquals(65, engine.snapshot.counter)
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
        val events = stepFor(engine, 2f)
        assertEquals(1, events.count { it.kind == PhysicsEventKind.COUNT_CHANGED })
        assertEquals(1, engine.snapshot.counter)
        assertTrue(engine.snapshot.inFlightBeads.isEmpty())

        // And it stays put: no follow-up bead after the single landing.
        val idle = stepFor(engine, 3f)
        assertTrue(idle.none { it.kind == PhysicsEventKind.COUNT_CHANGED })
        assertEquals(1, engine.snapshot.counter)
        assertTrue(engine.snapshot.inFlightBeads.isEmpty())
    }
}
