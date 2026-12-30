package com.lyldz.tesbik.audio

import android.media.AudioManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SoundPolicyTest {

    @Test
    fun shouldPlaySoundTruthTableCoversEveryEnabledAndRingerCombination() {
        val cases = listOf(
            Triple(true, AudioManager.RINGER_MODE_NORMAL, true),
            Triple(true, AudioManager.RINGER_MODE_VIBRATE, false),
            Triple(true, AudioManager.RINGER_MODE_SILENT, false),
            Triple(false, AudioManager.RINGER_MODE_NORMAL, false),
            Triple(false, AudioManager.RINGER_MODE_VIBRATE, false),
            Triple(false, AudioManager.RINGER_MODE_SILENT, false)
        )
        for ((soundEnabled, ringerMode, expected) in cases) {
            assertEquals(
                "soundEnabled=$soundEnabled ringerMode=$ringerMode",
                expected,
                shouldPlaySound(soundEnabled, ringerMode)
            )
        }
    }

    @Test
    fun audioManagerConstantsMatchExpectedAndroidValues() {
        assertEquals(0, AudioManager.RINGER_MODE_SILENT)
        assertEquals(1, AudioManager.RINGER_MODE_VIBRATE)
        assertEquals(2, AudioManager.RINGER_MODE_NORMAL)
    }

    @Test
    fun silentAndVibrateRingerModesStopActiveStreams() {
        assertTrue(isSilencingRingerMode(AudioManager.RINGER_MODE_SILENT))
        assertTrue(isSilencingRingerMode(AudioManager.RINGER_MODE_VIBRATE))
        assertFalse(isSilencingRingerMode(AudioManager.RINGER_MODE_NORMAL))
    }

    @Test
    fun soundPoolStreamBudgetStaysAtFour() {
        assertEquals(4, TesbihSoundEngine.MAX_STREAMS)
    }
}
