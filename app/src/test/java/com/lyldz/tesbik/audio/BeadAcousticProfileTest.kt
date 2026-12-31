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

    @Test
    fun everyMaterialHasAValidClampedDurakProfileDistinctAcrossAllEight() {
        assertEquals(8, BeadMaterial.values().size)
        val profiles = BeadMaterial.values().map { material ->
            material to DurakAcousticProfiles.profileFor(material)
        }
        for ((material, profile) in profiles) {
            assertTrue(
                "$material durak rate ${profile.playbackRateMultiplier} must stay clamped in 0.5..2.0",
                profile.playbackRateMultiplier in
                    DurakAcousticProfiles.MIN_PLAYBACK_RATE_MULTIPLIER..
                    DurakAcousticProfiles.MAX_PLAYBACK_RATE_MULTIPLIER,
            )
            assertTrue(
                "$material durak volume ${profile.volumeMultiplier} must stay clamped in 0..1",
                profile.volumeMultiplier in
                    DurakAcousticProfiles.MIN_VOLUME_MULTIPLIER..
                    DurakAcousticProfiles.MAX_VOLUME_MULTIPLIER,
            )
        }
        assertEquals(
            "each material must have its own audibly distinct durak rate",
            8,
            profiles.map { it.second.playbackRateMultiplier }.distinct().size,
        )
        assertEquals(
            "durak volume trims should vary across materials",
            8,
            profiles.map { it.second.volumeMultiplier }.distinct().size,
        )
        assertEquals(
            "all eight durak profiles must be unique",
            8,
            profiles.map { it.second }.distinct().size,
        )
        // Material families occupy the intended pitch bands.
        assertTrue(
            "wood/bronze family must sit in deep 0.84..0.92x",
            listOf(BeadMaterial.KUKA, BeadMaterial.ABANOZ).all {
                DurakAcousticProfiles.profileFor(it).playbackRateMultiplier in 0.84f..0.92f
            },
        )
        assertTrue(
            "pearl must ring soft at 0.96..0.99x",
            DurakAcousticProfiles.profileFor(BeadMaterial.INCI).playbackRateMultiplier in 0.96f..0.99f,
        )
        assertTrue(
            "amber/fire-amber must ring glassy at 1.02..1.08x",
            listOf(BeadMaterial.KEHRIBAR, BeadMaterial.ATES_KEHRIBAR).all {
                DurakAcousticProfiles.profileFor(it).playbackRateMultiplier in 1.02f..1.08f
            },
        )
        assertTrue(
            "crisp stone family must ring at 1.06..1.18x",
            listOf(BeadMaterial.OLTU, BeadMaterial.YESIM, BeadMaterial.FIRUZE).all {
                DurakAcousticProfiles.profileFor(it).playbackRateMultiplier in 1.06f..1.18f
            },
        )
        // The five original recorded bead collision profiles remain identity.
        for (material in recordedMaterials) {
            assertEquals(
                "recorded collision profile for $material must stay IDENTITY",
                BeadAcousticProfile.IDENTITY,
                BeadAcousticProfiles.profileFor(material),
            )
        }
    }

    @Test
    fun durakProfileAppliesToSelectionAndClampsSafely() {
        val base = BeadSampleSelector.Selection(
            clipIndex = 2,
            playbackRate = 1.0f,
            volume = 0.8f,
        )
        val trimmedRates = BeadMaterial.values().map { material ->
            val trimmed = DurakAcousticProfiles.applyToSelection(base, material)
            assertEquals("clip index must survive durak trim", 2, trimmed.clipIndex)
            val profile = DurakAcousticProfiles.profileFor(material)
            assertEquals(profile.playbackRateMultiplier, trimmed.playbackRate, 1e-4f)
            assertEquals(0.8f * profile.volumeMultiplier, trimmed.volume, 1e-4f)
            trimmed.playbackRate
        }
        assertEquals("trimmed rates must remain distinct per material", 8, trimmedRates.distinct().size)

        val high = BeadSampleSelector.Selection(
            clipIndex = 1,
            playbackRate = 1.95f,
            volume = 1.5f,
        )
        for (material in BeadMaterial.values()) {
            val clampedHigh = DurakAcousticProfiles.applyToSelection(high, material)
            assertTrue(clampedHigh.playbackRate in 0.5f..2.0f)
            assertTrue(clampedHigh.volume in 0f..1f)
            assertEquals(
                DurakAcousticProfiles.clampPlaybackRate(
                    1.95f * DurakAcousticProfiles.profileFor(material).playbackRateMultiplier
                ),
                clampedHigh.playbackRate,
                1e-4f,
            )
            assertEquals(1.0f, clampedHigh.volume, 1e-4f)
        }
        val low = BeadSampleSelector.Selection(
            clipIndex = 0,
            playbackRate = 0.01f,
            volume = -1f,
        )
        for (material in BeadMaterial.values()) {
            val clampedLow = DurakAcousticProfiles.applyToSelection(low, material)
            assertEquals(0.5f, clampedLow.playbackRate, 1e-4f)
            assertEquals(0.0f, clampedLow.volume, 1e-4f)
        }
        val nonFinite = BeadSampleSelector.Selection(
            clipIndex = 0,
            playbackRate = Float.NaN,
            volume = Float.POSITIVE_INFINITY,
        )
        val safe = DurakAcousticProfiles.applyToSelection(nonFinite, BeadMaterial.ABANOZ)
        assertTrue(safe.playbackRate in 0.5f..2.0f)
        assertTrue(safe.volume in 0f..1f)
    }
}
