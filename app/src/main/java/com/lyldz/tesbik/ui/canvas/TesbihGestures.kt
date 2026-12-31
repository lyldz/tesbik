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
import com.lyldz.tesbik.data.BeadCut
import com.lyldz.tesbik.physics.TesbihPhysicsEngine
import kotlinx.coroutines.CancellationException

/**
 * Touch handling for the tesbih strand.
 *
 * One single pointer-stream reader distributes both axes on every move event
 * (no axis lock and no competing detectors), so a diagonal drag moves the rope
 * horizontally and counts vertically at the same time:
 *
 * - Vertical drag is tracked 1:1 with the finger: `dy / gapPx` is fed to
 *   [TesbihPhysicsEngine.updateDrag] where `gapPx` is the finger travel that
 *   matches one full bead step across the gap. Down is positive (counting
 *   forward), up is negative (undo). The pure-vertical threshold and the first
 *   `dy` behaviour are unchanged: vertical dragging only starts once `|dy|`
 *   passes the touch slop, and the full `dy` from touch-down is fed immediately.
 * - Horizontal drag is tracked independently and feeds
 *   [TesbihPhysicsEngine.updateHorizontalDrag] with `dx / beadDiameterPx` and
 *   the touched height fraction. The horizontal gate is its own touch-slop
 *   check so horizontal movement can never arm vertical counting; horizontal
 *   input is completely isolated from counter, rounds, target, separators and
 *   sound/haptics.
 * - On release a [VelocityTracker] supplies both release velocities. Vertical
 *   release goes to [TesbihPhysicsEngine.onDragEnd]; horizontal release goes to
 *   [TesbihPhysicsEngine.onHorizontalDragEnd] as local rope momentum.
 * - A tap without dragging either axis advances one bead when
 *   `tapToAdvanceEnabled` is on = `triggerTapAdvance()`. A horizontal drag is
 *   never treated as a tap.
 * - Cancellation, pointer loss and multi-touch (a second pressed pointer)
 *   safely cancel both active drags without counting or launching a bead.
 * - Every touch down refreshes the idle / keep-screen-on timer via
 *   [onUserInteraction].
 * - [onBeadLaunched] fires only when a gesture actually spawns a forward (+1)
 *   bead, so the ViewModel can tag it with the material active at touch time.
 */
@Composable
fun Modifier.tesbihGestures(
    physicsEngine: TesbihPhysicsEngine,
    gapPx: Float,
    beadDiameterPx: Float,
    tapToAdvanceEnabled: Boolean,
    onUserInteraction: () -> Unit,
    onBeadLaunched: () -> Unit = {},
    beadCut: BeadCut = BeadCut.KURE,
    hitTargets: StrandHitTargets? = null,
): Modifier {
    val currentTapEnabled by rememberUpdatedState(tapToAdvanceEnabled)
    val currentOnInteraction by rememberUpdatedState(onUserInteraction)
    val currentOnBeadLaunched by rememberUpdatedState(onBeadLaunched)
    val currentBeadCut by rememberUpdatedState(beadCut)
    val safeGapPx = remember(gapPx) { gapPx.coerceAtLeast(1f) }
    val safeBeadDiameterPx = remember(beadDiameterPx) { beadDiameterPx.coerceAtLeast(1f) }

    return pointerInput(physicsEngine, safeGapPx, safeBeadDiameterPx, hitTargets) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            currentOnInteraction()
            val pointerId = down.id
            val startX = down.position.x
            val startY = down.position.y
            val viewHeight = size.height.coerceAtLeast(1)
            val touchedBeadNumber = hitTargets?.hitTest(startX, startY) ?: StrandHitTargets.NO_HIT
            val spinTargetBead = touchedBeadNumber != StrandHitTargets.NO_HIT
            val cutWidthRatio = BeadCutGeometry.widthRatio(currentBeadCut)
            val beadRadiusPx = safeBeadDiameterPx * 0.5f
            val tracker = VelocityTracker()
            tracker.addPosition(down.uptimeMillis, down.position)
            val touchSlop = viewConfiguration.touchSlop
            val axis = TesbihGestureAxisState(
                verticalSlopPx = touchSlop,
                horizontalSlopPx = touchSlop,
            )

            var lastTouchYFraction = (startY / viewHeight).coerceIn(0f, 1f)
            var released = false
            var canceled = false

            try {
                while (true) {
                    val event = awaitPointerEvent()
                    // Multi-touch safety: a second pressed pointer cancels the
                    // gesture rather than mixing two fingers into one count.
                    if (event.changes.any { it.id != pointerId && it.pressed }) {
                        canceled = true
                        break
                    }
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
                    val dx = change.position.x - startX
                    val dy = change.position.y - startY
                    lastTouchYFraction = (change.position.y / viewHeight).coerceIn(0f, 1f)

                    // Each axis arms independently from touch-down. Horizontal
                    // movement never lowers or bypasses the vertical threshold.
                    axis.onMove(dx, dy)
                    if (axis.verticalArmed) {
                        physicsEngine.updateDrag(axis.verticalPx / safeGapPx)
                    }
                    if (axis.horizontalArmed) {
                        if (spinTargetBead) {
                            physicsEngine.beadRotation.updateDragSpin(
                                beadNumber = touchedBeadNumber,
                                displacementPx = axis.horizontalPx,
                                beadRadiusPx = beadRadiusPx,
                                widthRatio = cutWidthRatio,
                            )
                        } else {
                            physicsEngine.updateHorizontalDrag(
                                displacementD = axis.horizontalPx / safeBeadDiameterPx,
                                touchYFraction = lastTouchYFraction,
                            )
                        }
                    }
                    if (axis.isDragging) {
                        change.consume()
                    } else if (change.isConsumed) {
                        canceled = true
                        break
                    }
                }
            } catch (e: CancellationException) {
                if (axis.verticalArmed) {
                    physicsEngine.updateDrag(0f)
                    physicsEngine.onDragEnd(0f)
                }
                if (axis.horizontalArmed) {
                    if (spinTargetBead) {
                        physicsEngine.beadRotation.cancelDragSpin()
                    } else {
                        physicsEngine.cancelHorizontalDrag()
                    }
                }
                throw e
            }

            if (axis.isDragging) {
                val inFlightBefore = physicsEngine.snapshot.inFlightBeads.size
                if (canceled) {
                    if (axis.verticalArmed) {
                        physicsEngine.updateDrag(0f)
                        physicsEngine.onDragEnd(0f)
                    }
                    if (axis.horizontalArmed) {
                        if (spinTargetBead) {
                            physicsEngine.beadRotation.cancelDragSpin()
                        } else {
                            physicsEngine.cancelHorizontalDrag()
                        }
                    }
                } else {
                    val velocity = tracker.calculateVelocity()
                    if (axis.verticalArmed) {
                        physicsEngine.onDragEnd(velocity.y / safeGapPx)
                    }
                    if (axis.horizontalArmed) {
                        if (spinTargetBead) {
                            physicsEngine.beadRotation.endDragSpin(
                                beadNumber = touchedBeadNumber,
                                velocityPxPerSec = velocity.x,
                                beadRadiusPx = beadRadiusPx,
                                widthRatio = cutWidthRatio,
                            )
                        } else {
                            physicsEngine.onHorizontalDragEnd(
                                velocityDPerSec = velocity.x / safeBeadDiameterPx,
                                touchYFraction = lastTouchYFraction,
                            )
                        }
                    }
                }
                if (axis.verticalArmed) {
                    val inFlightAfter = physicsEngine.snapshot.inFlightBeads
                    if (inFlightAfter.size > inFlightBefore && inFlightAfter.last().direction > 0) {
                        currentOnBeadLaunched()
                    }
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
