package com.lyldz.tesbik.input

/**
 * Android KeyEvent constants kept as plain Ints so the capture policy stays
 * pure JVM code and can be unit tested without an Android runtime.
 */
const val KEYCODE_VOLUME_UP = 24
const val KEYCODE_VOLUME_DOWN = 25
const val KEY_ACTION_DOWN = 0
const val KEY_ACTION_UP = 1
const val KEY_ACTION_MULTIPLE = 2

fun isVolumeKeyCode(keyCode: Int): Boolean =
    keyCode == KEYCODE_VOLUME_UP || keyCode == KEYCODE_VOLUME_DOWN

/**
 * Inputs evaluated at the first ACTION_DOWN of a volume-key sequence.
 * RESUMED alone is intentionally not enough: the window must also be focused,
 * the main screen must be active and no modal/sheet/dialog may cover it.
 */
data class VolumeKeyGateState(
    val enabled: Boolean,
    val lifecycleResumed: Boolean,
    val windowFocused: Boolean,
    val mainScreenActive: Boolean,
    val blockingUiVisible: Boolean,
)

fun canCaptureVolumeKey(state: VolumeKeyGateState): Boolean =
    state.enabled &&
        state.lifecycleResumed &&
        state.windowFocused &&
        state.mainScreenActive &&
        !state.blockingUiVisible

enum class VolumeKeyDecision {
    /** First DOWN was captured: consume it and advance one bead. */
    ADVANCE,

    /** Repeat or UP belonging to the captured sequence: consume, never advance. */
    CONSUME_SWALLOW,

    /** Not part of a captured sequence: let the system handle the key. */
    PASS,
}

data class VolumeKeyDispatchDecision(
    val consume: Boolean,
    val advance: Boolean,
)

/**
 * Session tracker for one consumed volume-key sequence.
 *
 * Only the first ACTION_DOWN (`repeatCount == 0`) may be captured and counted.
 * Its repeats and matching ACTION_UP are swallowed so media/ringer volume and
 * the system volume bar never react. A new first DOWN renews any previous
 * record, while untracked repeats/UP events fall through to `super`.
 */
class VolumeKeyAdvanceSession {
    private var capturedKeyCode: Int? = null

    val activeKeyCode: Int? get() = capturedKeyCode

    fun onKeyEvent(
        keyCode: Int,
        action: Int,
        repeatCount: Int,
        captureAllowed: Boolean,
    ): VolumeKeyDecision {
        if (!isVolumeKeyCode(keyCode)) return VolumeKeyDecision.PASS
        val isFirstDown = action == KEY_ACTION_DOWN && repeatCount == 0
        if (isFirstDown) {
            // A fresh first DOWN always renews the previous sequence record.
            capturedKeyCode = null
            if (!captureAllowed) return VolumeKeyDecision.PASS
            capturedKeyCode = keyCode
            return VolumeKeyDecision.ADVANCE
        }
        val active = capturedKeyCode ?: return VolumeKeyDecision.PASS
        if (active != keyCode) return VolumeKeyDecision.PASS
        if (action == KEY_ACTION_UP) {
            capturedKeyCode = null
        }
        return VolumeKeyDecision.CONSUME_SWALLOW
    }

    fun reset() {
        capturedKeyCode = null
    }
}

/**
 * Pure routing helper for Activity.dispatchKeyEvent: maps a raw key event and
 * the current gate state to whether the event must be consumed and whether it
 * must advance one bead. The activity only calls the view model and decides
 * between returning true and delegating to super.dispatchKeyEvent.
 */
fun resolveVolumeKeyDispatch(
    session: VolumeKeyAdvanceSession,
    keyCode: Int,
    action: Int,
    repeatCount: Int,
    captureAllowed: Boolean,
): VolumeKeyDispatchDecision {
    if (!isVolumeKeyCode(keyCode)) {
        return VolumeKeyDispatchDecision(consume = false, advance = false)
    }
    return when (
        session.onKeyEvent(
            keyCode = keyCode,
            action = action,
            repeatCount = repeatCount,
            captureAllowed = captureAllowed,
        )
    ) {
        VolumeKeyDecision.ADVANCE -> VolumeKeyDispatchDecision(consume = true, advance = true)
        VolumeKeyDecision.CONSUME_SWALLOW -> VolumeKeyDispatchDecision(consume = true, advance = false)
        VolumeKeyDecision.PASS -> VolumeKeyDispatchDecision(consume = false, advance = false)
    }
}
