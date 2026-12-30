package com.lyldz.tesbik.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lyldz.tesbik.data.HapticsLevel
import com.lyldz.tesbik.ui.theme.LocalTesbihPalette
import com.lyldz.tesbik.ui.theme.rememberReducedMotion

/**
 * Hold-to-reset control. A 1 second press fills a circular ring around the
 * reset glyph; releasing early drains it back (<= 140 ms) without resetting.
 * The daily total is never touched by this action.
 *
 * TalkBack users get an explicit semantic click action so the hold gesture is
 * not an accessibility trap.
 */
@Composable
fun HoldToResetButton(
    onReset: () -> Unit,
    modifier: Modifier = Modifier,
    holdDurationMillis: Int = 1000,
    hapticsLevel: HapticsLevel = HapticsLevel.STRONG,
    onUserInteraction: () -> Unit = {},
) {
    val palette = LocalTesbihPalette.current
    val reducedMotion = rememberReducedMotion()
    val haptic = LocalHapticFeedback.current
    val currentOnReset by rememberUpdatedState(onReset)
    val currentHapticsLevel by rememberUpdatedState(hapticsLevel)
    val currentOnInteraction by rememberUpdatedState(onUserInteraction)

    var pressed by remember { mutableStateOf(false) }
    var completed by remember { mutableStateOf(false) }
    val progress = remember { Animatable(0f) }

    // Keep the ring as functional progress feedback; when the system animation
    // scale is 0 the drain-back collapses to an instant snap.
    LaunchedEffect(pressed) {
        if (pressed) {
            completed = false
            progress.snapTo(0f)
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = holdDurationMillis, easing = LinearEasing),
            )
            if (progress.value >= 1f && !completed) {
                completed = true
                if (currentHapticsLevel != HapticsLevel.OFF) {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                }
                currentOnReset()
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
                width = 1.dp,
                color = if (pressed) palette.outline.copy(alpha = 0.95f)
                else palette.outline.copy(alpha = 0.65f),
                shape = shape,
            )
            .semantics {
                role = Role.Button
                stateDescription = if (pressed) "Basılı tutuluyor" else "Sıfırlamak için bir saniye basılı tutun"
                onClick(label = "Sıfırla") {
                    currentOnReset()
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
