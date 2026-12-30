package com.lyldz.tesbik.physics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TesbihPhysicsEngineTest {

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

    @Test
    fun belowThresholdRelease_snapsBackWithoutCounting() {
        val engine = TesbihPhysicsEngine()
        for (fraction in listOf(0.20f, 0.25f, 0.30f)) {
            engine.configure(5, 0, 99)
            engine.updateDrag(fraction)
            assertTrue(engine.snapshot.isDragging)
            assertEquals(fraction, engine.snapshot.dragProgress, 1e-4f)
            assertEquals(1, engine.snapshot.activeDirection)

            engine.onDragEnd(0.4f)
            assertFalse(engine.snapshot.isDragging)
            assertEquals(0, engine.snapshot.activeDirection)

            val events = stepFor(engine, 0.8f)
            assertEquals(
                "Exactly one SNAPPED_BACK for fraction $fraction",
                1,
                events.count { it.kind == PhysicsEventKind.SNAPPED_BACK }
            )
            assertTrue(
                "No count event for fraction $fraction",
                events.none { it.kind == PhysicsEventKind.COUNT_CHANGED }
            )
            assertTrue(engine.snapshot.inFlightBeads.isEmpty())
            assertEquals(5, engine.snapshot.counter)
            assertEquals(0, engine.snapshot.completedRounds)
            assertEquals(0f, engine.snapshot.dragProgress, 0.001f)
        }
    }

    @Test
    fun aboveThresholdPull_spawnsBeadAndCountsPlusOne() {
        val engine = TesbihPhysicsEngine()
        engine.configure(5, 0, 99)
        engine.updateDrag(0.45f)
        engine.onDragEnd(0f)

        // The active drag is released immediately while the bead flies.
        assertFalse(engine.snapshot.isDragging)
        assertEquals(0f, engine.snapshot.dragProgress, 1e-5f)
        assertEquals(1, engine.snapshot.inFlightBeads.size)
        val flying = engine.snapshot.inFlightBeads.single()
        val expectedGapProgress = TesbihPhysicsEngine.dragToGapProgress(0.45f)
        assertEquals(1, flying.direction)
        assertEquals(expectedGapProgress, flying.progress, 1e-5f)
        assertEquals(expectedGapProgress, flying.startProgress, 1e-5f)
        assertEquals(6, flying.beadNumber)
        assertFalse(flying.hasDurakAfter)

        val events = stepFor(engine, 1.5f)
        val count = events.single { it.kind == PhysicsEventKind.COUNT_CHANGED }
        assertEquals(1, count.delta)
        assertEquals(6, count.newCounter)
        assertEquals(0, count.newCompletedRounds)
        assertFalse(count.isMilestone)
        assertFalse(count.isRoundComplete)
        assertTrue(count.impactSpeedNormalized in 0f..1f)
        assertTrue(count.impactSpeedNormalized > 0f)
        assertEquals(6, engine.snapshot.counter)
        assertTrue(engine.snapshot.inFlightBeads.isEmpty())
    }

    @Test
    fun fastFlingBelowDragThreshold_stillCountsPlusOne() {
        val engine = TesbihPhysicsEngine()
        engine.configure(0, 0, 99)
        engine.updateDrag(0.10f)
        engine.onDragEnd(3.5f)

        val events = stepFor(engine, 1.5f)
        val count = events.single { it.kind == PhysicsEventKind.COUNT_CHANGED }
        assertEquals(1, count.delta)
        assertEquals(1, count.newCounter)
        assertEquals(1, engine.snapshot.counter)
    }

    @Test
    fun slowFlingBelowThreshold_snapsBack() {
        val engine = TesbihPhysicsEngine()
        engine.configure(0, 0, 99)
        engine.updateDrag(0.10f)
        engine.onDragEnd(1.2f)

        val events = stepFor(engine, 0.8f)
        assertTrue(events.any { it.kind == PhysicsEventKind.SNAPPED_BACK })
        assertTrue(events.none { it.kind == PhysicsEventKind.COUNT_CHANGED })
        assertEquals(0, engine.snapshot.counter)
    }

    @Test
    fun upwardPushAtZero_isResistedAndNeverCountsNegative() {
        val engine = TesbihPhysicsEngine()
        engine.configure(0, 0, 99)

        engine.updateDrag(-1f)
        assertEquals(-0.18f, engine.snapshot.dragProgress, 1e-4f)
        assertEquals(-1, engine.snapshot.activeDirection)

        // Any upward push in the empty zero state is clamped to the resistance limit.
        engine.updateDrag(-0.4f)
        assertEquals(-0.18f, engine.snapshot.dragProgress, 1e-4f)

        // Even a strong upward fling cannot create a negative bead at zero.
        engine.onDragEnd(-5f)
        assertFalse(engine.snapshot.isDragging)
        val events = stepFor(engine, 0.8f)
        assertTrue(events.any { it.kind == PhysicsEventKind.SNAPPED_BACK })
        assertTrue(events.none { it.kind == PhysicsEventKind.COUNT_CHANGED })
        assertTrue(engine.snapshot.inFlightBeads.isEmpty())
        assertEquals(0, engine.snapshot.counter)
        assertEquals(0, engine.snapshot.completedRounds)
        assertEquals(0f, engine.snapshot.dragProgress, 0.001f)
    }

    @Test
    fun upwardPushWithBeadsAbove_decrementsCounter() {
        val engine = TesbihPhysicsEngine()
        engine.configure(3, 0, 99)
        engine.updateDrag(-0.5f)
        assertEquals(-0.5f, engine.snapshot.dragProgress, 1e-4f)
        engine.onDragEnd(0f)

        val events = stepFor(engine, 1.5f)
        val count = events.single { it.kind == PhysicsEventKind.COUNT_CHANGED }
        assertEquals(-1, count.delta)
        assertEquals(2, count.newCounter)
        assertEquals(2, engine.snapshot.counter)

        // Pulling the last remaining bead returns cleanly to zero.
        engine.updateDrag(-0.5f)
        engine.onDragEnd(0f)
        val downEvents = stepFor(engine, 1.5f)
        val second = downEvents.single { it.kind == PhysicsEventKind.COUNT_CHANGED }
        assertEquals(-1, second.delta)
        assertEquals(1, engine.snapshot.counter)
    }

    @Test
    fun upwardPushAcrossCompletedRound_restoresPreviousRound() {
        val engine = TesbihPhysicsEngine()
        engine.configure(0, 1, 33)
        engine.updateDrag(-0.5f)
        engine.onDragEnd(0f)

        val events = stepFor(engine, 1.5f)
        val count = events.single { it.kind == PhysicsEventKind.COUNT_CHANGED }
        assertEquals(-1, count.delta)
        assertEquals(0, count.newCompletedRounds)
        assertEquals(32, count.newCounter)
        assertEquals(32, engine.snapshot.counter)
        assertEquals(0, engine.snapshot.completedRounds)
    }

    @Test
    fun mode33_shows33ThenNextBeadOpensNewRound() {
        val engine = TesbihPhysicsEngine()
        engine.configure(32, 0, 33)
        engine.triggerTapAdvance()
        assertTrue(engine.snapshot.inFlightBeads.single().hasDurakAfter)
        assertEquals(33, engine.snapshot.inFlightBeads.single().beadNumber)

        var count: PhysicsEvent? = null
        var snapAt33 = 0f
        var elapsed = 0f
        while (elapsed < 1.5f) {
            for (event in engine.step(1f / 60f)) {
                if (event.kind == PhysicsEventKind.COUNT_CHANGED) {
                    count = event
                    snapAt33 = engine.snapshot.dividerSnap
                }
            }
            elapsed += 1f / 60f
        }
        val countEvent = requireNotNull(count)
        assertEquals(1, countEvent.delta)
        assertTrue(countEvent.isMilestone)
        assertFalse("33 must remain visible before the round closes", countEvent.isRoundComplete)
        assertEquals(33, countEvent.newCounter)
        assertEquals(0, countEvent.newCompletedRounds)
        assertEquals(33, engine.snapshot.counter)
        assertEquals(0, engine.snapshot.completedRounds)
        assertTrue(
            "landing on 33 must fire the divider snap, was $snapAt33",
            snapAt33 > 0.2f
        )

        // The next pull moves bead 1 of the new round and completes round 1.
        engine.triggerTapAdvance()
        assertEquals(1, engine.snapshot.inFlightBeads.single().beadNumber)
        val nextEvents = stepFor(engine, 1.5f)
        val nextCount = nextEvents.single { it.kind == PhysicsEventKind.COUNT_CHANGED }
        assertEquals(1, nextCount.delta)
        assertTrue(nextCount.isRoundComplete)
        assertEquals(1, nextCount.newCounter)
        assertEquals(1, nextCount.newCompletedRounds)
        assertEquals(1, engine.snapshot.counter)
        assertEquals(1, engine.snapshot.completedRounds)

        // Undo from the stopped 33 returns to 32.
        engine.configure(33, 0, 33)
        engine.updateDrag(-0.5f)
        engine.onDragEnd(0f)
        val undo = stepFor(engine, 1.5f).single { it.kind == PhysicsEventKind.COUNT_CHANGED }
        assertEquals(-1, undo.delta)
        assertEquals(32, undo.newCounter)
        assertEquals(32, engine.snapshot.counter)
    }

    @Test
    fun mode99_milestonesAt33And66_andStopsAt99WithoutClosingRound() {
        val engine = TesbihPhysicsEngine()
        engine.configure(32, 0, 99)
        engine.triggerTapAdvance()
        val at33 = stepFor(engine, 1.5f).single { it.kind == PhysicsEventKind.COUNT_CHANGED }
        assertEquals(33, at33.newCounter)
        assertTrue(at33.isMilestone)
        assertFalse(at33.isRoundComplete)

        engine.configure(65, 0, 99)
        engine.triggerTapAdvance()
        val at66 = stepFor(engine, 1.5f).single { it.kind == PhysicsEventKind.COUNT_CHANGED }
        assertEquals(66, at66.newCounter)
        assertTrue(at66.isMilestone)
        assertFalse(at66.isRoundComplete)

        engine.configure(98, 0, 99)
        engine.triggerTapAdvance()
        var at99: PhysicsEvent? = null
        var snapAt99 = 0f
        var elapsed99 = 0f
        while (elapsed99 < 1.5f) {
            for (event in engine.step(1f / 60f)) {
                if (event.kind == PhysicsEventKind.COUNT_CHANGED) {
                    at99 = event
                    snapAt99 = engine.snapshot.dividerSnap
                }
            }
            elapsed99 += 1f / 60f
        }
        val at99Event = requireNotNull(at99)
        assertTrue(at99Event.isMilestone)
        assertFalse("99 must stay visible; the imame pass closes the round", at99Event.isRoundComplete)
        assertEquals(99, at99Event.newCounter)
        assertEquals(0, at99Event.newCompletedRounds)
        assertEquals(99, engine.snapshot.counter)
        assertEquals(0, engine.snapshot.completedRounds)
        assertTrue(
            "landing on 99 must fire the divider snap, was $snapAt99",
            snapAt99 > 0.2f
        )
    }

    @Test
    fun mode99_imameIsVisibleNotCountedAndPassingItStartsNewRound() {
        val engine = TesbihPhysicsEngine()
        engine.configure(99, 0, 99)
        assertTrue("99 mode carries a big imame slot", engine.isImameBead(100))
        assertFalse("position 99 is an ordinary bead", engine.isImameBead(99))
        assertTrue(engine.shouldShowDurakAfter(99))
        assertFalse("imame is not a small divider disk", engine.shouldShowDividerAfter(99))

        engine.triggerTapAdvance()
        val flyingImame = engine.snapshot.inFlightBeads.single()
        assertEquals("imame sits after bead 99", 100, flyingImame.beadNumber)
        assertTrue(engine.isImameBead(flyingImame.beadNumber))
        assertEquals("counter waits at 99 while the imame flies", 99, engine.snapshot.counter)

        val events = stepFor(engine, 1.5f)
        val pass = events.single { it.kind == PhysicsEventKind.COUNT_CHANGED }
        assertEquals("imame pass must not increment counts", 0, pass.delta)
        assertTrue(pass.isMilestone)
        assertTrue(pass.isRoundComplete)
        assertEquals(0, pass.newCounter)
        assertEquals(1, pass.newCompletedRounds)
        assertEquals(0, engine.snapshot.counter)
        assertEquals(1, engine.snapshot.completedRounds)

        // Next real bead starts the new round at 1/99.
        engine.triggerTapAdvance()
        assertEquals(1, engine.snapshot.inFlightBeads.single().beadNumber)
        val next = stepFor(engine, 1.5f)
            .single { it.kind == PhysicsEventKind.COUNT_CHANGED }
        assertEquals(1, next.delta)
        assertEquals(1, next.newCounter)
        assertEquals(1, next.newCompletedRounds)
        assertFalse(next.isRoundComplete)
    }

    @Test
    fun mode99_undoRestoresImame99Then98Consistently() {
        val engine = TesbihPhysicsEngine()
        engine.configure(0, 1, 99)

        // Undo the imame pass: back to 99/99 in round 0 without daily delta.
        engine.updateDrag(-0.5f)
        engine.onDragEnd(0f)
        val flyingImame = engine.snapshot.inFlightBeads.single()
        assertEquals(100, flyingImame.beadNumber)
        assertTrue(engine.isImameBead(flyingImame.beadNumber))
        val undoPass = stepFor(engine, 1.5f)
            .single { it.kind == PhysicsEventKind.COUNT_CHANGED }
        assertEquals("undoing a non-counted imame pass must be delta 0", 0, undoPass.delta)
        assertEquals(99, undoPass.newCounter)
        assertEquals(0, undoPass.newCompletedRounds)
        assertEquals(99, engine.snapshot.counter)
        assertEquals(0, engine.snapshot.completedRounds)

        // Undo bead 99: 99 -> 98.
        engine.updateDrag(-0.5f)
        engine.onDragEnd(0f)
        val undoBead = engine.snapshot.inFlightBeads.single()
        assertEquals(99, undoBead.beadNumber)
        assertFalse(engine.isImameBead(undoBead.beadNumber))
        val undo99 = stepFor(engine, 1.5f)
            .single { it.kind == PhysicsEventKind.COUNT_CHANGED }
        assertEquals(-1, undo99.delta)
        assertEquals(98, undo99.newCounter)
        assertEquals(98, engine.snapshot.counter)
        assertEquals(0, engine.snapshot.completedRounds)

        // Forward again: 98 -> 99 stays visible and round 0.
        engine.triggerTapAdvance()
        assertEquals(99, engine.snapshot.inFlightBeads.single().beadNumber)
        val forward = stepFor(engine, 1.5f)
            .single { it.kind == PhysicsEventKind.COUNT_CHANGED }
        assertEquals(99, forward.newCounter)
        assertEquals(0, forward.newCompletedRounds)
        assertEquals(99, engine.snapshot.counter)
    }

    @Test
    fun mode100_milestonesAt33_66_99_andRoundCompleteAt100() {
        val engine = TesbihPhysicsEngine()
        engine.configure(0, 0, 100)
        assertTrue(engine.shouldShowDurakAfter(33))
        assertTrue(engine.shouldShowDurakAfter(66))
        assertTrue(engine.shouldShowDurakAfter(99))
        assertFalse(engine.shouldShowDurakAfter(0))
        assertFalse(engine.shouldShowDurakAfter(34))
        assertFalse(engine.shouldShowDurakAfter(100))

        for ((start, expected) in listOf(32 to 33, 65 to 66, 98 to 99)) {
            engine.configure(start, 0, 100)
            engine.triggerTapAdvance()
            assertEquals(
                "Durak bead flagged for $expected",
                true,
                engine.snapshot.inFlightBeads.single().hasDurakAfter
            )
            val count = stepFor(engine, 1.5f).single { it.kind == PhysicsEventKind.COUNT_CHANGED }
            assertEquals(expected, count.newCounter)
            assertTrue("Milestone at $expected", count.isMilestone)
            assertFalse("No round complete at $expected", count.isRoundComplete)
        }

        engine.configure(99, 0, 100)
        engine.triggerTapAdvance()
        val at100 = stepFor(engine, 1.5f).single { it.kind == PhysicsEventKind.COUNT_CHANGED }
        assertTrue(at100.isMilestone)
        assertTrue(at100.isRoundComplete)
        assertEquals(0, at100.newCounter)
        assertEquals(1, at100.newCompletedRounds)
        assertEquals(0, engine.snapshot.counter)
        assertEquals(1, engine.snapshot.completedRounds)
    }

    @Test
    fun serbestMode_neverMilestonesOrShowsDurak() {
        val engine = TesbihPhysicsEngine()
        engine.configure(32, 0, null)
        assertFalse(engine.shouldShowDurakAfter(33))
        engine.triggerTapAdvance()
        assertFalse(engine.snapshot.inFlightBeads.single().hasDurakAfter)

        val count = stepFor(engine, 1.5f).single { it.kind == PhysicsEventKind.COUNT_CHANGED }
        assertEquals(33, count.newCounter)
        assertFalse(count.isMilestone)
        assertFalse(count.isRoundComplete)
        assertEquals(33, engine.snapshot.counter)
    }

    @Test
    fun rapidThreePulls_allQueueAndCountPlusThreeWithoutLock() {
        val engine = TesbihPhysicsEngine()
        engine.configure(0, 0, 99)

        repeat(3) {
            engine.updateDrag(0.5f)
            assertTrue(engine.snapshot.isDragging)
            engine.onDragEnd(0f)
            // Each release frees the drag immediately so the next pull works.
            assertFalse(engine.snapshot.isDragging)
            assertEquals(0f, engine.snapshot.dragProgress, 1e-5f)
        }
        assertEquals(3, engine.snapshot.inFlightBeads.size)
        assertEquals(listOf(1, 2, 3), engine.snapshot.inFlightBeads.map { it.beadNumber })
        assertTrue(engine.snapshot.inFlightBeads.all { it.direction == 1 })

        val events = stepFor(engine, 4f)
        val counts = events.filter { it.kind == PhysicsEventKind.COUNT_CHANGED }
        assertEquals(3, counts.size)
        assertTrue(counts.all { it.delta == 1 })
        assertEquals(listOf(1, 2, 3), counts.map { it.newCounter })
        assertEquals(3, engine.snapshot.counter)
        assertTrue(engine.snapshot.inFlightBeads.isEmpty())
    }

    @Test
    fun rapidThreeTaps_allCountInOrder() {
        val engine = TesbihPhysicsEngine()
        engine.configure(0, 0, null)
        engine.triggerTapAdvance()
        engine.triggerTapAdvance()
        engine.triggerTapAdvance()
        assertEquals(3, engine.snapshot.inFlightBeads.size)

        val events = stepFor(engine, 4f)
        val counts = events.filter { it.kind == PhysicsEventKind.COUNT_CHANGED }
        assertEquals(3, counts.size)
        assertEquals(listOf(1, 2, 3), counts.map { it.newCounter })
        assertEquals(3, engine.snapshot.counter)
    }

    @Test
    fun collisionStartsRecoilIn2To6DpRange_andDecaysQuickly() {
        val engine = TesbihPhysicsEngine()
        engine.configure(0, 0, 99)
        engine.updateDrag(0.45f)
        engine.onDragEnd(0f)

        var collision: PhysicsEvent? = null
        var initialRecoil = 0f
        val dt = 0.004f
        var i = 0
        while (i < 600 && collision == null) {
            val events = engine.step(dt)
            val count = events.firstOrNull { it.kind == PhysicsEventKind.COUNT_CHANGED }
            if (count != null) {
                collision = count
                initialRecoil = engine.snapshot.lowerRecoilDp
            }
            i++
        }
        assertTrue("Collision should occur", collision != null)
        assertTrue(
            "Lower recoil $initialRecoil should be within the configured recoil range",
            initialRecoil in TesbihPhysicsEngine.MIN_RECOIL_DP..TesbihPhysicsEngine.MAX_RECOIL_DP
        )
        assertEquals(0f, engine.snapshot.upperRecoilDp, 1e-4f)

        // After 0.12s the wave has visibly decayed.
        val decayed = stepFor(engine, 0.12f, dt)
        assertTrue(decayed.none { it.kind == PhysicsEventKind.COUNT_CHANGED })
        val midRecoil = engine.snapshot.lowerRecoilDp
        assertTrue("Recoil should decay, was $initialRecoil then $midRecoil", kotlin.math.abs(midRecoil) < initialRecoil)
        assertTrue(midRecoil in -TesbihPhysicsEngine.MAX_RECOIL_DP..TesbihPhysicsEngine.MAX_RECOIL_DP)

        // Within one second it settles back to rest.
        stepFor(engine, 1.0f, dt)
        assertTrue(kotlin.math.abs(engine.snapshot.lowerRecoilDp) < 0.05f)
        assertEquals(0f, engine.snapshot.lowerRecoilDp, 0.05f)
    }

    @Test
    fun upwardCollisionStartsUpperRecoilInNegative2To6DpRange() {
        val engine = TesbihPhysicsEngine()
        engine.configure(5, 0, 99)
        engine.updateDrag(-0.45f)
        engine.onDragEnd(0f)

        var initialUpper = 0f
        var found = false
        val dt = 0.004f
        var i = 0
        while (i < 600 && !found) {
            val events = engine.step(dt)
            if (events.any { it.kind == PhysicsEventKind.COUNT_CHANGED }) {
                found = true
                initialUpper = engine.snapshot.upperRecoilDp
            }
            i++
        }
        assertTrue(found)
        assertTrue(
            "Upper recoil $initialUpper should be within the configured recoil range",
            initialUpper in -TesbihPhysicsEngine.MAX_RECOIL_DP..-TesbihPhysicsEngine.MIN_RECOIL_DP
        )
        assertEquals(0f, engine.snapshot.lowerRecoilDp, 1e-4f)

        stepFor(engine, 1.0f, dt)
        assertEquals(0f, engine.snapshot.upperRecoilDp, 0.05f)
    }

    @Test
    fun stepClampsDeltaTimeAndHandlesZero() {
        val engine = TesbihPhysicsEngine()
        engine.configure(0, 0, 99)
        engine.triggerTapAdvance()
        val immediate = engine.step(0f)
        assertTrue(immediate.isEmpty())
        val events = stepFor(engine, 2f)
        assertTrue(events.any { it.kind == PhysicsEventKind.COUNT_CHANGED })
        assertEquals(1, engine.snapshot.counter)

        // Huge dt is clamped to MAX_DT_SEC and must not crash or skip events.
        engine.configure(0, 0, 99)
        engine.triggerTapAdvance()
        var counted = false
        repeat(120) {
            if (engine.step(100f).any { it.kind == PhysicsEventKind.COUNT_CHANGED }) counted = true
        }
        assertTrue(counted)
        assertEquals(1, engine.snapshot.counter)
    }

    @Test
    fun releaseFrom55Percent_startsAtHeldProgressWithoutRewinding() {
        val engine = TesbihPhysicsEngine()
        engine.configure(5, 0, 99)
        engine.updateDrag(0.55f)
        engine.onDragEnd(0f)

        val flying = engine.snapshot.inFlightBeads.single()
        val expectedGapProgress = TesbihPhysicsEngine.dragToGapProgress(0.55f)
        assertTrue(
            "Bead released at 55% finger travel must keep its free-gap progress, was ${flying.progress}",
            flying.progress >= expectedGapProgress - 1e-4f
        )
        assertEquals(expectedGapProgress, flying.progress, 1e-4f)
        assertEquals(expectedGapProgress, flying.startProgress, 1e-4f)

        // After a small step it must still be moving forward, never rewind.
        val before = flying.progress
        engine.step(1f / 120f)
        val after = engine.snapshot.inFlightBeads.singleOrNull()
        if (after != null) {
            assertTrue("Bead must not rewind: before=$before after=${after.progress}", after.progress >= before)
            assertEquals(expectedGapProgress, after.startProgress, 1e-4f)
        }
    }

    @Test
    fun inFlightBeadAcceleratesAndFastReleaseHasHigherImpactThanSlow() {
        val dt = 0.004f

        val slow = TesbihPhysicsEngine()
        slow.configure(0, 0, 99)
        // 0.4 finger fraction is above the count threshold and leaves enough
        // of the free gap (1.4D) to observe acceleration before the collision
        // now happens at contact.
        slow.updateDrag(0.4f)
        slow.onDragEnd(0f)
        val initialSpeed = slow.snapshot.inFlightBeads.single().velocity

        var peakSpeed = initialSpeed
        var slowImpact = -1f
        var slowElapsed = 0f
        var i = 0
        while (i < 300 && slowImpact < 0f) {
            val events = slow.step(dt)
            slowElapsed += dt
            slow.snapshot.inFlightBeads.firstOrNull()?.let { bead ->
                if (bead.velocity > peakSpeed) peakSpeed = bead.velocity
            }
            val count = events.firstOrNull { it.kind == PhysicsEventKind.COUNT_CHANGED }
            if (count != null) slowImpact = count.impactSpeedNormalized
            i++
        }
        assertTrue("Slow release should collide", slowImpact >= 0f)
        assertTrue(
            "In-flight speed should accelerate from $initialSpeed, peak=$peakSpeed",
            peakSpeed > initialSpeed + 0.5f
        )
        assertTrue(
            "Flight should stay crisp (~85-160ms), took $slowElapsed s",
            slowElapsed in 0.04f..0.24f
        )

        val fast = TesbihPhysicsEngine()
        fast.configure(0, 0, 99)
        fast.updateDrag(0.4f)
        fast.onDragEnd(9f)
        var fastImpact = -1f
        i = 0
        while (i < 300 && fastImpact < 0f) {
            val count = fast.step(dt).firstOrNull { it.kind == PhysicsEventKind.COUNT_CHANGED }
            if (count != null) fastImpact = count.impactSpeedNormalized
            i++
        }
        assertTrue("Fast release should collide", fastImpact >= 0f)
        assertTrue(
            "Fast release impact $fastImpact should exceed slow release impact $slowImpact",
            fastImpact > slowImpact
        )
    }

    @Test
    fun mode33_undoAfterOpeningNewRoundRestoresStopped33() {
        val engine = TesbihPhysicsEngine()
        engine.configure(33, 0, 33)

        engine.triggerTapAdvance()
        val opener = stepFor(engine, 1.5f).single { it.kind == PhysicsEventKind.COUNT_CHANGED }
        assertTrue(opener.isRoundComplete)
        assertEquals(1, opener.newCounter)
        assertEquals(1, opener.newCompletedRounds)
        assertEquals(1, engine.snapshot.counter)
        assertEquals(1, engine.snapshot.completedRounds)

        engine.updateDrag(-0.5f)
        engine.onDragEnd(0f)
        val undo = stepFor(engine, 1.5f).single { it.kind == PhysicsEventKind.COUNT_CHANGED }
        assertEquals(-1, undo.delta)
        assertEquals(33, undo.newCounter)
        assertEquals(0, undo.newCompletedRounds)
        assertEquals(33, engine.snapshot.counter)
        assertEquals(0, engine.snapshot.completedRounds)
    }

    @Test
    fun mode100_overlappingImameAndUndoDoesNotCompleteRoundEarly() {
        val engine = TesbihPhysicsEngine()
        engine.configure(99, 0, 100)
        engine.triggerTapAdvance()
        engine.updateDrag(-0.5f)
        engine.onDragEnd(0f)

        val events = stepFor(engine, 1.5f)
        val counts = events.filter { it.kind == PhysicsEventKind.COUNT_CHANGED }
        assertTrue("no premature round completion", counts.none { it.isRoundComplete })
        assertEquals(0, engine.snapshot.completedRounds)
        assertTrue(engine.snapshot.counter in 98..99)
        assertTrue(
            "rejected forward imame is flagged for launch-tag cleanup",
            events.any {
                it.kind == PhysicsEventKind.SNAPPED_BACK && it.isEliminatedForwardLaunch
            }
        )
    }

    @Test
    fun mode99_outOfSequenceImameSnappedBackFlagsEliminatedForwardLaunch() {
        val engine = TesbihPhysicsEngine()
        engine.configure(99, 0, 99)
        engine.triggerTapAdvance()
        engine.updateDrag(-0.5f)
        engine.onDragEnd(0f)

        val events = stepFor(engine, 1.5f)
        assertEquals(0, engine.snapshot.completedRounds)
        assertEquals(98, engine.snapshot.counter)
        val snapped = events.single { it.kind == PhysicsEventKind.SNAPPED_BACK }
        assertTrue(snapped.isEliminatedForwardLaunch)
    }

    @Test
    fun serbestMode_counterSaturatesAtIntMaxWithoutWrapping() {
        val engine = TesbihPhysicsEngine()
        engine.configure(Int.MAX_VALUE, 0, null)
        engine.triggerTapAdvance()
        val event = stepFor(engine, 1.5f).single { it.kind == PhysicsEventKind.COUNT_CHANGED }
        assertEquals(1, event.delta)
        assertEquals(Int.MAX_VALUE, event.newCounter)
        assertEquals(Int.MAX_VALUE, engine.snapshot.counter)
    }
}
