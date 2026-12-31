package com.lyldz.tesbik.domain

import kotlin.math.ceil

/**
 * Strand-level display summary of permanent visual wear for one material.
 *
 * [progress] is the average of [BeadWearModel.normalizedWearForBead] across all
 * [TesbihRoundModel.MAX_BEADS] beads, so it uses the exact same per-bead
 * [BeadWearModel.stageForBead] -> [BeadWearModel.normalizedWearForStage]
 * pipeline the canvas uses. It is deliberately NOT linear in the lifetime
 * count: the stages are spaced by [BeadWearModel.STAGE_STEP] (1234) counts,
 * while each stage contributes a growing coefficient, so early counts move the
 * percentage very little and later counts move it faster. Reaching
 * [BeadWearModel.MAX_STAGE] (all beads fully worn) requires 37020 counts,
 * where [progress] is exactly 1.0 and [percent] is 100.
 *
 * [levelLabel] and [percent] are presentation helpers only; they never change
 * the wear rules or thresholds.
 */
data class WearSummary(
    val progress: Float,
    val percent: Int,
    val levelLabel: String,
    val hasWear: Boolean,
) {
    /** Compact percentage tag such as `%42`; use with `tnum` when rendering. */
    val percentLabel: String
        get() = "%$percent"
}

/** Zero-wear summary used for a clean or not-yet-worn material. */
private val FRESH_WEAR_SUMMARY = WearSummary(
    progress = 0f,
    percent = 0,
    levelLabel = "Yeni",
    hasWear = false,
)

/**
 * Pure JVM wear summary for [lifetimeTotal] counts of the material identified
 * by [materialSeed].
 *
 * - `0` or negative counts, and counts below every bead's first-mark threshold,
 *   return progress `0f`, percent `0` and level `"Yeni"` (`hasWear == false`).
 * - Any visible first mark reports at least `%1`; the display percentage
 *   rounds up so `%0` is reserved for "no wear yet" and `%100` is reached only
 *   at full wear (stage 30, guaranteed at 37020 counts).
 * - Saturating lifetimes such as `Long.MAX_VALUE` are safe because all
 *   arithmetic stays inside [BeadWearModel.stageForBead]'s clamped stage math.
 */
fun wearSummary(lifetimeTotal: Long, materialSeed: Long): WearSummary {
    if (lifetimeTotal <= 0L) return FRESH_WEAR_SUMMARY
    var total = 0.0
    for (beadId in 0 until TesbihRoundModel.MAX_BEADS) {
        total += BeadWearModel.normalizedWearForBead(
            lifetimeTotal = lifetimeTotal,
            materialSeed = materialSeed,
            beadId = beadId,
        ).toDouble()
    }
    val progress = (total / TesbihRoundModel.MAX_BEADS.toDouble())
        .toFloat()
        .coerceIn(0f, 1f)
    if (progress <= 0f) return FRESH_WEAR_SUMMARY

    val percent = ceil(progress * 100.0).toInt().coerceIn(1, 100)
    val levelLabel = when {
        progress < 0.25f -> "Hafif"
        progress < 0.50f -> "Orta"
        progress < 1f -> "Belirgin"
        else -> "Tam"
    }
    return WearSummary(
        progress = progress,
        percent = percent,
        levelLabel = levelLabel,
        hasWear = true,
    )
}
