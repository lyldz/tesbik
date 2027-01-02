package com.lyldz.tesbik.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class TesbihZikirSelectionTransitionTest {

    private val estagfirullah = TesbihPresets.PRESETS.first { it.id == "estagfirullah" }
    private val subhanallah = TesbihPresets.PRESETS.first { it.id == "subhanallah" }
    private val salavat = TesbihPresets.PRESETS.first { it.id == "salavat" }
    private val lailaheillallah = TesbihPresets.PRESETS.first { it.id == "lailaheillallah" }

    private val custom50 = ZikirItem(
        id = "custom_50",
        name = "Özel 50",
        arabic = "",
        defaultTarget = 50,
        isCustom = true
    )
    private val custom50Clone = custom50.copy(id = "custom_50_other")
    private val custom313 = ZikirItem(
        id = "custom_313",
        name = "Özel 313",
        arabic = "",
        defaultTarget = 313,
        isCustom = true
    )
    private val customFree = ZikirItem(
        id = "custom_free",
        name = "Serbest Zikir",
        arabic = "",
        defaultTarget = null,
        isCustom = true
    )
    private val customFreeOther = customFree.copy(id = "custom_free_other")

    private data class ProgressSnapshot(
        val activeZikir: ZikirItem,
        val seriesMode: SeriesMode,
        val target: Int?,
        val counter: Int,
        val completedRounds: Int
    )

    /**
     * Mirrors the state update in TesbihViewModel.selectZikir: a null plan is
     * an early return that leaves the active zikir, mode, target and progress
     * untouched.
     */
    private fun applySelection(
        current: ProgressSnapshot,
        newZikir: ZikirItem,
        customSeriesTarget: Int? = null
    ): ProgressSnapshot {
        val transition = planZikirSelectionTransition(
            currentZikir = current.activeZikir,
            currentMode = current.seriesMode,
            currentTarget = current.target,
            newZikir = newZikir,
            customSeriesTarget = customSeriesTarget
        ) ?: return current
        return current.copy(
            activeZikir = newZikir,
            seriesMode = transition.mode,
            target = transition.target,
            counter = 0,
            completedRounds = 0
        )
    }

    @Test
    fun sameZikirSameModeAndTargetIsNoOpPreservingProgress() {
        assertNull(
            planZikirSelectionTransition(
                currentZikir = estagfirullah,
                currentMode = SeriesMode.M99,
                currentTarget = 99,
                newZikir = estagfirullah
            )
        )
        assertNull(
            planZikirSelectionTransition(
                currentZikir = subhanallah,
                currentMode = SeriesMode.M33,
                currentTarget = 33,
                newZikir = subhanallah
            )
        )
        assertNull(
            planZikirSelectionTransition(
                currentZikir = lailaheillallah,
                currentMode = SeriesMode.M100,
                currentTarget = 100,
                newZikir = lailaheillallah
            )
        )
        // Equality is by zikir id, not object identity.
        assertNull(
            planZikirSelectionTransition(
                currentZikir = estagfirullah,
                currentMode = SeriesMode.M99,
                currentTarget = 99,
                newZikir = estagfirullah.copy()
            )
        )

        val before = ProgressSnapshot(
            activeZikir = estagfirullah,
            seriesMode = SeriesMode.M99,
            target = 99,
            counter = 10,
            completedRounds = 3
        )
        val after = applySelection(before, estagfirullah)
        assertEquals(before, after)
        assertEquals(10, after.counter)
        assertEquals(3, after.completedRounds)
    }

    @Test
    fun preloadScenarioSameZikirIsNoOp() {
        // Preload: active_zikir_id=estagfirullah, counter=10,
        // series_mode=M99, active_target=99; tapping the selected row is no-op.
        val before = ProgressSnapshot(
            activeZikir = estagfirullah,
            seriesMode = SeriesMode.M99,
            target = 99,
            counter = 10,
            completedRounds = 0
        )
        assertNull(
            planZikirSelectionTransition(
                currentZikir = estagfirullah,
                currentMode = SeriesMode.M99,
                currentTarget = 99,
                newZikir = estagfirullah
            )
        )
        val after = applySelection(before, estagfirullah)
        assertEquals(10, after.counter)
        assertEquals(0, after.completedRounds)
        assertEquals(estagfirullah, after.activeZikir)
        assertEquals(SeriesMode.M99, after.seriesMode)
        assertEquals(99, after.target)
    }

    @Test
    fun sameZikirWithDifferentModeOrTargetTransitions() {
        // User switched the preset zikir to M33/33, then re-selected the same
        // zikir whose defaultTarget is 99: mode and target differ, so it
        // transitions back to M99/99 and resets progress.
        val transition = planZikirSelectionTransition(
            currentZikir = estagfirullah,
            currentMode = SeriesMode.M33,
            currentTarget = 33,
            newZikir = estagfirullah
        )
        assertNotNull(transition)
        assertEquals(SeriesMode.M99, transition!!.mode)
        assertEquals(99, transition.target)

        // Same mode but a different legacy active target also transitions.
        val targetOnly = planZikirSelectionTransition(
            currentZikir = estagfirullah,
            currentMode = SeriesMode.M99,
            currentTarget = 33,
            newZikir = estagfirullah
        )
        assertNotNull(targetOnly)
        assertEquals(SeriesMode.M99, targetOnly!!.mode)
        assertEquals(99, targetOnly.target)

        // Resetting a custom zikir after a manual mode switch resolves its
        // SERBEST default target again.
        val customTransition = planZikirSelectionTransition(
            currentZikir = custom50,
            currentMode = SeriesMode.M99,
            currentTarget = 99,
            newZikir = custom50
        )
        assertNotNull(customTransition)
        assertEquals(SeriesMode.SERBEST, customTransition!!.mode)
        assertEquals(50, customTransition.target)

        val customTargetOnly = planZikirSelectionTransition(
            currentZikir = custom50,
            currentMode = SeriesMode.SERBEST,
            currentTarget = 99,
            newZikir = custom50
        )
        assertNotNull(customTargetOnly)
        assertEquals(SeriesMode.SERBEST, customTargetOnly!!.mode)
        assertEquals(50, customTargetOnly.target)
    }

    @Test
    fun differentZikirAlwaysTransitionsEvenWhenModeAndTargetMatch() {
        // estagfirullah and salavat both resolve to M99/99, but switching
        // zikir must still reset the round.
        val transition = planZikirSelectionTransition(
            currentZikir = estagfirullah,
            currentMode = SeriesMode.M99,
            currentTarget = 99,
            newZikir = salavat
        )
        assertNotNull(transition)
        assertEquals(SeriesMode.M99, transition!!.mode)
        assertEquals(99, transition.target)

        val before = ProgressSnapshot(
            activeZikir = estagfirullah,
            seriesMode = SeriesMode.M99,
            target = 99,
            counter = 10,
            completedRounds = 2
        )
        val after = applySelection(before, salavat)
        assertEquals(salavat, after.activeZikir)
        assertEquals(SeriesMode.M99, after.seriesMode)
        assertEquals(99, after.target)
        assertEquals(0, after.counter)
        assertEquals(0, after.completedRounds)

        val to33 = planZikirSelectionTransition(
            currentZikir = estagfirullah,
            currentMode = SeriesMode.M99,
            currentTarget = 99,
            newZikir = subhanallah
        )
        assertNotNull(to33)
        assertEquals(SeriesMode.M33, to33!!.mode)
        assertEquals(33, to33.target)

        val to100 = planZikirSelectionTransition(
            currentZikir = estagfirullah,
            currentMode = SeriesMode.M99,
            currentTarget = 99,
            newZikir = lailaheillallah
        )
        assertNotNull(to100)
        assertEquals(SeriesMode.M100, to100!!.mode)
        assertEquals(100, to100.target)

        // Two distinct custom zikirs with the same default target still
        // transition because their ids differ.
        val betweenCustoms = planZikirSelectionTransition(
            currentZikir = custom50,
            currentMode = SeriesMode.SERBEST,
            currentTarget = 50,
            newZikir = custom50Clone
        )
        assertNotNull(betweenCustoms)
        assertEquals(SeriesMode.SERBEST, betweenCustoms!!.mode)
        assertEquals(50, betweenCustoms.target)
    }

    @Test
    fun customZikirWithoutDefaultTargetUsesSerbestAndNullTarget() {
        assertNull(
            planZikirSelectionTransition(
                currentZikir = customFree,
                currentMode = SeriesMode.SERBEST,
                currentTarget = null,
                newZikir = customFree
            )
        )
        // Different custom id with the same null target still resets.
        val other = planZikirSelectionTransition(
            currentZikir = customFree,
            currentMode = SeriesMode.SERBEST,
            currentTarget = null,
            newZikir = customFreeOther
        )
        assertNotNull(other)
        assertEquals(SeriesMode.SERBEST, other!!.mode)
        assertNull(other.target)

        // Same custom id after a fixed mode switches back to SERBEST/null.
        val fromFixed = planZikirSelectionTransition(
            currentZikir = customFree,
            currentMode = SeriesMode.M99,
            currentTarget = 99,
            newZikir = customFree
        )
        assertNotNull(fromFixed)
        assertEquals(SeriesMode.SERBEST, fromFixed!!.mode)
        assertNull(fromFixed.target)

        // Preset selected after the custom free zikir transitions to the
        // preset's own mode/target.
        val toPreset = planZikirSelectionTransition(
            currentZikir = customFree,
            currentMode = SeriesMode.SERBEST,
            currentTarget = null,
            newZikir = estagfirullah
        )
        assertNotNull(toPreset)
        assertEquals(SeriesMode.M99, toPreset!!.mode)
        assertEquals(99, toPreset.target)
    }

    @Test
    fun customZikirWithPositiveDefaultTargetUsesSerbestAndKeepsTarget() {
        assertNull(
            planZikirSelectionTransition(
                currentZikir = custom50,
                currentMode = SeriesMode.SERBEST,
                currentTarget = 50,
                newZikir = custom50
            )
        )
        assertNull(
            planZikirSelectionTransition(
                currentZikir = custom313,
                currentMode = SeriesMode.SERBEST,
                currentTarget = 313,
                newZikir = custom313
            )
        )

        val firstSelection = planZikirSelectionTransition(
            currentZikir = estagfirullah,
            currentMode = SeriesMode.M99,
            currentTarget = 99,
            newZikir = custom313
        )
        assertNotNull(firstSelection)
        assertEquals(SeriesMode.SERBEST, firstSelection!!.mode)
        assertEquals(313, firstSelection.target)

        val differentCustom = planZikirSelectionTransition(
            currentZikir = custom50,
            currentMode = SeriesMode.SERBEST,
            currentTarget = 50,
            newZikir = custom313
        )
        assertNotNull(differentCustom)
        assertEquals(SeriesMode.SERBEST, differentCustom!!.mode)
        assertEquals(313, differentCustom.target)

        // A stored OZEL custom target must not override a custom zikir's
        // SERBEST default target.
        val withStoredOzelTarget = planZikirSelectionTransition(
            currentZikir = estagfirullah,
            currentMode = SeriesMode.OZEL,
            currentTarget = 313,
            newZikir = custom50,
            customSeriesTarget = 313
        )
        assertNotNull(withStoredOzelTarget)
        assertEquals(SeriesMode.SERBEST, withStoredOzelTarget!!.mode)
        assertEquals(50, withStoredOzelTarget.target)
    }

    @Test
    fun tesbihatOzelAndSerbestTransitionsMatchResolveSeriesModeTarget() {
        // TESBIHAT targets 99 like M99, but re-selecting the same zikir derives
        // M99 from its default target, so the mode differs and transitions.
        val fromTesbihat = planZikirSelectionTransition(
            currentZikir = estagfirullah,
            currentMode = SeriesMode.TESBIHAT,
            currentTarget = 99,
            newZikir = estagfirullah
        )
        assertNotNull(fromTesbihat)
        assertEquals(SeriesMode.M99, fromTesbihat!!.mode)
        assertEquals(99, fromTesbihat.target)

        // OZEL with the same target as a custom zikir still switches to
        // SERBEST because selection always derives the automatic mode.
        val fromOzelSameTarget = planZikirSelectionTransition(
            currentZikir = custom50,
            currentMode = SeriesMode.OZEL,
            currentTarget = 50,
            newZikir = custom50,
            customSeriesTarget = 50
        )
        assertNotNull(fromOzelSameTarget)
        assertEquals(SeriesMode.SERBEST, fromOzelSameTarget!!.mode)
        assertEquals(50, fromOzelSameTarget.target)

        val fromOzelPreset = planZikirSelectionTransition(
            currentZikir = estagfirullah,
            currentMode = SeriesMode.OZEL,
            currentTarget = 313,
            newZikir = estagfirullah,
            customSeriesTarget = 313
        )
        assertNotNull(fromOzelPreset)
        assertEquals(SeriesMode.M99, fromOzelPreset!!.mode)
        assertEquals(99, fromOzelPreset.target)

        // A legacy preset loaded as SERBEST/null resets to its preset mode.
        val fromLegacySerbest = planZikirSelectionTransition(
            currentZikir = subhanallah,
            currentMode = SeriesMode.SERBEST,
            currentTarget = null,
            newZikir = subhanallah
        )
        assertNotNull(fromLegacySerbest)
        assertEquals(SeriesMode.M33, fromLegacySerbest!!.mode)
        assertEquals(33, fromLegacySerbest.target)

        // Guard: every transition target agrees with resolveSeriesModeTarget.
        val selections = listOf(
            estagfirullah to SeriesMode.TESBIHAT,
            custom50 to SeriesMode.OZEL,
            custom313 to SeriesMode.SERBEST,
            customFree to SeriesMode.SERBEST
        )
        selections.forEach { (zikir, currentMode) ->
            val transition = planZikirSelectionTransition(
                currentZikir = zikir,
                currentMode = currentMode,
                currentTarget = -1,
                newZikir = zikir,
                customSeriesTarget = 313
            )
            assertNotNull(transition)
            assertEquals(seriesModeForTarget(zikir.defaultTarget), transition!!.mode)
            assertEquals(
                resolveSeriesModeTarget(zikir, transition.mode, 313),
                transition.target
            )
        }
    }
}
