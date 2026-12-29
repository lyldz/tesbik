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
        assertEquals(1, flying.direction)
        assertEquals(0.45f, flying.progress, 1e-5f)
        assertEquals(0.45f, flying.startProgress, 1e-5f)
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
    fun mode33_at32to33_completesRoundAndResetsCounter() {
        val engine = TesbihPhysicsEngine()
        engine.configure(32, 0, 33)
        engine.triggerTapAdvance()
        assertTrue(engine.snapshot.inFlightBeads.single().hasDurakAfter)
        assertEquals(33, engine.snapshot.inFlightBeads.single().beadNumber)

        val events = stepFor(engine, 1.5f)
        val count = events.single { it.kind == PhysicsEventKind.COUNT_CHANGED }
        assertEquals(1, count.delta)
        assertTrue(count.isMilestone)
        assertTrue(count.isRoundComplete)
        assertEquals(0, count.newCounter)
        assertEquals(1, count.newCompletedRounds)
        assertEquals(0, engine.snapshot.counter)
        assertEquals(1, engine.snapshot.completedRounds)
    }

    @Test
    fun mode99_milestonesAt33And66_roundCompleteAt99() {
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
        val at99 = stepFor(engine, 1.5f).single { it.kind == PhysicsEventKind.COUNT_CHANGED }
        assertTrue(at99.isMilestone)
        assertTrue(at99.isRoundComplete)
        assertEquals(0, at99.newCounter)
        assertEquals(1, at99.newCompletedRounds)
        assertEquals(0, engine.snapshot.counter)
        assertEquals(1, engine.snapshot.completedRounds)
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
        assertTrue(
            "Bead released at 55% must start at held progress, was ${flying.progress}",
            flying.progress >= 0.54f
        )
        assertEquals(0.55f, flying.progress, 1e-4f)
        assertEquals(0.55f, flying.startProgress, 1e-4f)

        // After a small step it must still be moving forward, never rewind.
        val before = flying.progress
        engine.step(1f / 120f)
        val after = engine.snapshot.inFlightBeads.singleOrNull()
        if (after != null) {
            assertTrue("Bead must not rewind: before=$before after=${after.progress}", after.progress >= before)
            assertEquals(0.55f, after.startProgress, 1e-4f)
        }
    }

    @Test
    fun inFlightBeadAcceleratesAndFastReleaseHasHigherImpactThanSlow() {
        val dt = 0.004f

        val slow = TesbihPhysicsEngine()
        slow.configure(0, 0, 99)
        slow.updateDrag(0.5f)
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
        fast.updateDrag(0.5f)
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
}
