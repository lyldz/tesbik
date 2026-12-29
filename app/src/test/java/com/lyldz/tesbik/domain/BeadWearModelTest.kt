package com.lyldz.tesbik.domain

import com.lyldz.tesbik.data.BeadMaterial
import com.lyldz.tesbik.ui.theme.wearProfileFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sqrt

class BeadWearModelTest {

    @Test
    fun stageAndWearBoundariesMatchSpec() {
        for (total in 0L..332L) {
            assertEquals("lifetime $total must stay clean", 0, BeadWearModel.stageFor(total))
            assertEquals(0f, BeadWearModel.normalizedWear(total), 0f)
        }
        assertEquals(0, BeadWearModel.stageFor(-1L))
        assertEquals(0f, BeadWearModel.normalizedWear(-1L), 0f)

        assertEquals(1, BeadWearModel.stageFor(333L))
        assertEquals(0.5, BeadWearModel.stageCoefficient(1), 1e-9)
        assertEquals(0.5, BeadWearModel.cumulativeCoefficient(1), 1e-9)
        assertEquals(0.5 / 58.5, BeadWearModel.normalizedWear(333L).toDouble(), 1e-6)
        assertEquals(0.5f / 58.5f, BeadWearModel.normalizedWear(353L), 1e-6f)

        assertEquals(1, BeadWearModel.stageFor(665L))
        assertEquals(2, BeadWearModel.stageFor(666L))
        assertEquals(0.6, BeadWearModel.stageCoefficient(2), 1e-9)
        assertEquals(1.1, BeadWearModel.cumulativeCoefficient(2), 1e-9)
        assertEquals(1.1 / 58.5, BeadWearModel.normalizedWear(666L).toDouble(), 1e-6)

        assertEquals(2, BeadWearModel.stageFor(998L))
        assertEquals(3, BeadWearModel.stageFor(999L))
        assertEquals(29, BeadWearModel.stageFor(9989L))
        assertEquals(30, BeadWearModel.stageFor(9990L))
        assertEquals(58.5, BeadWearModel.cumulativeCoefficient(30), 1e-9)
        assertEquals(1.0f, BeadWearModel.normalizedWear(9990L), 0f)
        assertEquals(30, BeadWearModel.stageFor(10000L))
        assertEquals(1.0f, BeadWearModel.normalizedWear(10000L), 0f)
        assertEquals(30, BeadWearModel.stageFor(25000L))
        assertEquals(1.0f, BeadWearModel.normalizedWear(25000L), 0f)
        assertEquals(30, BeadWearModel.stageFor(1_000_000L))
    }

    @Test
    fun coefficientHelpersClampAndSumToMax() {
        assertEquals(0.0, BeadWearModel.stageCoefficient(0), 0.0)
        assertEquals(0.0, BeadWearModel.stageCoefficient(-3), 0.0)
        assertEquals(3.4, BeadWearModel.stageCoefficient(30), 1e-9)
        assertEquals(0.0, BeadWearModel.cumulativeCoefficient(0), 0.0)
        assertEquals(0.0, BeadWearModel.cumulativeCoefficient(-2), 0.0)
        assertEquals(58.5, BeadWearModel.cumulativeCoefficient(30), 1e-9)
        assertEquals(58.5, BeadWearModel.cumulativeCoefficient(31), 1e-9)
        assertEquals(58.5, BeadWearModel.cumulativeCoefficient(100), 1e-9)
        assertEquals(0f, BeadWearModel.normalizedWearForStage(0), 0f)
        assertEquals(1f, BeadWearModel.normalizedWearForStage(30), 0f)
        assertEquals(1f, BeadWearModel.normalizedWearForStage(31), 0f)

        var sum = 0.0
        for (k in 1..BeadWearModel.MAX_STAGE) {
            sum += BeadWearModel.stageCoefficient(k)
        }
        assertEquals(BeadWearModel.MAX_COEFFICIENT_SUM, sum, 1e-9)
        assertEquals(58.5, BeadWearModel.MAX_COEFFICIENT_SUM, 0.0)
        assertEquals(333, BeadWearModel.STAGE_STEP)
        assertEquals(30, BeadWearModel.MAX_STAGE)
        assertEquals(1, BeadWearModel.WEAR_ALGORITHM_VERSION)
    }

    @Test
    fun beadDurabilityIsBoundedDeterministicAndNoiseLike() {
        val seen = HashSet<Int>()
        var min = Float.MAX_VALUE
        var max = Float.MIN_VALUE
        for (seed in listOf(1L, 42L, 0x123456789ABCDEFL, -99L)) {
            for (beadId in 1..120) {
                val d = BeadWearModel.beadDurability(seed, beadId)
                assertTrue("durability $d out of range", d in 0.7f..1.3f)
                assertEquals("durability must be deterministic", d, BeadWearModel.beadDurability(seed, beadId), 0f)
                seen.add((d * 1000f).toInt())
                if (d < min) min = d
                if (d > max) max = d
            }
        }
        assertTrue("durability should vary across beads, only ${seen.size} values", seen.size > 100)
        assertTrue("durability spread should be wide: $min..$max", max - min > 0.45f)
        assertFalse(min < 0.7f)
        assertFalse(max > 1.3f)
    }

    @Test
    fun effectiveWearAsymmetryAtIntermediateStagesAndConvergesAtStage30() {
        val pEarly = BeadWearModel.normalizedWear(1 * 333L)
        val pMid = BeadWearModel.normalizedWear(10 * 333L)
        val pLate = BeadWearModel.normalizedWear(29 * 333L)
        val lowDurability = BeadWearModel.MIN_DURABILITY
        val highDurability = BeadWearModel.MAX_DURABILITY

        for (p in listOf(pEarly, pMid, pLate)) {
            val lowWear = BeadWearModel.effectiveWear(p, lowDurability)
            val highWear = BeadWearModel.effectiveWear(p, highDurability)
            assertEquals(p.toDouble().pow(lowDurability.toDouble()).toFloat(), lowWear, 1e-6f)
            assertTrue("lower durability must wear faster at p=$p", lowWear > highWear)
            assertTrue(lowWear in 0f..1f && highWear in 0f..1f)
        }
        assertEquals(0f, BeadWearModel.effectiveWear(0f, 0.7f), 0f)
        assertEquals(0f, BeadWearModel.effectiveWear(0f, 1.3f), 0f)
        assertEquals(1f, BeadWearModel.effectiveWear(1f, 0.7f), 0f)
        assertEquals(1f, BeadWearModel.effectiveWear(1f, 1.3f), 0f)
        assertEquals(1f, BeadWearModel.effectiveWear(1.3f, 0.7f), 0f)

        // At stage 30 every bead reaches the exact fully-worn point.
        val seed = 987654321L
        for (beadId in 1..200) {
            val durability = BeadWearModel.beadDurability(seed, beadId)
            assertEquals(
                "bead $beadId must converge at stage 30",
                1f,
                BeadWearModel.effectiveWearFor(9990L, seed, beadId),
                0f
            )
            assertTrue(durability in 0.7f..1.3f)
        }
        assertEquals(
            1f,
            BeadWearModel.effectiveWearFor(10_000L, seed, 7),
            0f
        )
    }

    @Test
    fun effectiveWearIsMonotonicAndAsymmetryVisibleInStageMarks() {
        val seed = 123456789L
        var previous = 0f
        for (total in listOf(0L, 333L, 666L, 2331L, 6660L, 9990L, 10000L, 25000L)) {
            val wear = BeadWearModel.effectiveWearFor(total, seed, 5)
            assertTrue("wear should not decrease at $total", wear >= previous - 1e-7f)
            previous = wear
        }

        val stage = 10
        val p = BeadWearModel.normalizedWearForStage(stage)
        val visibleStages = HashSet<Int>()
        for (beadId in 1..80) {
            val d = BeadWearModel.beadDurability(seed, beadId)
            val effective = BeadWearModel.effectiveWear(p, d)
            val visible = BeadWearModel.visibleWearStage(effective, p, stage)
            assertTrue(visible in 1..stage)
            visibleStages.add(visible)
        }
        assertTrue("durability must create visible asymmetry, got $visibleStages", visibleStages.size > 1)

        // Stage 1 gives every bead at least a subtle mark once 333 is reached.
        val pStage1 = BeadWearModel.normalizedWearForStage(1)
        for (beadId in 1..80) {
            val d = BeadWearModel.beadDurability(seed, beadId)
            val effective = BeadWearModel.effectiveWear(pStage1, d)
            assertEquals(1, BeadWearModel.visibleWearStage(effective, pStage1, 1))
        }

        for (beadId in 1..80) {
            val a = BeadWearModel.visibleWearStage(1f, 1f, 30)
            assertEquals(BeadWearModel.MAX_STAGE, a)
            assertTrue(beadId > 0)
        }
        assertEquals(0, BeadWearModel.visibleWearStage(0f, 0f, 30))
        assertEquals(0, BeadWearModel.visibleWearStage(1f, 0f, 30))
        assertEquals(0, BeadWearModel.visibleWearStage(1f, 1f, 0))
    }

    @Test
    fun marksAreDeterministicAppendOnlyAndSeedSensitive() {
        val profile = wearProfileFor(BeadMaterial.KEHRIBAR)
        val seed = 555555L
        val early = BeadWearModel.marksUpToStage(
            materialId = BeadMaterial.KEHRIBAR.ordinal,
            materialSeed = seed,
            beadId = 7,
            upToStage = 5,
            motif = profile.motif,
            weights = profile.markWeights,
        )
        val later = BeadWearModel.marksUpToStage(
            materialId = BeadMaterial.KEHRIBAR.ordinal,
            materialSeed = seed,
            beadId = 7,
            upToStage = 8,
            motif = profile.motif,
            weights = profile.markWeights,
        )
        val repeated = BeadWearModel.marksUpToStage(
            materialId = BeadMaterial.KEHRIBAR.ordinal,
            materialSeed = seed,
            beadId = 7,
            upToStage = 8,
            motif = profile.motif,
            weights = profile.markWeights,
        )
        assertEquals(5, early.size)
        assertEquals(8, later.size)
        assertEquals(later, repeated)
        assertEquals(early, later.filter { it.stage <= 5 })
        assertEquals((1..5).toList(), early.map { it.stage })
        assertEquals((1..8).toList(), later.map { it.stage })

        // Once a mark exists it keeps its exact position/shape at later stages.
        val atStage6 = BeadWearModel.markForStage(
            materialId = BeadMaterial.KEHRIBAR.ordinal,
            materialSeed = seed,
            beadId = 7,
            stageIndex = 6,
            motif = profile.motif,
            weights = profile.markWeights,
        )
        assertEquals(atStage6, later[5])
        assertEquals(early[0], later[0])
        assertEquals(early[4], later[4])

        val differentSeed = BeadWearModel.marksUpToStage(
            materialId = BeadMaterial.KEHRIBAR.ordinal,
            materialSeed = seed + 1L,
            beadId = 7,
            upToStage = 5,
            motif = profile.motif,
            weights = profile.markWeights,
        )
        val differentBead = BeadWearModel.marksUpToStage(
            materialId = BeadMaterial.KEHRIBAR.ordinal,
            materialSeed = seed,
            beadId = 8,
            upToStage = 5,
            motif = profile.motif,
            weights = profile.markWeights,
        )
        val differentMaterial = BeadWearModel.marksUpToStage(
            materialId = BeadMaterial.KUKA.ordinal,
            materialSeed = seed,
            beadId = 7,
            upToStage = 5,
            motif = wearProfileFor(BeadMaterial.KUKA).motif,
            weights = wearProfileFor(BeadMaterial.KUKA).markWeights,
        )
        val differentVersion = BeadWearModel.marksUpToStage(
            materialId = BeadMaterial.KEHRIBAR.ordinal,
            materialSeed = seed,
            beadId = 7,
            upToStage = 5,
            motif = profile.motif,
            weights = profile.markWeights,
            algorithmVersion = 2,
        )
        assertNotEquals(early, differentSeed)
        assertNotEquals(early, differentBead)
        assertNotEquals(early, differentMaterial)
        assertNotEquals(early, differentVersion)
        assertTrue(
            BeadWearModel.marksUpToStage(
                materialId = 1,
                materialSeed = seed,
                beadId = 7,
                upToStage = 0,
                motif = profile.motif,
                weights = profile.markWeights,
            ).isEmpty()
        )
    }

    @Test
    fun stageMarkSeedDependsOnEveryComponent() {
        val base = BeadWearModel.stageMarkSeed(1, 0, 42L, 3, 5)
        assertEquals(base, BeadWearModel.stageMarkSeed(1, 0, 42L, 3, 5))
        assertNotEquals(base, BeadWearModel.stageMarkSeed(2, 0, 42L, 3, 5))
        assertNotEquals(base, BeadWearModel.stageMarkSeed(1, 1, 42L, 3, 5))
        assertNotEquals(base, BeadWearModel.stageMarkSeed(1, 0, 43L, 3, 5))
        assertNotEquals(base, BeadWearModel.stageMarkSeed(1, 0, 42L, 4, 5))
        assertNotEquals(base, BeadWearModel.stageMarkSeed(1, 0, 42L, 3, 6))
    }

    @Test
    fun allFiveMaterialsHaveDistinctWearProfilesAndMotifs() {
        val profiles = BeadMaterial.values().map { wearProfileFor(it) }
        assertEquals(5, profiles.size)
        assertEquals(5, profiles.map { it.motif }.toSet().size)
        assertEquals(5, profiles.map { it.summary }.toSet().size)
        assertEquals(profiles.size, profiles.toSet().size)
        for (profile in profiles) {
            assertEquals(profile, wearProfileFor(profile.material))
            assertEquals(1f, profile.markWeights.total, 1e-4f)
            assertTrue("dullness ${profile.dullness}", profile.dullness in 0f..1f)
            assertTrue("darken ${profile.darken}", profile.darken in 0f..1f)
            assertTrue("colorShift ${profile.colorShift}", profile.colorShift in 0f..1f)
            assertTrue("edgeWear ${profile.edgeWear}", profile.edgeWear in 0f..1f)
            listOf(
                profile.scratchWeight,
                profile.chipWeight,
                profile.flakeWeight,
                profile.peelWeight,
                profile.crackWeight,
                profile.stainWeight,
            ).forEach { assertTrue("negative weight $it", it >= 0f) }
        }

        val kehribar = wearProfileFor(BeadMaterial.KEHRIBAR)
        assertEquals(WearMotif.AMBER_SCRATCH_HAZE, kehribar.motif)
        assertEquals(0f, kehribar.chipWeight, 0f)
        assertEquals(0f, kehribar.flakeWeight, 0f)
        assertEquals(0f, kehribar.peelWeight, 0f)
        assertTrue(kehribar.scratchWeight > kehribar.crackWeight)

        val inci = wearProfileFor(BeadMaterial.INCI)
        assertEquals(WearMotif.NACRE_FLAKE, inci.motif)
        assertTrue(inci.flakeWeight >= 0.5f)
        assertTrue(inci.flakeWeight > inci.scratchWeight)
        assertTrue(inci.edgeWear > 0.7f)

        val oltu = wearProfileFor(BeadMaterial.OLTU)
        assertEquals(WearMotif.STONE_CHIP, oltu.motif)
        assertTrue(oltu.chipWeight >= 0.5f)
        assertTrue(oltu.edgeWear >= profiles.maxOf { it.edgeWear })
        assertTrue(oltu.colorShift > 0.5f)

        val kuka = wearProfileFor(BeadMaterial.KUKA)
        assertEquals(WearMotif.WOOD_GRAIN_SPLIT, kuka.motif)
        assertTrue(kuka.crackWeight >= 0.4f)
        assertTrue(kuka.peelWeight > 0.2f)
        assertEquals(0f, kuka.chipWeight, 0f)

        val yesim = wearProfileFor(BeadMaterial.YESIM)
        assertEquals(WearMotif.JADE_NEEDLE, yesim.motif)
        assertTrue(yesim.scratchWeight >= 0.5f)
        assertTrue(yesim.chipWeight > 0f)
        assertEquals(0f, yesim.flakeWeight, 0f)
    }

    @Test
    fun materialMarkFamiliesMatchTheirWeights() {
        val seed = 20251229L
        for (material in BeadMaterial.values()) {
            val profile = wearProfileFor(material)
            val kinds = HashSet<WearMarkKind>()
            for (beadId in 1..60) {
                val marks = BeadWearModel.marksUpToStage(
                    materialId = material.ordinal,
                    materialSeed = seed,
                    beadId = beadId,
                    upToStage = BeadWearModel.MAX_STAGE,
                    motif = profile.motif,
                    weights = profile.markWeights,
                )
                assertEquals(BeadWearModel.MAX_STAGE, marks.size)
                marks.forEach { mark ->
                    kinds.add(mark.kind)
                    assertTrue("opacity ${mark.opacity}", mark.opacity in 0f..1f)
                    assertTrue("exposure ${mark.exposure}", mark.exposure in 0f..1f)
                    if (mark.kind == WearMarkKind.CHIP) {
                        val radial = sqrt(mark.x * mark.x + mark.y * mark.y)
                        assertTrue("chip should sit on the rim, radial=$radial", radial >= 0.66f)
                    }
                }
            }
            if (profile.chipWeight == 0f) {
                assertFalse("$material must not chip", WearMarkKind.CHIP in kinds)
            } else {
                assertTrue("$material should chip", WearMarkKind.CHIP in kinds)
            }
            if (profile.flakeWeight == 0f) {
                assertFalse("$material must not flake", WearMarkKind.FLAKE in kinds)
            } else {
                assertTrue("$material should flake", WearMarkKind.FLAKE in kinds)
            }
            if (profile.peelWeight == 0f) {
                assertFalse("$material must not peel", WearMarkKind.PEEL in kinds)
            } else {
                assertTrue("$material should peel", WearMarkKind.PEEL in kinds)
            }
            if (profile.crackWeight == 0f) {
                assertFalse("$material must not crack", WearMarkKind.CRACK in kinds)
            } else {
                assertTrue("$material should crack", WearMarkKind.CRACK in kinds)
            }
            assertTrue("$material should scratch", WearMarkKind.SCRATCH in kinds)
            assertTrue("$material should stain", WearMarkKind.STAIN in kinds)
        }
    }

    @Test
    fun wearDistributionFavorsFrontTopAndRimOverBack() {
        val seed = 424242L
        var frontExposure = 0f
        var frontCount = 0
        var backExposure = 0f
        var backCount = 0
        var rimCount = 0
        var totalCount = 0
        for (material in BeadMaterial.values()) {
            val profile = wearProfileFor(material)
            for (beadId in 1..40) {
                val marks = BeadWearModel.marksUpToStage(
                    materialId = material.ordinal,
                    materialSeed = seed,
                    beadId = beadId,
                    upToStage = BeadWearModel.MAX_STAGE,
                    motif = profile.motif,
                    weights = profile.markWeights,
                )
                for (mark in marks) {
                    totalCount++
                    val radial = sqrt(mark.x * mark.x + mark.y * mark.y)
                    if (radial >= 0.68f) rimCount++
                    if (mark.y < -0.05f) {
                        frontExposure += mark.exposure
                        frontCount++
                    } else if (mark.y > 0.15f) {
                        backExposure += mark.exposure
                        backCount++
                    }
                }
            }
        }
        assertTrue("expected front marks", frontCount > 200)
        assertTrue("expected back marks", backCount > 50)
        val frontAvg = frontExposure / frontCount
        val backAvg = backExposure / backCount
        assertTrue(
            "front/top exposure $frontAvg should exceed back/deep $backAvg",
            frontAvg > backAvg + 0.15f
        )
        val rimRatio = rimCount.toFloat() / totalCount
        assertTrue("rim/edge marks should be a large share, was $rimRatio", rimRatio > 0.25f)

        // Grayscale-readable motif geometry differs between materials.
        val amber = wearProfileFor(BeadMaterial.KEHRIBAR)
        val wood = wearProfileFor(BeadMaterial.KUKA)
        val jade = wearProfileFor(BeadMaterial.YESIM)
        val woodMark = BeadWearModel.markForStage(
            materialId = BeadMaterial.KUKA.ordinal,
            materialSeed = seed,
            beadId = 3,
            stageIndex = 1,
            motif = wood.motif,
            weights = wood.markWeights,
        )
        val jadeMark = BeadWearModel.markForStage(
            materialId = BeadMaterial.YESIM.ordinal,
            materialSeed = seed,
            beadId = 3,
            stageIndex = 1,
            motif = jade.motif,
            weights = jade.markWeights,
        )
        val amberMark = BeadWearModel.markForStage(
            materialId = BeadMaterial.KEHRIBAR.ordinal,
            materialSeed = seed,
            beadId = 3,
            stageIndex = 1,
            motif = amber.motif,
            weights = amber.markWeights,
        )
        assertNotEquals(woodMark, jadeMark)
        assertNotEquals(amberMark, woodMark)
    }

    @Test
    fun wearCountersIncrementPermanentlyAndSurviveResetAndToggle() {
        val empty = WearCounters()
        assertEquals(0L, empty.lifetimeTotal(BeadMaterial.KEHRIBAR))
        assertEquals(0L, empty.seed(BeadMaterial.KEHRIBAR))
        assertFalse(empty.hasAnyLifetime)

        val first = empty.withAcceptedCount(
            material = BeadMaterial.KEHRIBAR,
            delta = 1,
            seedCandidate = 111L
        )
        assertEquals(1L, first.lifetimeTotal(BeadMaterial.KEHRIBAR))
        assertEquals(111L, first.seed(BeadMaterial.KEHRIBAR))
        assertEquals(0L, first.lifetimeTotal(BeadMaterial.KUKA))
        assertEquals(0L, first.seed(BeadMaterial.KUKA))

        // Seed is generated once and never overwritten by later candidates.
        val second = first.withAcceptedCount(
            material = BeadMaterial.KEHRIBAR,
            delta = 2,
            seedCandidate = 999L
        )
        assertEquals(3L, second.lifetimeTotal(BeadMaterial.KEHRIBAR))
        assertEquals(111L, second.seed(BeadMaterial.KEHRIBAR))

        // Undo pulls never erase permanent wear or seed.
        val undo = second.withAcceptedCount(
            material = BeadMaterial.KEHRIBAR,
            delta = -1,
            seedCandidate = 222L
        )
        assertEquals(second, undo)

        // Other materials accumulate independently.
        val other = second.withAcceptedCount(
            material = BeadMaterial.YESIM,
            delta = 4,
            seedCandidate = 333L
        )
        assertEquals(3L, other.lifetimeTotal(BeadMaterial.KEHRIBAR))
        assertEquals(4L, other.lifetimeTotal(BeadMaterial.YESIM))
        assertEquals(333L, other.seed(BeadMaterial.YESIM))
        assertEquals(111L, other.seed(BeadMaterial.KEHRIBAR))

        // Counter/daily reset and wear toggle keep lifetime + seed untouched.
        val afterReset = other.afterCounterReset()
        assertEquals(other, afterReset)
        val afterToggle = afterReset.afterWearToggle()
        assertEquals(other, afterToggle)
        assertEquals(4L, afterToggle.lifetimeTotal(BeadMaterial.YESIM))
        assertEquals(333L, afterToggle.seed(BeadMaterial.YESIM))

        val backfilled = empty
            .withAcceptedCount(BeadMaterial.INCI, 1, 444L)
            .let { it.copy(seeds = it.seeds - BeadMaterial.INCI) }
        val withSeed = backfilled.withMissingSeed(BeadMaterial.INCI, 555L)
        assertEquals(555L, withSeed.seed(BeadMaterial.INCI))
        assertEquals(1L, withSeed.lifetimeTotal(BeadMaterial.INCI))
        assertEquals(withSeed, withSeed.withMissingSeed(BeadMaterial.INCI, 666L))

        assertEquals(5L, WearCounters.incrementLifetimeTotal(5L, 0))
        assertEquals(5L, WearCounters.incrementLifetimeTotal(5L, -3))
        assertEquals(8L, WearCounters.incrementLifetimeTotal(5L, 3))
        assertEquals(2L, WearCounters.incrementLifetimeTotal(-4L, 2))
    }

    @Test
    fun wearAtStage30IsCompleteAndIndependentPerBeadIdentity() {
        val seed = 777L
        for (beadId in 1..50) {
            val durability = BeadWearModel.beadDurability(seed, beadId)
            val wear = BeadWearModel.effectiveWearFor(9990L, seed, beadId)
            assertEquals(1f, wear, 0f)
            assertTrue("wear $wear", abs(wear - 1f) < 1e-7f)
            assertTrue(durability in BeadWearModel.MIN_DURABILITY..BeadWearModel.MAX_DURABILITY)
        }
    }
}
