package com.lyldz.tesbik.haptics

import org.junit.Assert.assertTrue
import org.junit.Test

class TesbihPhaseTransitionHapticsTest {

    @Test
    fun phaseTransitionIsMediumDoubleTapDistinctFromBeadMilestoneAndDurak() {
        assertTrue(
            "first tap should be medium strength, below the milestone thud",
            TesbihHapticsEngine.PHASE_TRANSITION_FIRST_SCALE in 0.50f..0.75f
        )
        assertTrue(
            "second tap should be softer than the first but above durak",
            TesbihHapticsEngine.PHASE_TRANSITION_SECOND_SCALE in 0.40f..0.60f &&
                TesbihHapticsEngine.PHASE_TRANSITION_SECOND_SCALE <
                TesbihHapticsEngine.PHASE_TRANSITION_FIRST_SCALE
        )
        assertTrue(
            "double tap gap must be a short audible pause",
            TesbihHapticsEngine.PHASE_TRANSITION_DOUBLE_TAP_GAP_MS in 25L..90L
        )
        assertTrue(
            "fallback waveform must be a short double pulse",
            TesbihHapticsEngine.PHASE_TRANSITION_FALLBACK_FIRST_MS in 8L..30L &&
                TesbihHapticsEngine.PHASE_TRANSITION_FALLBACK_PAUSE_MS in 15L..60L &&
                TesbihHapticsEngine.PHASE_TRANSITION_FALLBACK_SECOND_MS in 8L..30L
        )
        assertTrue(
            "fallback amplitudes stay below the heavy milestone fallback (200/150)",
            TesbihHapticsEngine.PHASE_TRANSITION_FALLBACK_FIRST_AMPLITUDE in 100..180 &&
                TesbihHapticsEngine.PHASE_TRANSITION_FALLBACK_SECOND_AMPLITUDE in 80..140
        )
        assertTrue(
            "fallback amplitudes stay above the light durak landed tick cap (96)",
            TesbihHapticsEngine.PHASE_TRANSITION_FALLBACK_SECOND_AMPLITUDE > 96
        )
    }
}
