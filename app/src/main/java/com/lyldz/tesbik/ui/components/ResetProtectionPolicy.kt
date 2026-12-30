package com.lyldz.tesbik.ui.components

enum class ResetTrigger {
    TAP,
    KEYBOARD,
    SEMANTIC_CLICK,
    SEMANTIC_LONG_CLICK,
    LONG_PRESS_COMPLETE,
    DIALOG_CONFIRM,
}

enum class ResetDisposition {
    RESET_NOW,
    REQUEST_CONFIRMATION,
}

/**
 * Decides whether a reset trigger runs immediately or opens the confirmation
 * dialog. When protection is enabled every direct trigger — including the
 * TalkBack long-click action — must request confirmation first.
 */
fun decideResetAction(protectionEnabled: Boolean, trigger: ResetTrigger): ResetDisposition =
    if (!protectionEnabled || trigger == ResetTrigger.DIALOG_CONFIRM) {
        ResetDisposition.RESET_NOW
    } else {
        ResetDisposition.REQUEST_CONFIRMATION
    }

/** Primary accessibility action label for the reset control. */
fun resetPrimaryActionLabel(protectionEnabled: Boolean): String =
    if (protectionEnabled) "Sıfırlama onayını aç" else "Sıfırla"
