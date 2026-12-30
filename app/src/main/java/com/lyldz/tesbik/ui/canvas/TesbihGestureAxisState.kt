package com.lyldz.tesbik.ui.canvas

import kotlin.math.abs

/**
 * Pure gesture axis router used by [tesbihGestures] inside its single pointer
 * stream reader.
 *
 * Both axes are armed independently from touch-down:
 * - Horizontal movement never arms or bypasses the vertical counting threshold
 *   and never resets the first `dy` behaviour.
 * - A diagonal drag arms both axes on the same move event (no axis lock and no
 *   competing detectors).
 * - Once an axis is armed it keeps reporting the full displacement from
 *   touch-down, so direction reversals stay 1:1 and exact.
 */
internal class TesbihGestureAxisState(
    private val verticalSlopPx: Float,
    private val horizontalSlopPx: Float,
) {
    var verticalArmed: Boolean = false
        private set
    var horizontalArmed: Boolean = false
        private set
    var verticalPx: Float = 0f
        private set
    var horizontalPx: Float = 0f
        private set

    val isDragging: Boolean
        get() = verticalArmed || horizontalArmed

    /** Feeds one pointer move sample and returns whether either axis is armed. */
    fun onMove(dx: Float, dy: Float): Boolean {
        if (!dx.isFinite() || !dy.isFinite()) return isDragging
        if (!verticalArmed && abs(dy) > verticalSlopPx) verticalArmed = true
        if (!horizontalArmed && abs(dx) > horizontalSlopPx) horizontalArmed = true
        if (verticalArmed) verticalPx = dy
        if (horizontalArmed) horizontalPx = dx
        return isDragging
    }

    /** Clears both armed axes and their displacements (cancel/multi-touch). */
    fun reset() {
        verticalArmed = false
        horizontalArmed = false
        verticalPx = 0f
        horizontalPx = 0f
    }
}
