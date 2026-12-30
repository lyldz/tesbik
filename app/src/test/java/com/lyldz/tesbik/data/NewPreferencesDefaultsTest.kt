package com.lyldz.tesbik.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NewPreferencesDefaultsTest {

    @Test
    fun newPreferencesExposeExpectedDefaults() {
        val stored = TesbihStoredState()
        assertTrue(stored.volumeKeyAdvanceEnabled)
        assertTrue(stored.keepScreenOnEnabled)
        assertFalse(stored.oledBlackEnabled)
        assertTrue(stored.resetProtectionEnabled)

        val uiState = TesbihUiState(
            activeZikir = TesbihPresets.PRESETS.first(),
            zikirs = TesbihPresets.PRESETS
        )
        assertTrue(uiState.volumeKeyAdvanceEnabled)
        assertTrue(uiState.keepScreenOnEnabled)
        assertFalse(uiState.oledBlackEnabled)
        assertTrue(uiState.resetProtectionEnabled)
    }

    @Test
    fun dataStoreKeysMatchTheIssueContract() {
        assertEquals("volume_key_advance", TesbihPreferences.Keys.VOLUME_KEY_ADVANCE.name)
        assertEquals("keep_screen_on", TesbihPreferences.Keys.KEEP_SCREEN_ON.name)
        assertEquals("oled_black", TesbihPreferences.Keys.OLED_BLACK.name)
        assertEquals("reset_protection", TesbihPreferences.Keys.RESET_PROTECTION.name)
    }

    @Test
    fun missingBooleanPreferenceFallsBackToDefault() {
        assertFalse(resolveStoredBooleanPreference(null, defaultValue = false))
        assertTrue(resolveStoredBooleanPreference(null, defaultValue = true))
    }

    @Test
    fun corruptOrWronglyTypedBooleanFallsBackSafely() {
        val corruptValues = listOf<Any>("true", "false", "", 1, 0, 1L, 9.5f, emptyList<String>())
        for (value in corruptValues) {
            assertFalse(
                "corrupt value '$value' must fall back to false default",
                resolveStoredBooleanPreference(value, defaultValue = false)
            )
            assertTrue(
                "corrupt value '$value' must fall back to true default",
                resolveStoredBooleanPreference(value, defaultValue = true)
            )
        }
    }

    @Test
    fun validStoredBooleanBeatsDefault() {
        assertTrue(resolveStoredBooleanPreference(true, defaultValue = false))
        assertFalse(resolveStoredBooleanPreference(false, defaultValue = true))
    }

    @Test
    fun missingVolumeKeyPreferenceDefaultsOnButSavedFalseIsPreserved() {
        assertTrue(resolveStoredBooleanPreference(null, defaultValue = true))
        assertFalse(
            "explicitly disabled volume-key advance must survive an upgrade",
            resolveStoredBooleanPreference(false, defaultValue = true)
        )
        assertTrue(resolveStoredBooleanPreference(true, defaultValue = true))
    }
}
