package com.lyldz.tesbik.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class HapticsLevelPreferencesTest {

    @Test
    fun hapticsLevelEnumExposesTheThreeTurkishSegmentsAndDefaultsToStrong() {
        assertEquals(
            listOf(HapticsLevel.OFF, HapticsLevel.LIGHT, HapticsLevel.STRONG),
            HapticsLevel.values().toList()
        )
        assertEquals("Kapalı", HapticsLevel.OFF.displayName)
        assertEquals("Hafif", HapticsLevel.LIGHT.displayName)
        assertEquals("Belirgin", HapticsLevel.STRONG.displayName)
        assertEquals(HapticsLevel.STRONG, DEFAULT_HAPTICS_LEVEL)
        assertEquals(HapticsLevel.STRONG, TesbihStoredState().hapticsLevel)
        assertEquals(HapticsLevel.STRONG, TesbihStoredState().lastNonOffHapticsLevel)
        val uiState = TesbihUiState(
            activeZikir = TesbihPresets.PRESETS.first(),
            zikirs = TesbihPresets.PRESETS
        )
        assertEquals(HapticsLevel.STRONG, uiState.hapticsLevel)
        assertEquals(HapticsLevel.STRONG, uiState.lastNonOffHapticsLevel)
        assertEquals(true, uiState.hapticsEnabled)
    }

    @Test
    fun preferenceNameRoundTripsEveryLevel() {
        for (level in HapticsLevel.values()) {
            assertEquals(level.name, hapticsLevelPreferenceName(level))
            assertEquals(level, parseHapticsLevelPreference(hapticsLevelPreferenceName(level)))
        }
        assertNull(parseHapticsLevelPreference(null))
        assertNull(parseHapticsLevelPreference(""))
        assertNull(parseHapticsLevelPreference("light"))
        assertNull(parseHapticsLevelPreference("UNKNOWN"))
    }

    @Test
    fun validStoredLevelWinsOverLegacyBoolean() {
        assertEquals(
            HapticsLevel.LIGHT,
            resolveStoredHapticsLevel("LIGHT", legacyHapticsEnabled = false)
        )
        assertEquals(
            HapticsLevel.OFF,
            resolveStoredHapticsLevel("OFF", legacyHapticsEnabled = true)
        )
        assertEquals(
            HapticsLevel.STRONG,
            resolveStoredHapticsLevel("STRONG", legacyHapticsEnabled = false)
        )
    }

    @Test
    fun missingLevelMigratesFromLegacyHapticsEnabledBoolean() {
        assertEquals(
            "legacy false must become OFF",
            HapticsLevel.OFF,
            resolveStoredHapticsLevel(storedLevelName = null, legacyHapticsEnabled = false)
        )
        assertEquals(
            "legacy true must become STRONG",
            HapticsLevel.STRONG,
            resolveStoredHapticsLevel(storedLevelName = null, legacyHapticsEnabled = true)
        )
        assertEquals(
            "no legacy key must default to STRONG",
            HapticsLevel.STRONG,
            resolveStoredHapticsLevel(storedLevelName = null, legacyHapticsEnabled = null)
        )
    }

    @Test
    fun corruptOrBlankStoredLevelFallsBackToStrong() {
        val corrupt = listOf("", "   ", "light", "STRONG ", "TURBO", "0", "null")
        for (raw in corrupt) {
            assertEquals(
                "raw='$raw' must fall back to STRONG",
                HapticsLevel.STRONG,
                resolveStoredHapticsLevel(storedLevelName = raw, legacyHapticsEnabled = false)
            )
        }
    }

    @Test
    fun lastNonOffHapticsLevelOnlyAcceptsLightOrStrong() {
        assertEquals(
            HapticsLevel.LIGHT,
            parseLastNonOffHapticsLevelPreference("LIGHT")
        )
        assertEquals(
            HapticsLevel.STRONG,
            parseLastNonOffHapticsLevelPreference("STRONG")
        )
        assertNull("OFF must never be stored as last non-off", parseLastNonOffHapticsLevelPreference("OFF"))
        assertNull(parseLastNonOffHapticsLevelPreference(null))
        assertNull(parseLastNonOffHapticsLevelPreference(""))
        assertNull(parseLastNonOffHapticsLevelPreference("BOGUS"))

        assertEquals(
            HapticsLevel.LIGHT,
            resolveStoredLastNonOffHapticsLevel("LIGHT", currentLevel = HapticsLevel.OFF)
        )
        assertEquals(
            "missing key inherits current enabled level",
            HapticsLevel.LIGHT,
            resolveStoredLastNonOffHapticsLevel(null, currentLevel = HapticsLevel.LIGHT)
        )
        assertEquals(
            "corrupt key inherits current enabled level",
            HapticsLevel.STRONG,
            resolveStoredLastNonOffHapticsLevel("OFF", currentLevel = HapticsLevel.STRONG)
        )
        assertEquals(
            "OFF current plus missing key defaults to STRONG",
            HapticsLevel.STRONG,
            resolveStoredLastNonOffHapticsLevel(null, currentLevel = HapticsLevel.OFF)
        )
    }

    @Test
    fun selectingOffPreservesLastNonOffLevelAndToggleRestoresIt() {
        assertEquals(
            HapticsLevel.LIGHT,
            nextLastNonOffHapticsLevel(HapticsLevel.OFF, previousLastNonOff = HapticsLevel.LIGHT)
        )
        assertEquals(
            "OFF must not replace the preserved last non-off level",
            HapticsLevel.LIGHT,
            nextLastNonOffHapticsLevel(HapticsLevel.LIGHT, previousLastNonOff = HapticsLevel.STRONG)
        )
        assertEquals(
            HapticsLevel.STRONG,
            nextLastNonOffHapticsLevel(HapticsLevel.STRONG, previousLastNonOff = HapticsLevel.LIGHT)
        )
        assertEquals(
            "OFF sanitizer keeps LIGHT",
            HapticsLevel.LIGHT,
            sanitizeLastNonOffHapticsLevel(HapticsLevel.LIGHT)
        )
        assertEquals(
            "OFF sanitizer falls back to STRONG",
            HapticsLevel.STRONG,
            sanitizeLastNonOffHapticsLevel(HapticsLevel.OFF)
        )

        // Main-screen icon toggle: OFF <-> lastNonOffHapticsLevel.
        assertEquals(
            HapticsLevel.LIGHT,
            toggleHapticsLevel(current = HapticsLevel.OFF, lastNonOff = HapticsLevel.LIGHT)
        )
        assertEquals(
            HapticsLevel.OFF,
            toggleHapticsLevel(current = HapticsLevel.STRONG, lastNonOff = HapticsLevel.LIGHT)
        )
        assertEquals(
            HapticsLevel.OFF,
            toggleHapticsLevel(current = HapticsLevel.LIGHT, lastNonOff = HapticsLevel.STRONG)
        )
        assertEquals(
            HapticsLevel.STRONG,
            toggleHapticsLevel(current = HapticsLevel.OFF, lastNonOff = HapticsLevel.STRONG)
        )
        assertNotNull(sanitizeLastNonOffHapticsLevel(HapticsLevel.LIGHT))
    }
}
