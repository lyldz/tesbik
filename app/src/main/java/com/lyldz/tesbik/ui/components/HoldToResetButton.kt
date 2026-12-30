package com.lyldz.tesbik.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lyldz.tesbik.ui.theme.LocalTesbihPalette
import com.lyldz.tesbik.ui.theme.rememberReducedMotion

/**
 * Reset control with an optional protection layer.
 *
 * Protection enabled (default): a 1 second physical hold fills the ring;
 * releasing early drains it back (<= 140 ms) without resetting. Completing the
 * hold, TalkBack activation/long-click or keyboard activation all open the
 * confirmation dialog instead of resetting directly. The primary accessibility
 * action is "Sıfırlama onayını aç" and the long-click semantic action cannot
 * bypass confirmation.
 *
 * Protection disabled: touch release, keyboard activation and semantic
 * click/long-click each run the reset command exactly once.
 *
 * No vibration is emitted here. The host plays the reset haptic only after the
 * reset actually happens and only through the HapticsLevel gate.
 */
@Composable
fun HoldToResetButton(
    onReset: () -> Unit,
    onRequestResetConfirmation: () -> Unit,
    modifier: Modifier = Modifier,
    resetProtectionEnabled: Boolean = true,
    holdDurationMillis: Int = 1000,
    onUserInteraction: () -> Unit = {},
) {
    val palette = LocalTesbihPalette.current
    val reducedMotion = rememberReducedMotion()
    val currentOnReset by rememberUpdatedState(onReset)
    val currentOnConfirm by rememberUpdatedState(onRequestResetConfirmation)
    val currentProtection by rememberUpdatedState(resetProtectionEnabled)
    val currentOnInteraction by rememberUpdatedState(onUserInteraction)

    val primaryActionLabel = resetPrimaryActionLabel(resetProtectionEnabled)

    var pressed by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    var completed by remember { mutableStateOf(false) }
    val progress = remember { Animatable(0f) }

    val dispatchTrigger: (ResetTrigger) -> Unit = { trigger ->
        currentOnInteraction()
        when (decideResetAction(currentProtection, trigger)) {
            ResetDisposition.RESET_NOW -> currentOnReset()
            ResetDisposition.REQUEST_CONFIRMATION -> currentOnConfirm()
        }
    }

    // Keep the ring as functional progress feedback; when the system animation
    // scale is 0 the drain-back collapses to an instant snap. Protection off
    // never auto-completes the hold: release runs the tap reset exactly once.
    LaunchedEffect(pressed) {
        if (pressed) {
            completed = false
            if (currentProtection) {
                progress.snapTo(0f)
                progress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = holdDurationMillis, easing = LinearEasing),
                )
                if (progress.value >= 1f && !completed) {
                    completed = true
                    dispatchTrigger(ResetTrigger.LONG_PRESS_COMPLETE)
                    progress.snapTo(0f)
                }
            } else {
                progress.snapTo(0f)
            }
        } else {
            if (completed) {
                progress.snapTo(0f)
                completed = false
            } else {
                progress.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(
                        durationMillis = if (reducedMotion) 0 else 140,
                        easing = FastOutSlowInEasing,
                    ),
                )
            }
        }
    }

    val pressScale by animateFloatAsState(
        targetValue = if (pressed && !reducedMotion) 0.975f else 1f,
        animationSpec = tween(durationMillis = 120, easing = FastOutSlowInEasing),
        label = "holdResetPressScale",
    )

    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .clip(shape)
            .background(palette.surface.copy(alpha = 0.78f))
            .border(
                width = if (focused) 2.dp else 1.dp,
                color = when {
                    focused -> palette.accent
                    pressed -> palette.outline.copy(alpha = 0.95f)
                    else -> palette.outline.copy(alpha = 0.65f)
                },
                shape = shape,
            )
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .onKeyEvent { event ->
                if (event.key == Key.Enter || event.key == Key.Spacebar || event.key == Key.DirectionCenter) {
                    if (event.type == KeyEventType.KeyUp) {
                        dispatchTrigger(ResetTrigger.KEYBOARD)
                    }
                    true
                } else {
                    false
                }
            }
            .semantics {
                role = Role.Button
                stateDescription = when {
                    pressed -> "Basılı tutuluyor"
                    currentProtection -> "Sıfırlamak için bir saniye basılı tutun"
                    else -> "Sıfırlamak için dokunun"
                }
                onClick(label = primaryActionLabel) {
                    dispatchTrigger(ResetTrigger.SEMANTIC_CLICK)
                    true
                }
                onLongClick(label = primaryActionLabel) {
                    dispatchTrigger(ResetTrigger.SEMANTIC_LONG_CLICK)
                    true
                }
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    currentOnInteraction()
                    pressed = true
                    val up = waitForUpOrCancellation()
                    if (up != null) up.consume()
                    pressed = false
                    if (up != null && !currentProtection) {
                        dispatchTrigger(ResetTrigger.TAP)
                    }
                }
            }
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
    ) {
        Box(modifier = Modifier.size(28.dp), contentAlignment = Alignment.Center) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val ringWidth = 2.2.dp.toPx()
                val inset = ringWidth / 2f + 0.6.dp.toPx()
                val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
                val topLeft = Offset(inset, inset)
                drawArc(
                    color = palette.outline.copy(alpha = 0.85f),
                    startAngle = -90f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = ringWidth, cap = StrokeCap.Round),
                )
                val value = progress.value
                if (value > 0.001f) {
                    drawArc(
                        color = palette.accent,
                        startAngle = -90f,
                        sweepAngle = 360f * value,
                        useCenter = false,
                        topLeft = topLeft,
                        size = arcSize,
                        style = Stroke(width = ringWidth + 0.8.dp.toPx(), cap = StrokeCap.Round),
                    )
                }
            }
            TesbihGlyphIcon(
                glyph = TesbihGlyph.Reset,
                tint = palette.textPrimary,
                modifier = Modifier.size(14.dp),
                strokeWidth = 2.1.dp,
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = "Sıfırla",
            style = TextStyle(
                fontSize = 16.sp,
                lineHeight = 22.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.textPrimary,
            ),
            maxLines = 1,
            softWrap = false,
        )
    }
}
