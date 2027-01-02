package com.lyldz.tesbik.data

import com.lyldz.tesbik.domain.BeadWearModel
import com.lyldz.tesbik.domain.RoundCheckpoints
import com.lyldz.tesbik.domain.TesbihRoundModel
import com.lyldz.tesbik.domain.WearCounters

enum class BeadMaterial(val displayName: String, val shortName: String) {
    KEHRIBAR("Sıkma Kehribar", "Kehribar"),
    INCI("Doğal İnci", "İnci"),
    OLTU("Oltu Taşı", "Oltu"),
    KUKA("Kuka Ağacı", "Kuka"),
    YESIM("Zümrüt Yeşim", "Yeşim"),
    ATES_KEHRIBAR("Ateş Kehribar", "Ateş"),
    FIRUZE("Firuze", "Firuze"),
    ABANOZ("Abanoz Ağacı", "Abanoz")
}

enum class BeadCut(
    val displayName: String,
    val shortName: String,
    val description: String
) {
    KURE(
        displayName = "Küre (Yuvarlak)",
        shortName = "Küre",
        description = "En klasik ve pürüzsüz kayan kesimdir."
    ),
    ARPA(
        displayName = "Arpa",
        shortName = "Arpa",
        description = "İki ucu hafif sivrilen, geleneksel Osmanlı çizgisini taşıyan formdur."
    ),
    KAPSUL(
        displayName = "Kapsül / Beyzi",
        shortName = "Kapsül",
        description = "Uzunlamasına oval yapıdadır; kuka ve ateş kehribarla sık eşleşir."
    ),
    DAMLA(
        displayName = "Damla",
        shortName = "Damla",
        description = "Su damlası formundadır; özellikle kehribarlarda estetik ve ses karakteri için seçilir."
    )
}

enum class SeriesMode(val target: Int?, val label: String) {
    M33(33, "33"),
    M99(99, "99"),
    M100(100, "100"),
    SERBEST(null, "Serbest"),
    TESBIHAT(99, "Tesbihat"),
    OZEL(null, "Özel")
}

/**
 * Graduated tactile feedback preference. [STRONG] preserves the original bead
 * click + milestone double-tap profile, [LIGHT] uses a softer single pulse,
 * and [OFF] silences haptics (including cancelling pending vibrations).
 */
enum class HapticsLevel(val displayName: String) {
    OFF("Kapalı"),
    LIGHT("Hafif"),
    STRONG("Belirgin");

    val isEnabled: Boolean get() = this != OFF
}

val DEFAULT_HAPTICS_LEVEL = HapticsLevel.STRONG

/** Only LIGHT or STRONG may be persisted as the last non-off level. */
fun sanitizeLastNonOffHapticsLevel(level: HapticsLevel): HapticsLevel =
    if (level == HapticsLevel.OFF) DEFAULT_HAPTICS_LEVEL else level

/**
 * Resolves the main-screen vibration icon tap: OFF restores the last non-off
 * level, while any enabled level switches to OFF.
 */
fun toggleHapticsLevel(current: HapticsLevel, lastNonOff: HapticsLevel): HapticsLevel =
    if (current == HapticsLevel.OFF) {
        sanitizeLastNonOffHapticsLevel(lastNonOff)
    } else {
        HapticsLevel.OFF
    }

/**
 * Keeps the last non-off level intact when OFF is selected and records the
 * newly chosen enabled level otherwise.
 */
fun nextLastNonOffHapticsLevel(
    selected: HapticsLevel,
    previousLastNonOff: HapticsLevel
): HapticsLevel =
    if (selected == HapticsLevel.OFF) {
        sanitizeLastNonOffHapticsLevel(previousLastNonOff)
    } else {
        selected
    }

const val CUSTOM_SERIES_TARGET_MIN = 1
const val CUSTOM_SERIES_TARGET_MAX = 10_000

data class ZikirItem(
    val id: String,
    val name: String,
    val arabic: String,
    val defaultTarget: Int?,
    val isCustom: Boolean = false
)

/** Resolved result of a real series-mode change (mode or target differs). */
data class SeriesModeTransition(val target: Int?)

/**
 * True when [value] is a legal custom series target (1..10000). This range is
 * intentionally independent from the 1..9999 limit of the zikir-add dialog.
 */
fun isValidCustomSeriesTarget(value: Int?): Boolean =
    value != null && value in CUSTOM_SERIES_TARGET_MIN..CUSTOM_SERIES_TARGET_MAX

/** Returns [value] when it is a legal custom target, otherwise null. */
fun sanitizeCustomSeriesTarget(value: Int?): Int? =
    value?.takeIf { isValidCustomSeriesTarget(it) }

/**
 * Parses a raw user-entered custom target. Only digits are accepted; blank,
 * zero, negative, non-numeric and out-of-range values return null.
 */
fun parseCustomSeriesTarget(raw: String?): Int? {
    val trimmed = raw?.trim().orEmpty()
    if (trimmed.isEmpty()) return null
    if (trimmed.any { it !in '0'..'9' }) return null
    val parsed = trimmed.toIntOrNull() ?: return null
    return sanitizeCustomSeriesTarget(parsed)
}

/** Alias kept for readable call sites that validate raw input. */
fun validateCustomSeriesTarget(raw: String?): Int? = parseCustomSeriesTarget(raw)

/**
 * Resolves the physics target for [zikir] under [mode].
 *
 * - TESBIHAT always targets 99 (three 33-bead phases).
 * - OZEL uses the validated [customSeriesTarget] (1..10000), or null when the
 *   stored target is missing/invalid.
 * - The original four modes keep their existing behavior: presets map through
 *   their [SeriesMode], and SERBEST preserves a custom zikir's default target.
 */
fun resolveSeriesModeTarget(
    zikir: ZikirItem,
    mode: SeriesMode,
    customSeriesTarget: Int? = null
): Int? = when (mode) {
    SeriesMode.TESBIHAT -> 99
    SeriesMode.OZEL -> sanitizeCustomSeriesTarget(customSeriesTarget)
    SeriesMode.SERBEST -> if (zikir.isCustom) {
        zikir.defaultTarget?.takeIf { it > 0 }
    } else {
        null
    }
    else -> mode.target
}

/**
 * Maps a zikir's default target to an automatic series mode. Only the original
 * three fixed counts are recognized; any other target (including 313) stays
 * SERBEST. In particular a defaultTarget of 99 maps to M99, never TESBIHAT.
 */
fun seriesModeForTarget(target: Int?): SeriesMode = when (target) {
    33 -> SeriesMode.M33
    99 -> SeriesMode.M99
    100 -> SeriesMode.M100
    else -> SeriesMode.SERBEST
}

/** Human-readable series label; OZEL includes its validated custom target. */
fun seriesModeLabel(mode: SeriesMode, customSeriesTarget: Int? = null): String = when (mode) {
    SeriesMode.OZEL -> sanitizeCustomSeriesTarget(customSeriesTarget)
        ?.let { "Özel ($it)" }
        ?: "Özel"
    else -> mode.label
}

/**
 * Checkpoint state for the active series mode. OZEL, SERBEST and any target
 * outside the original 33/99/100 contract use proportional visual sections
 * (at most five) decoupled from the 33/66/99 physics thresholds; the original
 * M33/M99/M100 modes keep [TesbihRoundModel.checkpoints].
 */
fun checkpointsForSeriesMode(
    seriesMode: SeriesMode,
    target: Int?,
    counter: Int,
    completedRounds: Int
): RoundCheckpoints {
    val usesOriginalContract = target == 33 || target == 99 || target == 100
    return if (
        seriesMode == SeriesMode.OZEL ||
        seriesMode == SeriesMode.SERBEST ||
        !usesOriginalContract
    ) {
        TesbihRoundModel.customCheckpoints(target, counter, completedRounds)
    } else {
        TesbihRoundModel.checkpoints(target, counter, completedRounds)
    }
}

/**
 * Plans a series-mode switch. Returns null when the active mode and the
 * resolved target already match, so tapping the already selected segment never
 * resets the current round. Otherwise returns the resolved target for the new
 * mode (preserving a custom zikir's default target in SERBEST mode).
 */
fun planSeriesModeTransition(
    currentMode: SeriesMode,
    currentTarget: Int?,
    activeZikir: ZikirItem,
    newMode: SeriesMode,
    customSeriesTarget: Int? = null
): SeriesModeTransition? {
    val validCustomTarget = sanitizeCustomSeriesTarget(customSeriesTarget)
    // OZEL cannot be entered until a valid custom target has been stored.
    if (newMode == SeriesMode.OZEL && validCustomTarget == null) return null
    val target = resolveSeriesModeTarget(activeZikir, newMode, validCustomTarget)
    if (newMode == currentMode && target == currentTarget) return null
    return SeriesModeTransition(target = target)
}

/** Resolved result of a real zikir selection change. */
data class ZikirSelectionTransition(
    val mode: SeriesMode,
    val target: Int?
)

/**
 * Plans a zikir selection from the zikir picker. Selection is a no-op (returns
 * null) only when the same active zikir id is re-selected and the mode/target
 * derived from its default target already matches the current mode/target.
 * Selecting a different zikir always transitions and resets the round, even
 * when it resolves to the same mode/target. Re-selecting the same zikir after
 * the user changed series mode/target also transitions to the selected zikir's
 * resolved mode/target, matching [resolveSeriesModeTarget].
 */
fun planZikirSelectionTransition(
    currentZikir: ZikirItem,
    currentMode: SeriesMode,
    currentTarget: Int?,
    newZikir: ZikirItem,
    customSeriesTarget: Int? = null
): ZikirSelectionTransition? {
    val mode = seriesModeForTarget(newZikir.defaultTarget)
    val target = resolveSeriesModeTarget(newZikir, mode, customSeriesTarget)
    if (newZikir.id == currentZikir.id && mode == currentMode && target == currentTarget) {
        return null
    }
    return ZikirSelectionTransition(mode = mode, target = target)
}

/**
 * Pure result of restoring the series state from persistent storage.
 * [repaired] is true when the stored series mode/target/counter combination
 * was inconsistent and must be written back.
 */
data class ResolvedStoredSeriesState(
    val seriesMode: SeriesMode,
    val customSeriesTarget: Int?,
    val target: Int?,
    val counter: Int,
    val completedRounds: Int,
    val repaired: Boolean
)

/**
 * Restores series mode, custom target, resolved target and counters from a
 * stored snapshot.
 *
 * - TESBIHAT always resolves to 99 even when ACTIVE_TARGET conflicts.
 * - OZEL uses CUSTOM_SERIES_TARGET as the source of truth even when
 *   ACTIVE_TARGET conflicts. If no valid custom target is stored, the state is
 *   repaired to M99/99 and incompatible round progress is reset.
 * - The original four modes preserve ACTIVE_TARGET precedence (including the
 *   free target sentinel) and fall back to [resolveSeriesModeTarget].
 */
fun resolveStoredSeriesState(
    stored: TesbihStoredState,
    activeZikir: ZikirItem
): ResolvedStoredSeriesState {
    val validCustom = sanitizeCustomSeriesTarget(stored.customSeriesTarget)
    val storedCounter = stored.counter.coerceAtLeast(0)
    val storedRounds = stored.completedRounds.coerceAtLeast(0)
    val storedActiveTarget = stored.activeTarget?.takeIf { it > 0 }

    return when (stored.seriesMode) {
        SeriesMode.TESBIHAT -> {
            val target = resolveSeriesModeTarget(activeZikir, SeriesMode.TESBIHAT, validCustom)
            val conflict = stored.hasActiveTarget && storedActiveTarget != target
            if (conflict) {
                ResolvedStoredSeriesState(
                    seriesMode = SeriesMode.TESBIHAT,
                    customSeriesTarget = validCustom,
                    target = target,
                    counter = 0,
                    completedRounds = 0,
                    repaired = true
                )
            } else {
                ResolvedStoredSeriesState(
                    seriesMode = SeriesMode.TESBIHAT,
                    customSeriesTarget = validCustom,
                    target = target,
                    counter = TesbihRoundModel.sanitizeCounterForTarget(storedCounter, target),
                    completedRounds = storedRounds,
                    repaired = false
                )
            }
        }

        SeriesMode.OZEL -> {
            if (validCustom == null) {
                ResolvedStoredSeriesState(
                    seriesMode = SeriesMode.M99,
                    customSeriesTarget = null,
                    target = resolveSeriesModeTarget(activeZikir, SeriesMode.M99, null),
                    counter = 0,
                    completedRounds = 0,
                    repaired = true
                )
            } else {
                val conflict = stored.hasActiveTarget && storedActiveTarget != validCustom
                if (conflict) {
                    ResolvedStoredSeriesState(
                        seriesMode = SeriesMode.OZEL,
                        customSeriesTarget = validCustom,
                        target = validCustom,
                        counter = 0,
                        completedRounds = 0,
                        repaired = true
                    )
                } else {
                    ResolvedStoredSeriesState(
                        seriesMode = SeriesMode.OZEL,
                        customSeriesTarget = validCustom,
                        target = validCustom,
                        counter = TesbihRoundModel.sanitizeCounterForTarget(
                            storedCounter,
                            validCustom
                        ),
                        completedRounds = storedRounds,
                        repaired = false
                    )
                }
            }
        }

        else -> {
            val target = if (stored.hasActiveTarget) {
                storedActiveTarget
            } else {
                resolveSeriesModeTarget(activeZikir, stored.seriesMode, validCustom)
            }
            ResolvedStoredSeriesState(
                seriesMode = stored.seriesMode,
                customSeriesTarget = validCustom,
                target = target,
                counter = TesbihRoundModel.sanitizeCounterForTarget(storedCounter, target),
                completedRounds = storedRounds,
                repaired = false
            )
        }
    }
}

data class TesbihUiState(
    val activeZikir: ZikirItem,
    val zikirs: List<ZikirItem>,
    val counter: Int = 0,
    val completedRounds: Int = 0,
    val dailyTotal: Int = 0,
    val seriesMode: SeriesMode = SeriesMode.M99,
    val material: BeadMaterial = BeadMaterial.KEHRIBAR,
    val beadCut: BeadCut = BeadCut.KURE,
    val soundEnabled: Boolean = true,
    val hapticsLevel: HapticsLevel = DEFAULT_HAPTICS_LEVEL,
    val lastNonOffHapticsLevel: HapticsLevel = DEFAULT_HAPTICS_LEVEL,
    val leftHandMode: Boolean = false,
    val showArabic: Boolean = true,
    val tapToAdvanceEnabled: Boolean = true,
    val wearEnabled: Boolean = true,
    val wearAlgorithmVersion: Int = BeadWearModel.WEAR_ALGORITHM_VERSION,
    val wearCounters: WearCounters = WearCounters(),
    val isLoaded: Boolean = false,
    val customSeriesTarget: Int? = null,
    /** Resolved physics/UI target; single source of truth for the active round. */
    val activeTarget: Int? = null,
    val volumeKeyAdvanceEnabled: Boolean = true,
    val keepScreenOnEnabled: Boolean = true,
    val oledBlackEnabled: Boolean = false,
    val resetProtectionEnabled: Boolean = true
) {
    /** Derived convenience flag; the single source of truth is [hapticsLevel]. */
    val hapticsEnabled: Boolean get() = hapticsLevel != HapticsLevel.OFF
}
