package com.lyldz.tesbik.ui.components

import com.lyldz.tesbik.data.HapticsLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SettingsHapticsPolicyTest {

    @Test
    fun toggleCueIsSilentWhenHapticsPreferenceIsOff() {
        for (checkedAfterToggle in listOf(true, false)) {
            assertNull(
                "haptics OFF must keep switches silent",
                SettingsHapticsPolicy.toggleCue(
                    currentLevel = HapticsLevel.OFF,
                    checkedAfterToggle = checkedAfterToggle,
                )
            )
        }
    }

    @Test
    fun toggleCueReflectsResultingSwitchStateWhenEnabled() {
        for (level in listOf(HapticsLevel.LIGHT, HapticsLevel.STRONG)) {
            assertEquals(
                SettingsHapticCue.TOGGLE_ON,
                SettingsHapticsPolicy.toggleCue(level, checkedAfterToggle = true)
            )
            assertEquals(
                SettingsHapticCue.TOGGLE_OFF,
                SettingsHapticsPolicy.toggleCue(level, checkedAfterToggle = false)
            )
        }
    }

    @Test
    fun selectionCueFollowsHapticsPreferenceGate() {
        assertNull(SettingsHapticsPolicy.selectionCue(HapticsLevel.OFF))
        assertEquals(
            SettingsHapticCue.SEGMENT_TICK,
            SettingsHapticsPolicy.selectionCue(HapticsLevel.LIGHT)
        )
        assertEquals(
            SettingsHapticCue.SEGMENT_TICK,
            SettingsHapticsPolicy.selectionCue(HapticsLevel.STRONG)
        )
    }

    @Test
    fun hapticsLevelRowOnlyEmitsWhenSelectingAnEnabledLevelThatChanges() {
        assertNull(
            "choosing OFF is silent",
            SettingsHapticsPolicy.hapticsLevelSelectionCue(
                current = HapticsLevel.STRONG,
                target = HapticsLevel.OFF,
            )
        )
        assertNull(
            "choosing OFF while already OFF is silent",
            SettingsHapticsPolicy.hapticsLevelSelectionCue(
                current = HapticsLevel.OFF,
                target = HapticsLevel.OFF,
            )
        )
        assertNull(
            "re-selecting the active level is silent",
            SettingsHapticsPolicy.hapticsLevelSelectionCue(
                current = HapticsLevel.LIGHT,
                target = HapticsLevel.LIGHT,
            )
        )
        assertEquals(
            "leaving OFF for LIGHT emits because the new level is enabled",
            SettingsHapticCue.SEGMENT_TICK,
            SettingsHapticsPolicy.hapticsLevelSelectionCue(
                current = HapticsLevel.OFF,
                target = HapticsLevel.LIGHT,
            )
        )
        assertEquals(
            SettingsHapticCue.SEGMENT_TICK,
            SettingsHapticsPolicy.hapticsLevelSelectionCue(
                current = HapticsLevel.OFF,
                target = HapticsLevel.STRONG,
            )
        )
        assertEquals(
            SettingsHapticCue.SEGMENT_TICK,
            SettingsHapticsPolicy.hapticsLevelSelectionCue(
                current = HapticsLevel.LIGHT,
                target = HapticsLevel.STRONG,
            )
        )
    }
}
