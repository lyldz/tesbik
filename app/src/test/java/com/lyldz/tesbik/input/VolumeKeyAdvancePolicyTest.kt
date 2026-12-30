package com.lyldz.tesbik.input

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VolumeKeyAdvancePolicyTest {

    private fun gate(
        enabled: Boolean = true,
        lifecycleResumed: Boolean = true,
        windowFocused: Boolean = true,
        mainScreenActive: Boolean = true,
        blockingUiVisible: Boolean = false,
    ) = VolumeKeyGateState(
        enabled = enabled,
        lifecycleResumed = lifecycleResumed,
        windowFocused = windowFocused,
        mainScreenActive = mainScreenActive,
        blockingUiVisible = blockingUiVisible,
    )

    @Test
    fun resummedAloneIsNotEnoughToCaptureVolumeKeys() {
        assertTrue(canCaptureVolumeKey(gate()))
        assertFalse("disabled preference blocks capture", canCaptureVolumeKey(gate(enabled = false)))
        assertFalse("paused/stopped blocks capture", canCaptureVolumeKey(gate(lifecycleResumed = false)))
        assertFalse("unfocused window blocks capture", canCaptureVolumeKey(gate(windowFocused = false)))
        assertFalse("inactive main screen blocks capture", canCaptureVolumeKey(gate(mainScreenActive = false)))
        assertFalse("open sheet/dialog blocks capture", canCaptureVolumeKey(gate(blockingUiVisible = true)))

        // RESUMED true alone with all other gates closed must still be rejected.
        assertFalse(
            canCaptureVolumeKey(
                VolumeKeyGateState(
                    enabled = false,
                    lifecycleResumed = true,
                    windowFocused = false,
                    mainScreenActive = false,
                    blockingUiVisible = true,
                )
            )
        )
    }

    @Test
    fun firstDownIsConsumedAndAdvancesThenRepeatsAndUpAreSwallowed() {
        val session = VolumeKeyAdvanceSession()
        assertEquals(
            VolumeKeyDecision.ADVANCE,
            session.onKeyEvent(
                keyCode = KEYCODE_VOLUME_UP,
                action = KEY_ACTION_DOWN,
                repeatCount = 0,
                captureAllowed = true,
            )
        )
        assertEquals(KEYCODE_VOLUME_UP, session.activeKeyCode)
        assertEquals(
            VolumeKeyDecision.CONSUME_SWALLOW,
            session.onKeyEvent(
                keyCode = KEYCODE_VOLUME_UP,
                action = KEY_ACTION_DOWN,
                repeatCount = 1,
                captureAllowed = true,
            )
        )
        assertEquals(
            VolumeKeyDecision.CONSUME_SWALLOW,
            session.onKeyEvent(
                keyCode = KEYCODE_VOLUME_UP,
                action = KEY_ACTION_DOWN,
                repeatCount = 5,
                captureAllowed = true,
            )
        )
        assertEquals(
            VolumeKeyDecision.CONSUME_SWALLOW,
            session.onKeyEvent(
                keyCode = KEYCODE_VOLUME_UP,
                action = KEY_ACTION_UP,
                repeatCount = 0,
                captureAllowed = true,
            )
        )
        assertNull(session.activeKeyCode)
        // A later untracked UP must go to super.
        assertEquals(
            VolumeKeyDecision.PASS,
            session.onKeyEvent(
                keyCode = KEYCODE_VOLUME_UP,
                action = KEY_ACTION_UP,
                repeatCount = 0,
                captureAllowed = true,
            )
        )
    }

    @Test
    fun blockedFirstDownAndUntrackedEventsPassToSuper() {
        val session = VolumeKeyAdvanceSession()
        assertEquals(
            VolumeKeyDecision.PASS,
            session.onKeyEvent(
                keyCode = KEYCODE_VOLUME_DOWN,
                action = KEY_ACTION_DOWN,
                repeatCount = 0,
                captureAllowed = false,
            )
        )
        assertNull(session.activeKeyCode)
        // Repeats/UP of the rejected sequence are also left to super.
        assertEquals(
            VolumeKeyDecision.PASS,
            session.onKeyEvent(
                keyCode = KEYCODE_VOLUME_DOWN,
                action = KEY_ACTION_DOWN,
                repeatCount = 2,
                captureAllowed = false,
            )
        )
        assertEquals(
            VolumeKeyDecision.PASS,
            session.onKeyEvent(
                keyCode = KEYCODE_VOLUME_DOWN,
                action = KEY_ACTION_UP,
                repeatCount = 0,
                captureAllowed = false,
            )
        )
        // A repeat without any captured first DOWN is never consumed.
        assertEquals(
            VolumeKeyDecision.PASS,
            session.onKeyEvent(
                keyCode = KEYCODE_VOLUME_UP,
                action = KEY_ACTION_DOWN,
                repeatCount = 1,
                captureAllowed = true,
            )
        )
        // Non-volume keys are always passed through.
        assertEquals(
            VolumeKeyDecision.PASS,
            session.onKeyEvent(
                keyCode = 4,
                action = KEY_ACTION_DOWN,
                repeatCount = 0,
                captureAllowed = true,
            )
        )
    }

    @Test
    fun newFirstDownRenewsThePreviousSequenceRecord() {
        val session = VolumeKeyAdvanceSession()
        assertEquals(
            VolumeKeyDecision.ADVANCE,
            session.onKeyEvent(KEYCODE_VOLUME_UP, KEY_ACTION_DOWN, 0, true)
        )
        // A fresh first DOWN without a preceding UP starts a new sequence.
        assertEquals(
            VolumeKeyDecision.ADVANCE,
            session.onKeyEvent(KEYCODE_VOLUME_DOWN, KEY_ACTION_DOWN, 0, true)
        )
        assertEquals(KEYCODE_VOLUME_DOWN, session.activeKeyCode)
        // UP belonging to the old key no longer matches the new record.
        assertEquals(
            VolumeKeyDecision.PASS,
            session.onKeyEvent(KEYCODE_VOLUME_UP, KEY_ACTION_UP, 0, true)
        )
        assertEquals(
            VolumeKeyDecision.CONSUME_SWALLOW,
            session.onKeyEvent(KEYCODE_VOLUME_DOWN, KEY_ACTION_UP, 0, true)
        )
        assertNull(session.activeKeyCode)

        // A denied fresh DOWN also clears any older captured sequence.
        session.onKeyEvent(KEYCODE_VOLUME_UP, KEY_ACTION_DOWN, 0, true)
        assertEquals(
            VolumeKeyDecision.PASS,
            session.onKeyEvent(KEYCODE_VOLUME_UP, KEY_ACTION_DOWN, 0, false)
        )
        assertNull(session.activeKeyCode)
        assertEquals(
            VolumeKeyDecision.PASS,
            session.onKeyEvent(KEYCODE_VOLUME_UP, KEY_ACTION_UP, 0, true)
        )
    }

    @Test
    fun volumeKeyCodesAreRecognized() {
        assertTrue(isVolumeKeyCode(KEYCODE_VOLUME_UP))
        assertTrue(isVolumeKeyCode(KEYCODE_VOLUME_DOWN))
        assertFalse(isVolumeKeyCode(4))
    }

    @Test
    fun dispatchHelperConsumesFirstDownAndSwallowsRepeatsUpAndMultiple() {
        for (keyCode in listOf(KEYCODE_VOLUME_UP, KEYCODE_VOLUME_DOWN)) {
            val session = VolumeKeyAdvanceSession()
            assertEquals(
                VolumeKeyDispatchDecision(consume = true, advance = true),
                resolveVolumeKeyDispatch(session, keyCode, KEY_ACTION_DOWN, 0, captureAllowed = true)
            )
            assertEquals(keyCode, session.activeKeyCode)
            // Held-key repeats are swallowed and never advance another bead.
            assertEquals(
                VolumeKeyDispatchDecision(consume = true, advance = false),
                resolveVolumeKeyDispatch(session, keyCode, KEY_ACTION_DOWN, 1, captureAllowed = true)
            )
            // ACTION_MULTIPLE of the captured sequence is swallowed too.
            assertEquals(
                VolumeKeyDispatchDecision(consume = true, advance = false),
                resolveVolumeKeyDispatch(
                    session,
                    keyCode,
                    KEY_ACTION_MULTIPLE,
                    0,
                    captureAllowed = true
                )
            )
            assertEquals(keyCode, session.activeKeyCode)
            // Matching UP is swallowed and closes the sequence.
            assertEquals(
                VolumeKeyDispatchDecision(consume = true, advance = false),
                resolveVolumeKeyDispatch(session, keyCode, KEY_ACTION_UP, 0, captureAllowed = true)
            )
            assertNull(session.activeKeyCode)
            // Untracked UP and ACTION_MULTIPLE pass through to super.
            assertEquals(
                VolumeKeyDispatchDecision(consume = false, advance = false),
                resolveVolumeKeyDispatch(session, keyCode, KEY_ACTION_UP, 0, captureAllowed = true)
            )
            assertEquals(
                VolumeKeyDispatchDecision(consume = false, advance = false),
                resolveVolumeKeyDispatch(
                    session,
                    keyCode,
                    KEY_ACTION_MULTIPLE,
                    0,
                    captureAllowed = true
                )
            )
        }
    }

    @Test
    fun dispatchHelperDelegatesToSuperWhenGateIsClosedOrKeyIsNotVolume() {
        val session = VolumeKeyAdvanceSession()
        assertEquals(
            VolumeKeyDispatchDecision(consume = false, advance = false),
            resolveVolumeKeyDispatch(
                session,
                KEYCODE_VOLUME_UP,
                KEY_ACTION_DOWN,
                0,
                captureAllowed = false
            )
        )
        assertNull(session.activeKeyCode)
        // The rejected sequence's repeats and UP are left to super as well.
        assertEquals(
            VolumeKeyDispatchDecision(consume = false, advance = false),
            resolveVolumeKeyDispatch(
                session,
                KEYCODE_VOLUME_UP,
                KEY_ACTION_DOWN,
                2,
                captureAllowed = false
            )
        )
        assertEquals(
            VolumeKeyDispatchDecision(consume = false, advance = false),
            resolveVolumeKeyDispatch(
                session,
                KEYCODE_VOLUME_UP,
                KEY_ACTION_UP,
                0,
                captureAllowed = false
            )
        )
        // Non-volume keys are never captured and never touch the session.
        assertEquals(
            VolumeKeyDispatchDecision(consume = false, advance = false),
            resolveVolumeKeyDispatch(session, 4, KEY_ACTION_DOWN, 0, captureAllowed = true)
        )
        assertNull(session.activeKeyCode)
    }

    @Test
    fun resetOnFocusLossDropsTheCapturedSequence() {
        val session = VolumeKeyAdvanceSession()
        assertEquals(
            VolumeKeyDispatchDecision(consume = true, advance = true),
            resolveVolumeKeyDispatch(
                session,
                KEYCODE_VOLUME_UP,
                KEY_ACTION_DOWN,
                0,
                captureAllowed = true
            )
        )
        // Losing window focus resets the session so no stale key stays swallowed.
        session.reset()
        assertNull(session.activeKeyCode)
        assertEquals(
            VolumeKeyDispatchDecision(consume = false, advance = false),
            resolveVolumeKeyDispatch(
                session,
                KEYCODE_VOLUME_UP,
                KEY_ACTION_UP,
                0,
                captureAllowed = true
            )
        )
        // A fresh first DOWN after regaining focus advances again.
        assertEquals(
            VolumeKeyDispatchDecision(consume = true, advance = true),
            resolveVolumeKeyDispatch(
                session,
                KEYCODE_VOLUME_DOWN,
                KEY_ACTION_DOWN,
                0,
                captureAllowed = true
            )
        )
    }
}
