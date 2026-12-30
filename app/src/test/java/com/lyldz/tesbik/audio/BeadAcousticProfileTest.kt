package com.lyldz.tesbik.audio

import com.lyldz.tesbik.data.BeadMaterial
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BeadAcousticProfileTest {

    private val recordedMaterials = setOf(
        BeadMaterial.KEHRIBAR,
        BeadMaterial.INCI,
        BeadMaterial.OLTU,
        BeadMaterial.KUKA,
        BeadMaterial.YESIM
    )
    private val fallbackMaterials = setOf(
        BeadMaterial.ATES_KEHRIBAR,
        BeadMaterial.FIRUZE,
        BeadMaterial.ABANOZ
    )
    private val woodMatteMaterials = setOf(
        BeadMaterial.KUKA,
        BeadMaterial.OLTU,
        BeadMaterial.ABANOZ
    )
    private val stoneBrightMaterials = setOf(
        BeadMaterial.KEHRIBAR,
        BeadMaterial.ATES_KEHRIBAR,
        BeadMaterial.INCI,
        BeadMaterial.YESIM,
        BeadMaterial.FIRUZE
    )

    @Test
    fun everyMaterialHasAnAcousticClassAcrossAllEightValues() {
        assertEquals(8, BeadMaterial.values().size)
        assertEquals(recordedMaterials + fallbackMaterials, BeadMaterial.values().toSet())
        for (material in BeadMaterial.values()) {
            val acousticClass = BeadAcousticProfiles.acousticClassFor(material)
            when (material) {
                in woodMatteMaterials -> assertEquals(
                    "wrong acoustic class for $material",
                    BeadAcousticClass.WOOD_MATTE,
                    acousticClass
                )

                in stoneBrightMaterials -> assertEquals(
                    "wrong acoustic class for $material",
                    BeadAcousticClass.STONE_BRIGHT,
                    acousticClass
                )

                else -> throw AssertionError("$material missing from acoustic test sets")
            }
        }
        assertEquals(
            "wood matte must contain exactly Kuka, Oltu, Abanoz",
            woodMatteMaterials,
            BeadMaterial.values().filter {
                BeadAcousticProfiles.acousticClassFor(it) == BeadAcousticClass.WOOD_MATTE
            }.toSet()
        )
        assertEquals(
            "stone bright must contain exactly the other five materials",
            stoneBrightMaterials,
            BeadMaterial.values().filter {
                BeadAcousticProfiles.acousticClassFor(it) == BeadAcousticClass.STONE_BRIGHT
            }.toSet()
        )
    }

    @Test
    fun onlyTheThreeNewFallbackMaterialsReportFallbackClip() {
        for (material in BeadMaterial.values()) {
            if (material in fallbackMaterials) {
                assertTrue("$material must be a #17 fallback clip", BeadAcousticProfiles.isFallbackClip(material))
            } else {
                assertFalse(
                    "real recording $material must not be treated as fallback",
                    BeadAcousticProfiles.isFallbackClip(material)
                )
            }
        }
    }

    @Test
    fun fiveRealRecordingsKeepIdentityMultiplierOfOne() {
        for (material in recordedMaterials) {
            val profile = BeadAcousticProfiles.profileFor(material)
            assertEquals("rate multiplier for $material", 1.0f, profile.playbackRateMultiplier, 0.0001f)
            assertEquals("volume multiplier for $material", 1.0f, profile.volumeMultiplier, 0.0001f)
            val selection = BeadSampleSelector.Selection(
                clipIndex = 3,
                playbackRate = 1.012f,
                volume = 0.713f
            )
            val shaped = BeadAcousticProfiles.applyToSelection(selection, material)
            assertEquals(selection, shaped)
        }
    }

    @Test
    fun fallbackClipsReceiveWoodAndStoneTrims() {
        assertTrue(
            "wood matte rate should sit near 0.95",
            BeadAcousticProfiles.WOOD_MATTE_PLAYBACK_RATE in 0.90f..0.99f
        )
        assertTrue(
            "wood matte volume should sit near 0.94",
            BeadAcousticProfiles.WOOD_MATTE_VOLUME in 0.88f..0.98f
        )
        assertTrue(
            "stone bright rate should sit near 1.03",
            BeadAcousticProfiles.STONE_BRIGHT_PLAYBACK_RATE in 1.01f..1.06f
        )
        assertTrue(
            "stone bright volume should remain near 1.0",
            BeadAcousticProfiles.STONE_BRIGHT_VOLUME in 0.98f..1.02f
        )
        assertEquals(0.95f, BeadAcousticProfiles.WOOD_MATTE_PLAYBACK_RATE, 0.0001f)
        assertEquals(0.94f, BeadAcousticProfiles.WOOD_MATTE_VOLUME, 0.0001f)
        assertEquals(1.03f, BeadAcousticProfiles.STONE_BRIGHT_PLAYBACK_RATE, 0.0001f)
        assertEquals(1.0f, BeadAcousticProfiles.STONE_BRIGHT_VOLUME, 0.0001f)

        val selection = BeadSampleSelector.Selection(
            clipIndex = 2,
            playbackRate = 1.0f,
            volume = 0.8f
        )
        val wood = BeadAcousticProfiles.applyToSelection(selection, BeadMaterial.ABANOZ)
        assertEquals(0.95f, wood.playbackRate, 0.0001f)
        assertEquals(0.752f, wood.volume, 0.0001f)
        assertEquals(2, wood.clipIndex)

        val stone = BeadAcousticProfiles.applyToSelection(selection, BeadMaterial.FIRUZE)
        assertEquals(1.03f, stone.playbackRate, 0.0001f)
        assertEquals(0.8f, stone.volume, 0.0001f)
        assertEquals(2, stone.clipIndex)

        val ates = BeadAcousticProfiles.applyToSelection(selection, BeadMaterial.ATES_KEHRIBAR)
        assertEquals(1.03f, ates.playbackRate, 0.0001f)
        assertEquals(0.8f, ates.volume, 0.0001f)
    }

    @Test
    fun trimmedRateAndVolumeAreClampedToSafeRanges() {
        assertEquals(0.5f, BeadAcousticProfiles.clampPlaybackRate(0.01f), 0.0001f)
        assertEquals(2.0f, BeadAcousticProfiles.clampPlaybackRate(9.0f), 0.0001f)
        assertEquals(1.0f, BeadAcousticProfiles.clampPlaybackRate(Float.NaN), 0.0001f)
        assertEquals(1.0f, BeadAcousticProfiles.clampPlaybackRate(Float.POSITIVE_INFINITY), 0.0001f)
        assertEquals(0.0f, BeadAcousticProfiles.clampVolume(-1f), 0.0001f)
        assertEquals(1.0f, BeadAcousticProfiles.clampVolume(4f), 0.0001f)
        assertEquals(1.0f, BeadAcousticProfiles.clampVolume(Float.NaN), 0.0001f)

        val highRate = BeadSampleSelector.Selection(
            clipIndex = 0,
            playbackRate = 1.99f,
            volume = 2.0f
        )
        val clampedHigh = BeadAcousticProfiles.applyToSelection(highRate, BeadMaterial.FIRUZE)
        assertTrue(
            "clamped playback rate must stay within 0.5..2.0",
            clampedHigh.playbackRate in 0.5f..2.0f
        )
        assertEquals(2.0f, clampedHigh.playbackRate, 0.0001f)
        assertEquals(1.0f, clampedHigh.volume, 0.0001f)

        val lowRate = BeadSampleSelector.Selection(
            clipIndex = 0,
            playbackRate = 0.01f,
            volume = -2f
        )
        val clampedLow = BeadAcousticProfiles.applyToSelection(lowRate, BeadMaterial.ABANOZ)
        assertEquals(0.5f, clampedLow.playbackRate, 0.0001f)
        assertEquals(0.0f, clampedLow.volume, 0.0001f)
    }
}
