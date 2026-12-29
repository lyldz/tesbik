package com.lyldz.tesbik.domain

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/**
 * Material-agnostic visual wear motifs. The motif controls mark geometry and
 * orientation so the five materials stay distinguishable even in grayscale:
 * fine scratch haze, nacre flakes, angular stone chips, longitudinal wood
 * splits or straight jade needles.
 */
enum class WearMotif {
    AMBER_SCRATCH_HAZE,
    NACRE_FLAKE,
    STONE_CHIP,
    WOOD_GRAIN_SPLIT,
    JADE_NEEDLE
}

/** Relative weights of wear mark families for one material. */
data class WearMarkWeights(
    val scratch: Float,
    val chip: Float,
    val flake: Float,
    val peel: Float,
    val crack: Float,
    val stain: Float
) {
    val total: Float
        get() = scratch + chip + flake + peel + crack + stain
}

enum class WearMarkKind { SCRATCH, CHIP, FLAKE, PEEL, CRACK, STAIN }

/**
 * One deterministic wear mark in bead-local, radius-normalized coordinates
 * (the bead circle is the unit circle, radius 1). Stroke marks use
 * (x, y) -> quadratic control (controlX, controlY) -> (endX, endY). Patch
 * marks (chip/flake/peel/stain) use (x, y) as their centre, [radius],
 * [rotation], [elongation] and [shapeSeed].
 */
data class WearMark(
    val stage: Int,
    val kind: WearMarkKind,
    val x: Float,
    val y: Float,
    val endX: Float,
    val endY: Float,
    val controlX: Float,
    val controlY: Float,
    val radius: Float,
    val rotation: Float,
    val elongation: Float,
    val opacity: Float,
    val exposure: Float,
    val shapeSeed: Float
)

/**
 * Pure Kotlin visual wear model for the tesbih beads.
 *
 * Wear progresses one stage every [STAGE_STEP] accepted lifetime counts up to
 * [MAX_STAGE] stages. Each stage adds one deterministic mark per bead; earlier
 * marks are generated from their own stage seed, so adding a new stage appends
 * to the pattern and never moves or reshapes an existing mark.
 */
object BeadWearModel {
    const val STAGE_STEP = 333
    const val MAX_STAGE = 30
    const val MAX_COEFFICIENT_SUM = 58.5
    const val WEAR_ALGORITHM_VERSION = 1

    const val MIN_DURABILITY = 0.7f
    const val MAX_DURABILITY = 1.3f
    private const val MIN_VISIBLE_STAGE_RATIO = 0.35f

    private const val TWO_PI = (PI * 2.0).toFloat()
    private const val HALF_PI = (PI * 0.5).toFloat()

    // SplitMix64 constants.
    private const val GAMMA = -7046029254386353131L // 0x9E3779B97F4A7C15
    private const val MIX_1 = -4658895280553007687L // 0xBF58476D1CE4E5B9
    private const val MIX_2 = -7723592293110705685L // 0x94D049BB133111EB
    private const val SEED_SALT = -3917507543627184683L // 0xC9B0F2A5B1D3E4F5

    /** Stage index for a lifetime count, clamped to [0, MAX_STAGE]. */
    fun stageFor(lifetimeTotal: Long): Int {
        if (lifetimeTotal <= 0L) return 0
        val stage = lifetimeTotal / STAGE_STEP
        return if (stage >= MAX_STAGE) MAX_STAGE else stage.toInt()
    }

    /** Marginal coefficient added by stage [k] (0 for k <= 0). */
    fun stageCoefficient(k: Int): Double =
        if (k <= 0) 0.0 else 0.5 + 0.1 * (k - 1)

    /** Sum of [stageCoefficient] for stages 1..[stage], capped at 58.5. */
    fun cumulativeCoefficient(stage: Int): Double = when {
        stage <= 0 -> 0.0
        stage >= MAX_STAGE -> MAX_COEFFICIENT_SUM
        else -> stage * (0.4 + 0.05 * (stage + 1))
    }

    /** Normalized 0..1 wear for a stage, independent of material or bead. */
    fun normalizedWearForStage(stage: Int): Float =
        (cumulativeCoefficient(stage) / MAX_COEFFICIENT_SUM)
            .toFloat()
            .coerceIn(0f, 1f)

    /** Normalized 0..1 wear for a lifetime count. */
    fun normalizedWear(lifetimeTotal: Long): Float =
        normalizedWearForStage(stageFor(lifetimeTotal))

    /**
     * Per-bead durability in [0.7, 1.3], deterministic from the material seed
     * and bead id only. It intentionally has no stage input so a bead keeps its
     * identity across every stage and across 33/99/100 mode switches.
     */
    fun beadDurability(materialSeed: Long, beadId: Int): Float {
        val mixed = mix64(
            materialSeed +
                beadId.toLong() * GAMMA +
                SEED_SALT
        )
        val unit = ((mixed ushr 11).toDouble() / 9007199254740992.0)
            .coerceIn(0.0, 1.0)
        return (MIN_DURABILITY + (MAX_DURABILITY - MIN_DURABILITY) * unit)
            .toFloat()
            .coerceIn(MIN_DURABILITY, MAX_DURABILITY)
    }

    /**
     * Effective wear intensity: `normalized ^ durability`. At stage 30 the
     * normalized wear is 1.0, so every bead reaches exactly 1.0 regardless of
     * durability; at intermediate stages durable beads lag behind.
     */
    fun effectiveWear(normalizedWear: Float, durability: Float): Float {
        val base = normalizedWear.coerceIn(0f, 1f)
        if (base <= 0f) return 0f
        if (base >= 1f) return 1f
        val exponent = durability.coerceIn(MIN_DURABILITY, MAX_DURABILITY)
        return base.toDouble().pow(exponent.toDouble()).toFloat().coerceIn(0f, 1f)
    }

    fun effectiveWearFor(
        lifetimeTotal: Long,
        materialSeed: Long,
        beadId: Int
    ): Float = effectiveWear(
        normalizedWear(lifetimeTotal),
        beadDurability(materialSeed, beadId)
    )

    /**
     * Number of stage marks a bead with [effectiveWear] should show by
     * [globalStage], given the stage's [normalizedWear]. Every bead gets at
     * least one mark as soon as stage 1 is reached, durable beads reveal fewer
     * marks at intermediate stages, and all beads converge on MAX_STAGE marks
     * at stage 30.
     */
    fun visibleWearStage(
        effectiveWear: Float,
        normalizedWear: Float,
        globalStage: Int
    ): Int {
        val cap = globalStage.coerceIn(0, MAX_STAGE)
        if (cap == 0 || effectiveWear <= 0f) return 0
        val base = normalizedWear.coerceIn(0f, 1f)
        if (base <= 0f) return 0
        val ratio = (effectiveWear / base).coerceIn(MIN_VISIBLE_STAGE_RATIO, 1f)
        val scaled = (cap * ratio).toInt()
        return scaled.coerceIn(1, cap)
    }

    /** Deterministic SplitMix64 seed for one stage mark. */
    fun stageMarkSeed(
        algorithmVersion: Int,
        materialId: Int,
        materialSeed: Long,
        beadId: Int,
        stageIndex: Int
    ): Long {
        var h = mix64(SEED_SALT xor algorithmVersion.toLong())
        h = mix64(h xor materialId.toLong())
        h = mix64(h xor materialSeed)
        h = mix64(h xor beadId.toLong())
        h = mix64(h xor stageIndex.toLong())
        return h
    }

    /** Deterministic mark geometry for one stage. */
    fun markForStage(
        materialId: Int,
        materialSeed: Long,
        beadId: Int,
        stageIndex: Int,
        motif: WearMotif,
        weights: WearMarkWeights,
        algorithmVersion: Int = WEAR_ALGORITHM_VERSION
    ): WearMark {
        val stage = stageIndex.coerceIn(1, MAX_STAGE)
        val rng = SplitMix64(
            stageMarkSeed(algorithmVersion, materialId, materialSeed, beadId, stage)
        )
        val kind = chooseKind(rng, weights)

        // Placement is finger-contact biased: 45% front/top face, 35% rim,
        // 20% back/deep. Chips always sit on the rim because they are edge
        // damage. Exposure captures this bias for rendering/opacity.
        val zone = rng.nextUnit()
        var x: Float
        var y: Float
        var exposure: Float
        if (kind == WearMarkKind.CHIP) {
            val angle = rng.nextUnit() * TWO_PI
            val radial = 0.70f + 0.26f * rng.nextUnit()
            x = cos(angle) * radial
            y = sin(angle) * radial
            exposure = rimExposure(y)
        } else if (zone < 0.45f) {
            x = (rng.nextUnit() * 2f - 1f) * 0.60f
            y = -0.62f + rng.nextUnit() * 1.02f
            val len = kotlin.math.sqrt(x * x + y * y)
            if (len > 0.78f) {
                x *= 0.78f / len
                y *= 0.78f / len
            }
            exposure = (0.78f + 0.22f * frontness(y)).coerceIn(0f, 1f)
        } else if (zone < 0.80f) {
            val angle = rng.nextUnit() * TWO_PI
            val radial = 0.68f + 0.29f * rng.nextUnit()
            x = cos(angle) * radial
            y = sin(angle) * radial
            exposure = rimExposure(y)
        } else {
            x = (rng.nextUnit() * 2f - 1f) * 0.68f
            y = 0.08f + rng.nextUnit() * 0.64f
            val len = kotlin.math.sqrt(x * x + y * y)
            if (len > 0.80f) {
                x *= 0.80f / len
                y *= 0.80f / len
            }
            exposure = 0.28f + 0.22f * rng.nextUnit()
        }

        val shapeSeed = rng.nextUnit()
        val opacity = 0.55f + 0.40f * rng.nextUnit()

        return when (kind) {
            WearMarkKind.SCRATCH, WearMarkKind.CRACK -> {
                val stroke = strokeGeometry(
                    rng = rng,
                    motif = motif,
                    kind = kind,
                    centerX = x,
                    centerY = y
                )
                WearMark(
                    stage = stage,
                    kind = kind,
                    x = stroke.startX,
                    y = stroke.startY,
                    endX = stroke.endX,
                    endY = stroke.endY,
                    controlX = stroke.controlX,
                    controlY = stroke.controlY,
                    radius = 0f,
                    rotation = stroke.angle,
                    elongation = 1f,
                    opacity = opacity,
                    exposure = exposure.coerceIn(0f, 1f),
                    shapeSeed = shapeSeed
                )
            }

            WearMarkKind.CHIP, WearMarkKind.FLAKE, WearMarkKind.PEEL, WearMarkKind.STAIN -> {
                val patch = patchGeometry(rng = rng, motif = motif, kind = kind)
                WearMark(
                    stage = stage,
                    kind = kind,
                    x = x,
                    y = y,
                    endX = x,
                    endY = y,
                    controlX = x,
                    controlY = y,
                    radius = patch.radius,
                    rotation = patch.rotation,
                    elongation = patch.elongation,
                    opacity = opacity,
                    exposure = exposure.coerceIn(0f, 1f),
                    shapeSeed = shapeSeed
                )
            }
        }
    }

    /**
     * Append-only list of marks for stages 1..[upToStage]. The prefix for any
     * earlier stage is identical to calling this with that earlier stage.
     */
    fun marksUpToStage(
        materialId: Int,
        materialSeed: Long,
        beadId: Int,
        upToStage: Int,
        motif: WearMotif,
        weights: WearMarkWeights,
        algorithmVersion: Int = WEAR_ALGORITHM_VERSION
    ): List<WearMark> {
        val maxStage = upToStage.coerceIn(0, MAX_STAGE)
        if (maxStage <= 0) return emptyList()
        val result = ArrayList<WearMark>(maxStage)
        for (stage in 1..maxStage) {
            result.add(
                markForStage(
                    materialId = materialId,
                    materialSeed = materialSeed,
                    beadId = beadId,
                    stageIndex = stage,
                    motif = motif,
                    weights = weights,
                    algorithmVersion = algorithmVersion
                )
            )
        }
        return result
    }

    private fun chooseKind(rng: SplitMix64, weights: WearMarkWeights): WearMarkKind {
        val total = weights.total
        if (!(total > 0f)) return WearMarkKind.SCRATCH
        var roll = rng.nextUnit() * total
        if (roll < weights.scratch) return WearMarkKind.SCRATCH
        roll -= weights.scratch
        if (roll < weights.chip) return WearMarkKind.CHIP
        roll -= weights.chip
        if (roll < weights.flake) return WearMarkKind.FLAKE
        roll -= weights.flake
        if (roll < weights.peel) return WearMarkKind.PEEL
        roll -= weights.peel
        if (roll < weights.crack) return WearMarkKind.CRACK
        return WearMarkKind.STAIN
    }

    private fun frontness(y: Float): Float = ((1f - y) * 0.5f).coerceIn(0f, 1f)

    private fun rimExposure(y: Float): Float = (0.62f + 0.38f * frontness(y)).coerceIn(0f, 1f)

    private class StrokeGeometry(
        val startX: Float,
        val startY: Float,
        val endX: Float,
        val endY: Float,
        val controlX: Float,
        val controlY: Float,
        val angle: Float
    )

    private fun strokeGeometry(
        rng: SplitMix64,
        motif: WearMotif,
        kind: WearMarkKind,
        centerX: Float,
        centerY: Float
    ): StrokeGeometry {
        val jitter = rng.nextUnit() - 0.5f
        val lengthRoll = rng.nextUnit()
        val bendRoll = rng.nextUnit() - 0.5f

        val angle = when (motif) {
            WearMotif.WOOD_GRAIN_SPLIT -> HALF_PI + jitter * 0.30f
            WearMotif.JADE_NEEDLE -> when {
                kind == WearMarkKind.CRACK -> 0.35f + jitter * 0.40f
                else -> rng.nextUnit() * PI.toFloat()
            }
            WearMotif.AMBER_SCRATCH_HAZE -> when {
                kind == WearMarkKind.CRACK -> 0.15f + jitter * 0.55f
                else -> (rng.nextUnit() * PI.toFloat())
            }
            WearMotif.NACRE_FLAKE -> 0.10f + jitter * 0.60f
            WearMotif.STONE_CHIP -> 0.25f + jitter * 0.65f
        }

        val length = when (kind) {
            WearMarkKind.CRACK -> when (motif) {
                WearMotif.WOOD_GRAIN_SPLIT -> 0.58f + 0.36f * lengthRoll
                WearMotif.AMBER_SCRATCH_HAZE -> 0.28f + 0.24f * lengthRoll
                WearMotif.JADE_NEEDLE -> 0.24f + 0.16f * lengthRoll
                WearMotif.STONE_CHIP -> 0.20f + 0.16f * lengthRoll
                WearMotif.NACRE_FLAKE -> 0.18f + 0.14f * lengthRoll
            }

            else -> when (motif) {
                WearMotif.WOOD_GRAIN_SPLIT -> 0.34f + 0.26f * lengthRoll
                WearMotif.JADE_NEEDLE -> 0.16f + 0.15f * lengthRoll
                WearMotif.AMBER_SCRATCH_HAZE -> 0.34f + 0.26f * lengthRoll
                WearMotif.NACRE_FLAKE -> 0.15f + 0.13f * lengthRoll
                WearMotif.STONE_CHIP -> 0.18f + 0.14f * lengthRoll
            }
        }

        val bend = when (motif) {
            WearMotif.WOOD_GRAIN_SPLIT -> 0.06f + 0.08f * kotlin.math.abs(bendRoll)
            WearMotif.JADE_NEEDLE -> if (kind == WearMarkKind.CRACK) 0.04f else 0.015f
            WearMotif.AMBER_SCRATCH_HAZE -> 0.14f + 0.22f * kotlin.math.abs(bendRoll)
            WearMotif.NACRE_FLAKE -> 0.05f + 0.08f * kotlin.math.abs(bendRoll)
            WearMotif.STONE_CHIP -> 0.04f + 0.10f * kotlin.math.abs(bendRoll)
        } * length * (if (bendRoll >= 0f) 1f else -1f)

        val dx = cos(angle) * length * 0.5f
        val dy = sin(angle) * length * 0.5f
        val nx = -sin(angle) * bend
        val ny = cos(angle) * bend
        return StrokeGeometry(
            startX = centerX - dx,
            startY = centerY - dy,
            endX = centerX + dx,
            endY = centerY + dy,
            controlX = centerX + nx,
            controlY = centerY + ny,
            angle = angle
        )
    }

    private class PatchGeometry(
        val radius: Float,
        val rotation: Float,
        val elongation: Float
    )

    private fun patchGeometry(
        rng: SplitMix64,
        motif: WearMotif,
        kind: WearMarkKind
    ): PatchGeometry {
        val sizeRoll = rng.nextUnit()
        val aspectRoll = rng.nextUnit()
        val rotation = when (motif) {
            WearMotif.WOOD_GRAIN_SPLIT -> HALF_PI + (rng.nextUnit() - 0.5f) * 0.28f
            else -> rng.nextUnit() * TWO_PI
        }
        return when (kind) {
            WearMarkKind.CHIP -> PatchGeometry(
                radius = 0.055f + 0.060f * sizeRoll,
                rotation = rotation,
                elongation = 0.70f + 0.55f * aspectRoll
            )

            WearMarkKind.FLAKE -> PatchGeometry(
                radius = 0.095f + 0.115f * sizeRoll,
                rotation = rotation,
                elongation = 0.65f + 0.95f * aspectRoll
            )

            WearMarkKind.PEEL -> PatchGeometry(
                radius = 0.11f + 0.13f * sizeRoll,
                rotation = rotation,
                elongation = if (motif == WearMotif.WOOD_GRAIN_SPLIT) {
                    1.7f + 1.0f * aspectRoll
                } else {
                    1.1f + 0.7f * aspectRoll
                }
            )

            else -> PatchGeometry(
                radius = 0.065f + 0.095f * sizeRoll,
                rotation = rotation,
                elongation = 1.0f + 0.75f * aspectRoll
            )
        }
    }

    private fun mix64(value: Long): Long {
        var z = value
        z = (z xor (z ushr 30)) * MIX_1
        z = (z xor (z ushr 27)) * MIX_2
        return z xor (z ushr 31)
    }
}

/** Deterministic SplitMix64 generator used only by the wear model. */
class SplitMix64(seed: Long) {
    private var state: Long = seed

    fun nextLong(): Long {
        state += GAMMA
        var z = state
        z = (z xor (z ushr 30)) * MIX_1
        z = (z xor (z ushr 27)) * MIX_2
        return z xor (z ushr 31)
    }

    /** Uniform float in [0, 1). */
    fun nextUnit(): Float = ((nextLong() ushr 40).toFloat()) / 16777216f

    private companion object {
        const val GAMMA = -7046029254386353131L
        const val MIX_1 = -4658895280553007687L
        const val MIX_2 = -7723592293110705685L
    }
}
