package com.lyldz.tesbik.domain

import com.lyldz.tesbik.data.SeriesMode
import com.lyldz.tesbik.data.TesbihPresets
import com.lyldz.tesbik.data.ZikirItem
import com.lyldz.tesbik.physics.PhysicsEventKind

/** Derived state of one of the three 33-bead phases of the Tesbihat mode. */
data class TesbihatPhase(
    val phaseIndex: Int,
    val localCount: Int,
    val phaseLabel: String,
    val statusLabel: String,
    val zikir: ZikirItem
)

/**
 * Pure derivation of the Namaz Tesbihatı (33-33-33) phases from the raw
 * counter. No separate persistence is needed: restoring the counter always
 * restores the correct phase, and undo/imame transitions follow automatically.
 */
object TesbihatPhases {

    const val PHASE_COUNT = 3
    const val BEADS_PER_PHASE = 33
    const val TOTAL_BEADS = 99
    const val ZIKIR_ID_SUPHANALLAH = "subhanallah"
    const val ZIKIR_ID_ELHAMDULILLAH = "elhamdulillah"
    const val ZIKIR_ID_ALLAHUEKBER = "allahuekber"

    private val phaseZikirIds = listOf(
        ZIKIR_ID_SUPHANALLAH,
        ZIKIR_ID_ELHAMDULILLAH,
        ZIKIR_ID_ALLAHUEKBER
    )

    private fun clampedCounter(counter: Int): Int =
        counter.coerceIn(0, TOTAL_BEADS)

    fun phaseIndex(counter: Int): Int =
        (clampedCounter(counter) / BEADS_PER_PHASE).coerceIn(0, PHASE_COUNT - 1)

    fun phaseLabel(counter: Int): String = "${phaseIndex(counter) + 1}/$PHASE_COUNT"

    fun phaseLocalCount(counter: Int): Int {
        val c = clampedCounter(counter)
        val index = (c / BEADS_PER_PHASE).coerceIn(0, PHASE_COUNT - 1)
        return c - index * BEADS_PER_PHASE
    }

    fun statusLabel(counter: Int): String {
        val index = phaseIndex(counter)
        return "${index + 1}/$PHASE_COUNT • ${phaseLocalCount(counter)}/$BEADS_PER_PHASE"
    }

    /** Pulls the zikir record from [TesbihPresets.PRESETS] by its stable id. */
    fun zikirForPhase(phaseIndex: Int): ZikirItem {
        val safeIndex = phaseIndex.coerceIn(0, PHASE_COUNT - 1)
        val id = phaseZikirIds[safeIndex]
        return TesbihPresets.PRESETS.firstOrNull { it.id == id }
            ?: TesbihPresets.PRESETS.first()
    }

    fun zikirForCounter(counter: Int): ZikirItem = zikirForPhase(phaseIndex(counter))

    fun phaseForCounter(counter: Int): TesbihatPhase {
        val index = phaseIndex(counter)
        return TesbihatPhase(
            phaseIndex = index,
            localCount = phaseLocalCount(counter),
            phaseLabel = phaseLabel(counter),
            statusLabel = statusLabel(counter),
            zikir = zikirForPhase(index)
        )
    }

    /** Forward phase boundaries only: 32->33 and 65->66. */
    fun isForwardPhaseTransition(previousCounter: Int, newCounter: Int): Boolean =
        (previousCounter == 32 && newCounter == 33) ||
            (previousCounter == 65 && newCounter == 66)

    /**
     * Phase transition feedback fires only for a real forward counting step in
     * TESBIHAT mode. Opening, undo, mode switches, imame passes (delta 0 / 99
     * -> 0) and already-passed 33/66 landings never trigger it.
     */
    fun shouldTriggerPhaseTransition(
        seriesMode: SeriesMode,
        kind: PhysicsEventKind,
        delta: Int,
        previousCounter: Int,
        newCounter: Int
    ): Boolean = seriesMode == SeriesMode.TESBIHAT &&
        kind == PhysicsEventKind.COUNT_CHANGED &&
        delta > 0 &&
        isForwardPhaseTransition(previousCounter, newCounter)
}
