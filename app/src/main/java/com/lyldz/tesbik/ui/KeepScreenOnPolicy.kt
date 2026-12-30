package com.lyldz.tesbik.ui

/**
 * Pure inputs for the single FLAG_KEEP_SCREEN_ON decision on the main screen.
 * A paused/stopped lifecycle, unfocused window, inactive main screen or open
 * modal/sheet/dialog always clears the flag. When [keepScreenOnEnabled] is off
 * the legacy 2-minute interaction window is preserved via [idleExpired].
 */
data class KeepScreenOnState(
    val keepScreenOnEnabled: Boolean,
    val idleExpired: Boolean,
    val lifecycleResumed: Boolean = true,
    val windowFocused: Boolean = true,
    val mainScreenActive: Boolean = true,
    val blockingUiVisible: Boolean = false,
)

fun shouldKeepScreenOn(state: KeepScreenOnState): Boolean =
    state.lifecycleResumed &&
        state.windowFocused &&
        state.mainScreenActive &&
        !state.blockingUiVisible &&
        (state.keepScreenOnEnabled || !state.idleExpired)

fun shouldKeepScreenOn(
    keepScreenOnEnabled: Boolean,
    idleExpired: Boolean,
    lifecycleResumed: Boolean = true,
    windowFocused: Boolean = true,
    mainScreenActive: Boolean = true,
    blockingUiVisible: Boolean = false,
): Boolean = shouldKeepScreenOn(
    KeepScreenOnState(
        keepScreenOnEnabled = keepScreenOnEnabled,
        idleExpired = idleExpired,
        lifecycleResumed = lifecycleResumed,
        windowFocused = windowFocused,
        mainScreenActive = mainScreenActive,
        blockingUiVisible = blockingUiVisible,
    )
)
