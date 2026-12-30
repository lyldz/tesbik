package com.lyldz.tesbik.domain

import com.lyldz.tesbik.data.SeriesMode
import com.lyldz.tesbik.data.TesbihPresets
import com.lyldz.tesbik.physics.PhysicsEventKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TesbihatPhasesTest {

    @Test
    fun phaseIndexLocalCountAndStatusLabelMatchAcceptanceExamples() {
        val cases = listOf(
            Triple(0, 0, "1/3 • 0/33"),
            Triple(12, 0, "1/3 • 12/33"),
            Triple(32, 0, "1/3 • 32/33"),
            Triple(33, 1, "2/3 • 0/33"),
            Triple(34, 1, "2/3 • 1/33"),
            Triple(65, 1, "2/3 • 32/33"),
            Triple(66, 2, "3/3 • 0/33"),
            Triple(67, 2, "3/3 • 1/33"),
            Triple(99, 2, "3/3 • 33/33")
        )
        for ((counter, expectedPhase, expectedLabel) in cases) {
            assertEquals("phase index at $counter", expectedPhase, TesbihatPhases.phaseIndex(counter))
            assertEquals("status label at $counter", expectedLabel, TesbihatPhases.statusLabel(counter))
        }
    }

    @Test
    fun phaseLocalCountCoversZeroToThirtyThreeInsideEachPhase() {
        assertEquals(0, TesbihatPhases.phaseLocalCount(0))
        assertEquals(32, TesbihatPhases.phaseLocalCount(32))
        assertEquals(0, TesbihatPhases.phaseLocalCount(33))
        assertEquals(1, TesbihatPhases.phaseLocalCount(34))
        assertEquals(32, TesbihatPhases.phaseLocalCount(65))
        assertEquals(0, TesbihatPhases.phaseLocalCount(66))
        assertEquals(1, TesbihatPhases.phaseLocalCount(67))
        assertEquals(33, TesbihatPhases.phaseLocalCount(99))
        assertEquals(0, TesbihatPhases.phaseLocalCount(-5))
        assertEquals(33, TesbihatPhases.phaseLocalCount(150))
    }

    @Test
    fun phaseZikirsComeFromExistingPresetRecords() {
        val subhanallah = TesbihPresets.PRESETS.first { it.id == "subhanallah" }
        val elhamdulillah = TesbihPresets.PRESETS.first { it.id == "elhamdulillah" }
        val allahuekber = TesbihPresets.PRESETS.first { it.id == "allahuekber" }

        assertEquals(subhanallah, TesbihatPhases.zikirForCounter(0))
        assertEquals(subhanallah, TesbihatPhases.zikirForCounter(12))
        assertEquals(subhanallah, TesbihatPhases.zikirForCounter(32))
        assertEquals(elhamdulillah, TesbihatPhases.zikirForCounter(33))
        assertEquals(elhamdulillah, TesbihatPhases.zikirForCounter(34))
        assertEquals(elhamdulillah, TesbihatPhases.zikirForCounter(65))
        assertEquals(allahuekber, TesbihatPhases.zikirForCounter(66))
        assertEquals(allahuekber, TesbihatPhases.zikirForCounter(67))
        assertEquals(allahuekber, TesbihatPhases.zikirForCounter(99))
        assertEquals(allahuekber, TesbihatPhases.zikirForCounter(120))
        assertEquals("Sübhanallah", TesbihatPhases.phaseForCounter(0).zikir.name)
        assertEquals("Elhamdülillah", TesbihatPhases.phaseForCounter(33).zikir.name)
        assertEquals("Allahu Ekber", TesbihatPhases.phaseForCounter(66).zikir.name)
    }

    @Test
    fun undoAndImameReturnToTheCorrectDerivedPhase() {
        // Undo 34 -> 33: still phase 2/3, local count resets to 0.
        assertEquals(1, TesbihatPhases.phaseIndex(34))
        assertEquals(1, TesbihatPhases.phaseIndex(33))
        assertEquals("2/3 • 1/33", TesbihatPhases.statusLabel(34))
        assertEquals("2/3 • 0/33", TesbihatPhases.statusLabel(33))
        assertEquals("Elhamdülillah", TesbihatPhases.zikirForCounter(33).name)

        // Undo 67 -> 66: phase 3/3 local count resets to 0.
        assertEquals(2, TesbihatPhases.phaseIndex(67))
        assertEquals(2, TesbihatPhases.phaseIndex(66))
        assertEquals("3/3 • 1/33", TesbihatPhases.statusLabel(67))
        assertEquals("3/3 • 0/33", TesbihatPhases.statusLabel(66))
        assertEquals("Allahu Ekber", TesbihatPhases.zikirForCounter(66).name)

        // Undo across a phase boundary rolls back to the previous phase.
        assertEquals(1, TesbihatPhases.phaseIndex(33))
        assertEquals(0, TesbihatPhases.phaseIndex(32))
        assertEquals("1/3 • 32/33", TesbihatPhases.statusLabel(32))
        assertEquals("Sübhanallah", TesbihatPhases.zikirForCounter(32).name)

        // Imame resets counter to 0 -> first phase again.
        assertEquals(0, TesbihatPhases.phaseIndex(0))
        assertEquals("1/3 • 0/33", TesbihatPhases.statusLabel(0))
        assertEquals("Sübhanallah", TesbihatPhases.zikirForCounter(0).name)
    }

    @Test
    fun phaseTransitionTriggersOnlyOnForward32To33And65To66() {
        assertTrue(
            TesbihatPhases.shouldTriggerPhaseTransition(
                seriesMode = SeriesMode.TESBIHAT,
                kind = PhysicsEventKind.COUNT_CHANGED,
                delta = 1,
                previousCounter = 32,
                newCounter = 33
            )
        )
        assertTrue(
            TesbihatPhases.shouldTriggerPhaseTransition(
                seriesMode = SeriesMode.TESBIHAT,
                kind = PhysicsEventKind.COUNT_CHANGED,
                delta = 1,
                previousCounter = 65,
                newCounter = 66
            )
        )

        // Other forward beads inside a phase do not trigger.
        assertFalse(
            TesbihatPhases.shouldTriggerPhaseTransition(
                SeriesMode.TESBIHAT,
                PhysicsEventKind.COUNT_CHANGED,
                delta = 1,
                previousCounter = 33,
                newCounter = 34
            )
        )
        assertFalse(
            TesbihatPhases.shouldTriggerPhaseTransition(
                SeriesMode.TESBIHAT,
                PhysicsEventKind.COUNT_CHANGED,
                delta = 1,
                previousCounter = 0,
                newCounter = 1
            )
        )

        // Undo never triggers.
        assertFalse(
            TesbihatPhases.shouldTriggerPhaseTransition(
                SeriesMode.TESBIHAT,
                PhysicsEventKind.COUNT_CHANGED,
                delta = -1,
                previousCounter = 34,
                newCounter = 33
            )
        )
        assertFalse(
            TesbihatPhases.shouldTriggerPhaseTransition(
                SeriesMode.TESBIHAT,
                PhysicsEventKind.COUNT_CHANGED,
                delta = -1,
                previousCounter = 33,
                newCounter = 32
            )
        )

        // Imame pass (delta 0, counter 99 -> 0) and round completion (delta 1
        // in 100 mode) never trigger the phase double tap.
        assertFalse(
            TesbihatPhases.shouldTriggerPhaseTransition(
                SeriesMode.TESBIHAT,
                PhysicsEventKind.COUNT_CHANGED,
                delta = 0,
                previousCounter = 98,
                newCounter = 0
            )
        )
        assertFalse(
            TesbihatPhases.shouldTriggerPhaseTransition(
                SeriesMode.TESBIHAT,
                PhysicsEventKind.COUNT_CHANGED,
                delta = 1,
                previousCounter = 65,
                newCounter = 0
            )
        )

        // Mode change / other series modes never trigger.
        assertFalse(
            TesbihatPhases.shouldTriggerPhaseTransition(
                SeriesMode.M99,
                PhysicsEventKind.COUNT_CHANGED,
                delta = 1,
                previousCounter = 32,
                newCounter = 33
            )
        )
        assertFalse(
            TesbihatPhases.shouldTriggerPhaseTransition(
                SeriesMode.OZEL,
                PhysicsEventKind.COUNT_CHANGED,
                delta = 1,
                previousCounter = 32,
                newCounter = 33
            )
        )
        assertFalse(
            TesbihatPhases.shouldTriggerPhaseTransition(
                SeriesMode.TESBIHAT,
                PhysicsEventKind.DURAK_LANDED,
                delta = 1,
                previousCounter = 32,
                newCounter = 33
            )
        )
        assertFalse(
            TesbihatPhases.shouldTriggerPhaseTransition(
                SeriesMode.TESBIHAT,
                PhysicsEventKind.SNAPPED_BACK,
                delta = 1,
                previousCounter = 32,
                newCounter = 33
            )
        )
    }
}
