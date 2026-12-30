package com.lyldz.tesbik.physics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TesbihDurakPhysicsTest {

    private data class TimedEvent(
        val timeSec: Float,
        val stepIndex: Int,
        val event: PhysicsEvent
    )

    private fun durak(engine: TesbihPhysicsEngine, number: Int): DurakState? =
        engine.snapshot.duraks.firstOrNull { it.beadNumber == number }

    private fun stepUntil(
        engine: TesbihPhysicsEngine,
        maxSeconds: Float,
        dt: Float = 1f / 120f,
        prefix: MutableList<TimedEvent>? = null,
        prefixSteps: Int = 0,
        stop: (List<PhysicsEvent>) -> Boolean
    ): Pair<List<PhysicsEvent>, Float> {
        val all = ArrayList<PhysicsEvent>()
        var elapsed = 0f
        var step = prefixSteps
        while (elapsed < maxSeconds) {
            val events = engine.step(dt)
            elapsed += dt
            if (prefix != null) {
                for (e in events) prefix.add(TimedEvent(elapsed, step, e))
            }
            all += events
            if (stop(events)) return all to elapsed
            step++
        }
        return all to elapsed
    }

    @Test
    fun durakWaitsOnUpperStackWhile33_66_99BeadIsInFlight() {
        // target, startCounter, durak bead number
        val cases = listOf(
            Triple(33, 32, 33),
            Triple(99, 32, 33),
            Triple(99, 65, 66),
            Triple(99, 98, 99),
            Triple(100, 32, 33),
            Triple(100, 65, 66),
            Triple(100, 98, 99)
        )
        for ((target, startCounter, number) in cases) {
            val engine = TesbihPhysicsEngine()
            engine.configure(startCounter, 0, target)
            engine.triggerTapAdvance()
            val flying = engine.snapshot.inFlightBeads.single()
            assertEquals("bead number", number, flying.beadNumber)
            assertTrue("bead carries durak ($target/$number)", flying.hasDurakAfter)

            val initial = durak(engine, number)
            assertNotNull("durak state for $target/$number", initial)
            assertEquals(
                "durak must wait on the upper stack while bead $number flies",
                DurakPhase.WAITING_UPPER,
                initial!!.phase
            )
            assertTrue(
                "waiting durak must stay in upper half, was ${initial.yFromGapCenterD}",
                initial.yFromGapCenterD < -0.35f
            )
            assertFalse("durak has not landed yet", initial.landed)

            var countTime = -1f
            var sawMidFlightWaiting = false
            var elapsed = 0f
            val dt = 1f / 120f
            while (elapsed < 2f && countTime < 0f) {
                val snap = engine.snapshot
                val beadAlive = snap.inFlightBeads.any {
                    it.beadNumber == number && it.direction > 0
                }
                if (beadAlive) {
                    val state = snap.duraks.first { it.beadNumber == number }
                    assertEquals(
                        "durak must remain WAITING_UPPER mid-flight ($target/$number)",
                        DurakPhase.WAITING_UPPER,
                        state.phase
                    )
                    assertTrue(
                        "durak must not follow the bead into the gap ($target/$number): y=${state.yFromGapCenterD}",
                        // The imame is taller, so the 99 separator waits a
                        // little lower under it but still above the gap centre.
                        state.yFromGapCenterD < -0.05f
                    )
                    val progress = snap.inFlightBeads
                        .first { it.beadNumber == number && it.direction > 0 }
                        .progress
                    if (progress > 0.60f) sawMidFlightWaiting = true
                }
                val events = engine.step(dt)
                elapsed += dt
                if (events.any { it.kind == PhysicsEventKind.COUNT_CHANGED && it.delta == 1 }) {
                    countTime = elapsed
                }
            }
            assertTrue("count should happen for $target/$number", countTime > 0f)
            assertTrue(
                "bead should be observed mid-flight while durak waits ($target/$number)",
                sawMidFlightWaiting
            )

            // Right after the bead landed the durak has just been released and
            // is in its own free-fall state, still above the lower seat.
            val justAfter = durak(engine, number)!!
            assertEquals(
                "durak should start falling only after bead landed ($target/$number)",
                DurakPhase.FALLING,
                justAfter.phase
            )
            assertFalse("no landing event before first impact", justAfter.landed)
        }
    }

    @Test
    fun durakFallsAfterBeadLandsAndProducesSingleOrderedDurakLandedEvent() {
        val engine = TesbihPhysicsEngine()
        engine.configure(65, 0, 100)
        engine.triggerTapAdvance()

        val events = ArrayList<TimedEvent>()
        var countTime = -1f
        var countStep = -1
        var landedTime = -1f
        var landedStep = -1
        var landedCount = 0
        var maxFallY = -10f
        var sawFalling = false
        var sawBouncing = false
        var previousFallingY = Float.NaN
        val dt = 1f / 120f
        var elapsed = 0f
        var step = 0
        while (elapsed < 2.5f) {
            val snapBefore = engine.snapshot
            val stateBefore = snapBefore.duraks.first { it.beadNumber == 66 }
            if (stateBefore.phase == DurakPhase.FALLING) {
                sawFalling = true
                val fallingY = stateBefore.yFromGapCenterD
                if (previousFallingY.isFinite()) {
                    assertTrue(
                        "falling durak moves downward from $previousFallingY to $fallingY",
                        fallingY >= previousFallingY - 1e-5f
                    )
                }
                assertTrue(
                    "falling durak starts from the fixed upper reference and stays above the lower seat, y=$fallingY",
                    fallingY <= TesbihPhysicsEngine.DURAK_SLOT_LOWER_Y_D + 1e-3f
                )
                previousFallingY = fallingY
            } else {
                previousFallingY = Float.NaN
            }
            if (stateBefore.phase == DurakPhase.BOUNCING) sawBouncing = true
            maxFallY = maxOf(maxFallY, stateBefore.yFromGapCenterD)

            val stepEvents = engine.step(dt)
            elapsed += dt
            for (event in stepEvents) {
                if (event.kind == PhysicsEventKind.COUNT_CHANGED) {
                    countTime = elapsed
                    countStep = step
                }
                if (event.kind == PhysicsEventKind.DURAK_LANDED) {
                    landedCount++
                    landedTime = elapsed
                    landedStep = step
                    events.add(TimedEvent(elapsed, step, event))
                    assertEquals("durak landed delta", 0, event.delta)
                    assertFalse("durak landed is not milestone count", event.isMilestone)
                    assertTrue(
                        "durak landed impact normalized",
                        event.impactSpeedNormalized in 0f..1f
                    )
                    assertTrue(
                        "durak landed after bead count",
                        event.impactSpeedNormalized > 0f
                    )
                }
            }
            step++
        }

        assertTrue("bead should count first", countTime > 0f)
        assertEquals("exactly one DURAK_LANDED", 1, landedCount)
        assertEquals("durak landed once", 1, events.size)
        assertTrue(
            "DURAK_LANDED must be in a later frame than COUNT_CHANGED (count=$countStep, landed=$landedStep)",
            landedStep > countStep
        )
        assertTrue(
            "DURAK_LANDED must be clearly later in time (count=$countTime, landed=$landedTime)",
            landedTime - countTime >= 0.15f
        )
        assertTrue("DURAK_LANDED event must contain a duration after COUNT_CHANGED", landedTime > countTime)
        assertTrue("durak should have been observed falling", sawFalling)
        assertTrue("durak should have a damped bounce", sawBouncing)
        assertTrue("durak falls past the gap centre, maxY=$maxFallY", maxFallY > 0.25f)

        val finalState = durak(engine, 66)!!
        assertEquals(DurakPhase.SEATED, finalState.phase)
        assertEquals(DurakStack.LOWER, finalState.stack)
        assertTrue("durak should have landed", finalState.landed)
        assertTrue("durak should have bounced", finalState.bounceCount >= 1)
        assertEquals("seated on top of lower stack", 0.5f, finalState.yFromGapCenterD, 0.25f)
        assertEquals(66, engine.snapshot.counter)
    }

    @Test
    fun mode100LandingsAt33_66_99EachEmitOneDurakLandedAfterCount() {
        val engine = TesbihPhysicsEngine()
        for ((start, expected) in listOf(32 to 33, 65 to 66, 98 to 99)) {
            engine.configure(start, 0, 100)
            engine.triggerTapAdvance()
            val events = ArrayList<TimedEvent>()
            var step = 0
            val dt = 1f / 120f
            var elapsed = 0f
            while (elapsed < 2.5f) {
                val stepEvents = engine.step(dt)
                elapsed += dt
                for (e in stepEvents) events.add(TimedEvent(elapsed, step, e))
                step++
            }
            val counts = events.filter { it.event.kind == PhysicsEventKind.COUNT_CHANGED }
            val landings = events.filter { it.event.kind == PhysicsEventKind.DURAK_LANDED }
            assertEquals("one count for $expected", 1, counts.size)
            assertEquals("count value for $expected", expected, counts.single().event.newCounter)
            assertEquals("one durak landing for $expected", 1, landings.size)
            assertTrue(
                "durak landing must follow count frame for $expected",
                landings.single().stepIndex > counts.single().stepIndex
            )
            assertTrue(
                "durak landing must follow count time for $expected",
                landings.single().timeSec > counts.single().timeSec
            )
            val state = durak(engine, expected)!!
            assertEquals("durak $expected seated", DurakPhase.SEATED, state.phase)
            assertEquals("durak $expected lower stack", DurakStack.LOWER, state.stack)
            assertTrue("durak $expected landed", state.landed)
        }
        // 99 mode keeps 33/66 divider disks and adds a non-visual 99 seam for
        // the non-counted big imame.
        engine.configure(0, 0, 99)
        assertEquals(listOf(33, 66, 99), engine.snapshot.duraks.map { it.beadNumber })
        assertTrue(
            "99 seam is the imame seam, not a small divider disk",
            engine.snapshot.duraks.first { it.beadNumber == 99 }.hasVisual.not()
        )
        engine.configure(0, 0, 33)
        assertEquals(listOf(33), engine.snapshot.duraks.map { it.beadNumber })
        engine.configure(0, 0, 100)
        assertEquals(listOf(33, 66, 99), engine.snapshot.duraks.map { it.beadNumber })
        engine.configure(0, 0, null)
        assertTrue(engine.snapshot.duraks.isEmpty())
    }

    @Test
    fun mode99LandingAt99EmitsDurakLandedAfterCountWhileImameIsNonCounted() {
        val engine = TesbihPhysicsEngine()
        engine.configure(98, 0, 99)
        engine.triggerTapAdvance()
        val events = ArrayList<PhysicsEvent>()
        var elapsed = 0f
        val dt = 1f / 120f
        while (elapsed < 2.5f) {
            events += engine.step(dt)
            elapsed += dt
        }
        val counts = events.filter { it.kind == PhysicsEventKind.COUNT_CHANGED }
        val landings = events.filter { it.kind == PhysicsEventKind.DURAK_LANDED }
        assertEquals(1, counts.size)
        assertEquals(99, counts.single().newCounter)
        assertEquals(1, landings.size)
        assertTrue(
            "durak landing must follow the 99 bead collision",
            events.indexOf(landings.single()) > events.indexOf(counts.single())
        )
        val state = durak(engine, 99)!!
        assertEquals(DurakPhase.SEATED, state.phase)
        assertEquals(DurakStack.LOWER, state.stack)
        assertTrue(state.landed)
        assertEquals(99, engine.snapshot.counter)
        assertEquals(0, engine.snapshot.completedRounds)
    }

    @Test
    fun undoReturnsDurakToUpperSeamWithoutLandingEvent() {
        val engine = TesbihPhysicsEngine()
        engine.configure(32, 0, 99)
        engine.triggerTapAdvance()
        stepUntil(engine, 2.5f) { events ->
            events.any { it.kind == PhysicsEventKind.COUNT_CHANGED }
        }
        // Let the fall and bounce fully settle.
        val settleEvents = ArrayList<PhysicsEvent>()
        stepUntil(engine, 1.5f) { events ->
            settleEvents += events
            false
        }
        val settled = durak(engine, 33)!!
        assertEquals(DurakPhase.SEATED, settled.phase)
        assertEquals(DurakStack.LOWER, settled.stack)
        assertEquals(33, engine.snapshot.counter)

        // Undo: bead 33 is pushed back up to the upper stack.
        engine.updateDrag(-0.5f)
        engine.onDragEnd(0f)
        assertEquals(1, engine.snapshot.inFlightBeads.count { it.direction < 0 })
        val lifting = durak(engine, 33)!!
        assertEquals(
            "undoing the durak bead lifts the separator with it",
            DurakPhase.LIFTING,
            lifting.phase
        )

        val undoEvents = ArrayList<PhysicsEvent>()
        var elapsed = 0f
        val dt = 1f / 120f
        while (elapsed < 2.5f) {
            val events = engine.step(dt)
            elapsed += dt
            undoEvents += events
            if (events.any {
                    it.kind == PhysicsEventKind.COUNT_CHANGED && it.delta == -1
                }
            ) break
        }
        assertTrue(
            "undo must not emit DURAK_LANDED",
            undoEvents.none { it.kind == PhysicsEventKind.DURAK_LANDED }
        )
        assertEquals(1, undoEvents.count { it.kind == PhysicsEventKind.COUNT_CHANGED && it.delta == -1 })
        assertEquals(32, engine.snapshot.counter)
        // Let the 1.0D post-collision seating slide finish (no events).
        stepUntil(engine, 0.30f) { false }
        val afterUndo = durak(engine, 33)!!
        assertEquals(DurakPhase.SEATED, afterUndo.phase)
        assertEquals(DurakStack.UPPER, afterUndo.stack)
        assertTrue(
            "after undo durak sits in upper seam, y=${afterUndo.yFromGapCenterD}",
            afterUndo.yFromGapCenterD < -1.2f
        )
        // No stray landing later after the undo.
        val later = ArrayList<PhysicsEvent>()
        stepUntil(engine, 1.2f) { events ->
            later += events
            false
        }
        assertTrue(later.none { it.kind == PhysicsEventKind.DURAK_LANDED })
    }

    @Test
    fun rapidConsecutivePullsDoNotLoseOrDuplicateDurakFall() {
        // target, startCounter, durak number, expected final counter, expected seat y
        val cases = listOf(
            listOf(99, 31, 33, 34, 1.9f),
            listOf(100, 65, 66, 68, 2.9f)
        )
        for (raw in cases) {
            val target = raw[0] as Int
            val start = raw[1] as Int
            val number = raw[2] as Int
            val expectedFinal = raw[3] as Int
            val expectedSeatY = raw[4] as Float
            val engine = TesbihPhysicsEngine()
            engine.configure(start, 0, target)
            repeat(3) { engine.triggerTapAdvance() }
            assertEquals(3, engine.snapshot.inFlightBeads.size)

            val events = ArrayList<TimedEvent>()
            var elapsed = 0f
            var step = 0
            val dt = 1f / 120f
            while (elapsed < 3f) {
                val stepEvents = engine.step(dt)
                elapsed += dt
                for (e in stepEvents) events.add(TimedEvent(elapsed, step, e))
                step++
            }
            val counts = events.filter { it.event.kind == PhysicsEventKind.COUNT_CHANGED }
            assertEquals("three counts ($target/$number)", 3, counts.size)
            val durakCountFrame = counts.first {
                it.event.newCounter == number
            }.stepIndex
            val landings = events.filter { it.event.kind == PhysicsEventKind.DURAK_LANDED }
            assertEquals("exactly one durak landing ($target/$number)", 1, landings.size)
            assertTrue(
                "durak fall must not be lost amid rapid pulls ($target/$number)",
                landings.single().stepIndex > durakCountFrame
            )
            assertEquals(expectedFinal, engine.snapshot.counter)
            val state = durak(engine, number)!!
            assertEquals(DurakPhase.SEATED, state.phase)
            assertEquals(DurakStack.LOWER, state.stack)
            assertEquals(
                "durak should ride the lower stack down ($target/$number)",
                expectedSeatY,
                state.yFromGapCenterD,
                0.30f
            )
        }
    }

    @Test
    fun resetAndModeTransitionsClearDurakFallState() {
        val engine = TesbihPhysicsEngine()
        engine.configure(65, 0, 100)
        engine.triggerTapAdvance()
        stepUntil(engine, 2f) { events ->
            events.any { it.kind == PhysicsEventKind.COUNT_CHANGED }
        }
        assertEquals(DurakPhase.FALLING, durak(engine, 66)!!.phase)

        // "Sifirla" mid-fall clears beads, separators and drops.
        engine.setCounter(0, 0)
        assertTrue(
            "reset must clear falling durak",
            engine.snapshot.duraks.none {
                it.phase == DurakPhase.FALLING || it.phase == DurakPhase.BOUNCING
            }
        )
        val afterReset = ArrayList<PhysicsEvent>()
        stepUntil(engine, 1.5f) { events ->
            afterReset += events
            false
        }
        assertTrue(
            "reset must not emit a delayed DURAK_LANDED",
            afterReset.none { it.kind == PhysicsEventKind.DURAK_LANDED }
        )

        // Mode transition 100 -> 99 mid-fall clears the 99 marker/drop. 99 mode
        // keeps the 99 seam too (for the non-counted imame), but starts fresh.
        engine.configure(98, 0, 100)
        engine.triggerTapAdvance()
        stepUntil(engine, 2f) { events ->
            events.any { it.kind == PhysicsEventKind.COUNT_CHANGED }
        }
        assertEquals(DurakPhase.FALLING, durak(engine, 99)!!.phase)

        engine.setTarget(99)
        assertEquals(listOf(33, 66, 99), engine.snapshot.duraks.map { it.beadNumber })
        assertTrue(
            "mode change clears the old fall",
            engine.snapshot.duraks.none {
                it.phase == DurakPhase.FALLING || it.phase == DurakPhase.BOUNCING
            }
        )
        val afterMode = ArrayList<PhysicsEvent>()
        stepUntil(engine, 1.5f) { events ->
            afterMode += events
            false
        }
        assertTrue(afterMode.none { it.kind == PhysicsEventKind.DURAK_LANDED })

        // 100 -> 33 -> 100 marker sets stay consistent.
        engine.setTarget(33)
        assertEquals(listOf(33), engine.snapshot.duraks.map { it.beadNumber })
        engine.setTarget(100)
        assertEquals(listOf(33, 66, 99), engine.snapshot.duraks.map { it.beadNumber })
        engine.setTarget(null)
        assertTrue(engine.snapshot.duraks.isEmpty())
    }

    @Test
    fun settledDurakStaysOnLowerStackWhenForwardCountingWrapsPastMidpoint() {
        val engine = TesbihPhysicsEngine()
        engine.configure(32, 0, 99)
        repeat(51) { engine.triggerTapAdvance() }
        var elapsed = 0f
        while (elapsed < 9f) {
            engine.step(0.032f)
            elapsed += 0.032f
        }
        assertEquals(83, engine.snapshot.counter)
        assertTrue(engine.snapshot.inFlightBeads.isEmpty())

        val divider = durak(engine, 33)!!
        assertEquals(DurakPhase.SEATED, divider.phase)
        assertEquals(DurakStack.LOWER, divider.stack)
        assertTrue("settled durak must keep landed=true", divider.landed)
    }
}
