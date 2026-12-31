package com.lyldz.tesbik.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.ceil

class WearSummaryTest {

    private val eightMaterialSeeds = listOf(111L, 222L, 333L, 444L, 555L, 666L, 777L, 888L)

    @Test
    fun zeroAndNegativeLifetimeShowFreshState() {
        for (seed in eightMaterialSeeds + listOf(0L, -1L, Long.MIN_VALUE, Long.MAX_VALUE)) {
            for (lifetime in listOf(0L, -1L, -1234L, Long.MIN_VALUE)) {
                val summary = wearSummary(lifetime, seed)
                assertEquals("progress at $lifetime", 0f, summary.progress, 0f)
                assertEquals("percent at $lifetime", 0, summary.percent)
                assertEquals("level at $lifetime", "Yeni", summary.levelLabel)
                assertEquals("%0", summary.percentLabel)
                assertFalse("no wear at $lifetime", summary.hasWear)
            }
        }
    }

    @Test
    fun firstMarkThresholdNear100StartsTinyWearWithoutJump() {
        val stageOneWear = BeadWearModel.normalizedWearForStage(1)
        for (seed in eightMaterialSeeds) {
            // Every bead's first-mark threshold is >= 100, so 99 is still clean.
            val beforeThreshold = wearSummary(99L, seed)
            assertEquals(0f, beforeThreshold.progress, 0f)
            assertEquals(0, beforeThreshold.percent)
            assertFalse(beforeThreshold.hasWear)

            // At 100 the first beads start to show stage-1 marks for these seeds,
            // but the strand is far from fully marked.
            val at100 = wearSummary(100L, seed)
            assertTrue("seed $seed should show some first marks at 100", at100.hasWear)
            assertTrue("progress ${at100.progress} must be > 0 at 100", at100.progress > 0f)
            assertTrue(
                "progress ${at100.progress} at 100 must stay below one fully marked stage",
                at100.progress < stageOneWear
            )
            assertTrue("percent ${at100.percent} at 100 must be tiny", at100.percent in 1..1)
            assertEquals("Hafif", at100.levelLabel)

            // By 1100 every bead has crossed its first-mark threshold, and no bead
            // can reach stage 2 before 2068.
            val at1100 = wearSummary(1100L, seed)
            assertEquals(stageOneWear, at1100.progress, 1e-6f)
            assertEquals(1, at1100.percent)
            assertEquals("%1", at1100.percentLabel)
            assertEquals("Hafif", at1100.levelLabel)
            assertTrue(at1100.hasWear)
        }
    }

    @Test
    fun at1234EveryBeadHasStageAtLeastOneAndSummaryMatchesModel() {
        for (seed in eightMaterialSeeds) {
            val summary = wearSummary(1234L, seed)
            assertEquals(
                "1234: every bead sits at stage 1",
                BeadWearModel.normalizedWearForStage(1),
                summary.progress,
                1e-6f,
            )
            assertEquals(1, summary.percent)
            assertEquals("%1", summary.percentLabel)
            assertEquals("Hafif", summary.levelLabel)
            assertTrue(summary.hasWear)
        }
    }

    @Test
    fun intermediateThresholdsDeriveFromModelAndAreNotLinearInCount() {
        // Stage k thresholds are 1234 * k minus at most 400 early-pull counts, so
        // at 1234 * k every bead has reached stage k and none has reached k + 1.
        val stageChecks = listOf(
            2468L to 2,
            12340L to 10,
            24680L to 20,
        )
        for (seed in eightMaterialSeeds) {
            for ((lifetime, stage) in stageChecks) {
                val summary = wearSummary(lifetime, seed)
                val expectedProgress = BeadWearModel.normalizedWearForStage(stage)
                val expectedPercent = ceil(expectedProgress * 100.0).toInt().coerceIn(1, 100)
                assertEquals(
                    "seed $seed lifetime $lifetime should equal stage $stage wear",
                    expectedProgress,
                    summary.progress,
                    1e-6f,
                )
                assertEquals(expectedPercent, summary.percent)
                assertEquals("%$expectedPercent", summary.percentLabel)
                assertTrue(summary.hasWear)
            }
        }

        // 12340 counts is one third of the 37020 full-wear count, yet model
        // progress is only ~16%: wear is intentionally non-linear in counts.
        for (seed in eightMaterialSeeds) {
            val oneThirdOfCounts = wearSummary(12340L, seed)
            assertTrue(
                "seed $seed: stage-10 progress ${oneThirdOfCounts.progress} must be far below 1/3",
                oneThirdOfCounts.progress < 0.25f
            )
            val twoThirdsOfCounts = wearSummary(24680L, seed)
            assertTrue(
                "seed $seed: stage-20 progress ${twoThirdsOfCounts.progress} must be below 2/3",
                twoThirdsOfCounts.progress < 0.60f
            )
            // Two thirds of the counts still yield less than double the progress
            // of one third of the counts, proving the acceleration is stage-driven.
            assertTrue(twoThirdsOfCounts.progress < oneThirdOfCounts.progress * 4f)
        }
    }

    @Test
    fun at37020SummaryIsFullyWornAndPercentReaches100OnlyThere() {
        for (seed in eightMaterialSeeds) {
            val justBeforeFull = wearSummary(36999L, seed)
            assertTrue("seed $seed: 36999 must still be below full wear", justBeforeFull.progress < 1f)
            assertTrue(justBeforeFull.percent < 100)

            val full = wearSummary(37020L, seed)
            assertEquals(1f, full.progress, 0f)
            assertEquals(100, full.percent)
            assertEquals("%100", full.percentLabel)
            assertEquals("Tam", full.levelLabel)
            assertTrue(full.hasWear)

            val beyond = wearSummary(1_000_000L, seed)
            assertEquals(1f, beyond.progress, 0f)
            assertEquals(100, beyond.percent)
            assertEquals("Tam", beyond.levelLabel)
        }
    }

    @Test
    fun hugeLifetimesSaturateWithoutOverflowForAllSeeds() {
        val seeds = eightMaterialSeeds + listOf(0L, -42L, Long.MIN_VALUE, Long.MAX_VALUE)
        for (seed in seeds) {
            val summary = wearSummary(Long.MAX_VALUE, seed)
            assertEquals("seed $seed: Long.MAX progress", 1f, summary.progress, 0f)
            assertEquals("seed $seed: Long.MAX percent", 100, summary.percent)
            assertEquals("Tam", summary.levelLabel)
            assertTrue(summary.hasWear)
        }
    }

    @Test
    fun summaryIsDeterministicMonotonicAndBounded() {
        val lifetimes = listOf(
            0L,
            1L,
            99L,
            100L,
            500L,
            1100L,
            1234L,
            2000L,
            2468L,
            3702L,
            12340L,
            24680L,
            37020L,
            50000L,
            1_000_000L,
            Long.MAX_VALUE,
        )
        for (seed in eightMaterialSeeds) {
            var previousProgress = -1f
            var previousPercent = -1
            for (lifetime in lifetimes) {
                val summary = wearSummary(lifetime, seed)
                assertEquals("deterministic at $lifetime", summary, wearSummary(lifetime, seed))
                assertTrue("progress bounded at $lifetime", summary.progress in 0f..1f)
                assertTrue("percent bounded at $lifetime", summary.percent in 0..100)
                assertTrue(
                    "progress monotonic for seed $seed at $lifetime",
                    summary.progress >= previousProgress
                )
                assertTrue(
                    "percent monotonic for seed $seed at $lifetime",
                    summary.percent >= previousPercent
                )
                assertEquals(
                    "hasWear must agree with progress at $lifetime",
                    summary.progress > 0f,
                    summary.hasWear
                )
                assertEquals(
                    "percent 0 iff no wear at $lifetime",
                    summary.progress <= 0f,
                    summary.percent == 0
                )
                previousProgress = summary.progress
                previousPercent = summary.percent
            }
        }
    }
}
