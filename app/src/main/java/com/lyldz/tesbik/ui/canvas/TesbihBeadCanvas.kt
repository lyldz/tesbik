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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.withFrameNanos
import com.lyldz.tesbik.data.BeadCut
import com.lyldz.tesbik.domain.BeadWearModel
import com.lyldz.tesbik.domain.TesbihRoundModel
import com.lyldz.tesbik.domain.WearMark
import com.lyldz.tesbik.domain.WearMarkKind
import com.lyldz.tesbik.physics.BeadRotationState
import com.lyldz.tesbik.physics.PhysicsDrawFrame
import com.lyldz.tesbik.physics.PhysicsEvent
import com.lyldz.tesbik.physics.RopeCurveMath
import com.lyldz.tesbik.physics.StrandLayoutMath
import com.lyldz.tesbik.physics.TesbihPhysicsEngine
import com.lyldz.tesbik.ui.theme.TesbihPalette
import com.lyldz.tesbik.ui.theme.WearProfile
import com.lyldz.tesbik.ui.theme.rememberReducedMotion
import com.lyldz.tesbik.ui.theme.wearProfileFor
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Bead diameter as a fraction of the full screen width (large, substantial beads). */
const val BEAD_DIAMETER_SCREEN_FRACTION = 0.28f

/** Height-based cap keeping ~6 full beads plus clipped edge beads visible. */
const val BEAD_HEIGHT_SCREEN_FRACTION = 0.118f

/** Exposed silk-thread gap between the upper and lower bead groups, in bead diameters. */
const val BEAD_OPEN_GAP_RATIO = TesbihPhysicsEngine.GAP_TO_DIAMETER_RATIO

/**
 * Finger travel that moves the active bead 1:1 from its seat in one group to
 * the other group: open gap (1.40 D) plus the bead's own diameter (1.00 D).
 */
const val BEAD_STEP_TRAVEL_RATIO = 1f + BEAD_OPEN_GAP_RATIO

private const val MAX_FRAME_DT_SEC = TesbihPhysicsEngine.MAX_DT_SEC
private const val DRAG_EPSILON = 0.001f
private const val GAP_CENTER_FRACTION = 0.47f
private const val RAD_TO_DEG = 57.29578f

/** Fixed capacities for the allocation-free per-frame draw buffers. */
private const val MAX_SLOTS = 32
private const val MAX_ITEMS = 128
private const val MAX_MOVING_ITEMS = 48
private const val MAX_PROBES = 64
private const val MAX_POLES = 256

private const val ITEM_KIND_BEAD = 0
private const val ITEM_KIND_IMAME = 1

/** Imame height in bead diameters, synchronized with [ImameGeometry]. */
private const val IMAME_HEIGHT_RATIO = ImameGeometry.HEIGHT_RATIO

/**
 * Legacy/default divider disk proportions in bead diameters. Each material now
 * consumes its own [DividerStyle] (see [DividerStyles]) whose height stays
 * safely inside the engine's 0.40 D separator seam (`DURAK_SEAM_EXTRA_D`, seat
 * at `DURAK_BEAD_HALF_D + DURAK_SEAM_EXTRA_D * 0.5f`), leaving at least
 * 0.07 D clearance above and below every disk.
 */
internal const val DIVIDER_RX_RATIO = 0.35f
internal const val DIVIDER_RY_RATIO = 0.11f

/** Stroke/rib widths as fractions of the disk half-height so they scale with it. */
private const val DIVIDER_GROOVE_W_RY = 0.0625f
private const val DIVIDER_RIB_W_RY = 0.10f
private const val DIVIDER_RIB_NODE_R_RY = 0.0406f
private const val DIVIDER_RIM_W_RY = 0.10625f
private const val DIVIDER_BOSS_RING_W_RY = 0.06875f

/** Stage-change crossfade only; there is no per-count continuous animation. */
private const val WEAR_TRANSITION_MS = 200

/** Bounded per-bead wear geometry cache (visible beads x current/previous stage). */
private const val MAX_WEAR_GEOMETRY_ENTRIES = 96
private const val MAX_WEAR_STYLE_ENTRIES = 8

/** Real bead identity shared across 33/99/100 modes and serbest cycles. */
private fun beadWearIdFor(number: Int): Int =
    Math.floorMod(number - 1, TesbihRoundModel.MAX_BEADS)

/**
 * Own-progress vertical trajectory of a moving bead: the bead travels only
 * the free open gap ([openGapPx], 1.4D) from its source stack slot until its
 * surface touches the opposite stack (progress == 1). The remaining 1.0D
 * seating slide of the stacks is owned by the engine's shared `slideOffsetD`,
 * which is already baked into [baseY]. Depending only on this bead's own
 * progress keeps rapid multi-bead pulls collision-free.
 */
internal fun movingStrandItemY(
    baseY: Float,
    direction: Int,
    progress: Float,
    openGapPx: Float,
): Float = baseY + direction * progress.coerceIn(0f, 1f) * openGapPx

/**
 * Reusable per-canvas buffers for the allocation-free draw path.
 *
 * Allocate once per size / rope node-count / palette change inside
 * `drawWithCache`; every frame resets the counts and reuses the same
 * [FloatArray]s, [IntArray]s and [Path] objects. The strand layout/cord pass
 * allocates no per-frame lists, slot/curve arrays or Path objects.
 */
private class StrandRenderCache(
    val ropeNodeCount: Int,
    d: Float,
    val h: Float,
    sheenBrush: Brush,
    palette: TesbihPalette,
    lightSign: Float,
    wearProfile: WearProfile,
) {
    // Single sampled centre curve for the frame.
    val curveX = FloatArray(ropeNodeCount)
    val curveY = FloatArray(ropeNodeCount)
    val curveDxDy = FloatArray(ropeNodeCount)
    val curveArc = FloatArray(ropeNodeCount)

    val upperSlotY = FloatArray(MAX_SLOTS)
    val lowerSlotY = FloatArray(MAX_SLOTS)

    val itemX = FloatArray(MAX_ITEMS)
    val itemY = FloatArray(MAX_ITEMS)
    val itemTilt = FloatArray(MAX_ITEMS)
    val itemNumber = IntArray(MAX_ITEMS)
    val itemWearId = IntArray(MAX_ITEMS)
    val itemKind = IntArray(MAX_ITEMS)
    var itemCount = 0

    val movingX = FloatArray(MAX_MOVING_ITEMS)
    val movingY = FloatArray(MAX_MOVING_ITEMS)
    val movingTilt = FloatArray(MAX_MOVING_ITEMS)
    val movingNumber = IntArray(MAX_MOVING_ITEMS)
    val movingWearId = IntArray(MAX_MOVING_ITEMS)
    val movingKind = IntArray(MAX_MOVING_ITEMS)
    var movingCount = 0

    val probeNumber = IntArray(MAX_PROBES)
    val probeDirection = IntArray(MAX_PROBES)
    val probeProgress = FloatArray(MAX_PROBES)
    var probeCount = 0

    val hiddenUpper = IntArray(MAX_PROBES)
    var hiddenUpperCount = 0
    val hiddenLower = IntArray(MAX_PROBES)
    var hiddenLowerCount = 0

    val poleX = FloatArray(MAX_POLES)
    val poleY = FloatArray(MAX_POLES)
    val poleTilt = FloatArray(MAX_POLES)
    val poleGapBelow = BooleanArray(MAX_POLES)
    var poleCount = 0

    val cordPath = Path()
    // Reused geometry scratch paths for bead/imame drawing (no per-frame Path
    // allocation).
    val beadClipPath = Path()
    val beadWearClipPath = Path()
    val beadWearMarkPath = Path()
    val beadBandPath = Path()
    val beadFinePath = Path()
    val beadWispPath = Path()
    val imameBodyPath = Path()
    val imameVeinAPath = Path()
    val imameVeinBPath = Path()
    val imameStripePath = Path()
    val imameBandPath = Path()
    val imameArcPath = Path()
    val imameVeinStrokeA = Stroke(width = d * 0.018f, cap = StrokeCap.Round)
    val imameVeinStrokeB = Stroke(width = d * 0.012f, cap = StrokeCap.Round)
    val imameBandEdgeStroke = Stroke(width = d * 0.010f, cap = StrokeCap.Round)
    val imameBandThinEdgeStroke = Stroke(width = d * 0.007f, cap = StrokeCap.Round)
    val imameSpecStripeStroke = Stroke(width = d * 0.050f, cap = StrokeCap.Round)
    val imameOutlineStroke = Stroke(width = d * 0.012f, join = StrokeJoin.Round)
    val cordShadowOuter = Stroke(
        width = d * 0.095f * 2.10f,
        cap = StrokeCap.Round,
        join = StrokeJoin.Round,
    )
    val cordShadowMid = Stroke(
        width = d * 0.095f * 1.48f,
        cap = StrokeCap.Round,
        join = StrokeJoin.Round,
    )
    val cordShadowInner = Stroke(
        width = d * 0.095f * 1.04f,
        cap = StrokeCap.Round,
        join = StrokeJoin.Round,
    )
    val cordBodyStroke = Stroke(
        width = d * 0.095f,
        cap = StrokeCap.Round,
        join = StrokeJoin.Round,
    )
    val cordBaseStroke = Stroke(
        width = d * 0.095f * 0.78f,
        cap = StrokeCap.Round,
        join = StrokeJoin.Round,
    )
    val cordHighlightStroke = Stroke(
        width = d * 0.095f * 0.34f,
        cap = StrokeCap.Round,
        join = StrokeJoin.Round,
    )
    val cordSheenStroke = Stroke(
        width = d * 0.095f * 0.18f,
        cap = StrokeCap.Round,
        join = StrokeJoin.Round,
    )
    val cordSheenBrush: Brush = sheenBrush

    // Gradient stop arrays are immutable per palette / light direction and
    // are reused by divider-disk and imame shading (no per-frame arrayOf).
    val dividerCoinStops: Array<Pair<Float, Color>> = if (lightSign >= 0f) arrayOf(
        0.00f to palette.durakGroove,
        0.12f to palette.durakDark,
        0.36f to palette.durakDark,
        0.54f to palette.durakBase,
        0.74f to palette.durakLight,
        0.90f to palette.durakBase,
        1.00f to palette.durakDark,
    ) else arrayOf(
        0.00f to palette.durakDark,
        0.10f to palette.durakBase,
        0.26f to palette.durakLight,
        0.46f to palette.durakBase,
        0.66f to palette.durakDark,
        0.88f to palette.durakDark,
        1.00f to palette.durakGroove,
    )
    val dividerFaceStops: Array<Pair<Float, Color>> = if (lightSign >= 0f) arrayOf(
        0.00f to palette.durakDark,
        0.20f to palette.durakDark,
        0.46f to palette.durakBase,
        0.70f to palette.durakLight,
        0.88f to palette.durakBase,
        1.00f to palette.durakDark,
    ) else arrayOf(
        0.00f to palette.durakDark,
        0.12f to palette.durakBase,
        0.30f to palette.durakLight,
        0.54f to palette.durakBase,
        0.80f to palette.durakDark,
        1.00f to palette.durakDark,
    )
    val dividerBossStops: Array<Pair<Float, Color>> = if (lightSign >= 0f) arrayOf(
        0.00f to palette.durakDark,
        0.30f to palette.durakBase,
        0.64f to palette.durakLight,
        0.86f to palette.durakBase,
        1.00f to palette.durakDark,
    ) else arrayOf(
        0.00f to palette.durakDark,
        0.14f to palette.durakBase,
        0.36f to palette.durakLight,
        0.70f to palette.durakBase,
        1.00f to palette.durakDark,
    )
    val imameBodyStops: Array<Pair<Float, Color>> = if (lightSign >= 0f) arrayOf(
        0.00f to palette.beadShadow,
        0.10f to palette.beadDeep,
        0.28f to palette.beadCore,
        0.48f to palette.beadMid,
        0.72f to palette.beadLight,
        0.90f to palette.beadHighlight,
        1.00f to palette.beadHighlight,
    ) else arrayOf(
        0.00f to palette.beadHighlight,
        0.10f to palette.beadHighlight,
        0.28f to palette.beadLight,
        0.52f to palette.beadMid,
        0.72f to palette.beadCore,
        0.90f to palette.beadDeep,
        1.00f to palette.beadShadow,
    )
    val imameCollarStops: Array<Pair<Float, Color>> = if (lightSign >= 0f) arrayOf(
        0.00f to palette.durakGroove,
        0.12f to palette.durakDark,
        0.36f to palette.durakDark,
        0.56f to palette.durakBase,
        0.78f to palette.durakLight,
        0.92f to palette.durakBase,
        1.00f to palette.durakDark,
    ) else arrayOf(
        0.00f to palette.durakDark,
        0.08f to palette.durakBase,
        0.22f to palette.durakLight,
        0.44f to palette.durakBase,
        0.64f to palette.durakDark,
        0.88f to palette.durakDark,
        1.00f to palette.durakGroove,
    )
    val imameNeckStops: Array<Pair<Float, Color>> = if (lightSign >= 0f) arrayOf(
        0.00f to palette.durakGroove,
        0.34f to palette.durakBase,
        0.74f to palette.durakLight,
        1.00f to palette.durakBase,
    ) else arrayOf(
        0.00f to palette.durakLight,
        0.26f to palette.durakBase,
        0.66f to palette.durakBase,
        1.00f to palette.durakGroove,
    )
    val imameFinialStops: Array<Pair<Float, Color>> = if (lightSign >= 0f) arrayOf(
        0.00f to palette.durakGroove,
        0.45f to palette.durakBase,
        1.00f to palette.durakLight,
    ) else arrayOf(
        0.00f to palette.durakLight,
        0.55f to palette.durakBase,
        1.00f to palette.durakGroove,
    )
    val imameBaseStops: Array<Pair<Float, Color>> = if (lightSign >= 0f) arrayOf(
        0.00f to palette.durakGroove,
        0.34f to palette.durakBase,
        0.72f to palette.durakLight,
        1.00f to palette.durakBase,
    ) else arrayOf(
        0.00f to palette.durakLight,
        0.28f to palette.durakBase,
        0.66f to palette.durakBase,
        1.00f to palette.durakGroove,
    )
    val imameOutlineStops: Array<Pair<Float, Color>> = if (lightSign >= 0f) arrayOf(
        0.00f to palette.beadShadow.copy(alpha = 0.32f),
        0.42f to palette.beadRim.copy(alpha = 0.10f),
        1.00f to palette.beadHighlight.copy(alpha = 0.44f),
    ) else arrayOf(
        0.00f to palette.beadHighlight.copy(alpha = 0.44f),
        0.58f to palette.beadRim.copy(alpha = 0.10f),
        1.00f to palette.beadShadow.copy(alpha = 0.32f),
    )
    // Cached radial wear brushes for the imame (drawn through a translate /
    // scale ellipse so the gradient follows the turned silhouette without
    // per-frame allocation). Stops mirror buildWearStyle: patina deepens toward
    // the rim and edgeTint stays transparent across the whole center.
    val imameWearRadius: Float = d * ImameGeometry.HEIGHT_RATIO * 0.5f
    val imameWearPatinaBrush: Brush = Brush.radialGradient(
        0.00f to Color.Transparent,
        0.54f to Color.Transparent,
        0.74f to wearProfile.patinaColor.copy(alpha = 0.55f),
        0.90f to wearProfile.patinaColor.copy(alpha = 0.82f),
        1.00f to wearProfile.deepenColor.copy(alpha = 1.00f),
        center = Offset.Zero,
        radius = imameWearRadius,
    )
    val imameWearEdgeBrush: Brush = Brush.radialGradient(
        0.00f to Color.Transparent,
        0.60f to Color.Transparent,
        0.76f to Color.Transparent,
        0.80f to wearProfile.edgeTint.copy(alpha = 0.24f),
        0.92f to wearProfile.edgeTint.copy(alpha = 0.62f),
        1.00f to wearProfile.edgeTint.copy(alpha = 1.00f),
        center = Offset.Zero,
        radius = imameWearRadius,
    )

    // Scratch results of the last curve sample (no allocation).
    var sampledX = 0f
    var sampledY = 0f
    var sampledDxDy = 0f
    var sampledTiltDeg = 0f

    fun resetFrameCounts() {
        itemCount = 0
        movingCount = 0
        probeCount = 0
        hiddenUpperCount = 0
        hiddenLowerCount = 0
        poleCount = 0
    }

    fun sampleAtY(y: Float) {
        // Evaluate the exact same Catmull-Rom cubic Bezier that draws the cord,
        // so every bead centre / divider / hole sits exactly on the silk.
        sampledX = RopeCurveMath.screenXAtY(curveX, ropeNodeCount, h, y)
        val rawSlope = RopeCurveMath.screenSlopeDxDyAtY(curveX, ropeNodeCount, h, y)
        val rawTiltDeg = atan2(rawSlope, 1f) * RAD_TO_DEG
        // Damp the raw tangent into a shared, bounded tilt. The matching slope
        // is reused for pole placement so holes, cord entry/exit, cut silhouettes
        // and wear marks all agree on one orientation.
        sampledTiltDeg = BeadCutGeometry.dampedTiltDegrees(rawTiltDeg)
        sampledDxDy = BeadCutGeometry.tangentSlopeForTiltDegrees(sampledTiltDeg)
    }

    fun sampleTiltDegAtY(y: Float): Float {
        sampleAtY(y)
        return sampledTiltDeg
    }

    /** Cumulative arc length at screen height [y] (linear between nodes). */
    fun arcAtY(y: Float): Float {
        val n = ropeNodeCount
        val u = (y / h) * (n - 1)
        return when {
            u <= 0f -> curveArc[0]
            u >= n - 1 -> curveArc[n - 1]
            else -> {
                val i = u.toInt()
                val f = u - i
                curveArc[i] + (curveArc[i + 1] - curveArc[i]) * f
            }
        }
    }

    /**
     * Samples the centre curve at an arc-length position, scanning forward
     * from [startNode]. Writes [sampledX], [sampledY] and [sampledDxDy] and
     * returns the node index as the next hint.
     */
    fun sampleByArc(arcPos: Float, startNode: Int): Int {
        val n = ropeNodeCount
        val target = arcPos.coerceIn(0f, curveArc[n - 1])
        var node = startNode.coerceIn(0, n - 2)
        while (node < n - 2 && curveArc[node + 1] < target) node++
        while (node > 0 && curveArc[node] > target) node--
        val seg = curveArc[node + 1] - curveArc[node]
        val f = if (seg > 1e-4f) ((target - curveArc[node]) / seg).coerceIn(0f, 1f) else 0f
        sampledX = curveX[node] + (curveX[node + 1] - curveX[node]) * f
        sampledY = curveY[node] + (curveY[node + 1] - curveY[node]) * f
        sampledDxDy = curveDxDy[node] + (curveDxDy[node + 1] - curveDxDy[node]) * f
        return node
    }
}

/**
 * Cached backdrop resources built once per size/palette change (no per-frame
 * allocations): warm focal spotlight, side/vertical vignettes and lightweight
 * deterministic film grain points.
 */
private class StrandBackdrop(
    val spotlightBrush: Brush,
    val lightWashBrush: Brush,
    val sideVignetteBrush: Brush,
    val verticalVignetteBrush: Brush,
    val gapGlowBrush: Brush,
    val gapGlowCenter: Offset,
    val gapGlowRadius: Float,
    val grainPoints: List<Offset>,
    val grainColor: Color,
    val grainStrokeWidth: Float,
)

private fun buildStrandBackdrop(
    w: Float,
    h: Float,
    d: Float,
    palette: TesbihPalette,
    lightSign: Float,
): StrandBackdrop {
    val lightFromRight = lightSign >= 0f
    val oled = palette.oledBlack
    val glow = palette.atmosphereGlow
    // Dramatic key light biased to the upper-right (mirrored for left-hand).
    val spotCenter = Offset(
        x = w * (if (lightFromRight) 0.68f else 0.32f),
        y = h * 0.42f,
    )
    val spotRadius = max(h * 0.64f, w * 1.24f)
    val warmLight = lerp(palette.beadLight, glow, 0.58f)
    val warmAccent = lerp(palette.accent, glow, 0.50f)
    // Pure OLED black keeps only the 3D bead/thread/durak lighting: broad
    // spotlight, material wash and side vignette all drop to alpha 0.
    val spotlight = if (oled) {
        Brush.radialGradient(
            0.00f to warmLight.copy(alpha = 0f),
            0.22f to warmAccent.copy(alpha = 0f),
            0.50f to palette.threadBase.copy(alpha = 0f),
            1.00f to Color.Transparent,
            center = spotCenter,
            radius = spotRadius,
        )
    } else {
        Brush.radialGradient(
            0.00f to warmLight.copy(alpha = 0.27f),
            0.22f to warmAccent.copy(alpha = 0.14f),
            0.50f to palette.threadBase.copy(alpha = 0.038f),
            1.00f to Color.Transparent,
            center = spotCenter,
            radius = spotRadius,
        )
    }
    val lightWashAlpha = if (oled) 0f else 1f
    val lightWash = Brush.horizontalGradient(
        *(if (lightFromRight) arrayOf(
            0.00f to Color.Transparent,
            0.42f to Color.Transparent,
            0.66f to glow.copy(alpha = 0.065f * lightWashAlpha),
            0.86f to glow.copy(alpha = 0.16f * lightWashAlpha),
            1.00f to glow.copy(alpha = 0.25f * lightWashAlpha),
        ) else arrayOf(
            0.00f to glow.copy(alpha = 0.25f * lightWashAlpha),
            0.14f to glow.copy(alpha = 0.16f * lightWashAlpha),
            0.34f to glow.copy(alpha = 0.065f * lightWashAlpha),
            0.58f to Color.Transparent,
            1.00f to Color.Transparent,
        )),
        startX = 0f,
        endX = w,
    )
    val shadow = palette.atmosphereShadow
    val sideVignetteAlpha = if (oled) 0f else 1f
    val sideVignette = Brush.horizontalGradient(
        *(if (lightFromRight) arrayOf(
            0.00f to shadow.copy(alpha = 0.46f * sideVignetteAlpha),
            0.16f to shadow.copy(alpha = 0.22f * sideVignetteAlpha),
            0.36f to shadow.copy(alpha = 0.05f * sideVignetteAlpha),
            0.54f to Color.Transparent,
            1.00f to Color.Transparent,
        ) else arrayOf(
            0.00f to Color.Transparent,
            0.46f to Color.Transparent,
            0.64f to shadow.copy(alpha = 0.05f * sideVignetteAlpha),
            0.84f to shadow.copy(alpha = 0.22f * sideVignetteAlpha),
            1.00f to shadow.copy(alpha = 0.46f * sideVignetteAlpha),
        )),
        startX = 0f,
        endX = w,
    )
    val verticalVignette = Brush.verticalGradient(
        0.00f to Color.Black.copy(alpha = 0.68f),
        0.09f to Color.Black.copy(alpha = 0.34f),
        0.22f to Color.Transparent,
        0.78f to Color.Transparent,
        0.91f to Color.Black.copy(alpha = 0.38f),
        1.00f to Color.Black.copy(alpha = 0.72f),
        startY = 0f,
        endY = h,
    )
    val r = d * 0.5f
    val gapGlowRadius = r * 2.1f
    val gapGlowCenter = Offset(
        w * 0.5f + lightSign * r * 0.18f,
        h * GAP_CENTER_FRACTION + r * 0.08f,
    )
    val gapGlowBrush = Brush.radialGradient(
        0.00f to palette.beadLight.copy(alpha = if (oled) 0f else 0.13f),
        0.44f to palette.threadBase.copy(alpha = if (oled) 0f else 0.055f),
        1.00f to Color.Transparent,
        center = gapGlowCenter,
        radius = gapGlowRadius,
    )
    val grainCount = 150
    val grainPoints = ArrayList<Offset>(grainCount)
    for (i in 0 until grainCount) {
        val gx = hash01(i, 101) * w
        val gy = hash01(i, 211) * h
        grainPoints.add(Offset(gx, gy))
    }
    return StrandBackdrop(
        spotlightBrush = spotlight,
        lightWashBrush = lightWash,
        sideVignetteBrush = sideVignette,
        verticalVignetteBrush = verticalVignette,
        gapGlowBrush = gapGlowBrush,
        gapGlowCenter = gapGlowCenter,
        gapGlowRadius = gapGlowRadius,
        grainPoints = grainPoints,
        grainColor = Color(0xFFFFF4E0).copy(alpha = if (oled) 0f else 0.036f),
        grainStrokeWidth = max(1.1f, d * 0.006f),
    )
}

private enum class WearLayer { STAIN, PEEL, FLAKE, CRACK, SCRATCH, CHIP }

private class WearPathEntry(
    val path: Path,
    val layer: WearLayer,
    val strong: Boolean,
)

private class WearGeometry(
    val entries: List<WearPathEntry>,
    val marks: List<WearMark>,
)

private class WearStyle(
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
private val EMPTY_STAGE_ARRAY = IntArray(0)

private class WearFrame {
    var active: Boolean = false
    var profile: WearProfile? = null
    var style: WearStyle? = null
    var r: Float = 0f
    var materialOrdinal: Int = 0
    var beadCutOrdinal: Int = 0
    var seed: Long = 0L
    var algorithmVersion: Int = 1
    var currentStages: IntArray = EMPTY_STAGE_ARRAY
    var previousStages: IntArray = EMPTY_STAGE_ARRAY
    var crossfade: Float = 1f

    fun currentStageFor(beadId: Int): Int {
        val stages = currentStages
        val stage = if (beadId >= 0 && beadId < stages.size) stages[beadId] else 0
        return stage.coerceIn(0, BeadWearModel.MAX_STAGE)
    }

    fun previousStageFor(beadId: Int): Int {
        val stages = previousStages
        val stage = if (beadId >= 0 && beadId < stages.size) stages[beadId] else 0
        return stage.coerceIn(0, BeadWearModel.MAX_STAGE)
    }
}

private fun fillPerBeadStages(lifetimeTotal: Long, seed: Long, out: IntArray) {
    for (i in out.indices) {
        out[i] = BeadWearModel.stageForBead(lifetimeTotal, seed, i)
    }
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
 * resulting events to the ViewModel. Drawing reads the reusable
 * `physicsEngine.prepareDrawFrame()` view directly inside the Canvas draw
 * lambda; a per-frame `Long` state read in the draw scope invalidates only the
 * draw phase, so the rest of the screen never recomposes per frame.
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
    wearLifetime: Long = 0L,
    wearSeed: Long = 0L,
    wearAlgorithmVersion: Int = BeadWearModel.WEAR_ALGORITHM_VERSION,
    lightFromRight: Boolean = true,
    beadCut: BeadCut = BeadCut.KURE,
    hitTargets: StrandHitTargets? = null,
) {
    val currentOnEvents by rememberUpdatedState(onPhysicsEvents)
    val latestWearSeed = rememberUpdatedState(wearSeed)
    val latestWearAlgorithmVersion = rememberUpdatedState(wearAlgorithmVersion)
    val latestWearEnabled = rememberUpdatedState(wearEnabled)
    val latestWearLifetime = rememberUpdatedState(wearLifetime)
    val frameTick = remember { mutableLongStateOf(0L) }
    val reducedMotion = rememberReducedMotion()
    val wearProfile = remember(palette.material) { wearProfileFor(palette.material) }
    val wearRenderCache = remember { WearRenderCache() }
    val wearFrame = remember { WearFrame() }
    val effectiveLifetime = if (wearEnabled) wearLifetime.coerceAtLeast(0L) else 0L
    val currentStages = remember {
        IntArray(TesbihRoundModel.MAX_BEADS).also { stages ->
            fillPerBeadStages(effectiveLifetime, wearSeed, stages)
        }
    }
    val previousStages = remember { currentStages.copyOf() }
    val stageGeneration = remember { mutableIntStateOf(0) }
    val transition = remember { Animatable(1f) }
    val lastMaterialState = remember { mutableStateOf(palette.material) }
    val lastSeedState = remember { mutableLongStateOf(wearSeed) }
    val lastWearEnabledState = remember { mutableStateOf(wearEnabled) }
    val lastLifetimeState = remember { mutableLongStateOf(effectiveLifetime) }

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

    // Per-bead stages are recomputed only when the permanent lifetime count,
    // seed, material or wear toggle changes. A crossing bead crossfades its
    // own marks over <=200 ms; material/seed/toggle changes snap immediately
    // so no previous material's wear can bleed through.
    LaunchedEffect(palette.material, wearSeed, wearEnabled, effectiveLifetime) {
        val materialChanged = palette.material != lastMaterialState.value
        val seedChanged = wearSeed != lastSeedState.longValue
        val enabledChanged = wearEnabled != lastWearEnabledState.value
        val lifetimeChanged = effectiveLifetime != lastLifetimeState.longValue
        lastMaterialState.value = palette.material
        lastSeedState.longValue = wearSeed
        lastWearEnabledState.value = wearEnabled
        lastLifetimeState.longValue = effectiveLifetime
        if (materialChanged || seedChanged || enabledChanged) {
            fillPerBeadStages(effectiveLifetime, wearSeed, currentStages)
            currentStages.copyInto(previousStages)
            transition.snapTo(1f)
            stageGeneration.intValue++
            return@LaunchedEffect
        }
        if (!lifetimeChanged) return@LaunchedEffect
        currentStages.copyInto(previousStages)
        var anyChanged = false
        for (i in currentStages.indices) {
            val next = BeadWearModel.stageForBead(effectiveLifetime, wearSeed, i)
            if (next != currentStages[i]) anyChanged = true
            currentStages[i] = next
        }
        if (!anyChanged) {
            currentStages.copyInto(previousStages)
            transition.snapTo(1f)
            stageGeneration.intValue++
            return@LaunchedEffect
        }
        stageGeneration.intValue++
        if (reducedMotion) {
            transition.snapTo(1f)
            currentStages.copyInto(previousStages)
        } else {
            transition.snapTo(0f)
            transition.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = WEAR_TRANSITION_MS),
            )
            currentStages.copyInto(previousStages)
        }
    }

    // The builder reads only static cache inputs (size, material, profile) and
    // prepares WearStyle. Stage/transition/seed and bead positions are read in
    // the draw lambda, so the 200 ms crossfade never re-runs the builder.
    Spacer(
        modifier = modifier.drawWithCache {
            val w = size.width
            val h = size.height
            val d = min(min(beadDiameterPx, w * 0.82f), h * 0.16f).coerceAtLeast(8f)
            val r = d * 0.5f
            val lightSign = if (lightFromRight) 1f else -1f
            val backdrop = buildStrandBackdrop(
                w = w,
                h = h,
                d = d,
                palette = palette,
                lightSign = lightSign,
            )
            val materialOrdinal = palette.material.ordinal
            val beadCutOrdinal = beadCut.ordinal
            val styleKey = wearStyleKey(
                r = r,
                materialOrdinal = materialOrdinal,
                motifOrdinal = wearProfile.motif.ordinal,
                beadCutOrdinal = beadCutOrdinal,
            )
            val style = wearRenderCache.getStyle(styleKey) ?: buildWearStyle(r, wearProfile).also {
                wearRenderCache.putStyle(styleKey, it)
            }
            physicsEngine.setViewport(
                heightInBeadDiameters = h / d,
                gapCenterFraction = GAP_CENTER_FRACTION,
            )
            val renderCache = StrandRenderCache(
                ropeNodeCount = physicsEngine.rope.nodeCount,
                d = d,
                h = h,
                sheenBrush = Brush.verticalGradient(
                    0.00f to Color.Transparent,
                    0.20f to palette.threadHighlight.copy(alpha = 0.68f),
                    0.52f to palette.threadHighlight.copy(alpha = 0.40f),
                    0.82f to palette.threadHighlight.copy(alpha = 0.58f),
                    1.00f to Color.Transparent,
                    startY = 0f,
                    endY = h,
                ),
                palette = palette,
                lightSign = lightSign,
                wearProfile = wearProfile,
            )
            onDrawBehind {
                // Draw-phase state read: schedules the next draw without recomposition.
                @Suppress("UNUSED_VARIABLE")
                val tick = frameTick.longValue
                @Suppress("UNUSED_VARIABLE")
                val generation = stageGeneration.intValue
                val lifetime = if (latestWearEnabled.value) {
                    latestWearLifetime.value.coerceAtLeast(0L)
                } else {
                    0L
                }
                wearFrame.r = r
                wearFrame.profile = wearProfile
                wearFrame.materialOrdinal = materialOrdinal
                wearFrame.beadCutOrdinal = beadCutOrdinal
                wearFrame.seed = latestWearSeed.value
                wearFrame.algorithmVersion = latestWearAlgorithmVersion.value
                wearFrame.currentStages = currentStages
                wearFrame.previousStages = previousStages
                wearFrame.crossfade = transition.value.coerceIn(0f, 1f)
                wearFrame.style = style
                wearFrame.active = lifetime > 0L
                drawStrand(
                    frame = physicsEngine.prepareDrawFrame(),
                    engine = physicsEngine,
                    palette = palette,
                    requestedDiameterPx = beadDiameterPx,
                    wearFrame = wearFrame,
                    wearRenderCache = wearRenderCache,
                    backdrop = backdrop,
                    lightSign = lightSign,
                    renderCache = renderCache,
                    beadCut = beadCut,
                    hitTargets = hitTargets,
                )
            }
        }
    )
}

// ---------------------------------------------------------------------------
// Visual wear: cached brushes/paths, deterministic marks, stage crossfade
// ---------------------------------------------------------------------------

private fun wearStyleKey(
    r: Float,
    materialOrdinal: Int,
    motifOrdinal: Int,
    beadCutOrdinal: Int,
): Long =
    mixWearKey(
        r.toRawBits().toLong(),
        materialOrdinal.toLong(),
        motifOrdinal.toLong(),
        beadCutOrdinal.toLong(),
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
    beadCutOrdinal: Int,
): Long = mixWearKey(
    r.toRawBits().toLong(),
    materialOrdinal.toLong(),
    seed,
    beadId.toLong(),
    visibleStage.toLong(),
    algorithmVersion.toLong(),
    beadCutOrdinal.toLong(),
)

private fun mixWearKey(
    a: Long,
    b: Long,
    c: Long,
    d: Long,
    e: Long,
    f: Long,
    g: Long,
): Long {
    var h = -7046029254386353131L
    h = mixWearStep(h, a)
    h = mixWearStep(h, b)
    h = mixWearStep(h, c)
    h = mixWearStep(h, d)
    h = mixWearStep(h, e)
    h = mixWearStep(h, f)
    h = mixWearStep(h, g)
    return h
}

private fun mixWearStep(h: Long, value: Long): Long {
    var z = h xor (value + -7046029254386353131L + (h shl 6) + (h ushr 2))
    z = (z xor (z ushr 30)) * -4658895280553007687L
    z = (z xor (z ushr 27)) * -7723592293110705685L
    return z xor (z ushr 31)
}

private fun buildWearStyle(r: Float, profile: WearProfile): WearStyle {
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
    return WearGeometry(entries, marks)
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
    drawCache: StrandRenderCache,
    lightSign: Float,
    beadCut: BeadCut,
    tiltDeg: Float,
    yaw: Float = 0f,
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
            beadCutOrdinal = frame.beadCutOrdinal,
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
        val shapePath = buildBeadCutPath(
            path = drawCache.beadWearClipPath,
            cx = 0f,
            cy = 0f,
            r = r,
            cut = beadCut,
            tiltDeg = tiltDeg,
        )
        clipPath(shapePath) {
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
                val safeYaw = BeadRotationState.wrapAngleRad(yaw)
                val isRotated = abs(safeYaw) > 0.002f
                if (!isRotated) {
                    if (beadCut == BeadCut.KURE) {
                        drawWearGeometry(geometry, profile, style, alpha)
                    } else {
                        // Wear marks are generated in the unit-circle frame:
                        // compress the narrow axis and rotate the mark paths with
                        // the bead silhouette, while the light wash above stays in
                        // the global key-light frame.
                        rotate(
                            degrees = BeadCutGeometry.rotationDegrees(tiltDeg),
                            pivot = Offset.Zero,
                        ) {
                            scale(
                                scaleX = BeadCutGeometry.wearScaleX(beadCut),
                                scaleY = 1f,
                                pivot = Offset.Zero,
                            ) {
                                drawWearGeometry(geometry, profile, style, alpha)
                            }
                        }
                    }
                } else {
                    val scaleX = BeadCutGeometry.wearScaleX(beadCut)
                    rotate(
                        degrees = BeadCutGeometry.rotationDegrees(tiltDeg),
                        pivot = Offset.Zero,
                    ) {
                        drawRotatedWearMarks(
                            marks = geometry.marks,
                            r = r,
                            scaleX = scaleX,
                            yaw = safeYaw,
                            phiOffset = 0f,
                            profile = profile,
                            style = style,
                            alpha = alpha,
                            scratchPath = drawCache.beadWearMarkPath,
                        )
                        // Deterministic back-side patina wraps in when turned past 90 deg.
                        drawRotatedWearMarks(
                            marks = geometry.marks,
                            r = r,
                            scaleX = scaleX,
                            yaw = safeYaw,
                            phiOffset = PI.toFloat(),
                            profile = profile,
                            style = style,
                            alpha = alpha * 0.90f,
                            scratchPath = drawCache.beadWearMarkPath,
                        )
                    }
                }
            }
            // Keep wear matte/scratches inside the same right-to-left
            // terminator as the bead body so they never fight the key light.
            drawCircle(
                brush = Brush.linearGradient(
                    0.00f to Color.Black.copy(alpha = 0.30f),
                    0.38f to Color.Black.copy(alpha = 0.12f),
                    0.66f to Color.Transparent,
                    start = Offset(-lightSign * r, 0f),
                    end = Offset(lightSign * r, 0f),
                ),
                radius = r,
                center = Offset.Zero,
                alpha = (0.80f * surface).coerceIn(0f, 1f),
            )
        }
    }
}

private fun DrawScope.drawWearGeometry(
    geometry: WearGeometry,
    profile: WearProfile,
    style: WearStyle,
    alpha: Float,
) {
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

private fun DrawScope.drawRotatedWearMarks(
    marks: List<WearMark>,
    r: Float,
    scaleX: Float,
    yaw: Float,
    phiOffset: Float,
    profile: WearProfile,
    style: WearStyle,
    alpha: Float,
    scratchPath: Path,
) {
    val rx = r * scaleX
    for (i in marks.indices) {
        val mark = marks[i]
        val markPhi = asin(mark.x.coerceIn(-0.98f, 0.98f)) + phiOffset
        val z = BeadRotationState.projectedCos(markPhi, yaw)
        val fade = BeadRotationState.limbFade(z)
        if (fade <= 0.002f) continue
        val markAlpha = alpha * fade * if (mark.exposure >= 0.55f) 1f else 0.45f
        when (mark.kind) {
            WearMarkKind.SCRATCH, WearMarkKind.CRACK -> {
                val sPhi = asin(mark.x.coerceIn(-0.98f, 0.98f)) + phiOffset
                val cPhi = asin(mark.controlX.coerceIn(-0.98f, 0.98f)) + phiOffset
                val ePhi = asin(mark.endX.coerceIn(-0.98f, 0.98f)) + phiOffset
                val sx = BeadRotationState.projectedSin(sPhi, yaw) * rx
                val sy = mark.y * r
                val cx = BeadRotationState.projectedSin(cPhi, yaw) * rx
                val cy = mark.controlY * r
                val ex = BeadRotationState.projectedSin(ePhi, yaw) * rx
                val ey = mark.endY * r
                scratchPath.reset()
                scratchPath.moveTo(sx, sy)
                scratchPath.cubicTo(
                    sx + (2f / 3f) * (cx - sx),
                    sy + (2f / 3f) * (cy - sy),
                    ex + (2f / 3f) * (cx - ex),
                    ey + (2f / 3f) * (cy - ey),
                    ex,
                    ey,
                )
                if (mark.kind == WearMarkKind.CRACK) {
                    drawPath(
                        path = scratchPath,
                        color = profile.crackColor,
                        alpha = (markAlpha * 0.80f).coerceIn(0f, 1f),
                        style = style.crackStroke,
                    )
                } else {
                    drawPath(
                        path = scratchPath,
                        color = profile.scratchColor,
                        alpha = (markAlpha * 0.70f).coerceIn(0f, 1f),
                        style = style.scratchStroke,
                    )
                }
            }
            WearMarkKind.CHIP, WearMarkKind.FLAKE, WearMarkKind.PEEL, WearMarkKind.STAIN -> {
                val vertices = when (mark.kind) {
                    WearMarkKind.CHIP -> 5
                    WearMarkKind.FLAKE -> 7
                    WearMarkKind.PEEL -> 8
                    else -> 11
                }
                val angular = mark.kind == WearMarkKind.CHIP
                val cx = BeadRotationState.projectedSin(markPhi, yaw) * rx
                val cy = mark.y * r
                val radius = mark.radius * r
                val cosR = cos(mark.rotation)
                val sinR = sin(mark.rotation)
                val foreshortenX = z * scaleX
                scratchPath.reset()
                for (v in 0 until vertices) {
                    val theta = (v.toFloat() / vertices) * (Math.PI.toFloat() * 2f)
                    val wobble = if (angular) {
                        0.72f + 0.34f * sin(mark.shapeSeed * 17.31f + v * 5.17f)
                    } else {
                        0.86f + 0.16f * sin(mark.shapeSeed * 12.9898f + v * 4.1414f)
                    }
                    val lx = cos(theta) * radius * wobble
                    val ly = sin(theta) * radius * mark.elongation * wobble
                    val px = cx + (lx * cosR - ly * sinR) * foreshortenX
                    val py = cy + lx * sinR + ly * cosR
                    if (v == 0) scratchPath.moveTo(px, py) else scratchPath.lineTo(px, py)
                }
                scratchPath.close()
                when (mark.kind) {
                    WearMarkKind.STAIN -> drawPath(
                        path = scratchPath,
                        color = profile.stainColor,
                        alpha = (markAlpha * 0.42f).coerceIn(0f, 1f),
                    )
                    WearMarkKind.PEEL -> drawPath(
                        path = scratchPath,
                        color = profile.peelColor,
                        alpha = (markAlpha * 0.78f).coerceIn(0f, 1f),
                    )
                    WearMarkKind.FLAKE -> {
                        drawPath(
                            path = scratchPath,
                            color = profile.flakeColor,
                            alpha = (markAlpha * 0.80f).coerceIn(0f, 1f),
                        )
                        drawPath(
                            path = scratchPath,
                            color = profile.edgeTint,
                            alpha = (markAlpha * 0.55f).coerceIn(0f, 1f),
                            style = style.patchEdgeStroke,
                        )
                    }
                    WearMarkKind.CHIP -> {
                        drawPath(
                            path = scratchPath,
                            color = profile.chipColor,
                            alpha = (markAlpha * 0.88f).coerceIn(0f, 1f),
                        )
                        drawPath(
                            path = scratchPath,
                            color = profile.edgeTint,
                            alpha = (markAlpha * 0.62f).coerceIn(0f, 1f),
                            style = style.patchEdgeStroke,
                        )
                    }
                    else -> Unit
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
    bodySeed: Int,
    wearBeadId: Int,
    frame: WearFrame,
    renderCache: WearRenderCache,
    drawCache: StrandRenderCache,
    depthShade: Float = 0f,
    lightSign: Float = 1f,
    beadCut: BeadCut = BeadCut.KURE,
    tiltDeg: Float = 0f,
    yaw: Float = 0f,
) {
    val shade = depthShade.coerceIn(0f, 1f)
    val illumination = (1.10f - 0.45f * shade).coerceIn(0.80f, 1.10f)
    if (!frame.active) {
        drawBeadBody(
            cx, cy, r, palette, bodySeed, 1f, illumination, lightSign, drawCache,
            beadCut = beadCut, tiltDeg = tiltDeg, yaw = yaw,
        )
        drawDepthShade(cx, cy, r, shade, beadCut, tiltDeg, drawCache)
        return
    }
    val profile = frame.profile
    if (profile == null) {
        drawBeadBody(
            cx, cy, r, palette, bodySeed, 1f, illumination, lightSign, drawCache,
            beadCut = beadCut, tiltDeg = tiltDeg, yaw = yaw,
        )
        drawDepthShade(cx, cy, r, shade, beadCut, tiltDeg, drawCache)
        return
    }
    // Each bead uses its own permanent stage, so beads on screen never share
    // one global wear stage.
    val currentStage = frame.currentStageFor(wearBeadId)
    val previousStage = frame.previousStageFor(wearBeadId)
    val durability = BeadWearModel.beadDurability(frame.seed, wearBeadId)
    val currentNormalized = if (currentStage > 0) {
        BeadWearModel.normalizedWearForStage(currentStage)
    } else {
        0f
    }
    val previousNormalized = if (previousStage > 0) {
        BeadWearModel.normalizedWearForStage(previousStage)
    } else {
        0f
    }
    val currentEffective = if (currentStage > 0) {
        BeadWearModel.effectiveWear(currentNormalized, durability)
    } else {
        0f
    }
    val previousEffective = if (previousStage > 0) {
        BeadWearModel.effectiveWear(previousNormalized, durability)
    } else {
        0f
    }
    val changingStage = previousStage != currentStage
    val displayEffective = if (changingStage) {
        previousEffective + (currentEffective - previousEffective) * frame.crossfade
    } else {
        currentEffective
    }
    val glossFactor = (1f - profile.dullness * displayEffective * 0.95f)
        .coerceIn(0.05f, 1f)
    drawBeadBody(
        cx, cy, r, palette, bodySeed, glossFactor, illumination, lightSign, drawCache,
        beadCut = beadCut, tiltDeg = tiltDeg, yaw = yaw,
    )

    if (previousStage > 0 && changingStage && frame.crossfade < 1f) {
        drawBeadWear(
            cx = cx,
            cy = cy,
            r = r,
            beadId = wearBeadId,
            stage = previousStage,
            normalizedWear = previousNormalized,
            effectiveWear = previousEffective,
            overlayAlpha = 1f - frame.crossfade,
            frame = frame,
            renderCache = renderCache,
            drawCache = drawCache,
            lightSign = lightSign,
            beadCut = beadCut,
            tiltDeg = tiltDeg,
            yaw = yaw,
        )
    }
    if (currentStage > 0) {
        drawBeadWear(
            cx = cx,
            cy = cy,
            r = r,
            beadId = wearBeadId,
            stage = currentStage,
            normalizedWear = currentNormalized,
            effectiveWear = currentEffective,
            overlayAlpha = if (changingStage) frame.crossfade else 1f,
            frame = frame,
            renderCache = renderCache,
            drawCache = drawCache,
            lightSign = lightSign,
            beadCut = beadCut,
            tiltDeg = tiltDeg,
            yaw = yaw,
        )
    }
    drawDepthShade(cx, cy, r, shade, beadCut, tiltDeg, drawCache)
}

private fun DrawScope.drawDepthShade(
    cx: Float,
    cy: Float,
    r: Float,
    shade: Float,
    beadCut: BeadCut,
    tiltDeg: Float,
    drawCache: StrandRenderCache,
) {
    if (shade <= 0.004f) return
    if (beadCut == BeadCut.KURE) {
        drawCircle(
            color = Color.Black.copy(alpha = shade.coerceIn(0f, 1f)),
            radius = r,
            center = Offset(cx, cy),
        )
    } else {
        val shapePath = buildBeadCutPath(
            path = drawCache.beadClipPath,
            cx = cx,
            cy = cy,
            r = r,
            cut = beadCut,
            tiltDeg = tiltDeg,
        )
        drawPath(
            path = shapePath,
            color = Color.Black.copy(alpha = shade.coerceIn(0f, 1f)),
        )
    }
}

private fun DrawScope.drawStrand(
    frame: PhysicsDrawFrame,
    engine: TesbihPhysicsEngine,
    palette: TesbihPalette,
    requestedDiameterPx: Float,
    wearFrame: WearFrame,
    wearRenderCache: WearRenderCache,
    backdrop: StrandBackdrop,
    lightSign: Float,
    renderCache: StrandRenderCache,
    beadCut: BeadCut,
    hitTargets: StrandHitTargets?,
) {
    val w = size.width
    val h = size.height
    if (w <= 1f || h <= 1f) return

    val d = min(min(requestedDiameterPx, w * 0.82f), h * 0.16f).coerceAtLeast(8f)
    val r = d * 0.5f
    val openGap = d * BEAD_OPEN_GAP_RATIO
    val cx = w * 0.5f
    val gapCenterY = h * GAP_CENTER_FRACTION
    val gapTop = gapCenterY - openGap * 0.5f
    val gapBottom = gapCenterY + openGap * 0.5f
    val slideOffsetPx = frame.slideOffsetD * d

    val target = frame.target?.takeIf { it > 0 }
    val counter = frame.counter.coerceAtLeast(0)

    val roundCycle = TesbihRoundModel.strandCycleForTarget(target)

    // ---- single centre-curve sample per frame -----------------------------
    // Curve positions, local slopes (dx/dy) and cumulative arc length are
    // sampled once here; cord braid, beads, divider disks, imame and thread
    // holes all reuse these buffers and the local slope.
    val cache = renderCache
    val dividerStyle = DividerStyles.styleFor(palette.material)
    val dividerHalfD = dividerStyle.ryRatio
    cache.resetFrameCounts()
    val nodeCount = cache.ropeNodeCount
    val ropeSample = frame.rope
    val invSpan = 1f / (nodeCount - 1).toFloat()
    if (ropeSample.nodeCount == nodeCount) {
        for (i in 0 until nodeCount) {
            val s = i * invSpan
            cache.curveY[i] = h * s
            cache.curveX[i] = cx + ropeSample.x[i] * d
            // ropeSample.slope = d(x in bead diameters)/ds. Convert to the
            // screen frame local slope dx/dy for tangents and item tilts.
            cache.curveDxDy[i] = ropeSample.slope[i] * d / h
        }
    } else {
        // Defensive fallback: straight pinned line if no rope sample is present.
        for (i in 0 until nodeCount) {
            val s = i * invSpan
            cache.curveY[i] = h * s
            cache.curveX[i] = cx
            cache.curveDxDy[i] = 0f
        }
    }
    cache.curveArc[0] = 0f
    for (i in 1 until nodeCount) {
        val dx = cache.curveX[i] - cache.curveX[i - 1]
        val dy = cache.curveY[i] - cache.curveY[i - 1]
        cache.curveArc[i] = cache.curveArc[i - 1] + sqrt(dx * dx + dy * dy)
    }

    // ---- bead numbering along the strand ---------------------------------
    // Upper slot 0 (nearest the gap) is the next bead to be counted; lower
    // slot 0 is the most recently counted bead. Finite series wrap cyclically
    // so the visible column is always full; Serbest just counts on.
    fun upperNumber(index: Int): Int = if (roundCycle != null) {
        Math.floorMod(counter + index, roundCycle) + 1
    } else {
        counter + 1 + index
    }

    fun lowerNumber(index: Int): Int = if (roundCycle != null) {
        Math.floorMod(counter - 1 - index, roundCycle) + 1
    } else {
        counter - index
    }

    // +5 spare slots keep both columns full while seam extras animate.
    val upperCount = (((gapTop + r) / d).toInt() + 5).coerceIn(4, 28).coerceAtMost(MAX_SLOTS)
    val lowerCount = (((h - gapBottom + r) / d).toInt() + 5).coerceIn(4, 28).coerceAtMost(MAX_SLOTS)

    fun findUpperSlot(number: Int): Int {
        for (i in 0 until upperCount) {
            if (upperNumber(i) == number) return i
        }
        return -1
    }

    fun findLowerSlot(number: Int): Int {
        for (j in 0 until lowerCount) {
            if (lowerNumber(j) == number) return j
        }
        return -1
    }

    // ---- drag bookkeeping ---------------------------------------------------
    val dragSigned = if (abs(frame.dragProgress) > DRAG_EPSILON) {
        frame.dragProgress.coerceIn(-1f, 1f)
    } else {
        0f
    }
    val dragDir = if (dragSigned > 0f) 1 else if (dragSigned < 0f) -1 else 0

    var pendingDown = 0
    var pendingUp = 0
    for (i in 0 until frame.inFlightCount) {
        val direction = frame.inFlightDirection[i]
        if (direction > 0) pendingDown++ else if (direction < 0) pendingUp++
    }

    // Bead number of the bead currently steered by the finger (mirrors the
    // engine's own numbering so hiding / divider / landing stay in sync).
    val dragNumber: Int = if (dragDir == 0) {
        0
    } else if (dragDir > 0) {
        if (roundCycle != null) Math.floorMod(counter + pendingDown, roundCycle) + 1
        else counter + pendingDown + 1
    } else {
        if (counter > 0) (counter - pendingUp).coerceAtLeast(1)
        else if (roundCycle != null) (roundCycle - pendingUp).coerceAtLeast(0)
        else 0
    }

    // On the single hand-off frame where the engine has already spawned the
    // in-flight bead but the frame still carries drag residue, prefer the
    // in-flight bead only, so the bead is never drawn twice.
    var dragIsInFlight = false
    if (dragDir != 0) {
        for (i in 0 until frame.inFlightCount) {
            if (
                frame.inFlightDirection[i] == dragDir &&
                frame.inFlightBeadNumber[i] == dragNumber
            ) {
                dragIsInFlight = true
                break
            }
        }
    }
    val showDragBead = dragDir != 0 && !dragIsInFlight
    // The dragged bead crosses only the free 1.4D gap before touching the
    // opposite stack; raw finger travel beyond contact is hard clamped here
    // so the bead can never overlap its neighbour.
    val dragAmount = if (showDragBead) {
        TesbihPhysicsEngine.dragToGapProgress(dragSigned)
    } else {
        0f
    }

    // Every bead that is currently moving either from the engine or the finger.
    // Stored in reusable primitive arrays (no per-frame list allocations).
    cache.probeCount = StrandLayoutMath.fillProbes(
        target = target,
        counter = counter,
        inFlightNumbers = frame.inFlightBeadNumber,
        inFlightDirections = frame.inFlightDirection,
        inFlightProgress = frame.inFlightProgress,
        inFlightCount = frame.inFlightCount,
        dragProgress = frame.dragProgress,
        outNumbers = cache.probeNumber,
        outDirections = cache.probeDirection,
        outProgress = cache.probeProgress,
    )

    fun leavingProgress(numberA: Int, numberB: Int, leavingDirection: Int): Float {
        var progress = 0f
        for (idx in 0 until cache.probeCount) {
            if (
                cache.probeDirection[idx] == leavingDirection &&
                (cache.probeNumber[idx] == numberA || cache.probeNumber[idx] == numberB) &&
                cache.probeProgress[idx] > progress
            ) {
                progress = cache.probeProgress[idx]
            }
        }
        return progress.coerceIn(0f, 1f)
    }

    fun nextLandingIndex(direction: Int): Int {
        var best = -1
        var bestProgress = -1f
        for (idx in 0 until cache.probeCount) {
            if (cache.probeDirection[idx] == direction && bestProgress < cache.probeProgress[idx]) {
                best = idx
                bestProgress = cache.probeProgress[idx]
            }
        }
        return best
    }

    // ---- slot geometry ------------------------------------------------------
    // Fixed reference positions for the upper and lower stationary groups.
    // Base beads are spaced exactly one diameter apart. Divider disks and the
    // elongated imame open extra seams that travel with the seam (ramping down
    // as a bead leaves and in as one lands) so nothing pops.
    val upperSlotY = cache.upperSlotY
    val lowerSlotY = cache.lowerSlotY

    for (i in 0 until upperCount) {
        upperSlotY[i] = gapCenterY + StrandLayoutMath.upperSlotYD(
            target = target,
            counter = counter,
            probeNumbers = cache.probeNumber,
            probeDirections = cache.probeDirection,
            probeProgress = cache.probeProgress,
            probeCount = cache.probeCount,
            slot = i,
            slideOffsetD = frame.slideOffsetD,
        ) * d
    }
    for (j in 0 until lowerCount) {
        lowerSlotY[j] = gapCenterY + StrandLayoutMath.lowerSlotYD(
            target = target,
            counter = counter,
            probeNumbers = cache.probeNumber,
            probeDirections = cache.probeDirection,
            probeProgress = cache.probeProgress,
            probeCount = cache.probeCount,
            slot = j,
            slideOffsetD = frame.slideOffsetD,
        ) * d
    }

    fun isHiddenUpper(number: Int): Boolean {
        for (i in 0 until cache.hiddenUpperCount) {
            if (cache.hiddenUpper[i] == number) return true
        }
        return false
    }

    fun isHiddenLower(number: Int): Boolean {
        for (i in 0 until cache.hiddenLowerCount) {
            if (cache.hiddenLower[i] == number) return true
        }
        return false
    }

    for (i in 0 until frame.inFlightCount) {
        val direction = frame.inFlightDirection[i]
        val number = frame.inFlightBeadNumber[i]
        if (direction > 0) {
            if (cache.hiddenUpperCount < MAX_PROBES) {
                cache.hiddenUpper[cache.hiddenUpperCount++] = number
            }
        } else {
            if (cache.hiddenLowerCount < MAX_PROBES) {
                cache.hiddenLower[cache.hiddenLowerCount++] = number
            }
        }
    }
    if (showDragBead) {
        if (dragDir > 0) {
            if (cache.hiddenUpperCount < MAX_PROBES) {
                cache.hiddenUpper[cache.hiddenUpperCount++] = dragNumber
            }
        } else {
            if (cache.hiddenLowerCount < MAX_PROBES) {
                cache.hiddenLower[cache.hiddenLowerCount++] = dragNumber
            }
        }
    }

    fun addItem(x: Float, y: Float, number: Int, kind: Int, tiltDeg: Float) {
        if (cache.itemCount >= MAX_ITEMS) return
        val idx = cache.itemCount
        cache.itemX[idx] = x
        cache.itemY[idx] = y
        cache.itemTilt[idx] = tiltDeg
        cache.itemNumber[idx] = number
        cache.itemWearId[idx] = beadWearIdFor(number)
        cache.itemKind[idx] = kind
        cache.itemCount = idx + 1
    }

    // ---- collect stationary items and their divider seams -------------------
    // Both stationary groups are anchored to their own fixed reference
    // positions: no shared totalShift and no column-wide recoil displacement.
    val cullMargin = d * 1.18f
    for (i in 0 until upperCount) {
        val number = upperNumber(i)
        if (isHiddenUpper(number)) continue
        val y = upperSlotY[i]
        if (y + cullMargin < 0f || y - cullMargin > h) continue
        cache.sampleAtY(y)
        val kind = if (engine.isImameBead(number)) ITEM_KIND_IMAME else ITEM_KIND_BEAD
        addItem(cache.sampledX, y, number, kind, cache.sampledTiltDeg)
    }
    for (j in 0 until lowerCount) {
        val number = lowerNumber(j)
        if (isHiddenLower(number)) continue
        val y = lowerSlotY[j]
        if (y + cullMargin < 0f || y - cullMargin > h) continue
        cache.sampleAtY(y)
        val kind = if (engine.isImameBead(number)) ITEM_KIND_IMAME else ITEM_KIND_BEAD
        addItem(cache.sampledX, y, number, kind, cache.sampledTiltDeg)
    }

    // ---- collect moving items (engine in-flight + finger-held bead) ---------
    fun addMovingItem(number: Int, direction: Int, progress: Float, baseY: Float, kind: Int) {
        if (cache.movingCount >= MAX_MOVING_ITEMS) return
        // Own progress only: no other bead's movement can push this bead past
        // its landing boundary (progress 1 -> gapBottom + r for a forward bead).
        var y = movingStrandItemY(baseY, direction, progress, openGap)
        // Hard contact boundary: a moving bead/imame can never cross a
        // stationary neighbour on its destination side (e.g. an out-of-order
        // forward kamış/imame while a newly landed bead is already on the
        // upper stack) nor a visible separator disk.
        val movingHalfPx = if (kind == ITEM_KIND_IMAME) d * IMAME_HEIGHT_RATIO * 0.5f else r
        for (idx in 0 until cache.itemCount) {
            val otherHalfPx = if (cache.itemKind[idx] == ITEM_KIND_IMAME) {
                d * IMAME_HEIGHT_RATIO * 0.5f
            } else {
                r
            }
            y = StrandLayoutMath.constrainMovingYD(
                proposedYD = y,
                movingHalfD = movingHalfPx,
                direction = direction,
                baseYD = baseY,
                neighborYD = cache.itemY[idx],
                neighborHalfD = otherHalfPx,
            )
        }
        val durakBuffer = frame.duraks
        for (idx in 0 until durakBuffer.count) {
            if (!durakBuffer.hasVisual[idx]) continue
            val durakY = gapCenterY + durakBuffer.yFromGapCenterD[idx] * d
            y = StrandLayoutMath.constrainMovingYD(
                proposedYD = y,
                movingHalfD = movingHalfPx,
                direction = direction,
                baseYD = baseY,
                neighborYD = durakY,
                neighborHalfD = d * dividerHalfD,
            )
        }
        // Other moving items already collected this frame (in-flight queue or
        // an opposing finger-held bead) share the same hard contact rule.
        for (idx in 0 until cache.movingCount) {
            val otherHalfPx = if (cache.movingKind[idx] == ITEM_KIND_IMAME) {
                d * IMAME_HEIGHT_RATIO * 0.5f
            } else {
                r
            }
            y = StrandLayoutMath.constrainMovingYD(
                proposedYD = y,
                movingHalfD = movingHalfPx,
                direction = direction,
                baseYD = baseY,
                neighborYD = cache.movingY[idx],
                neighborHalfD = otherHalfPx,
            )
        }
        cache.sampleAtY(y)
        val idx = cache.movingCount
        cache.movingX[idx] = cache.sampledX
        cache.movingY[idx] = y
        cache.movingTilt[idx] = cache.sampledTiltDeg
        cache.movingNumber[idx] = number
        cache.movingWearId[idx] = beadWearIdFor(number)
        cache.movingKind[idx] = kind
        cache.movingCount = idx + 1
    }

    for (i in 0 until frame.inFlightCount) {
        val number = frame.inFlightBeadNumber[i]
        val direction = frame.inFlightDirection[i]
        val v = frame.inFlightProgress[i].coerceIn(0f, 1f)
        val baseY = if (direction >= 0) {
            val slot = findUpperSlot(number)
            if (slot >= 0) upperSlotY[slot] else gapTop - r + slideOffsetPx
        } else {
            val slot = findLowerSlot(number)
            if (slot >= 0) lowerSlotY[slot] else gapBottom + r + slideOffsetPx
        }
        val kind = if (engine.isImameBead(number)) ITEM_KIND_IMAME else ITEM_KIND_BEAD
        addMovingItem(number, direction, v, baseY, kind)
    }
    if (showDragBead) {
        val baseY = if (dragDir > 0) {
            val slot = findUpperSlot(dragNumber)
            if (slot >= 0) upperSlotY[slot] else gapTop - r + slideOffsetPx
        } else {
            val slot = findLowerSlot(dragNumber)
            if (slot >= 0) lowerSlotY[slot] else gapBottom + r + slideOffsetPx
        }
        val kind = if (engine.isImameBead(dragNumber)) ITEM_KIND_IMAME else ITEM_KIND_BEAD
        addMovingItem(dragNumber, dragDir, dragAmount, baseY, kind)
    }

    // ---- thread-hole poles exposed to the open gap --------------------------
    // Only bead poles with no neighbouring piece sitting right against them are
    // visible to the cord; those get a tiny recessed hole shadow sampled on the
    // same rope curve and oriented by the local slope.
    val totalItems = cache.itemCount + cache.movingCount
    for (idx in 0 until totalItems) {
        val y = if (idx < cache.itemCount) cache.itemY[idx] else cache.movingY[idx - cache.itemCount]
        val kind = if (idx < cache.itemCount) cache.itemKind[idx] else cache.movingKind[idx - cache.itemCount]
        if (kind != ITEM_KIND_BEAD) continue
        var topCovered = false
        var bottomCovered = false
        for (otherIdx in 0 until totalItems) {
            if (otherIdx == idx) continue
            val otherY = if (otherIdx < cache.itemCount) {
                cache.itemY[otherIdx]
            } else {
                cache.movingY[otherIdx - cache.itemCount]
            }
            val otherKind = if (otherIdx < cache.itemCount) {
                cache.itemKind[otherIdx]
            } else {
                cache.movingKind[otherIdx - cache.itemCount]
            }
            val otherHalf = if (otherKind == ITEM_KIND_IMAME) {
                d * IMAME_HEIGHT_RATIO * 0.5f
            } else {
                r
            }
            if (otherY < y && (y - r) - (otherY + otherHalf) < d * 0.16f) topCovered = true
            if (otherY > y && (otherY - otherHalf) - (y + r) < d * 0.16f) bottomCovered = true
            if (topCovered && bottomCovered) break
        }
        if (!topCovered || !bottomCovered) {
            // Sample the curve once at the bead centre and place the entry /
            // exit holes along the local tangent on the bead silhouette, so
            // the cord enters and leaves exactly through the bore.
            cache.sampleAtY(y)
            val centerX = cache.sampledX
            val slope = cache.sampledDxDy
            val tiltDeg = cache.sampledTiltDeg
            if (!topCovered && cache.poleCount < MAX_POLES) {
                val p = cache.poleCount
                cache.poleX[p] = centerX + RopeCurveMath.tangentPoleDeltaX(slope, r, top = true)
                cache.poleY[p] = y + RopeCurveMath.tangentPoleDeltaY(slope, r, top = true)
                cache.poleTilt[p] = tiltDeg
                cache.poleGapBelow[p] = false
                cache.poleCount = p + 1
            }
            if (!bottomCovered && cache.poleCount < MAX_POLES) {
                val p = cache.poleCount
                cache.poleX[p] = centerX + RopeCurveMath.tangentPoleDeltaX(slope, r, top = false)
                cache.poleY[p] = y + RopeCurveMath.tangentPoleDeltaY(slope, r, top = false)
                cache.poleTilt[p] = tiltDeg
                cache.poleGapBelow[p] = true
                cache.poleCount = p + 1
            }
        }
    }

    // ---- paint -------------------------------------------------------------
    // Refresh exact rendered hit-boxes for touch-to-spin (zero allocations).
    if (hitTargets != null) {
        hitTargets.clear()
        val beadHitHalfW = max(r * BeadCutGeometry.widthRatio(beadCut) * 1.15f, r * 0.90f)
        val beadHitHalfH = r * 0.98f
        val imameHitHalfW = d * ImameGeometry.specFor(beadCut).maxHalfWidthD * 1.15f
        val imameHitHalfH = d * ImameGeometry.HALF_HEIGHT_D
        for (idx in 0 until cache.itemCount) {
            val isImame = cache.itemKind[idx] == ITEM_KIND_IMAME
            hitTargets.add(
                cx = cache.itemX[idx],
                cy = cache.itemY[idx],
                hitHalfW = if (isImame) imameHitHalfW else beadHitHalfW,
                hitHalfH = if (isImame) imameHitHalfH else beadHitHalfH,
                number = cache.itemNumber[idx],
            )
        }
        for (idx in 0 until cache.movingCount) {
            val isImame = cache.movingKind[idx] == ITEM_KIND_IMAME
            hitTargets.add(
                cx = cache.movingX[idx],
                cy = cache.movingY[idx],
                hitHalfW = if (isImame) imameHitHalfW else beadHitHalfW,
                hitHalfH = if (isImame) imameHitHalfH else beadHitHalfH,
                number = cache.movingNumber[idx],
            )
        }
    }

    // 0) cached directional key light, material wash, grain and gloomy side.
    drawRect(brush = backdrop.spotlightBrush, topLeft = Offset.Zero, size = Size(w, h))
    drawRect(brush = backdrop.lightWashBrush, topLeft = Offset.Zero, size = Size(w, h))
    drawPoints(
        points = backdrop.grainPoints,
        pointMode = PointMode.Points,
        color = backdrop.grainColor,
        strokeWidth = backdrop.grainStrokeWidth,
        cap = StrokeCap.Round,
    )
    drawRect(brush = backdrop.sideVignetteBrush, topLeft = Offset.Zero, size = Size(w, h))

    // 0b) soft ambient lift around the exposed cord gap (cached brush)
    drawCircle(
        brush = backdrop.gapGlowBrush,
        radius = backdrop.gapGlowRadius,
        center = backdrop.gapGlowCenter,
    )

    // 1) twisted / braided cord following the sampled rope curve, full height,
    //    behind the beads.
    drawTwistedCord(h, gapTop, gapBottom, d, palette, lightSign, cache)

    // 2) drop shadows first so no bead ever casts onto its neighbour
    for (idx in 0 until cache.itemCount) {
        drawItemShadow(
            x = cache.itemX[idx],
            y = cache.itemY[idx],
            kind = cache.itemKind[idx],
            d = d,
            r = r,
            lightSign = lightSign,
            beadCut = beadCut,
        )
    }
    for (idx in 0 until cache.movingCount) {
        drawItemShadow(
            x = cache.movingX[idx],
            y = cache.movingY[idx],
            kind = cache.movingKind[idx],
            d = d,
            r = r,
            lightSign = lightSign,
            beadCut = beadCut,
        )
    }

    // 3) bead / imame bodies + crossfaded wear overlay + edge depth falloff
    for (idx in 0 until cache.itemCount) {
        val number = cache.itemNumber[idx]
        drawStrandItem(
            x = cache.itemX[idx],
            y = cache.itemY[idx],
            number = number,
            wearBeadId = cache.itemWearId[idx],
            kind = cache.itemKind[idx],
            tiltDeg = cache.itemTilt[idx],
            d = d,
            r = r,
            height = h,
            gapCenterY = gapCenterY,
            palette = palette,
            wearFrame = wearFrame,
            wearRenderCache = wearRenderCache,
            renderCache = cache,
            lightSign = lightSign,
            beadCut = beadCut,
            dividerStyle = dividerStyle,
            yaw = engine.beadRotation.yawOf(number),
        )
    }
    for (idx in 0 until cache.movingCount) {
        val number = cache.movingNumber[idx]
        drawStrandItem(
            x = cache.movingX[idx],
            y = cache.movingY[idx],
            number = number,
            wearBeadId = cache.movingWearId[idx],
            kind = cache.movingKind[idx],
            tiltDeg = cache.movingTilt[idx],
            d = d,
            r = r,
            height = h,
            gapCenterY = gapCenterY,
            palette = palette,
            wearFrame = wearFrame,
            wearRenderCache = wearRenderCache,
            renderCache = cache,
            lightSign = lightSign,
            beadCut = beadCut,
            dividerStyle = dividerStyle,
            yaw = engine.beadRotation.yawOf(number),
        )
    }

    // 3b) thread-hole recess AO at the exposed bead poles
    for (idx in 0 until cache.poleCount) {
        drawThreadHole(
            x = cache.poleX[idx],
            poleY = cache.poleY[idx],
            gapBelow = cache.poleGapBelow[idx],
            r = r,
            d = d,
            palette = palette,
            lightSign = lightSign,
            tiltDeg = cache.poleTilt[idx],
            beadCut = beadCut,
        )
    }

    // 4) independent durak separators: positions come straight from the
    //    engine's physics snapshot (including its own vertical fall), never
    //    attached to a bead's position and with the beam following the rope.
    val snapGlow = frame.dividerSnap.coerceIn(0f, 1f)
    val duraks = frame.duraks
    for (idx in 0 until duraks.count) {
        if (!duraks.hasVisual[idx]) continue
        val y = gapCenterY + duraks.yFromGapCenterD[idx] * d
        if (y + cullMargin < 0f || y - cullMargin > h) continue
        cache.sampleAtY(y)
        val x = cache.sampledX
        val tilt = cache.sampledTiltDeg
        val rotation = BeadCutGeometry.rotationDegrees(tilt)
        if (rotation != 0f) {
                rotate(degrees = rotation, pivot = Offset(x, y)) {
                drawDividerDisk(x, y, d, palette, snapGlow, lightSign, cache, dividerStyle)
            }
        } else {
            drawDividerDisk(x, y, d, palette, snapGlow, lightSign, cache, dividerStyle)
        }
    }

    // 5) cached soft vignette at top and bottom edges
    drawRect(brush = backdrop.verticalVignetteBrush, topLeft = Offset.Zero, size = Size(w, h))
}

private fun depthShadeFor(y: Float, height: Float, gapCenterY: Float): Float {
    val half = height * 0.5f
    if (half <= 1f) return 0f
    val dist = abs(y - gapCenterY) / half
    val t = ((dist - 0.36f) / 0.64f).coerceIn(0f, 1f)
    val smooth = t * t * (3f - 2f * t)
    return 0.58f * smooth
}

private fun DrawScope.drawItemShadow(
    x: Float,
    y: Float,
    kind: Int,
    d: Float,
    r: Float,
    lightSign: Float,
    beadCut: BeadCut,
) {
    if (kind == ITEM_KIND_IMAME) {
        drawImameShadow(x, y, d, lightSign, beadCut)
    } else {
        drawBeadShadow(x, y, r, lightSign, beadCut)
    }
}

private fun DrawScope.drawStrandItem(
    x: Float,
    y: Float,
    number: Int,
    wearBeadId: Int,
    kind: Int,
    tiltDeg: Float,
    d: Float,
    r: Float,
    height: Float,
    gapCenterY: Float,
    palette: TesbihPalette,
    wearFrame: WearFrame,
    wearRenderCache: WearRenderCache,
    renderCache: StrandRenderCache,
    lightSign: Float,
    beadCut: BeadCut = BeadCut.KURE,
    dividerStyle: DividerStyle = DividerStyles.KEHRIBAR,
    yaw: Float = 0f,
) {
    val depthShade = depthShadeFor(y, height, gapCenterY)
    if (kind == ITEM_KIND_IMAME) {
        // The elongated imame follows the same damped rope tangent as the
        // beads, cuts and thread holes.
        rotate(degrees = BeadCutGeometry.rotationDegrees(tiltDeg), pivot = Offset(x, y)) {
            drawImame(
                cx = x,
                cy = y,
                d = d,
                palette = palette,
                depthShade = depthShade,
                lightSign = lightSign,
                drawCache = renderCache,
                beadCut = beadCut,
                dividerStyle = dividerStyle,
                wearFrame = wearFrame,
                wearBeadId = wearBeadId,
                yaw = yaw,
            )
        }
    } else {
        // The global key-light direction is kept for every cut; only the
        // non-sphere silhouettes and their wear marks follow the local slope.
        drawBeadWithWear(
            cx = x,
            cy = y,
            r = r,
            palette = palette,
            bodySeed = number,
            wearBeadId = wearBeadId,
            frame = wearFrame,
            renderCache = wearRenderCache,
            drawCache = renderCache,
            depthShade = depthShade,
            lightSign = lightSign,
            beadCut = beadCut,
            tiltDeg = tiltDeg,
            yaw = yaw,
        )
    }
}

// ---------------------------------------------------------------------------
// Twisted / braided silk cord (burgulu ip) along the sampled centre curve
// ---------------------------------------------------------------------------

private fun DrawScope.drawTwistedCord(
    height: Float,
    gapTop: Float,
    gapBottom: Float,
    d: Float,
    palette: TesbihPalette,
    lightSign: Float,
    cache: StrandRenderCache,
) {
    val y0 = 0f
    val y1 = height
    val span = y1 - y0
    if (span <= 1f) return
    val cordW = d * 0.095f
    val nodeCount = cache.ropeNodeCount

    // 0) Build the centre path once per frame from the sampled curve nodes
    //    using a Catmull-Rom cubic that passes through every node; the Path
    //    object is reused (no per-frame allocation).
    val centerPath = cache.cordPath
    centerPath.reset()
    centerPath.moveTo(cache.curveX[0], cache.curveY[0])
    for (i in 0 until nodeCount - 1) {
        val p0x = if (i > 0) cache.curveX[i - 1] else cache.curveX[i]
        val p0y = if (i > 0) cache.curveY[i - 1] else cache.curveY[i]
        val p1x = cache.curveX[i]
        val p1y = cache.curveY[i]
        val p2x = cache.curveX[i + 1]
        val p2y = cache.curveY[i + 1]
        val p3x = if (i + 2 < nodeCount) cache.curveX[i + 2] else cache.curveX[i + 1]
        val p3y = if (i + 2 < nodeCount) cache.curveY[i + 2] else cache.curveY[i + 1]
        val c1x = p1x + (p2x - p0x) / 6f
        val c2x = p2x - (p3x - p1x) / 6f
        // Linear vertical handles keep the Bezier parameter `t` proportional
        // to screen height, matching RopeCurveMath exactly (no chord drift).
        val c1y = p1y + (p2y - p1y) / 3f
        val c2y = p2y - (p2y - p1y) / 3f
        centerPath.cubicTo(c1x, c1y, c2x, c2y, p2x, p2y)
    }

    // 1) soft cast shadow on the backdrop, shifted down-left for right light
    translate(left = -lightSign * cordW * 0.48f, top = cordW * 0.36f) {
        drawPath(
            path = centerPath,
            color = Color.Black.copy(alpha = 0.12f),
            style = cache.cordShadowOuter,
        )
        drawPath(
            path = centerPath,
            color = Color.Black.copy(alpha = 0.20f),
            style = cache.cordShadowMid,
        )
        drawPath(
            path = centerPath,
            color = Color.Black.copy(alpha = 0.32f),
            style = cache.cordShadowInner,
        )
    }

    // 2) cylindrical cord body: deep base, material-harmonised mid tone, sheen
    drawPath(
        path = centerPath,
        color = palette.threadShadow,
        style = cache.cordBodyStroke,
    )
    translate(left = lightSign * cordW * 0.06f, top = 0f) {
        drawPath(
            path = centerPath,
            color = palette.threadBase,
            style = cache.cordBaseStroke,
        )
    }
    translate(left = lightSign * cordW * 0.16f, top = 0f) {
        drawPath(
            path = centerPath,
            color = palette.threadHighlight.copy(alpha = 0.34f),
            style = cache.cordHighlightStroke,
        )
    }

    // 3) visible braided twist in (and just beyond) the active gap. The twist
    //    phase is anchored to the real cumulative arc length along the curve,
    //    so bending the rope never slides the braid pattern along the silk.
    val braidStartY = (gapTop - d * 2.4f).coerceAtLeast(y0)
    val braidEndY = (gapBottom + d * 2.4f).coerceAtMost(y1)
    val braidStartArc = cache.arcAtY(braidStartY)
    val braidEndArc = cache.arcAtY(braidEndY)
    val visibleArc = braidEndArc - braidStartArc
    if (visibleArc > 1f) {
        val twistStep = cordW * 0.82f
        val tilt = 0.60f
        val halfLen = cordW * 0.46f
        val dx = cos(tilt) * halfLen
        val dy = sin(tilt) * halfLen
        val grooveW = d * 0.014f
        val sheenW = d * 0.011f
        // Anchor the twist grid to absolute material arc length: starting from
        // floor(braidStartArc / twistStep) * twistStep and walking fixed
        // twistStep increments prevents the braid from stretching/sliding when
        // visibleArc rounds differently while the rope bends.
        var arcA = floor(braidStartArc / twistStep) * twistStep
        var nodeHint = 0
        var iterations = 0
        while (arcA <= braidEndArc && iterations < 96) {
            if (arcA >= braidStartArc) {
                nodeHint = cache.sampleByArc(arcA, nodeHint)
                val sx = cache.sampledX
                val sy = cache.sampledY
                val slope = cache.sampledDxDy
                val tangentLen = sqrt(1f + slope * slope)
                val tx = slope / tangentLen
                val ty = 1f / tangentLen
                val nx = ty
                val ny = -tx
                drawLine(
                    color = palette.threadShadow.copy(alpha = 0.72f),
                    start = Offset(sx + nx * (-dx) + tx * (-dy), sy + ny * (-dx) + ty * (-dy)),
                    end = Offset(sx + nx * dx + tx * dy, sy + ny * dx + ty * dy),
                    strokeWidth = grooveW,
                    cap = StrokeCap.Round,
                )
            }
            val arcB = arcA + twistStep * 0.5f
            if (arcB <= braidEndArc && arcB >= braidStartArc) {
                nodeHint = cache.sampleByArc(arcB, nodeHint)
                val bx = cache.sampledX
                val by = cache.sampledY
                val bSlope = cache.sampledDxDy
                val bLen = sqrt(1f + bSlope * bSlope)
                val btx = bSlope / bLen
                val bty = 1f / bLen
                val bnx = bty
                val bny = -btx
                // opposite diagonal crossing strand + light sheen
                drawLine(
                    color = palette.threadShadow.copy(alpha = 0.42f),
                    start = Offset(
                        bx + bnx * (dx * 0.80f) + btx * (-dy * 0.80f),
                        by + bny * (dx * 0.80f) + bty * (-dy * 0.80f),
                    ),
                    end = Offset(
                        bx + bnx * (-dx * 0.80f) + btx * (dy * 0.80f),
                        by + bny * (-dx * 0.80f) + bty * (dy * 0.80f),
                    ),
                    strokeWidth = grooveW * 0.85f,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = palette.threadHighlight.copy(alpha = 0.56f),
                    start = Offset(
                        bx + bnx * (-dx * 0.88f) + btx * (-dy * 0.88f),
                        by + bny * (-dx * 0.88f) + bty * (-dy * 0.88f),
                    ),
                    end = Offset(
                        bx + bnx * (dx * 0.88f) + btx * (dy * 0.88f),
                        by + bny * (dx * 0.88f) + bty * (dy * 0.88f),
                    ),
                    strokeWidth = sheenW,
                    cap = StrokeCap.Round,
                )
            }
            arcA += twistStep
            iterations++
        }
    }

    // 4) continuous soft sheen down the lit side of the cord (same sampled
    //    curve, horizontally offset; vertical gradient brush is cached).
    val sheenOffset = lightSign * cordW * 0.20f
    translate(left = sheenOffset, top = 0f) {
        drawPath(
            path = centerPath,
            brush = cache.cordSheenBrush,
            style = cache.cordSheenStroke,
        )
    }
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
    lightSign: Float,
    tiltDeg: Float = 0f,
    beadCut: BeadCut = BeadCut.KURE,
) {
    // Align the bore with the local rope tangent sampled at this pole.
    val rotation = BeadCutGeometry.rotationDegrees(tiltDeg)
    if (rotation != 0f) {
        rotate(degrees = rotation, pivot = Offset(x, poleY)) {
            drawThreadHoleBody(x, poleY, gapBelow, r, d, palette, lightSign, beadCut)
        }
    } else {
        drawThreadHoleBody(x, poleY, gapBelow, r, d, palette, lightSign, beadCut)
    }
}

private fun DrawScope.drawThreadHoleBody(
    x: Float,
    poleY: Float,
    gapBelow: Boolean,
    r: Float,
    d: Float,
    palette: TesbihPalette,
    lightSign: Float,
    beadCut: BeadCut,
) {
    val boreScale = BeadCutGeometry.poleBoreScale(beadCut, isTopPole = !gapBelow)
    val cordW = d * 0.080f * boreScale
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
        color = palette.beadLight.copy(alpha = 0.28f),
        start = Offset(x + lightSign * holeRx * 0.04f, lipY),
        end = Offset(x + lightSign * holeRx * 0.72f, lipY),
        strokeWidth = d * 0.007f,
        cap = StrokeCap.Round,
    )
}

// ---------------------------------------------------------------------------
// Procedural 3D bead
// ---------------------------------------------------------------------------

private fun DrawScope.drawBeadShadow(
    cx: Float,
    cy: Float,
    r: Float,
    lightSign: Float,
    beadCut: BeadCut = BeadCut.KURE,
) {
    // Cast shadow falls down and away from the lit side (lower-left for right light).
    val cutScaleX = 0.60f + 0.40f * BeadCutGeometry.widthRatio(beadCut)
    val sx = cx - lightSign * r * 0.24f * cutScaleX
    val sy = cy + r * 0.20f
    val rad = r * 1.34f
    val radX = rad * cutScaleX
    drawOval(
        brush = Brush.radialGradient(
            0.00f to Color.Black.copy(alpha = 0.55f),
            0.52f to Color.Black.copy(alpha = 0.30f),
            0.80f to Color.Black.copy(alpha = 0.10f),
            1.00f to Color.Transparent,
            center = Offset(sx, sy),
            radius = rad,
        ),
        topLeft = Offset(sx - radX, sy - rad),
        size = Size(radX * 2f, rad * 2f),
    )
}

private fun DrawScope.drawBeadBody(
    cx: Float,
    cy: Float,
    r: Float,
    palette: TesbihPalette,
    seed: Int,
    glossFactor: Float = 1f,
    illumination: Float = 1f,
    lightSign: Float = 1f,
    drawCache: StrandRenderCache,
    beadCut: BeadCut = BeadCut.KURE,
    tiltDeg: Float = 0f,
    yaw: Float = 0f,
) {
    val spec = (palette.specularStrength * glossFactor * illumination).coerceIn(0f, 1f)
    val cutScaleX = 0.60f + 0.40f * BeadCutGeometry.widthRatio(beadCut)
    val safeYaw = BeadRotationState.wrapAngleRad(yaw)
    val shape = buildBeadCutPath(
        path = drawCache.beadClipPath,
        cx = cx,
        cy = cy,
        r = r,
        cut = beadCut,
        tiltDeg = tiltDeg,
    )

    clipPath(shape) {
        // 1) deep body: multi-stop radial gradient with key light from the
        //    right/upper-right (mirrored in left-hand mode). Lighting stays
        //    fixed in world space while the bead rotates beneath it.
        drawCircle(
            brush = Brush.radialGradient(
                0.00f to palette.beadHighlight,
                0.15f to palette.beadLight,
                0.40f to palette.beadMid,
                0.72f to palette.beadCore,
                0.92f to palette.beadDeep,
                1.00f to palette.beadShadow,
                center = Offset(cx + lightSign * r * 0.36f * cutScaleX, cy - r * 0.40f),
                radius = r * 1.66f,
            ),
            radius = r,
            center = Offset(cx, cy),
        )

        // 2-3) deterministic tone drift and organic internal structure wrapped
        //      across 4 cardinal longitudes around the bead's silk axis. At
        //      yaw == 0 only the front face (index 0) is visible (zero overhead);
        //      while spinning, at most 2 faces overlap smoothly with spherical
        //      foreshortening and limb fade so nothing ever pops.
        val halfPi = (PI * 0.5).toFloat()
        val spinSpanX = r * BeadCutGeometry.widthRatio(beadCut)
        val bodyTiltDeg = BeadCutGeometry.rotationDegrees(tiltDeg)
        rotate(degrees = bodyTiltDeg, pivot = Offset(cx, cy)) {
            for (face in 0 until 4) {
                val facePhi = face * halfPi
                val faceZ = BeadRotationState.projectedCos(facePhi, safeYaw)
                val faceFade = BeadRotationState.limbFade(faceZ)
                if (faceFade <= 0.002f) continue
                val faceShiftX = BeadRotationState.projectedSin(facePhi, safeYaw) * spinSpanX
                val faceSeed = seed + face * 1009
                val rTone = hash01(faceSeed, 11)
                val rVeinA = hash01(faceSeed, 23)
                val rVeinB = hash01(faceSeed, 37)
                val rVeinC = hash01(faceSeed, 53)
                val rVeinD = hash01(faceSeed, 71)

                val toneColor = if (rTone > 0.5f) palette.beadToneWarm else palette.beadToneCool
                val toneAlpha = (0.035f + 0.065f * abs(rTone - 0.5f) * 2f) * faceFade
                drawCircle(
                    color = toneColor.copy(alpha = toneAlpha),
                    radius = r,
                    center = Offset(cx + faceShiftX * 0.35f, cy),
                )
                drawCircle(
                    color = if (rTone > 0.5f) palette.beadToneCool.copy(alpha = 0.035f * faceFade)
                    else palette.beadToneWarm.copy(alpha = 0.035f * faceFade),
                    radius = r,
                    center = Offset(cx + faceShiftX * 0.50f + r * 0.10f * cutScaleX, cy + r * 0.12f),
                )

                if (palette.veinStrength > 0.01f) {
                    val vs = palette.veinStrength * faceFade
                    val cloud1Phi = facePhi + (rVeinA - 0.5f) * 0.85f
                    val cloud1Z = BeadRotationState.projectedCos(cloud1Phi, safeYaw)
                    val cloud1Fade = BeadRotationState.limbFade(cloud1Z)
                    if (cloud1Fade > 0.002f) {
                        val cloud1 = Offset(
                            cx + BeadRotationState.projectedSin(cloud1Phi, safeYaw) * spinSpanX * 0.88f,
                            cy + (rVeinC - 0.5f) * r * 0.70f,
                        )
                        val cloud1R = r * (0.58f + 0.30f * rVeinB)
                        drawCircle(
                            brush = Brush.radialGradient(
                                0.00f to palette.beadVein.copy(alpha = 0.12f * vs * cloud1Fade),
                                0.46f to palette.beadVein.copy(alpha = 0.065f * vs * cloud1Fade),
                                1.00f to Color.Transparent,
                                center = cloud1,
                                radius = cloud1R,
                            ),
                            radius = cloud1R,
                            center = cloud1,
                        )
                    }

                    val cloud2Phi = facePhi + (0.35f - rVeinB) * 0.95f
                    val cloud2Z = BeadRotationState.projectedCos(cloud2Phi, safeYaw)
                    val cloud2Fade = BeadRotationState.limbFade(cloud2Z)
                    if (cloud2Fade > 0.002f) {
                        val cloud2 = Offset(
                            cx + BeadRotationState.projectedSin(cloud2Phi, safeYaw) * spinSpanX * 0.92f,
                            cy + (rVeinD - 0.5f) * r * 0.80f,
                        )
                        val cloud2R = r * (0.40f + 0.28f * rVeinD)
                        drawCircle(
                            brush = Brush.radialGradient(
                                0.00f to palette.beadVeinLight.copy(alpha = 0.14f * vs * cloud2Fade),
                                0.50f to palette.beadVeinLight.copy(alpha = 0.06f * vs * cloud2Fade),
                                1.00f to Color.Transparent,
                                center = cloud2,
                                radius = cloud2R,
                            ),
                            radius = cloud2R,
                            center = cloud2,
                        )
                    }

                    val foreshortenX = faceZ.coerceIn(0.08f, 1f)
                    translate(left = faceShiftX * 0.92f, top = 0f) {
                        scale(scaleX = foreshortenX, scaleY = 1f, pivot = Offset(cx, cy)) {
                            val lean = -30f + rVeinA * 60f
                            rotate(degrees = lean, pivot = Offset(cx, cy)) {
                                val y0 = cy + (rVeinB - 0.5f) * r * 0.52f
                                val amp = r * (0.15f + 0.17f * rVeinA)
                                val band = drawCache.beadBandPath.also {
                                    it.reset()
                                    it.moveTo(cx - r * 0.92f, y0 + amp * 0.40f)
                                    it.cubicTo(
                                        cx - r * 0.42f, y0 - amp,
                                        cx + r * 0.10f, y0 + amp * 1.15f,
                                        cx + r * 0.94f, y0 - amp * 0.25f,
                                    )
                                }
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
                                    val fine = drawCache.beadFinePath.also {
                                        it.reset()
                                        it.moveTo(cx - r * 0.78f, y0 + r * 0.05f)
                                        it.cubicTo(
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
                                    val wisp = drawCache.beadWispPath.also {
                                        it.reset()
                                        it.moveTo(cx - r * 0.60f, y1 - r * 0.10f)
                                        it.cubicTo(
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
                    }
                }
            }
        }

        // 3b) heavy terminator on the shadow side: deep, dramatic falloff
        //     from the lit face across to the unlit edge.
        drawCircle(
            brush = Brush.linearGradient(
                0.00f to Color.Black.copy(alpha = 0.48f),
                0.30f to Color.Black.copy(alpha = 0.25f),
                0.58f to Color.Black.copy(alpha = 0.085f),
                0.82f to Color.Transparent,
                start = Offset(cx - lightSign * r * 1.05f * cutScaleX, cy + r * 0.08f),
                end = Offset(cx + lightSign * r * 0.95f * cutScaleX, cy - r * 0.06f),
            ),
            radius = r,
            center = Offset(cx, cy),
        )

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

        // 4b) crisp inner rim falloff: gives each bead a heavier, rounder
        //     sphere read against the warm spotlight without changing wear.
        val edgeRadius = r * (0.90f + 0.06f * illumination)
        drawCircle(
            brush = Brush.radialGradient(
                0.00f to Color.Transparent,
                0.64f to Color.Transparent,
                0.84f to Color.Black.copy(alpha = 0.12f),
                1.00f to Color.Black.copy(alpha = (0.40f - 0.10f * (illumination - 0.8f)).coerceIn(0.22f, 0.48f)),
                center = Offset(cx + lightSign * r * 0.10f, cy),
                radius = edgeRadius,
            ),
            radius = r,
            center = Offset(cx, cy),
        )

        // 5) bright rim light hugging the lit edge (right side by default),
        //    with only a faint bounce on the lower shadow shoulder.
        val rimCenter = Offset(cx + lightSign * r * 0.62f * cutScaleX, cy - r * 0.04f)
        val rimRadius = r * (0.42f + 0.16f * cutScaleX)
        drawCircle(
            brush = Brush.radialGradient(
                0.00f to palette.beadRim.copy(alpha = 0.50f * spec),
                0.36f to palette.beadRim.copy(alpha = 0.24f * spec),
                0.68f to palette.beadRim.copy(alpha = 0.07f * spec),
                1.00f to Color.Transparent,
                center = rimCenter,
                radius = rimRadius,
            ),
            radius = rimRadius,
            center = rimCenter,
        )
        val rimArcStart = if (lightSign >= 0f) -68f else 112f
        val rimArcHalfWidth = r * 0.94f * cutScaleX
        val rimArcHalfHeight = r * 0.94f
        drawArc(
            color = palette.beadRim.copy(alpha = 0.62f * spec),
            startAngle = rimArcStart,
            sweepAngle = 136f,
            useCenter = false,
            topLeft = Offset(cx - rimArcHalfWidth, cy - rimArcHalfHeight),
            size = Size(rimArcHalfWidth * 2f, rimArcHalfHeight * 2f),
            style = Stroke(width = r * 0.075f, cap = StrokeCap.Round),
        )
        // tiny secondary bounce catch-light on the lower shadow shoulder
        val bounceCenter = Offset(cx - lightSign * r * 0.44f * cutScaleX, cy + r * 0.46f)
        val bounceRadius = r * 0.24f
        drawCircle(
            brush = Brush.radialGradient(
                0.00f to palette.beadRim.copy(alpha = 0.13f * spec),
                0.55f to palette.beadRim.copy(alpha = 0.04f * spec),
                1.00f to Color.Transparent,
                center = bounceCenter,
                radius = bounceRadius,
            ),
            radius = bounceRadius,
            center = bounceCenter,
        )

        // 6) lit-side key specular: broad soft crown + small crisp glint
        val specX = cx + lightSign * r * 0.36f * cutScaleX
        val specY = cy - r * 0.43f
        val specR = r * (0.42f + 0.14f * cutScaleX)
        drawCircle(
            brush = Brush.radialGradient(
                0.00f to palette.beadSpecular.copy(alpha = 0.78f * spec),
                0.36f to palette.beadSpecular.copy(alpha = 0.35f * spec),
                0.70f to palette.beadSpecular.copy(alpha = 0.09f * spec),
                1.00f to Color.Transparent,
                center = Offset(specX, specY),
                radius = specR,
            ),
            radius = specR,
            center = Offset(specX, specY),
        )
        val glintX = cx + lightSign * r * 0.42f * cutScaleX
        val glintY = cy - r * 0.50f
        val glintR = r * (0.16f + 0.06f * cutScaleX)
        drawCircle(
            brush = Brush.radialGradient(
                0.00f to Color.White.copy(alpha = 0.96f * spec),
                0.42f to palette.beadSpecular.copy(alpha = 0.46f * spec),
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
// Horizontal metallic divider disk (pul / nisane) after bead 33 and bead 66
// ---------------------------------------------------------------------------

private fun DrawScope.drawDividerDisk(
    cx: Float,
    cy: Float,
    d: Float,
    palette: TesbihPalette,
    snapGlow: Float = 0f,
    lightSign: Float = 1f,
    renderCache: StrandRenderCache,
    style: DividerStyle = DividerStyles.KEHRIBAR,
) {
    val rx = d * style.rxRatio
    val ry = d * style.ryRatio
    val glow = snapGlow.coerceIn(0f, 1f)
    val lightFromRight = lightSign >= 0f

    // 0) warm snap halo when a flick settles on the divider
    if (glow > 0.01f) {
        drawOval(
            brush = Brush.radialGradient(
                0.00f to palette.durakLight.copy(alpha = 0.46f * glow),
                0.45f to palette.durakBase.copy(alpha = 0.20f * glow),
                1.00f to Color.Transparent,
                center = Offset(cx, cy),
                radius = rx * 1.55f,
            ),
            topLeft = Offset(cx - rx * 1.75f, cy - ry * 3.0f),
            size = Size(rx * 3.5f, ry * 6.0f),
        )
    }

    // 1) soft contact/cast shadow under the disk, thrown down-away from the light
    val shadowX = cx - lightSign * rx * 0.24f
    val shadowY = cy + ry * 0.92f
    drawOval(
        brush = Brush.radialGradient(
            0.00f to Color.Black.copy(alpha = 0.56f),
            0.55f to Color.Black.copy(alpha = 0.27f),
            1.00f to Color.Transparent,
            center = Offset(shadowX, shadowY),
            radius = rx * 1.22f,
        ),
        topLeft = Offset(shadowX - rx * 1.30f, shadowY - ry * 1.30f),
        size = Size(rx * 2.60f, ry * 2.60f),
    )

    // 2) outer coin rim: dark edge + metallic wrap
    val bodyTopLeft = Offset(cx - rx, cy - ry)
    val bodySize = Size(rx * 2f, ry * 2f)
    drawOval(
        brush = Brush.linearGradient(
            *(renderCache.dividerCoinStops),
            start = Offset(cx - rx, cy),
            end = Offset(cx + rx, cy),
        ),
        topLeft = bodyTopLeft,
        size = bodySize,
    )

    // 3) beveled inner face (slightly raised, galleried pul)
    val faceRx = rx * 0.85f
    val faceRy = ry * 0.72f
    val faceTopLeft = Offset(cx - faceRx, cy - faceRy)
    val faceSize = Size(faceRx * 2f, faceRy * 2f)
    drawOval(
        brush = Brush.linearGradient(
            *(renderCache.dividerFaceStops),
            start = Offset(cx - faceRx, cy),
            end = Offset(cx + faceRx, cy),
        ),
        topLeft = faceTopLeft,
        size = faceSize,
    )
    // upper-third specular wash
    drawOval(
        brush = Brush.verticalGradient(
            0.00f to palette.durakLight.copy(alpha = 0.58f),
            0.34f to palette.durakLight.copy(alpha = 0.16f),
            0.56f to Color.Transparent,
            1.00f to Color.Transparent,
            startY = cy - faceRy,
            endY = cy + faceRy,
        ),
        topLeft = faceTopLeft,
        size = faceSize,
    )
    // underside occlusion
    drawOval(
        brush = Brush.verticalGradient(
            0.00f to Color.Transparent,
            0.46f to Color.Transparent,
            0.78f to palette.durakGroove.copy(alpha = 0.44f),
            1.00f to palette.durakGroove.copy(alpha = 0.76f),
            startY = cy - faceRy,
            endY = cy + faceRy,
        ),
        topLeft = faceTopLeft,
        size = faceSize,
    )

    // 4) material-specific craftsmanship. Every DividerCraftStyle has its own
    //    silhouette/ornament language so dividers read apart even in grayscale.
    val grooveW = ry * DIVIDER_GROOVE_W_RY
    val ribW = ry * DIVIDER_RIB_W_RY
    val ribNodeR = ry * DIVIDER_RIB_NODE_R_RY
    val halfSpan = (Math.PI.toFloat() * 0.5f) * 0.93f
    when (style.craft) {
        DividerCraftStyle.REEDED_COIN -> {
            val fluteCount = style.ornamentCount.coerceAtLeast(4)
            for (k in 0 until fluteCount - 1) {
                val t = ((k + 1f) / fluteCount) * 2f - 1f
                val theta = t * halfSpan
                val x = cx + sin(theta) * faceRx * 0.93f
                val extent = cos(theta) * faceRy * 0.86f
                drawLine(
                    color = palette.durakGroove.copy(alpha = 0.52f),
                    start = Offset(x, cy - extent),
                    end = Offset(x, cy + extent),
                    strokeWidth = grooveW,
                    cap = StrokeCap.Round,
                )
            }
            for (k in 0 until fluteCount) {
                val t = ((k + 0.5f) / fluteCount) * 2f - 1f
                val theta = t * halfSpan
                val x = cx + sin(theta) * faceRx * 0.93f
                val extent = cos(theta) * faceRy * 0.88f
                val directionalT = if (lightFromRight) t else -t
                val lit = 0.32f + 0.68f * ((directionalT * 0.5f + 0.5f).coerceIn(0f, 1f))
                drawLine(
                    brush = Brush.verticalGradient(
                        0.00f to palette.durakLight.copy(alpha = (0.88f * lit).coerceIn(0f, 1f)),
                        0.30f to palette.durakLight.copy(alpha = (0.42f * lit).coerceIn(0f, 1f)),
                        0.58f to palette.durakBase.copy(alpha = 0.55f),
                        0.84f to palette.durakDark.copy(alpha = 0.70f),
                        1.00f to palette.durakGroove.copy(alpha = 0.50f),
                        startY = cy - extent,
                        endY = cy + extent,
                    ),
                    start = Offset(x, cy - extent),
                    end = Offset(x, cy + extent),
                    strokeWidth = ribW,
                    cap = StrokeCap.Round,
                )
                drawCircle(
                    color = palette.durakLight.copy(alpha = 0.58f * lit),
                    radius = ribNodeR,
                    center = Offset(x, cy - extent * 0.55f),
                )
            }
        }

        DividerCraftStyle.BRUSHED_FLAT -> {
            val lines = style.ornamentCount.coerceAtLeast(5)
            for (k in 0 until lines) {
                val t = (k + 0.5f) / lines
                val dy = (t * 2f - 1f) * faceRy * 0.78f
                val halfSpanX = faceRx * 0.90f * sqrt(
                    max(0f, 1f - (dy / faceRy) * (dy / faceRy))
                )
                val dark = k % 2 == 0
                drawLine(
                    color = palette.durakGroove.copy(alpha = if (dark) 0.34f else 0.20f),
                    start = Offset(cx - halfSpanX, cy + dy),
                    end = Offset(cx + halfSpanX, cy + dy),
                    strokeWidth = ry * 0.030f,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = palette.durakLight.copy(alpha = if (dark) 0.30f else 0.42f),
                    start = Offset(cx - halfSpanX * 0.94f, cy + dy + ry * 0.035f),
                    end = Offset(cx + halfSpanX * 0.94f, cy + dy + ry * 0.035f),
                    strokeWidth = ry * 0.018f,
                    cap = StrokeCap.Round,
                )
            }
        }

        DividerCraftStyle.STEPPED_COLLAR -> {
            val steps = style.ornamentCount.coerceAtLeast(2)
            for (step in 0 until steps) {
                val factor = 0.84f - step * (0.50f / steps)
                val stepRx = rx * factor
                val stepRy = ry * factor
                drawOval(
                    brush = Brush.linearGradient(
                        *(renderCache.dividerCoinStops),
                        start = Offset(cx - stepRx, cy),
                        end = Offset(cx + stepRx, cy),
                    ),
                    topLeft = Offset(cx - stepRx, cy - stepRy),
                    size = Size(stepRx * 2f, stepRy * 2f),
                )
                drawOval(
                    color = palette.durakGroove.copy(alpha = 0.58f),
                    topLeft = Offset(cx - stepRx, cy - stepRy),
                    size = Size(stepRx * 2f, stepRy * 2f),
                    style = Stroke(width = ry * 0.052f),
                )
                drawOval(
                    color = palette.durakLight.copy(alpha = 0.50f),
                    topLeft = Offset(cx - stepRx * 0.94f, cy - stepRy * 0.94f),
                    size = Size(stepRx * 1.88f, stepRy * 1.88f),
                    style = Stroke(width = ry * 0.024f),
                )
            }
        }

        DividerCraftStyle.TWIN_RING -> {
            val rings = style.ornamentCount.coerceAtLeast(2)
            for (ring in 0 until rings) {
                val factor = 0.84f - ring * (0.28f)
                val ringRx = rx * factor
                val ringRy = ry * factor
                drawOval(
                    color = palette.durakGroove.copy(alpha = 0.62f),
                    topLeft = Offset(cx - ringRx, cy - ringRy),
                    size = Size(ringRx * 2f, ringRy * 2f),
                    style = Stroke(width = ry * 0.115f),
                )
                drawArc(
                    color = palette.durakLight.copy(alpha = 0.88f),
                    startAngle = if (lightFromRight) -68f else 112f,
                    sweepAngle = 136f,
                    useCenter = false,
                    topLeft = Offset(cx - ringRx, cy - ringRy),
                    size = Size(ringRx * 2f, ringRy * 2f),
                    style = Stroke(width = ry * 0.060f, cap = StrokeCap.Round),
                )
                drawArc(
                    color = palette.durakDark.copy(alpha = 0.74f),
                    startAngle = if (lightFromRight) 112f else -68f,
                    sweepAngle = 136f,
                    useCenter = false,
                    topLeft = Offset(cx - ringRx, cy - ringRy),
                    size = Size(ringRx * 2f, ringRy * 2f),
                    style = Stroke(width = ry * 0.055f, cap = StrokeCap.Round),
                )
            }
        }

        DividerCraftStyle.BEADED_ROSETTE -> {
            val beads = style.ornamentCount.coerceAtLeast(6)
            val beadR = min(ry * 0.30f, rx * 0.11f)
            val ringRx = rx * 0.84f
            val ringRy = ry * 0.78f
            for (k in 0 until beads) {
                val theta = (k.toFloat() / beads) * (Math.PI.toFloat() * 2f)
                val x = cx + cos(theta) * ringRx
                val y = cy + sin(theta) * ringRy
                val lit = 0.38f + 0.62f * (
                    ((if (lightFromRight) cos(theta) else -cos(theta)) * 0.5f + 0.5f)
                )
                drawCircle(
                    color = palette.durakGroove.copy(alpha = 0.62f),
                    radius = beadR * 1.08f,
                    center = Offset(x, y + ry * 0.04f),
                )
                drawCircle(
                    color = palette.durakBase,
                    radius = beadR,
                    center = Offset(x, y),
                )
                drawCircle(
                    color = palette.durakLight.copy(alpha = (0.78f * lit).coerceIn(0f, 1f)),
                    radius = beadR * 0.52f,
                    center = Offset(
                        x + (if (lightFromRight) -beadR * 0.18f else beadR * 0.18f),
                        y - beadR * 0.22f,
                    ),
                )
            }
            val innerBeads = (beads / 2).coerceAtLeast(3)
            val innerR = beadR * 0.62f
            for (k in 0 until innerBeads) {
                val theta = (k.toFloat() / innerBeads) * (Math.PI.toFloat() * 2f)
                val x = cx + cos(theta) * rx * 0.48f
                val y = cy + sin(theta) * ry * 0.42f
                drawCircle(
                    color = palette.durakLight.copy(alpha = 0.56f),
                    radius = innerR,
                    center = Offset(x, y),
                )
            }
        }

        DividerCraftStyle.FACETED_BAND -> {
            val facets = style.ornamentCount.coerceAtLeast(3)
            for (k in 0 until facets) {
                val t = (k + 1f) / (facets + 1f)
                val xTop = cx - faceRx * 0.84f + t * faceRx * 1.68f
                val xBottom = 2f * cx - xTop
                drawLine(
                    color = palette.durakGroove.copy(alpha = 0.50f),
                    start = Offset(xTop, cy - faceRy * 0.84f),
                    end = Offset(xBottom, cy + faceRy * 0.84f),
                    strokeWidth = grooveW,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = palette.durakLight.copy(alpha = 0.38f),
                    start = Offset(xBottom, cy - faceRy * 0.80f),
                    end = Offset(xTop, cy + faceRy * 0.80f),
                    strokeWidth = ribW * 0.62f,
                    cap = StrokeCap.Round,
                )
            }
            // Raised central facet band.
            drawOval(
                color = palette.durakGroove.copy(alpha = 0.46f),
                topLeft = Offset(cx - faceRx * 0.92f, cy - faceRy * 0.20f),
                size = Size(faceRx * 1.84f, faceRy * 0.40f),
                style = Stroke(width = ry * 0.060f),
            )
            drawArc(
                color = palette.durakLight.copy(alpha = 0.72f),
                startAngle = if (lightFromRight) -34f else 146f,
                sweepAngle = 68f,
                useCenter = false,
                topLeft = Offset(cx - faceRx * 0.88f, cy - faceRy * 0.80f),
                size = Size(faceRx * 1.76f, faceRy * 1.60f),
                style = Stroke(width = ry * 0.050f, cap = StrokeCap.Round),
            )
        }

        DividerCraftStyle.SCALLOPED_PUL -> {
            val lobes = style.ornamentCount.coerceAtLeast(6)
            val lobeR = min(ry * 0.42f, rx * 0.12f)
            for (k in 0 until lobes) {
                val theta = (k.toFloat() / lobes) * (Math.PI.toFloat() * 2f)
                val x = cx + cos(theta) * rx * 0.90f
                val y = cy + sin(theta) * ry * 0.86f
                if (k % 2 == 0) {
                    drawCircle(
                        color = palette.durakBase.copy(alpha = 0.92f),
                        radius = lobeR,
                        center = Offset(x, y),
                    )
                    drawCircle(
                        color = palette.durakLight.copy(alpha = 0.62f),
                        radius = lobeR * 0.46f,
                        center = Offset(x - lightSign * lobeR * 0.20f, y - lobeR * 0.24f),
                    )
                } else {
                    drawCircle(
                        color = palette.durakGroove.copy(alpha = 0.54f),
                        radius = lobeR * 0.86f,
                        center = Offset(x, y),
                    )
                }
            }
            // Scalloped inner arc accents.
            val innerLobes = (lobes / 2).coerceAtLeast(3)
            for (k in 0 until innerLobes) {
                val theta = (k.toFloat() / innerLobes) * (Math.PI.toFloat() * 2f)
                val x = cx + cos(theta) * faceRx * 0.56f
                val y = cy + sin(theta) * faceRy * 0.54f
                drawCircle(
                    color = palette.durakLight.copy(alpha = 0.48f),
                    radius = lobeR * 0.42f,
                    center = Offset(x, y),
                )
            }
        }

        DividerCraftStyle.ENGRAVED_DIAMOND -> {
            val rings = (style.ornamentCount / 2).coerceIn(2, 4)
            for (ring in 0 until rings) {
                val factor = 0.88f - ring * (0.44f / rings)
                val dx = faceRx * factor
                val dy = faceRy * factor
                val top = Offset(cx, cy - dy)
                val right = Offset(cx + dx, cy)
                val bottom = Offset(cx, cy + dy)
                val left = Offset(cx - dx, cy)
                val strokeW = if (ring == 0) grooveW else grooveW * 0.72f
                drawLine(
                    color = palette.durakGroove.copy(alpha = 0.58f),
                    start = top,
                    end = right,
                    strokeWidth = strokeW,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = palette.durakGroove.copy(alpha = 0.58f),
                    start = right,
                    end = bottom,
                    strokeWidth = strokeW,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = palette.durakGroove.copy(alpha = 0.58f),
                    start = bottom,
                    end = left,
                    strokeWidth = strokeW,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = palette.durakGroove.copy(alpha = 0.58f),
                    start = left,
                    end = top,
                    strokeWidth = strokeW,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = palette.durakLight.copy(alpha = 0.52f),
                    start = Offset(top.x - lightSign * strokeW * 0.35f, top.y + dy * 0.10f),
                    end = Offset(right.x - dx * 0.10f, right.y - lightSign * strokeW * 0.35f),
                    strokeWidth = ribW * 0.45f,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = palette.durakLight.copy(alpha = 0.40f),
                    start = Offset(bottom.x - lightSign * strokeW * 0.35f, bottom.y - dy * 0.10f),
                    end = Offset(left.x + dx * 0.10f, left.y - lightSign * strokeW * 0.35f),
                    strokeWidth = ribW * 0.45f,
                    cap = StrokeCap.Round,
                )
            }
        }
    }

    // 5) outer bevel rings: crisp lit-side highlight + shadow-side shade
    val rimW = ry * DIVIDER_RIM_W_RY
    val rimStart = if (lightFromRight) -68f else 112f
    drawArc(
        color = palette.durakLight.copy(alpha = 0.90f),
        startAngle = rimStart,
        sweepAngle = 136f,
        useCenter = false,
        topLeft = Offset(cx - rx * 0.88f, cy - ry * 0.88f),
        size = Size(rx * 1.76f, ry * 1.76f),
        style = Stroke(width = rimW, cap = StrokeCap.Round),
    )
    val shadeStart = if (lightFromRight) 112f else -68f
    drawArc(
        color = palette.durakDark.copy(alpha = 0.68f),
        startAngle = shadeStart,
        sweepAngle = 136f,
        useCenter = false,
        topLeft = Offset(cx - rx * 0.84f, cy - ry * 0.82f),
        size = Size(rx * 1.68f, ry * 1.64f),
        style = Stroke(width = rimW, cap = StrokeCap.Round),
    )

    // 6) centered raised boss + cord bore threading the disk
    val bossRx = rx * 0.26f
    val bossRy = ry * 0.46f
    drawOval(
        brush = Brush.linearGradient(
            *(renderCache.dividerBossStops),
            start = Offset(cx - bossRx, cy),
            end = Offset(cx + bossRx, cy),
        ),
        topLeft = Offset(cx - bossRx, cy - bossRy),
        size = Size(bossRx * 2f, bossRy * 2f),
    )
    val boreRx = rx * 0.085f
    val boreRy = ry * 0.24f
    drawOval(
        color = palette.durakGroove.copy(alpha = 0.88f),
        topLeft = Offset(cx - boreRx, cy - boreRy),
        size = Size(boreRx * 2f, boreRy * 2f),
    )
    drawOval(
        color = palette.durakLight.copy(alpha = 0.62f),
        topLeft = Offset(cx - bossRx * 0.78f, cy - bossRy * 0.78f),
        size = Size(bossRx * 1.56f, bossRy * 1.56f),
        style = Stroke(width = ry * DIVIDER_BOSS_RING_W_RY, cap = StrokeCap.Round),
    )

    // 7) bright specular kiss on the lit upper shoulder
    val kissLeft = if (lightFromRight) cx + rx * 0.28f else cx - rx * 0.62f
    drawOval(
        color = palette.durakLight.copy(alpha = 0.88f),
        topLeft = Offset(kissLeft, cy - ry * 0.66f),
        size = Size(rx * 0.34f, ry * 0.28f),
    )
    if (lightFromRight) {
        drawOval(
            color = palette.durakLight.copy(alpha = 0.42f),
            topLeft = Offset(cx + rx * 0.60f, cy - ry * 0.18f),
            size = Size(rx * 0.18f, ry * 0.32f),
        )
    } else {
        drawOval(
            color = palette.durakLight.copy(alpha = 0.42f),
            topLeft = Offset(cx - rx * 0.78f, cy - ry * 0.18f),
            size = Size(rx * 0.18f, ry * 0.32f),
        )
    }
}

// ---------------------------------------------------------------------------
// Cut-aware turned imame at position 100 (99 beads + 1 imame = 100)
// ---------------------------------------------------------------------------

private fun buildImamePath(
    path: Path,
    cx: Float,
    cy: Float,
    d: Float,
    beadCut: BeadCut,
): Path {
    val cubics = ImameGeometry.normalizedCubics(beadCut)
    path.reset()
    val first = cubics[0]
    path.moveTo(cx + first.startX * d, cy + first.startY * d)
    var i = 0
    val count = cubics.size
    while (i < count) {
        val segment = cubics[i]
        path.cubicTo(
            cx + segment.control1X * d,
            cy + segment.control1Y * d,
            cx + segment.control2X * d,
            cy + segment.control2Y * d,
            cx + segment.endX * d,
            cy + segment.endY * d,
        )
        i++
    }
    path.close()
    return path
}

/**
 * Closed curved band around the imame cylinder. Both long edges bow downward
 * by [bow] at the centre (front of the cylinder) while meeting the sides at
 * [topY] and `topY + thickness`, so collars / boğum bands share the same 3D
 * perspective as the beads and divider disks.
 */
private fun buildCurvedBandPath(
    path: Path,
    cx: Float,
    topY: Float,
    halfWidth: Float,
    thickness: Float,
    bow: Float,
): Path {
    val left = cx - halfWidth
    val right = cx + halfWidth
    val ctrlOffsetX = halfWidth * 0.6666667f
    val ctrlOffsetY = bow * 1.3333334f
    path.reset()
    path.moveTo(left, topY)
    path.cubicTo(
        left + ctrlOffsetX, topY + ctrlOffsetY,
        right - ctrlOffsetX, topY + ctrlOffsetY,
        right, topY,
    )
    path.lineTo(right, topY + thickness)
    path.cubicTo(
        right - ctrlOffsetX, topY + thickness + ctrlOffsetY,
        left + ctrlOffsetX, topY + thickness + ctrlOffsetY,
        left, topY + thickness,
    )
    path.close()
    return path
}

/** Open curved arc across the front of the cylinder at side height [y]. */
private fun buildCurvedArcPath(
    path: Path,
    cx: Float,
    y: Float,
    halfWidth: Float,
    bow: Float,
): Path {
    val left = cx - halfWidth
    val right = cx + halfWidth
    val ctrlOffsetX = halfWidth * 0.6666667f
    val ctrlOffsetY = bow * 1.3333334f
    path.reset()
    path.moveTo(left, y)
    path.cubicTo(
        left + ctrlOffsetX, y + ctrlOffsetY,
        right - ctrlOffsetX, y + ctrlOffsetY,
        right, y,
    )
    return path
}

private fun DrawScope.drawImameShadow(
    cx: Float,
    cy: Float,
    d: Float,
    lightSign: Float,
    beadCut: BeadCut,
) {
    val spec = ImameGeometry.specFor(beadCut)
    val rx = d * spec.bellyHalfWidthD * 1.28f
    val ry = d * 0.98f
    val shadowX = cx - lightSign * d * 0.10f
    val shadowY = cy + d * 0.12f
    drawOval(
        brush = Brush.radialGradient(
            0.00f to Color.Black.copy(alpha = 0.55f),
            0.52f to Color.Black.copy(alpha = 0.27f),
            0.82f to Color.Black.copy(alpha = 0.09f),
            1.00f to Color.Transparent,
            center = Offset(shadowX, shadowY),
            radius = ry * 1.12f,
        ),
        topLeft = Offset(shadowX - rx, shadowY - ry * 1.12f),
        size = Size(rx * 2f, ry * 2.24f),
    )
}

/** Effective visual wear for the imame, mirroring the bead stage crossfade. */
private fun imameWearSurface(frame: WearFrame, beadId: Int): Float {
    if (!frame.active) return 0f
    val currentStage = frame.currentStageFor(beadId)
    val previousStage = frame.previousStageFor(beadId)
    val durability = BeadWearModel.beadDurability(frame.seed, beadId)
    val currentEffective = if (currentStage > 0) {
        BeadWearModel.effectiveWear(
            BeadWearModel.normalizedWearForStage(currentStage),
            durability,
        )
    } else {
        0f
    }
    val previousEffective = if (previousStage > 0) {
        BeadWearModel.effectiveWear(
            BeadWearModel.normalizedWearForStage(previousStage),
            durability,
        )
    } else {
        0f
    }
    val display = if (previousStage != currentStage) {
        previousEffective + (currentEffective - previousEffective) * frame.crossfade
    } else {
        currentEffective
    }
    return display.coerceIn(0f, 1f)
}

private fun DrawScope.drawImame(
    cx: Float,
    cy: Float,
    d: Float,
    palette: TesbihPalette,
    depthShade: Float,
    lightSign: Float,
    drawCache: StrandRenderCache,
    beadCut: BeadCut,
    dividerStyle: DividerStyle,
    wearFrame: WearFrame,
    wearBeadId: Int,
    yaw: Float = 0f,
) {
    val spec = ImameGeometry.specFor(beadCut)
    val halfHeight = d * ImameGeometry.HEIGHT_RATIO * 0.5f
    val top = cy - halfHeight
    val bottom = cy + halfHeight
    val totalHeight = bottom - top
    val bodyHw = d * spec.maxHalfWidthD
    val bellyHw = d * spec.bellyHalfWidthD
    val lightFromRight = lightSign >= 0f
    val bodyPath = buildImamePath(drawCache.imameBodyPath, cx, cy, d, beadCut)
    val clipPad = d * 0.06f
    val clipLeft = cx - bodyHw - clipPad
    val clipTop = top - clipPad
    val clipSize = Size((bodyHw + clipPad) * 2f, totalHeight + clipPad * 2f)

    val wearProfile = if (wearFrame.active) wearFrame.profile else null
    val wearSurface = if (wearProfile != null) imameWearSurface(wearFrame, wearBeadId) else 0f
    val glossFactor = if (wearProfile != null) {
        (1f - wearProfile.dullness * wearSurface * 0.95f).coerceIn(0.05f, 1f)
    } else {
        1f
    }
    val specStrength = (palette.specularStrength * glossFactor).coerceIn(0f, 1f)

    clipPath(bodyPath) {
        // 1) Cylindrical material body: multi-stop key-light gradient matching
        //    palette.bead* so the imame belongs to the same material.
        drawRect(
            brush = Brush.linearGradient(
                *(drawCache.imameBodyStops),
                start = Offset(cx - bodyHw, cy),
                end = Offset(cx + bodyHw, cy),
            ),
            topLeft = Offset(clipLeft, clipTop),
            size = clipSize,
        )
        // 2) Vertical form falloff: lit upper shoulder, weighted dark base.
        drawRect(
            brush = Brush.verticalGradient(
                0.00f to palette.beadHighlight.copy(alpha = 0.30f),
                0.24f to Color.Transparent,
                0.66f to Color.Transparent,
                1.00f to palette.beadShadow.copy(alpha = 0.52f),
                startY = top,
                endY = bottom,
            ),
            topLeft = Offset(clipLeft, clipTop),
            size = clipSize,
        )
        // 3) Shadow-side terminator matching the bead body lighting.
        drawRect(
            brush = Brush.linearGradient(
                0.00f to Color.Black.copy(alpha = 0.42f),
                0.34f to Color.Black.copy(alpha = 0.18f),
                0.68f to Color.Transparent,
                start = Offset(cx - lightSign * bodyHw, cy),
                end = Offset(cx + lightSign * bodyHw, cy),
            ),
            topLeft = Offset(clipLeft, clipTop),
            size = clipSize,
        )

        // 4) Material veins wrapped around the turned axis so spinning the
        //    imame visibly turns its wood/amber grain beneath the fixed light.
        if (palette.veinStrength > 0.01f) {
            val safeYaw = BeadRotationState.wrapAngleRad(yaw)
            val halfPi = (PI * 0.5).toFloat()
            for (face in 0 until 4) {
                val facePhi = face * halfPi
                val faceZ = BeadRotationState.projectedCos(facePhi, safeYaw)
                val faceFade = BeadRotationState.limbFade(faceZ)
                if (faceFade <= 0.002f) continue
                val vs = palette.veinStrength * faceFade
                val shiftX = BeadRotationState.projectedSin(facePhi, safeYaw) * bellyHw * 0.85f
                val foreshorten = faceZ.coerceIn(0.12f, 1f)
                translate(left = shiftX, top = 0f) {
                    scale(scaleX = foreshorten, scaleY = 1f, pivot = Offset(cx, cy)) {
                        val veinA = drawCache.imameVeinAPath.also {
                            it.reset()
                            val drift = if (face % 2 == 0) -0.28f else 0.14f
                            it.moveTo(cx + bellyHw * drift, top + d * 0.38f)
                            it.cubicTo(
                                cx + bellyHw * (drift - 0.28f), top + d * 0.62f,
                                cx + bellyHw * (drift + 0.26f), top + d * 0.92f,
                                cx + bellyHw * (drift - 0.08f), top + d * 1.26f,
                            )
                        }
                        drawPath(
                            path = veinA,
                            color = palette.beadVein.copy(alpha = (0.24f * vs).coerceIn(0f, 1f)),
                            style = drawCache.imameVeinStrokeA,
                        )
                        val veinB = drawCache.imameVeinBPath.also {
                            it.reset()
                            val drift = if (face % 2 == 0) 0.34f else -0.22f
                            it.moveTo(cx + bellyHw * drift, top + d * 0.42f)
                            it.cubicTo(
                                cx + bellyHw * (drift - 0.26f), top + d * 0.68f,
                                cx + bellyHw * (drift + 0.24f), top + d * 0.96f,
                                cx + bellyHw * (drift - 0.18f), top + d * 1.28f,
                            )
                        }
                        drawPath(
                            path = veinB,
                            color = palette.beadVeinLight.copy(alpha = (0.20f * vs).coerceIn(0f, 1f)),
                            style = drawCache.imameVeinStrokeB,
                        )
                    }
                }
            }
        }

        // 5) Curved turning grooves / barrel bevel highlights.
        val arc = drawCache.imameArcPath
        if (beadCut == BeadCut.KAPSUL) {
            // Crisp bevel edges at the top and bottom of the cylindrical barrel.
            buildCurvedArcPath(arc, cx, top + d * 0.52f, bodyHw * 1.04f, d * 0.036f)
            drawPath(
                path = arc,
                color = palette.beadDeep.copy(alpha = 0.42f),
                style = drawCache.imameBandEdgeStroke,
            )
            buildCurvedArcPath(arc, cx, top + d * 0.56f, bodyHw * 1.02f, d * 0.036f)
            drawPath(
                path = arc,
                color = palette.beadHighlight.copy(alpha = 0.28f),
                style = drawCache.imameBandThinEdgeStroke,
            )
            buildCurvedArcPath(arc, cx, top + d * 1.20f, bodyHw * 1.04f, d * 0.038f)
            drawPath(
                path = arc,
                color = palette.beadDeep.copy(alpha = 0.40f),
                style = drawCache.imameBandEdgeStroke,
            )
            buildCurvedArcPath(arc, cx, top + d * 1.24f, bodyHw * 1.02f, d * 0.038f)
            drawPath(
                path = arc,
                color = palette.beadHighlight.copy(alpha = 0.26f),
                style = drawCache.imameBandThinEdgeStroke,
            )
        } else {
            var grooveIndex = 0
            while (grooveIndex < 3) {
                val grooveY = top + d * (0.64f + grooveIndex * 0.16f)
                val grooveHalf = bellyHw * (0.74f + grooveIndex * 0.13f)
                buildCurvedArcPath(arc, cx, grooveY, grooveHalf, d * 0.030f)
                drawPath(
                    path = arc,
                    color = palette.beadDeep.copy(alpha = 0.38f),
                    style = drawCache.imameBandEdgeStroke,
                )
                buildCurvedArcPath(arc, cx, grooveY + d * 0.014f, grooveHalf * 0.96f, d * 0.030f)
                drawPath(
                    path = arc,
                    color = palette.beadHighlight.copy(alpha = 0.26f),
                    style = drawCache.imameBandThinEdgeStroke,
                )
                grooveIndex++
            }
        }

        // 6) Subtle wear / patina tinting when wear is active (dulled gloss is
        //    already folded into specStrength above). Mirrors buildWearStyle:
        //    gentle matte wash, radial patina stronger near the rim, and an
        //    edgeTint ring that is strictly transparent across the center.
        if (wearProfile != null && wearSurface > 0.001f) {
            val surface = wearSurface.coerceIn(0f, 1f)
            drawRect(
                color = wearProfile.matteColor,
                alpha = (0.18f * wearProfile.dullness * surface).coerceIn(0f, 0.20f),
                topLeft = Offset(clipLeft, clipTop),
                size = clipSize,
            )
            val patinaAlpha = (
                0.26f * (
                    0.45f +
                        0.30f * wearProfile.darken.coerceIn(0f, 1f) +
                        0.25f * wearProfile.colorShift.coerceIn(0f, 1f)
                    ) * surface
                ).coerceIn(0f, 0.26f)
            val edgeAlpha = (
                0.24f * wearProfile.edgeWear.coerceIn(0f, 1f) * surface
                ).coerceIn(0f, 0.24f)
            val wearRadius = drawCache.imameWearRadius
            translate(left = cx, top = cy) {
                scale(
                    scaleX = bodyHw / wearRadius,
                    scaleY = 1f,
                    pivot = Offset.Zero,
                ) {
                    drawCircle(
                        brush = drawCache.imameWearPatinaBrush,
                        radius = wearRadius,
                        center = Offset.Zero,
                        alpha = patinaAlpha,
                    )
                    drawCircle(
                        brush = drawCache.imameWearEdgeBrush,
                        radius = wearRadius,
                        center = Offset.Zero,
                        alpha = edgeAlpha,
                    )
                }
            }
        }

        // 7) Curved 3D metallic collar (boğum) near the base, harmonized with
        //    the active material's divider craftsmanship.
        val collarHw = d * spec.collarHalfWidthD * 0.995f
        val collarTop = cy + d * spec.collarBandTopY
        val collarH = d * spec.collarBandHeight
        val collarBow = d * 0.042f
        val bandPath = buildCurvedBandPath(
            drawCache.imameBandPath,
            cx,
            collarTop,
            collarHw,
            collarH,
            collarBow,
        )
        drawPath(
            path = bandPath,
            brush = Brush.linearGradient(
                *(drawCache.imameCollarStops),
                start = Offset(cx - collarHw * 1.08f, cy),
                end = Offset(cx + collarHw * 1.08f, cy),
            ),
        )
        buildCurvedArcPath(arc, cx, collarTop + d * 0.008f, collarHw * 0.94f, collarBow)
        drawPath(
            path = arc,
            color = palette.durakLight.copy(alpha = 0.86f),
            style = drawCache.imameBandEdgeStroke,
        )
        buildCurvedArcPath(arc, cx, collarTop + collarH - d * 0.012f, collarHw * 0.94f, collarBow)
        drawPath(
            path = arc,
            color = palette.durakDark.copy(alpha = 0.80f),
            style = drawCache.imameBandEdgeStroke,
        )
        val collarRibs = (dividerStyle.ornamentCount / 2).coerceIn(3, 8)
        when (dividerStyle.craft) {
            DividerCraftStyle.TWIN_RING -> {
                var ring = 0
                while (ring < 2) {
                    val fraction = if (ring == 0) 0.38f else 0.68f
                    buildCurvedArcPath(
                        arc,
                        cx,
                        collarTop + collarH * fraction,
                        collarHw * 0.82f,
                        collarBow * 0.65f,
                    )
                    drawPath(
                        path = arc,
                        color = if (ring == 0) palette.durakLight.copy(alpha = 0.72f)
                        else palette.durakGroove.copy(alpha = 0.58f),
                        style = drawCache.imameBandThinEdgeStroke,
                    )
                    ring++
                }
            }

            DividerCraftStyle.STEPPED_COLLAR -> {
                var step = 1
                while (step < 3) {
                    val fraction = step / 3f
                    buildCurvedArcPath(
                        arc,
                        cx,
                        collarTop + collarH * fraction,
                        collarHw * 0.84f,
                        collarBow * 0.72f,
                    )
                    drawPath(
                        path = arc,
                        color = palette.durakGroove.copy(alpha = 0.62f),
                        style = drawCache.imameBandThinEdgeStroke,
                    )
                    buildCurvedArcPath(
                        arc,
                        cx,
                        collarTop + collarH * fraction + d * 0.007f,
                        collarHw * 0.82f,
                        collarBow * 0.72f,
                    )
                    drawPath(
                        path = arc,
                        color = palette.durakLight.copy(alpha = 0.50f),
                        style = drawCache.imameBandThinEdgeStroke,
                    )
                    step++
                }
            }

            DividerCraftStyle.BEADED_ROSETTE -> {
                val beads = (dividerStyle.ornamentCount / 3).coerceIn(4, 6)
                val beadR = collarH * 0.21f
                var k = 0
                while (k < beads) {
                    val t = ((k + 0.5f) / beads) * 2f - 1f
                    val x = cx + t * collarHw * 0.78f
                    val y = collarTop + collarH * 0.50f + collarBow * (1f - t * t)
                    val lightT = if (lightFromRight) t else -t
                    val lit = 0.42f + 0.58f * ((lightT * 0.5f + 0.5f).coerceIn(0f, 1f))
                    drawCircle(
                        color = palette.durakGroove.copy(alpha = 0.62f),
                        radius = beadR * 1.16f,
                        center = Offset(x, y + d * 0.004f),
                    )
                    drawCircle(
                        color = palette.durakBase,
                        radius = beadR,
                        center = Offset(x, y),
                    )
                    drawCircle(
                        color = palette.durakLight.copy(alpha = (0.80f * lit).coerceIn(0f, 1f)),
                        radius = beadR * 0.48f,
                        center = Offset(x + lightSign * beadR * 0.18f, y - beadR * 0.20f),
                    )
                    k++
                }
            }

            DividerCraftStyle.FACETED_BAND -> {
                var k = 0
                while (k < 4) {
                    val tTop = -0.80f + k * 0.533f
                    val tBottom = -0.80f + (3 - k) * 0.533f
                    val x1 = cx + tTop * collarHw * 0.80f
                    val y1 = collarTop + collarBow * (1f - tTop * tTop)
                    val x2 = cx + tBottom * collarHw * 0.80f
                    val y2 = collarTop + collarH + collarBow * (1f - tBottom * tBottom)
                    drawLine(
                        color = palette.durakGroove.copy(alpha = 0.52f),
                        start = Offset(x1, y1),
                        end = Offset(x2, y2),
                        strokeWidth = d * 0.009f,
                        cap = StrokeCap.Round,
                    )
                    k++
                }
            }

            DividerCraftStyle.ENGRAVED_DIAMOND -> {
                val xLeft = cx - collarHw * 0.72f
                val xRight = cx + collarHw * 0.72f
                val topOffset = collarBow * 0.48f
                drawLine(
                    color = palette.durakGroove.copy(alpha = 0.58f),
                    start = Offset(xLeft, collarTop + topOffset),
                    end = Offset(xRight, collarTop + collarH + topOffset),
                    strokeWidth = d * 0.009f,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = palette.durakGroove.copy(alpha = 0.58f),
                    start = Offset(xRight, collarTop + topOffset),
                    end = Offset(xLeft, collarTop + collarH + topOffset),
                    strokeWidth = d * 0.009f,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = palette.durakLight.copy(alpha = 0.50f),
                    start = Offset(xLeft + d * 0.006f, collarTop + topOffset + d * 0.005f),
                    end = Offset(xRight - d * 0.006f, collarTop + collarH + topOffset + d * 0.005f),
                    strokeWidth = d * 0.006f,
                    cap = StrokeCap.Round,
                )
            }

            else -> {
                var k = 0
                while (k < collarRibs) {
                    val t = ((k + 0.5f) / collarRibs) * 2f - 1f
                    val x = cx + t * collarHw * 0.86f
                    val arcOffset = collarBow * (1f - t * t)
                    val yTop = collarTop + arcOffset + collarH * 0.10f
                    val yBottom = collarTop + arcOffset + collarH * 0.90f
                    val lightT = if (lightFromRight) t else -t
                    val lit = 0.32f + 0.68f * ((lightT * 0.5f + 0.5f).coerceIn(0f, 1f))
                    drawLine(
                        color = palette.durakGroove.copy(alpha = 0.56f),
                        start = Offset(x - d * 0.006f, yTop),
                        end = Offset(x - d * 0.006f, yBottom),
                        strokeWidth = d * 0.008f,
                        cap = StrokeCap.Round,
                    )
                    drawLine(
                        color = palette.durakLight.copy(alpha = (0.78f * lit).coerceIn(0f, 1f)),
                        start = Offset(x + d * 0.006f, yTop),
                        end = Offset(x + d * 0.006f, yBottom),
                        strokeWidth = d * 0.010f,
                        cap = StrokeCap.Round,
                    )
                    k++
                }
            }
        }

        // 8) Slim curved metallic neck band under the finial.
        val neckHw = d * spec.neckBandHalfWidthD
        val neckTop = cy - d * 0.685f
        val neckH = d * 0.058f
        val neckBow = d * 0.016f
        val neckPath = buildCurvedBandPath(
            drawCache.imameBandPath,
            cx,
            neckTop,
            neckHw,
            neckH,
            neckBow,
        )
        drawPath(
            path = neckPath,
            brush = Brush.linearGradient(
                *(drawCache.imameNeckStops),
                start = Offset(cx - neckHw * 1.15f, cy),
                end = Offset(cx + neckHw * 1.15f, cy),
            ),
        )
        buildCurvedArcPath(arc, cx, neckTop + d * 0.004f, neckHw * 0.90f, neckBow)
        drawPath(
            path = arc,
            color = palette.durakLight.copy(alpha = 0.85f),
            style = drawCache.imameBandThinEdgeStroke,
        )
        buildCurvedArcPath(arc, cx, neckTop + neckH - d * 0.008f, neckHw * 0.90f, neckBow)
        drawPath(
            path = arc,
            color = palette.durakDark.copy(alpha = 0.78f),
            style = drawCache.imameBandThinEdgeStroke,
        )
        when (dividerStyle.craft) {
            DividerCraftStyle.TWIN_RING,
            DividerCraftStyle.STEPPED_COLLAR -> {
                buildCurvedArcPath(arc, cx, neckTop + neckH * 0.50f, neckHw * 0.78f, neckBow * 0.66f)
                drawPath(
                    path = arc,
                    color = palette.durakGroove.copy(alpha = 0.58f),
                    style = drawCache.imameBandThinEdgeStroke,
                )
            }

            DividerCraftStyle.BEADED_ROSETTE -> {
                var k = 0
                while (k < 3) {
                    val t = (k - 1) * 0.48f
                    drawCircle(
                        color = palette.durakLight.copy(alpha = 0.70f),
                        radius = neckH * 0.17f,
                        center = Offset(
                            cx + t * neckHw * 0.72f,
                            neckTop + neckH * 0.5f + neckBow * (1f - t * t),
                        ),
                    )
                    k++
                }
            }

            else -> Unit
        }

        // 9) Finial cap at the very top of the turned silhouette.
        val finialHw = d * spec.finialHalfWidthD * 0.92f
        val finialTop = cy - d * 0.842f
        val finialH = d * 0.080f
        val finialBow = d * 0.012f
        val finialPath = buildCurvedBandPath(
            drawCache.imameBandPath,
            cx,
            finialTop,
            finialHw,
            finialH,
            finialBow,
        )
        drawPath(
            path = finialPath,
            brush = Brush.linearGradient(
                *(drawCache.imameFinialStops),
                start = Offset(cx - finialHw * 1.10f, cy),
                end = Offset(cx + finialHw * 1.10f, cy),
            ),
        )
        buildCurvedArcPath(arc, cx, finialTop + d * 0.006f, finialHw * 0.85f, finialBow)
        drawPath(
            path = arc,
            color = palette.durakLight.copy(alpha = 0.82f),
            style = drawCache.imameBandThinEdgeStroke,
        )

        // 10) Base ring above the lower bore.
        val baseHw = d * spec.baseBandHalfWidthD
        val baseTop = cy + d * spec.baseBandTopY
        val baseH = d * spec.baseBandHeight
        val baseBow = d * 0.028f
        val basePath = buildCurvedBandPath(
            drawCache.imameBandPath,
            cx,
            baseTop,
            baseHw,
            baseH,
            baseBow,
        )
        drawPath(
            path = basePath,
            brush = Brush.linearGradient(
                *(drawCache.imameBaseStops),
                start = Offset(cx - baseHw * 1.08f, cy),
                end = Offset(cx + baseHw * 1.08f, cy),
            ),
        )
        buildCurvedArcPath(arc, cx, baseTop + d * 0.006f, baseHw * 0.94f, baseBow)
        drawPath(
            path = arc,
            color = palette.durakLight.copy(alpha = 0.80f),
            style = drawCache.imameBandEdgeStroke,
        )
        buildCurvedArcPath(arc, cx, baseTop + baseH - d * 0.010f, baseHw * 0.94f, baseBow)
        drawPath(
            path = arc,
            color = palette.durakDark.copy(alpha = 0.78f),
            style = drawCache.imameBandEdgeStroke,
        )
        var baseGroove = 0
        while (baseGroove < 3) {
            val t = ((baseGroove + 0.5f) / 3f) * 2f - 1f
            val x = cx + t * baseHw * 0.78f
            val arcOffset = baseBow * (1f - t * t)
            drawLine(
                color = palette.durakGroove.copy(alpha = 0.52f),
                start = Offset(x - d * 0.005f, baseTop + arcOffset + baseH * 0.16f),
                end = Offset(x - d * 0.005f, baseTop + arcOffset + baseH * 0.84f),
                strokeWidth = d * 0.007f,
                cap = StrokeCap.Round,
            )
            drawLine(
                color = palette.durakLight.copy(alpha = 0.62f),
                start = Offset(x + d * 0.005f, baseTop + arcOffset + baseH * 0.18f),
                end = Offset(x + d * 0.005f, baseTop + arcOffset + baseH * 0.82f),
                strokeWidth = d * 0.008f,
                cap = StrokeCap.Round,
            )
            baseGroove++
        }

        // 11) Crisp silk-cord entry / exit seating bores at both poles. The
        //     whole imame is rotated by the local rope tilt in drawStrandItem,
        //     so these bores stay centred on the local rope axis.
        val topBoreY = cy - d * 0.790f
        val topBoreRx = d * 0.052f
        val topBoreRy = d * 0.028f
        drawOval(
            color = Color.Black.copy(alpha = 0.78f),
            topLeft = Offset(cx - topBoreRx, topBoreY - topBoreRy),
            size = Size(topBoreRx * 2f, topBoreRy * 2f),
        )
        drawOval(
            color = palette.durakGroove.copy(alpha = 0.62f),
            topLeft = Offset(cx - topBoreRx, topBoreY - topBoreRy),
            size = Size(topBoreRx * 2f, topBoreRy * 2f),
            style = drawCache.imameBandThinEdgeStroke,
        )
        drawLine(
            color = palette.beadHighlight.copy(alpha = 0.34f),
            start = Offset(cx - topBoreRx * 0.70f, topBoreY + topBoreRy * 0.78f),
            end = Offset(cx + topBoreRx * 0.70f, topBoreY + topBoreRy * 0.78f),
            strokeWidth = d * 0.007f,
            cap = StrokeCap.Round,
        )
        val bottomBoreY = cy + d * 0.815f
        val bottomBoreRx = d * 0.064f
        val bottomBoreRy = d * 0.030f
        drawOval(
            color = Color.Black.copy(alpha = 0.78f),
            topLeft = Offset(cx - bottomBoreRx, bottomBoreY - bottomBoreRy),
            size = Size(bottomBoreRx * 2f, bottomBoreRy * 2f),
        )
        drawOval(
            color = palette.durakGroove.copy(alpha = 0.62f),
            topLeft = Offset(cx - bottomBoreRx, bottomBoreY - bottomBoreRy),
            size = Size(bottomBoreRx * 2f, bottomBoreRy * 2f),
            style = drawCache.imameBandThinEdgeStroke,
        )
        drawLine(
            color = palette.beadHighlight.copy(alpha = 0.34f),
            start = Offset(cx - bottomBoreRx * 0.72f, bottomBoreY - bottomBoreRy * 0.78f),
            end = Offset(cx + bottomBoreRx * 0.72f, bottomBoreY - bottomBoreRy * 0.78f),
            strokeWidth = d * 0.007f,
            cap = StrokeCap.Round,
        )

        // 12) Material specular streak, soft crown and glint scaled by
        //     palette.specularStrength (never a crude flat white oval).
        val litSide = lightSign
        val stripe = drawCache.imameStripePath.also {
            it.reset()
            it.moveTo(cx + litSide * bodyHw * 0.44f, top + d * 0.48f)
            it.cubicTo(
                cx + litSide * bodyHw * 0.54f, top + d * 0.66f,
                cx + litSide * bodyHw * 0.60f, top + d * 0.92f,
                cx + litSide * bodyHw * 0.50f, top + d * 1.18f,
            )
        }
        drawPath(
            path = stripe,
            brush = Brush.verticalGradient(
                0.00f to palette.beadSpecular.copy(alpha = 0.08f * specStrength),
                0.24f to palette.beadSpecular.copy(alpha = 0.62f * specStrength),
                0.58f to palette.beadSpecular.copy(alpha = 0.36f * specStrength),
                0.86f to palette.beadSpecular.copy(alpha = 0.14f * specStrength),
                1.00f to Color.Transparent,
                startY = top + d * 0.48f,
                endY = top + d * 1.18f,
            ),
            style = drawCache.imameSpecStripeStroke,
        )
        val crownX = cx + litSide * bodyHw * 0.40f
        val crownY = top + d * 0.72f
        val crownR = d * 0.34f
        drawCircle(
            brush = Brush.radialGradient(
                0.00f to palette.beadSpecular.copy(alpha = 0.58f * specStrength),
                0.38f to palette.beadSpecular.copy(alpha = 0.22f * specStrength),
                0.74f to palette.beadSpecular.copy(alpha = 0.06f * specStrength),
                1.00f to Color.Transparent,
                center = Offset(crownX, crownY),
                radius = crownR,
            ),
            radius = crownR,
            center = Offset(crownX, crownY),
        )
        val glintX = cx + litSide * bodyHw * 0.46f
        val glintY = top + d * 0.56f
        val glintRx = d * 0.030f
        val glintRy = d * 0.074f
        drawOval(
            brush = Brush.radialGradient(
                0.00f to palette.beadSpecular.copy(alpha = 0.88f * specStrength),
                0.48f to palette.beadSpecular.copy(alpha = 0.34f * specStrength),
                1.00f to Color.Transparent,
                center = Offset(glintX, glintY),
                radius = glintRy,
            ),
            topLeft = Offset(glintX - glintRx, glintY - glintRy),
            size = Size(glintRx * 2f, glintRy * 2f),
        )
        val imameRimX = cx + lightSign * bodyHw * 0.80f
        val imameRimY = cy + d * 0.18f
        val imameRimR = d * 0.42f
        drawCircle(
            brush = Brush.radialGradient(
                0.00f to palette.beadRim.copy(alpha = 0.42f * specStrength),
                0.55f to palette.beadRim.copy(alpha = 0.12f * specStrength),
                1.00f to Color.Transparent,
                center = Offset(imameRimX, imameRimY),
                radius = imameRimR,
            ),
            radius = imameRimR,
            center = Offset(imameRimX, imameRimY),
        )

        // 13) Depth darkening near the viewport edges.
        val shade = depthShade.coerceIn(0f, 1f)
        if (shade > 0.004f) {
            drawRect(
                color = Color.Black.copy(alpha = shade),
                topLeft = Offset(clipLeft, clipTop),
                size = clipSize,
            )
        }
    }

    // Thin warm outline to keep the silhouette crisp against the spotlight.
    drawPath(
        path = bodyPath,
        brush = Brush.horizontalGradient(
            *(drawCache.imameOutlineStops),
            startX = cx - bodyHw,
            endX = cx + bodyHw,
        ),
        style = drawCache.imameOutlineStroke,
    )
}

private fun hash01(seed: Int, salt: Int): Float {
    var x = seed * 374761393 + salt * 668265263
    x = (x xor (x ushr 13)) * 1274126177
    x = x xor (x ushr 16)
    return (x and 0x7FFFFFFF).toFloat() / 0x7FFFFFFF.toFloat()
}
