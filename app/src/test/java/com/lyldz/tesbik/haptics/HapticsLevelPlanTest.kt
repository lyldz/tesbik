package com.lyldz.tesbik.haptics

import com.lyldz.tesbik.data.HapticsLevel
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HapticsLevelPlanTest {

    @Test
    fun offLevelProducesNoVibrationForEveryEvent() {
        for (impact in listOf(0f, 0.5f, 1f, Float.NaN)) {
            val normal = HapticPlanner.beadPlan(HapticsLevel.OFF, impact, special = false)
            val special = HapticPlanner.beadPlan(HapticsLevel.OFF, impact, special = true)
            val landed = HapticPlanner.durakLandedPlan(HapticsLevel.OFF, impact)
            for (plan in listOf(normal, special, landed)) {
                assertTrue("OFF plan must be empty", plan.isEmpty)
                assertEquals(0, plan.pulseCount)
                assertEquals(0f, plan.maxScale, 0.0001f)
                assertEquals(0, plan.maxAmplitude)
                assertEquals(0L, plan.totalDurationMs)
            }
        }
        val phase = HapticPlanner.phaseTransitionPlan(HapticsLevel.OFF)
        assertTrue(phase.isEmpty)
        assertEquals(0, phase.pulseCount)
    }

    @Test
    fun lightBeadIsShorterAndSofterThanStrongAtEveryImpact() {
        for (impact in listOf(0f, 0.25f, 0.5f, 0.75f, 1f)) {
            val light = HapticPlanner.beadPlan(HapticsLevel.LIGHT, impact, special = false)
            val strong = HapticPlanner.beadPlan(HapticsLevel.STRONG, impact, special = false)
            assertEquals(1, light.pulseCount)
            assertEquals(1, strong.pulseCount)
            assertFalse("LIGHT normal bead must not double-pulse", light.isDoublePulse)
            assertTrue(
                "LIGHT scale must be lower than STRONG at impact=$impact",
                light.maxScale < strong.maxScale
            )
            assertTrue(
                "LIGHT amplitude must be lower than STRONG at impact=$impact",
                light.maxAmplitude < strong.maxAmplitude
            )
            assertTrue(
                "LIGHT duration must be shorter than STRONG at impact=$impact",
                light.totalDurationMs < strong.totalDurationMs
            )
        }
    }

    @Test
    fun lightMilestoneIsASingleMediumPulseWithNoDoubleTap() {
        val light = HapticPlanner.beadPlan(HapticsLevel.LIGHT, 0.5f, special = true)
        val strong = HapticPlanner.beadPlan(HapticsLevel.STRONG, 0.5f, special = true)
        assertEquals(1, light.pulseCount)
        assertFalse("LIGHT milestone has no double tap", light.isDoublePulse)
        assertEquals(2, strong.pulseCount)
        assertTrue("STRONG milestone keeps the double pulse", strong.isDoublePulse)
        assertTrue("LIGHT milestone is softer than STRONG", light.maxScale < strong.maxScale)
        assertTrue(light.maxAmplitude < strong.maxAmplitude)
        assertTrue(light.longestPulseMs < strong.longestPulseMs)
        assertTrue(light.totalDurationMs < strong.totalDurationMs)
        assertTrue("LIGHT milestone is still clearly audible", light.maxAmplitude > 0)
    }

    @Test
    fun lightPhaseTransitionIsSingleTapAndStrongKeepsExistingDoubleTap() {
        val light = HapticPlanner.phaseTransitionPlan(HapticsLevel.LIGHT)
        val strong = HapticPlanner.phaseTransitionPlan(HapticsLevel.STRONG)
        assertEquals(1, light.pulseCount)
        assertFalse("LIGHT phase transition must not double tap", light.isDoublePulse)
        assertEquals(2, strong.pulseCount)
        assertTrue(strong.isDoublePulse)
        assertTrue(light.maxScale < strong.maxScale)
        assertTrue(light.maxAmplitude < strong.maxAmplitude)
        assertTrue(light.totalDurationMs < strong.totalDurationMs)

        assertTrue(
            "STRONG phase scales match the existing #18 profile",
            strong.pulses[0].scale == TesbihHapticsEngine.PHASE_TRANSITION_FIRST_SCALE &&
                strong.pulses[1].scale == TesbihHapticsEngine.PHASE_TRANSITION_SECOND_SCALE
        )
        assertEquals(
            TesbihHapticsEngine.PHASE_TRANSITION_DOUBLE_TAP_GAP_MS,
            strong.pulses[1].compositionDelayMs
        )
        assertEquals(
            TesbihHapticsEngine.PHASE_TRANSITION_FALLBACK_PAUSE_MS,
            strong.pulses[1].fallbackPauseMs
        )
        val (timings, amplitudes) = HapticPlanner.waveform(strong)
        assertArrayEquals(longArrayOf(0L, 14L, 38L, 16L), timings)
        assertArrayEquals(intArrayOf(0, 150, 0, 110), amplitudes)
    }

    @Test
    fun strongMilestoneMatchesExistingThudPlusClickProfile() {
        val strong = HapticPlanner.beadPlan(HapticsLevel.STRONG, 0.5f, special = true)
        assertEquals(2, strong.pulseCount)
        assertEquals(HapticPrimitive.THUD, strong.pulses[0].primitive)
        assertEquals(HapticPrimitive.CLICK, strong.pulses[1].primitive)
        assertEquals(0.80f, strong.pulses[0].scale, 0.0001f)
        assertEquals(0.55f, strong.pulses[1].scale, 0.0001f)
        assertEquals(45L, strong.pulses[1].compositionDelayMs)
        assertEquals(45L, strong.pulses[1].fallbackPauseMs)
        val (timings, amplitudes) = HapticPlanner.waveform(strong)
        assertArrayEquals(longArrayOf(0L, 22L, 45L, 28L), timings)
        assertArrayEquals(intArrayOf(0, 200, 0, 150), amplitudes)
    }

    @Test
    fun strongNormalBeadMatchesOriginalImpactCurve() {
        val plan = HapticPlanner.beadPlan(HapticsLevel.STRONG, 0.5f, special = false)
        assertEquals(1, plan.pulseCount)
        assertEquals(HapticPrimitive.CLICK, plan.pulses[0].primitive)
        assertEquals((0.5f + 0.4f * 0.5f), plan.pulses[0].scale, 0.0001f)
        assertEquals((90 + 130 * 0.5f).toInt(), plan.pulses[0].fallbackAmplitude)
        assertEquals(12L, plan.pulses[0].fallbackDurationMs)

        val nan = HapticPlanner.beadPlan(HapticsLevel.STRONG, Float.NaN, special = false)
        assertEquals(plan.pulses[0].scale, nan.pulses[0].scale, 0.0001f)
        assertEquals(plan.pulses[0].fallbackAmplitude, nan.pulses[0].fallbackAmplitude)

        val clampedHigh = HapticPlanner.beadPlan(HapticsLevel.STRONG, 9f, special = false)
        assertEquals(0.9f, clampedHigh.pulses[0].scale, 0.0001f)
        assertEquals(220, clampedHigh.pulses[0].fallbackAmplitude)
        val clampedLow = HapticPlanner.beadPlan(HapticsLevel.STRONG, -9f, special = false)
        assertEquals(0.5f, clampedLow.pulses[0].scale, 0.0001f)
        assertEquals(90, clampedLow.pulses[0].fallbackAmplitude)
    }

    @Test
    fun durakLandedKeepsStrongProfileAndLightIsSofter() {
        val strong = HapticPlanner.durakLandedPlan(HapticsLevel.STRONG, 0.5f)
        val light = HapticPlanner.durakLandedPlan(HapticsLevel.LIGHT, 0.5f)
        assertEquals(1, strong.pulseCount)
        assertEquals(1, light.pulseCount)
        assertFalse(light.isDoublePulse)
        val expectedStrongScale = ((0.5f + 0.4f * 0.5f) * TesbihHapticsEngine.DURAK_LANDED_SCALE)
            .coerceIn(0.18f, 0.40f)
        assertEquals(expectedStrongScale, strong.pulses[0].scale, 0.0001f)
        assertEquals(
            TesbihHapticsEngine.DURAK_LANDED_FALLBACK_DURATION_MS,
            strong.pulses[0].fallbackDurationMs
        )
        assertTrue(light.maxScale < strong.maxScale)
        assertTrue(light.maxAmplitude < strong.maxAmplitude)
        assertTrue(light.totalDurationMs < strong.totalDurationMs)
    }

    @Test
    fun waveformForEmptyOrSinglePlanIsSafe() {
        val empty = HapticPlanner.waveform(HapticPlanner.phaseTransitionPlan(HapticsLevel.OFF))
        assertEquals(0, empty.first.size)
        assertEquals(0, empty.second.size)

        val single = HapticPlanner.waveform(
            HapticPlanner.beadPlan(HapticsLevel.LIGHT, 0.5f, special = false)
        )
        assertArrayEquals(longArrayOf(0L, 7L), single.first)
        assertEquals(2, single.second.size)
    }
}
