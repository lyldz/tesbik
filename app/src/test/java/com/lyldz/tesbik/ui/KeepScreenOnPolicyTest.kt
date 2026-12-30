package com.lyldz.tesbik.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class KeepScreenOnPolicyTest {

    @Test
    fun enabledPreferenceKeepsScreenOnOnEligibleMainScreen() {
        assertTrue(
            shouldKeepScreenOn(
                keepScreenOnEnabled = true,
                idleExpired = false,
                lifecycleResumed = true,
                windowFocused = true,
                mainScreenActive = true,
                blockingUiVisible = false,
            )
        )
        // An expired idle timer cannot clear the flag while the preference is on.
        assertTrue(
            shouldKeepScreenOn(
                keepScreenOnEnabled = true,
                idleExpired = true,
                lifecycleResumed = true,
                windowFocused = true,
                mainScreenActive = true,
                blockingUiVisible = false,
            )
        )
    }

    @Test
    fun disabledPreferenceKeepsLegacyTwoMinuteWindow() {
        assertTrue(
            shouldKeepScreenOn(
                keepScreenOnEnabled = false,
                idleExpired = false,
                lifecycleResumed = true,
                windowFocused = true,
                mainScreenActive = true,
                blockingUiVisible = false,
            )
        )
        // Idle expired only turns the decision off when the preference is off.
        assertFalse(
            shouldKeepScreenOn(
                keepScreenOnEnabled = false,
                idleExpired = true,
                lifecycleResumed = true,
                windowFocused = true,
                mainScreenActive = true,
                blockingUiVisible = false,
            )
        )
    }

    @Test
    fun modalPauseStopOrUnfocusedAlwaysClearFlag() {
        for (enabled in listOf(true, false)) {
            for (idleExpired in listOf(true, false)) {
                assertFalse(
                    "modal must clear flag",
                    shouldKeepScreenOn(
                        keepScreenOnEnabled = enabled,
                        idleExpired = idleExpired,
                        blockingUiVisible = true,
                    )
                )
                assertFalse(
                    "pause/stop must clear flag",
                    shouldKeepScreenOn(
                        keepScreenOnEnabled = enabled,
                        idleExpired = idleExpired,
                        lifecycleResumed = false,
                    )
                )
                assertFalse(
                    "unfocused window must clear flag",
                    shouldKeepScreenOn(
                        keepScreenOnEnabled = enabled,
                        idleExpired = idleExpired,
                        windowFocused = false,
                    )
                )
                assertFalse(
                    "inactive main screen must clear flag",
                    shouldKeepScreenOn(
                        keepScreenOnEnabled = enabled,
                        idleExpired = idleExpired,
                        mainScreenActive = false,
                    )
                )
            }
        }
    }

    @Test
    fun dataClassDecisionMatchesNamedArgumentHelper() {
        val state = KeepScreenOnState(
            keepScreenOnEnabled = true,
            idleExpired = true,
            lifecycleResumed = true,
            windowFocused = true,
            mainScreenActive = true,
            blockingUiVisible = false,
        )
        assertTrue(shouldKeepScreenOn(state))
        assertTrue(
            shouldKeepScreenOn(
                keepScreenOnEnabled = state.keepScreenOnEnabled,
                idleExpired = state.idleExpired,
                lifecycleResumed = state.lifecycleResumed,
                windowFocused = state.windowFocused,
                mainScreenActive = state.mainScreenActive,
                blockingUiVisible = state.blockingUiVisible,
            )
        )
    }
}
