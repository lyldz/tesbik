package com.lyldz.tesbik.data

import org.junit.Assert.assertEquals
import org.junit.Test

class BeadCutPreferencesTest {

    @Test
    fun defaultBeadCutIsKureForUiAndStoredState() {
        assertEquals(4, BeadCut.values().size)
        assertEquals(BeadCut.KURE, BeadCut.values().first())
        assertEquals("Küre (Yuvarlak)", BeadCut.KURE.displayName)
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
        assertEquals("DAMLA", beadCutPreferenceName(BeadCut.DAMLA))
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
        assertEquals("Küre (Yuvarlak)", BeadCut.KURE.displayName)
        assertEquals("Arpa", BeadCut.ARPA.displayName)
        assertEquals("Kapsül / Beyzi", BeadCut.KAPSUL.displayName)
        assertEquals("Damla", BeadCut.DAMLA.displayName)
        for (cut in BeadCut.values()) {
            assert(cut.description.isNotBlank())
        }
    }
}
