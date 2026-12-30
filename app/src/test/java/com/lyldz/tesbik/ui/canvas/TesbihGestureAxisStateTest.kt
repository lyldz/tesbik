package com.lyldz.tesbik.ui.canvas

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Locks the single-reader axis routing of [TesbihGestureAxisState]:
 * horizontal movement is isolated from vertical counting thresholds, both axes
 * work together on a diagonal drag, and cancel clears both safely.
 */
class TesbihGestureAxisStateTest {

    private val slop = 24f

    @Test
    fun horizontalDragNeverArmsVerticalCountingOnSmallTremors() {
        val axis = TesbihGestureAxisState(verticalSlopPx = slop, horizontalSlopPx = slop)
        assertFalse(axis.onMove(dx = 0f, dy = 0f))
        assertFalse(axis.onMove(dx = 10f, dy = 3f))
        assertTrue(axis.onMove(dx = 40f, dy = 5f))
        assertTrue(axis.horizontalArmed)
        assertFalse("horizontal movement must not arm vertical", axis.verticalArmed)
        assertEquals(40f, axis.horizontalPx, 0f)
        assertEquals(0f, axis.verticalPx, 0f)

        // Continued horizontal sweep with sub-slop jitter never counts.
        axis.onMove(dx = 180f, dy = -18f)
        assertFalse(axis.verticalArmed)
        assertEquals(180f, axis.horizontalPx, 0f)

        // Direction change is tracked with the full displacement from touch-down.
        axis.onMove(dx = -35f, dy = 10f)
        assertTrue(axis.horizontalArmed)
        assertFalse(axis.verticalArmed)
        assertEquals(-35f, axis.horizontalPx, 0f)
    }

    @Test
    fun pureVerticalThresholdAndFirstDyBehaviourArePreserved() {
        val axis = TesbihGestureAxisState(verticalSlopPx = slop, horizontalSlopPx = slop)
        assertFalse(axis.onMove(dx = 2f, dy = slop))
        assertFalse(axis.verticalArmed)
        // The first crossing arms vertical and immediately carries the full dy
        // from touch-down (not just the slop delta).
        assertTrue(axis.onMove(dx = 2f, dy = slop + 12f))
        assertTrue(axis.verticalArmed)
        assertFalse(axis.horizontalArmed)
        assertEquals(slop + 12f, axis.verticalPx, 0f)

        // Reverse direction keeps the full displacement sign.
        axis.onMove(dx = -3f, dy = -60f)
        assertEquals(-60f, axis.verticalPx, 0f)
        assertFalse(axis.horizontalArmed)
    }

    @Test
    fun diagonalDragArmsBothAxesOnTheSameEvent() {
        val axis = TesbihGestureAxisState(verticalSlopPx = slop, horizontalSlopPx = slop)
        assertTrue(axis.onMove(dx = 30f, dy = 45f))
        assertTrue(axis.horizontalArmed)
        assertTrue(axis.verticalArmed)
        assertEquals(30f, axis.horizontalPx, 0f)
        assertEquals(45f, axis.verticalPx, 0f)

        // Crossing only horizontal slop first still lets vertical arm later at
        // the normal vertical threshold.
        val axis2 = TesbihGestureAxisState(verticalSlopPx = slop, horizontalSlopPx = slop)
        assertTrue(axis2.onMove(dx = 50f, dy = 8f))
        assertTrue(axis2.horizontalArmed)
        assertFalse(axis2.verticalArmed)
        assertTrue(axis2.onMove(dx = 55f, dy = 30f))
        assertTrue(axis2.verticalArmed)
        assertEquals(55f, axis2.horizontalPx, 0f)
        assertEquals(30f, axis2.verticalPx, 0f)
    }

    @Test
    fun cancelAndResetClearBothAxesSafely() {
        val axis = TesbihGestureAxisState(verticalSlopPx = slop, horizontalSlopPx = slop)
        axis.onMove(dx = 80f, dy = 70f)
        assertTrue(axis.isDragging)
        axis.reset()
        assertFalse(axis.verticalArmed)
        assertFalse(axis.horizontalArmed)
        assertFalse(axis.isDragging)
        assertEquals(0f, axis.verticalPx, 0f)
        assertEquals(0f, axis.horizontalPx, 0f)
        // Non-finite samples are ignored and never arm an axis.
        assertFalse(axis.onMove(Float.NaN, 100f))
        assertFalse(axis.onMove(100f, Float.POSITIVE_INFINITY))
        assertFalse(axis.isDragging)
    }
}
