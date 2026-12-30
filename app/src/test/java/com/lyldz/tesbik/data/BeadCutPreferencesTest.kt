package com.lyldz.tesbik.data

import org.junit.Assert.assertEquals
import org.junit.Test

class BeadCutPreferencesTest {

    @Test
    fun defaultBeadCutIsKureForUiAndStoredState() {
        assertEquals(BeadCut.KURE, BeadCut.values().first())
        assertEquals("Küre", BeadCut.KURE.displayName)
        val uiState = TesbihUiState(
            activeZikir = TesbihPresets.PRESETS.first(),
            zikirs = TesbihPresets.PRESETS,
        )
        assertEquals(BeadCut.KURE, uiState.beadCut)
        assertEquals(BeadCut.KURE, TesbihStoredState().beadCut)
    }

    @Test
    fun preferenceNameRoundTripsEveryCut() {
        assertEquals("KURE", beadCutPreferenceName(BeadCut.KURE))
        assertEquals("ARPA", beadCutPreferenceName(BeadCut.ARPA))
        assertEquals("KAPSUL", beadCutPreferenceName(BeadCut.KAPSUL))
        for (cut in BeadCut.values()) {
            assertEquals(cut, parseBeadCutPreference(beadCutPreferenceName(cut)))
        }
    }

    @Test
    fun unknownBlankAndCorruptValuesFallBackToKure() {
        val corrupt = listOf(
            null,
            "",
            "   ",
            "kure",
            "Kure",
            "ARPA_KESIM",
            "KAPSUL ",
            "UNKNOWN",
            "0",
            "KURE_PLUS",
        )
        for (raw in corrupt) {
            assertEquals("raw='$raw' must fall back to KURE", BeadCut.KURE, parseBeadCutPreference(raw))
        }
    }

    @Test
    fun labelsMatchTurkishCutNames() {
        assertEquals("Küre", BeadCut.KURE.displayName)
        assertEquals("Arpa Kesim", BeadCut.ARPA.displayName)
        assertEquals("Kapsül (Beyzi) Kesim", BeadCut.KAPSUL.displayName)
    }
}
