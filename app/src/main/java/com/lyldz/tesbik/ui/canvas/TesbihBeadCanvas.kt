package com.lyldz.tesbik.ui.canvas

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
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
import com.lyldz.tesbik.domain.BeadWearModel
import com.lyldz.tesbik.domain.WearMark
import com.lyldz.tesbik.domain.WearMarkKind
import com.lyldz.tesbik.physics.PhysicsEvent
import com.lyldz.tesbik.physics.PhysicsSnapshot
import com.lyldz.tesbik.physics.TesbihPhysicsEngine
import com.lyldz.tesbik.ui.theme.TesbihPalette
import com.lyldz.tesbik.ui.theme.WearProfile
import com.lyldz.tesbik.ui.theme.rememberReducedMotion
import com.lyldz.tesbik.ui.theme.wearProfileFor
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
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

/** Shock-wave recoil decay per slot away from the impact point. */
private const val RECOIL_DECAY_PER_SLOT = 0.55f

/** Small real seating gap between the two beads that share a durak collar, in bead diameters. */
private const val DURAK_SEATING_GAP_RATIO = 0.08f

/** Sculpted durak collar proportions, in bead diameters. */
private const val DURAK_RX_RATIO = 0.38f
private const val DURAK_RY_RATIO = 0.125f

/** Stage-change crossfade only; there is no per-count continuous animation. */
private const val WEAR_TRANSITION_MS = 200

/** Bounded per-bead wear geometry cache (visible beads x current/previous stage). */
private const val MAX_WEAR_GEOMETRY_ENTRIES = 96
private const val MAX_WEAR_STYLE_ENTRIES = 8

private data class StrandBead(
    val x: Float,
    val y: Float,
    val seed: Int,
)

private data class MovingProbe(
    val number: Int,
    val direction: Int,
    val progress: Float,
    val hasDurakAfter: Boolean,
)

private enum class WearLayer { STAIN, PEEL, FLAKE, CRACK, SCRATCH, CHIP }

private class WearPathEntry(
    val path: Path,
    val layer: WearLayer,
    val strong: Boolean,
)

private class WearGeometry(
    val entries: List<WearPathEntry>,
)

private class WearStyle(
    val ovalPath: Path,
    val matteBrush: Brush,
    val patinaBrush: Brush,
    val edgeBrush: Brush,
    val scratchStroke: Stroke,
    val crackStroke: Stroke,
    val patchEdgeStroke: Stroke,
)

/**
 * Mutable frame descriptor updated by the drawWithCache builder on stage or
 * transition changes; positions and count numbering are read in the draw phase.
 */
private class WearFrame {
    var active: Boolean = false
    var profile: WearProfile? = null
    var style: WearStyle? = null
    var r: Float = 0f
    var materialOrdinal: Int = 0
    var seed: Long = 0L
    var algorithmVersion: Int = 1
    var currentStage: Int = 0
    var previousStage: Int = 0
    var crossfade: Float = 1f
    var currentNormalized: Float = 0f
    var previousNormalized: Float = 0f
}

/** Bounded deterministic cache: no Random/allocation on steady frames. */
private class WearRenderCache {
    private val styles = object : LinkedHashMap<Long, WearStyle>(MAX_WEAR_STYLE_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, WearStyle>?): Boolean =
            size > MAX_WEAR_STYLE_ENTRIES
    }
    private val geometries = object : LinkedHashMap<Long, WearGeometry>(MAX_WEAR_GEOMETRY_ENTRIES, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, WearGeometry>?): Boolean =
            size > MAX_WEAR_GEOMETRY_ENTRIES
    }

    fun getStyle(key: Long): WearStyle? = styles[key]

    fun putStyle(key: Long, style: WearStyle) {
        styles[key] = style
    }

    fun getGeometry(key: Long): WearGeometry? = geometries[key]

    fun putGeometry(key: Long, geometry: WearGeometry) {
        geometries[key] = geometry
    }
}

/**
 * 60-120 fps procedural tesbih strand.
 *
 * The frame loop steps [physicsEngine] with `withFrameNanos` and forwards the
 * resulting events to the ViewModel. Drawing reads `physicsEngine.snapshot`
 * directly inside the Canvas draw lambda; a per-frame `Long` state read in the
 * draw scope invalidates only the draw phase, so the rest of the screen never
 * recomposes per frame.
 *
 * In-flight beads use `InFlightBead.progress` verbatim: the engine already
 * starts that progress at the finger's real release point, so the hand-off
 * from drag to flight is continuous without any renderer-side remapping.
 */
@Composable
fun TesbihBeadCanvas(
    physicsEngine: TesbihPhysicsEngine,
    palette: TesbihPalette,
    beadDiameterPx: Float,
    onPhysicsEvents: (List<PhysicsEvent>) -> Unit,
    modifier: Modifier = Modifier,
    wearEnabled: Boolean = true,
    wearStage: Int = 0,
    wearSeed: Long = 0L,
    wearAlgorithmVersion: Int = BeadWearModel.WEAR_ALGORITHM_VERSION,
) {
    val currentOnEvents by rememberUpdatedState(onPhysicsEvents)
    val latestWearSeed = rememberUpdatedState(wearSeed)
    val latestWearAlgorithmVersion = rememberUpdatedState(wearAlgorithmVersion)
    val frameTick = remember { mutableLongStateOf(0L) }
    val reducedMotion = rememberReducedMotion()
    val wearProfile = remember(palette.material) { wearProfileFor(palette.material) }
    val wearRenderCache = remember { WearRenderCache() }
    val wearFrame = remember { WearFrame() }
    val normalizedStage = if (wearEnabled) {
        wearStage.coerceIn(0, BeadWearModel.MAX_STAGE)
    } else {
        0
    }
    val currentStageState = remember { mutableIntStateOf(normalizedStage) }
    val previousStageState = remember { mutableIntStateOf(normalizedStage) }
    val transition = remember { Animatable(1f) }
    val lastMaterialState = remember { mutableStateOf(palette.material) }
    val lastSeedState = remember { mutableLongStateOf(wearSeed) }
    val lastWearEnabledState = remember { mutableStateOf(wearEnabled) }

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

    // Crossfade only when the stage threshold is crossed (150-250 ms) on the
    // same material/seed with wear enabled. Material/seed/wearEnabled changes
    // snap immediately so no previous material's wear can bleed through.
    LaunchedEffect(palette.material, wearSeed, wearEnabled, normalizedStage) {
        val materialChanged = palette.material != lastMaterialState.value
        val seedChanged = wearSeed != lastSeedState.longValue
        val enabledChanged = wearEnabled != lastWearEnabledState.value
        lastMaterialState.value = palette.material
        lastSeedState.longValue = wearSeed
        lastWearEnabledState.value = wearEnabled
        if (materialChanged || seedChanged || enabledChanged) {
            previousStageState.intValue = normalizedStage
            currentStageState.intValue = normalizedStage
            transition.snapTo(1f)
            return@LaunchedEffect
        }
        if (normalizedStage == currentStageState.intValue) return@LaunchedEffect
        previousStageState.intValue = currentStageState.intValue
        currentStageState.intValue = normalizedStage
        if (reducedMotion) {
            transition.snapTo(1f)
            previousStageState.intValue = normalizedStage
        } else {
            transition.snapTo(0f)
            transition.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = WEAR_TRANSITION_MS),
            )
            previousStageState.intValue = normalizedStage
        }
    }

    // The builder reads only static cache inputs (size, material, profile) and
    // prepares WearStyle. Stage/transition/seed and bead positions are read in
    // the draw lambda, so the 200 ms crossfade never re-runs the builder.
    Spacer(
        modifier = modifier.drawWithCache {
            val w = size.width
            val d = min(beadDiameterPx, w * 0.62f).coerceAtLeast(8f)
            val r = d * 0.5f
            val materialOrdinal = palette.material.ordinal
            val styleKey = wearStyleKey(r, materialOrdinal, wearProfile.motif.ordinal)
            val style = wearRenderCache.getStyle(styleKey) ?: buildWearStyle(r, wearProfile).also {
                wearRenderCache.putStyle(styleKey, it)
            }
            onDrawBehind {
                // Draw-phase state read: schedules the next draw without recomposition.
                @Suppress("UNUSED_VARIABLE")
                val tick = frameTick.longValue
                val currentStage = currentStageState.intValue
                val previousStage = previousStageState.intValue
                val crossfade = if (currentStage == previousStage) {
                    1f
                } else {
                    transition.value.coerceIn(0f, 1f)
                }
                wearFrame.r = r
                wearFrame.profile = wearProfile
                wearFrame.materialOrdinal = materialOrdinal
                wearFrame.seed = latestWearSeed.value
                wearFrame.algorithmVersion = latestWearAlgorithmVersion.value
                wearFrame.currentStage = currentStage
                wearFrame.previousStage = previousStage
                wearFrame.crossfade = crossfade
                wearFrame.currentNormalized = BeadWearModel.normalizedWearForStage(currentStage)
                wearFrame.previousNormalized = BeadWearModel.normalizedWearForStage(previousStage)
                if (currentStage > 0 || previousStage > 0) {
                    wearFrame.style = style
                    wearFrame.active = true
                } else {
                    wearFrame.style = null
                    wearFrame.active = false
                }
                drawStrand(
                    snapshot = physicsEngine.snapshot,
                    engine = physicsEngine,
                    palette = palette,
                    requestedDiameterPx = beadDiameterPx,
                    wearFrame = wearFrame,
                    wearRenderCache = wearRenderCache,
                )
            }
        }
    )
}

// ---------------------------------------------------------------------------
// Visual wear: cached brushes/paths, deterministic marks, stage crossfade
// ---------------------------------------------------------------------------

private fun wearStyleKey(r: Float, materialOrdinal: Int, motifOrdinal: Int): Long =
    mixWearKey(
        r.toRawBits().toLong(),
        materialOrdinal.toLong(),
        motifOrdinal.toLong(),
        0L,
        0L,
        0L,
    )

private fun wearGeometryKey(
    r: Float,
    materialOrdinal: Int,
    seed: Long,
    beadId: Int,
    visibleStage: Int,
    algorithmVersion: Int,
): Long = mixWearKey(
    r.toRawBits().toLong(),
    materialOrdinal.toLong(),
    seed,
    beadId.toLong(),
    visibleStage.toLong(),
    algorithmVersion.toLong(),
)

private fun mixWearKey(a: Long, b: Long, c: Long, d: Long, e: Long, f: Long): Long {
    var h = -7046029254386353131L
    h = mixWearStep(h, a)
    h = mixWearStep(h, b)
    h = mixWearStep(h, c)
    h = mixWearStep(h, d)
    h = mixWearStep(h, e)
    h = mixWearStep(h, f)
    return h
}

private fun mixWearStep(h: Long, value: Long): Long {
    var z = h xor (value + -7046029254386353131L + (h shl 6) + (h ushr 2))
    z = (z xor (z ushr 30)) * -4658895280553007687L
    z = (z xor (z ushr 27)) * -7723592293110705685L
    return z xor (z ushr 31)
}

private fun buildWearStyle(r: Float, profile: WearProfile): WearStyle {
    val oval = Path().apply { addOval(Rect(-r, -r, r, r)) }
    val matteBrush = Brush.radialGradient(
        0.00f to profile.matteColor.copy(alpha = 0.55f),
        0.55f to profile.matteColor.copy(alpha = 0.45f),
        1.00f to profile.matteColor.copy(alpha = 0.62f),
        center = Offset.Zero,
        radius = r,
    )
    val patinaBrush = Brush.radialGradient(
        0.00f to profile.patinaColor.copy(alpha = 0.45f),
        0.55f to profile.patinaColor.copy(alpha = 0.36f),
        0.82f to profile.deepenColor.copy(alpha = 0.55f),
        1.00f to profile.deepenColor.copy(alpha = 0.80f),
        center = Offset.Zero,
        radius = r,
    )
    val edgeBrush = Brush.radialGradient(
        0.00f to Color.Transparent,
        0.58f to Color.Transparent,
        0.76f to profile.edgeTint.copy(alpha = 0.18f),
        0.90f to profile.edgeTint.copy(alpha = 0.55f),
        1.00f to profile.edgeTint.copy(alpha = 0.88f),
        center = Offset.Zero,
        radius = r,
    )
    return WearStyle(
        ovalPath = oval,
        matteBrush = matteBrush,
        patinaBrush = patinaBrush,
        edgeBrush = edgeBrush,
        scratchStroke = Stroke(width = r * 0.012f, cap = StrokeCap.Round),
        crackStroke = Stroke(width = r * 0.020f, cap = StrokeCap.Round),
        patchEdgeStroke = Stroke(
            width = r * 0.010f,
            cap = StrokeCap.Round,
            join = StrokeJoin.Round,
        ),
    )
}

private fun buildWearGeometry(
    r: Float,
    materialOrdinal: Int,
    profile: WearProfile,
    seed: Long,
    beadId: Int,
    visibleStage: Int,
    algorithmVersion: Int,
): WearGeometry {
    val marks = BeadWearModel.marksUpToStage(
        materialId = materialOrdinal,
        materialSeed = seed,
        beadId = beadId,
        upToStage = visibleStage,
        motif = profile.motif,
        weights = profile.markWeights,
        algorithmVersion = algorithmVersion,
    )
    val paths = arrayOfNulls<Path>(WearLayer.values().size * 2)
    val used = BooleanArray(WearLayer.values().size * 2)
    for (mark in marks) {
        val layer = when (mark.kind) {
            WearMarkKind.SCRATCH -> WearLayer.SCRATCH
            WearMarkKind.CRACK -> WearLayer.CRACK
            WearMarkKind.CHIP -> WearLayer.CHIP
            WearMarkKind.FLAKE -> WearLayer.FLAKE
            WearMarkKind.PEEL -> WearLayer.PEEL
            WearMarkKind.STAIN -> WearLayer.STAIN
        }
        val strongSlot = mark.exposure >= 0.55f
        val index = layer.ordinal * 2 + if (strongSlot) 0 else 1
        var path = paths[index]
        if (path == null) {
            path = Path()
            paths[index] = path
        }
        used[index] = true
        when (mark.kind) {
            WearMarkKind.SCRATCH, WearMarkKind.CRACK -> addWearStroke(path, mark, r)
            WearMarkKind.CHIP, WearMarkKind.FLAKE, WearMarkKind.PEEL, WearMarkKind.STAIN ->
                addWearPatch(path, mark, r)
        }
    }
    val entries = ArrayList<WearPathEntry>(8)
    val layerCount = WearLayer.values().size
    for (layerIndex in 0 until layerCount) {
        for (slot in 0..1) {
            val index = layerIndex * 2 + slot
            val path = paths[index]
            if (path != null && used[index]) {
                entries.add(
                    WearPathEntry(
                        path = path,
                        layer = WearLayer.values()[layerIndex],
                        strong = slot == 0,
                    )
                )
            }
        }
    }
    return WearGeometry(entries)
}

private fun addWearStroke(path: Path, mark: WearMark, r: Float) {
    val sx = mark.x * r
    val sy = mark.y * r
    val ex = mark.endX * r
    val ey = mark.endY * r
    val cx = mark.controlX * r
    val cy = mark.controlY * r
    // Exact quadratic-to-cubic conversion keeps the curve allocation-free.
    val c1x = sx + (2f / 3f) * (cx - sx)
    val c1y = sy + (2f / 3f) * (cy - sy)
    val c2x = ex + (2f / 3f) * (cx - ex)
    val c2y = ey + (2f / 3f) * (cy - ey)
    path.moveTo(sx, sy)
    path.cubicTo(c1x, c1y, c2x, c2y, ex, ey)
}

private fun addWearPatch(path: Path, mark: WearMark, r: Float) {
    val vertices = when (mark.kind) {
        WearMarkKind.CHIP -> 5
        WearMarkKind.FLAKE -> 7
        WearMarkKind.PEEL -> 8
        else -> 11
    }
    val angular = mark.kind == WearMarkKind.CHIP
    val cx = mark.x * r
    val cy = mark.y * r
    val radius = mark.radius * r
    val cosR = cos(mark.rotation)
    val sinR = sin(mark.rotation)
    for (i in 0 until vertices) {
        val theta = (i.toFloat() / vertices) * (Math.PI.toFloat() * 2f)
        val wobble = if (angular) {
            0.72f + 0.34f * sin(mark.shapeSeed * 17.31f + i * 5.17f)
        } else {
            0.86f + 0.16f * sin(mark.shapeSeed * 12.9898f + i * 4.1414f)
        }
        val lx = cos(theta) * radius * wobble
        val ly = sin(theta) * radius * mark.elongation * wobble
        val px = cx + lx * cosR - ly * sinR
        val py = cy + lx * sinR + ly * cosR
        if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
    }
    path.close()
}

private fun DrawScope.drawBeadWear(
    cx: Float,
    cy: Float,
    r: Float,
    beadId: Int,
    stage: Int,
    normalizedWear: Float,
    effectiveWear: Float,
    overlayAlpha: Float,
    frame: WearFrame,
    renderCache: WearRenderCache,
) {
    val profile = frame.profile ?: return
    val style = frame.style ?: return
    val alpha = overlayAlpha.coerceIn(0f, 1f)
    if (alpha <= 0.001f || effectiveWear <= 0.0005f) return
    val visibleStage = min(
        stage,
        BeadWearModel.visibleWearStage(effectiveWear, normalizedWear, stage)
    )
    val geometry = if (visibleStage > 0) {
        val key = wearGeometryKey(
            r = r,
            materialOrdinal = frame.materialOrdinal,
            seed = frame.seed,
            beadId = beadId,
            visibleStage = visibleStage,
            algorithmVersion = frame.algorithmVersion,
        )
        var cached = renderCache.getGeometry(key)
        if (cached == null) {
            cached = buildWearGeometry(
                r = r,
                materialOrdinal = frame.materialOrdinal,
                profile = profile,
                seed = frame.seed,
                beadId = beadId,
                visibleStage = visibleStage,
                algorithmVersion = frame.algorithmVersion,
            )
            renderCache.putGeometry(key, cached)
        }
        cached
    } else {
        null
    }
    val surface = (effectiveWear * alpha).coerceIn(0f, 1f)
    translate(left = cx, top = cy) {
        clipPath(style.ovalPath) {
            drawCircle(
                brush = style.matteBrush,
                radius = r,
                center = Offset.Zero,
                alpha = (profile.dullness * 0.62f * surface).coerceIn(0f, 1f),
            )
            drawCircle(
                brush = style.patinaBrush,
                radius = r,
                center = Offset.Zero,
                alpha = ((profile.darken * 0.72f + profile.colorShift * 0.42f) * surface)
                    .coerceIn(0f, 1f),
            )
            drawCircle(
                brush = style.edgeBrush,
                radius = r,
                center = Offset.Zero,
                alpha = (profile.edgeWear * 0.88f * surface).coerceIn(0f, 1f),
            )
            if (geometry != null) {
                for (entry in geometry.entries) {
                    val layerAlpha = alpha * if (entry.strong) 1f else 0.45f
                    when (entry.layer) {
                        WearLayer.STAIN -> drawPath(
                            path = entry.path,
                            color = profile.stainColor,
                            alpha = (layerAlpha * 0.42f).coerceIn(0f, 1f),
                        )
                        WearLayer.PEEL -> drawPath(
                            path = entry.path,
                            color = profile.peelColor,
                            alpha = (layerAlpha * 0.78f).coerceIn(0f, 1f),
                        )
                        WearLayer.FLAKE -> {
                            drawPath(
                                path = entry.path,
                                color = profile.flakeColor,
                                alpha = (layerAlpha * 0.80f).coerceIn(0f, 1f),
                            )
                            drawPath(
                                path = entry.path,
                                color = profile.edgeTint,
                                alpha = (layerAlpha * 0.55f).coerceIn(0f, 1f),
                                style = style.patchEdgeStroke,
                            )
                        }
                        WearLayer.CRACK -> drawPath(
                            path = entry.path,
                            color = profile.crackColor,
                            alpha = (layerAlpha * 0.80f).coerceIn(0f, 1f),
                            style = style.crackStroke,
                        )
                        WearLayer.SCRATCH -> drawPath(
                            path = entry.path,
                            color = profile.scratchColor,
                            alpha = (layerAlpha * 0.70f).coerceIn(0f, 1f),
                            style = style.scratchStroke,
                        )
                        WearLayer.CHIP -> {
                            drawPath(
                                path = entry.path,
                                color = profile.chipColor,
                                alpha = (layerAlpha * 0.88f).coerceIn(0f, 1f),
                            )
                            drawPath(
                                path = entry.path,
                                color = profile.edgeTint,
                                alpha = (layerAlpha * 0.62f).coerceIn(0f, 1f),
                                style = style.patchEdgeStroke,
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun DrawScope.drawBeadWithWear(
    cx: Float,
    cy: Float,
    r: Float,
    palette: TesbihPalette,
    beadId: Int,
    frame: WearFrame,
    renderCache: WearRenderCache,
) {
    if (!frame.active) {
        drawBeadBody(cx, cy, r, palette, beadId, 1f)
        return
    }
    val profile = frame.profile
    if (profile == null) {
        drawBeadBody(cx, cy, r, palette, beadId, 1f)
        return
    }
    val durability = BeadWearModel.beadDurability(frame.seed, beadId)
    val currentEffective = if (frame.currentStage > 0) {
        BeadWearModel.effectiveWear(frame.currentNormalized, durability)
    } else {
        0f
    }
    val previousEffective = if (frame.previousStage > 0) {
        BeadWearModel.effectiveWear(frame.previousNormalized, durability)
    } else {
        0f
    }
    val changingStage = frame.previousStage != frame.currentStage
    val displayEffective = if (changingStage) {
        previousEffective + (currentEffective - previousEffective) * frame.crossfade
    } else {
        currentEffective
    }
    val glossFactor = (1f - profile.dullness * displayEffective * 0.95f)
        .coerceIn(0.05f, 1f)
    drawBeadBody(cx, cy, r, palette, beadId, glossFactor)

    if (frame.previousStage > 0 && changingStage && frame.crossfade < 1f) {
        drawBeadWear(
            cx = cx,
            cy = cy,
            r = r,
            beadId = beadId,
            stage = frame.previousStage,
            normalizedWear = frame.previousNormalized,
            effectiveWear = previousEffective,
            overlayAlpha = 1f - frame.crossfade,
            frame = frame,
            renderCache = renderCache,
        )
    }
    if (frame.currentStage > 0) {
        drawBeadWear(
            cx = cx,
            cy = cy,
            r = r,
            beadId = beadId,
            stage = frame.currentStage,
            normalizedWear = frame.currentNormalized,
            effectiveWear = currentEffective,
            overlayAlpha = if (changingStage) frame.crossfade else 1f,
            frame = frame,
            renderCache = renderCache,
        )
    }
}

private fun DrawScope.drawStrand(
    snapshot: PhysicsSnapshot,
    engine: TesbihPhysicsEngine,
    palette: TesbihPalette,
    requestedDiameterPx: Float,
    wearFrame: WearFrame,
    wearRenderCache: WearRenderCache,
) {
    val w = size.width
    val h = size.height
    if (w <= 1f || h <= 1f) return

    val d = min(requestedDiameterPx, w * 0.62f).coerceAtLeast(8f)
    val r = d * 0.5f
    val openGap = d * BEAD_OPEN_GAP_RATIO
    val seatingGap = d * DURAK_SEATING_GAP_RATIO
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

    // ---- drag bookkeeping ---------------------------------------------------
    val dragSigned = if (abs(snapshot.dragProgress) > DRAG_EPSILON) {
        snapshot.dragProgress.coerceIn(-1f, 1f)
    } else {
        0f
    }
    val dragDir = if (dragSigned > 0f) 1 else if (dragSigned < 0f) -1 else 0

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

    // On the single hand-off frame where the engine has already spawned the
    // in-flight bead but the snapshot still carries drag residue, prefer the
    // in-flight bead only, so the bead is never drawn twice.
    val dragIsInFlight = dragDir != 0 && snapshot.inFlightBeads.any {
        it.direction == dragDir && it.beadNumber == dragNumber
    }
    val showDragBead = dragDir != 0 && !dragIsInFlight
    val dragAmount = if (showDragBead) abs(dragSigned).coerceIn(0f, 1f) else 0f

    // Every bead that is currently moving either from the engine or the finger.
    // Used to ramp durak seating gaps smoothly while a bead leaves or lands.
    val probes = ArrayList<MovingProbe>(snapshot.inFlightBeads.size + 1)
    for (b in snapshot.inFlightBeads) {
        probes.add(
            MovingProbe(
                number = b.beadNumber,
                direction = b.direction,
                progress = b.progress.coerceIn(0f, 1f),
                hasDurakAfter = b.hasDurakAfter,
            ),
        )
    }
    if (showDragBead) {
        probes.add(
            MovingProbe(
                number = dragNumber,
                direction = dragDir,
                progress = dragAmount,
                hasDurakAfter = dragNumber > 0 && engine.shouldShowDurakAfter(dragNumber),
            ),
        )
    }

    fun leavingProgress(numberA: Int, numberB: Int, leavingDirection: Int): Float {
        var progress = 0f
        for (p in probes) {
            if (p.direction == leavingDirection && (p.number == numberA || p.number == numberB) && p.progress > progress) {
                progress = p.progress
            }
        }
        return progress.coerceIn(0f, 1f)
    }

    fun nextLanding(direction: Int): MovingProbe? {
        var best: MovingProbe? = null
        for (p in probes) {
            if (p.direction == direction && (best?.progress ?: -1f) < p.progress) best = p
        }
        return best
    }

    // ---- slot geometry ------------------------------------------------------
    // Base beads are spaced exactly one diameter apart. A durak collar seats
    // its two neighbours 0.08 D apart; that extra gap travels with the seam
    // (ramping down as a bead leaves and in as one lands) so nothing pops.
    val upperSlotY = FloatArray(upperCount)
    val upperDurak = BooleanArray(upperCount)
    val lowerSlotY = FloatArray(lowerCount)
    val lowerDurak = BooleanArray(lowerCount)

    val incomingUpperDurak = nextLanding(-1)?.takeIf { it.hasDurakAfter }?.progress ?: 0f
    var upperExtra = seatingGap * incomingUpperDurak.coerceIn(0f, 1f)
    for (i in 0 until upperCount) {
        val number = upperNumber(i)
        val hasDurak = number > 0 && engine.shouldShowDurakAfter(number)
        upperDurak[i] = hasDurak
        upperSlotY[i] = gapTop - r - i * d - upperExtra
        if (hasDurak) {
            val leave = leavingProgress(number, upperNumber(i + 1), 1)
            upperExtra += seatingGap * (1f - leave)
        }
    }

    var lowerExtra = 0f
    val lowerSlot0Number = lowerNumber(0)
    val incomingDown = nextLanding(1)
    if (lowerSlot0Number > 0 && engine.shouldShowDurakAfter(lowerSlot0Number) && incomingDown != null) {
        lowerExtra += seatingGap * incomingDown.progress.coerceIn(0f, 1f)
    }
    for (j in 0 until lowerCount) {
        val number = lowerNumber(j)
        val hasDurak = number > 0 && engine.shouldShowDurakAfter(number)
        lowerDurak[j] = hasDurak
        if (j > 0 && hasDurak) {
            val leave = leavingProgress(lowerNumber(j - 1), number, -1)
            lowerExtra += seatingGap * (1f - leave)
        }
        lowerSlotY[j] = gapBottom + r + j * d + lowerExtra
    }

    // Total vertical scroll of the stationary groups: each active step pulls
    // the strand down (or up) by one bead diameter. Progress is used verbatim
    // from the engine; the drag shift matches the engine's startProgress.
    var totalShift = 0f
    for (b in snapshot.inFlightBeads) {
        totalShift += b.direction * b.progress.coerceIn(0f, 1f) * d
    }
    if (showDragBead) totalShift += dragSigned * d
    totalShift = totalShift.coerceIn(-4f * d, 4f * d)

    val hiddenUpper = HashSet<Int>()
    val hiddenLower = HashSet<Int>()
    for (b in snapshot.inFlightBeads) {
        if (b.direction > 0) hiddenUpper.add(b.beadNumber) else hiddenLower.add(b.beadNumber)
    }
    if (showDragBead) {
        if (dragDir > 0) hiddenUpper.add(dragNumber) else hiddenLower.add(dragNumber)
    }

    // ---- collect stationary beads and their durak collars -------------------
    val beads = ArrayList<StrandBead>(upperCount + lowerCount + 4)
    val ringPositions = ArrayList<Offset>(6)

    for (i in 0 until upperCount) {
        val number = upperNumber(i)
        if (hiddenUpper.contains(number)) continue
        val slotRecoilPx = upperRecoilPx * exp(-RECOIL_DECAY_PER_SLOT * i)
        val y = upperSlotY[i] + totalShift + slotRecoilPx
        if (y + r * 1.6f < 0f || y - r * 1.6f > h) continue
        beads.add(StrandBead(cx, y, number))
        if (upperDurak[i]) ringPositions.add(Offset(cx, y - r - seatingGap * 0.5f))
    }
    for (j in 0 until lowerCount) {
        val number = lowerNumber(j)
        if (hiddenLower.contains(number)) continue
        val slotRecoilPx = lowerRecoilPx * exp(-RECOIL_DECAY_PER_SLOT * j)
        val y = lowerSlotY[j] + totalShift + slotRecoilPx
        if (y + r * 1.6f < 0f || y - r * 1.6f > h) continue
        beads.add(StrandBead(cx, y, number))
        if (lowerDurak[j]) ringPositions.add(Offset(cx, y - r - seatingGap * 0.5f))
    }

    // ---- collect moving beads (engine in-flight + finger-held bead) ---------
    val movingBeads = ArrayList<StrandBead>(snapshot.inFlightBeads.size + 1)
    val movingRings = ArrayList<Offset>(3)

    for (b in snapshot.inFlightBeads) {
        val v = b.progress.coerceIn(0f, 1f)
        val baseY = if (b.direction >= 0) {
            val slot = findUpperSlot(b.beadNumber)
            if (slot != null) upperSlotY[slot] else gapTop - r
        } else {
            val slot = findLowerSlot(b.beadNumber)
            if (slot != null) lowerSlotY[slot] else gapBottom + r
        }
        val y = baseY + totalShift + b.direction * v * openGap
        movingBeads.add(StrandBead(cx, y, b.beadNumber))
        if (b.hasDurakAfter) movingRings.add(Offset(cx, y - r - seatingGap * 0.5f))
    }
    if (showDragBead) {
        val baseY = if (dragDir > 0) {
            val slot = findUpperSlot(dragNumber)
            if (slot != null) upperSlotY[slot] else gapTop - r
        } else {
            val slot = findLowerSlot(dragNumber)
            if (slot != null) lowerSlotY[slot] else gapBottom + r
        }
        val y = baseY + totalShift + dragSigned * openGap
        val hasDurak = dragNumber > 0 && engine.shouldShowDurakAfter(dragNumber)
        movingBeads.add(StrandBead(cx, y, dragNumber))
        if (hasDurak) movingRings.add(Offset(cx, y - r - seatingGap * 0.5f))
    }

    // ---- thread-hole poles exposed to the open gap --------------------------
    // Only poles with no neighbouring bead sitting right against them are
    // visible to the silk; those get a tiny recessed hole shadow so the thread
    // reads as leaving one bead's centre bore and entering the next.
    val allBeads = ArrayList<StrandBead>(beads.size + movingBeads.size)
    allBeads.addAll(beads)
    allBeads.addAll(movingBeads)
    val openPoles = ArrayList<Pair<Offset, Boolean>>(6)
    val neighbourDistance = d * 1.15f
    for (idx in allBeads.indices) {
        val b = allBeads[idx]
        var topCovered = false
        var bottomCovered = false
        for (otherIdx in allBeads.indices) {
            if (otherIdx == idx) continue
            val o = allBeads[otherIdx]
            if (o.y < b.y && b.y - o.y < neighbourDistance) topCovered = true
            if (o.y > b.y && o.y - b.y < neighbourDistance) bottomCovered = true
            if (topCovered && bottomCovered) break
        }
        if (!topCovered) openPoles.add(Offset(b.x, b.y - r) to false)
        if (!bottomCovered) openPoles.add(Offset(b.x, b.y + r) to true)
    }

    // ---- paint -------------------------------------------------------------
    // 0) soft ambient lift around the exposed silk gap
    val glowRadius = r * 2.3f
    drawCircle(
        brush = Brush.radialGradient(
            0.0f to palette.beadLight.copy(alpha = 0.11f),
            0.42f to palette.threadBase.copy(alpha = 0.05f),
            1.0f to Color.Transparent,
            center = Offset(cx, gapCenterY + r * 0.1f),
            radius = glowRadius,
        ),
        radius = glowRadius,
        center = Offset(cx, gapCenterY + r * 0.1f),
    )

    // 1) taut braided silk thread dead centre, full height, behind the beads
    drawSilkThread(cx, h, gapTop, gapBottom, d, palette)

    // 2) drop shadows first so no bead ever casts onto its neighbour
    for (b in beads) drawBeadShadow(b.x, b.y, r)
    for (b in movingBeads) drawBeadShadow(b.x, b.y, r)

    // 3) bead bodies + crossfaded wear overlay (only visible beads are drawn)
    for (b in beads) {
        drawBeadWithWear(b.x, b.y, r, palette, b.seed, wearFrame, wearRenderCache)
    }
    for (b in movingBeads) {
        drawBeadWithWear(b.x, b.y, r, palette, b.seed, wearFrame, wearRenderCache)
    }

    // 3b) thread-hole recess AO at the exposed poles
    for ((pole, gapBelow) in openPoles) {
        drawThreadHole(pole.x, pole.y, gapBelow, r, d, palette)
    }

    // 4) sculpted fluted durak collars on top of the bead seams
    for (p in ringPositions) drawDurakRing(p.x, p.y, d, palette)
    for (p in movingRings) drawDurakRing(p.x, p.y, d, palette)

    // 5) soft vignette at the top and bottom edges only — the backdrop stays
    //    one calm surface with no hard vertical seam between pane and strand
    drawRect(
        brush = Brush.verticalGradient(
            0.00f to Color.Black.copy(alpha = 0.62f),
            0.09f to Color.Black.copy(alpha = 0.30f),
            0.22f to Color.Transparent,
            0.78f to Color.Transparent,
            0.91f to Color.Black.copy(alpha = 0.34f),
            1.00f to Color.Black.copy(alpha = 0.66f),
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
    height: Float,
    gapTop: Float,
    gapBottom: Float,
    d: Float,
    palette: TesbihPalette,
) {
    val y0 = 0f
    val y1 = height
    val span = y1 - y0
    val cordW = d * 0.080f
    if (span <= 1f) return

    // A taut, perfectly straight vertical cord at the strand's centre line.
    val centerPath = Path().apply {
        moveTo(cx, y0)
        lineTo(cx, y1)
    }

    // 1) soft cast shadow on the backdrop, shifted down-right
    translate(left = cordW * 0.46f, top = cordW * 0.34f) {
        drawPath(
            path = centerPath,
            color = Color.Black.copy(alpha = 0.10f),
            style = Stroke(width = cordW * 2.05f, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        drawPath(
            path = centerPath,
            color = Color.Black.copy(alpha = 0.17f),
            style = Stroke(width = cordW * 1.45f, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
        drawPath(
            path = centerPath,
            color = Color.Black.copy(alpha = 0.27f),
            style = Stroke(width = cordW * 1.02f, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }

    // 2) cylindrical cord body: dark base, mid tone, sheen towards the light
    drawPath(
        path = centerPath,
        color = palette.threadShadow,
        style = Stroke(width = cordW, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
    translate(left = -cordW * 0.07f, top = 0f) {
        drawPath(
            path = centerPath,
            color = palette.threadBase,
            style = Stroke(width = cordW * 0.80f, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
    translate(left = -cordW * 0.17f, top = 0f) {
        drawPath(
            path = centerPath,
            color = palette.threadHighlight.copy(alpha = 0.30f),
            style = Stroke(width = cordW * 0.34f, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }

    // 3) diagonal braid grooves + parallel silk highlights over the region that
    //    can ever be exposed by the moving bead groups
    val grooveStartY = (gapTop - d * 1.25f).coerceAtLeast(y0)
    val grooveEndY = (gapBottom + d * 1.25f).coerceAtMost(y1)
    val visibleLen = grooveEndY - grooveStartY
    if (visibleLen > 1f) {
        val twistStep = cordW * 0.86f
        val twistCount = (visibleLen / twistStep).toInt().coerceIn(4, 72)
        val tilt = 0.62f
        val halfLen = cordW * 0.40f
        val dx = cos(tilt) * halfLen
        val dy = sin(tilt) * halfLen
        val grooveW = d * 0.0125f
        val sheenW = d * 0.010f
        for (i in 0..twistCount) {
            val y = grooveStartY + visibleLen * (i / twistCount.toFloat())
            drawLine(
                color = palette.threadShadow.copy(alpha = 0.62f),
                start = Offset(cx - dx, y - dy),
                end = Offset(cx + dx, y + dy),
                strokeWidth = grooveW,
                cap = StrokeCap.Round,
            )
            if (i < twistCount) {
                val y2 = grooveStartY + visibleLen * ((i + 0.5f) / twistCount)
                drawLine(
                    color = palette.threadHighlight.copy(alpha = 0.52f),
                    start = Offset(cx - dx * 0.9f, y2 - dy * 0.9f),
                    end = Offset(cx + dx * 0.9f, y2 + dy * 0.9f),
                    strokeWidth = sheenW,
                    cap = StrokeCap.Round,
                )
            }
        }
    }

    // 4) continuous soft sheen down the light side
    val sheenPath = Path().apply {
        moveTo(cx - cordW * 0.20f, y0)
        lineTo(cx - cordW * 0.20f, y1)
    }
    drawPath(
        path = sheenPath,
        brush = Brush.verticalGradient(
            0.00f to Color.Transparent,
            0.20f to palette.threadHighlight.copy(alpha = 0.66f),
            0.52f to palette.threadHighlight.copy(alpha = 0.38f),
            0.82f to palette.threadHighlight.copy(alpha = 0.56f),
            1.00f to Color.Transparent,
            startY = y0,
            endY = y1,
        ),
        style = Stroke(width = cordW * 0.18f, cap = StrokeCap.Round, join = StrokeJoin.Round),
    )
}

/**
 * Tiny recessed entry hole where the silk passes through an exposed bead pole:
 * a soft micro-AO halo, a dark flat bore seen at a grazing angle, and a thin
 * thread-entry shadow with a barely-there lip highlight.
 */
private fun DrawScope.drawThreadHole(
    x: Float,
    poleY: Float,
    gapBelow: Boolean,
    r: Float,
    d: Float,
    palette: TesbihPalette,
) {
    val cordW = d * 0.080f
    val aoRadius = r * 0.30f
    drawCircle(
        brush = Brush.radialGradient(
            0.00f to Color.Black.copy(alpha = 0.32f),
            0.45f to Color.Black.copy(alpha = 0.14f),
            1.00f to Color.Transparent,
            center = Offset(x, poleY),
            radius = aoRadius,
        ),
        radius = aoRadius,
        center = Offset(x, poleY),
    )

    val holeRx = cordW * 0.78f
    val holeRy = cordW * 0.36f
    drawOval(
        brush = Brush.radialGradient(
            0.00f to Color.Black.copy(alpha = 0.82f),
            0.55f to Color.Black.copy(alpha = 0.64f),
            1.00f to Color.Black.copy(alpha = 0.10f),
            center = Offset(x, poleY),
            radius = holeRx,
        ),
        topLeft = Offset(x - holeRx, poleY - holeRy),
        size = Size(holeRx * 2f, holeRy * 2f),
    )

    // Inward direction points away from the open gap / into the bead body.
    val inward = if (gapBelow) -1f else 1f
    drawLine(
        color = Color.Black.copy(alpha = 0.42f),
        start = Offset(x, poleY),
        end = Offset(x, poleY + inward * cordW * 1.0f),
        strokeWidth = cordW * 0.30f,
        cap = StrokeCap.Round,
    )
    val lipY = poleY - inward * holeRy * 0.46f
    drawLine(
        color = palette.beadLight.copy(alpha = 0.20f),
        start = Offset(x - holeRx * 0.60f, lipY),
        end = Offset(x + holeRx * 0.60f, lipY),
        strokeWidth = d * 0.007f,
        cap = StrokeCap.Round,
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
    glossFactor: Float = 1f,
) {
    val rTone = hash01(seed, 11)
    val rVeinA = hash01(seed, 23)
    val rVeinB = hash01(seed, 37)
    val rVeinC = hash01(seed, 53)
    val rVeinD = hash01(seed, 71)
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

        // 3) organic internal structure: translucent cloud pools, feathered
        //    marble band and a thin hairline vein — all low-alpha and soft-edged
        //    so the stone reads natural rather than painted with opaque stripes.
        if (palette.veinStrength > 0.01f) {
            val vs = palette.veinStrength

            val cloud1 = Offset(
                cx + (rVeinA - 0.5f) * r * 0.75f,
                cy + (rVeinC - 0.5f) * r * 0.70f,
            )
            val cloud1R = r * (0.58f + 0.30f * rVeinB)
            drawCircle(
                brush = Brush.radialGradient(
                    0.00f to palette.beadVein.copy(alpha = 0.12f * vs),
                    0.46f to palette.beadVein.copy(alpha = 0.065f * vs),
                    1.00f to Color.Transparent,
                    center = cloud1,
                    radius = cloud1R,
                ),
                radius = cloud1R,
                center = cloud1,
            )

            val cloud2 = Offset(
                cx + (0.35f - rVeinB) * r * 0.85f,
                cy + (rVeinD - 0.5f) * r * 0.80f,
            )
            val cloud2R = r * (0.40f + 0.28f * rVeinD)
            drawCircle(
                brush = Brush.radialGradient(
                    0.00f to palette.beadVeinLight.copy(alpha = 0.14f * vs),
                    0.50f to palette.beadVeinLight.copy(alpha = 0.06f * vs),
                    1.00f to Color.Transparent,
                    center = cloud2,
                    radius = cloud2R,
                ),
                radius = cloud2R,
                center = cloud2,
            )

            val lean = -30f + rVeinA * 60f
            rotate(degrees = lean, pivot = Offset(cx, cy)) {
                val y0 = cy + (rVeinB - 0.5f) * r * 0.52f
                val amp = r * (0.15f + 0.17f * rVeinA)
                val band = Path().apply {
                    moveTo(cx - r * 0.92f, y0 + amp * 0.40f)
                    cubicTo(
                        cx - r * 0.42f, y0 - amp,
                        cx + r * 0.10f, y0 + amp * 1.15f,
                        cx + r * 0.94f, y0 - amp * 0.25f,
                    )
                }
                // three stacked feather strokes: wide/very faint -> narrow/slightly stronger
                drawPath(
                    path = band,
                    brush = Brush.linearGradient(
                        0.00f to Color.Transparent,
                        0.26f to palette.beadVein.copy(alpha = 0.055f * vs),
                        0.54f to palette.beadVein.copy(alpha = 0.080f * vs),
                        0.80f to palette.beadVein.copy(alpha = 0.050f * vs),
                        1.00f to Color.Transparent,
                        start = Offset(cx - r, y0),
                        end = Offset(cx + r, y0),
                    ),
                    style = Stroke(width = r * (0.30f + 0.10f * rVeinB), cap = StrokeCap.Round),
                )
                drawPath(
                    path = band,
                    brush = Brush.linearGradient(
                        0.00f to Color.Transparent,
                        0.24f to palette.beadVein.copy(alpha = 0.080f * vs),
                        0.54f to palette.beadVein.copy(alpha = 0.115f * vs),
                        0.80f to palette.beadVein.copy(alpha = 0.065f * vs),
                        1.00f to Color.Transparent,
                        start = Offset(cx - r, y0),
                        end = Offset(cx + r, y0),
                    ),
                    style = Stroke(width = r * (0.13f + 0.05f * rVeinB), cap = StrokeCap.Round),
                )

                if (rVeinC > 0.18f) {
                    val fine = Path().apply {
                        moveTo(cx - r * 0.78f, y0 + r * 0.05f)
                        cubicTo(
                            cx - r * 0.30f, y0 - amp * 0.72f,
                            cx + r * 0.16f, y0 + amp * 0.82f,
                            cx + r * 0.72f, y0 - r * 0.02f,
                        )
                    }
                    drawPath(
                        path = fine,
                        brush = Brush.linearGradient(
                            0.00f to Color.Transparent,
                            0.28f to palette.beadVein.copy(alpha = 0.13f * vs),
                            0.62f to palette.beadVein.copy(alpha = 0.08f * vs),
                            1.00f to Color.Transparent,
                            start = Offset(cx - r * 0.85f, y0),
                            end = Offset(cx + r * 0.85f, y0),
                        ),
                        style = Stroke(width = r * 0.010f, cap = StrokeCap.Round),
                    )
                    drawPath(
                        path = fine,
                        brush = Brush.linearGradient(
                            0.00f to Color.Transparent,
                            0.26f to palette.beadVeinLight.copy(alpha = 0.16f * vs),
                            0.62f to palette.beadVeinLight.copy(alpha = 0.11f * vs),
                            1.00f to Color.Transparent,
                            start = Offset(cx - r * 0.85f, y0 - r * 0.035f),
                            end = Offset(cx + r * 0.85f, y0 - r * 0.035f),
                        ),
                        style = Stroke(
                            width = r * (0.016f + 0.012f * rVeinD),
                            cap = StrokeCap.Round,
                        ),
                    )
                }

                if (rVeinC > 0.42f) {
                    val y1 = cy + (0.5f - rVeinB) * r * 0.84f
                    val wisp = Path().apply {
                        moveTo(cx - r * 0.60f, y1 - r * 0.10f)
                        cubicTo(
                            cx - r * 0.22f, y1 + r * 0.22f,
                            cx + r * 0.22f, y1 - r * 0.24f,
                            cx + r * 0.66f, y1 + r * 0.08f,
                        )
                    }
                    drawPath(
                        path = wisp,
                        brush = Brush.linearGradient(
                            0.00f to Color.Transparent,
                            0.30f to palette.beadVeinLight.copy(alpha = 0.11f * vs),
                            0.64f to palette.beadVeinLight.copy(alpha = 0.07f * vs),
                            1.00f to Color.Transparent,
                            start = Offset(cx - r * 0.66f, y1),
                            end = Offset(cx + r * 0.70f, y1),
                        ),
                        style = Stroke(width = r * (0.10f + 0.05f * rVeinA), cap = StrokeCap.Round),
                    )
                }
            }
        }

        // 4) contact AO: shadow cast by the bead above + pressure shade at the seam below
        val topAoRadius = r * 0.86f
        drawCircle(
            brush = Brush.radialGradient(
                0.00f to Color.Black.copy(alpha = 0.50f),
                0.42f to Color.Black.copy(alpha = 0.26f),
                0.78f to Color.Black.copy(alpha = 0.07f),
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
                0.00f to Color.Black.copy(alpha = 0.40f),
                0.50f to Color.Black.copy(alpha = 0.17f),
                1.00f to Color.Transparent,
                center = Offset(cx, cy + r * 1.02f),
                radius = bottomAoRadius,
            ),
            radius = r,
            center = Offset(cx, cy),
        )

        // 5) soft reflected rim light on the shadow side: a diffused gradient
        //    bloom hugging the lower-right edge instead of a hard drawn arc.
        val rimCenter = Offset(cx + r * 0.48f, cy + r * 0.50f)
        val rimRadius = r * 0.66f
        drawCircle(
            brush = Brush.radialGradient(
                0.00f to palette.beadRim.copy(alpha = 0.32f * palette.specularStrength * glossFactor),
                0.38f to palette.beadRim.copy(alpha = 0.17f * palette.specularStrength * glossFactor),
                0.70f to palette.beadRim.copy(alpha = 0.055f * palette.specularStrength * glossFactor),
                1.00f to Color.Transparent,
                center = rimCenter,
                radius = rimRadius,
            ),
            radius = rimRadius,
            center = rimCenter,
        )

        // 6) upper-left key specular: broad soft crown + small bright glint
        val specX = cx - r * 0.36f
        val specY = cy - r * 0.43f
        val specR = r * 0.56f
        drawCircle(
            brush = Brush.radialGradient(
                0.00f to palette.beadSpecular.copy(alpha = 0.64f * palette.specularStrength * glossFactor),
                0.38f to palette.beadSpecular.copy(alpha = 0.28f * palette.specularStrength * glossFactor),
                0.72f to palette.beadSpecular.copy(alpha = 0.07f * palette.specularStrength * glossFactor),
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
                0.00f to Color.White.copy(alpha = 0.86f * palette.specularStrength * glossFactor),
                0.45f to palette.beadSpecular.copy(alpha = 0.38f * palette.specularStrength * glossFactor),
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
// Sculpted fluted durak collar (sits on the thread at every 33rd bead)
// ---------------------------------------------------------------------------

private fun DrawScope.drawDurakRing(
    cx: Float,
    cy: Float,
    d: Float,
    palette: TesbihPalette,
) {
    val rx = d * DURAK_RX_RATIO
    val ry = d * DURAK_RY_RATIO

    // 1) soft contact shadow underneath the collar
    drawOval(
        brush = Brush.radialGradient(
            0.00f to Color.Black.copy(alpha = 0.50f),
            0.55f to Color.Black.copy(alpha = 0.22f),
            1.00f to Color.Transparent,
            center = Offset(cx, cy + ry * 0.85f),
            radius = rx * 1.18f,
        ),
        topLeft = Offset(cx - rx * 1.24f, cy + ry * 0.85f - ry * 1.25f),
        size = Size(rx * 2.48f, ry * 2.50f),
    )

    // 2) sculpted collar body: horizontal metal band + vertical form shading
    val bodyTopLeft = Offset(cx - rx, cy - ry)
    val bodySize = Size(rx * 2f, ry * 2f)
    drawOval(
        brush = Brush.linearGradient(
            0.00f to palette.durakDark,
            0.12f to palette.durakBase,
            0.34f to palette.durakLight,
            0.54f to palette.durakBase,
            0.78f to palette.durakDark,
            0.92f to palette.durakBase,
            1.00f to palette.durakDark,
            start = Offset(cx - rx, cy),
            end = Offset(cx + rx, cy),
        ),
        topLeft = bodyTopLeft,
        size = bodySize,
    )
    // upper-third specular wash
    drawOval(
        brush = Brush.verticalGradient(
            0.00f to palette.durakLight.copy(alpha = 0.56f),
            0.34f to palette.durakLight.copy(alpha = 0.15f),
            0.56f to Color.Transparent,
            1.00f to Color.Transparent,
            startY = cy - ry,
            endY = cy + ry,
        ),
        topLeft = bodyTopLeft,
        size = bodySize,
    )
    // underside occlusion
    drawOval(
        brush = Brush.verticalGradient(
            0.00f to Color.Transparent,
            0.48f to Color.Transparent,
            0.78f to palette.durakGroove.copy(alpha = 0.42f),
            1.00f to palette.durakGroove.copy(alpha = 0.72f),
            startY = cy - ry,
            endY = cy + ry,
        ),
        topLeft = bodyTopLeft,
        size = bodySize,
    )

    // 3) fluted / beaded vertical ribs across the front face (12 ribs, 11 valleys)
    val fluteCount = 12
    val halfSpan = (Math.PI.toFloat() * 0.5f) * 0.93f
    for (k in 0 until fluteCount - 1) {
        val t = ((k + 1f) / fluteCount) * 2f - 1f
        val theta = t * halfSpan
        val x = cx + sin(theta) * rx * 0.93f
        val extent = cos(theta) * ry * 0.86f
        drawLine(
            color = palette.durakGroove.copy(alpha = 0.50f),
            start = Offset(x, cy - extent),
            end = Offset(x, cy + extent),
            strokeWidth = d * 0.011f,
            cap = StrokeCap.Round,
        )
    }
    for (k in 0 until fluteCount) {
        val t = ((k + 0.5f) / fluteCount) * 2f - 1f
        val theta = t * halfSpan
        val x = cx + sin(theta) * rx * 0.93f
        val extent = cos(theta) * ry * 0.88f
        // key light from the upper-left, fading towards the right shoulder
        val lit = 0.38f + 0.62f * ((1f - t) * 0.5f)
        drawLine(
            brush = Brush.verticalGradient(
                0.00f to palette.durakLight.copy(alpha = (0.86f * lit).coerceIn(0f, 1f)),
                0.30f to palette.durakLight.copy(alpha = (0.40f * lit).coerceIn(0f, 1f)),
                0.58f to palette.durakBase.copy(alpha = 0.55f),
                0.84f to palette.durakDark.copy(alpha = 0.70f),
                1.00f to palette.durakGroove.copy(alpha = 0.48f),
                startY = cy - extent,
                endY = cy + extent,
            ),
            start = Offset(x, cy - extent),
            end = Offset(x, cy + extent),
            strokeWidth = d * 0.018f,
            cap = StrokeCap.Round,
        )
        // tiny bead glint on the ridge shoulder
        drawCircle(
            color = palette.durakLight.copy(alpha = 0.58f * lit),
            radius = d * 0.0065f,
            center = Offset(x, cy - extent * 0.55f),
        )
    }

    // 4) top rim highlight + bottom reflected shadow
    drawArc(
        color = palette.durakLight.copy(alpha = 0.82f),
        startAngle = 204f,
        sweepAngle = 132f,
        useCenter = false,
        topLeft = Offset(cx - rx * 0.82f, cy - ry * 0.82f),
        size = Size(rx * 1.64f, ry * 1.64f),
        style = Stroke(width = d * 0.018f, cap = StrokeCap.Round),
    )
    drawArc(
        color = palette.durakDark.copy(alpha = 0.58f),
        startAngle = 22f,
        sweepAngle = 136f,
        useCenter = false,
        topLeft = Offset(cx - rx * 0.78f, cy - ry * 0.76f),
        size = Size(rx * 1.56f, ry * 1.52f),
        style = Stroke(width = d * 0.018f, cap = StrokeCap.Round),
    )

    // 5) bright specular kiss on the upper-left shoulder
    drawOval(
        color = palette.durakLight.copy(alpha = 0.78f),
        topLeft = Offset(cx - rx * 0.58f, cy - ry * 0.64f),
        size = Size(rx * 0.34f, ry * 0.28f),
    )
}

private fun hash01(seed: Int, salt: Int): Float {
    var x = seed * 374761393 + salt * 668265263
    x = (x xor (x ushr 13)) * 1274126177
    x = x xor (x ushr 16)
    return (x and 0x7FFFFFFF).toFloat() / 0x7FFFFFFF.toFloat()
}
