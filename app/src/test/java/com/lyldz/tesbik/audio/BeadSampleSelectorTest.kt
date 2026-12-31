package com.lyldz.tesbik.audio

import com.lyldz.tesbik.data.BeadMaterial
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Random

class BeadSampleSelectorTest {

    private val beadClipCount = 8
    private val durakClipCount = 3
    private val draws = 200

    @Test
    fun neverRepeatsTheSameClipConsecutivelyForEveryMaterialAndDurak() {
        for (material in BeadMaterial.values()) {
            val selector = BeadSampleSelector(Random(1_000L + material.ordinal))
            var previous = -1
            repeat(draws) {
                val selection = selector.selectBead(material, 0.5f, beadClipCount)
                assertTrue(
                    "clip index out of range for $material: ${selection.clipIndex}",
                    selection.clipIndex in 0 until beadClipCount
                )
                assertNotEquals(
                    "consecutive duplicate clip for $material",
                    previous,
                    selection.clipIndex
                )
                previous = selection.clipIndex
            }
        }

        val durakSelector = BeadSampleSelector(Random(42L))
        var previousDurak = -1
        repeat(draws) {
            val selection = durakSelector.selectDurak(0.5f, durakClipCount)
            assertTrue(
                "durak clip index out of range: ${selection.clipIndex}",
                selection.clipIndex in 0 until durakClipCount
            )
            assertNotEquals(
                "consecutive duplicate durak clip",
                previousDurak,
                selection.clipIndex
            )
            previousDurak = selection.clipIndex
        }
    }

    @Test
    fun allClipsAreUsedAndRateStaysWithinNaturalDriftRange() {
        for (material in BeadMaterial.values()) {
            val selector = BeadSampleSelector(Random(2_000L + material.ordinal))
            val seen = IntArray(beadClipCount)
            val rates = ArrayList<Float>()
            repeat(draws) {
                val selection = selector.selectBead(material, 0.5f, beadClipCount)
                seen[selection.clipIndex]++
                rates.add(selection.playbackRate)
                assertTrue(
                    "rate out of range for $material: ${selection.playbackRate}",
                    selection.playbackRate in
                        BeadSampleSelector.MIN_PLAYBACK_RATE..BeadSampleSelector.MAX_PLAYBACK_RATE
                )
            }
            seen.forEachIndexed { index, count ->
                assertTrue("clip $index never used for $material", count > 0)
            }
            assertTrue("playback rate never varies", rates.distinct().size > 1)
        }

        val durakSelector = BeadSampleSelector(Random(3L))
        val durakSeen = IntArray(durakClipCount)
        repeat(draws) {
            val selection = durakSelector.selectDurak(0.5f, durakClipCount)
            durakSeen[selection.clipIndex]++
            assertTrue(
                selection.playbackRate in
                    BeadSampleSelector.MIN_PLAYBACK_RATE..BeadSampleSelector.MAX_PLAYBACK_RATE
            )
        }
        durakSeen.forEachIndexed { index, count ->
            assertTrue("durak clip $index never used", count > 0)
        }
    }

    @Test
    fun volumeIsBoundedAndTrendsUpWithImpactSpeed() {
        for (material in BeadMaterial.values()) {
            val selector = BeadSampleSelector(Random(3_000L + material.ordinal))
            val slow = ArrayList<Float>()
            val fast = ArrayList<Float>()
            repeat(draws) {
                slow.add(selector.selectBead(material, 0f, beadClipCount).volume)
                fast.add(selector.selectBead(material, 1f, beadClipCount).volume)
            }
            (slow + fast).forEach { volume ->
                assertTrue(
                    "volume out of bounds for $material: $volume",
                    volume in BeadSampleSelector.MIN_VOLUME..BeadSampleSelector.MAX_VOLUME
                )
            }
            assertTrue(
                "volume should rise with impact for $material",
                fast.average() > slow.average() + 0.20
            )
        }

        val durakSelector = BeadSampleSelector(Random(4L))
        val slowDurak = ArrayList<Float>()
        val fastDurak = ArrayList<Float>()
        repeat(draws) {
            slowDurak.add(durakSelector.selectDurak(0f, durakClipCount).volume)
            fastDurak.add(durakSelector.selectDurak(1f, durakClipCount).volume)
        }
        (slowDurak + fastDurak).forEach { volume ->
            assertTrue(
                "durak volume out of bounds: $volume",
                volume in BeadSampleSelector.MIN_VOLUME..BeadSampleSelector.MAX_VOLUME
            )
        }
        assertTrue(
            "durak volume should rise with impact",
            fastDurak.average() > slowDurak.average() + 0.05
        )
        assertTrue(
            "durak baseline must stay clearly above the quietest bead level",
            slowDurak.minOrNull()!! >= 0.25f
        )
    }

    @Test
    fun durakLandedSelectionIsSofterThanMilestoneDurakAndBounded() {
        val selector = BeadSampleSelector(Random(4_500L))
        val milestone = ArrayList<Float>()
        val landed = ArrayList<Float>()
        repeat(draws) {
            milestone.add(selector.selectDurak(0.5f, durakClipCount).volume)
            landed.add(selector.selectDurakLanded(0.5f, durakClipCount).volume)
        }
        landed.forEach { volume ->
            assertTrue(
                "durak landed volume out of soft bounds: $volume",
                volume in BeadSampleSelector.MIN_VOLUME..BeadSampleSelector.DURAK_LANDED_MAX_VOLUME
            )
        }
        assertTrue(
            "durak landed must be clearly softer than milestone durak",
            landed.average() < milestone.average() * 0.70
        )
        // Same durak deck: landed selection never repeats the previous clip.
        val deckSelector = BeadSampleSelector(Random(7L))
        var previous = deckSelector.selectDurak(0.5f, durakClipCount).clipIndex
        repeat(draws) {
            val selection = deckSelector.selectDurakLanded(0.5f, durakClipCount)
            assertTrue(selection.clipIndex in 0 until durakClipCount)
            assertNotEquals("landed durak must not repeat previous durak clip", previous, selection.clipIndex)
            previous = selection.clipIndex
        }
    }

    @Test
    fun invalidInputsAreClampedSafely() {
        val selector = BeadSampleSelector(Random(5L))
        val nanSelection = selector.selectBead(BeadMaterial.KUKA, Float.NaN, beadClipCount)
        assertTrue(nanSelection.clipIndex in 0 until beadClipCount)
        assertTrue(nanSelection.volume in BeadSampleSelector.MIN_VOLUME..BeadSampleSelector.MAX_VOLUME)
        val clamped = selector.selectBead(BeadMaterial.KUKA, 9f, beadClipCount)
        assertTrue(clamped.volume in BeadSampleSelector.MIN_VOLUME..BeadSampleSelector.MAX_VOLUME)
        val negative = selector.selectBead(BeadMaterial.KUKA, -4f, beadClipCount)
        assertTrue(negative.volume in BeadSampleSelector.MIN_VOLUME..BeadSampleSelector.MAX_VOLUME)
    }

    @Test
    fun selectorDriftAndDeckContractStayIntactWithMaterialDurakTrim() {
        val selector = BeadSampleSelector(Random(9_000L))
        val rawRates = HashSet<Float>()
        var previousClip = selector.selectDurak(0.5f, durakClipCount).clipIndex
        repeat(draws) {
            val rawDurak = selector.selectDurak(0.5f, durakClipCount)
            assertTrue(
                "selector's own durak rate must stay within +/-2% drift",
                rawDurak.playbackRate in
                    BeadSampleSelector.MIN_PLAYBACK_RATE..BeadSampleSelector.MAX_PLAYBACK_RATE,
            )
            assertNotEquals("durak deck must never repeat back-to-back", previousClip, rawDurak.clipIndex)
            previousClip = rawDurak.clipIndex
            rawRates.add(rawDurak.playbackRate)
            for (material in BeadMaterial.values()) {
                val trimmed = DurakAcousticProfiles.applyToSelection(rawDurak, material)
                assertEquals("material trim must keep the selector clip", rawDurak.clipIndex, trimmed.clipIndex)
                assertTrue(trimmed.playbackRate in 0.5f..2.0f)
                assertTrue(trimmed.volume in 0f..1f)
            }
        }
        assertTrue("selector's raw durak drift must still vary", rawRates.size > 1)

        val landedRaw = selector.selectDurakLanded(0.5f, durakClipCount)
        assertTrue(
            "raw landed durak must stay within the soft selector bound",
            landedRaw.volume in BeadSampleSelector.MIN_VOLUME..BeadSampleSelector.DURAK_LANDED_MAX_VOLUME,
        )
        for (material in BeadMaterial.values()) {
            val trimmedLanded = DurakAcousticProfiles.applyToSelection(landedRaw, material)
            assertEquals(landedRaw.clipIndex, trimmedLanded.clipIndex)
            assertTrue(trimmedLanded.playbackRate in 0.5f..2.0f)
            assertTrue(trimmedLanded.volume in 0f..1f)
        }
    }

    @Test
    fun all43RawOggClipsExistAreNotEmptyAndHaveOggHeader() {
        val rawDir = findRawDir()
        assertEquals(
            "Ateş Kehribar must share the kehribar CC0 clips",
            "kehribar",
            BeadSoundCatalog.familyFor(BeadMaterial.ATES_KEHRIBAR).key
        )
        assertEquals(
            "Firuze must use the natural-stone yeşim CC0 clips",
            "yesim",
            BeadSoundCatalog.familyFor(BeadMaterial.FIRUZE).key
        )
        assertEquals(
            "Abanoz must share the kuka wood CC0 clips",
            "kuka",
            BeadSoundCatalog.familyFor(BeadMaterial.ABANOZ).key
        )
        val expected = buildList {
            for (material in BeadMaterial.values()) {
                val key = BeadSoundCatalog.familyFor(material).key
                repeat(beadClipCount) { index -> add("bead_${key}_$index.ogg") }
            }
            repeat(durakClipCount) { index -> add("durak_hit_$index.ogg") }
        }.toSet()
        assertEquals(43, expected.size)
        assertEquals(
            "catalog must describe the exact 43 existing raw clips",
            expected,
            BeadSoundCatalog.rawClipNames().toSet()
        )
        val actual = rawDir.listFiles { file -> file.isFile && file.name.endsWith(".ogg") }
            ?.map { it.name }?.toSet().orEmpty()
        assertEquals("unexpected raw ogg files: $actual", expected, actual)
        for (name in expected) {
            val file = File(rawDir, name)
            assertTrue("missing $name", file.isFile)
            assertTrue("empty $name", file.length() > 0L)
            val header = file.inputStream().use { input ->
                val bytes = ByteArray(4)
                val read = input.read(bytes)
                assertTrue("short header for $name", read == 4)
                String(bytes, Charsets.ISO_8859_1)
            }
            assertEquals("$name does not start with OggS", "OggS", header)
            assertFalse("$name is unexpectedly tiny", file.length() < 512L)
        }
    }

    private fun findRawDir(): File {
        val candidates = listOf(
            File("src/main/res/raw"),
            File("app/src/main/res/raw"),
            File("../app/src/main/res/raw")
        )
        return candidates.firstOrNull { it.isDirectory }
            ?: error("Could not locate res/raw from ${File(".").absolutePath}")
    }
}
