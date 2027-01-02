package com.lyldz.tesbik.data

import com.lyldz.tesbik.domain.TesbihRoundModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TesbihCustomSeriesTargetTest {

    private val preset = TesbihPresets.PRESETS.first()
    private val custom50 = ZikirItem(
        id = "custom_50",
        name = "Özel 50",
        arabic = "",
        defaultTarget = 50,
        isCustom = true
    )

    @Test
    fun customTargetValidationAcceptsOneThroughOneHundredThousandOnly() {
        for (valid in listOf(1, 129, 313, 500, 1000, 10000)) {
            assertTrue("$valid must be valid", isValidCustomSeriesTarget(valid))
            assertEquals(valid, parseCustomSeriesTarget(valid.toString()))
            assertEquals(valid, validateCustomSeriesTarget(valid.toString()))
        }
        for (invalid in listOf(0, -5, 10001, Int.MIN_VALUE, Int.MAX_VALUE)) {
            assertFalse("$invalid must be invalid", isValidCustomSeriesTarget(invalid))
            assertNull(parseCustomSeriesTarget(invalid.toString()))
        }
        for (invalidRaw in listOf("", " ", "0", "-5", "10001", "12a", "abc", "12.5", "+5")) {
            assertNull("raw='$invalidRaw' must be rejected", parseCustomSeriesTarget(invalidRaw))
        }
        assertFalse(isValidCustomSeriesTarget(null))
    }

    @Test
    fun persistentCustomTargetMappingUsesZeroForNone() {
        assertEquals(0, customSeriesTargetPreferenceValue(null))
        assertEquals(0, customSeriesTargetPreferenceValue(0))
        assertEquals(0, customSeriesTargetPreferenceValue(10001))
        assertEquals(313, customSeriesTargetPreferenceValue(313))
        assertNull(parseCustomSeriesTargetPreference(0))
        assertNull(parseCustomSeriesTargetPreference(null))
        assertNull(parseCustomSeriesTargetPreference(10001))
        assertEquals(313, parseCustomSeriesTargetPreference(313))
    }

    @Test
    fun seriesLabelsShowCustomTargetOnlyForOzel() {
        assertEquals("33", seriesModeLabel(SeriesMode.M33, 313))
        assertEquals("99", seriesModeLabel(SeriesMode.M99, 313))
        assertEquals("100", seriesModeLabel(SeriesMode.M100, 313))
        assertEquals("Serbest", seriesModeLabel(SeriesMode.SERBEST, 313))
        assertEquals("Tesbihat", seriesModeLabel(SeriesMode.TESBIHAT, 313))
        assertEquals("Özel (313)", seriesModeLabel(SeriesMode.OZEL, 313))
        assertEquals("Özel (10000)", seriesModeLabel(SeriesMode.OZEL, 10000))
        assertEquals("Özel", seriesModeLabel(SeriesMode.OZEL, null))
        assertEquals("Özel", seriesModeLabel(SeriesMode.OZEL, 0))
        assertEquals("Özel", seriesModeLabel(SeriesMode.OZEL, 10001))
    }

    @Test
    fun resolvedActiveTargetForTesbihatAndOzelIgnoresConflictingActiveTarget() {
        val base = TesbihUiState(
            activeZikir = custom50,
            zikirs = TesbihPresets.PRESETS + custom50
        )
        val tesbihat = base.copy(
            seriesMode = SeriesMode.TESBIHAT,
            customSeriesTarget = 313
        )
        assertEquals(99, TesbihPreferences.resolveActiveTarget(tesbihat))

        val ozel = base.copy(
            seriesMode = SeriesMode.OZEL,
            customSeriesTarget = 313
        )
        assertEquals(313, TesbihPreferences.resolveActiveTarget(ozel))

        val ozelInvalid = ozel.copy(customSeriesTarget = 10001)
        assertNull(TesbihPreferences.resolveActiveTarget(ozelInvalid))

        // Original four modes keep their old resolution behavior.
        assertEquals(33, TesbihPreferences.resolveActiveTarget(base.copy(seriesMode = SeriesMode.M33)))
        assertEquals(99, TesbihPreferences.resolveActiveTarget(base.copy(seriesMode = SeriesMode.M99)))
        assertEquals(100, TesbihPreferences.resolveActiveTarget(base.copy(seriesMode = SeriesMode.M100)))
        assertEquals(
            50,
            TesbihPreferences.resolveActiveTarget(base.copy(seriesMode = SeriesMode.SERBEST))
        )
        assertEquals(
            null,
            TesbihPreferences.resolveActiveTarget(
                base.copy(activeZikir = preset, seriesMode = SeriesMode.SERBEST)
            )
        )
    }

    @Test
    fun invalidStoredOzelIsRepairedToM99WithResetProgress() {
        for (invalidCustom in listOf<Int?>(null, 0, 10001)) {
            val stored = TesbihStoredState(
                activeZikirId = preset.id,
                counter = 50,
                completedRounds = 3,
                seriesMode = SeriesMode.OZEL,
                customSeriesTarget = invalidCustom,
                activeTarget = 313,
                hasActiveTarget = true
            )
            val resolved = resolveStoredSeriesState(stored, preset)
            assertEquals(SeriesMode.M99, resolved.seriesMode)
            assertNull(resolved.customSeriesTarget)
            assertEquals(99, resolved.target)
            assertEquals(0, resolved.counter)
            assertEquals(0, resolved.completedRounds)
            assertTrue(resolved.repaired)
        }
    }

    @Test
    fun storedTesbihatAlwaysTargets99AndResetsConflictingProgress() {
        val conflicting = TesbihStoredState(
            activeZikirId = preset.id,
            counter = 50,
            completedRounds = 2,
            seriesMode = SeriesMode.TESBIHAT,
            activeTarget = 33,
            hasActiveTarget = true
        )
        val repaired = resolveStoredSeriesState(conflicting, preset)
        assertEquals(SeriesMode.TESBIHAT, repaired.seriesMode)
        assertEquals(99, repaired.target)
        assertEquals(0, repaired.counter)
        assertEquals(0, repaired.completedRounds)
        assertTrue(repaired.repaired)

        val matching = conflicting.copy(
            counter = 50,
            completedRounds = 1,
            activeTarget = 99,
            hasActiveTarget = true
        )
        val restored = resolveStoredSeriesState(matching, preset)
        assertEquals(SeriesMode.TESBIHAT, restored.seriesMode)
        assertEquals(99, restored.target)
        assertEquals(50, restored.counter)
        assertEquals(1, restored.completedRounds)
        assertFalse(restored.repaired)
    }

    @Test
    fun storedOzelUsesCustomTargetAsSourceOfTruthOnActiveTargetConflict() {
        val conflicting = TesbihStoredState(
            activeZikirId = preset.id,
            counter = 50,
            completedRounds = 2,
            seriesMode = SeriesMode.OZEL,
            customSeriesTarget = 313,
            activeTarget = 99,
            hasActiveTarget = true
        )
        val repaired = resolveStoredSeriesState(conflicting, preset)
        assertEquals(SeriesMode.OZEL, repaired.seriesMode)
        assertEquals(313, repaired.customSeriesTarget)
        assertEquals(313, repaired.target)
        assertEquals(0, repaired.counter)
        assertEquals(0, repaired.completedRounds)
        assertTrue(repaired.repaired)

        val matching = conflicting.copy(
            counter = 100,
            completedRounds = 1,
            activeTarget = 313,
            hasActiveTarget = true
        )
        val restored = resolveStoredSeriesState(matching, preset)
        assertEquals(SeriesMode.OZEL, restored.seriesMode)
        assertEquals(313, restored.target)
        assertEquals(100, restored.counter)
        assertEquals(1, restored.completedRounds)
        assertFalse(restored.repaired)
    }

    @Test
    fun storedLegacyModesKeepActiveTargetPrecedenceAndStoredCustomTarget() {
        val customSerbest = TesbihStoredState(
            activeZikirId = custom50.id,
            counter = 12,
            completedRounds = 1,
            seriesMode = SeriesMode.SERBEST,
            activeTarget = 50,
            hasActiveTarget = true,
            customSeriesTarget = 313
        )
        val resolvedSerbest = resolveStoredSeriesState(customSerbest, custom50)
        assertEquals(SeriesMode.SERBEST, resolvedSerbest.seriesMode)
        assertEquals(50, resolvedSerbest.target)
        assertEquals(313, resolvedSerbest.customSeriesTarget)
        assertEquals(12, resolvedSerbest.counter)
        assertEquals(1, resolvedSerbest.completedRounds)
        assertFalse(resolvedSerbest.repaired)

        // ACTIVE_TARGET overrides the mode target for the original modes.
        val overridden = TesbihStoredState(
            activeZikirId = preset.id,
            counter = 20,
            seriesMode = SeriesMode.M33,
            activeTarget = 99,
            hasActiveTarget = true
        )
        val resolvedOverride = resolveStoredSeriesState(overridden, preset)
        assertEquals(SeriesMode.M33, resolvedOverride.seriesMode)
        assertEquals(99, resolvedOverride.target)
        assertEquals(20, resolvedOverride.counter)

        // Without ACTIVE_TARGET the mode/zikir fallback is used.
        val fallback = TesbihStoredState(
            activeZikirId = custom50.id,
            seriesMode = SeriesMode.SERBEST
        )
        assertEquals(50, resolveStoredSeriesState(fallback, custom50).target)

        // Free target sentinel (no positive active target) is preserved.
        val free = TesbihStoredState(
            activeZikirId = preset.id,
            counter = 7,
            seriesMode = SeriesMode.SERBEST,
            activeTarget = null,
            hasActiveTarget = true
        )
        val resolvedFree = resolveStoredSeriesState(free, preset)
        assertNull(resolvedFree.target)
        assertEquals(7, resolvedFree.counter)
    }

    @Test
    fun uiStateActiveTargetCarriesResolvedLegacyOverrideForCheckpoints() {
        val defaultState = TesbihUiState(
            activeZikir = preset,
            zikirs = TesbihPresets.PRESETS
        )
        assertNull("default activeTarget stays null", defaultState.activeTarget)

        // Stored legacy M33 with ACTIVE_TARGET=99 keeps the override.
        val stored = TesbihStoredState(
            activeZikirId = preset.id,
            counter = 50,
            seriesMode = SeriesMode.M33,
            activeTarget = 99,
            hasActiveTarget = true
        )
        val resolved = resolveStoredSeriesState(stored, preset)
        assertEquals(SeriesMode.M33, resolved.seriesMode)
        assertEquals(99, resolved.target)

        val uiState = defaultState.copy(
            seriesMode = resolved.seriesMode,
            activeTarget = resolved.target,
            counter = resolved.counter
        )
        assertEquals(99, uiState.activeTarget)
        // UI checkpoints now follow the same resolved target as the engine
        // instead of re-deriving 33 from the M33 series mode.
        val checkpoints = checkpointsForSeriesMode(
            seriesMode = uiState.seriesMode,
            target = uiState.activeTarget,
            counter = uiState.counter,
            completedRounds = 0
        )
        assertEquals(TesbihRoundModel.checkpoints(99, 50, 0), checkpoints)
        assertEquals(1, checkpoints.filled)
        assertFalse(checkpoints.completedRound)
    }
}
