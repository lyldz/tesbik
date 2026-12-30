package com.lyldz.tesbik.data

import com.lyldz.tesbik.domain.BeadWearModel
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

enum class BeadCut(val displayName: String, val shortName: String) {
    KURE("Küre", "Küre"),
    ARPA("Arpa Kesim", "Arpa"),
    KAPSUL("Kapsül (Beyzi) Kesim", "Kapsül")
}

enum class SeriesMode(val target: Int?, val label: String) {
    M33(33, "33"),
    M99(99, "99"),
    M100(100, "100"),
    SERBEST(null, "Serbest")
}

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
 * Resolves the physics target for [zikir] under [mode]. Presets map through
 * their [SeriesMode]; custom zikirs can carry any positive target even though
 * the generic series chips only expose 33/99/100/Serbest.
 */
fun resolveSeriesModeTarget(zikir: ZikirItem, mode: SeriesMode): Int? = when {
    mode != SeriesMode.SERBEST -> mode.target
    zikir.isCustom -> zikir.defaultTarget?.takeIf { it > 0 }
    else -> null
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
    newMode: SeriesMode
): SeriesModeTransition? {
    val target = resolveSeriesModeTarget(activeZikir, newMode)
    if (newMode == currentMode && target == currentTarget) return null
    return SeriesModeTransition(target = target)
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
    val hapticsEnabled: Boolean = true,
    val leftHandMode: Boolean = false,
    val showArabic: Boolean = true,
    val tapToAdvanceEnabled: Boolean = true,
    val wearEnabled: Boolean = true,
    val wearAlgorithmVersion: Int = BeadWearModel.WEAR_ALGORITHM_VERSION,
    val wearCounters: WearCounters = WearCounters(),
    val isLoaded: Boolean = false
)
