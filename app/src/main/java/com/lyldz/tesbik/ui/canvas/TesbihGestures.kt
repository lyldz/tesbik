package com.lyldz.tesbik.ui.canvas

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import com.lyldz.tesbik.physics.TesbihPhysicsEngine
import kotlinx.coroutines.CancellationException
import kotlin.math.abs

/**
 * Touch handling for the tesbih strand:
 *
 * - Vertical drag is tracked 1:1 with the finger: `dragPx / gapPx` is fed to
 *   [TesbihPhysicsEngine.updateDrag] where `gapPx` is the finger travel that
 *   matches one full bead step across the gap. Down is positive (counting
 *   forward), up is negative (undo).
 * - On release a [VelocityTracker] supplies the fling speed in gap-units per
 *   second to [TesbihPhysicsEngine.onDragEnd].
 * - A tap without dragging advances one bead when `tapToAdvanceEnabled` is on =
 *   `triggerTapAdvance()`. Taps on the exposed thread gap or anywhere on the
 *   bead strip are accepted.
 * - Every touch down refreshes the idle / keep-screen-on timer via
 *   [onUserInteraction].
 * - [onBeadLaunched] fires only when a gesture actually spawns a forward (+1)
 *   bead, so the ViewModel can tag it with the material active at touch time.
 */
@Composable
fun Modifier.tesbihGestures(
    physicsEngine: TesbihPhysicsEngine,
    gapPx: Float,
    tapToAdvanceEnabled: Boolean,
    onUserInteraction: () -> Unit,
    onBeadLaunched: () -> Unit = {},
): Modifier {
    val currentTapEnabled by rememberUpdatedState(tapToAdvanceEnabled)
    val currentOnInteraction by rememberUpdatedState(onUserInteraction)
    val currentOnBeadLaunched by rememberUpdatedState(onBeadLaunched)
    val safeGapPx = remember(gapPx) { gapPx.coerceAtLeast(1f) }

    return pointerInput(physicsEngine, safeGapPx) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            currentOnInteraction()
            val pointerId = down.id
            val startY = down.position.y
            val tracker = VelocityTracker()
            tracker.addPosition(down.uptimeMillis, down.position)
            val touchSlop = viewConfiguration.touchSlop

            var dragPx = 0f
            var dragging = false
            var released = false
            var canceled = false

            try {
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == pointerId }
                    if (change == null) {
                        canceled = true
                        break
                    }
                    tracker.addPosition(change.uptimeMillis, change.position)
                    if (!change.pressed) {
                        // A consumed "up" is a cancellation (system gesture, sheet drag, ...).
                        if (change.isConsumed) canceled = true else released = true
                        break
                    }
                    val dy = change.position.y - startY
                    if (!dragging && abs(dy) > touchSlop) {
                        dragging = true
                    }
                    if (dragging) {
                        dragPx = dy
                        physicsEngine.updateDrag(dragPx / safeGapPx)
                        change.consume()
                    } else if (change.isConsumed) {
                        canceled = true
                        break
                    }
                }
            } catch (e: CancellationException) {
                if (dragging) {
                    physicsEngine.updateDrag(0f)
                    physicsEngine.onDragEnd(0f)
                }
                throw e
            }

            if (dragging) {
                val inFlightBefore = physicsEngine.snapshot.inFlightBeads.size
                if (canceled) {
                    physicsEngine.updateDrag(0f)
                    physicsEngine.onDragEnd(0f)
                } else {
                    val velocityGapPerSec = tracker.calculateVelocity().y / safeGapPx
                    physicsEngine.onDragEnd(velocityGapPerSec)
                }
                val inFlightAfter = physicsEngine.snapshot.inFlightBeads
                if (inFlightAfter.size > inFlightBefore && inFlightAfter.last().direction > 0) {
                    currentOnBeadLaunched()
                }
            } else if (released && !canceled && currentTapEnabled) {
                val inFlightBefore = physicsEngine.snapshot.inFlightBeads.size
                physicsEngine.triggerTapAdvance()
                val inFlightAfter = physicsEngine.snapshot.inFlightBeads
                if (inFlightAfter.size > inFlightBefore && inFlightAfter.last().direction > 0) {
                    currentOnBeadLaunched()
                }
            }
        }
    }
}
