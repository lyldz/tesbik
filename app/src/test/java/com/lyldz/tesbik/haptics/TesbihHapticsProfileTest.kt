package com.lyldz.tesbik.haptics

import com.lyldz.tesbik.audio.BeadSampleSelector
import com.lyldz.tesbik.audio.TesbihSoundEngine
import org.junit.Assert.assertTrue
import org.junit.Test

class TesbihHapticsProfileTest {

    @Test
    fun durakLandedHapticAndSoundProfileStaysLighterThanMilestone() {
        assertTrue(
            "durak landed haptic must be ~40-55% of a normal bead hit",
            TesbihHapticsEngine.DURAK_LANDED_SCALE in 0.40f..0.55f
        )
        assertTrue(
            "durak landed fallback one-shot must stay short",
            TesbihHapticsEngine.DURAK_LANDED_FALLBACK_DURATION_MS in 4L..10L
        )
        assertTrue(
            "durak landed sound must be softer than milestone durak baseline",
            BeadSampleSelector.DURAK_LANDED_MAX_VOLUME < 0.80f
        )
        assertTrue(
            "durak landed sound priority must sit below milestone durak priority",
            TesbihSoundEngine.PRIORITY_DURAK_LANDED < TesbihSoundEngine.PRIORITY_DURAK
        )
    }
}
