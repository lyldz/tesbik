package com.lyldz.tesbik.ui.components

import com.lyldz.tesbik.data.HapticsLevel

/** Light haptic cue for a settings-sheet change, mapped to Compose feedback at the UI layer. */
enum class SettingsHapticCue {
    TOGGLE_ON,
    TOGGLE_OFF,
    SEGMENT_TICK,
}

/**
 * Pure decision logic for settings-sheet haptic feedback.
 *
 * The in-app "Titreşim" preference is the single gate: when it is OFF every
 * cue stays silent. The only exception is picking LIGHT/STRONG in the
 * Titreşim row itself, because the newly selected level is enabled.
 */
object SettingsHapticsPolicy {

    /** Cue for a boolean settings switch after it flips to [checkedAfterToggle]. */
    fun toggleCue(
        currentLevel: HapticsLevel,
        checkedAfterToggle: Boolean,
    ): SettingsHapticCue? = if (currentLevel == HapticsLevel.OFF) {
        null
    } else if (checkedAfterToggle) {
        SettingsHapticCue.TOGGLE_ON
    } else {
        SettingsHapticCue.TOGGLE_OFF
    }

    /** Cue for changing a non-haptics selection row (series mode, material, bead cut). */
    fun selectionCue(currentLevel: HapticsLevel): SettingsHapticCue? =
        if (currentLevel == HapticsLevel.OFF) null else SettingsHapticCue.SEGMENT_TICK

    /**
     * Cue for picking [target] in the Titreşim row.
     *
     * Selecting OFF is always silent, re-selecting the active level is a no-op,
     * and selecting LIGHT/STRONG emits even from OFF because the resulting
     * preference is enabled.
     */
    fun hapticsLevelSelectionCue(
        current: HapticsLevel,
        target: HapticsLevel,
    ): SettingsHapticCue? = if (target != current && target.isEnabled) {
        SettingsHapticCue.SEGMENT_TICK
    } else {
        null
    }
}
