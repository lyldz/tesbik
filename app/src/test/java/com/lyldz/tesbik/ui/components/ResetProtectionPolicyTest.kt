package com.lyldz.tesbik.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class ResetProtectionPolicyTest {

    @Test
    fun protectionEnabledRoutesEveryDirectTriggerToConfirmation() {
        val directTriggers = listOf(
            ResetTrigger.TAP,
            ResetTrigger.KEYBOARD,
            ResetTrigger.SEMANTIC_CLICK,
            ResetTrigger.SEMANTIC_LONG_CLICK,
            ResetTrigger.LONG_PRESS_COMPLETE,
        )
        for (trigger in directTriggers) {
            assertEquals(
                "protection on must confirm $trigger",
                ResetDisposition.REQUEST_CONFIRMATION,
                decideResetAction(protectionEnabled = true, trigger = trigger)
            )
        }
        assertEquals(
            "confirming inside the dialog is the only direct reset while protected",
            ResetDisposition.RESET_NOW,
            decideResetAction(protectionEnabled = true, trigger = ResetTrigger.DIALOG_CONFIRM)
        )
    }

    @Test
    fun protectionDisabledRunsSingleActionForTouchKeyboardAndAccessibility() {
        val triggers = listOf(
            ResetTrigger.TAP,
            ResetTrigger.KEYBOARD,
            ResetTrigger.SEMANTIC_CLICK,
            ResetTrigger.SEMANTIC_LONG_CLICK,
            ResetTrigger.LONG_PRESS_COMPLETE,
            ResetTrigger.DIALOG_CONFIRM,
        )
        for (trigger in triggers) {
            assertEquals(
                "protection off must reset once for $trigger",
                ResetDisposition.RESET_NOW,
                decideResetAction(protectionEnabled = false, trigger = trigger)
            )
        }
    }

    @Test
    fun primaryAccessibilityActionLabelReflectsProtection() {
        assertEquals("Sıfırlama onayını aç", resetPrimaryActionLabel(protectionEnabled = true))
        assertEquals("Sıfırla", resetPrimaryActionLabel(protectionEnabled = false))
    }
}
