package com.lyldz.tesbik.data

import com.lyldz.tesbik.domain.BeadWearModel
import com.lyldz.tesbik.domain.WearCounters

enum class BeadMaterial(val displayName: String, val shortName: String) {
    KEHRIBAR("Sıkma Kehribar", "Kehribar"),
    INCI("Doğal İnci", "İnci"),
    OLTU("Oltu Taşı", "Oltu"),
    KUKA("Kuka Ağacı", "Kuka"),
    YESIM("Zümrüt Yeşim", "Yeşim")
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

data class TesbihUiState(
    val activeZikir: ZikirItem,
    val zikirs: List<ZikirItem>,
    val counter: Int = 0,
    val completedRounds: Int = 0,
    val dailyTotal: Int = 0,
    val seriesMode: SeriesMode = SeriesMode.M99,
    val material: BeadMaterial = BeadMaterial.KEHRIBAR,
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
