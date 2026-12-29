package com.lyldz.tesbik.ui.canvas

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.withFrameNanos
import com.lyldz.tesbik.physics.InFlightBead
import com.lyldz.tesbik.physics.PhysicsEvent
import com.lyldz.tesbik.physics.PhysicsSnapshot
import com.lyldz.tesbik.physics.TesbihPhysicsEngine
import com.lyldz.tesbik.ui.theme.TesbihPalette
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Bead diameter as a fraction of the full screen width (~24% => 6-7 beads visible). */
const val BEAD_DIAMETER_SCREEN_FRACTION = 0.24f

/** Exposed silk-thread gap between the upper and lower bead groups, in bead diameters. */
const val BEAD_OPEN_GAP_RATIO = TesbihPhysicsEngine.GAP_TO_DIAMETER_RATIO

/**
 * Finger travel that moves the active bead 1:1 from its seat in one group to
 * the other group: open gap (1.70 D) plus the bead's own diameter (1.00 D).
 */
const val BEAD_STEP_TRAVEL_RATIO = 1f + BEAD_OPEN_GAP_RATIO

private const val MAX_FRAME_DT_SEC = TesbihPhysicsEngine.MAX_DT_SEC
private const val DRAG_EPSILON = 0.001f

/**
 * Draw-phase only continuation state. It lets a bead that was being dragged
 * (rendered from `snapshot.dragProgress`) hand over seamlessly to the
 * engine-spawned in-flight bead (which always starts at progress 0) so the
 * release never pops backwards.
 */
private class StrandVisualState {
    var pendingBeam: Boolean = false
    var pendingStart: Float = 0f
    var pendingDir: Int = 0
    var continuationId: Long? = null
    var continuationStart: Float = 0f
    val seenIds: HashSet<Long> = HashSet()
}

private data class StrandBead(
    val x: Float,
    val y: Float,
    val seed: Int,
    val hasDurak: Boolean,
)

/**
 * 60-120 fps procedural tesbih strand.
 *
 * The frame loop steps [physicsEngine] with `withFrameNanos` and forwards the
 * resulting events to the ViewModel. Drawing reads `physicsEngine.snapshot`
 * directly inside the Canvas draw lambda; a per-frame `Long` state read in the
 * draw scope invalidates only the draw phase, so the rest of the screen never
 * recomposes per frame.
 */
@Composable
fun TesbihBeadCanvas(
    physicsEngine: TesbihPhysicsEngine,
    palette: TesbihPalette,
    beadDiameterPx: Float,
    onPhysicsEvents: (List<PhysicsEvent>) -> Unit,
    modifier: Modifier = Modifier,
) {
    val currentOnEvents by rememberUpdatedState(onPhysicsEvents)
    val frameTick = remember { mutableLongStateOf(0L) }
    val visualState = remember(physicsEngine) { StrandVisualState() }

    LaunchedEffect(physicsEngine) {
        var lastNanos = withFrameNanos { it }
        while (true) {
            val nowNanos = withFrameNanos { it }
            val dtSec = ((nowNanos - lastNanos).toFloat() / 1_000_000_000f)
                .coerceIn(0f, MAX_FRAME_DT_SEC)
            lastNanos = nowNanos
            if (dtSec > 0f) {
                val events = physicsEngine.step(dtSec)
                if (events.isNotEmpty()) currentOnEvents(events)
            }
            // Read only in the draw lambda (see below) -> draw-phase invalidation only.
            frameTick.longValue = nowNanos
        }
    }

    Canvas(modifier = modifier) {
        // Draw-phase state read: schedules the next draw without recomposition.
        @Suppress("UNUSED_VARIABLE")
        val tick = frameTick.longValue
        drawStrand(
            snapshot = physicsEngine.snapshot,
            engine = physicsEngine,
            palette = palette,
            requestedDiameterPx = beadDiameterPx,
            visual = visualState,
        )
    }
}

private fun DrawScope.drawStrand(
    snapshot: PhysicsSnapshot,
    engine: TesbihPhysicsEngine,
    palette: TesbihPalette,
    requestedDiameterPx: Float,
    visual: StrandVisualState,
) {
    val w = size.width
    val h = size.height
    if (w <= 1f || h <= 1f) return

    val d = min(requestedDiameterPx, w * 0.62f).coerceAtLeast(8f)
    val r = d * 0.5f
    val openGap = d * BEAD_OPEN_GAP_RATIO
    val cx = w * 0.5f
    val gapCenterY = h * 0.47f
    val gapTop = gapCenterY - openGap * 0.5f
    val gapBottom = gapCenterY + openGap * 0.5f

    val upperRecoilPx = snapshot.upperRecoilDp.dp.toPx()
    val lowerRecoilPx = snapshot.lowerRecoilDp.dp.toPx()
    val target = snapshot.target?.takeIf { it > 0 }
    val counter = snapshot.counter.coerceAtLeast(0)

    // ---- bead numbering along the strand ---------------------------------
    // Upper slot 0 (nearest the gap) is the next bead to be counted; lower
    // slot 0 is the most recently counted bead. Finite series wrap cyclically
    // so the visible column is always full; Serbest just counts on.
    fun upperNumber(index: Int): Int = if (target != null) {
        Math.floorMod(counter + index, target) + 1
    } else {
        counter + 1 + index
    }

    fun lowerNumber(index: Int): Int = if (target != null) {
        Math.floorMod(counter - 1 - index, target) + 1
    } else {
        counter - index
    }

    // +4 spare slots keep both columns full while recoil / queued flights shift the strand.
    val upperCount = (((gapTop + r) / d).toInt() + 4).coerceIn(3, 24)
    val lowerCount = (((h - gapBottom + r) / d).toInt() + 4).coerceIn(3, 24)

    fun findUpperSlot(number: Int): Int? {
        for (i in 0 until upperCount) {
            if (upperNumber(i) == number) return i
        }
        return null
    }

    fun findLowerSlot(number: Int): Int? {
        for (j in 0 until lowerCount) {
            if (lowerNumber(j) == number) return j
        }
        return null
    }

    // ---- drag / release continuation bookkeeping --------------------------
    val sawDrag = snapshot.isDragging
    val dragSigned = if (abs(snapshot.dragProgress) > DRAG_EPSILON) {
        snapshot.dragProgress.coerceIn(-1f, 1f)
    } else {
        0f
    }
    val dragDir = if (dragSigned > 0f) 1 else if (dragSigned < 0f) -1 else 0

    if (sawDrag) {
        if (dragDir != 0) {
            visual.pendingBeam = true
            visual.pendingStart = abs(dragSigned)
            visual.pendingDir = dragDir
        } else {
            visual.pendingBeam = false
        }
        visual.continuationId = null
    } else if (visual.pendingBeam) {
        for (b in snapshot.inFlightBeads) {
            if (!visual.seenIds.contains(b.id) && b.direction == visual.pendingDir) {
                visual.continuationId = b.id
                visual.continuationStart = visual.pendingStart
                break
            }
        }
        visual.pendingBeam = false
    }

    val currentIds = HashSet<Long>(snapshot.inFlightBeads.size * 2 + 1)
    for (b in snapshot.inFlightBeads) currentIds.add(b.id)
    val continuationId = visual.continuationId
    if (continuationId != null && !currentIds.contains(continuationId)) {
        visual.continuationId = null
    }
    visual.seenIds.clear()
    visual.seenIds.addAll(currentIds)

    fun visualProgress(bead: InFlightBead): Float {
        val p = bead.progress.coerceIn(0f, 1f)
        return if (bead.id == visual.continuationId && visual.continuationStart > DRAG_EPSILON) {
            val start = visual.continuationStart.coerceIn(0f, 1f)
            start + (1f - start) * p
        } else {
            p
        }
    }

    // Bead number of the bead currently steered by the finger (mirrors the
    // engine's own numbering so hiding / durak / landing stay in sync).
    val dragNumber: Int = if (dragDir == 0) {
        0
    } else if (dragDir > 0) {
        val pendingDown = snapshot.inFlightBeads.count { it.direction > 0 }
        if (target != null) ((counter + pendingDown) % target) + 1
        else counter + pendingDown + 1
    } else {
        val pendingUp = snapshot.inFlightBeads.count { it.direction < 0 }
        if (counter > 0) (counter - pendingUp).coerceAtLeast(1)
        else ((target ?: 0) - pendingUp).coerceAtLeast(0)
    }

    // Total vertical scroll of the stationary groups: each active step pulls
    // the strand down (or up) by one bead diameter.
    var totalShift = 0f
    for (b in snapshot.inFlightBeads) {
        totalShift += b.direction * visualProgress(b) * d
    }
    if (dragDir != 0) totalShift += dragSigned * d
    totalShift = totalShift.coerceIn(-4f * d, 4f * d)

    val hiddenUpper = HashSet<Int>()
    val hiddenLower = HashSet<Int>()
    for (b in snapshot.inFlightBeads) {
        if (b.direction > 0) hiddenUpper.add(b.beadNumber) else hiddenLower.add(b.beadNumber)
    }
    if (dragDir > 0) hiddenUpper.add(dragNumber)
    if (dragDir < 0) hiddenLower.add(dragNumber)

    // ---- collect stationary beads and their durak rings --------------------
    val beads = ArrayList<StrandBead>(upperCount + lowerCount + 4)
    val ringPositions = ArrayList<Offset>(4)

    for (i in 0 until upperCount) {
        val number = upperNumber(i)
        if (hiddenUpper.contains(number)) continue
        val y = gapTop - r - i * d + totalShift + upperRecoilPx
        if (y + r * 1.6f < 0f || y - r * 1.6f > h) continue
        val hasDurak = number > 0 && engine.shouldShowDurakAfter(number)
        beads.add(StrandBead(cx, y, number, hasDurak))
        if (hasDurak) ringPositions.add(Offset(cx, y - r))
    }
    for (j in 0 until lowerCount) {
        val number = lowerNumber(j)
        if (hiddenLower.contains(number)) continue
        val y = gapBottom + r + j * d + totalShift + lowerRecoilPx
        if (y + r * 1.6f < 0f || y - r * 1.6f > h) continue
        val hasDurak = number > 0 && engine.shouldShowDurakAfter(number)
        beads.add(StrandBead(cx, y, number, hasDurak))
        if (hasDurak) ringPositions.add(Offset(cx, y - r))
    }

    // ---- collect moving beads (engine in-flight + finger-held bead) --------
    val movingBeads = ArrayList<StrandBead>(snapshot.inFlightBeads.size + 1)
    val movingRings = ArrayList<Offset>(2)

    for (b in snapshot.inFlightBeads) {
        val v = visualProgress(b)
        val baseY = if (b.direction >= 0) {
            val slot = findUpperSlot(b.beadNumber)
            if (slot != null) gapTop - r - slot * d else gapTop - r
        } else {
            val slot = findLowerSlot(b.beadNumber)
            if (slot != null) gapBottom + r + slot * d else gapBottom + r
        }
        val y = baseY + totalShift + b.direction * v * openGap
        movingBeads.add(StrandBead(cx, y, b.beadNumber, b.hasDurakAfter))
        if (b.hasDurakAfter) movingRings.add(Offset(cx, y - r))
    }
    if (dragDir != 0) {
        val baseY = if (dragDir > 0) {
            val slot = findUpperSlot(dragNumber)
            if (slot != null) gapTop - r - slot * d else gapTop - r
        } else {
            val slot = findLowerSlot(dragNumber)
            if (slot != null) gapBottom + r + slot * d else gapBottom + r
        }
        val y = baseY + totalShift + dragSigned * openGap
        val hasDurak = dragNumber > 0 && engine.shouldShowDurakAfter(dragNumber)
        movingBeads.add(StrandBead(cx, y, dragNumber, hasDurak))
        if (hasDurak) movingRings.add(Offset(cx, y - r))
    }

    // ---- paint -------------------------------------------------------------
    // 0) soft ambient lift around the exposed silk gap
    val glowRadius = r * 2.3f
    drawCircle(
        brush = Brush.radialGradient(
            0.0f to palette.beadLight.copy(alpha = 0.13f),
            0.42f to palette.threadBase.copy(alpha = 0.06f),
            1.0f to Color.Transparent,
            center = Offset(cx, gapCenterY + r * 0.1f),
            radius = glowRadius,
        ),
        radius = glowRadius,
        center = Offset(cx, gapCenterY + r * 0.1f),
    )

    // 1) taut braided silk thread across the gap
    drawSilkThread(cx, gapTop, gapBottom, r, d, palette)

    // 2) drop shadows first so no bead ever casts onto its neighbour
    for (b in beads) drawBeadShadow(b.x, b.y, r)
    for (b in movingBeads) drawBeadShadow(b.x, b.y, r)

    // 3) bead bodies (layered radial gradients + veins + AO + rim + glints)
    for (b in beads) drawBeadBody(b.x, b.y, r, palette, b.seed)
    for (b in movingBeads) drawBeadBody(b.x, b.y, r, palette, b.seed)

    // 4) horizontal metallic durak rings on top of the bead seams
    for (p in ringPositions) drawDurakRing(p.x, p.y, d, palette)
    for (p in movingRings) drawDurakRing(p.x, p.y, d, palette)

    // 5) soft vignette at the top and bottom edges + lateral blend into the backdrop
    drawRect(
        brush = Brush.verticalGradient(
            0.00f to Color.Black.copy(alpha = 0.68f),
            0.09f to Color.Black.copy(alpha = 0.36f),
            0.22f to Color.Transparent,
            0.78f to Color.Transparent,
            0.91f to Color.Black.copy(alpha = 0.38f),
            1.00f to Color.Black.copy(alpha = 0.72f),
        ),
        topLeft = Offset.Zero,
        size = Size(w, h),
    )
    drawRect(
        brush = Brush.horizontalGradient(
            0.00f to palette.background.copy(alpha = 0.55f),
            0.12f to Color.Transparent,
            0.88f to Color.Transparent,
            1.00f to palette.background.copy(alpha = 0.55f),
        ),
        topLeft = Offset.Zero,
        size = Size(w, h),
    )
}

// ---------------------------------------------------------------------------
// Silk thread
// ---------------------------------------------------------------------------

private fun DrawScope.drawSilkThread(
    cx: Float,
    gapTop: Float,
    gapBottom: Float,
    r: Float,
    d: Float,
    palette: TesbihPalette,
) {
    val gapCenter = (gapTop + gapBottom) * 0.5f
    val openGap = gapBottom - gapTop
    // Extend well past the gap: the bead columns shift up to one (or a queue of)
    // bead diameters while dragging/flinging, and the thread must stay behind them.
    val y0 = gapTop - d * 1.55f
    val y1 = gapBottom + d * 1.55f
    val cordW = d * 0.095f
    val span = y1 - y0
    if (span <= 1f || openGap <= 1f) return

    // Taut, slightly diagonal silk: the lean lives across the exposed gap so it
    // reads clearly between the two bead groups, with a barely-there twist.
    fun xAt(t: Float): Float {
        val y = y0 + span * t
        val centered = (y - gapCenter) / openGap
        return cx + centered * r * 0.40f + sin(centered * Math.PI.toFloat() * 1.15f) * r * 0.045f
    }

    val steps = 26
    val centerPath = Path()
    for (i in 0..steps) {
        val t = i / steps.toFloat()
        val x = xAt(t)
        val y = y0 + span * t
        if (i == 0) centerPath.moveTo(x, y) else centerPath.lineTo(x, y)
    }

    // 1) soft cast shadow on the background, shifted down-right
    translate(left = cordW * 0.46f, top = cordW * 0.36f) {
        drawPath(
            path = centerPath,
            color = Color.Black.copy(alpha = 0.12f),
            style = Stroke(width = cordW * 2.15f, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        drawPath(
            path = centerPath,
            color = Color.Black.copy(alpha = 0.20f),
            style = Stroke(width = cordW * 1.55f, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        drawPath(
            path = centerPath,
            color = Color.Black.copy(alpha = 0.32f),
            style = Stroke(width = cordW * 1.10f, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }

    // 2) cylindrical cord body: dark base, mid tone, sheen towards the light
    drawPath(
        path = centerPath,
        color = palette.threadShadow,
        style = Stroke(width = cordW, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
    translate(left = -cordW * 0.07f, top = -cordW * 0.03f) {
        drawPath(
            path = centerPath,
            color = palette.threadBase,
            style = Stroke(width = cordW * 0.82f, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
    translate(left = -cordW * 0.16f, top = -cordW * 0.06f) {
        drawPath(
            path = centerPath,
            color = palette.threadHighlight.copy(alpha = 0.28f),
            style = Stroke(width = cordW * 0.38f, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }

    // 3) diagonal braid grooves + parallel silk highlights over the region that
    //    can ever be exposed by the moving bead groups
    val grooveStartY = gapTop - d * 1.15f
    val grooveEndY = gapBottom + d * 1.15f
    val tStart = ((grooveStartY - y0) / span).coerceIn(0.02f, 0.98f)
    val tEnd = ((grooveEndY - y0) / span).coerceIn(0.02f, 0.98f)
    val twistStep = cordW * 0.74f
    val visibleLen = span * (tEnd - tStart)
    val twistCount = (visibleLen / twistStep).toInt().coerceIn(4, 64)
    val tilt = 0.62f
    val halfLen = cordW * 0.43f
    val dx = cos(tilt) * halfLen
    val dy = sin(tilt) * halfLen
    val grooveW = d * 0.016f
    val sheenW = d * 0.014f
    for (i in 0..twistCount) {
        val t = tStart + (tEnd - tStart) * (i / twistCount.toFloat())
        val x = xAt(t)
        val y = y0 + span * t
        drawLine(
            color = palette.threadShadow.copy(alpha = 0.64f),
            start = Offset(x - dx, y - dy),
            end = Offset(x + dx, y + dy),
            strokeWidth = grooveW,
            cap = StrokeCap.Round,
        )
        val t2 = t + (tEnd - tStart) / (twistCount * 2f)
        if (t2 <= tEnd) {
            val x2 = xAt(t2)
            val y2 = y0 + span * t2
            drawLine(
                color = palette.threadHighlight.copy(alpha = 0.55f),
                start = Offset(x2 - dx * 0.9f, y2 - dy * 0.9f),
                end = Offset(x2 + dx * 0.9f, y2 + dy * 0.9f),
                strokeWidth = sheenW,
                cap = StrokeCap.Round,
            )
        }
    }

    // 4) continuous soft sheen down the light side
    val sheenPath = Path()
    for (i in 0..steps) {
        val t = i / steps.toFloat()
        val x = xAt(t) - cordW * 0.20f
        val y = y0 + span * t
        if (i == 0) sheenPath.moveTo(x, y) else sheenPath.lineTo(x, y)
    }
    drawPath(
        path = sheenPath,
        brush = Brush.verticalGradient(
            0.00f to Color.Transparent,
            0.20f to palette.threadHighlight.copy(alpha = 0.68f),
            0.52f to palette.threadHighlight.copy(alpha = 0.40f),
            0.82f to palette.threadHighlight.copy(alpha = 0.58f),
            1.00f to Color.Transparent,
            startY = y0,
            endY = y1,
        ),
        style = Stroke(width = cordW * 0.20f, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
}

// ---------------------------------------------------------------------------
// Procedural 3D bead
// ---------------------------------------------------------------------------

private fun DrawScope.drawBeadShadow(cx: Float, cy: Float, r: Float) {
    val sx = cx + r * 0.10f
    val sy = cy + r * 0.18f
    val rad = r * 1.30f
    drawCircle(
        brush = Brush.radialGradient(
            0.00f to Color.Black.copy(alpha = 0.50f),
            0.52f to Color.Black.copy(alpha = 0.27f),
            0.80f to Color.Black.copy(alpha = 0.09f),
            1.00f to Color.Transparent,
            center = Offset(sx, sy),
            radius = rad,
        ),
        radius = rad,
        center = Offset(sx, sy),
    )
}

private fun DrawScope.drawBeadBody(
    cx: Float,
    cy: Float,
    r: Float,
    palette: TesbihPalette,
    seed: Int,
) {
    val rTone = hash01(seed, 11)
    val rVeinA = hash01(seed, 23)
    val rVeinB = hash01(seed, 37)
    val rVeinC = hash01(seed, 53)
    val oval = Path().apply { addOval(Rect(cx - r, cy - r, cx + r, cy + r)) }

    clipPath(oval) {
        // 1) deep body: multi-stop radial gradient with key light from upper-left
        drawCircle(
            brush = Brush.radialGradient(
                0.00f to palette.beadHighlight,
                0.17f to palette.beadLight,
                0.44f to palette.beadMid,
                0.76f to palette.beadCore,
                0.94f to palette.beadDeep,
                1.00f to palette.beadShadow,
                center = Offset(cx - r * 0.34f, cy - r * 0.40f),
                radius = r * 1.62f,
            ),
            radius = r,
            center = Offset(cx, cy),
        )

        // 2) deterministic tone drift (very slight, never factory-identical)
        val toneColor = if (rTone > 0.5f) palette.beadToneWarm else palette.beadToneCool
        val toneAlpha = 0.035f + 0.065f * abs(rTone - 0.5f) * 2f
        drawCircle(
            color = toneColor.copy(alpha = toneAlpha),
            radius = r,
            center = Offset(cx, cy),
        )
        drawCircle(
            color = if (rTone > 0.5f) palette.beadToneCool.copy(alpha = 0.035f)
            else palette.beadToneWarm.copy(alpha = 0.035f),
            radius = r,
            center = Offset(cx + r * 0.10f, cy + r * 0.12f),
        )

        // 3) organic vein / band variation driven by the bead index
        if (palette.veinStrength > 0.01f) {
            val lean = -34f + rVeinA * 68f
            rotate(degrees = lean, pivot = Offset(cx, cy)) {
                val y0 = cy + (rVeinB - 0.5f) * r * 0.50f
                val vein = Path().apply {
                    moveTo(cx - r * 1.08f, y0 + r * 0.12f)
                    cubicTo(
                        cx - r * 0.46f, y0 - r * (0.28f + 0.22f * rVeinA),
                        cx + r * 0.34f, y0 + r * (0.30f + 0.20f * rVeinC),
                        cx + r * 1.08f, y0 - r * 0.10f,
                    )
                }
                drawPath(
                    path = vein,
                    brush = Brush.linearGradient(
                        0.00f to palette.beadVein.copy(alpha = 0f),
                        0.22f to palette.beadVein.copy(alpha = 0.44f * palette.veinStrength),
                        0.66f to palette.beadVein.copy(alpha = 0.30f * palette.veinStrength),
                        1.00f to palette.beadVein.copy(alpha = 0f),
                        start = Offset(cx - r, y0),
                        end = Offset(cx + r, y0),
                    ),
                    style = Stroke(width = r * (0.085f + 0.075f * rVeinB), cap = StrokeCap.Round),
                )
                if (rVeinC > 0.32f) {
                    val y1 = cy + (0.5f - rVeinB) * r * 0.82f
                    val vein2 = Path().apply {
                        moveTo(cx - r * 1.02f, y1 - r * 0.08f)
                        cubicTo(
                            cx - r * 0.32f, y1 + r * 0.24f,
                            cx + r * 0.28f, y1 - r * 0.28f,
                            cx + r * 1.02f, y1 + r * 0.10f,
                        )
                    }
                    drawPath(
                        path = vein2,
                        color = palette.beadVeinLight.copy(alpha = 0.17f * palette.veinStrength),
                        style = Stroke(width = r * 0.050f, cap = StrokeCap.Round),
                    )
                }
            }
            // translucent "cathedral" cloud patch inside the stone
            val patchCenter = Offset(
                cx + (rVeinA - 0.5f) * r * 0.62f,
                cy + (rVeinC - 0.5f) * r * 0.62f,
            )
            val patchRadius = r * (0.52f + 0.26f * rVeinB)
            drawCircle(
                brush = Brush.radialGradient(
                    0.00f to palette.beadVeinLight.copy(alpha = 0.13f * palette.veinStrength),
                    0.55f to palette.beadVeinLight.copy(alpha = 0.05f * palette.veinStrength),
                    1.00f to Color.Transparent,
                    center = patchCenter,
                    radius = patchRadius,
                ),
                radius = patchRadius,
                center = patchCenter,
            )
        }

        // 4) contact AO: shadow cast by the bead above + pressure shade at the seam below
        val topAoRadius = r * 0.86f
        drawCircle(
            brush = Brush.radialGradient(
                0.00f to Color.Black.copy(alpha = 0.52f),
                0.42f to Color.Black.copy(alpha = 0.28f),
                0.78f to Color.Black.copy(alpha = 0.08f),
                1.00f to Color.Transparent,
                center = Offset(cx, cy - r * 1.02f),
                radius = topAoRadius,
            ),
            radius = r,
            center = Offset(cx, cy),
        )
        val bottomAoRadius = r * 0.72f
        drawCircle(
            brush = Brush.radialGradient(
                0.00f to Color.Black.copy(alpha = 0.42f),
                0.50f to Color.Black.copy(alpha = 0.18f),
                1.00f to Color.Transparent,
                center = Offset(cx, cy + r * 1.02f),
                radius = bottomAoRadius,
            ),
            radius = r,
            center = Offset(cx, cy),
        )

        // 5) rim light on the shadow-side edge (opposite the key light)
        drawArc(
            color = palette.beadRim.copy(alpha = 0.16f),
            startAngle = 16f,
            sweepAngle = 124f,
            useCenter = false,
            topLeft = Offset(cx - r * 0.86f, cy - r * 0.86f),
            size = Size(r * 1.72f, r * 1.72f),
            style = Stroke(width = r * 0.20f, cap = StrokeCap.Round),
        )
        drawArc(
            color = palette.beadRim.copy(alpha = 0.54f * palette.specularStrength),
            startAngle = 22f,
            sweepAngle = 112f,
            useCenter = false,
            topLeft = Offset(cx - r * 0.94f, cy - r * 0.94f),
            size = Size(r * 1.88f, r * 1.88f),
            style = Stroke(width = r * 0.055f, cap = StrokeCap.Round),
        )

        // 6) upper-left key specular: broad soft crown + small bright glint
        val specX = cx - r * 0.36f
        val specY = cy - r * 0.43f
        val specR = r * 0.56f
        drawCircle(
            brush = Brush.radialGradient(
                0.00f to palette.beadSpecular.copy(alpha = 0.64f * palette.specularStrength),
                0.38f to palette.beadSpecular.copy(alpha = 0.28f * palette.specularStrength),
                0.72f to palette.beadSpecular.copy(alpha = 0.07f * palette.specularStrength),
                1.00f to Color.Transparent,
                center = Offset(specX, specY),
                radius = specR,
            ),
            radius = specR,
            center = Offset(specX, specY),
        )
        val glintX = cx - r * 0.41f
        val glintY = cy - r * 0.49f
        val glintR = r * 0.22f
        drawCircle(
            brush = Brush.radialGradient(
                0.00f to Color.White.copy(alpha = 0.86f * palette.specularStrength),
                0.45f to palette.beadSpecular.copy(alpha = 0.38f * palette.specularStrength),
                1.00f to Color.Transparent,
                center = Offset(glintX, glintY),
                radius = glintR,
            ),
            radius = glintR,
            center = Offset(glintX, glintY),
        )
    }
}

// ---------------------------------------------------------------------------
// Metallic durak ring (sits horizontally on the thread at every 33rd bead)
// ---------------------------------------------------------------------------

private fun DrawScope.drawDurakRing(
    cx: Float,
    cy: Float,
    d: Float,
    palette: TesbihPalette,
) {
    val rx = d * 0.31f          // half width  (0.62 D)
    val ry = d * 0.108f         // half height (0.216 D)

    // soft contact shadow underneath the ring
    drawOval(
        brush = Brush.radialGradient(
            0.0f to Color.Black.copy(alpha = 0.55f),
            0.55f to Color.Black.copy(alpha = 0.24f),
            1.0f to Color.Transparent,
            center = Offset(cx, cy + ry * 0.75f),
            radius = rx * 1.15f,
        ),
        topLeft = Offset(cx - rx * 1.22f, cy + ry * 0.75f - ry * 1.15f),
        size = Size(rx * 2.44f, ry * 2.30f),
    )

    // machined metallic body: horizontal metal band gradient
    drawOval(
        brush = Brush.linearGradient(
            0.00f to palette.durakDark,
            0.16f to palette.durakBase,
            0.40f to palette.durakLight,
            0.58f to palette.durakBase,
            0.84f to palette.durakDark,
            1.00f to palette.durakBase,
            start = Offset(cx - rx, cy),
            end = Offset(cx + rx, cy),
        ),
        topLeft = Offset(cx - rx, cy - ry),
        size = Size(rx * 2f, ry * 2f),
    )

    // fine concentric grooves (engraved / raised edge)
    drawOval(
        color = palette.durakGroove.copy(alpha = 0.58f),
        topLeft = Offset(cx - rx * 0.80f, cy - ry * 0.80f),
        size = Size(rx * 1.60f, ry * 1.60f),
        style = Stroke(width = d * 0.013f),
    )
    drawOval(
        color = palette.durakLight.copy(alpha = 0.42f),
        topLeft = Offset(cx - rx * 0.90f, cy - ry * 0.90f),
        size = Size(rx * 1.80f, ry * 1.80f),
        style = Stroke(width = d * 0.010f),
    )

    // inner hole / bevel where the silk passes through
    val innerRx = rx * 0.50f
    val innerRy = ry * 0.44f
    drawOval(
        color = palette.durakGroove,
        topLeft = Offset(cx - innerRx, cy - innerRy),
        size = Size(innerRx * 2f, innerRy * 2f),
    )
    drawOval(
        color = palette.durakLight.copy(alpha = 0.35f),
        topLeft = Offset(cx - innerRx * 0.82f, cy + innerRy * 0.18f),
        size = Size(innerRx * 1.64f, innerRy * 0.62f),
    )

    // top ridge highlight + bottom reflected rim
    drawArc(
        color = palette.durakLight.copy(alpha = 0.88f),
        startAngle = 202f,
        sweepAngle = 136f,
        useCenter = false,
        topLeft = Offset(cx - rx * 0.84f, cy - ry * 0.84f),
        size = Size(rx * 1.68f, ry * 1.68f),
        style = Stroke(width = d * 0.020f, cap = StrokeCap.Round),
    )
    drawArc(
        color = palette.durakDark.copy(alpha = 0.60f),
        startAngle = 22f,
        sweepAngle = 136f,
        useCenter = false,
        topLeft = Offset(cx - rx * 0.78f, cy - ry * 0.72f),
        size = Size(rx * 1.56f, ry * 1.56f),
        style = Stroke(width = d * 0.018f, cap = StrokeCap.Round),
    )

    // small bright specular kiss on the left shoulder
    drawOval(
        color = palette.durakLight.copy(alpha = 0.82f),
        topLeft = Offset(cx - rx * 0.62f, cy - ry * 0.66f),
        size = Size(rx * 0.42f, ry * 0.34f),
    )
}

private fun hash01(seed: Int, salt: Int): Float {
    var x = seed * 374761393 + salt * 668265263
    x = (x xor (x ushr 13)) * 1274126177
    x = x xor (x ushr 16)
    return (x and 0x7FFFFFFF).toFloat() / 0x7FFFFFFF.toFloat()
}
