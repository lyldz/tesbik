package com.lyldz.tesbik.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lyldz.tesbik.data.BeadMaterial
import com.lyldz.tesbik.data.HapticsLevel
import com.lyldz.tesbik.data.SeriesMode
import com.lyldz.tesbik.data.TesbihUiState
import com.lyldz.tesbik.data.checkpointsForSeriesMode
import com.lyldz.tesbik.data.resolveSeriesModeTarget
import com.lyldz.tesbik.data.seriesModeLabel
import com.lyldz.tesbik.domain.RoundCheckpoints
import com.lyldz.tesbik.domain.TesbihatPhase
import com.lyldz.tesbik.domain.TesbihatPhases
import com.lyldz.tesbik.domain.TesbihRoundModel
import com.lyldz.tesbik.ui.theme.TesbihBeadSwatch
import com.lyldz.tesbik.ui.theme.TesbihTheme
import com.lyldz.tesbik.ui.theme.rememberReducedMotion
import kotlin.math.cos
import kotlin.math.sin

/**
 * Hand-drawn 24dp vector glyphs (core-only, no material-icons-extended).
 * Drawn in a 24x24 viewport with a consistent rounded stroke.
 */
internal enum class TesbihGlyph {
    Settings, SoundOn, SoundOff, Vibration, VibrationOff, Reset, Plus, Close, Trash, Check, ChevronRight,
    Tap, VolumeKeys, LeftHand, Contrast, ArabicText, Wear, Shield, KeepScreenOn,
}

@Composable
internal fun TesbihGlyphIcon(
    glyph: TesbihGlyph,
    tint: Color,
    modifier: Modifier = Modifier,
    strokeWidth: Dp = 1.9.dp,
) {
    Canvas(modifier = modifier) {
        val u = size.minDimension / 24f
        if (u <= 0f) return@Canvas
        val sw = (strokeWidth.toPx() / u).coerceAtLeast(1.1f)
        val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
        scale(scaleX = u, scaleY = u, pivot = Offset.Zero) {
            when (glyph) {
                TesbihGlyph.Settings -> {
                    drawCircle(tint, radius = 2.9f, center = Offset(12f, 12f), style = stroke)
                    drawCircle(tint, radius = 6.4f, center = Offset(12f, 12f), style = stroke)
                    for (k in 0 until 8) {
                        val a = Math.toRadians((k * 45).toDouble())
                        val dx = cos(a).toFloat()
                        val dy = sin(a).toFloat()
                        drawLine(
                            color = tint,
                            start = Offset(12f + dx * 7.2f, 12f + dy * 7.2f),
                            end = Offset(12f + dx * 9.5f, 12f + dy * 9.5f),
                            strokeWidth = sw,
                            cap = StrokeCap.Round,
                        )
                    }
                }

                TesbihGlyph.SoundOn, TesbihGlyph.SoundOff -> {
                    val speaker = Path().apply {
                        moveTo(3.0f, 9.2f)
                        lineTo(6.9f, 9.2f)
                        lineTo(11.3f, 5.0f)
                        lineTo(11.3f, 19.0f)
                        lineTo(6.9f, 14.8f)
                        lineTo(3.0f, 14.8f)
                        close()
                    }
                    drawPath(speaker, tint)
                    if (glyph == TesbihGlyph.SoundOn) {
                        drawArc(
                            color = tint,
                            startAngle = -42f,
                            sweepAngle = 84f,
                            useCenter = false,
                            topLeft = Offset(11.3f - 4.4f, 12f - 4.4f),
                            size = Size(8.8f, 8.8f),
                            style = stroke,
                        )
                        drawArc(
                            color = tint,
                            startAngle = -46f,
                            sweepAngle = 92f,
                            useCenter = false,
                            topLeft = Offset(11.3f - 7.5f, 12f - 7.5f),
                            size = Size(15.0f, 15.0f),
                            style = stroke,
                        )
                    } else {
                        // clear diagonal slash: sound off at a glance
                        drawLine(
                            color = tint,
                            start = Offset(3.8f, 3.8f),
                            end = Offset(20.2f, 20.2f),
                            strokeWidth = sw * 1.15f,
                            cap = StrokeCap.Round,
                        )
                    }
                }

                TesbihGlyph.Vibration, TesbihGlyph.VibrationOff -> {
                    drawRoundRect(
                        color = tint,
                        topLeft = Offset(8.6f, 4.0f),
                        size = Size(6.8f, 16f),
                        cornerRadius = CornerRadius(1.8f),
                        style = stroke,
                    )
                    drawLine(tint, Offset(5.6f, 8.2f), Offset(5.6f, 15.8f), strokeWidth = sw, cap = StrokeCap.Round)
                    drawLine(tint, Offset(3.2f, 10f), Offset(3.2f, 14f), strokeWidth = sw, cap = StrokeCap.Round)
                    drawLine(tint, Offset(18.4f, 8.2f), Offset(18.4f, 15.8f), strokeWidth = sw, cap = StrokeCap.Round)
                    drawLine(tint, Offset(20.8f, 10f), Offset(20.8f, 14f), strokeWidth = sw, cap = StrokeCap.Round)
                    if (glyph == TesbihGlyph.VibrationOff) {
                        // clear diagonal slash: haptics off at a glance
                        drawLine(
                            color = tint,
                            start = Offset(3.8f, 3.8f),
                            end = Offset(20.2f, 20.2f),
                            strokeWidth = sw * 1.15f,
                            cap = StrokeCap.Round,
                        )
                    }
                }

                TesbihGlyph.Reset -> {
                    val radius = 6.9f
                    drawArc(
                        color = tint,
                        startAngle = -35f,
                        sweepAngle = -292f,
                        useCenter = false,
                        topLeft = Offset(12f - radius, 12f - radius),
                        size = Size(radius * 2f, radius * 2f),
                        style = stroke,
                    )
                    val a = Math.toRadians(-35.0)
                    val px = 12f + (radius * cos(a)).toFloat()
                    val py = 12f + (radius * sin(a)).toFloat()
                    // tangent pointing in the arc's direction (counter-clockwise on screen)
                    val mx = sin(a).toFloat()
                    val my = -cos(a).toFloat()
                    val nx = -my
                    val ny = mx
                    drawLine(
                        tint,
                        Offset(px, py),
                        Offset(px - mx * 3.8f + nx * 2.1f, py - my * 3.8f + ny * 2.1f),
                        strokeWidth = sw,
                        cap = StrokeCap.Round,
                    )
                    drawLine(
                        tint,
                        Offset(px, py),
                        Offset(px - mx * 3.8f - nx * 2.1f, py - my * 3.8f - ny * 2.1f),
                        strokeWidth = sw,
                        cap = StrokeCap.Round,
                    )
                }

                TesbihGlyph.Plus -> {
                    drawLine(tint, Offset(12f, 5f), Offset(12f, 19f), strokeWidth = sw, cap = StrokeCap.Round)
                    drawLine(tint, Offset(5f, 12f), Offset(19f, 12f), strokeWidth = sw, cap = StrokeCap.Round)
                }

                TesbihGlyph.Close -> {
                    drawLine(tint, Offset(6f, 6f), Offset(18f, 18f), strokeWidth = sw, cap = StrokeCap.Round)
                    drawLine(tint, Offset(18f, 6f), Offset(6f, 18f), strokeWidth = sw, cap = StrokeCap.Round)
                }

                TesbihGlyph.Trash -> {
                    drawLine(tint, Offset(4.5f, 7f), Offset(19.5f, 7f), strokeWidth = sw, cap = StrokeCap.Round)
                    val handle = Path().apply {
                        moveTo(9.2f, 7f)
                        lineTo(9.6f, 4.6f)
                        lineTo(14.4f, 4.6f)
                        lineTo(14.8f, 7f)
                    }
                    drawPath(handle, tint, style = stroke)
                    val body = Path().apply {
                        moveTo(6.2f, 7f)
                        lineTo(7.2f, 20f)
                        lineTo(16.8f, 20f)
                        lineTo(17.8f, 7f)
                    }
                    drawPath(body, tint, style = stroke)
                    drawLine(tint, Offset(10f, 10.5f), Offset(10.4f, 16.5f), strokeWidth = sw, cap = StrokeCap.Round)
                    drawLine(tint, Offset(14f, 10.5f), Offset(13.6f, 16.5f), strokeWidth = sw, cap = StrokeCap.Round)
                }

                TesbihGlyph.Check -> {
                    val check = Path().apply {
                        moveTo(5f, 12.5f)
                        lineTo(9.8f, 17.2f)
                        lineTo(19f, 7.4f)
                    }
                    drawPath(check, tint, style = stroke)
                }

                TesbihGlyph.ChevronRight -> {
                    val chevron = Path().apply {
                        moveTo(9f, 5.5f)
                        lineTo(15.5f, 12f)
                        lineTo(9f, 18.5f)
                    }
                    drawPath(chevron, tint, style = stroke)
                }

                TesbihGlyph.Tap -> {
                    // Pointing hand with a tap ripple above the fingertip.
                    drawRoundRect(
                        color = tint,
                        topLeft = Offset(7.2f, 12.0f),
                        size = Size(11.2f, 8.6f),
                        cornerRadius = CornerRadius(3.4f, 3.4f),
                    )
                    drawRoundRect(
                        color = tint,
                        topLeft = Offset(9.7f, 7.2f),
                        size = Size(2.8f, 7.6f),
                        cornerRadius = CornerRadius(1.4f, 1.4f),
                    )
                    drawLine(
                        color = tint,
                        start = Offset(7.8f, 15.4f),
                        end = Offset(5.2f, 13.2f),
                        strokeWidth = sw * 1.15f,
                        cap = StrokeCap.Round,
                    )
                    drawArc(
                        color = tint,
                        startAngle = 200f,
                        sweepAngle = 140f,
                        useCenter = false,
                        topLeft = Offset(11.1f - 4.4f, 8.6f - 4.4f),
                        size = Size(8.8f, 8.8f),
                        style = stroke,
                    )
                }

                TesbihGlyph.VolumeKeys -> {
                    // Volume rocker with plus and minus marks.
                    drawRoundRect(
                        color = tint,
                        topLeft = Offset(8.4f, 2.6f),
                        size = Size(7.2f, 18.8f),
                        cornerRadius = CornerRadius(2.4f, 2.4f),
                        style = stroke,
                    )
                    drawLine(tint, Offset(10.3f, 7.3f), Offset(13.7f, 7.3f), strokeWidth = sw, cap = StrokeCap.Round)
                    drawLine(tint, Offset(12.0f, 5.6f), Offset(12.0f, 9.0f), strokeWidth = sw, cap = StrokeCap.Round)
                    drawLine(tint, Offset(10.3f, 16.7f), Offset(13.7f, 16.7f), strokeWidth = sw, cap = StrokeCap.Round)
                }

                TesbihGlyph.LeftHand -> {
                    // Open hand silhouette with thumb on the left.
                    drawRoundRect(
                        color = tint,
                        topLeft = Offset(6.4f, 10.6f),
                        size = Size(11.2f, 9.8f),
                        cornerRadius = CornerRadius(3.2f, 3.2f),
                    )
                    drawRoundRect(
                        color = tint,
                        topLeft = Offset(7.5f, 6.2f),
                        size = Size(2.2f, 7.0f),
                        cornerRadius = CornerRadius(1.1f, 1.1f),
                    )
                    drawRoundRect(
                        color = tint,
                        topLeft = Offset(10.8f, 4.9f),
                        size = Size(2.2f, 8.3f),
                        cornerRadius = CornerRadius(1.1f, 1.1f),
                    )
                    drawRoundRect(
                        color = tint,
                        topLeft = Offset(14.1f, 5.9f),
                        size = Size(2.2f, 7.3f),
                        cornerRadius = CornerRadius(1.1f, 1.1f),
                    )
                    drawLine(
                        color = tint,
                        start = Offset(6.8f, 14.4f),
                        end = Offset(4.0f, 12.0f),
                        strokeWidth = sw * 1.25f,
                        cap = StrokeCap.Round,
                    )
                }

                TesbihGlyph.Contrast -> {
                    // Half-filled disc: contrast / pure-black OLED theme.
                    drawArc(
                        color = tint,
                        startAngle = -90f,
                        sweepAngle = 180f,
                        useCenter = true,
                        topLeft = Offset(5f, 5f),
                        size = Size(14f, 14f),
                    )
                    drawCircle(tint, radius = 7f, center = Offset(12f, 12f), style = stroke)
                }

                TesbihGlyph.ArabicText -> {
                    // Minimal Arabic-style bowl letter with its dot below.
                    val body = Path().apply {
                        moveTo(4.3f, 11.0f)
                        quadraticTo(4.5f, 13.8f, 7.6f, 15.2f)
                        quadraticTo(12.2f, 17.2f, 16.2f, 14.6f)
                        quadraticTo(18.4f, 13.3f, 19.6f, 10.6f)
                    }
                    drawPath(body, tint, style = stroke)
                    drawCircle(tint, radius = 1.1f, center = Offset(10.6f, 19.1f))
                }

                TesbihGlyph.Wear -> {
                    // Bead outline with two surface scratches.
                    drawCircle(tint, radius = 6.8f, center = Offset(12f, 12f), style = stroke)
                    drawLine(tint, Offset(9.0f, 14.4f), Offset(11.7f, 11.5f), strokeWidth = sw, cap = StrokeCap.Round)
                    drawLine(tint, Offset(13.0f, 15.0f), Offset(15.0f, 12.5f), strokeWidth = sw, cap = StrokeCap.Round)
                }

                TesbihGlyph.Shield -> {
                    // Shield with a confirmation check: reset protection.
                    val shield = Path().apply {
                        moveTo(12f, 3.2f)
                        lineTo(19f, 5.8f)
                        lineTo(19f, 11.2f)
                        cubicTo(19f, 15.8f, 16f, 19.2f, 12f, 20.8f)
                        cubicTo(8f, 19.2f, 5f, 15.8f, 5f, 11.2f)
                        lineTo(5f, 5.8f)
                        close()
                    }
                    drawPath(shield, tint, style = stroke)
                    val check = Path().apply {
                        moveTo(8.8f, 12.0f)
                        lineTo(11.2f, 14.4f)
                        lineTo(15.4f, 9.7f)
                    }
                    drawPath(check, tint, style = stroke)
                }

                TesbihGlyph.KeepScreenOn -> {
                    // Display with a power symbol: keep the screen awake.
                    drawRoundRect(
                        color = tint,
                        topLeft = Offset(4.0f, 5.2f),
                        size = Size(16f, 13.6f),
                        cornerRadius = CornerRadius(2.4f, 2.4f),
                        style = stroke,
                    )
                    drawArc(
                        color = tint,
                        startAngle = -55f,
                        sweepAngle = 290f,
                        useCenter = false,
                        topLeft = Offset(12f - 3.2f, 12f - 3.2f),
                        size = Size(6.4f, 6.4f),
                        style = stroke,
                    )
                    drawLine(tint, Offset(12f, 7.0f), Offset(12f, 11.8f), strokeWidth = sw, cap = StrokeCap.Round)
                }
            }
        }
    }
}

/**
 * Left (or right in left-hand mode) control pane: 58% width, oversized high
 * contrast Turkish typography, >= 48dp touch targets and one-handed controls.
 */
@Composable
fun LeftControlPane(
    state: TesbihUiState,
    onOpenSettings: () -> Unit,
    onOpenZikirPicker: () -> Unit,
    onToggleSound: () -> Unit,
    onToggleHaptics: () -> Unit,
    onResetCounter: () -> Unit,
    onRequestResetConfirmation: () -> Unit,
    modifier: Modifier = Modifier,
    onUserInteraction: () -> Unit = {},
) {
    val palette = TesbihTheme.palette
    val reducedMotion = rememberReducedMotion()

    Column(
        modifier = modifier
            .fillMaxHeight()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp)
            .padding(top = 12.dp, bottom = 10.dp),
    ) {
        // Top: material + series chip -> settings sheet
        MaterialSeriesChip(
            material = state.material,
            seriesLabel = seriesModeLabel(state.seriesMode, state.customSeriesTarget),
            onClick = {
                onUserInteraction()
                onOpenSettings()
            },
            reducedMotion = reducedMotion,
        )
        Spacer(Modifier.height(8.dp))

        // Middle: Arabic hat, zikir name, giant counter, target + 33-block markers
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val isTesbihat = state.seriesMode == SeriesMode.TESBIHAT
            val tesbihatPhase = remember(state.counter, isTesbihat) {
                if (isTesbihat) TesbihatPhases.phaseForCounter(state.counter) else null
            }
            val displayZikir = tesbihatPhase?.zikir ?: state.activeZikir
            val arabicText: String = displayZikir.arabic
            if (state.showArabic && arabicText.isNotBlank()) {
                Text(
                    text = arabicText,
                    style = TextStyle(
                        fontSize = 27.sp,
                        lineHeight = 40.sp,
                        fontWeight = FontWeight.Medium,
                        color = palette.accent,
                        textAlign = TextAlign.Center,
                    ),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 2.dp)
                        .padding(bottom = 8.dp),
                )
            }

            ZikirNameButton(
                name = displayZikir.name,
                showHint = !isTesbihat,
                onClick = {
                    onUserInteraction()
                    onOpenZikirPicker()
                },
                reducedMotion = reducedMotion,
            )
            Spacer(Modifier.height(6.dp))

            CounterDisplay(
                counter = tesbihatPhase?.localCount ?: state.counter,
                reducedMotion = reducedMotion,
            )
            Spacer(Modifier.height(2.dp))

            val effectiveTarget = resolveSeriesModeTarget(
                zikir = state.activeZikir,
                mode = state.seriesMode,
                customSeriesTarget = state.customSeriesTarget,
            )
            RoundProgressSection(
                target = effectiveTarget,
                seriesMode = state.seriesMode,
                counter = state.counter,
                completedRounds = state.completedRounds,
                reducedMotion = reducedMotion,
            )
        }

        Spacer(Modifier.height(8.dp))

        // Bottom: thumb-zone controls (all >= 48dp)
        // Quiet monochrome icon row: [Ses] [Titreşim] [Ayarlar]
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MonochromeToggleIcon(
                glyph = if (state.soundEnabled) TesbihGlyph.SoundOn else TesbihGlyph.SoundOff,
                checked = state.soundEnabled,
                contentDescription = "Ses",
                stateLabel = if (state.soundEnabled) "Açık" else "Kapalı",
                onClick = {
                    onUserInteraction()
                    onToggleSound()
                },
                reducedMotion = reducedMotion,
            )
            val hapticsActive = state.hapticsLevel != HapticsLevel.OFF
            MonochromeToggleIcon(
                glyph = if (hapticsActive) TesbihGlyph.Vibration else TesbihGlyph.VibrationOff,
                checked = hapticsActive,
                contentDescription = "Titreşim",
                stateLabel = if (hapticsActive) "Açık" else "Kapalı",
                onClick = {
                    onUserInteraction()
                    onToggleHaptics()
                },
                reducedMotion = reducedMotion,
            )
            MonochromeIconButton(
                glyph = TesbihGlyph.Settings,
                contentDescription = "Ayarlar",
                onClick = {
                    onUserInteraction()
                    onOpenSettings()
                },
                reducedMotion = reducedMotion,
            )
        }
        Spacer(Modifier.height(8.dp))
        HoldToResetButton(
            onReset = onResetCounter,
            onRequestResetConfirmation = onRequestResetConfirmation,
            modifier = Modifier.fillMaxWidth(),
            resetProtectionEnabled = state.resetProtectionEnabled,
            onUserInteraction = onUserInteraction,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = if (state.resetProtectionEnabled) "1 sn basılı tut" else "Dokunarak sıfırla",
            style = TextStyle(
                fontSize = 15.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Normal,
                color = palette.textSecondary,
                textAlign = TextAlign.Center,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun rememberPressScale(
    interactionSource: MutableInteractionSource,
    reducedMotion: Boolean,
): Float {
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && !reducedMotion) 0.97f else 1f,
        animationSpec = tween(durationMillis = 120, easing = FastOutSlowInEasing),
        label = "pressScale",
    )
    return scale
}

@Composable
private fun MaterialSeriesChip(
    material: BeadMaterial,
    seriesLabel: String,
    onClick: () -> Unit,
    reducedMotion: Boolean,
) {
    val palette = TesbihTheme.palette
    val source = remember { MutableInteractionSource() }
    val scale = rememberPressScale(source, reducedMotion)
    val shape = RoundedCornerShape(14.dp)
    val measurer = rememberTextMeasurer()
    val label = "${material.shortName} · $seriesLabel"

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(shape)
            .background(palette.surface)
            .border(1.dp, palette.outline.copy(alpha = 0.72f), shape)
            .clickable(
                interactionSource = source,
                indication = LocalIndication.current,
                role = Role.Button,
                onClickLabel = "Ayarları aç",
                onClick = onClick,
            )
            .padding(horizontal = 8.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        val density = LocalDensity.current
        // 16sp when the full "Malzeme · Seri" label fits, 15sp on narrow panes.
        val textWidthPx = with(density) { (maxWidth - 15.dp - 7.dp).toPx() }.coerceAtLeast(1f)
        val labelStyle = TextStyle(fontWeight = FontWeight.SemiBold)
        val widthAt16 = measurer.measure(
            text = label,
            style = labelStyle.copy(fontSize = 16.sp),
            maxLines = 1,
            softWrap = false,
        ).size.width
        val labelSize = if (widthAt16 <= textWidthPx) 16.sp else 15.sp

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TesbihBeadSwatch(material = material, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(7.dp))
            Text(
                text = label,
                style = labelStyle.copy(
                    fontSize = labelSize,
                    lineHeight = 22.sp,
                    color = palette.textPrimary,
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ZikirNameButton(
    name: String,
    showHint: Boolean,
    onClick: () -> Unit,
    reducedMotion: Boolean,
) {
    val palette = TesbihTheme.palette
    val source = remember { MutableInteractionSource() }
    val scale = rememberPressScale(source, reducedMotion)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(12.dp))
            .clickable(
                interactionSource = source,
                indication = LocalIndication.current,
                role = Role.Button,
                onClickLabel = "Zikir seç",
                onClick = onClick,
            )
            .padding(vertical = 6.dp, horizontal = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        val availableDp = maxWidth.value
        val chars = name.length.coerceAtLeast(1)
        val isLong = chars > 22
        val fitSp = ((availableDp - 6f) / (chars * 0.60f)).coerceIn(17f, 32f)
        val nameSizeSp = if (isLong) 18f else fitSp

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = name,
                style = TextStyle(
                    fontSize = nameSizeSp.sp,
                    lineHeight = (nameSizeSp * 1.18f).sp,
                    fontWeight = FontWeight.Bold,
                    color = palette.textPrimary,
                    textAlign = TextAlign.Center,
                ),
                maxLines = if (isLong) 2 else 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (showHint) {
                Spacer(Modifier.height(2.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "Zikri değiştir",
                        style = TextStyle(
                            fontSize = 15.sp,
                            lineHeight = 20.sp,
                            fontWeight = FontWeight.Medium,
                            color = palette.textSecondary,
                        ),
                    )
                    Spacer(Modifier.width(2.dp))
                    TesbihGlyphIcon(
                        glyph = TesbihGlyph.ChevronRight,
                        tint = palette.accent,
                        modifier = Modifier.size(12.dp),
                        strokeWidth = 2.dp,
                    )
                }
            }
        }
    }
}

@Composable
private fun CounterDisplay(counter: Int, reducedMotion: Boolean) {
    val palette = TesbihTheme.palette
    val digits = counter.toString().length
    val sizeSp = when {
        digits <= 2 -> 88
        digits == 3 -> 84
        digits == 4 -> 68
        else -> 56
    }

    val pulse = remember { Animatable(1f) }
    var previous by remember { mutableIntStateOf(counter) }
    LaunchedEffect(counter) {
        if (counter != previous) {
            previous = counter
            if (!reducedMotion) {
                pulse.snapTo(1.035f)
                pulse.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 140, easing = FastOutSlowInEasing),
                )
            }
        }
    }

    Text(
        text = counter.toString(),
        style = TextStyle(
            fontSize = sizeSp.sp,
            lineHeight = (sizeSp * 1.04f).sp,
            fontWeight = FontWeight.Bold,
            color = palette.textPrimary,
            fontFeatureSettings = "tnum",
            letterSpacing = (-1).sp,
            textAlign = TextAlign.Center,
        ),
        maxLines = 1,
        softWrap = false,
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = pulse.value
                scaleY = pulse.value
            },
    )
}

@Composable
private fun RoundProgressSection(
    target: Int?,
    seriesMode: SeriesMode,
    counter: Int,
    completedRounds: Int,
    reducedMotion: Boolean,
) {
    val palette = TesbihTheme.palette
    val activeTarget = target?.takeIf { it > 0 }
    val isTesbihat = seriesMode == SeriesMode.TESBIHAT
    val tesbihatPhase = remember(counter, isTesbihat) {
        if (isTesbihat) TesbihatPhases.phaseForCounter(counter) else null
    }
    val checkpoints = remember(seriesMode, activeTarget, counter, completedRounds) {
        checkpointsForSeriesMode(seriesMode, activeTarget, counter, completedRounds)
    }
    val pulse = remember { Animatable(0f) }
    var lastCompleted by remember { mutableIntStateOf(completedRounds) }
    LaunchedEffect(completedRounds) {
        if (completedRounds > lastCompleted) {
            lastCompleted = completedRounds
            if (!reducedMotion) {
                pulse.snapTo(1f)
                pulse.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(durationMillis = 300, easing = FastOutSlowInEasing),
                )
            }
        } else {
            lastCompleted = completedRounds
        }
    }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        if (tesbihatPhase != null) {
            PhaseStatusRow(phase = tesbihatPhase, reducedMotion = reducedMotion)
        } else {
            Text(
                text = if (activeTarget != null) "/ $activeTarget" else "Serbest",
                style = TextStyle(
                    fontSize = 20.sp,
                    lineHeight = 26.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textSecondary,
                    fontFeatureSettings = "tnum",
                ),
            )
        }
        if (checkpoints.blocks > 0) {
            Spacer(Modifier.height(3.dp))
            CheckpointDiamonds(
                checkpoints = checkpoints,
                modifier = Modifier.graphicsLayer {
                    val p = pulse.value
                    scaleX = 1f + 0.18f * p
                    scaleY = 1f + 0.18f * p
                },
            )
        }
        Spacer(Modifier.height(2.dp))
        MilestoneFeedbackRow(
            target = activeTarget,
            seriesMode = seriesMode,
            counter = counter,
            completedRounds = completedRounds,
            checkpoints = checkpoints,
            pulse = pulse,
        )
    }
}

@Composable
private fun PhaseStatusRow(
    phase: TesbihatPhase,
    reducedMotion: Boolean,
) {
    val palette = TesbihTheme.palette
    val pulse = remember { Animatable(0f) }
    var lastPhaseIndex by remember { mutableIntStateOf(phase.phaseIndex) }
    LaunchedEffect(phase.phaseIndex) {
        if (phase.phaseIndex != lastPhaseIndex) {
            lastPhaseIndex = phase.phaseIndex
            if (!reducedMotion) {
                pulse.snapTo(1f)
                pulse.animateTo(
                    targetValue = 0f,
                    animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
                )
            } else {
                pulse.snapTo(0f)
            }
        }
    }

    Text(
        text = phase.statusLabel,
        style = TextStyle(
            fontSize = 20.sp,
            lineHeight = 26.sp,
            fontWeight = FontWeight.SemiBold,
            color = lerp(palette.textSecondary, palette.accent, pulse.value),
            fontFeatureSettings = "tnum",
            textAlign = TextAlign.Center,
        ),
        maxLines = 1,
        modifier = Modifier.graphicsLayer {
            val p = pulse.value
            scaleX = 1f + 0.10f * p
            scaleY = 1f + 0.10f * p
        },
    )
}

@Composable
private fun CheckpointDiamonds(
    checkpoints: RoundCheckpoints,
    modifier: Modifier = Modifier,
) {
    val palette = TesbihTheme.palette
    val blocks = checkpoints.blocks
    Canvas(
        modifier = modifier
            .size(width = (blocks * 22).dp, height = 18.dp)
            .semantics {
                contentDescription = if (checkpoints.glowing) {
                    "Bölüm göstergesi: $blocks / $blocks, tamamlandı"
                } else {
                    "Bölüm göstergesi: ${checkpoints.filled} / $blocks"
                }
            },
    ) {
        val step = 22.dp.toPx()
        val diamond = 11.dp.toPx()
        val cy = size.height / 2f
        val strokeW = 1.7.dp.toPx()
        for (i in 0 until blocks) {
            val cx = step * i + step / 2f
            val path = Path().apply {
                moveTo(cx, cy - diamond / 2f)
                lineTo(cx + diamond / 2f, cy)
                lineTo(cx, cy + diamond / 2f)
                lineTo(cx - diamond / 2f, cy)
                close()
            }
            if (i < checkpoints.filled) {
                if (checkpoints.glowing) {
                    val haloRadius = diamond * 1.55f
                    drawCircle(
                        brush = Brush.radialGradient(
                            0.00f to palette.accent.copy(alpha = 0.38f),
                            0.48f to palette.accent.copy(alpha = 0.14f),
                            1.00f to Color.Transparent,
                            center = Offset(cx, cy),
                            radius = haloRadius,
                        ),
                        radius = haloRadius,
                        center = Offset(cx, cy),
                    )
                }
                drawPath(path, color = palette.accent)
                val inner = Path().apply {
                    val r = diamond * 0.25f
                    moveTo(cx, cy - r)
                    lineTo(cx + r, cy)
                    lineTo(cx, cy + r)
                    lineTo(cx - r, cy)
                    close()
                }
                drawPath(
                    path = inner,
                    color = if (checkpoints.glowing) {
                        Color.White.copy(alpha = 0.32f)
                    } else {
                        palette.onAccent.copy(alpha = 0.20f)
                    },
                )
            } else {
                drawPath(
                    path,
                    color = palette.textSecondary.copy(alpha = 0.86f),
                    style = Stroke(width = strokeW, join = StrokeJoin.Round),
                )
            }
        }
    }
}

@Composable
private fun MilestoneFeedbackRow(
    target: Int?,
    seriesMode: SeriesMode,
    counter: Int,
    completedRounds: Int,
    checkpoints: RoundCheckpoints,
    pulse: Animatable<Float, androidx.compose.animation.core.AnimationVector1D>,
) {
    val palette = TesbihTheme.palette
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .height(26.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (completedRounds > 0) {
            val isTesbihat = seriesMode == SeriesMode.TESBIHAT
            val showBugunYuz = !isTesbihat &&
                target == TesbihRoundModel.IMAME_POSITION &&
                checkpoints.milestone100 &&
                counter <= 0
            val label = when {
                isTesbihat -> "Tesbihat tamamlandı · ${completedRounds}. tur"
                showBugunYuz -> "BUGÜN YÜZ"
                else -> "${completedRounds}. tur"
            }
            val desiredSp = when {
                showBugunYuz -> 15f
                isTesbihat -> 15f
                else -> 16f
            }
            val availablePx = with(density) { (maxWidth - 4.dp).toPx() }.coerceAtLeast(1f)
            val labelStyle = TextStyle(
                fontWeight = FontWeight.SemiBold,
                fontFeatureSettings = "tnum",
            )
            val measuredWidth = measurer.measure(
                text = label,
                style = labelStyle.copy(fontSize = desiredSp.sp),
                maxLines = 1,
                softWrap = false,
            ).size.width
            val fontSize = if (measuredWidth <= availablePx) {
                desiredSp.sp
            } else {
                (desiredSp * availablePx / measuredWidth).coerceAtLeast(11f).sp
            }
            Row(
                modifier = Modifier.padding(horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                if (target == TesbihRoundModel.IMAME_POSITION) {
                    // Subtle glowing dot reflecting completed 100 rounds.
                    Canvas(
                        modifier = Modifier
                            .size(9.dp)
                            .graphicsLayer {
                                val p = pulse.value
                                scaleX = 1f + 0.55f * p
                                scaleY = 1f + 0.55f * p
                            },
                    ) {
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val radius = size.minDimension / 2f
                        drawCircle(
                            brush = Brush.radialGradient(
                                0.00f to palette.accent.copy(alpha = 0.55f),
                                0.50f to palette.accent.copy(alpha = 0.24f),
                                1.00f to Color.Transparent,
                                center = center,
                                radius = radius,
                            ),
                            radius = radius,
                            center = center,
                        )
                        drawCircle(
                            color = palette.accent,
                            radius = radius * 0.42f,
                            center = center,
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    text = label,
                    style = TextStyle(
                        fontSize = fontSize,
                        lineHeight = 22.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = palette.accent,
                        fontFeatureSettings = "tnum",
                        textAlign = TextAlign.Center,
                        letterSpacing = if (showBugunYuz) 0.6.sp else 0.sp,
                    ),
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun MonochromeToggleIcon(
    glyph: TesbihGlyph,
    checked: Boolean,
    contentDescription: String,
    stateLabel: String,
    onClick: () -> Unit,
    reducedMotion: Boolean,
) {
    val palette = TesbihTheme.palette
    val source = remember { MutableInteractionSource() }
    val scale = rememberPressScale(source, reducedMotion)
    val shape = RoundedCornerShape(12.dp)
    val iconTint = if (checked) palette.textPrimary else palette.textSecondary.copy(alpha = 0.82f)

    Box(
        modifier = Modifier
            .size(48.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(14.dp))
            .toggleable(
                value = checked,
                interactionSource = source,
                indication = LocalIndication.current,
                role = Role.Switch,
                onValueChange = { onClick() },
            )
            .semantics {
                this.contentDescription = contentDescription
                stateDescription = stateLabel
            },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(shape)
                .background(
                    if (checked) palette.surfaceRaised.copy(alpha = 0.74f)
                    else palette.surface.copy(alpha = 0.42f),
                )
                .border(
                    width = 1.dp,
                    color = if (checked) palette.outline.copy(alpha = 0.82f)
                    else palette.outline.copy(alpha = 0.42f),
                    shape = shape,
                ),
            contentAlignment = Alignment.Center,
        ) {
            TesbihGlyphIcon(
                glyph = glyph,
                tint = iconTint,
                modifier = Modifier.size(19.dp),
                strokeWidth = 1.8.dp,
            )
        }
    }
}

@Composable
private fun MonochromeIconButton(
    glyph: TesbihGlyph,
    contentDescription: String,
    onClick: () -> Unit,
    reducedMotion: Boolean,
) {
    val palette = TesbihTheme.palette
    val source = remember { MutableInteractionSource() }
    val scale = rememberPressScale(source, reducedMotion)
    val shape = RoundedCornerShape(12.dp)

    Box(
        modifier = Modifier
            .size(48.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(14.dp))
            .clickable(
                interactionSource = source,
                indication = LocalIndication.current,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(shape)
                .background(palette.surface.copy(alpha = 0.42f))
                .border(1.dp, palette.outline.copy(alpha = 0.42f), shape),
            contentAlignment = Alignment.Center,
        ) {
            TesbihGlyphIcon(
                glyph = glyph,
                tint = palette.textPrimary,
                modifier = Modifier.size(19.dp),
                strokeWidth = 1.8.dp,
            )
        }
    }
}
